"""P13 exam, reading, wrong-book, writing and speaking store (file-backed, no DDL)."""
from __future__ import annotations

import copy
import difflib
import hashlib
import io
import json
import os
import random
import re
import threading
import uuid
from datetime import datetime, timezone
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path
from typing import Any

from app.core.config import settings
from app.core.exceptions import AppBusinessError

_LOCK = threading.RLock()
EXAM_SYSTEMS = json.loads((Path(__file__).resolve().parents[2] / "exam_systems.json").read_text(encoding="utf-8"))
SYSTEM_MAP = {s["id"]: s for s in EXAM_SYSTEMS}
SYSTEM_IDS = set(SYSTEM_MAP)
SOURCE_TYPES = {"ORIGINAL_MOCK", "OFFICIAL_PAST_PAPER", "USER_PRIVATE", "AI_GENERATED"}
LICENSE_STATUS = {"SELF_AUTHORED", "VERIFIED", "UNVERIFIED"}
QUESTION_TYPES = {"single_choice", "multi_choice", "fill_blank", "short_answer", "subjective"}
SCORING_VERSION = "p13-score-v1"

GLOSSARY = {
    "wind": "风；气流；缠绕", "renewable": "可再生的", "resilience": "韧性；恢复力",
    "significant": "显著的；重要的", "demonstrate": "证明；展示", "compensate": "补偿；弥补",
    "mitigate": "缓解；减轻", "inevitable": "不可避免的", "infrastructure": "基础设施",
    "sustainable": "可持续的", "evidence": "证据", "paragraph": "段落", "inference": "推断",
    "attitude": "态度", "detail": "细节",
}

WRITING_PROMPTS = [
    {"id": "wp-cet4-campus", "title": "Campus Green Initiative", "system_id": "CET4", "exam": "四级写作（原创模拟题）",
     "requirements": ["Write a short notice for a campus green initiative.", "State the purpose, two activities and how to join.",
                      "Use your own words; do not copy a model essay."], "min_words": 80, "time_limit_sec": 1800,
     "source_type": "ORIGINAL_MOCK", "license_status": "SELF_AUTHORED", "source_note": "WordFlow P13 原创模拟题；非历年真题"},
    {"id": "wp-kaoyan1-technology", "title": "Technology and Daily Life", "system_id": "KAOYAN_1",
     "exam": "考研英语一写作（原创模拟题）",
     "requirements": ["Describe the chart in your own words (two data points).", "Explain the likely reasons.",
                      "Give a balanced conclusion; no official score is implied."], "min_words": 160, "time_limit_sec": 2400,
     "source_type": "ORIGINAL_MOCK", "license_status": "SELF_AUTHORED", "source_note": "WordFlow P13 原创模拟题；非历年真题"},
]

SPEAKING_SCENARIOS = [
    {"id": "sp-library", "title": "At the Library", "level": "A2", "mode": "dialogue",
     "opening": "Librarian: Hello! How can I help you today?", "prompt": "Ask about borrowing a book and explain what you need.",
     "source_type": "ORIGINAL_MOCK", "license_status": "SELF_AUTHORED"},
    {"id": "sp-reading", "title": "Read Aloud: Wind Energy", "level": "B1", "mode": "read",
     "opening": "Wind power is a renewable source of energy that can reduce carbon emissions.",
     "prompt": "Read the sentence aloud, then compare your transcript with the original.",
     "source_type": "ORIGINAL_MOCK", "license_status": "SELF_AUTHORED"},
    {"id": "sp-interview", "title": "Speaking Interview", "level": "B1", "mode": "dialogue",
     "opening": "Interviewer: Could you describe a skill you want to improve?", "prompt": "Answer with a reason and an example.",
     "source_type": "ORIGINAL_MOCK", "license_status": "SELF_AUTHORED"},
]

AI_DISCLAIMER = "AI 练习反馈，非官方考试分数，也不构成官方解析。"
TEXT_ONLY_DISCLAIMER = "仅基于文本转写内容评价表达；未接入真实声学评估服务，不报告发音或音素分数。"


def biz(code: int, message: str, status: int = 422) -> AppBusinessError:
    return AppBusinessError(code, message, status)


def now_ms() -> int:
    return int(datetime.now(timezone.utc).timestamp() * 1000)


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def uid(prefix: str) -> str:
    return f"{prefix}-{uuid.uuid4().hex[:12]}"


def data_root() -> Path:
    raw = Path(settings.p13_data_dir)
    if not raw.is_absolute():
        raw = Path(__file__).resolve().parents[3] / raw
    root = raw.resolve()
    root.mkdir(parents=True, exist_ok=True)
    return root


def _read(name: str, default: dict) -> dict:
    path = data_root() / name
    if not path.exists():
        return copy.deepcopy(default)
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        raise biz(50013, f"P13 数据文件损坏：{name}", 500) from exc


def _write(name: str, payload: dict) -> None:
    path = data_root() / name
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, path)


def _audit(container: dict, actor: str, action: str, **extra: Any) -> None:
    item = {"at": now_iso(), "actor": str(actor), "action": action}
    item.update(extra)
    container.setdefault("audits", []).append(item)
    if len(container["audits"]) > 5000:
        container["audits"] = container["audits"][-5000:]


def norm_text(value: Any) -> str:
    return " ".join(str(value or "").strip().lower().split())


def round2(value: Any) -> float:
    return float(Decimal(str(value)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP))


def content_hash(content: dict) -> str:
    return hashlib.sha256(json.dumps(content, ensure_ascii=False, sort_keys=True).encode("utf-8")).hexdigest()[:20]


def _require_role(user: Any, roles: set[str]) -> None:
    if str(getattr(user, "role", "")) not in roles:
        raise biz(40313, "当前账号无权执行该操作。", 403)


def _actor_id(user: Any) -> str:
    return str(user.id)


# ====================================================================== papers
def _papers_db() -> dict:
    db = _read("papers.json", {"schema_version": 1, "papers": {}, "audits": [], "imports": {}})
    for k, v in (("papers", {}), ("audits", []), ("imports", {})):
        db.setdefault(k, copy.deepcopy(v))
    return db


def _paper_content(payload: dict, *, source_type: str | None = None, license_status: str | None = None,
                   visibility: str = "private", import_mode: bool = False) -> dict:
    if not isinstance(payload, dict):
        raise biz(42230, "试卷内容必须是 JSON 对象。")
    title = str(payload.get("title") or "").strip()
    if not title:
        raise biz(42230, "试卷标题不能为空。")
    system_id = str(payload.get("system_id") or "GENERAL").upper()
    if system_id not in SYSTEM_IDS:
        raise biz(42230, f"未知考试体系：{system_id}。")
    src = source_type or str(payload.get("source_type") or ("USER_PRIVATE" if visibility == "private" else "ORIGINAL_MOCK")).upper()
    if src not in SOURCE_TYPES:
        raise biz(42230, f"未知题目来源类型：{src}。")
    if visibility == "private":
        src = "USER_PRIVATE"
    lic = license_status or str(payload.get("license_status") or ("UNVERIFIED" if visibility == "private" else "SELF_AUTHORED")).upper()
    if lic not in LICENSE_STATUS:
        raise biz(42230, f"未知授权状态：{lic}。")
    year = payload.get("year")
    if year not in (None, ""):
        try:
            year = int(year)
        except Exception as exc:
            raise biz(42230, "年份必须是整数或留空。") from exc
        if year < 1900 or year > 2100:
            raise biz(42230, "年份超出合理范围。")
    else:
        year = None
    sections_in = payload.get("sections")
    if not isinstance(sections_in, list) or not sections_in:
        raise biz(42231, "试卷至少需要一个部分。")
    sections: list[dict] = []
    seen_qids: set[str] = set()
    seen_stems: dict[str, str] = {}
    warnings: list[str] = []
    for s_idx, sec in enumerate(sections_in):
        if not isinstance(sec, dict):
            raise biz(42231, "试卷部分格式错误。")
        stitle = str(sec.get("title") or "").strip() or f"Part {s_idx + 1}"
        passage = sec.get("passage")
        paragraphs: list[str] = []
        passage_out: dict | None = None
        if isinstance(passage, dict):
            raw_paras = passage.get("paragraphs")
            if isinstance(raw_paras, str):
                raw_paras = [p for p in raw_paras.split("\n") if p.strip()]
            if not isinstance(raw_paras, list):
                raise biz(42231, f"{stitle} 的阅读原文格式错误。")
            paragraphs = [str(p).strip() for p in raw_paras if str(p).strip()]
            if not paragraphs:
                raise biz(42231, f"{stitle} 的阅读原文为空。")
            passage_out = {"id": str(passage.get("id") or uid("psg")), "title": str(passage.get("title") or stitle),
                           "paragraphs": paragraphs}
        qs_in = sec.get("questions")
        if not isinstance(qs_in, list) or not qs_in:
            raise biz(42231, f"{stitle} 至少需要一道题。")
        questions: list[dict] = []
        for q in qs_in:
            if not isinstance(q, dict):
                raise biz(42231, "题目必须是对象。")
            qid = str(q.get("id") or uid("q"))
            if not re.match(r"^[A-Za-z0-9_-]{1,64}$", qid) or qid in seen_qids:
                raise biz(42232, f"题目 ID 缺失、非法或重复：{qid}。")
            qtype = str(q.get("type") or "single_choice")
            if qtype not in QUESTION_TYPES:
                raise biz(42232, f"题目 {qid} 题型不支持：{qtype}。")
            stem = str(q.get("stem") or "").strip()
            if not stem:
                raise biz(42232, f"题目 {qid} 缺少题干。")
            stem_norm = norm_text(stem)
            if stem_norm in seen_stems:
                warnings.append(f"题目 {qid} 与 {seen_stems[stem_norm]} 题干重复，请人工复核。")
            seen_stems[stem_norm] = qid
            try:
                score = round2(q.get("score", 2.0))
            except Exception as exc:
                raise biz(42232, f"题目 {qid} 分值非法。") from exc
            if score <= 0 or score > 100:
                raise biz(42232, f"题目 {qid} 分值须在 0–100 之间。")
            options_out: list[dict] = []
            if qtype in ("single_choice", "multi_choice"):
                raw_opts = q.get("options")
                if not isinstance(raw_opts, list) or len(raw_opts) < 2:
                    raise biz(42232, f"选择题 {qid} 至少需要两个选项。")
                keys: set[str] = set()
                texts: set[str] = set()
                for opt in raw_opts:
                    if isinstance(opt, dict):
                        key = str(opt.get("key") or opt.get("label") or "").strip().upper()
                        text = str(opt.get("text") or "").strip()
                    else:
                        raw = str(opt).strip()
                        m = re.match(r"^([A-Ha-h])[.．、)）:：]\s*(.+)$", raw)
                        key, text = (m.group(1).upper(), m.group(2).strip()) if m else ("", raw)
                    if not re.match(r"^[A-H]$", key) or not text:
                        raise biz(42232, f"题目 {qid} 选项缺少字母或内容。")
                    if key in keys:
                        raise biz(42232, f"题目 {qid} 选项字母重复：{key}。")
                    if norm_text(text) in texts:
                        raise biz(42232, f"题目 {qid} 存在重复选项内容。")
                    keys.add(key)
                    texts.add(norm_text(text))
                    options_out.append({"key": key, "text": text})
            raw_ans = q.get("correct_answer")
            blanks_out: list[dict] = []
            if qtype == "single_choice":
                ans_val: Any = str(raw_ans or "").strip().upper()
                if ans_val and ans_val not in {o["key"] for o in options_out}:
                    raise biz(42233, f"题目 {qid} 答案错位：{ans_val} 不在选项 {', '.join(o['key'] for o in options_out)} 中。")
                if not ans_val:
                    ans_val = ""
                has_ans = bool(ans_val)
            elif qtype == "multi_choice":
                if isinstance(raw_ans, str):
                    parts = [p.strip().upper() for p in re.split(r"[,，\s|]+", raw_ans) if p.strip()]
                elif isinstance(raw_ans, list):
                    parts = [str(p).strip().upper() for p in raw_ans if str(p).strip()]
                else:
                    parts = []
                if len(set(parts)) != len(parts):
                    raise biz(42233, f"题目 {qid} 多选答案含重复选项。")
                if any(p not in {o["key"] for o in options_out} for p in parts):
                    raise biz(42233, f"题目 {qid} 答案错位：多选答案不在选项中。")
                ans_val = sorted(parts)
                has_ans = bool(ans_val)
            elif qtype == "fill_blank":
                blanks_in = q.get("blanks")
                if blanks_in is not None:
                    if not isinstance(blanks_in, list) or not blanks_in:
                        raise biz(42232, f"填空题 {qid} 的空位配置无效。")
                    for b in blanks_in:
                        accepted = b.get("accepted") if isinstance(b, dict) else None
                        if isinstance(accepted, str):
                            accepted = [accepted]
                        if isinstance(accepted, list):
                            accepted = [str(x).strip() for x in accepted if str(x).strip()]
                        if not isinstance(accepted, list) or not accepted:
                            accepted = []
                        bscore = round2(b.get("score", 0)) if isinstance(b, dict) else 0
                        blanks_out.append({"accepted": accepted, "score": bscore if bscore > 0 else round2(score / len(blanks_in))})
                    score = round2(sum(b["score"] for b in blanks_out))
                else:
                    if isinstance(raw_ans, str):
                        q_values = [x.strip() for x in raw_ans.split("|")] if raw_ans.strip() else []
                    elif isinstance(raw_ans, list):
                        q_values = [str(x).strip() for x in raw_ans if str(x).strip()]
                    else:
                        q_values = []
                    if q_values:
                        blanks_out = [{"accepted": [v], "score": round2(score / len(q_values))} for v in q_values]
                        score = round2(sum(b["score"] for b in blanks_out))
                ans_val = blanks_out
                has_ans = bool(blanks_out)
            elif qtype == "short_answer":
                if isinstance(raw_ans, list):
                    ans_val = [str(x).strip() for x in raw_ans if str(x).strip()]
                else:
                    s = str(raw_ans or "").strip()
                    ans_val = [s] if s else []
                has_ans = bool(ans_val)
            else:
                ans_val = ""
                has_ans = False
            status_in = str(q.get("answer_status") or "").strip().lower()
            if has_ans:
                if src == "USER_PRIVATE":
                    if status_in == "practice_key" or (not import_mode and status_in in ("verified", "official_verified")):
                        answer_status = "practice_key"
                    else:
                        answer_status = "unverified"
                elif status_in in ("verified", "practice_key", "official_verified"):
                    answer_status = status_in
                elif src == "ORIGINAL_MOCK":
                    answer_status = "verified"
                else:
                    answer_status = "unverified"
            else:
                answer_status = "unverified"
            explanation = str(q.get("explanation") or "").strip()
            ex_status = str(q.get("explanation_status") or ("verified" if explanation and answer_status in ("verified", "practice_key", "official_verified") else "pending_review"))
            if ex_status not in ("verified", "pending_review"):
                ex_status = "pending_review"
            knowledge = str(q.get("knowledge_point") or "").strip()
            try:
                difficulty = int(q.get("difficulty", 3))
            except Exception:
                difficulty = 3
            difficulty = max(1, min(5, difficulty))
            evidence = q.get("evidence")
            evidence_out: dict | None = None
            evidence_status = "pending_evidence" if paragraphs else "none"
            if isinstance(evidence, dict):
                try:
                    pidx = int(evidence.get("paragraph"))
                except Exception as exc:
                    raise biz(42234, f"题目 {qid} 证据段落序号无效。") from exc
                if pidx < 0 or (paragraphs and pidx >= len(paragraphs)):
                    raise biz(42234, f"题目 {qid} 证据段落 {pidx} 超出原文范围。")
                quote = str(evidence.get("quote") or "").strip()
                if quote and paragraphs and quote in paragraphs[pidx]:
                    evidence_status = "verified"
                    evidence_out = {"paragraph": pidx, "quote": quote}
                else:
                    evidence_status = "pending_evidence"
                    evidence_out = {"paragraph": pidx, "quote": ""}
            q_out: dict[str, Any] = {
                "id": qid, "type": qtype, "stem": stem, "options": options_out, "correct_answer": ans_val,
                "score": score, "knowledge_point": knowledge, "difficulty": difficulty,
                "explanation": explanation, "explanation_status": ex_status,
                "answer_status": answer_status, "evidence": evidence_out, "evidence_status": evidence_status,
                "source_type": src,
            }
            if qtype == "fill_blank":
                q_out["blanks"] = ans_val
                q_out["correct_answer"] = [b["accepted"][0] if b["accepted"] else "" for b in ans_val]
            if qtype == "short_answer":
                q_out["correct_answer"] = ans_val
            seen_qids.add(qid)
            questions.append(q_out)
        sections.append({"id": str(sec.get("id") or uid("sec")), "type": str(sec.get("type") or "READING").upper(),
                         "title": stitle, "passage": passage_out, "questions": questions})
    total_score = round2(sum(q["score"] for s in sections for q in s["questions"]))
    return {
        "title": title, "system_id": system_id, "year": year, "source_type": src, "license_status": lic,
        "source_note": str(payload.get("source_note") or "").strip(),
        "authorization_note": str(payload.get("authorization_note") or "").strip(),
        "duration_min": max(1, int(payload.get("duration_min") or SYSTEM_MAP[system_id]["default_duration_min"])),
        "total_score": total_score, "sections": sections, "warnings": warnings,
        "exam_name": SYSTEM_MAP[system_id]["name"],
    }


def _dup_hashes(content: dict) -> list[str]:
    hashes = [content_hash(content)]
    for target in ("practice_key", "unverified"):
        variant = copy.deepcopy(content)
        changed = False
        for sec in variant.get("sections", []):
            for q in sec.get("questions", []):
                if q.get("correct_answer") not in ("", [], None) and q.get("answer_status") in ("practice_key", "unverified"):
                    if q.get("answer_status") != target:
                        q["answer_status"] = target
                        changed = True
        if changed:
            hashes.append(content_hash(variant))
    return hashes


def _find_duplicate(db: dict, chash: str | list[str] | set[str], owner_id: str | None, exclude_id: str | None = None) -> str | None:
    wanted = {chash} if isinstance(chash, str) else set(chash)
    for pid, paper in db["papers"].items():
        if pid == exclude_id:
            continue
        if owner_id is not None and paper.get("owner_id") not in (None, owner_id):
            continue
        for v in paper.get("versions", []):
            if v.get("hash") in wanted:
                return pid
    return None


def _version_of(paper: dict, version: int) -> dict:
    for v in paper["versions"]:
        if int(v["version"]) == int(version):
            return v
    raise biz(40412, "指定试卷版本不存在。", 404)


def _visible_paper(db: dict, paper_id: str, user: Any, *, study: bool = False) -> dict:
    paper = db["papers"].get(paper_id)
    if not paper:
        raise biz(40411, "试卷不存在。", 404)
    uid_s = _actor_id(user)
    if paper["visibility"] == "private":
        if paper.get("owner_id") != uid_s:
            raise biz(40413, "试卷不存在或无权访问。", 404)
        return paper
    if study and not paper.get("published_version"):
        raise biz(40414, "试卷尚未发布。", 404)
    return paper


def _summary(paper: dict, version: int | None = None, viewer: Any = None) -> dict:
    ver_no = version or paper.get("published_version") or paper.get("current_version") or 1
    ver = _version_of(paper, ver_no)
    content = ver["content"]
    qs = [q for s in content["sections"] for q in s["questions"]]
    return {
        "id": paper["id"], "title": content["title"], "system_id": content["system_id"],
        "exam_name": content.get("exam_name", ""), "year": content.get("year"),
        "source_type": content["source_type"], "license_status": content["license_status"],
        "source_note": content.get("source_note", ""), "authorization_note": content.get("authorization_note", ""),
        "visibility": paper["visibility"], "owner_id": paper.get("owner_id"), "status": paper["status"],
        "current_version": paper["current_version"], "published_version": paper.get("published_version"),
        "duration_min": content["duration_min"], "total_score": content["total_score"],
        "question_count": len(qs), "total_questions": len(qs),
        "has_reading": any(s["type"] == "READING" for s in content["sections"]),
        "sections": [{"id": s["id"], "type": s["type"], "title": s["title"], "question_count": len(s["questions"])}
                     for s in content["sections"]],
        "answer_complete": sum(1 for q in qs if q["answer_status"] in ("verified", "practice_key", "official_verified")),
        "explanation_complete": sum(1 for q in qs if q["explanation_status"] == "verified"),
        "created_at": paper["created_at"], "updated_at": paper["updated_at"], "version_hash": ver["hash"],
        "is_owner": bool(viewer is not None and paper.get("owner_id") == _actor_id(viewer)),
    }


def list_papers(user: Any) -> list[dict]:
    db = _papers_db()
    role = str(getattr(user, "role", ""))
    out: list[dict] = []
    for paper in db["papers"].values():
        if paper["visibility"] == "private" and paper.get("owner_id") != _actor_id(user):
            continue
        if paper["visibility"] == "public" and not paper.get("published_version") and role not in ("content_editor", "reviewer", "admin"):
            continue
        out.append(_summary(paper, viewer=user))
    return sorted(out, key=lambda x: x["updated_at"], reverse=True)


def admin_list_papers(user: Any) -> list[dict]:
    _require_role(user, {"content_editor", "reviewer", "admin"})
    db = _papers_db()
    return [_summary(p, viewer=user) for p in sorted(db["papers"].values(), key=lambda x: x["updated_at"], reverse=True)]


def get_paper(paper_id: str, user: Any, version: int | None = None) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "public" and not paper.get("published_version") and role not in ("content_editor", "reviewer", "admin"):
        raise biz(40414, "试卷尚未发布。", 404)
    if paper["visibility"] == "public" and role not in ("content_editor", "reviewer", "admin"):
        ver_no = paper["published_version"]
        if version and int(version) != int(ver_no):
            raise biz(40414, "学生只能读取已发布版本。", 404)
    else:
        ver_no = version or paper["current_version"]
    ver = _version_of(paper, ver_no or paper["current_version"])
    return _summary(paper, ver["version"], viewer=user) | {"content": ver["content"], "versions_count": len(paper["versions"])}


def _new_paper_record(pid: str, content: dict, visibility: str, owner_id: str | None, version: int = 1,
                      note: str = "") -> dict:
    ts = now_iso()
    return {
        "id": pid, "visibility": visibility, "owner_id": owner_id,
        "status": "private" if visibility == "private" else "draft",
        "current_version": version, "published_version": version if visibility == "private" else None,
        "versions": [{"version": version, "content": content, "hash": content_hash(content), "created_at": ts,
                      "created_by": owner_id or "system", "note": note}],
        "submitted_by": None, "approved_by": None, "created_at": ts, "updated_at": ts,
    }


def create_paper(user: Any, payload: dict, visibility: str = "private") -> dict:
    visibility = "public" if visibility == "public" else "private"
    role = str(getattr(user, "role", ""))
    if visibility == "public" and role not in ("content_editor", "admin"):
        raise biz(40314, "仅内容编辑或管理员可创建公共试卷。", 403)
    content = _paper_content(payload, visibility=visibility)
    db = _papers_db()
    ch = content_hash(content)
    dup = _find_duplicate(db, ch, None if visibility == "public" else _actor_id(user))
    if dup:
        raise biz(40913, f"检测到重复试卷（内容指纹与 {dup} 相同），未保存。", 409)
    pid = str(payload.get("id") or ("pub-" if visibility == "public" else "priv-") + uuid.uuid4().hex[:12])
    if pid in db["papers"]:
        raise biz(40914, "试卷编号已存在。", 409)
    owner_id = _actor_id(user) if visibility == "private" else None
    paper = _new_paper_record(pid, content, visibility, owner_id)
    db["papers"][pid] = paper
    _audit(db, _actor_id(user), "paper.create", paper_id=pid, visibility=visibility)
    _write("papers.json", db)
    return _summary(paper, viewer=user) | {"content": content}


def _prepare_publish(db: dict, paper: dict, version_no: int) -> dict:
    ver = _version_of(paper, version_no)
    content = ver["content"]
    if paper["visibility"] == "private":
        return content
    if content["source_type"] in ("USER_PRIVATE", "AI_GENERATED"):
        raise biz(42240, "私有导入或 AI 生成内容不得进入公共题库，请转为已审核的原创模拟题。")
    if content["source_type"] == "OFFICIAL_PAST_PAPER":
        if content["license_status"] != "VERIFIED" or not content["authorization_note"]:
            raise biz(42241, "真题缺少可核实的授权依据，禁止发布到公共题库。")
    if content["source_type"] == "ORIGINAL_MOCK" and content["license_status"] not in ("SELF_AUTHORED", "VERIFIED"):
        raise biz(42241, "公共原创题缺少授权/自有声明，禁止发布。")
    ch = content_hash(content)
    for pid, other in db["papers"].items():
        if pid == paper["id"] or other["visibility"] != "public":
            continue
        for v in other["versions"]:
            if v["version"] == other.get("published_version") and v["hash"] == ch:
                raise biz(40915, f"公共题库已存在相同试卷：{pid}。", 409)
    return content


def update_paper(paper_id: str, user: Any, body: dict) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "public":
        if role not in ("content_editor", "admin") and paper.get("owner_id") != _actor_id(user):
            raise biz(40315, "无权编辑该公共试卷。", 403)
        if paper["status"] in ("pending_review", "approved"):
            raise biz(40916, "试卷正在审核中，请等待审核结果。", 409)
    base = int(body.get("base_version") or paper["current_version"])
    if base != paper["current_version"]:
        raise biz(40917, "试卷已被其他用户更新，请刷新后再编辑。", 409)
    current = _version_of(paper, paper["current_version"])["content"]
    merged = copy.deepcopy(current)
    for key in ("title", "system_id", "year", "source_note", "authorization_note", "duration_min", "sections",
                "license_status", "source_type"):
        if key in body:
            merged[key] = body[key]
    new_version = paper["current_version"] + 1
    content = _paper_content(merged, source_type=merged.get("source_type"), license_status=merged.get("license_status"),
                             visibility=paper["visibility"])
    ch = content_hash(content)
    dup = _find_duplicate(db, ch, None if paper["visibility"] == "public" else _actor_id(user), exclude_id=paper_id)
    if dup:
        raise biz(40913, f"修改后的试卷与其他试卷重复：{dup}。", 409)
    ts = now_iso()
    paper["versions"].append({"version": new_version, "content": content, "hash": ch, "created_at": ts,
                              "created_by": _actor_id(user), "note": str(body.get("note") or "")[:300]})
    paper["current_version"] = new_version
    paper["updated_at"] = ts
    if paper["visibility"] == "private":
        paper["published_version"] = new_version
        paper["status"] = "private"
    else:
        paper["status"] = "draft"
        paper["approved_by"] = None
        paper["submitted_by"] = None
    _audit(db, _actor_id(user), "paper.update", paper_id=paper_id, version=new_version)
    _write("papers.json", db)
    return _summary(paper, viewer=user) | {"content": content}


def submit_paper(paper_id: str, user: Any) -> dict:
    _require_role(user, {"content_editor", "admin"})
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    if paper["visibility"] != "public":
        raise biz(42242, "私有试卷无需提交公共审核。")
    if paper["status"] not in ("draft", "rejected"):
        raise biz(40918, f"当前状态 {paper['status']} 不能提交审核。", 409)
    paper["status"] = "pending_review"
    paper["submitted_by"] = _actor_id(user)
    paper["updated_at"] = now_iso()
    _audit(db, _actor_id(user), "paper.submit", paper_id=paper_id, version=paper["current_version"])
    _write("papers.json", db)
    return _summary(paper, viewer=user)


def review_paper(paper_id: str, user: Any, decision: str) -> dict:
    _require_role(user, {"reviewer", "admin"})
    if decision not in ("approve", "reject"):
        raise biz(42243, "审核动作必须是 approve 或 reject。")
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    if paper["visibility"] != "public" or paper["status"] != "pending_review":
        raise biz(40919, "试卷不在待审核状态。", 409)
    if paper.get("submitted_by") == _actor_id(user):
        raise biz(40316, "不能审核自己提交的试卷。", 403)
    if decision == "approve":
        _prepare_publish(db, paper, paper["current_version"])
        paper["status"] = "approved"
        paper["approved_by"] = _actor_id(user)
    else:
        paper["status"] = "rejected"
    paper["updated_at"] = now_iso()
    _audit(db, _actor_id(user), f"paper.{decision}", paper_id=paper_id, version=paper["current_version"])
    _write("papers.json", db)
    return _summary(paper, viewer=user)


def publish_paper(paper_id: str, user: Any) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "private":
        paper["published_version"] = paper["current_version"]
        paper["status"] = "private"
    else:
        _require_role(user, {"reviewer", "admin"})
        if paper["status"] not in ("approved", "published", "offline"):
            raise biz(40920, "试卷须先审核通过才能发布。", 409)
        if paper["status"] in ("approved", "offline") and paper.get("approved_by") != _actor_id(user) and role != "admin":
            raise biz(40317, "仅审核通过该版本的审核员或管理员可发布。", 403)
        _prepare_publish(db, paper, paper["current_version"])
        paper["published_version"] = paper["current_version"]
        paper["status"] = "published"
    paper["updated_at"] = now_iso()
    _audit(db, _actor_id(user), "paper.publish", paper_id=paper_id, version=paper["current_version"])
    _write("papers.json", db)
    return _summary(paper, viewer=user) | {"content": _version_of(paper, paper["current_version"])["content"]}


def unpublish_paper(paper_id: str, user: Any, body: dict | None = None) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    if paper["visibility"] == "public":
        _require_role(user, {"reviewer", "admin"})
    if not paper.get("published_version"):
        raise biz(40923, "试卷当前未发布，无需下架。", 409)
    old = paper["published_version"]
    paper["published_version"] = None
    paper["status"] = "offline"
    paper["updated_at"] = now_iso()
    paper["offline_reason"] = str((body or {}).get("reason") or "下架")[:200]
    _audit(db, _actor_id(user), "paper.unpublish", paper_id=paper_id, version=old, reason=paper["offline_reason"])
    _write("papers.json", db)
    return _summary(paper, viewer=user) | {"unpublished_from": old}


def rollback_paper(paper_id: str, user: Any, body: dict) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    if paper["visibility"] == "public":
        _require_role(user, {"reviewer", "admin"})
    try:
        src_ver = int(body.get("version"))
    except Exception as exc:
        raise biz(42245, "rollback 需要有效的历史 version。") from exc
    old = _version_of(paper, src_ver)
    content = copy.deepcopy(old["content"])
    new_no = paper["current_version"] + 1
    # Re-check license/source gates at rollback time: revoked/unauthorized content cannot re-enter public pool.
    paper["current_version"] = new_no
    paper["versions"].append({"version": new_no, "content": content, "hash": content_hash(content),
                              "created_at": now_iso(), "created_by": _actor_id(user),
                              "note": str(body.get("note") or f"rollback to v{src_ver}")[:200]})
    try:
        if paper["visibility"] == "public":
            _prepare_publish(db, paper, new_no)
    except Exception:
        paper["current_version"] -= 1
        paper["versions"].pop()
        raise
    paper["published_version"] = new_no
    paper["status"] = "published" if paper["visibility"] == "public" else "private"
    paper["approved_by"] = _actor_id(user) if paper["visibility"] == "public" else paper.get("approved_by")
    paper["updated_at"] = now_iso()
    _audit(db, _actor_id(user), "paper.rollback", paper_id=paper_id, from_version=src_ver, new_version=new_no)
    _write("papers.json", db)
    return _summary(paper, viewer=user) | {"content": content, "rolled_back_to": src_ver, "new_version": new_no}


def paper_versions(paper_id: str, user: Any) -> list[dict]:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "public" and role not in ("content_editor", "reviewer", "admin"):
        raise biz(40413, "试卷不存在或无权访问。", 404)
    return [{"version": v["version"], "hash": v["hash"], "created_at": v["created_at"], "created_by": v["created_by"],
             "note": v.get("note", ""), "is_current": v["version"] == paper["current_version"],
             "is_published": v["version"] == paper.get("published_version")} for v in paper["versions"]]


def paper_diff(paper_id: str, user: Any, frm: int, to: int) -> dict:
    db = _papers_db()
    paper = _visible_paper(db, paper_id, user)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "public" and role not in ("content_editor", "reviewer", "admin"):
        raise biz(40413, "试卷不存在或无权访问。", 404)
    a, b = _version_of(paper, frm)["content"], _version_of(paper, to)["content"]
    a_text = json.dumps(a, ensure_ascii=False, indent=2).splitlines()
    b_text = json.dumps(b, ensure_ascii=False, indent=2).splitlines()
    diff = list(difflib.unified_diff(a_text, b_text, fromfile=f"v{frm}", tofile=f"v{to}", n=2))
    a_q = {q["id"]: q for s in a["sections"] for q in s["questions"]}
    b_q = {q["id"]: q for s in b["sections"] for q in s["questions"]}
    return {"from": frm, "to": to, "added_questions": sorted(set(b_q) - set(a_q)),
            "removed_questions": sorted(set(a_q) - set(b_q)),
            "changed_questions": sorted(q for q in set(a_q) & set(b_q) if a_q[q] != b_q[q]),
            "title_changed": a["title"] != b["title"], "diff": diff[:400]}


# ====================================================================== imports
def _parse_text_questions(text: str) -> dict:
    lines = [ln.rstrip() for ln in text.replace("\r\n", "\n").replace("\r", "\n").split("\n")]
    q_re = re.compile(r"^\s*(\d{1,3})[.．、)）]\s*(.+?)\s*$")
    opt_re = re.compile(r"(?:^|\s)([A-H])[.．、)）]\s+(?=\S)")
    ans_re = re.compile(r"^\s*(?:答案|Answer|Key)\s*[:：]\s*(.+?)\s*$", re.I)
    exp_re = re.compile(r"^\s*(?:解析|Explanation)\s*[:：]\s*(.+?)\s*$", re.I)
    score_re = re.compile(r"^\s*(?:分值|Score)\s*[:：]\s*([0-9]+(?:\.[0-9]+)?)")
    passage_lines: list[str] = []
    questions: list[dict] = []
    i = 0
    while i < len(lines) and not q_re.match(lines[i]):
        passage_lines.append(lines[i])
        i += 1
    while i < len(lines):
        m = q_re.match(lines[i])
        if not m:
            i += 1
            continue
        qno = int(m.group(1))
        stem = m.group(2).strip()
        block: list[str] = []
        i += 1
        while i < len(lines) and not q_re.match(lines[i]):
            block.append(lines[i])
            i += 1
        joined = "\n".join(block)
        answer, explanation, score = "", "", 0.0
        for scan_line in joined.split("\n"):
            am, em, sm = ans_re.match(scan_line), exp_re.match(scan_line), score_re.match(scan_line)
            if am:
                answer = am.group(1).strip()
            elif em:
                explanation = em.group(1).strip()
            elif sm:
                score = float(sm.group(1))
        opts: list[dict] = []
        opt_matches = list(opt_re.finditer(joined))
        for oi, om in enumerate(opt_matches):
            end = opt_matches[oi + 1].start() if oi + 1 < len(opt_matches) else len(joined)
            raw_lines = joined[om.start():end].strip().split("\n")
            first = re.sub(r"^([A-H])[.．、)）]\s+", "", raw_lines[0].strip())
            kept = [first]
            for extra_line in raw_lines[1:]:
                if ans_re.match(extra_line) or exp_re.match(extra_line) or score_re.match(extra_line):
                    break
                if extra_line.strip():
                    kept.append(extra_line.strip())
            opts.append({"key": om.group(1), "text": " ".join(kept).strip()})
        stem_block = joined[:opt_matches[0].start()] if opt_matches else joined
        clean_stem_lines = []
        for ln in stem_block.split("\n"):
            am, em, sm = ans_re.match(ln), exp_re.match(ln), score_re.match(ln)
            if am:
                answer = am.group(1).strip()
            elif em:
                explanation = em.group(1).strip()
            elif sm:
                score = float(sm.group(1))
            else:
                clean_stem_lines.append(ln)
        stem_clean = "\n".join(x for x in clean_stem_lines if x.strip()).strip()
        stem_full = (stem + ("\n" + stem_clean if stem_clean else "")).strip()
        qtype = "single_choice" if opts else ("short_answer" if answer else "subjective")
        correct: Any = answer.upper() if qtype == "single_choice" else (answer if qtype == "short_answer" else "")
        if qtype == "single_choice" and answer and ("," in answer or " " in answer.strip()):
            qtype = "multi_choice"
            correct = [x.strip().upper() for x in re.split(r"[,，\s]+", answer) if x.strip()]
        questions.append({"id": f"q{qno}", "type": qtype, "stem": stem_full, "options": opts,
                          "correct_answer": correct, "score": score or 2.0, "knowledge_point": "", "difficulty": 3,
                          "explanation": explanation, "answer_status": "unverified",
                          "explanation_status": "pending_review"})
    passage_text = "\n".join(passage_lines).strip()
    paragraphs = [p.strip() for p in re.split(r"\n\s*\n", passage_text) if p.strip()]
    if len(paragraphs) == 1 and "\n" in paragraphs[0]:
        paragraphs = [ln.strip() for ln in paragraphs[0].split("\n") if ln.strip()]
    return {"passage": {"title": "Imported passage", "paragraphs": paragraphs} if paragraphs else None,
            "questions": questions}


def _parse_import_file(filename: str, raw: bytes, base: dict) -> dict:
    lower = (filename or "").lower()
    if not raw:
        raise biz(42220, "导入文件为空，未保存任何题目。")
    if len(raw) > int(settings.p13_import_max_bytes):
        raise biz(41320, f"导入文件超过 {settings.p13_import_max_bytes // (1024 * 1024)}MB 上限，未保存任何题目。", 413)
    meta = {
        "title": str(base.get("title") or Path(filename or "imported").stem or "Imported Paper")[:160],
        "system_id": str(base.get("system_id") or "GENERAL").upper(),
        "year": int(base["year"]) if str(base.get("year") or "").strip() else None,
        "duration_min": int(base.get("duration_min") or 60),
    }
    warnings: list[str] = []
    payload = copy.deepcopy(meta)
    if lower.endswith(".json"):
        try:
            obj = json.loads(raw.decode("utf-8-sig"))
        except Exception as exc:
            raise biz(42220, "JSON 文件损坏或不是 UTF-8 JSON，未保存任何题目。") from exc
        if not isinstance(obj, dict):
            raise biz(42220, "JSON 试卷顶层必须是对象，未保存任何题目。")
        payload.update({k: v for k, v in obj.items() if k not in ("owner_id", "visibility")})
        if "sections" not in obj and ("questions" in obj or "passage" in obj):
            payload["sections"] = [{"type": "READING", "title": "Imported", "passage": obj.get("passage"),
                                    "questions": obj.get("questions", [])}]
    elif lower.endswith(".pdf"):
        try:
            import fitz
            doc = fitz.open(stream=raw, filetype="pdf")
            if doc.needs_pass:
                raise ValueError("加密 PDF 无法读取")
            if doc.page_count == 0:
                raise ValueError("PDF 没有页面")
            pages = [page.get_text("text") for page in doc]
            doc.close()
        except Exception as exc:
            raise biz(42221, f"PDF 文件损坏、加密或不支持：{exc}，未保存任何题目。") from exc
        text = "\n".join(pages)
        if not text.strip():
            raise biz(42221, "PDF 未提取到文本（可能是扫描件），请转为可复制文本或 JSON，未保存任何题目。")
        parsed = _parse_text_questions(text)
        if not parsed["questions"]:
            raise biz(42221, "PDF 未识别到编号题目（如 1. ...），未保存任何题目。")
        payload["sections"] = [{"type": "READING", "title": "PDF 导入", "passage": parsed["passage"],
                                "questions": parsed["questions"]}]
        warnings.append("PDF 为文本提取结果，请逐题确认题干、选项和答案。")
    elif lower.endswith(".docx"):
        try:
            import docx
            document = docx.Document(io.BytesIO(raw))
            paras = [p.text.strip() for p in document.paragraphs if p.text.strip()]
            for tbl in document.tables:
                for row in tbl.rows:
                    cells = [c.text.strip() for c in row.cells if c.text.strip()]
                    if cells:
                        paras.append(" ".join(cells))
        except Exception as exc:
            raise biz(42222, "DOCX 文件损坏或不是有效 Word 文档，未保存任何题目。") from exc
        if not paras:
            raise biz(42222, "DOCX 未提取到任何文本，未保存任何题目。")
        parsed = _parse_text_questions("\n".join(paras))
        if not parsed["questions"]:
            raise biz(42222, "DOCX 未识别到编号题目，未保存任何题目。")
        payload["sections"] = [{"type": "READING", "title": "DOCX 导入", "passage": parsed["passage"],
                                "questions": parsed["questions"]}]
        warnings.append("DOCX 为文本提取结果，请逐题确认题干、选项和答案。")
    else:
        raise biz(41520, "仅支持 JSON、PDF 或 DOCX 文件，未保存任何题目。", 415)
    payload["title"] = str(payload.get("title") or meta["title"])
    payload["system_id"] = str(payload.get("system_id") or meta["system_id"]).upper()
    raw_tag = hashlib.sha256(raw).hexdigest()[:10]
    for si, sec in enumerate(payload.get("sections") or []):
        if isinstance(sec, dict):
            sec.setdefault("id", f"sec-{raw_tag}-{si}")
            if isinstance(sec.get("passage"), dict):
                sec["passage"].setdefault("id", f"psg-{raw_tag}-{si}")
            for qi, item in enumerate(sec.get("questions") or []):
                if isinstance(item, dict):
                    item.setdefault("id", f"q-{raw_tag}-{si}-{qi}")
    content = _paper_content(payload, source_type="USER_PRIVATE", license_status="UNVERIFIED", visibility="private", import_mode=True)
    base_hash = content_hash(content)
    return {"content": content, "warnings": warnings + content.get("warnings", []), "hash": base_hash}


def _import_summary(content: dict) -> dict:
    qs = [q for s in content["sections"] for q in s["questions"]]
    return {"total": len(qs), "with_answer": sum(1 for q in qs if q["correct_answer"] not in ("", [], None)),
            "missing_answer": sum(1 for q in qs if q["correct_answer"] in ("", [], None)),
            "pending_explanation": sum(1 for q in qs if q["explanation_status"] != "verified"),
            "error_count": 0}


def preview_import(user: Any, filename: str, raw: bytes, base: dict) -> dict:
    parsed = _parse_import_file(filename, raw, base)
    db_check = _papers_db()
    dup = _find_duplicate(db_check, _dup_hashes(parsed["content"]), _actor_id(user))
    preview_id = uid("imp")
    entry = {"preview_id": preview_id, "owner_id": _actor_id(user), "filename": filename,
             "content": parsed["content"], "warnings": parsed["warnings"], "duplicate_of": dup,
             "hash": parsed["hash"], "created_at": now_iso()}
    with _LOCK:
        db = _papers_db()
        db["imports"][preview_id] = entry
        _audit(db, _actor_id(user), "paper.import.preview", filename=filename, preview_id=preview_id)
        _write("papers.json", db)
    return {"preview_id": preview_id, "filename": filename, "content": parsed["content"],
            "warnings": parsed["warnings"], "duplicate_of": dup, "hash": parsed["hash"],
            "validation_summary": _import_summary(parsed["content"])}


def update_import_preview(user: Any, preview_id: str, payload: dict) -> dict:
    with _LOCK:
        db = _papers_db()
        entry = db["imports"].get(preview_id)
        if not entry or entry["owner_id"] != _actor_id(user):
            raise biz(40415, "导入预览不存在或已过期。", 404)
        content = _paper_content(payload, source_type="USER_PRIVATE", license_status="UNVERIFIED", visibility="private", import_mode=True)
        entry["content"] = content
        entry["hash"] = content_hash(content)
        entry["duplicate_of"] = _find_duplicate(db, _dup_hashes(content), _actor_id(user))
        entry["warnings"] = content.get("warnings", [])
        db["imports"][preview_id] = entry
        _write("papers.json", db)
    return {"preview_id": preview_id, "content": content, "warnings": entry["warnings"],
            "duplicate_of": entry["duplicate_of"], "validation_summary": _import_summary(content)}


def confirm_import(user: Any, preview_id: str, body: dict) -> dict:
    with _LOCK:
        db = _papers_db()
        entry = db["imports"].get(preview_id)
        if not entry or entry["owner_id"] != _actor_id(user):
            raise biz(40415, "导入预览不存在或已过期。", 404)
        content = copy.deepcopy(entry["content"])
        if body.get("content"):
            content = _paper_content(body["content"], source_type="USER_PRIVATE", license_status="UNVERIFIED", visibility="private", import_mode=True)
        if body.get("confirm_answers"):
            for sec in content["sections"]:
                for q in sec["questions"]:
                    if q["answer_status"] == "unverified" and q["correct_answer"] not in ("", [], None):
                        q["answer_status"] = "practice_key"
        content["title"] = str(body.get("title") or content["title"])
        content = _paper_content(content, source_type="USER_PRIVATE", license_status="UNVERIFIED", visibility="private", import_mode=True)
        dup = _find_duplicate(db, _dup_hashes(content), _actor_id(user))
        if dup and not body.get("allow_duplicate"):
            raise biz(40913, f"检测到重复试卷（{dup}），未保存。", 409)
        pid = str(body.get("paper_id") or ("priv-" + uuid.uuid4().hex[:12]))
        if pid in db["papers"]:
            raise biz(40914, "试卷编号已存在。", 409)
        paper = _new_paper_record(pid, content, "private", _actor_id(user), note=f"import:{entry['filename']}")
        db["papers"][pid] = paper
        del db["imports"][preview_id]
        _audit(db, _actor_id(user), "paper.import.confirm", paper_id=pid, filename=entry["filename"])
        _write("papers.json", db)
    return _summary(paper, viewer=user) | {"content": content, "import_filename": entry["filename"]}


# ====================================================================== scoring
def _normalise_user_answer(q: dict, raw: Any) -> Any:
    if raw is None:
        return [] if q["type"] in ("multi_choice", "fill_blank", "short_answer") else ""
    if q["type"] == "multi_choice":
        if isinstance(raw, list):
            return sorted(str(x).strip().upper() for x in raw if str(x).strip())
        return sorted(x for x in re.split(r"[,，\s]+", str(raw).strip().upper()) if x)
    if q["type"] == "fill_blank":
        if isinstance(raw, list):
            return [str(x).strip() for x in raw]
        if not str(raw).strip():
            return []
        sep = "|" if "|" in str(raw) else "\t"
        return [x.strip() for x in str(raw).split(sep)]
    if q["type"] == "short_answer":
        return str(raw).strip()
    return str(raw).strip().upper() if q["type"] == "single_choice" else str(raw).strip()


def _score_question(q: dict, raw_answer: Any) -> dict:
    ua = _normalise_user_answer(q, raw_answer)
    empty = ua in ("", [], None)
    base = {"question_id": q["id"], "type": q["type"], "user_answer": ua, "correct_answer": q["correct_answer"],
            "knowledge_point": q.get("knowledge_point", ""), "max_score": q["score"], "awarded": 0.0,
            "answer_status": q.get("answer_status") or "unverified", "explanation_status": q.get("explanation_status") or "pending_review",
            "evidence_status": q.get("evidence_status") or "none", "is_correct": None,
            "explanation": q.get("explanation", ""), "evidence": q.get("evidence")}
    if empty:
        return base | {"status": "unanswered", "note": "未作答，不计错"}
    if q["type"] == "subjective":
        return base | {"status": "subjective_ungraded", "note": "主观题未自动评分，不判错"}
    if q["answer_status"] not in ("verified", "practice_key", "official_verified"):
        return base | {"status": "pending_review", "note": "缺可靠答案或答案未核实，不自动判错"}
    max_score = Decimal(str(q["score"]))
    if q["type"] == "single_choice":
        ok = str(ua).upper() == str(q["correct_answer"]).upper()
        return base | {"status": "correct" if ok else "wrong", "is_correct": ok,
                       "awarded": round2(max_score) if ok else 0.0}
    if q["type"] == "multi_choice":
        correct = set(q["correct_answer"] or [])
        selected = set(ua or [])
        if not correct:
            return base | {"status": "pending_review", "note": "缺可靠答案，不自动判错"}
        if selected == correct:
            return base | {"status": "correct", "is_correct": True, "awarded": round2(max_score)}
        hit = selected & correct
        if hit and not (selected - correct):
            awarded = round2(max_score * Decimal(len(hit)) / Decimal(len(correct)))
            return base | {"status": "partial", "is_correct": False, "awarded": awarded,
                           "note": f"部分得分：选对 {len(hit)}/{len(correct)} 项且无错选"}
        return base | {"status": "wrong", "is_correct": False, "awarded": 0.0}
    if q["type"] == "fill_blank":
        blanks = q.get("blanks") or []
        if not blanks:
            return base | {"status": "pending_review", "note": "缺可靠答案，不自动判错"}
        answers = ua if isinstance(ua, list) else [ua]
        awarded = Decimal("0")
        hits = 0
        for idx, b in enumerate(blanks):
            given = norm_text(answers[idx] if idx < len(answers) else "")
            accepted = {norm_text(x) for x in b.get("accepted", []) if norm_text(x)}
            if given and given in accepted:
                awarded += Decimal(str(b["score"]))
                hits += 1
        awarded = Decimal(str(round2(awarded)))
        if hits == len(blanks):
            return base | {"status": "correct", "is_correct": True, "awarded": float(awarded)}
        if hits > 0:
            return base | {"status": "partial", "is_correct": False, "awarded": float(awarded),
                           "note": f"部分得分：答对 {hits}/{len(blanks)} 空"}
        return base | {"status": "wrong", "is_correct": False, "awarded": 0.0}
    if q["type"] == "short_answer":
        accepted = q["correct_answer"] if isinstance(q["correct_answer"], list) else [q["correct_answer"]]
        ok = norm_text(ua) in {norm_text(x) for x in accepted if norm_text(x)}
        return base | {"status": "correct" if ok else "wrong", "is_correct": ok,
                       "awarded": round2(max_score) if ok else 0.0}
    return base | {"status": "pending_review", "note": "未支持的题型，不自动判分"}


def score_snapshot(snapshot: dict, order: list[dict], answers: dict) -> dict:
    qmap = {q["id"]: q for s in snapshot["sections"] for q in s["questions"]}
    items: list[dict] = []
    for ref in order:
        q = qmap[ref["question_id"]]
        item = _score_question(q, answers.get(q["id"]))
        item["stem"] = q["stem"]
        item["section_type"] = ref.get("section_type", "")
        item["options"] = q.get("options", [])
        items.append(item)
    raw_total = sum(Decimal(str(x["awarded"])) for x in items)
    auto_max = Decimal("0")
    for q in qmap.values():
        if q["type"] == "subjective" or q["answer_status"] not in ("verified", "practice_key", "official_verified"):
            continue
        if q["type"] in ("multi_choice", "fill_blank", "short_answer") and not q["correct_answer"]:
            continue
        auto_max += Decimal(str(q["score"]))
    counts = {k: sum(1 for x in items if x["status"] == k) for k in
              ("correct", "wrong", "partial", "unanswered", "pending_review", "subjective_ungraded")}
    return {
        "scoring_version": SCORING_VERSION, "rounding": "half_up_2dp", "score": round2(raw_total),
        "auto_max_score": round2(auto_max),
        "paper_total_score": round2(snapshot.get("total_score", sum(Decimal(str(q["score"])) for q in qmap.values()))),
        "correct_count": counts["correct"], "wrong_count": counts["wrong"], "partial_count": counts["partial"],
        "unanswered_count": counts["unanswered"], "pending_review_count": counts["pending_review"],
        "subjective_ungraded_count": counts["subjective_ungraded"],
        "answered_count": len(items) - counts["unanswered"], "total_questions": len(items), "questions": items,
    }


# ====================================================================== attempts
def _attempts_db() -> dict:
    db = _read("attempts.json", {"schema_version": 1, "attempts": {}, "sync_events": {}})
    for k, v in (("attempts", {}), ("sync_events", {})):
        db.setdefault(k, copy.deepcopy(v))
    return db


def _attempt_owner(attempt: dict, user: Any) -> None:
    if attempt.get("user_id") != _actor_id(user):
        raise biz(40416, "作答记录不存在或无权访问。", 404)


def _attempt_view(attempt: dict, user: Any, *, reveal: bool = False) -> dict:
    _attempt_owner(attempt, user)
    snap = attempt["paper_snapshot"]
    qmap = {q["id"]: q for s in snap["sections"] for q in s["questions"]}
    questions = []
    for idx, ref in enumerate(attempt["order"]):
        q = copy.deepcopy(qmap[ref["question_id"]])
        opts_by_key = {o["key"]: o for o in q.get("options", [])}
        q["options"] = [opts_by_key[k] for k in ref["option_keys"] if k in opts_by_key]
        if not reveal:
            for k in ("correct_answer", "explanation", "evidence", "evidence_status", "explanation_status", "blanks"):
                q.pop(k, None)
        q["index"] = idx
        q["section_type"] = ref.get("section_type", "")
        q["section_title"] = ref.get("section_title", "")
        questions.append(q)
    return {
        "attempt_id": attempt["attempt_id"], "paper_id": attempt["paper_id"], "paper_version": attempt["paper_version"],
        "paper_title": snap["title"], "system_id": snap["system_id"], "mode": attempt["mode"],
        "timed": attempt["timed"], "duration_sec": attempt["duration_sec"], "started_at": attempt["started_at"],
        "deadline_at": attempt["deadline_at"], "status": attempt["status"], "revision": attempt["revision"],
        "answers": attempt["answers"], "marked": attempt["marked"], "current_idx": attempt["current_idx"],
        "elapsed_sec": attempt["elapsed_sec"], "device_owner": attempt["device_owner"],
        "owner_epoch": attempt.get("owner_epoch", 1), "questions": questions,
        "time_expired": bool(attempt["timed"] and now_ms() > attempt["deadline_at"]),
        "submitted": attempt["status"] == "submitted", "submission_id": attempt.get("submission_id"),
        "result": attempt.get("result") if reveal or attempt["status"] == "submitted" else None,
    }


def _first_version_for_study(db: dict, paper_id: str, user: Any, version: int | None) -> tuple[dict, dict]:
    paper = _visible_paper(db, paper_id, user, study=True)
    role = str(getattr(user, "role", ""))
    if paper["visibility"] == "private":
        ver_no = paper.get("published_version") or paper["current_version"]
    else:
        if role in ("content_editor", "reviewer", "admin") and version:
            ver_no = int(version)
        else:
            ver_no = paper["published_version"]
            if version and int(version) != int(ver_no):
                raise biz(40921, "新开试卷必须使用当前已发布版本。", 409)
    return paper, _version_of(paper, ver_no)


def create_attempt(user: Any, body: dict) -> dict:
    paper_id = str(body.get("paper_id") or "")
    if not paper_id:
        raise biz(42250, "缺少 paper_id。")
    device_id = str(body.get("device_id") or "").strip()
    if not device_id:
        raise biz(42250, "缺少 device_id。")
    mode = str(body.get("mode") or "full")
    if mode not in ("full", "special", "random", "wrong", "reading"):
        raise biz(42250, "作答模式不支持。")
    db = _papers_db()
    paper, ver = _first_version_for_study(db, paper_id, user, body.get("version"))
    content = copy.deepcopy(ver["content"])
    all_refs = []
    for sec in content["sections"]:
        for q in sec["questions"]:
            all_refs.append({"question_id": q["id"], "section_id": sec["id"], "section_title": sec["title"],
                             "section_type": sec["type"]})
    if mode == "reading":
        all_refs = [r for r in all_refs if r["section_type"] == "READING"]
        if not all_refs:
            raise biz(42251, "该试卷没有阅读部分。")
    if mode == "special":
        st = str(body.get("section_type") or "").upper()
        kp = str(body.get("knowledge_point") or "").strip()
        qmap = {q["id"]: q for s in content["sections"] for q in s["questions"]}
        if st:
            all_refs = [r for r in all_refs if r["section_type"] == st]
        if kp:
            all_refs = [r for r in all_refs if qmap[r["question_id"]].get("knowledge_point") == kp]
        if not all_refs:
            raise biz(42252, "专项筛选没有匹配题目。")
    if mode == "wrong":
        wanted = set(str(x) for x in (body.get("question_ids") or []))
        if not wanted:
            raise biz(42253, "错题重练需要 question_ids。")
        all_refs = [r for r in all_refs if r["question_id"] in wanted]
        if not all_refs:
            raise biz(42253, "所选错题不属于该试卷。")
    qmap = {q["id"]: q for s in content["sections"] for q in s["questions"]}
    attempt_id = uid("att")
    rng = random.Random(hashlib.sha256((paper_id + ver["hash"] + device_id + str(now_ms())).encode()).hexdigest())
    if mode == "random":
        rng.shuffle(all_refs)
    order = []
    for r in all_refs:
        keys = [o["key"] for o in qmap[r["question_id"]].get("options", [])]
        if mode == "random":
            rng.shuffle(keys)
        order.append(r | {"option_keys": keys})
    timed = bool(body.get("timed", False))
    duration_sec, deadline_at = 0, 0
    if timed:
        try:
            duration_sec = int(body.get("duration_sec") or int(content["duration_min"]) * 60)
        except Exception as exc:
            raise biz(42254, "计时时长无效。") from exc
        if duration_sec < 1 or duration_sec > 24 * 3600:
            raise biz(42254, "计时时长须在 1 秒至 24 小时之间。")
        deadline_at = now_ms() + duration_sec * 1000
    attempt = {
        "attempt_id": attempt_id, "user_id": _actor_id(user), "paper_id": paper_id, "paper_version": ver["version"],
        "paper_snapshot": content, "mode": mode, "timed": timed, "duration_sec": duration_sec,
        "started_at": now_ms(), "deadline_at": deadline_at, "status": "in_progress",
        "order": order, "answers": {}, "marked": [], "current_idx": 0, "elapsed_sec": 0,
        "device_owner": device_id, "owner_epoch": 1, "revision": 1, "submission_id": None,
        "submitted_at": None, "timed_out": False, "result": None,
        "created_at": now_iso(), "updated_at": now_iso(),
    }
    with _LOCK:
        adb = _attempts_db()
        adb["attempts"][attempt_id] = attempt
        _write("attempts.json", adb)
    view = _attempt_view(attempt, user)
    view["device_is_owner"] = True
    return view


def list_attempts(user: Any, status: str = "") -> list[dict]:
    adb = _attempts_db()
    out = []
    for a in adb["attempts"].values():
        if a["user_id"] != _actor_id(user) or (status and a["status"] != status):
            continue
        out.append({"attempt_id": a["attempt_id"], "paper_id": a["paper_id"], "paper_version": a["paper_version"],
                    "paper_title": a["paper_snapshot"]["title"], "mode": a["mode"], "status": a["status"],
                    "timed": a["timed"], "deadline_at": a["deadline_at"], "revision": a["revision"],
                    "answered_count": len([v for v in a["answers"].values() if v not in ("", [], None)]),
                    "total_questions": len(a["order"]), "device_owner": a["device_owner"],
                    "score": (a.get("result") or {}).get("score") if a["status"] == "submitted" else None,
                    "updated_at": a["updated_at"]})
    return sorted(out, key=lambda x: x["updated_at"], reverse=True)


def get_attempt(attempt_id: str, user: Any, device_id: str = "") -> dict:
    adb = _attempts_db()
    attempt = adb["attempts"].get(attempt_id)
    if not attempt:
        raise biz(40416, "作答记录不存在或无权访问。", 404)
    _attempt_owner(attempt, user)
    reveal = attempt["status"] == "submitted"
    view = _attempt_view(attempt, user, reveal=reveal)
    if device_id:
        is_owner = attempt["device_owner"] == device_id
        view["device_is_owner"] = is_owner
        view["takeover_required"] = (not is_owner) and attempt["status"] == "in_progress"
    return view


def takeover_attempt(attempt_id: str, user: Any, device_id: str) -> dict:
    device_id = str(device_id or "").strip()
    if not device_id:
        raise biz(42255, "缺少 device_id。")
    with _LOCK:
        adb = _attempts_db()
        attempt = adb["attempts"].get(attempt_id)
        if not attempt:
            raise biz(40416, "作答记录不存在或无权访问。", 404)
        _attempt_owner(attempt, user)
        if attempt["status"] != "in_progress":
            raise biz(40922, "已交卷的作答不能再接管。", 409)
        previous = attempt["device_owner"]
        attempt["device_owner"] = device_id
        attempt["owner_epoch"] = attempt.get("owner_epoch", 1) + 1
        attempt["revision"] += 1
        attempt["updated_at"] = now_iso()
        _write("attempts.json", adb)
    view = _attempt_view(attempt, user)
    view["device_is_owner"] = True
    view["takeover"] = {"previous_device": previous, "new_device": device_id, "epoch": attempt["owner_epoch"],
                        "rule": "接管后旧设备写入返回 40961，需重新接管；同一时间仅一台设备拥有写入权。"}
    return view


def save_attempt(attempt_id: str, user: Any, body: dict) -> dict:
    device_id = str(body.get("device_id") or "").strip()
    if not device_id:
        raise biz(42255, "缺少 device_id。")
    with _LOCK:
        adb = _attempts_db()
        attempt = adb["attempts"].get(attempt_id)
        if not attempt:
            raise biz(40416, "作答记录不存在或无权访问。", 404)
        _attempt_owner(attempt, user)
        if attempt["status"] == "submitted":
            return {"saved": False, "already_submitted": True, "revision": attempt["revision"],
                    "attempt": _attempt_view(attempt, user, reveal=True)}
        if attempt["device_owner"] != device_id:
            raise biz(40961, "该作答已被另一设备接管；请先接管或只读查看，当前设备不能覆盖。", 409)
        base = body.get("base_revision")
        if base is not None and int(base) != int(attempt["revision"]):
            raise biz(40962, f"作答版本冲突：服务器版本 {attempt['revision']}，请同步后重试。", 409)
        if attempt["timed"] and now_ms() > attempt["deadline_at"]:
            raise biz(40940, "作答已超时，请立即交卷（交卷时会按超时标记）。", 409)
        qids = {r["question_id"] for r in attempt["order"]}
        if isinstance(body.get("answers"), dict):
            for qid, ans in body["answers"].items():
                if qid in qids:
                    attempt["answers"][qid] = ans
        if isinstance(body.get("marked"), list):
            attempt["marked"] = [str(x) for x in body["marked"] if str(x) in qids]
        if body.get("current_idx") is not None:
            attempt["current_idx"] = max(0, min(len(attempt["order"]) - 1, int(body["current_idx"])))
        if body.get("elapsed_sec") is not None:
            attempt["elapsed_sec"] = max(0, int(body["elapsed_sec"]))
        attempt["revision"] += 1
        attempt["updated_at"] = now_iso()
        _write("attempts.json", adb)
    return {"saved": True, "revision": attempt["revision"], "answered_count": len(attempt["answers"]),
            "updated_at": attempt["updated_at"]}


def _wrongbook_db() -> dict:
    db = _read("wrongbook.json", {"schema_version": 1, "items": {}})
    db.setdefault("items", {})
    return db


def _update_wrongbook(user_id: str, attempt: dict, result: dict) -> None:
    wdb = _wrongbook_db()
    items = wdb["items"]
    ts = now_iso()
    for item in result["questions"]:
        status = item["status"]
        qid = item["question_id"]
        key = f"{user_id}|{attempt['paper_id']}|{qid}"
        existing = items.get(key)
        if status in ("wrong", "partial"):
            if existing:
                existing.update({"latest_answer": item["user_answer"], "correct_answer": item["correct_answer"],
                                 "wrong_count": existing.get("wrong_count", 1) + 1, "correct_streak": 0,
                                 "archived": False, "last_wrong_at": ts, "updated_at": ts,
                                 "last_attempt_id": attempt["attempt_id"], "paper_version": attempt["paper_version"]})
            else:
                items[key] = {
                    "owner_id": user_id, "key": key, "question_id": qid, "paper_id": attempt["paper_id"],
                    "paper_version": attempt["paper_version"], "paper_title": attempt["paper_snapshot"]["title"],
                    "system_id": attempt["paper_snapshot"]["system_id"], "year": attempt["paper_snapshot"].get("year"),
                    "question_type": item["type"], "knowledge_point": item.get("knowledge_point", ""),
                    "first_answer": item["user_answer"], "latest_answer": item["user_answer"],
                    "correct_answer": item["correct_answer"], "wrong_count": 1, "correct_streak": 0,
                    "archived": False, "error_tags": [], "created_at": ts, "updated_at": ts,
                    "last_wrong_at": ts, "last_attempt_id": attempt["attempt_id"],
                }
        elif status == "correct" and existing:
            existing["correct_streak"] = existing.get("correct_streak", 0) + 1
            existing["latest_answer"] = item["user_answer"]
            existing["last_correct_at"] = ts
            existing["updated_at"] = ts
            existing["last_attempt_id"] = attempt["attempt_id"]
            if existing["correct_streak"] >= 2:
                existing["archived"] = True
                existing["archive_reason"] = "连续答对 2 次自动归档"
    _write("wrongbook.json", wdb)


def _finalize_submit(attempt: dict) -> dict:
    """Run scoring/wrongbook updates while caller holds _LOCK; mutates attempt in place."""
    timed_out = bool(attempt["timed"] and now_ms() > attempt["deadline_at"])
    result = score_snapshot(attempt["paper_snapshot"], attempt["order"], attempt["answers"])
    result.update({"submitted_at": now_iso(), "elapsed_sec": attempt["elapsed_sec"], "timed_out": timed_out,
                   "paper_version": attempt["paper_version"]})
    attempt["status"] = "submitted"
    attempt["timed_out"] = timed_out
    attempt["submission_id"] = attempt.get("submission_id") or uid("sub")
    attempt["submitted_at"] = now_iso()
    attempt["updated_at"] = attempt["submitted_at"]
    attempt["revision"] += 1
    attempt["result"] = result
    _update_wrongbook(attempt["user_id"], attempt, result)
    return result


def submit_attempt(attempt_id: str, user: Any, body: dict) -> dict:
    device_id = str(body.get("device_id") or "").strip()
    if not device_id:
        raise biz(42255, "缺少 device_id。")
    with _LOCK:
        adb = _attempts_db()
        attempt = adb["attempts"].get(attempt_id)
        if not attempt:
            raise biz(40416, "作答记录不存在或无权访问。", 404)
        _attempt_owner(attempt, user)
        if attempt["status"] == "submitted":
            return _attempt_view(attempt, user, reveal=True) | {"already_submitted": True}
        if attempt["device_owner"] != device_id:
            raise biz(40961, "另一设备已接管该作答；请先接管后再交卷。", 409)
        qids = {r["question_id"] for r in attempt["order"]}
        if isinstance(body.get("answers"), dict):
            for qid, ans in body["answers"].items():
                if qid in qids:
                    attempt["answers"][qid] = ans
        if body.get("elapsed_sec") is not None:
            attempt["elapsed_sec"] = max(0, int(body["elapsed_sec"]))
        _finalize_submit(attempt)
        adb["attempts"][attempt_id] = attempt
        _write("attempts.json", adb)
    return _attempt_view(attempt, user, reveal=True) | {"already_submitted": False}


def sync_attempts(user: Any, body: dict) -> dict:
    device_id = str(body.get("device_id") or "").strip()
    events = body.get("events")
    if not device_id or not isinstance(events, list) or len(events) > 100:
        raise biz(42256, "离线同步需要 device_id 与最多 100 条 events。")
    results = []
    for ev in events:
        if not isinstance(ev, dict):
            results.append({"client_event_id": "", "status": "invalid"})
            continue
        eid = str(ev.get("client_event_id") or "").strip()
        attempt_id = str(ev.get("attempt_id") or "")
        if not eid or not attempt_id:
            results.append({"client_event_id": eid, "status": "invalid", "message": "缺少 client_event_id 或 attempt_id"})
            continue
        with _LOCK:
            adb = _attempts_db()
            seen = adb["sync_events"].setdefault(_actor_id(user), {})
            if eid in seen:
                results.append({"client_event_id": eid, "status": "duplicate", "attempt_id": attempt_id})
                continue
            attempt = adb["attempts"].get(attempt_id)
            if not attempt or attempt["user_id"] != _actor_id(user):
                results.append({"client_event_id": eid, "status": "not_found", "attempt_id": attempt_id})
                continue
            if attempt["device_owner"] != device_id:
                results.append({"client_event_id": eid, "status": "conflict", "reason": "device_superseded",
                                "attempt_id": attempt_id, "server_revision": attempt["revision"]})
                continue
            if attempt["status"] == "submitted":
                results.append({"client_event_id": eid, "status": "already_submitted", "attempt_id": attempt_id,
                                "attempt": _attempt_view(attempt, user, reveal=True)})
                continue
            base = ev.get("base_revision")
            if base is not None and int(base) != int(attempt["revision"]):
                results.append({"client_event_id": eid, "status": "conflict", "reason": "revision_conflict",
                                "attempt_id": attempt_id, "server_revision": attempt["revision"]})
                continue
            qids = {r["question_id"] for r in attempt["order"]}
            if isinstance(ev.get("answers"), dict):
                for qid, ans in ev["answers"].items():
                    if qid in qids:
                        attempt["answers"][qid] = ans
            if isinstance(ev.get("marked"), list):
                attempt["marked"] = [str(x) for x in ev["marked"] if str(x) in qids]
            if ev.get("elapsed_sec") is not None:
                attempt["elapsed_sec"] = max(0, int(ev["elapsed_sec"]))
            if ev.get("submitted"):
                _finalize_submit(attempt)
                view = _attempt_view(attempt, user, reveal=True) | {"already_submitted": False}
                seen[eid] = {"status": "submitted", "submission_id": view.get("submission_id")}
                adb["attempts"][attempt_id] = attempt
                _write("attempts.json", adb)
                results.append({"client_event_id": eid, "status": "submitted", "attempt_id": attempt_id, "attempt": view})
                continue
            attempt["revision"] += 1
            attempt["updated_at"] = now_iso()
            seen[eid] = {"status": "applied", "revision": attempt["revision"]}
            adb["attempts"][attempt_id] = attempt
            _write("attempts.json", adb)
            results.append({"client_event_id": eid, "status": "applied", "attempt_id": attempt_id,
                            "revision": attempt["revision"]})
    return {"results": results, "device_id": device_id}


# ====================================================================== wrongbook
def list_wrongbook(user: Any, include_archived: bool = True) -> list[dict]:
    wdb = _wrongbook_db()
    out = []
    for item in wdb["items"].values():
        if item["owner_id"] != _actor_id(user) or (not include_archived and item.get("archived")):
            continue
        out.append(copy.deepcopy(item) | {
            "link": {"paper_id": item["paper_id"], "paper_version": item["paper_version"],
                     "question_id": item["question_id"], "paper_title": item["paper_title"],
                     "reading_ref": f"/api/v1/p13/papers/{item['paper_id']}?version={item['paper_version']}",
                     "vocab_words": re.findall(r"[A-Za-z]{4,}", item.get("knowledge_point", ""))[:5]}})
    return sorted(out, key=lambda x: x["updated_at"], reverse=True)


def patch_wrongbook(user: Any, key: str, body: dict) -> dict:
    with _LOCK:
        wdb = _wrongbook_db()
        item = wdb["items"].get(key)
        if not item or item["owner_id"] != _actor_id(user):
            raise biz(40417, "错题不存在或无权访问。", 404)
        if "archived" in body:
            item["archived"] = bool(body["archived"])
            if item["archived"]:
                item["archive_reason"] = "用户手动归档"
        if isinstance(body.get("error_tags"), list):
            item["error_tags"] = list(dict.fromkeys(str(t).strip()[:24] for t in body["error_tags"] if str(t).strip()))[:8]
        if "add_tag" in body:
            tag = str(body["add_tag"]).strip()[:24]
            if tag and tag not in item["error_tags"]:
                item["error_tags"] = (item["error_tags"] + [tag])[:8]
        item["updated_at"] = now_iso()
        _write("wrongbook.json", wdb)
        return copy.deepcopy(item)


# ====================================================================== reading & vocab
def _learning_db() -> dict:
    db = _read("learning.json", {"schema_version": 1, "favorites": {}, "annotations": {}, "recordings": {}})
    for k in ("favorites", "annotations", "recordings"):
        db.setdefault(k, {})
    return db


def vocab_lookup(user: Any, word: str) -> dict:
    w = str(word or "").strip().lower()
    if not w or len(w) > 64:
        raise biz(42260, "查询单词不能为空。")
    base = re.sub(r"[^a-z'-]", "", w)
    return {"word": w, "translation": GLOSSARY.get(base, "离线模拟词典暂无该词释义，请结合上下文理解。"),
            "source": "p13_builtin_mock_glossary", "external_call": False, "found": base in GLOSSARY}


def list_favorites(user: Any) -> list[dict]:
    return sorted(_learning_db()["favorites"].get(_actor_id(user), {}).values(),
                  key=lambda x: x["created_at"], reverse=True)


def add_favorite(user: Any, body: dict) -> dict:
    word = str(body.get("word") or "").strip().lower()
    if not word or len(word) > 64:
        raise biz(42260, "收藏单词不能为空。")
    with _LOCK:
        db = _learning_db()
        favs = db["favorites"].setdefault(_actor_id(user), {})
        item = favs.get(word) or {"word": word, "created_at": now_iso(), "translation": GLOSSARY.get(word, ""),
                                  "paper_id": str(body.get("paper_id") or ""), "paper_version": body.get("paper_version"),
                                  "paragraph": body.get("paragraph"), "sentence": str(body.get("sentence") or "")[:500],
                                  "review_added": False, "fsrs_modified": False, "source": "p13_reading"}
        if body.get("paper_id"):
            item.update({"paper_id": str(body["paper_id"]), "paper_version": body.get("paper_version"),
                         "paragraph": body.get("paragraph"), "sentence": str(body.get("sentence") or "")[:500]})
        favs[word] = item
        _write("learning.json", db)
    return item


def remove_favorite(user: Any, word: str) -> dict:
    with _LOCK:
        db = _learning_db()
        favs = db["favorites"].get(_actor_id(user), {})
        w = word.strip().lower()
        if w not in favs:
            raise biz(40418, "收藏不存在。", 404)
        del favs[w]
        _write("learning.json", db)
    return {"removed": True, "word": w}


def add_favorite_to_review(user: Any, word: str) -> dict:
    with _LOCK:
        db = _learning_db()
        favs = db["favorites"].get(_actor_id(user), {})
        w = word.strip().lower()
        item = favs.get(w)
        if not item:
            raise biz(40418, "收藏不存在。", 404)
        item["review_added"] = True
        item["review_added_at"] = now_iso()
        item["fsrs_modified"] = False
        _write("learning.json", db)
    return item | {"note": "已加入复习队列标记；未改写正式 FSRS 调度参数。"}


def _annotation_key(user_id: str, paper_id: str, version: int) -> str:
    return f"{user_id}|{paper_id}|v{int(version)}"


def get_annotations(user: Any, paper_id: str, version: int | None = None) -> dict:
    paper = _visible_paper(_papers_db(), paper_id, user, study=True)
    current = int(paper.get("published_version") or paper["current_version"])
    ver = int(version or current)
    _version_of(paper, ver)
    ldb = _learning_db()
    uid_s = _actor_id(user)
    own_keys = [k for k in ldb["annotations"] if k.startswith(f"{uid_s}|{paper_id}|v")]
    versions = sorted(int(k.rsplit("v", 1)[1]) for k in own_keys)
    entry = ldb["annotations"].get(_annotation_key(uid_s, paper_id, ver), {})
    old = [v for v in versions if v != ver]
    return {"paper_id": paper_id, "version": ver, "current_version": current,
            "annotations": entry.get("annotations", []), "old_versions": old,
            "migration_note": "旧版标注不会静默映射到新版本；如需查看请显式指定旧版本。" if old else ""}


def save_annotations(user: Any, paper_id: str, body: dict) -> dict:
    paper = _visible_paper(_papers_db(), paper_id, user, study=True)
    current = int(paper.get("published_version") or paper["current_version"])
    ver = int(body.get("paper_version") or current)
    content = _version_of(paper, ver)["content"]
    paras = [p for s in content["sections"] if s.get("passage") for p in s["passage"]["paragraphs"]]
    idx = body.get("paragraph")
    if idx is not None:
        idx = int(idx)
        if idx < 0 or (paras and idx >= len(paras)):
            raise biz(42261, "段落序号超出原文范围。")
    quote = str(body.get("quote") or "")[:500]
    if quote and paras and not any(quote in p for p in paras):
        raise biz(42262, "标注引文不在该版本原文中。")
    with _LOCK:
        ldb = _learning_db()
        entry = ldb["annotations"].setdefault(_annotation_key(_actor_id(user), paper_id, ver), {"annotations": []})
        item = {"annotation_id": uid("ann"), "version": ver, "paragraph": idx, "quote": quote,
                "note": str(body.get("note") or "")[:500], "created_at": now_iso()}
        entry["annotations"].append(item)
        _write("learning.json", ldb)
    return {"paper_id": paper_id, "version": ver, "annotation": item,
            "stale_version": ver != current, "migration_note": "标注已保存到指定版本；不映射到其他版本。"}


def reading_material(user: Any, paper_id: str, version: int | None = None) -> dict:
    paper = _visible_paper(_papers_db(), paper_id, user, study=True)
    current = int(paper.get("published_version") or paper["current_version"])
    ver_no = int(version or current)
    content = _version_of(paper, ver_no)["content"]
    sections = [s for s in content["sections"] if s.get("passage")]
    if not sections:
        raise biz(42263, "该试卷没有阅读材料。")
    passages = []
    for sec in sections:
        qs = [{k: v for k, v in q.items() if k not in ("correct_answer", "explanation", "evidence", "evidence_status",
                                                       "explanation_status", "blanks")} for q in sec["questions"]]
        passages.append({"section_id": sec["id"], "title": sec["title"], "passage": sec["passage"], "questions": qs})
    return {"paper_id": paper_id, "version": ver_no, "current_version": current, "title": content["title"],
            "sections": passages, "answers_hidden": True}


# ====================================================================== writing
def _writing_db() -> dict:
    db = _read("writing.json", {"schema_version": 1, "drafts": {}, "submissions": {}})
    for k in ("drafts", "submissions"):
        db.setdefault(k, {})
    return db


def writing_prompts() -> list[dict]:
    return copy.deepcopy(WRITING_PROMPTS)


def _prompt(prompt_id: str) -> dict:
    for p in WRITING_PROMPTS:
        if p["id"] == prompt_id:
            return p
    raise biz(40419, "写作题目不存在。", 404)


def get_writing_draft(user: Any, prompt_id: str) -> dict:
    prompt = _prompt(prompt_id)
    db = _writing_db()
    draft = db["drafts"].get(f"{_actor_id(user)}|{prompt_id}")
    if not draft:
        return {"prompt_id": prompt_id, "content": "", "revision": 0, "updated_at": None, "versions": [],
                "device_id": None, "prompt": prompt}
    return copy.deepcopy(draft) | {"prompt": prompt}


def save_writing_draft(user: Any, prompt_id: str, body: dict) -> dict:
    _prompt(prompt_id)
    content = str(body.get("content") or "")
    if len(content) > 20000:
        raise biz(42270, "草稿超过 20000 字符上限。")
    device_id = str(body.get("device_id") or "unknown")[:80]
    with _LOCK:
        db = _writing_db()
        key = f"{_actor_id(user)}|{prompt_id}"
        draft = db["drafts"].get(key) or {"prompt_id": prompt_id, "content": "", "revision": 0, "versions": [],
                                          "created_at": now_iso()}
        expected = body.get("base_revision")
        if expected is not None and int(expected) != int(draft["revision"]):
            raise biz(40970, f"草稿存在跨设备更新（服务器修订 {draft['revision']}），请先读取最新草稿再保存。", 409)
        if content != draft["content"]:
            draft["revision"] += 1
            draft["versions"].append({"revision": draft["revision"], "content": content, "device_id": device_id,
                                      "saved_at": now_iso()})
            draft["versions"] = draft["versions"][-30:]
        draft["content"] = content
        draft["device_id"] = device_id
        draft["updated_at"] = now_iso()
        db["drafts"][key] = draft
        _write("writing.json", db)
    return copy.deepcopy(draft)


def _split_sentences(text: str) -> list[dict]:
    out = []
    for m in re.finditer(r"[^.!?\n]+[.!?]?", text):
        raw = m.group(0)
        if not raw.strip():
            continue
        start = m.start() + (len(raw) - len(raw.lstrip()))
        end = m.end() - (len(raw) - len(raw.rstrip()))
        out.append({"quote": text[start:end], "start": start, "end": end})
    return out


def _mock_feedback(sub: dict, prompt: dict) -> dict:
    text = sub["content"]
    words = re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", text)
    wc = len(words)
    sents = _split_sentences(text)
    suggestions: list[dict] = []
    fid = uid("fb")
    for idx, s in enumerate(sents):
        q = s["quote"]
        sw = len(re.findall(r"[A-Za-z]+", q))
        dim, comment = "grammar", "句子结构完整，可尝试把核心动词提前，使表达更直接。"
        if re.search(r"\bi\b", q):
            dim, comment = "grammar", "人称代词 I 在句中应大写。"
        elif sw > 28:
            dim, comment = "structure", "句子较长，建议拆成两句并补充连接词。"
        elif idx == len(sents) - 1 and not re.search(r"\b(therefore|thus|overall|in conclusion|so)\b", q, re.I):
            dim, comment = "structure", "结尾句可增加总结性连接词，回应题目任务。"
        elif idx % 2 == 0:
            dim, comment = "vocabulary", "可替换重复的基础词，使用更精确的动词或形容词。"
        suggestions.append({"suggestion_id": f"{fid}-s{idx + 1}", "sentence_index": idx, "quote": q,
                            "start": s["start"], "end": s["end"], "dimension": dim, "comment": comment,
                            "state": "pending", "original_preserved": True})
    if wc < prompt["min_words"]:
        suggestions.append({"suggestion_id": f"{fid}-task", "sentence_index": None, "quote": "", "start": 0,
                            "end": 0, "dimension": "task_completion",
                            "comment": f"当前 {wc} 词，低于题目要求 {prompt['min_words']} 词；请补充具体细节。",
                            "state": "pending", "original_preserved": True})
    if not sents:
        suggestions.append({"suggestion_id": f"{fid}-empty", "sentence_index": None, "quote": "", "start": 0,
                            "end": 0, "dimension": "content", "comment": "内容为空，请先完成作文草稿。",
                            "state": "pending", "original_preserved": True})
    dims = {"content": 3, "structure": 4 if len(sents) >= 3 else 2,
            "vocabulary": 3 if len(set(w.lower() for w in words)) >= max(8, wc // 2) else 2,
            "grammar": max(1, 4 - sum(1 for x in suggestions if x["dimension"] == "grammar")),
            "task_completion": 4 if wc >= prompt["min_words"] else 2}
    return {"feedback_id": fid, "version": 1, "created_at": now_iso(), "source": "mock",
            "label": "AI 练习反馈（非官方考试分数）", "disclaimer": AI_DISCLAIMER,
            "dimensions": dims, "overall_band": round2(sum(dims.values()) / len(dims)),
            "word_count": wc, "sentence_count": len(sents), "suggestions": suggestions,
            "original_preserved": True,
            "note": "以上为本地确定性模拟反馈，未调用付费模型；分项为 1–5 练习等级，不是考试官方分数。"}


def _save_feedback(sub_id: str, prompt: dict) -> dict:
    mode = str(getattr(settings, "p13_ai_mode", "mock") or "mock").lower()
    if mode == "real":
        raise biz(50313, "未授权真实付费模型调用；原稿与提交记录保持不变。", 503)
    with _LOCK:
        db = _writing_db()
        sub = db["submissions"][sub_id]
        fb = _mock_feedback(sub, prompt)
        fb["version"] = len(sub.get("feedbacks", [])) + 1
        sub.setdefault("feedbacks", []).append(fb)
        sub["active_feedback_id"] = fb["feedback_id"]
        sub["feedback_status"] = "ok"
        sub["feedback_error"] = ""
        sub["updated_at"] = now_iso()
        db["submissions"][sub_id] = sub
        _write("writing.json", db)
        return copy.deepcopy(fb)


def submit_writing(user: Any, body: dict) -> dict:
    prompt_id = str(body.get("prompt_id") or "")
    prompt = _prompt(prompt_id)
    content = str(body.get("content") or "")
    if not content.strip():
        raise biz(42271, "作文内容不能为空。")
    if len(content) > 20000:
        raise biz(42270, "作文超过 20000 字符上限。")
    sub_id = str(body.get("submission_id") or uid("ws"))
    with _LOCK:
        db = _writing_db()
        if sub_id in db["submissions"]:
            existing = db["submissions"][sub_id]
            if existing["owner_id"] != _actor_id(user):
                raise biz(40420, "提交记录不存在或无权访问。", 404)
            return copy.deepcopy(existing) | {"prompt": prompt}
        parent_id = str(body.get("parent_submission_id") or "")
        if parent_id and (parent_id not in db["submissions"] or db["submissions"][parent_id]["owner_id"] != _actor_id(user)):
            raise biz(40420, "被比较的历史提交不存在。", 404)
        sub = {"submission_id": sub_id, "owner_id": _actor_id(user), "prompt_id": prompt_id,
               "prompt_title": prompt["title"], "content": content, "original_content": content,
               "word_count": len(re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", content)),
               "created_at": now_iso(), "updated_at": now_iso(), "parent_submission_id": parent_id or None,
               "device_id": str(body.get("device_id") or "unknown")[:80], "feedbacks": [],
               "active_feedback_id": None, "feedback_status": "pending", "feedback_error": "",
               "originals_immutable": True}
        db["submissions"][sub_id] = sub
        _write("writing.json", db)
    try:
        _save_feedback(sub_id, prompt)
    except Exception as exc:
        with _LOCK:
            db = _writing_db()
            s = db["submissions"].get(sub_id)
            if s:
                s["feedback_status"] = "failed"
                s["feedback_error"] = exc.message if isinstance(exc, AppBusinessError) else str(exc)[:240]
                s["updated_at"] = now_iso()
                _write("writing.json", db)
    return writing_submission(user, sub_id)


def list_writing_submissions(user: Any) -> list[dict]:
    db = _writing_db()
    out = []
    for s in db["submissions"].values():
        if s["owner_id"] != _actor_id(user):
            continue
        out.append({k: copy.deepcopy(s[k]) for k in ("submission_id", "prompt_id", "prompt_title", "word_count",
                                                      "created_at", "updated_at", "parent_submission_id",
                                                      "feedback_status", "active_feedback_id")}
                   | {"content_preview": s["content"][:120], "feedback_count": len(s.get("feedbacks", []))})
    return sorted(out, key=lambda x: x["created_at"], reverse=True)


def writing_submission(user: Any, sub_id: str) -> dict:
    db = _writing_db()
    sub = db["submissions"].get(sub_id)
    if not sub or sub["owner_id"] != _actor_id(user):
        raise biz(40420, "提交记录不存在或无权访问。", 404)
    return copy.deepcopy(sub) | {"prompt": _prompt(sub["prompt_id"])}


def regenerate_writing_feedback(user: Any, sub_id: str) -> dict:
    writing_submission(user, sub_id)
    fb = _save_feedback(sub_id, _prompt(writing_submission(user, sub_id)["prompt_id"]))
    return {"submission": writing_submission(user, sub_id), "generated_feedback": fb}


def set_suggestion_state(user: Any, sub_id: str, feedback_id: str, suggestion_id: str, action: str) -> dict:
    if action not in ("accept", "undo"):
        raise biz(42272, "建议动作必须是 accept 或 undo。")
    with _LOCK:
        db = _writing_db()
        sub = db["submissions"].get(sub_id)
        if not sub or sub["owner_id"] != _actor_id(user):
            raise biz(40420, "提交记录不存在或无权访问。", 404)
        fb = next((f for f in sub.get("feedbacks", []) if f["feedback_id"] == feedback_id), None)
        if not fb:
            raise biz(40421, "反馈版本不存在。", 404)
        sug = next((s for s in fb["suggestions"] if s["suggestion_id"] == suggestion_id), None)
        if not sug:
            raise biz(40422, "建议条目不存在。", 404)
        sug["state"] = "accepted" if action == "accept" else "undone"
        sug["state_changed_at"] = now_iso()
        sub["updated_at"] = now_iso()
        db["submissions"][sub_id] = sub
        _write("writing.json", db)
    return copy.deepcopy(fb) | {"content_preserved": sub["content"] == sub["original_content"]}


def compare_writing(user: Any, from_id: str, to_id: str) -> dict:
    a = writing_submission(user, from_id)
    b = writing_submission(user, to_id)
    a_s = [s["quote"] for s in _split_sentences(a["content"])]
    b_s = [s["quote"] for s in _split_sentences(b["content"])]
    diff = list(difflib.unified_diff(a_s, b_s, fromfile=from_id, tofile=to_id, lineterm="", n=0))
    return {"from": from_id, "to": to_id, "from_word_count": a["word_count"], "to_word_count": b["word_count"],
            "word_delta": b["word_count"] - a["word_count"], "added_sentences": max(0, len(b_s) - len(a_s)),
            "removed_sentences": max(0, len(a_s) - len(b_s)), "diff": diff[:200],
            "originals": {"from": a["original_content"], "to": b["original_content"]}}


# ====================================================================== speaking
def _speaking_db() -> dict:
    db = _read("speaking.json", {"schema_version": 1, "sessions": {}})
    db.setdefault("sessions", {})
    return db


def speaking_scenarios() -> list[dict]:
    return copy.deepcopy(SPEAKING_SCENARIOS)


def _scenario(scenario_id: str) -> dict:
    for s in SPEAKING_SCENARIOS:
        if s["id"] == scenario_id:
            return s
    raise biz(40423, "口语情景不存在。", 404)


def create_speaking_session(user: Any, body: dict) -> dict:
    scenario_id = str(body.get("scenario_id") or "")
    scenario = _scenario(scenario_id)
    mode = str(body.get("mode") or scenario["mode"])
    if mode not in ("read", "dialogue", "text"):
        raise biz(42280, "口语模式不支持。")
    sid = uid("sp")
    session = {"session_id": sid, "owner_id": _actor_id(user), "scenario_id": scenario_id,
               "scenario_title": scenario["title"], "mode": mode,
               "permission_denied": bool(body.get("permission_denied")), "turns": [],
               "created_at": now_iso(), "updated_at": now_iso(), "note": TEXT_ONLY_DISCLAIMER}
    if mode == "dialogue":
        session["turns"].append({"turn_id": uid("turn"), "role": "assistant", "text": scenario["opening"],
                                 "source": "scenario", "created_at": now_iso()})
    with _LOCK:
        db = _speaking_db()
        db["sessions"][sid] = session
        _write("speaking.json", db)
    return copy.deepcopy(session) | {"scenario": scenario}


def _text_only_eval(scenario: dict, text: str) -> dict:
    words = re.findall(r"[A-Za-z']+", text)
    wc = len(words)
    base = {"feedback_type": "text_only", "pronunciation_score": None, "phoneme_score": None,
            "acoustic_evaluated": False, "acoustic_model": None, "disclaimer": TEXT_ONLY_DISCLAIMER}
    if wc == 0:
        return base | {"text_band": "empty", "comment": "没有识别到英文文本，请重试或改用文字输入。", "word_count": 0}
    unique_ratio = round2(len(set(w.lower() for w in words)) / max(1, wc))
    comment = f"文本共 {wc} 词，词汇多样度 {unique_ratio}；建议补充完整主谓宾结构并回应题目要求。"
    if scenario.get("opening"):
        src = re.findall(r"[A-Za-z']+", scenario["opening"].lower())
        overlap = len(set(w.lower() for w in words) & set(src)) / max(1, len(set(src)))
        comment += f" 与题目原句词汇重合率 {round2(overlap * 100)}%（仅文本重合，不是发音评分）。"
    return base | {"text_band": "good" if wc >= 8 else "developing", "comment": comment,
                   "word_count": wc, "unique_ratio": unique_ratio}


def _dialogue_reply(scenario: dict, text: str) -> str:
    low = text.lower()
    if "book" in low or "borrow" in low:
        return "Librarian: You can borrow it for two weeks with your student card. Would you like me to reserve it?"
    if "library" in low:
        return "Librarian: Sure — the reading room is on the second floor. What else do you need?"
    if "time" in low or "hours" in low:
        return "Librarian: We are open until nine on weekdays. Shall I check today's schedule?"
    if "skill" in low or "improve" in low or "english" in low:
        return "Interviewer: That's interesting. Could you give one concrete example of how you practice it?"
    return "Interviewer: Thank you. Could you add one reason or example to support your answer?"


def get_speaking_session(user: Any, session_id: str) -> dict:
    db = _speaking_db()
    session = db["sessions"].get(session_id)
    if not session or session["owner_id"] != _actor_id(user):
        raise biz(40424, "口语记录不存在或无权访问。", 404)
    return copy.deepcopy(session) | {"scenario": _scenario(session["scenario_id"])} | {
        "privacy_note": "音频仅保存在用户设备本地；服务端不保存录音文件。"}


def list_speaking_sessions(user: Any) -> list[dict]:
    db = _speaking_db()
    return sorted([copy.deepcopy(s) for s in db["sessions"].values() if s["owner_id"] == _actor_id(user)],
                  key=lambda x: x["updated_at"], reverse=True)


def append_speaking_turn(user: Any, session_id: str, body: dict) -> dict:
    text = str(body.get("text") or "").strip()
    if not text:
        raise biz(42281, "转写或文本内容不能为空。")
    if len(text) > 3000:
        raise biz(42281, "单轮文本最多 3000 字符。")
    with _LOCK:
        db = _speaking_db()
        session = db["sessions"].get(session_id)
        if not session or session["owner_id"] != _actor_id(user):
            raise biz(40424, "口语记录不存在或无权访问。", 404)
        scenario = _scenario(session["scenario_id"])
        rec_ref = body.get("recording_ref")
        if rec_ref:
            _recording_owner(user, str(rec_ref))
        evaluation = _text_only_eval(scenario, text)
        session["turns"].append({"turn_id": uid("turn"), "role": "user", "text": text,
                                 "source": str(body.get("transcript_source") or "text"),
                                 "recording_ref": rec_ref, "evaluation": evaluation, "created_at": now_iso()})
        if session["mode"] == "dialogue":
            session["turns"].append({"turn_id": uid("turn"), "role": "assistant",
                                     "text": _dialogue_reply(scenario, text), "source": "mock_dialogue",
                                     "created_at": now_iso()})
        session["updated_at"] = now_iso()
        db["sessions"][session_id] = session
        _write("speaking.json", db)
    return copy.deepcopy(session) | {"latest_evaluation": evaluation}


def _recording_owner(user: Any, recording_id: str) -> dict:
    db = _learning_db()
    rec = db["recordings"].get(recording_id)
    if not rec or rec["owner_id"] != _actor_id(user):
        raise biz(40425, "录音记录不存在或无权访问。", 404)
    return rec


def register_recording(user: Any, body: dict) -> dict:
    rid = str(body.get("recording_id") or uid("rec"))
    try:
        size = int(body.get("size") or 0)
    except Exception as exc:
        raise biz(42282, "录音元数据大小无效。") from exc
    if size < 0 or size > 30 * 1024 * 1024:
        raise biz(42282, "录音元数据大小超出范围。")
    with _LOCK:
        db = _learning_db()
        if rid in db["recordings"]:
            rec = db["recordings"][rid]
            if rec["owner_id"] != _actor_id(user):
                raise biz(40425, "录音记录不存在或无权访问。", 404)
            return rec
        rec = {"recording_id": rid, "owner_id": _actor_id(user), "mime": str(body.get("mime") or "audio/webm")[:60],
               "size": size, "duration_ms": max(0, int(body.get("duration_ms") or 0)),
               "local_only": True, "server_audio_bytes": 0, "created_at": now_iso(),
               "purpose": "口语跟读/朗读，本地处理；仅登记元数据用于删除入口，不上传真实录音。"}
        db["recordings"][rid] = rec
        _write("learning.json", db)
    return rec


def get_recording(user: Any, recording_id: str) -> dict:
    return copy.deepcopy(_recording_owner(user, recording_id))


def delete_recording(user: Any, recording_id: str) -> dict:
    with _LOCK:
        db = _learning_db()
        rec = db["recordings"].get(recording_id)
        if not rec or rec["owner_id"] != _actor_id(user):
            raise biz(40425, "录音记录不存在或无权访问。", 404)
        del db["recordings"][recording_id]
        _write("learning.json", db)
    return {"deleted": True, "recording_id": recording_id, "server_audio_bytes": 0}


# ====================================================================== AI validation
def _ai_db() -> dict:
    db = _read("ai.json", {"schema_version": 1, "candidates": []})
    db.setdefault("candidates", [])
    return db


def validate_ai_candidate(candidate: dict, passage: str = "", target_word: str = "") -> dict:
    issues: list[str] = []
    if not isinstance(candidate, dict):
        return {"valid": False, "issues": ["structure: 候选不是对象"], "confidence": 0.0, "review_status": "pending_review"}
    for key in ("stem", "options", "correct_answer", "explanation", "difficulty"):
        if key not in candidate:
            issues.append(f"structure: 缺少 {key}")
    opts = candidate.get("options")
    keys: set[str] = set()
    texts: set[str] = set()
    if not isinstance(opts, list) or len(opts) < 2:
        issues.append("structure: 选项不足两个")
        opts = []
    for o in opts:
        if not isinstance(o, dict):
            issues.append("structure: 选项格式错误")
            continue
        k = str(o.get("key") or "").strip().upper()
        t = norm_text(o.get("text"))
        if not k or not t:
            issues.append("structure: 选项缺少字母或内容")
        if k in keys:
            issues.append("structure: 选项字母重复")
        if t in texts:
            issues.append("structure: 选项内容重复")
        keys.add(k)
        texts.add(t)
    ans = str(candidate.get("correct_answer") or "").strip().upper()
    if len(ans) != 1 or ans not in keys:
        issues.append("answer_uniqueness: 正确选项不唯一或不在选项中")
    evidence = candidate.get("evidence") or {}
    quote = str(evidence.get("quote") or "").strip() if isinstance(evidence, dict) else ""
    if not quote or not passage or quote not in passage:
        issues.append("evidence: 原文证据缺失或无法定位")
    try:
        diff = int(candidate.get("difficulty"))
    except Exception:
        diff = 0
    if diff < 1 or diff > 5:
        issues.append("difficulty: 难度须为 1–5")
    if target_word:
        pattern = re.compile(r"\b" + re.escape(target_word.strip()) + r"\b", re.I)
        blob = " ".join([str(candidate.get("stem") or ""), str(candidate.get("explanation") or "")]
                        + [str(o.get("text") or "") for o in opts if isinstance(o, dict)])
        if not pattern.search(blob):
            issues.append("target_word: 目标词未出现在题干、选项或解析中")
        if not quote or not pattern.search(quote):
            issues.append("target_word: 原文证据未包含目标词")
    confidence = round2(max(0.0, 1.0 - 0.2 * len(issues)))
    return {"valid": not issues, "issues": issues, "confidence": confidence,
            "review_status": "pending_review" if issues or confidence < 0.8 else "candidate",
            "auto_publish": False, "public_answer_modified": False}


def generate_ai_candidate(user: Any, body: dict) -> dict:
    word = str(body.get("target_word") or "").strip()
    if not word:
        raise biz(42290, "生成题目需要 target_word。")
    passage = str(body.get("passage") or "").strip()[:8000]
    if not passage:
        raise biz(42290, "生成题目需要原文 passage 作为证据。")
    mode = str(getattr(settings, "p13_ai_mode", "mock") or "mock").lower()
    if mode == "real":
        raise biz(50313, "未授权真实付费模型调用；未生成任何题目。", 503)
    sentences = [s["quote"].strip() for s in _split_sentences(passage)]
    ev = next((s for s in sentences if re.search(r"\b" + re.escape(word) + r"\b", s, re.I)), "")
    if not ev:
        ev = sentences[0] if sentences else passage[:120]
    candidate = {
        "id": uid("aicand"), "target_word": word,
        "stem": f"According to the passage, what is true about {word}?",
        "options": [{"key": "A", "text": f"It is described in the passage in relation to {word}."},
                    {"key": "B", "text": "The passage rejects the topic completely."},
                    {"key": "C", "text": "The passage gives no information about it."},
                    {"key": "D", "text": "It is unrelated to the main argument."}],
        "correct_answer": "A", "explanation": f"Evidence: {ev}", "difficulty": 3,
        "evidence": {"paragraph": 0, "quote": ev}, "knowledge_point": word, "source": "AI_GENERATED",
    }
    check = validate_ai_candidate(candidate, passage, word)
    entry = candidate | {"owner_id": _actor_id(user), "created_at": now_iso(), "validation": check,
                         "review_status": check["review_status"], "published": False,
                         "license_status": "UNVERIFIED", "origin": "model_generated_mock",
                         "provider": "local_mock", "paid_call": False, "public_answer_modified": False}
    with _LOCK:
        adb = _ai_db()
        adb["candidates"].append(entry)
        _write("ai.json", adb)
    return entry


def list_ai_candidates(user: Any) -> list[dict]:
    _require_role(user, {"content_editor", "reviewer", "admin"})
    return list(reversed(_ai_db()["candidates"][-200:]))


# ====================================================================== catalog / summary
def catalog(user: Any) -> dict:
    db = _papers_db()
    visible = list_papers(user)
    public_published = [p for p in db["papers"].values() if p["visibility"] == "public" and p.get("published_version")]
    inventory = {
        "systems": [{"id": s["id"], "name": s["name"], "default_duration_min": s["default_duration_min"],
                     "total_score": s["total_score"]} for s in EXAM_SYSTEMS],
        "public_published": len(public_published),
        "private_visible": sum(1 for p in visible if p["visibility"] == "private"),
        "official_verified_papers": sum(1 for p in public_published for v in p["versions"]
                                        if v["version"] == p["published_version"]
                                        and v["content"]["source_type"] == "OFFICIAL_PAST_PAPER"
                                        and v["content"]["license_status"] == "VERIFIED"),
        "source_policy": "公共题库仅允许自有原创模拟题或授权已核实的真题；私有导入仅创建者可见；缺答案不判错。",
    }
    return {"inventory": inventory, "papers": visible, "writing_prompts": writing_prompts(),
            "speaking_scenarios": speaking_scenarios(), "ai_mode": str(getattr(settings, "p13_ai_mode", "mock")),
            "scoring_version": SCORING_VERSION,
            "acoustic_evaluation": {"available": False, "note": TEXT_ONLY_DISCLAIMER},
            "android_native_p13": {"implemented": False, "note": "P13 原生 Android 界面未实现；API 与 Web 已提供。"}}


def admin_summary(user: Any) -> dict:
    _require_role(user, {"content_editor", "reviewer", "admin"})
    pdb, adb, wdb, wr, sp, ai = _papers_db(), _attempts_db(), _wrongbook_db(), _writing_db(), _speaking_db(), _ai_db()
    return {"papers": len(pdb["papers"]),
            "public_published": sum(1 for p in pdb["papers"].values() if p["visibility"] == "public" and p.get("published_version")),
            "attempts": len(adb["attempts"]),
            "submitted_attempts": sum(1 for a in adb["attempts"].values() if a["status"] == "submitted"),
            "wrongbook_items": len(wdb["items"]), "writing_submissions": len(wr["submissions"]),
            "speaking_sessions": len(sp["sessions"]), "ai_candidates": len(ai["candidates"]),
            "audits": pdb.get("audits", [])[-100:], "systems": [s["id"] for s in EXAM_SYSTEMS],
            "papers_detail": [_summary(p, viewer=user) for p in pdb["papers"].values()],
            "ai_candidates": list(reversed(ai["candidates"][-50:]))}
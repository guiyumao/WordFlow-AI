"""P11 AI learning coach.

Modes:
- ``mock`` (default): deterministic, offline template built only from verified facts.
- ``replay``: replays a stored fixture response (tests / historical responses).
- ``real``: not enabled in this build without an explicitly authorized call.

Every request is idempotent by ``request_id``; identical verified inputs reuse
the validated cache; invalid, empty, malformed, off-target or timed-out model
output is never stored as a formal record and degrades to a local fallback so
the daily plan and existing practice stay usable. Only a whitelisted fact set
is ever sent to a model — no username, account id, token or raw profile.
"""
from __future__ import annotations

import hashlib
import json
import re
import time
from pathlib import Path
from typing import Any

from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.models.all_models import AIResponseCacheModel
from app.services.p11 import analysis, plan as plan_service, rules, store

COACH_VERSION = "p11-coach-v1"
KINDS = ("daily_advice", "error_explain", "example_sentences", "short_text", "plan_explain", "weak_exercise")
WORD_REQUIRED = ("error_explain", "example_sentences", "short_text", "weak_exercise")
KIND_LABELS = {
    "daily_advice": "今日学习建议",
    "error_explain": "错因讲解",
    "example_sentences": "针对性例句",
    "short_text": "薄弱词短文",
    "plan_explain": "学习计划解释",
    "weak_exercise": "专项题",
}
ALLOWED_FACT_KEYS = frozenset({
    "kind", "kind_label", "word", "meaning", "weak_type", "weak_label", "weak_evidence",
    "plan_summary", "budget", "profile_summary", "rules_version",
})
_INFLIGHT: set[str] = set()
REPLAY_DIR = Path(__file__).resolve().parents[3] / "tests" / "fixtures" / "p11_replay"


def build_facts(db: Session, user_id: str, *, kind: str, word: str, now_ms: int, tz: str) -> dict[str, Any]:
    """Whitelisted, de-identified facts. Anything not listed here never leaves the server."""
    weak_doc = analysis.classify_weakness(db, user_id, now_ms=now_ms, tz=tz)
    item = next((i for i in weak_doc["items"] if i["word_key"] == rules.norm_word(word)), None) if word else None
    plan = store.get(db, user_id, store.KIND_PLAN, rules.local_date(now_ms, tz))
    summary = (plan or {}).get("summary") or {}
    profile = analysis.build_profile(db, user_id, now_ms=now_ms, tz=tz, days=7)
    review = {m["key"]: m["value"] for m in profile["dimensions"]["reviews"]["metrics"]}
    facts: dict[str, Any] = {
        "kind": kind,
        "kind_label": KIND_LABELS[kind],
        "word": word or "",
        "meaning": (item or {}).get("meaning") or "",
        "weak_type": (item or {}).get("primary_type") or "unconfirmed",
        "weak_label": (item or {}).get("primary_label") or rules.WEAK_LABELS["unconfirmed"],
        "weak_evidence": [
            {"type": e["type"], "label": e["label"], "count": e["count"]} for e in ((item or {}).get("evidence") or [])
        ][:5],
        "plan_summary": {
            "has_plan": bool(plan),
            "due_total": summary.get("due_total"),
            "due_scheduled": summary.get("due_scheduled"),
            "due_backlog": summary.get("due_backlog"),
            "weak_scheduled": summary.get("weak_scheduled"),
            "new_scheduled": summary.get("new_scheduled"),
            "est_total_sec": summary.get("est_total_sec"),
            "budget_sec": summary.get("budget_sec"),
            "rest_day": bool(plan and plan.get("rest_day")),
        },
        "budget": {k: v for k, v in ((plan or {}).get("budget") or {}).items()
                   if k in ("minutes", "new_cap", "review_cap", "target_book")},
        "profile_summary": {
            "reviews_7d": review.get("reviews_in_window"),
            "pass_rate_7d": review.get("practice_pass_rate"),
            "due_now": summary.get("due_total"),
        },
        "rules_version": rules.RULES_VERSION,
    }
    # Hard privacy guard: only whitelisted keys, and no identifier-like values.
    facts = {k: v for k, v in facts.items() if k in ALLOWED_FACT_KEYS}
    return facts


def sanitize_facts_for_storage(facts: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in facts.items() if k in ALLOWED_FACT_KEYS}


def _mock_generate(kind: str, facts: dict[str, Any]) -> dict[str, Any]:
    word = facts.get("word") or "target"
    meaning = facts.get("meaning") or "（词库暂无释义）"
    label = facts.get("weak_label") or "待确认"
    summary = facts.get("plan_summary") or {}
    budget = facts.get("budget") or {}
    minutes = budget.get("minutes") or 15
    due = summary.get("due_total") or 0
    backlog = summary.get("due_backlog") or 0
    if kind == "daily_advice":
        return {
            "summary": f"今天建议先完成到期复习，再安排薄弱项与新词；预算 {minutes} 分钟，" +
                       (f"当前有 {due} 个到期词" + (f"，其中 {backlog} 个因上限顺延" if backlog else "") if due else "今天没有到期复习，可安心推进薄弱项与新词"),
            "tips": [
                "先做到期复习任务，间隔越久遗忘越快。",
                "薄弱项专项练习只做回忆与辨析，不会改动 FSRS 状态。",
                "完成后在今日计划中勾选，计划会保留已完成项。",
            ],
            "example": f"Review due words first, then practise {word} in a short sentence.",
        }
    if kind == "error_explain":
        ev = facts.get("weak_evidence") or []
        ev_text = "；".join(f"{e['label']}×{e['count']}" for e in ev) or "暂无额外证据"
        return {
            "summary": f"{word}（{meaning}）被归为「{label}」，依据：{ev_text}。",
            "tips": [
                f"先回忆 {word} 的释义，再尝试独立拼写。",
                "把单词放进一个与你的场景相关的短句里，帮助迁移。",
                "若再次答错，建议加入下次复习；只有正式复习评分才会改变 FSRS。",
            ],
            "example": f"She wrote down the word {word} to remember its meaning: {meaning}.",
        }
    if kind == "example_sentences":
        return {
            "summary": f"为 {word}（{meaning}）生成两条不同语境的例句，均包含目标词。",
            "tips": ["朗读例句并遮住目标词回忆。", "尝试用目标词自己造一句。", "注意例句中的常见搭配。"],
            "example": f"In the meeting she used the word {word} correctly, and everyone understood its meaning.",
        }
    if kind == "short_text":
        return {
            "summary": f"短文围绕薄弱词 {word}（{meaning}）展开，篇幅约 35 词，难度控制在 B1。",
            "tips": ["第一遍通读理解大意。", "第二遍圈出目标词并复述其含义。", "用自己的话总结短文主旨。"],
            "example": f"Every morning Tom reads one short note. Today the note says {word}, which means {meaning}. "
                       f"He tries to use {word} in a sentence, and writes it down twice so he will not forget it.",
        }
    if kind == "plan_explain":
        return {
            "summary": f"今日计划按「到期复习 → 薄弱项 → 未完成任务 → 新词」排序，时间预算 {minutes} 分钟；"
                       f"当前到期 {due} 个，薄弱项已排 {summary.get('weak_scheduled') or 0} 个，新词 {summary.get('new_scheduled') or 0} 个。",
            "tips": [
                "到期复习优先级最高，超过上限的任务会明确标注顺延原因。",
                "同一单词在多个来源只保留一次，避免重复计数。",
                "修改预算后会保留当日已完成项，并生成新的计划版本。",
            ],
            "example": f"Use {minutes} minutes today: due reviews first, then weak words such as {word}.",
        }
    # weak_exercise
    return {
        "summary": f"针对 {word}（{meaning}，错因：{label}）设计一道回忆题与一道迁移题。",
        "tips": ["先不看提示写出单词。", "再把单词放进自己的例句。", "答错会建议加入复习，但不会自动修改 FSRS。"],
        "example": f"Please write the English word {word} for the meaning {meaning}, then use {word} in your own sentence.",
        "exercise": {
            "question": f"请根据释义「{meaning}」写出英文单词，并用它造一个句子。",
            "answer": word,
            "target_word": word,
        },
    }


def _model_call(kind: str, facts: dict[str, Any], mode: str, timeout_sec: float) -> Any:
    """Seam for tests: monkeypatch this to simulate empty output / bad JSON / timeout."""
    if mode == "mock":
        return _mock_generate(kind, facts)
    if mode == "replay":
        path = REPLAY_DIR / f"{kind}.json"
        if not path.exists():
            raise TimeoutError("replay_fixture_missing")
        return json.loads(path.read_text(encoding="utf-8"))
    raise RuntimeError("real_mode_requires_authorization")


def _parse_raw(raw: Any) -> tuple[dict[str, Any] | None, str]:
    if raw is None:
        return None, "empty_response"
    if isinstance(raw, (dict, list)):
        data = raw
    else:
        text = str(raw).strip()
        if not text:
            return None, "empty_response"
        try:
            data = json.loads(text)
        except ValueError:
            return None, "invalid_json"
    if not isinstance(data, dict):
        return None, "not_an_object"
    return data, ""


def validate_content(kind: str, word: str, content: dict[str, Any]) -> dict[str, Any]:
    """Structure, target-word, answer, language, length and difficulty checks."""
    checks: list[dict[str, Any]] = []
    errors: list[str] = []
    allowed = {"summary", "tips", "example", "exercise"}

    def check(name: str, ok: bool, detail: str = "") -> None:
        checks.append({"check": name, "passed": bool(ok), "detail": detail})
        if not ok:
            errors.append(name)

    check("shape_object", isinstance(content, dict), "响应必须是 JSON 对象")
    extra = sorted(set(content) - allowed)
    check("no_unknown_keys", not extra, f"多余字段：{extra}" if extra else "仅允许 summary/tips/example/exercise")
    summary = content.get("summary")
    check("summary_non_empty", isinstance(summary, str) and 5 <= len(summary.strip()) <= 300, f"长度 {len(summary) if isinstance(summary, str) else 0}")
    tips = content.get("tips")
    check("tips_list", isinstance(tips, list) and 1 <= len(tips) <= 5 and all(isinstance(t, str) and 2 <= len(t) <= 200 for t in tips),
          f"条数 {len(tips) if isinstance(tips, list) else 0}")
    example = content.get("example")
    if example is not None:
        ok_example = isinstance(example, str) and 5 <= len(example) <= 400
        check("example_length", ok_example, f"长度 {len(example) if isinstance(example, str) else 0}")
        if ok_example:
            words = re.findall(r"[A-Za-z']+", example)
            check("example_difficulty_words", len(words) <= 60, f"英文词数 {len(words)}")
            check("example_english", len(words) >= 3, "例句需为英文且至少 3 词")
    if isinstance(summary, str) and summary.strip():
        check("summary_chinese", bool(re.search(r"[\u4e00-\u9fff]", summary)), "中文讲解")
    target = rules.norm_word(word)
    if kind in WORD_REQUIRED:
        check("target_word_present", bool(target), "请求需带目标词")
        example_text = example if isinstance(example, str) else ""
        joined = f"{summary} {example_text} " + " ".join(tips if isinstance(tips, list) else [])
        if target:
            if len(target.split()) > 1:
                present = target in rules.norm_word(example_text)
            else:
                present = re.search(rf"(?<![a-z'-]){re.escape(target)}(?![a-z'-])", rules.norm_word(example_text)) is not None
            check("example_has_target_word", present, f"例句需包含目标词 {word}")
            check("summary_or_example_target", target in rules.norm_word(joined), f"内容需围绕目标词 {word}")
        if kind == "weak_exercise":
            exercise = content.get("exercise")
            ok_ex = isinstance(exercise, dict) and isinstance(exercise.get("question"), str) and len(exercise["question"]) >= 5 \
                and isinstance(exercise.get("answer"), str) and rules.norm_word(exercise["answer"]) == target \
                and str(exercise.get("target_word", "")).strip().lower() == target
            check("exercise_answer_matches_target", ok_ex, "专项题答案必须等于目标词")
    exercise = content.get("exercise")
    if exercise is not None and kind != "weak_exercise":
        check("exercise_shape", isinstance(exercise, dict), "exercise 必须为对象")
    return {"valid": not errors, "errors": errors, "checks": checks}


def _local_fallback(kind: str, facts: dict[str, Any]) -> dict[str, Any]:
    word = facts.get("word") or ""
    meaning = facts.get("meaning") or ""
    plan = facts.get("plan_summary") or {}
    text = (
        f"【本地规则建议】今日计划不受影响：到期 {plan.get('due_total', 0)} 个、"
        f"薄弱项已排 {plan.get('weak_scheduled', 0)} 个、新词 {plan.get('new_scheduled', 0)} 个。"
    )
    if word:
        text += f" 目标词 {word}（{meaning or '暂无释义'}）。请先完成今日计划中的任务，稍后可重试个性化建议。"
    return {"summary": text, "tips": ["AI 建议暂不可用，可继续使用今日计划与薄弱项练习。", "稍后在 AI 建议页重试。"]}


def _public_req(row: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in row.items() if not str(k).startswith("_")}


def suggest(db: Session, user_id: str, *, request_id: str, kind: str, word: str | None, now_ms: int, tz: str) -> dict[str, Any]:
    kind = (kind or "").strip()
    if kind not in KINDS:
        raise AppBusinessError(42221, f"不支持的建议类型：{kind}", 422)
    word = str(word or "").strip()[:128]
    if kind in WORD_REQUIRED and not word:
        raise AppBusinessError(42222, "该建议类型需要提供目标词。", 422)
    request_id = str(request_id or "").strip()
    if not request_id or len(request_id) > 64:
        raise AppBusinessError(42223, "缺少有效的 request_id（1–64 字符）。", 422)

    prefs = plan_service.get_prefs(db, user_id)
    if not prefs.get("personalization_enabled", True):
        return {"request_id": request_id, "status": "disabled", "source": "none", "valid": False, "stored": False,
                "reused": False, "cached": False, "content": None,
                "message": "个性化建议已关闭；今日计划与已有练习不受影响。"}

    window_ms = int(settings.p11_ai_rate_window_sec) * 1000
    requests = store.latest_map(db, user_id, store.KIND_REQUEST)
    recent = [r for r in requests.values() if int(r.get("created_at") or 0) > now_ms - window_ms]
    if len(recent) >= int(settings.p11_ai_rate_limit):
        raise AppBusinessError(42901, "个性化建议请求过于频繁，请稍后再试；今日计划与练习仍可正常使用。", 429)

    prev = requests.get(request_id)
    if prev:
        if prev.get("status") == "done" and prev.get("response"):
            return {**_public_req(prev["response"]), "reused": True, "cached": True, "message": "相同请求已生成，复用上次结果。"}
        if prev.get("status") == "running" and now_ms - int(prev.get("created_at") or 0) < 60_000:
            raise AppBusinessError(40962, "相同请求正在处理中，请勿重复提交。", 409)

    facts = build_facts(db, user_id, kind=kind, word=word, now_ms=now_ms, tz=tz)
    facts_hash = rules.fingerprint(facts)
    mode = (settings.p11_ai_mode or "mock").strip().lower()
    req_payload = {
        "request_id": request_id, "kind": kind, "kind_label": KIND_LABELS[kind], "word": word or None,
        "source_mode": mode, "status": "running", "created_at": now_ms, "completed_at": 0,
        "facts_hash": facts_hash, "facts": sanitize_facts_for_storage(facts),
    }
    req_row = store.put(db, user_id, store.KIND_REQUEST, request_id, req_payload)
    db.commit()
    _INFLIGHT.add(request_id)

    def _finish(payload: dict[str, Any], response: dict[str, Any] | None = None) -> dict[str, Any]:
        merged = {**req_payload, **payload, "completed_at": now_ms}
        if response is not None:
            merged["response"] = response
        saved = store.put(db, user_id, store.KIND_REQUEST, request_id, merged)
        db.commit()
        return saved

    try:
        cache_key = hashlib.sha256(f"{kind}|{word.lower()}|{facts_hash}|{COACH_VERSION}".encode("utf-8")).hexdigest()[:64]
        cache_row = db.get(AIResponseCacheModel, cache_key)
        if cache_row is not None:
            try:
                cached_content = json.loads(cache_row.response_json)
            except ValueError:
                cached_content = None
            verdict = validate_content(kind, word, cached_content) if isinstance(cached_content, dict) else {"valid": False}
            if verdict.get("valid"):
                response = {
                    "request_id": request_id, "kind": kind, "status": "ok", "source": "cache", "valid": True,
                    "stored": True, "reused": False, "cached": True, "content": cached_content,
                    "validation": {"passed": True, "checks": verdict["checks"]},
                    "degraded": False, "degraded_reason": None, "message": "命中已验证缓存，未重复调用模型。",
                }
                _finish({"status": "done", "source": "cache", "response": response})
                return response

        started = time.monotonic()
        try:
            raw = _model_call(kind, facts, mode, float(settings.p11_ai_timeout_sec))
            if time.monotonic() - started > float(settings.p11_ai_timeout_sec):
                raise TimeoutError("model_timeout")
        except TimeoutError:
            raw, fail_reason = None, "timeout"
        except Exception:
            raw, fail_reason = None, "upstream_error"
        else:
            fail_reason = ""

        content: dict[str, Any] | None = None
        if not fail_reason:
            parsed, parse_err = _parse_raw(raw)
            if parsed is None:
                fail_reason = parse_err
            else:
                verdict = validate_content(kind, word, parsed)
                if verdict["valid"]:
                    content = parsed
                else:
                    fail_reason = "validation_failed:" + ",".join(verdict["errors"])

        if content is None:
            fallback = _local_fallback(kind, facts)
            response = {
                "request_id": request_id, "kind": kind, "status": "degraded", "source": "local_fallback",
                "valid": False, "stored": False, "reused": False, "cached": False, "content": fallback,
                "degraded": True, "degraded_reason": fail_reason or "unknown",
                "message": "AI 建议暂时不可用，已降级为本地规则建议；今日计划与练习不受影响，内容未写入正式学习记录。",
            }
            _finish({"status": "failed", "source": "local_fallback", "error": fail_reason, "response": response})
            return response

        response = {
            "request_id": request_id, "kind": kind, "status": "ok", "source": mode, "valid": True,
            "stored": True, "reused": False, "cached": False, "content": content,
            "validation": {"passed": True, "checks": verdict["checks"]},
            "degraded": False, "degraded_reason": None, "message": "已通过结构、目标词、语言与长度校验。",
        }
        try:
            db.add(AIResponseCacheModel(cache_key=cache_key, task_type=f"p11_{kind}",
                                        response_json=json.dumps(content, ensure_ascii=False)))
            db.flush()
        except Exception:
            db.rollback()
            req_row = store.put(db, user_id, store.KIND_REQUEST, request_id, req_payload)
        _finish({"status": "done", "source": mode, "response": response})
        return response
    finally:
        _INFLIGHT.discard(request_id)


def cancel_request(db: Session, user_id: str, request_id: str, *, now_ms: int) -> dict[str, Any]:
    row = store.get(db, user_id, store.KIND_REQUEST, request_id)
    if not row:
        raise AppBusinessError(40446, "建议请求不存在。", 404)
    row = {k: v for k, v in row.items() if not str(k).startswith("_")}
    if row.get("status") == "running":
        row["status"] = "cancelled"
        row["cancelled_at"] = now_ms
        store.put(db, user_id, store.KIND_REQUEST, request_id, row)
        db.commit()
        return {"request_id": request_id, "status": "cancelled", "message": "已取消，未生成的内容不会写入记录。"}
    return {"request_id": request_id, "status": row.get("status"), "message": "请求已结束，无需取消。"}


def history(db: Session, user_id: str, *, limit: int = 20) -> list[dict[str, Any]]:
    rows = store.latest_map(db, user_id, store.KIND_REQUEST)
    done = [r for r in rows.values() if r.get("status") == "done" and isinstance(r.get("response"), dict)]
    done.sort(key=lambda r: -int(r.get("completed_at") or r.get("created_at") or 0))
    out = []
    for r in done[: max(1, min(50, limit))]:
        resp = r["response"]
        out.append({
            "request_id": r.get("request_id"), "kind": r.get("kind"), "kind_label": r.get("kind_label"),
            "word": r.get("word"), "source": r.get("source"), "created_at": r.get("created_at"),
            "completed_at": r.get("completed_at"), "content": resp.get("content"),
            "validation_passed": bool((resp.get("validation") or {}).get("passed")),
        })
    return out


def delete_history(db: Session, user_id: str) -> dict[str, Any]:
    removed = store.delete_kind(db, user_id, store.KIND_REQUEST)
    db.commit()
    return {"deleted": removed, "message": "已删除个性化建议历史；已保存的练习与计划不受影响。"}
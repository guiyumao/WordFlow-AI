"""P11 weak-item drills. Drills never touch FSRS: no review_log and no
user_word_progress row is written here; "加入复习" is only a recommendation."""
from __future__ import annotations

import hashlib
import uuid
from typing import Any

from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.services.p11 import analysis, lexicon, rules, store

MODES = ("recall", "dictation", "cloze", "confusable", "retry")
MODE_LABELS = rules.MODE_LABELS


def _seeded_order(word: str, options: list[str]) -> list[str]:
    return sorted(options, key=lambda o: hashlib.sha1(f"{word}|{o}".encode("utf-8")).hexdigest())


def public_drill(drill: dict[str, Any], *, reveal: bool = False) -> dict[str, Any]:
    out = {k: v for k, v in drill.items() if not str(k).startswith("_")}
    if not reveal:
        out.pop("answer_index", None)
        out.pop("answer_text", None)
    attempts = out.pop("attempts", [])
    out["attempts_count"] = len(attempts)
    out["result"] = out.get("result")
    return out


def create_drill(db: Session, user_id: str, *, word: str, mode: str, sentence: str | None,
                 now_ms: int, tz: str) -> dict[str, Any]:
    mode = (mode or "").strip().lower()
    if mode not in MODES:
        raise AppBusinessError(42211, f"不支持的训练方式：{mode}（可选 {', '.join(MODES)}）。", 422)
    word = str(word or "").strip()
    if not word or len(word) > 128:
        raise AppBusinessError(42212, "缺少有效的目标词。", 422)
    entry = lexicon.lookup(word) or {}
    meaning = entry.get("meaning", "")
    ipa = entry.get("ipa", "")
    pack = entry.get("pack_id") or ""
    weak_doc = analysis.classify_weakness(db, user_id, now_ms=now_ms, tz=tz)
    weak_item = next((i for i in weak_doc["items"] if i["word_key"] == rules.norm_word(word)), None)
    if not meaning and weak_item:
        meaning = weak_item.get("meaning", "")
    first, n = word[0].upper(), len(word)
    options: list[str] = []
    answer_index: int | None = None
    if mode == "confusable":
        options = lexicon.confusable_options(word, pack) or ([meaning] if meaning else [])
        if len(options) < 2:
            raise AppBusinessError(42213, "词库中暂无可用于辨析的易混选项。", 422)
        options = _seeded_order(word, options)
        answer_index = options.index(meaning)
        prompt = f"易混词辨析：请选择 {word} 的正确释义。"
    elif mode == "dictation":
        prompt = f"听写：{ipa or '（暂无音标，按释义拼写）'}；首字母 {first}，共 {n} 个字符。{('释义提示：' + meaning) if meaning else ''}"
    elif mode == "cloze":
        if sentence and sentence.strip():
            prompt = f"场景填空：{sentence.strip()}"
        else:
            prompt = f"场景填空：请写出与释义「{meaning or word}」对应的英文单词，并放入自己的例句中。"
    elif mode == "retry":
        prompt = f"错词重练：根据释义写出英文单词 —— {meaning or '（无释义）'}"
    else:
        prompt = f"回忆：根据释义写出英文单词 —— {meaning or '（无释义）'}"
    drill_id = "dr_" + uuid.uuid4().hex[:16]
    payload = {
        "drill_id": drill_id,
        "word": word,
        "word_key": rules.norm_word(word),
        "word_id": entry.get("word_id") or (weak_item or {}).get("word_id"),
        "meaning": meaning,
        "ipa": ipa,
        "pack_id": pack,
        "mode": mode,
        "mode_label": MODE_LABELS[mode],
        "prompt": prompt,
        "options": options,
        "answer_index": answer_index,
        "answer_text": word,
        "weak_type": (weak_item or {}).get("primary_type"),
        "weak_label": (weak_item or {}).get("primary_label"),
        "created_at": now_ms,
        "attempts": [],
        "result": None,
        "added_to_review": False,
        "tts_text": word if mode == "dictation" else None,
    }
    saved = store.put(db, user_id, store.KIND_DRILL, drill_id, payload)
    db.commit()
    return public_drill(saved)


def _is_correct(drill: dict[str, Any], answer: Any) -> bool:
    text = "" if answer is None else str(answer).strip()
    if drill.get("mode") == "confusable":
        if isinstance(answer, int) or (text.isdigit()):
            return int(text) == int(drill.get("answer_index"))
        return rules.norm_word(text) == rules.norm_word(drill.get("meaning", ""))
    return rules.norm_word(text) == drill.get("word_key")


def submit_drill(db: Session, user_id: str, drill_id: str, *, answer: Any, elapsed_ms: int,
                 now_ms: int, tz: str) -> dict[str, Any]:
    drill = store.get(db, user_id, store.KIND_DRILL, drill_id)
    if not drill:
        raise AppBusinessError(40445, "专项训练不存在或已过期，请重新开始。", 404)
    drill = {k: v for k, v in drill.items() if not str(k).startswith("_")}
    attempts: list[dict[str, Any]] = list(drill.get("attempts") or [])
    correct = _is_correct(drill, answer)
    first_attempt = len(attempts) == 0
    attempts.append({
        "answer": str(answer)[:128], "correct": correct, "at": now_ms,
        "elapsed_ms": max(0, int(elapsed_ms or 0)), "attempt_no": len(attempts) + 1,
    })
    weak_doc = analysis.classify_weakness(db, user_id, now_ms=now_ms, tz=tz)
    weak_item = next((i for i in weak_doc["items"] if i["word_key"] == drill.get("word_key")), None)
    primary_type = (weak_item or {}).get("primary_type") or drill.get("weak_type") or "unconfirmed"
    add_to_review = (not correct) or primary_type in ("repeated_forgetting", "hint_dependent")
    drill["attempts"] = attempts
    drill["submitted_at"] = now_ms
    drill["result"] = {
        "correct": correct,
        "correct_answer": drill.get("word") if drill.get("mode") != "confusable" else drill.get("meaning"),
        "word": drill.get("word"),
        "submitted_at": now_ms,
        "elapsed_ms": max(0, int(elapsed_ms or 0)),
        "attempt_no": len(attempts),
        "first_attempt_correct": bool(attempts[0]["correct"]),
    }
    drill["added_to_review"] = bool(drill.get("added_to_review")) or add_to_review
    store.put(db, user_id, store.KIND_DRILL, drill_id, drill)
    db.commit()
    evidence = []
    if weak_item:
        evidence = [
            {"type": e["type"], "label": e["label"], "count": e["count"],
             "last_at": e["last_at"], "details": e["details"]}
            for e in weak_item["evidence"]
        ]
    return {
        "drill_id": drill_id,
        "word": drill.get("word"),
        "mode": drill.get("mode"),
        "mode_label": drill.get("mode_label"),
        "correct": correct,
        "correct_answer": drill["result"]["correct_answer"],
        "meaning": drill.get("meaning", ""),
        "evidence": evidence,
        "weak_type": primary_type,
        "weak_label": rules.WEAK_LABELS.get(primary_type, primary_type),
        "retry_result": {
            "attempts": len(attempts),
            "first_attempt": first_attempt,
            "first_attempt_correct": bool(attempts[0]["correct"]),
            "this_attempt_correct": correct,
            "history": [{"attempt_no": a["attempt_no"], "correct": a["correct"], "at": a["at"]} for a in attempts],
        },
        "add_to_review": bool(drill.get("added_to_review")),
        "add_to_review_note": "已建议加入下次复习（仅记录建议；正式 FSRS 状态不变）" if drill.get("added_to_review")
        else "本次答对，无需加入复习",
        "fsrs_modified": False,
        "fsrs_note": "专项练习不会自动修改 FSRS；只有完成正式复习评分才会写入 review_log 与到期时间。",
    }


def drill_history(db: Session, user_id: str, *, limit: int = 30) -> list[dict[str, Any]]:
    drills = store.latest_map(db, user_id, store.KIND_DRILL)
    ordered = sorted(drills.values(), key=lambda d: -int(d.get("created_at") or 0))[: max(1, min(100, limit))]
    out = []
    for d in ordered:
        item = public_drill(d)
        result = item.get("result") or {}
        item["meaning"] = d.get("meaning", "")
        if result:
            item["result"] = {
                "correct": result.get("correct"),
                "correct_answer": result.get("correct_answer"),
                "submitted_at": result.get("submitted_at"),
                "attempt_no": result.get("attempt_no"),
            }
        out.append(item)
    return out
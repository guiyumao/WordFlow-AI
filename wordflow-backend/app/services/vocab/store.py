"""P16 vocabulary cloud: packs, study queue, review rating, sentence & note storage."""
from __future__ import annotations

import json
import time
import uuid
from typing import Any

from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.models.all_models import (
    ReviewLogModel,
    SyncChangeModel,
    UserModel,
    UserSavedSentenceModel,
    UserWordNoteModel,
    UserWordProgressModel,
)
from app.services.p14 import bridge, fsrs
from app.services.vocab import seed

MAX_TEXT = 4000


def _now_ms() -> int:
    return int(time.time() * 1000)


def _clean(value: Any, limit: int = MAX_TEXT) -> str:
    if value is None:
        return ""
    text = str(value).strip()
    if len(text) > limit:
        text = text[:limit]
    return text


def _append_change(db: Session, user_id: str, entity_type: str, entity_id: str,
                   payload: dict[str, Any], operation: str = "upsert") -> None:
    db.add(SyncChangeModel(
        user_id=user_id, entity_type=entity_type, entity_id=str(entity_id),
        operation=operation, version=1,
        payload_json=json.dumps(payload, ensure_ascii=False, default=str),
        created_at=_now_ms(),
    ))
    # Flush each change separately: SQLAlchemy otherwise batches several rows into one
    # multi-VALUES RETURNING insert, which the CloudBase gateway rejects. sync_service.py
    # and p11/store.py already flush per row for the same reason.
    db.flush()


# ---------------------------------------------------------------- vocabulary

def _pack_or_404(pack_id: str) -> dict:
    pack = seed.PACK_BY_ID.get(pack_id)
    if pack is None:
        raise AppBusinessError(40401, "词书不存在。", 404)
    return pack


def _progress_map(db: Session, user_id: str, pack_id: str) -> dict[int, UserWordProgressModel]:
    rows = (
        db.query(UserWordProgressModel)
        .filter(UserWordProgressModel.user_id == user_id,
                UserWordProgressModel.pack_id == pack_id)
        .all()
    )
    return {int(row.word_id): row for row in rows}


def _progress_view(row: UserWordProgressModel | None, now: int) -> dict[str, Any] | None:
    if row is None:
        return None
    return {
        "id": row.id,
        "word_id": row.word_id,
        "pack_id": row.pack_id,
        "word_text": row.word_text,
        "mastery_level": row.mastery_level,
        "fsrs_state": row.fsrs_state,
        "difficulty": round(float(row.difficulty or 0), 4),
        "stability": round(float(row.stability or 0), 4),
        "reps": row.reps,
        "lapses": row.lapses,
        "last_review_at": row.last_review_at,
        "due_at": row.due_at,
        "is_due": bool(row.reps > 0 and row.due_at and row.due_at <= now),
        "updated_at": row.updated_at,
    }


def packs_overview(db: Session, user_id: str, now: int | None = None) -> dict[str, Any]:
    now = _now_ms() if now is None else now
    rows = (
        db.query(UserWordProgressModel)
        .filter(UserWordProgressModel.user_id == user_id)
        .all()
    )
    by_pack: dict[str, list[UserWordProgressModel]] = {}
    for row in rows:
        by_pack.setdefault(row.pack_id, []).append(row)
    items = []
    for pack in seed.PACKS:
        words = seed.pack_word_ids(pack["id"])
        progress = by_pack.get(pack["id"], [])
        learned = sum(1 for p in progress if p.reps > 0)
        due = sum(1 for p in progress if p.reps > 0 and p.due_at and p.due_at <= now)
        items.append({
            **pack,
            "word_count": len(words),
            "learned": learned,
            "due": due,
        })
    return {"items": items, "server_time": now}


def pack_words(db: Session, user_id: str, pack_id: str, limit: int = 50, offset: int = 0) -> dict[str, Any]:
    _pack_or_404(pack_id)
    now = _now_ms()
    ids = seed.pack_word_ids(pack_id)
    page = ids[offset: offset + limit]
    progress = _progress_map(db, user_id, pack_id)
    items = []
    for word_id in page:
        detail = seed.word_detail(word_id)
        if detail is None:
            continue
        detail = {**detail, "pack_id": pack_id,
                  "progress": _progress_view(progress.get(word_id), now)}
        items.append(detail)
    return {"pack_id": pack_id, "total": len(ids), "items": items, "server_time": now}


def study_queue(db: Session, user_id: str, pack_id: str, mode: str = "mixed",
                limit: int = 10, now: int | None = None) -> dict[str, Any]:
    _pack_or_404(pack_id)
    now = _now_ms() if now is None else now
    mode = (mode or "mixed").strip().lower()
    if mode not in {"mixed", "new", "review"}:
        raise AppBusinessError(40001, "mode 仅支持 mixed / new / review。", 400)
    progress = _progress_map(db, user_id, pack_id)
    due_ids: list[int] = []
    new_ids: list[int] = []
    for word_id in seed.pack_word_ids(pack_id):
        row = progress.get(word_id)
        if row is not None and row.reps > 0:
            if row.due_at and row.due_at <= now:
                due_ids.append(word_id)
        else:
            new_ids.append(word_id)
    due_ids.sort(key=lambda wid: progress[wid].due_at or 0)
    ordered: list[tuple[int, str]] = []
    if mode in {"mixed", "review"}:
        ordered.extend((wid, "due") for wid in due_ids)
    if mode in {"mixed", "new"}:
        ordered.extend((wid, "new") for wid in new_ids)
    selected = ordered[:limit]
    items = []
    for word_id, state in selected:
        detail = seed.word_detail(word_id)
        if detail is None:
            continue
        items.append({
            **detail,
            "pack_id": pack_id,
            "state": state,
            "progress": _progress_view(progress.get(word_id), now),
        })
    return {
        "pack_id": pack_id,
        "mode": mode,
        "due_count": len(due_ids),
        "new_count": len(new_ids),
        "items": items,
        "server_time": now,
    }


def submit_review(db: Session, user: UserModel, body: dict[str, Any]) -> dict[str, Any]:
    now = _now_ms()
    try:
        word_id = int(body.get("word_id"))
    except (TypeError, ValueError):
        raise AppBusinessError(40001, "word_id 必须是整数。", 400)
    pack_id = _clean(body.get("pack_id"), 32)
    _pack_or_404(pack_id)
    if word_id not in seed.pack_word_ids(pack_id):
        raise AppBusinessError(40002, "该单词不在所选词书中。", 400)
    try:
        rating = int(body.get("rating"))
    except (TypeError, ValueError):
        raise AppBusinessError(40001, "rating 必须是 1~4 的整数。", 400)
    if rating not in fsrs.RATINGS:
        raise AppBusinessError(40001, "rating 必须为 1=不认识, 2=模糊, 3=认识, 4=熟练。", 400)
    try:
        duration_ms = int(body.get("duration_ms", 2500))
    except (TypeError, ValueError):
        duration_ms = 2500
    duration_ms = max(0, min(duration_ms, 600_000))
    detail = seed.word_detail(word_id)

    existing = (
        db.query(UserWordProgressModel)
        .filter(UserWordProgressModel.user_id == user.id,
                UserWordProgressModel.word_id == word_id,
                UserWordProgressModel.pack_id == pack_id)
        .first()
    )
    state = None
    if existing is not None and existing.reps > 0 and existing.stability:
        state = {
            "stability": float(existing.stability),
            "difficulty": float(existing.difficulty or 5.0),
            "reps": int(existing.reps),
            "lapses": int(existing.lapses),
            "last_review_at": int(existing.last_review_at or 0),
        }
    try:
        sched = fsrs.schedule(state, rating, now)
    except fsrs.SchedulerError as exc:
        raise AppBusinessError(40001, str(exc), 400) from exc
    after = sched["state_after"]

    state_before = int(existing.fsrs_state) if existing is not None else 0
    stability_before = float(existing.stability or 0.0) if existing is not None else 0.0
    difficulty_before = float(existing.difficulty or 5.0) if existing is not None else 5.0
    mastery = int(existing.mastery_level or 0) if existing is not None else 0
    mastery = max(0, min(5, mastery + (1 if rating >= 3 else -1)))

    if existing is None:
        existing = UserWordProgressModel(
            id="web-" + uuid.uuid4().hex[:28], user_id=user.id, word_id=word_id,
            word_text=detail["word"] if detail else "", pack_id=pack_id,
            is_in_wordbook=False, is_favorite=False,
        )
        db.add(existing)
    existing.word_text = detail["word"] if detail else existing.word_text
    existing.mastery_level = mastery
    existing.fsrs_state = 2
    existing.difficulty = float(after["difficulty"])
    existing.stability = float(after["stability"])
    existing.reps = int(after["reps"])
    existing.lapses = int(after["lapses"])
    existing.last_review_at = int(after["last_review_at"])
    existing.due_at = int(after["due_at"])
    existing.updated_at = now
    db.flush()

    log = ReviewLogModel(
        id="weblog-" + uuid.uuid4().hex[:28], user_id=user.id, progress_id=existing.id,
        rating=rating, state_before=state_before, stability_before=stability_before,
        difficulty_before=difficulty_before, elapsed_days=float(sched["elapsed_days"]),
        scheduled_days=float(sched["interval_days"]), review_duration_ms=duration_ms,
        reviewed_at=now, voided_at=0,
    )
    db.add(log)
    db.flush()

    _append_change(db, user.id, "progress", existing.id, {
        "id": existing.id, "word_id": existing.word_id, "word_text": existing.word_text,
        "pack_id": existing.pack_id, "mastery_level": existing.mastery_level,
        "fsrs_state": existing.fsrs_state, "difficulty": existing.difficulty,
        "stability": existing.stability, "reps": existing.reps, "lapses": existing.lapses,
        "last_review_at": existing.last_review_at, "due_at": existing.due_at,
        "updated_at": existing.updated_at,
    })
    _append_change(db, user.id, "review_log", log.id, {
        "id": log.id, "progress_id": log.progress_id, "rating": log.rating,
        "reviewed_at": log.reviewed_at, "scheduled_days": log.scheduled_days,
    })
    db.commit()

    # Cross-module bridge (P14 analytics): runs after the business commit so a broken
    # analytics store can never fail or roll back the review. The return value below is
    # untouched, so the response contract stays byte-identical.
    bridge.record_vocab_review(
        user.id, log_id=log.id, word=(detail["word"] if detail else existing.word_text) or "",
        pack_id=pack_id, rating=rating, duration_ms=duration_ms, reviewed_at_ms=now,
        tz=body.get("tz") if isinstance(body, dict) else None,
    )

    return {
        "progress": _progress_view(existing, now),
        "review": {
            "id": log.id,
            "rating": rating,
            "rating_name": sched["rating_name"],
            "phase": sched["phase"],
            "interval_days": sched["interval_days"],
            "due_at": int(after["due_at"]),
            "reviewed_at": now,
            "model": sched["model"],
        },
    }


# --------------------------------------------------------- sentences & notes

def _sentence_view(row: UserSavedSentenceModel) -> dict[str, Any]:
    return {
        "id": row.id,
        "word_id": row.word_id,
        "pack_id": row.pack_id,
        "word_text": row.word_text,
        "sentence_en": row.sentence_en,
        "sentence_zh": row.sentence_zh or "",
        "created_at": row.created_at,
        "updated_at": row.updated_at,
        "deleted_at": row.deleted_at,
    }


def _note_view(row: UserWordNoteModel) -> dict[str, Any]:
    return {
        "id": row.id,
        "word_id": row.word_id,
        "pack_id": row.pack_id,
        "word_text": row.word_text,
        "content": row.content,
        "updated_at": row.updated_at,
        "deleted_at": row.deleted_at,
    }


def list_sentences(db: Session, user_id: str, include_deleted: bool = False) -> dict[str, Any]:
    query = db.query(UserSavedSentenceModel).filter(UserSavedSentenceModel.user_id == user_id)
    if not include_deleted:
        query = query.filter(UserSavedSentenceModel.deleted_at == 0)
    rows = query.order_by(UserSavedSentenceModel.updated_at.desc()).all()
    return {"items": [_sentence_view(r) for r in rows], "total": len(rows),
            "server_time": _now_ms()}


def put_sentence(db: Session, user: UserModel, body: dict[str, Any]) -> dict[str, Any]:
    sentence_en = _clean(body.get("sentence_en"))
    word_text = _clean(body.get("word_text"), 128)
    if not sentence_en:
        raise AppBusinessError(40001, "sentence_en 不能为空。", 400)
    if not word_text:
        raise AppBusinessError(40001, "word_text 不能为空。", 400)
    try:
        word_id = int(body.get("word_id", 0))
    except (TypeError, ValueError):
        raise AppBusinessError(40001, "word_id 必须是整数。", 400)
    pack_id = _clean(body.get("pack_id"), 32)
    sentence_zh = _clean(body.get("sentence_zh"))
    now = _now_ms()
    sid = _clean(body.get("id"), 64) or ("sentence-" + uuid.uuid4().hex[:24])

    row = db.get(UserSavedSentenceModel, sid)
    if row is not None and row.user_id != user.id:
        raise AppBusinessError(40901, "该例句记录不属于当前账号。", 409)
    if row is None:
        row = UserSavedSentenceModel(
            id=sid, user_id=user.id, created_at=int(body.get("created_at") or now),
            updated_at=now, deleted_at=0,
        )
        db.add(row)
    row.word_id = word_id
    row.pack_id = pack_id
    row.word_text = word_text
    row.sentence_en = sentence_en
    row.sentence_zh = sentence_zh
    row.updated_at = now
    row.deleted_at = 0
    db.flush()
    _append_change(db, user.id, "saved_sentence", row.id, _sentence_view(row))
    db.commit()
    return {"item": _sentence_view(row), "server_time": now}


def delete_sentence(db: Session, user: UserModel, sentence_id: str) -> dict[str, Any]:
    row = db.get(UserSavedSentenceModel, sentence_id)
    if row is None:
        raise AppBusinessError(40401, "例句记录不存在。", 404)
    if row.user_id != user.id:
        raise AppBusinessError(40301, "无权操作该例句记录。", 403)
    now = _now_ms()
    row.deleted_at = now
    row.updated_at = now
    db.flush()
    _append_change(db, user.id, "saved_sentence", row.id, _sentence_view(row), "delete")
    db.commit()
    return {"id": row.id, "deleted": True, "deleted_at": now}


def list_notes(db: Session, user_id: str, include_deleted: bool = False) -> dict[str, Any]:
    query = db.query(UserWordNoteModel).filter(UserWordNoteModel.user_id == user_id)
    if not include_deleted:
        query = query.filter(UserWordNoteModel.deleted_at == 0)
    rows = query.order_by(UserWordNoteModel.updated_at.desc()).all()
    return {"items": [_note_view(r) for r in rows], "total": len(rows), "server_time": _now_ms()}


def put_note(db: Session, user: UserModel, body: dict[str, Any]) -> dict[str, Any]:
    content = _clean(body.get("content"))
    if not content:
        raise AppBusinessError(40001, "笔记内容不能为空。", 400)
    try:
        word_id = int(body.get("word_id", 0))
    except (TypeError, ValueError):
        raise AppBusinessError(40001, "word_id 必须是整数。", 400)
    pack_id = _clean(body.get("pack_id"), 32)
    word_text = _clean(body.get("word_text"), 128)
    now = _now_ms()
    requested_id = _clean(body.get("id"), 64)

    row = (
        db.query(UserWordNoteModel)
        .filter(UserWordNoteModel.user_id == user.id,
                UserWordNoteModel.word_id == word_id,
                UserWordNoteModel.pack_id == pack_id)
        .first()
    )
    if row is None:
        if requested_id:
            clash = db.get(UserWordNoteModel, requested_id)
            if clash is not None and clash.user_id != user.id:
                raise AppBusinessError(40901, "该笔记记录不属于当前账号。", 409)
            if clash is not None and clash.user_id == user.id:
                row = clash  # same user re-using an id for another word: adopt only if free target
                if row.word_id != word_id or row.pack_id != pack_id:
                    raise AppBusinessError(40002, "笔记 id 已被该账号的其他单词占用。", 400)
        if row is None:
            row = UserWordNoteModel(
                id=requested_id or ("note-" + uuid.uuid4().hex[:24]), user_id=user.id,
                word_id=word_id, pack_id=pack_id,
            )
            db.add(row)
    row.word_text = word_text or row.word_text
    row.content = content
    row.updated_at = now
    row.deleted_at = 0
    db.flush()
    _append_change(db, user.id, "word_note", row.id, _note_view(row))
    db.commit()
    return {"item": _note_view(row), "server_time": now}


def delete_note(db: Session, user: UserModel, note_id: str) -> dict[str, Any]:
    row = db.get(UserWordNoteModel, note_id)
    if row is None:
        raise AppBusinessError(40401, "笔记不存在。", 404)
    if row.user_id != user.id:
        raise AppBusinessError(40301, "无权操作该笔记。", 403)
    now = _now_ms()
    row.deleted_at = now
    row.updated_at = now
    db.flush()
    _append_change(db, user.id, "word_note", row.id, _note_view(row), "delete")
    db.commit()
    return {"id": row.id, "deleted": True, "deleted_at": now}
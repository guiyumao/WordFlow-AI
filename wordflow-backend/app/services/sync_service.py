"""Batch upsert plus append-only change feed shared by push and legacy submit."""
import json
import time
from typing import Any

from sqlalchemy import text
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.models.all_models import (
    CheckinRecordModel,
    ExamAttemptModel,
    ReviewLogModel,
    SyncChangeModel,
    UserWordProgressModel,
    WrongQuestionModel,
)
from app.schemas.sync_schemas import SyncBatchRequest
from app.services.p14 import bridge

PROGRESS_FIELDS = (
    "word_id", "word_text", "pack_id", "is_in_wordbook", "is_favorite", "mastery_level",
    "fsrs_state", "difficulty", "stability", "reps", "lapses", "last_review_at", "due_at",
    "updated_at",
)
REVIEW_FIELDS = (
    "progress_id", "rating", "state_before", "stability_before", "difficulty_before",
    "elapsed_days", "scheduled_days", "review_duration_ms", "reviewed_at", "voided_at",
)
ATTEMPT_FIELDS = (
    "paper_id", "mode", "objective_score", "subjective_est_score", "elapsed_sec",
    "answers_json", "submitted_at",
)
WRONG_FIELDS = (
    "system_id", "paper_year", "question_type", "wrong_count", "last_user_answer",
    "ai_diagnosis", "is_resolved", "updated_at",
)


def _now_ms() -> int:
    return int(time.time() * 1000)


def _append_change(db: Session, user_id: str, entity_type: str, entity_id: str,
                   payload: dict[str, Any], operation: str = "upsert") -> int:
    row = SyncChangeModel(
        user_id=user_id, entity_type=entity_type, entity_id=str(entity_id),
        operation=operation, version=1,
        payload_json=json.dumps(payload, ensure_ascii=False, default=str),
        created_at=_now_ms(),
    )
    db.add(row)
    db.flush()
    return int(row.seq)


def _progress_newer(existing: UserWordProgressModel, item) -> bool:
    if item.updated_at > existing.updated_at:
        return True
    if item.updated_at == existing.updated_at and item.reps > existing.reps:
        return True
    return (item.updated_at == existing.updated_at and item.reps == existing.reps
            and item.last_review_at > existing.last_review_at)


def _snapshot(model) -> dict[str, Any]:
    data = {}
    for column in model.__table__.columns:
        value = getattr(model, column.key, None)
        if hasattr(value, "isoformat"):
            value = value.isoformat()
        data[column.key] = value
    return data


def apply_batch(db: Session, user_id: str, device_id: str, batch: SyncBatchRequest) -> dict[str, Any]:
    # PostgreSQL: serialise concurrent pushes of the SAME user for the duration of this
    # transaction. Without it two phones that race on one word would both see "row missing"
    # and one insert would hit uq_user_word_progress, turning a valid device into a 500.
    if db.get_bind().dialect.name == "postgresql":
        db.execute(
            text("select pg_advisory_xact_lock(hashtext(:key))"),
            {"key": f"wordflow-sync-{user_id}"},
        )
    conflicts: list[dict[str, str]] = []
    synced_progress: list[str] = []
    synced_logs: list[str] = []
    synced_attempts: list[str] = []
    synced_wrong: list[str] = []
    synced_checkins: list[str] = []
    last_seq = 0
    # P14 bridge payload, resolved while the transaction is still open and written after
    # db.commit() below (see app/services/p14/bridge.py).
    bridge_reviews: list[dict[str, Any]] = []

    for item in batch.progress_items:
        existing = db.get(UserWordProgressModel, item.id)
        if existing is not None and existing.user_id != user_id:
            conflicts.append({"entity_type": "progress", "entity_id": item.id, "reason": "owned_by_other_user"})
            continue
        duplicate = (
            db.query(UserWordProgressModel)
            .filter(UserWordProgressModel.user_id == user_id,
                    UserWordProgressModel.word_id == item.word_id,
                    UserWordProgressModel.pack_id == item.pack_id,
                    UserWordProgressModel.id != item.id)
            .first()
        )
        if duplicate is not None:
            conflicts.append({"entity_type": "progress", "entity_id": item.id, "reason": "duplicate_word"})
            continue
        values = {field: getattr(item, field) for field in PROGRESS_FIELDS}
        if existing is None:
            existing = UserWordProgressModel(id=item.id, user_id=user_id, **values)
            db.add(existing)
        elif _progress_newer(existing, item):
            for field, value in values.items():
                setattr(existing, field, value)
        db.flush()
        synced_progress.append(item.id)
        last_seq = max(last_seq, _append_change(db, user_id, "progress", item.id, _snapshot(existing)))

    for log in batch.review_logs:
        existing = db.get(ReviewLogModel, log.id)
        if existing is not None and existing.user_id != user_id:
            conflicts.append({"entity_type": "review_log", "entity_id": log.id, "reason": "owned_by_other_user"})
            continue
        values = {field: getattr(log, field) for field in REVIEW_FIELDS}
        if existing is None:
            existing = ReviewLogModel(id=log.id, user_id=user_id, **values)
            db.add(existing)
        elif log.voided_at > existing.voided_at:
            existing.voided_at = log.voided_at
        db.flush()
        synced_logs.append(log.id)
        last_seq = max(last_seq, _append_change(db, user_id, "review_log", log.id, _snapshot(existing)))
        # Accepted (not voided) logs are bridged to P14; replayed batches collide on the
        # deterministic event_id, which is what lets a previously failed bridge backfill.
        if int(getattr(existing, "voided_at", 0) or 0) == 0:
            bridge_reviews.append({
                "log_id": str(log.id),
                "progress_id": str(log.progress_id or ""),
                "rating": int(log.rating or 0),
                "duration_ms": int(log.review_duration_ms or 0),
                "reviewed_at_ms": int(log.reviewed_at or 0),
                "word": "",
                "pack_id": "",
            })

    for attempt in batch.exam_attempts:
        existing = db.get(ExamAttemptModel, attempt.id)
        if existing is not None and existing.user_id != user_id:
            conflicts.append({"entity_type": "exam_attempt", "entity_id": attempt.id,
                              "reason": "owned_by_other_user"})
            continue
        values = {field: getattr(attempt, field) for field in ATTEMPT_FIELDS}
        if existing is None:
            existing = ExamAttemptModel(id=attempt.id, user_id=user_id, **values)
            db.add(existing)
        elif attempt.submitted_at > existing.submitted_at:
            for field, value in values.items():
                setattr(existing, field, value)
        db.flush()
        synced_attempts.append(attempt.id)
        last_seq = max(last_seq, _append_change(db, user_id, "exam_attempt", attempt.id, _snapshot(existing)))

    for wrong in batch.wrong_questions:
        existing = db.get(WrongQuestionModel, (user_id, wrong.question_id))
        values = {field: getattr(wrong, field) for field in WRONG_FIELDS}
        if existing is None:
            existing = WrongQuestionModel(user_id=user_id, question_id=wrong.question_id, **values)
            db.add(existing)
        elif wrong.updated_at > existing.updated_at:
            for field, value in values.items():
                setattr(existing, field, value)
        db.flush()
        synced_wrong.append(wrong.question_id)
        last_seq = max(last_seq, _append_change(db, user_id, "wrong_question", wrong.question_id,
                                                _snapshot(existing)))

    insert = pg_insert if db.get_bind().dialect.name == "postgresql" else sqlite_insert
    for checkin in batch.checkins:
        statement = insert(CheckinRecordModel.__table__).values(
            user_id=user_id, checkin_date=checkin.checkin_date,
            created_at=checkin.created_at or _now_ms(), source_device=device_id,
        ).on_conflict_do_nothing(index_elements=["user_id", "checkin_date"])
        inserted = db.execute(statement.returning(CheckinRecordModel.checkin_date)).scalar_one_or_none()
        synced_checkins.append(checkin.checkin_date)
        if inserted is not None:
            row = db.get(CheckinRecordModel, (user_id, checkin.checkin_date))
            last_seq = max(last_seq, _append_change(db, user_id, "checkin", checkin.checkin_date, _snapshot(row)))

    # Resolve word/pack for the bridged reviews from the progress rows the device owns.
    if bridge_reviews:
        progress_ids = sorted({item["progress_id"] for item in bridge_reviews if item["progress_id"]})
        by_id: dict[str, UserWordProgressModel] = {}
        if progress_ids:
            rows = (
                db.query(UserWordProgressModel)
                .filter(UserWordProgressModel.user_id == user_id,
                        UserWordProgressModel.id.in_(progress_ids))
                .all()
            )
            by_id = {str(row.id): row for row in rows}
        for item in bridge_reviews:
            row = by_id.get(item["progress_id"])
            if row is not None:
                item["word"] = str(row.word_text or "")
                item["pack_id"] = str(row.pack_id or "")

    db.commit()

    # Cross-module bridge (P14 analytics): after commit, never raises, never alters the
    # return payload below.
    if bridge_reviews:
        bridge.record_vocab_reviews(user_id, bridge_reviews)
    if synced_checkins:
        bridge.record_checkins(user_id, synced_checkins)

    return {
        "synced_progress_ids": synced_progress,
        "synced_log_ids": synced_logs,
        "synced_attempt_ids": synced_attempts,
        "synced_wrong_ids": synced_wrong,
        "synced_checkin_dates": synced_checkins,
        "conflicts": conflicts,
        "cursor": last_seq or current_cursor(db, user_id),
    }


def rebridge_recorded(db: Session, user_id: str, recorded_result: dict[str, Any] | None) -> None:
    """Idempotent P14 backfill for an idempotent ``/sync/push`` replay.

    ``operation_id`` replays return the stored result without entering :func:`apply_batch`,
    so a first attempt whose bridge failed could never be repaired. This re-derives the same
    events from the *committed main-database rows*: the deterministic event ids make a
    healthy replay a pure duplicate (no double counting), and only rows owned by
    ``user_id`` are touched. Never raises — the caller's response must stay untouched.
    """
    if not isinstance(recorded_result, dict):
        return
    try:
        log_ids = [str(item) for item in (recorded_result.get("synced_log_ids") or []) if str(item)]
        checkin_days = [str(item) for item in (recorded_result.get("synced_checkin_dates") or []) if str(item)]
        if not log_ids and not checkin_days:
            return
        reviews: list[dict[str, Any]] = []
        if log_ids:
            logs = (
                db.query(ReviewLogModel)
                .filter(ReviewLogModel.user_id == user_id, ReviewLogModel.id.in_(log_ids))
                .all()
            )
            progress_ids = sorted({str(log.progress_id) for log in logs if log.progress_id})
            progress_by_id: dict[str, UserWordProgressModel] = {}
            if progress_ids:
                rows = (
                    db.query(UserWordProgressModel)
                    .filter(UserWordProgressModel.user_id == user_id,
                            UserWordProgressModel.id.in_(progress_ids))
                    .all()
                )
                progress_by_id = {str(row.id): row for row in rows}
            for log in logs:
                if int(getattr(log, "voided_at", 0) or 0) != 0:
                    continue
                progress = progress_by_id.get(str(log.progress_id))
                reviews.append({
                    "log_id": str(log.id),
                    "rating": int(log.rating or 0),
                    "duration_ms": int(log.review_duration_ms or 0),
                    "reviewed_at_ms": int(log.reviewed_at or 0),
                    # Unknown progress (other account / already deleted) -> empty word/book.
                    "word": str(progress.word_text or "") if progress is not None else "",
                    "pack_id": str(progress.pack_id or "") if progress is not None else "",
                })
        if reviews:
            bridge.record_vocab_reviews(user_id, reviews)
        if checkin_days:
            bridge.record_checkins(user_id, checkin_days)
    except Exception as exc:  # never let a compensation turn a 200 replay into a 500
        bridge.logger.warning(
            "%s rebridge_failed user_id=%s source_type=sync_replay source_id=%s error_type=%s error=%s",
            bridge.BRIDGE_LOG_PREFIX, user_id,
            str((recorded_result or {}).get("cursor", "")) if isinstance(recorded_result, dict) else "",
            type(exc).__name__, exc,
        )


def current_cursor(db: Session, user_id: str) -> int:
    value = (
        db.query(SyncChangeModel.seq)
        .filter(SyncChangeModel.user_id == user_id)
        .order_by(SyncChangeModel.seq.desc())
        .limit(1)
        .scalar()
    )
    return int(value or 0)


def pull_changes(db: Session, user_id: str, cursor: int, limit: int = 200) -> dict[str, Any]:
    rows = (
        db.query(SyncChangeModel)
        .filter(SyncChangeModel.user_id == user_id, SyncChangeModel.seq > cursor)
        .order_by(SyncChangeModel.seq.asc())
        .limit(limit + 1)
        .all()
    )
    has_more = len(rows) > limit
    rows = rows[:limit]
    return {
        "changes": [
            {
                "seq": int(row.seq),
                "entity_type": row.entity_type,
                "entity_id": row.entity_id,
                "operation": row.operation,
                "version": row.version,
                "payload": json.loads(row.payload_json or "{}"),
                "created_at": row.created_at,
            }
            for row in rows
        ],
        "cursor": int(rows[-1].seq) if rows else cursor,
        "has_more": has_more,
    }


def sync_status(db: Session, user_id: str) -> dict[str, Any]:
    counts = {
        "progress": db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).count(),
        "review_logs": db.query(ReviewLogModel).filter(ReviewLogModel.user_id == user_id).count(),
        "exam_attempts": db.query(ExamAttemptModel).filter(ExamAttemptModel.user_id == user_id).count(),
        "wrong_questions": db.query(WrongQuestionModel).filter(WrongQuestionModel.user_id == user_id).count(),
        "checkins": db.query(CheckinRecordModel).filter(CheckinRecordModel.user_id == user_id).count(),
    }
    last = (
        db.query(SyncChangeModel.created_at)
        .filter(SyncChangeModel.user_id == user_id)
        .order_by(SyncChangeModel.seq.desc())
        .limit(1)
        .scalar()
    )
    return {"cursor": current_cursor(db, user_id), "counts": counts,
            "last_change_at": int(last or 0), "server_time": _now_ms()}


def guard_conflicts(result: dict[str, Any]) -> None:
    if result["conflicts"]:
        raise AppBusinessError(
            40920,
            "同步数据存在归属或重复冲突，请先拉取服务端最新数据后重试。",
            409,
        )

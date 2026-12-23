"""P14 write-side bridge: turns committed business records into P14 events.

Contract: every public function is safe to call *after* the business transaction has been
committed. They never raise — failures are logged (with fixed user/source fields) and
reported as ``False`` so the caller's response stays byte-identical to before.

The bridge only maps "business fields -> P14 event fields". All event semantics
(``tz`` / ``occurred_at`` / ``local_date`` / clock-skew clamp / primary-key idempotency /
``data_version`` invalidation) stay in :mod:`app.services.p14.store` and are reused as-is.
"""
from __future__ import annotations

import logging
import time
from datetime import date, datetime
from typing import Any
from zoneinfo import ZoneInfo

from app.services.p14 import store as p14_store

#: Log prefix + logger name are part of the diagnosis contract (P1-1): grep-able and
#: assertable through ``caplog`` (``record.name == "wordflow.p14.bridge"``).
BRIDGE_LOG_PREFIX = "p14.bridge"
DEFAULT_TZ = "Asia/Shanghai"
MAX_BATCH = 500  # aligned with p14.store.MAX_BATCH
MAX_DURATION_SEC = 14400  # aligned with p14.store._norm_event clamp

logger = logging.getLogger("wordflow.p14.bridge")


# --------------------------------------------------------------------- helpers

def _now_ms() -> int:
    return int(time.time() * 1000)


def _int(value: Any, default: int = 0) -> int:
    """Best-effort int conversion: a malformed business field must never raise here."""
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return default


def _bridge_user(user_id: str) -> dict[str, str]:
    """Shape accepted by ``p14.store._actor`` / ``_role`` (dict with an ``id`` key)."""
    return {"id": str(user_id or ""), "role": ""}


def _safe_tz(tz: str | None) -> str:
    """Never raise on a bad timezone: fall back to ``DEFAULT_TZ``.

    ``p14.store._check_tz`` raises 42270; a client-supplied bad ``tz`` must never turn a
    successful vocab review into an error, so the bridge normalises instead.
    """
    name = str(tz or "").strip() or DEFAULT_TZ
    try:
        ZoneInfo(name)
    except Exception:
        return DEFAULT_TZ
    return name


def _day_anchor_ms(day: str, tz: str) -> int:
    """Epoch ms of local 12:00 on ``day``; keeps ``local_date`` == ``checkin_date``."""
    tzname = _safe_tz(tz)
    try:
        parsed = date.fromisoformat(str(day or "").strip())
    except Exception:
        return _now_ms()
    try:
        anchor = datetime(parsed.year, parsed.month, parsed.day, 12, 0, 0, tzinfo=ZoneInfo(tzname))
    except Exception:
        anchor = datetime(parsed.year, parsed.month, parsed.day, 12, 0, 0, tzinfo=ZoneInfo(DEFAULT_TZ))
    return int(anchor.timestamp() * 1000)


def _duration_sec(duration_ms: int | float | None) -> int:
    """Whole seconds of study time, floored so a sub-second review never inflates stats."""
    try:
        ms = int(duration_ms or 0)
    except (TypeError, ValueError):
        ms = 0
    if ms <= 0:
        return 0
    return max(0, min(MAX_DURATION_SEC, ms // 1000))


def _occurred_ms(value: int | float | None) -> int:
    """Millisecond timestamp, defaulting to "now" when the record carries nothing usable."""
    try:
        ms = int(value or 0)
    except (TypeError, ValueError):
        ms = 0
    return ms if ms > 0 else _now_ms()


def _outcome_for_rating(rating: int) -> str:
    """3/4 (认识/熟练) count as a correct recall, 1/2 (不认识/模糊) as a miss."""
    try:
        value = int(rating)
    except (TypeError, ValueError):
        value = 0
    return "correct" if value >= 3 else "wrong"


def _source(source_type: str) -> str:
    return f"bridge:{str(source_type or 'unknown')[:32]}"


# ------------------------------------------------------------------ write path

def _emit(user_id: str, events: list[dict], *, source_type: str, source_id: str) -> bool:
    """Sole write path. Returns True when every chunk was handed to the store.

    Never raises: ``ingest_events`` (and the SQLite layer below it) is fully wrapped so a
    broken analytics store can never roll back or fail the caller's business response.
    """
    items = [event for event in events if isinstance(event, dict)]
    if not items:
        return True
    uid = str(user_id or "")
    extra = {"p14_user_id": uid, "p14_source_type": str(source_type), "p14_source_id": str(source_id)}
    if not uid:
        logger.warning(
            "%s write_failed user_id=%s source_type=%s source_id=%s error_type=%s error=%s",
            BRIDGE_LOG_PREFIX, "", source_type, source_id, "MissingUserId", "user_id is empty", extra=extra,
        )
        return False
    ok = True
    for start in range(0, len(items), MAX_BATCH):
        chunk = items[start:start + MAX_BATCH]
        try:
            result = p14_store.ingest_events(_bridge_user(uid), {"events": chunk})
        except Exception as exc:  # AppBusinessError, sqlite3.Error, OSError, ...
            logger.warning(
                "%s write_failed user_id=%s source_type=%s source_id=%s error_type=%s error=%s",
                BRIDGE_LOG_PREFIX, uid, source_type, source_id, type(exc).__name__, exc, extra=extra,
            )
            ok = False
            continue
        counts = result.get("counts") if isinstance(result, dict) else None
        counts = counts if isinstance(counts, dict) else {}
        invalid = _int(counts.get("invalid"))
        if invalid:
            detail = ""
            for item in (result.get("results") if isinstance(result, dict) else None) or []:
                if isinstance(item, dict) and item.get("status") == "invalid":
                    detail = str(item.get("message") or "")
                    break
            logger.warning(
                "%s event_invalid user_id=%s source_type=%s source_id=%s error_type=%s detail=%s",
                BRIDGE_LOG_PREFIX, uid, source_type, source_id, "InvalidEvent", detail, extra=extra,
            )
            ok = False
        logger.debug(
            "%s write_ok user_id=%s source_type=%s source_id=%s inserted=%s duplicate=%s",
            BRIDGE_LOG_PREFIX, uid, source_type, source_id,
            _int(counts.get("inserted")), _int(counts.get("duplicate")),
        )
    return ok


# ------------------------------------------------------------ vocab reviews

def _vocab_review_event(log_id: str, word: str, pack_id: str, rating: int, duration_ms: int,
                        reviewed_at_ms: int, tz: str, source_type: str) -> dict:
    return {
        # Idempotency key: one event per committed ReviewLog row, shared by the Web
        # review path and the Android sync batch path (same primary key -> one row).
        "event_id": f"vocab-review:{log_id}",
        "type": "vocab_review",
        "occurred_at": _occurred_ms(reviewed_at_ms),
        "tz": tz,
        "word": str(word or ""),
        "book_id": str(pack_id or ""),
        "duration_sec": _duration_sec(duration_ms),
        "outcome": _outcome_for_rating(rating),
        "source": _source(source_type),
        "payload": {
            "rating": _int(rating),
            "pack_id": str(pack_id or ""),
            "log_id": str(log_id),
            "duration_ms": _int(duration_ms),
            "bridge_source": str(source_type),
        },
    }


def record_vocab_review(user_id: str, *, log_id: str, word: str, pack_id: str, rating: int,
                        duration_ms: int, reviewed_at_ms: int, tz: str | None = None,
                        source_type: str = "vocab_review") -> bool:
    """Bridge one committed ``ReviewLog`` (``POST /api/v1/vocab/review``) into P14."""
    event = _vocab_review_event(str(log_id), word, pack_id, rating, duration_ms, reviewed_at_ms,
                                _safe_tz(tz), source_type)
    return _emit(user_id, [event], source_type=source_type, source_id=str(log_id))


def record_vocab_reviews(user_id: str, items: list[dict], *, tz: str | None = None,
                         source_type: str = "sync_review") -> bool:
    """Bridge the review logs accepted by one ``sync_service.apply_batch`` call.

    ``items`` entries: ``{"log_id", "word", "pack_id", "rating", "duration_ms", "reviewed_at_ms"}``.
    Already-bridged records simply collide on the primary key (``duplicate``), which is what
    makes "replay after a failed bridge" able to backfill without double counting.
    """
    tzname = _safe_tz(tz)
    events: list[dict] = []
    log_ids: list[str] = []
    for item in items or []:
        if not isinstance(item, dict):
            continue
        log_id = str(item.get("log_id") or "").strip()
        if not log_id:
            continue
        log_ids.append(log_id)
        events.append(_vocab_review_event(
            log_id, item.get("word") or "", item.get("pack_id") or "", item.get("rating") or 0,
            item.get("duration_ms") or 0, item.get("reviewed_at_ms") or 0, tzname, source_type,
        ))
    if not events:
        return True
    head = ",".join(log_ids[:3]) + (f"+{len(log_ids) - 3}" if len(log_ids) > 3 else "")
    return _emit(user_id, events, source_type=source_type, source_id=head)


# ------------------------------------------------------------------ check-ins

def _checkin_event(user_id: str, day: str, tz: str, occurred_at_ms: int, source_type: str) -> dict:
    return {
        # One event per (user, local day): a repeated check-in of the same day is a duplicate.
        "event_id": f"checkin:{user_id}:{day}",
        "type": "checkin",
        "occurred_at": _occurred_ms(occurred_at_ms),
        "tz": tz,
        "source": _source(source_type),
        "payload": {"checkin_date": str(day), "bridge_source": str(source_type)},
    }


def record_checkin(user_id: str, *, day: str, tz: str | None = None,
                   occurred_at_ms: int | None = None, source_type: str = "checkin") -> bool:
    """Bridge one committed ``CheckinRecord`` (``POST /api/v1/checkins/today``)."""
    uid = str(user_id or "")
    key = str(day or "").strip()
    if not key:
        return True
    tzname = _safe_tz(tz)
    anchor = _occurred_ms(occurred_at_ms if occurred_at_ms else _now_ms())
    event = _checkin_event(uid, key, tzname, anchor, source_type)
    return _emit(uid, [event], source_type=source_type, source_id=key)


def record_checkins(user_id: str, days: list[str], *, tz: str | None = None) -> bool:
    """Bridge the check-in days accepted by one ``sync_service.apply_batch`` call.

    Uses a local-noon anchor so ``local_date`` always equals ``checkin_date`` even when the
    device syncs days later.
    """
    uid = str(user_id or "")
    tzname = _safe_tz(tz)
    events: list[dict] = []
    keys: list[str] = []
    for raw in days or []:
        key = str(raw or "").strip()
        if not key or key in keys:
            continue
        keys.append(key)
        events.append(_checkin_event(uid, key, tzname, _day_anchor_ms(key, tzname), "checkin"))
    if not events:
        return True
    head = ",".join(keys[:3]) + (f"+{len(keys) - 3}" if len(keys) > 3 else "")
    return _emit(uid, events, source_type="checkin", source_id=head)


# ------------------------------------------------------------ scene practice

def record_scene_practice(user_id: str, *, practice_id: str, scene_key: str, target: str,
                          phrase: str, first_independent: bool, second_independent: bool,
                          completed_at_ms: int, tz: str | None = None) -> bool:
    """Bridge one committed scene practice into the two P14 ``scene_answer`` phases.

    ``independent`` mirrors the two phase flags so ``scene_phase_accuracy`` keeps its
    definition. ``word`` stays empty on purpose: ``scene_answer`` is an answer event type,
    and writing the whole sentence into ``word`` would pollute P14 ``weak_words``.
    """
    uid = str(user_id or "")
    pid = str(practice_id or "").strip()
    if not pid:
        return True
    tzname = _safe_tz(tz)
    occurred = _occurred_ms(completed_at_ms)
    events: list[dict] = []
    for phase, independent in ((1, bool(first_independent)), (2, bool(second_independent))):
        events.append({
            "event_id": f"scene-practice:{pid}:{phase}",
            "type": "scene_answer",
            "occurred_at": occurred,
            "tz": tzname,
            "phase": phase,
            "independent": independent,
            "outcome": "correct" if independent else "wrong",
            "scenario": str(scene_key or ""),
            "word": "",
            "duration_sec": 0,
            "source": _source("scene_practice"),
            "payload": {
                "practice_id": pid,
                "target": str(target or ""),
                "phrase": str(phrase or ""),
                "phase": phase,
                "bridge_source": "scene_practice",
            },
        })
    return _emit(uid, events, source_type="scene_practice", source_id=pid)

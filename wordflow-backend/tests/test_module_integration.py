"""Cross-module integration: business writes -> P14 analytics bridge (P0-1 ~ P0-4, P1-1).

Every case runs against a throw-away SQLite database (tests/conftest.py) and its own
p14_data directory (tmp_path), so nothing here touches a real database, CloudBase or the
workspace p14_data/ folder, and no network/LLM call is made.
"""
from __future__ import annotations

import logging
import time
import uuid
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

import pytest
from fastapi.testclient import TestClient

from tests.auth_helpers import register

BRIDGE_LOGGER = "wordflow.p14.bridge"
TZ = "Asia/Shanghai"


@pytest.fixture(scope="module")
def client():
    from app.main import app
    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def isolated_p14_store(tmp_path, monkeypatch, request):
    """Point the P14 store at this test's tmp_path (same style as tests/test_p14.py).

    The single exception is the test that asserts the conftest-level default isolation.
    """
    if request.node.name == "test_conftest_default_p14_data_dir_is_isolated":
        yield
        return
    from app.core.config import settings
    monkeypatch.setattr(settings, "p14_data_dir", str(tmp_path / "p14_data"))
    monkeypatch.setattr(settings, "p14_ai_mode", "mock")
    monkeypatch.setattr(settings, "p14_ai_budget_usd", 0.0)
    yield


# --------------------------------------------------------------------- helpers

def _now_ms() -> int:
    return int(time.time() * 1000)


def _today(tz: str = TZ) -> str:
    return datetime.now(ZoneInfo(tz)).date().isoformat()


def _events(user, event_type: str = "") -> dict:
    """All P14 events of the caller, optionally filtered by type."""
    query = "/api/v1/p14/events?limit=200" + (f"&type={event_type}" if event_type else "")
    response = user.get(query)
    assert response.status_code == 200, response.text
    return response.json()["data"]


def _overview(user, range_name: str = "today") -> dict:
    response = user.get(f"/api/v1/p14/stats/overview?range={range_name}&tz=Asia%2FShanghai&nocache=true")
    assert response.status_code == 200, response.text
    return response.json()["data"]


def _review(user, **overrides) -> dict:
    body = {"word_id": 1, "pack_id": "CET4", "rating": 3, "duration_ms": 1800, **overrides}
    response = user.post("/api/v1/vocab/review", json=body)
    assert response.status_code == 200, response.text
    return response.json()["data"]


def _practice_body(**overrides) -> dict:
    body = {"id": "11111111-2222-4333-8444-555555555555", "scene_key": "wind|wind the cable",
            "target": "wind", "phrase": "wind the cable",
            "first_independent": True, "second_independent": False,
            "completed_at": _now_ms(), **overrides}
    return body


def _practice(user, body: dict | None = None, **overrides) -> dict:
    """POST a scene practice; pass ``body`` to replay the very same record."""
    payload = body if body is not None else _practice_body(**overrides)
    response = user.post("/api/v1/scene-practice", json=payload)
    assert response.status_code == 200, response.text
    return payload


def _sync_payload(checkin_day: str | None = None) -> dict:
    now = _now_ms()
    suffix = uuid.uuid4().hex[:12]  # record ids are globally unique in the main DB
    return {
        "progress_items": [{
            "id": f"prog-bridge-{suffix}", "word_id": 1, "word_text": "address", "pack_id": "CET4",
            "mastery_level": 2, "fsrs_state": 2, "difficulty": 5.0, "stability": 3.0,
            "reps": 1, "lapses": 0, "last_review_at": now, "due_at": now + 86_400_000,
            "updated_at": now,
        }],
        "review_logs": [{
            "id": f"log-bridge-{suffix}", "progress_id": f"prog-bridge-{suffix}", "rating": 4,
            "state_before": 0, "stability_before": 0.0, "difficulty_before": 5.0, "elapsed_days": 0.0,
            "scheduled_days": 1.0, "review_duration_ms": 3000, "reviewed_at": now, "voided_at": 0,
        }],
        "checkins": [{"checkin_date": checkin_day or _today()}],
    }


def _break_ingest(monkeypatch):
    """Make the P14 store unwritable and return the function to restore afterwards."""
    from app.services.p14 import store as p14_store

    original = p14_store.ingest_events

    def boom(*args, **kwargs):
        raise RuntimeError("sqlite read-only")

    monkeypatch.setattr(p14_store, "ingest_events", boom)
    return original


# ------------------------------------------------------------------ isolation

def test_conftest_default_p14_data_dir_is_isolated():
    """conftest must keep the suite out of the workspace p14_data/ directory."""
    import os

    from app.core.config import settings

    env_dir = Path(os.environ["P14_DATA_DIR"])
    assert env_dir.is_absolute()
    assert env_dir != Path("p14_data")
    assert "wordflow-p14-tests-" in str(env_dir)
    assert Path(settings.p14_data_dir) != Path("p14_data")
    assert Path(settings.p14_data_dir).is_absolute()


# ------------------------------------------------------------- P0-1 (vocab)

def test_vocab_review_bridges_one_event_and_p14_stats(client):
    user = register(client)
    data = _review(user, rating=3, duration_ms=1800)

    # Contract snapshot: response shape is untouched by the bridge.
    assert set(data) == {"progress", "review"}
    review_id = data["review"]["id"]
    assert review_id.startswith("weblog-")

    overview = _overview(user)
    assert overview["empty"] is False
    metrics = overview["metrics"]
    assert metrics["vocab_review_events"]["value"] == 1
    assert metrics["review_words_distinct"]["value"] == 1
    assert metrics["review_words_distinct"]["words"] == ["address"]
    assert metrics["effective_study_minutes"]["seconds"] == 1  # 1800ms -> 1s

    listed = _events(user, "vocab_review")
    assert listed["total"] == 1
    event = listed["items"][0]
    assert event["event_id"] == "vocab-review:" + review_id
    assert event["source"] == "bridge:vocab_review"
    assert event["word"] == "address"
    assert event["book_id"] == "CET4"
    assert event["outcome"] == "correct"
    assert event["payload_obj"]["log_id"] == review_id
    assert event["payload_obj"]["rating"] == 3


def test_bridge_rating_and_duration_mapping(client):
    from app.services.p14 import bridge

    user = register(client)
    data = _review(user, rating=1, duration_ms=900)
    review_id = data["review"]["id"]

    event = next(e for e in _events(user, "vocab_review")["items"] if e["event_id"] == "vocab-review:" + review_id)
    assert event["outcome"] == "wrong"  # rating 1 (不认识) is a miss
    assert event["duration_sec"] == 0  # sub-second review never inflates study time

    # A vocab_review is not an answer event type: accuracy metrics stay untouched.
    overview = _overview(user)
    assert overview["by_type"]["vocab_review"] == 1
    assert overview["metrics"]["valid_answers"]["value"] == 0
    assert overview["metrics"]["first_independent_accuracy"]["value"] is None
    assert overview["weak_words"] == []

    # duration_sec is clamped to the P14 maximum (0-14400s) even for absurd input.
    uid = user.data["user"]["id"]
    assert bridge.record_vocab_review(uid, log_id="weblog-clamp", word="address", pack_id="CET4",
                                      rating=4, duration_ms=20_000_000, reviewed_at_ms=_now_ms()) is True
    clamped = next(e for e in _events(user, "vocab_review")["items"]
                   if e["event_id"] == "vocab-review:weblog-clamp")
    assert clamped["duration_sec"] == 14400


# ---------------------------------------------------------- P0-2 (idempotency)

def test_bridge_is_idempotent_for_replayed_request(client):
    from app.services.p14 import bridge

    user = register(client)
    uid = user.data["user"]["id"]

    # 1) The same review log bridged twice yields exactly one event.
    for _ in range(2):
        assert bridge.record_vocab_review(uid, log_id="weblog-replay-1", word="address", pack_id="CET4",
                                          rating=3, duration_ms=1800, reviewed_at_ms=_now_ms()) is True
    assert _events(user, "vocab_review")["total"] == 1

    # 2) Repeating today's check-in keeps a single checkin event.
    for _ in range(2):
        assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200
    assert _events(user, "checkin")["total"] == 1

    # 3) Replaying the same scene practice keeps the two phase events (not four).
    scene = _practice(user)
    _practice(user, body=scene)
    assert _events(user, "scene_answer")["total"] == 2

    # 4) Re-submitting the same review log over the sync endpoint adds one event only,
    #    and the legacy response still reports the log as synced both times.
    payload = _sync_payload()
    payload["checkins"] = []
    log_id = payload["review_logs"][0]["id"]
    first = user.post("/api/v1/reviews/submit", json=payload)
    second = user.post("/api/v1/reviews/submit", json=payload)
    assert first.status_code == 200 and second.status_code == 200
    assert log_id in first.json()["data"]["synced_log_ids"]
    assert log_id in second.json()["data"]["synced_log_ids"]
    assert _events(user, "vocab_review")["total"] == 2  # 1 direct + 1 from the sync batch


# ------------------------------------------------------ P0-3 / P1-1 (failure)

def test_bridge_failure_keeps_business_and_logs_fields(client, monkeypatch, caplog):
    user = register(client)
    uid = user.data["user"]["id"]
    original = _break_ingest(monkeypatch)

    with caplog.at_level(logging.WARNING):
        review = _review(user, rating=3, duration_ms=1800)
        checkin = user.post("/api/v1/checkins/today?tz=Asia%2FShanghai")
        practice = _practice(user)

    # Every business endpoint still answers 2xx with its normal payload.
    review_id = review["review"]["id"]
    assert review_id.startswith("weblog-")
    assert checkin.status_code == 200
    assert checkin.json()["data"]["checked_today"] is True
    assert practice["id"] == "11111111-2222-4333-8444-555555555555"

    # The main database really did receive the writes.
    dashboard = user.get("/api/v1/statistics/dashboard")
    assert dashboard.status_code == 200
    assert dashboard.json()["data"]["vocab"]["total_reviews"] == 1
    assert user.get("/api/v1/checkins?tz=Asia%2FShanghai").json()["data"]["checked_today"] is True
    assert user.get("/api/v1/scene-practice").json()["data"]["total"] == 1

    # Nothing reached P14 while the store was broken.
    assert _overview(user)["empty"] is True
    assert _events(user)["total"] == 0

    # Structured, greppable log records with the fixed fields (P1-1).
    records = [r for r in caplog.records if r.name == BRIDGE_LOGGER]
    assert records, "bridge failure must be logged on the wordflow.p14.bridge logger"
    review_records = [r for r in records if r.p14_source_id == review_id]
    assert len(review_records) == 1
    record = review_records[0]
    assert record.levelno == logging.WARNING
    assert record.p14_user_id == uid
    assert record.p14_source_type == "vocab_review"
    assert record.p14_source_id == review_id
    message = record.getMessage()
    assert message.startswith("p14.bridge write_failed")
    assert "error_type=RuntimeError" in message
    assert "user_id=" + uid in message and "source_id=" + review_id in message
    # No credentials or content leak into the log line.
    assert "Bearer" not in message and "password" not in message.lower()

    # The check-in and scene paths log their own sources too.
    assert any(r.p14_source_type == "checkin" for r in records)
    assert any(r.p14_source_type == "scene_practice" and r.p14_source_id == practice["id"] for r in records)

    monkeypatch.setattr("app.services.p14.store.ingest_events", original)


def test_bridge_recovers_on_replay_after_failure(client, monkeypatch, caplog):
    from app.services.p14 import bridge

    user = register(client)
    uid = user.data["user"]["id"]
    original = _break_ingest(monkeypatch)
    with caplog.at_level(logging.WARNING):
        review_id = _review(user)["review"]["id"]
        assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200
        practice = _practice(user)
    assert _events(user)["total"] == 0

    # Store is healthy again: replaying the same records backfills exactly once.
    monkeypatch.setattr("app.services.p14.store.ingest_events", original)
    assert bridge.record_vocab_review(uid, log_id=review_id, word="address", pack_id="CET4",
                                      rating=3, duration_ms=1800, reviewed_at_ms=_now_ms()) is True
    assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200
    _practice(user, body=practice)
    assert _events(user, "vocab_review")["total"] == 1
    assert _events(user, "checkin")["total"] == 1
    assert _events(user, "scene_answer")["total"] == 2
    assert _events(user)["total"] == 4

    # Replaying a second time changes nothing.
    bridge.record_vocab_review(uid, log_id=review_id, word="address", pack_id="CET4",
                               rating=3, duration_ms=1800, reviewed_at_ms=_now_ms())
    user.post("/api/v1/checkins/today?tz=Asia%2FShanghai")
    _practice(user, body=practice)
    assert _events(user)["total"] == 4


def test_invalid_tz_falls_back_and_never_fails_review(client):
    user = register(client)
    data = _review(user, tz="Not/AZone")
    assert data["review"]["id"].startswith("weblog-")
    event = _events(user, "vocab_review")["items"][0]
    assert event["tz"] == TZ  # bad tz falls back, never a 42270


# ------------------------------------------------------- P0-4 (account scope)

def test_bridge_account_isolation(client):
    a = register(client)
    b = register(client)
    a_review = _review(a)["review"]["id"]
    b_review = _review(b)["review"]["id"]

    a_events = _events(a, "vocab_review")
    b_events = _events(b, "vocab_review")
    assert a_events["total"] == 1 and b_events["total"] == 1
    a_event_id = a_events["items"][0]["event_id"]
    b_event_id = b_events["items"][0]["event_id"]
    assert a_event_id == "vocab-review:" + a_review
    assert b_event_id == "vocab-review:" + b_review
    assert a_event_id != b_event_id

    assert _overview(a)["metrics"]["vocab_review_events"]["value"] == 1
    assert _overview(b)["metrics"]["vocab_review_events"]["value"] == 1
    assert _overview(a)["summary"]["vocab_review"] == 1

    # Cross-account access to a bridged event is still refused.
    response = a.patch(f"/api/v1/p14/events/{b_event_id}", json={"outcome": "wrong"})
    assert response.status_code == 404
    assert response.json()["code"] == 40470


# ----------------------------------------------------------- check-in bridge

def test_checkin_bridge_single_event_and_shared_dedupe(client):
    user = register(client)
    uid = user.data["user"]["id"]
    today = _today()

    assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200
    listed = _events(user, "checkin")
    assert listed["total"] == 1
    event = listed["items"][0]
    assert event["event_id"] == f"checkin:{uid}:{today}"
    assert event["local_date"] == today
    assert event["payload_obj"]["checkin_date"] == today

    # The explicit upload path shares the same primary key -> duplicate, not a second event.
    manual = user.post("/api/v1/p14/events", json={
        "event_id": f"checkin:{uid}:{today}", "type": "checkin", "tz": TZ,
        "occurred_at": _now_ms(), "payload": {"checkin_date": today},
    })
    assert manual.status_code == 200
    assert manual.json()["data"]["counts"]["duplicate"] == 1
    assert _events(user, "checkin")["total"] == 1

    # Repeating the check-in stays at one event.
    assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200
    assert _events(user, "checkin")["total"] == 1


# ----------------------------------------------------------- scene practice

def test_scene_practice_two_phase_events_and_metrics(client):
    user = register(client)
    body = _practice(user, first_independent=True, second_independent=False)

    listed = _events(user, "scene_answer")
    assert listed["total"] == 2
    by_phase = {e["phase"]: e for e in listed["items"]}
    assert by_phase[1]["event_id"] == f"scene-practice:{body['id']}:1"
    assert by_phase[1]["outcome"] == "correct" and by_phase[1]["independent"] == 1
    assert by_phase[2]["event_id"] == f"scene-practice:{body['id']}:2"
    assert by_phase[2]["outcome"] == "wrong" and by_phase[2]["independent"] == 0
    assert by_phase[1]["word"] == ""  # the sentence must not pollute weak_words
    assert by_phase[1]["payload_obj"]["phrase"] == body["phrase"]

    overview = _overview(user)
    phase = overview["metrics"]["scene_phase_accuracy"]
    assert phase["phase_1"]["attempts"] == 1 and phase["phase_1"]["independent_correct"] == 1
    assert phase["phase_2"]["attempts"] == 1 and phase["phase_2"]["independent_correct"] == 0
    assert overview["scene_performance"][0]["scenario"] == body["scene_key"]
    assert overview["weak_words"] == []


# ------------------------------------------------------------- sync batches

def test_sync_push_bridges_reviews_and_checkins_not_progress(client):
    user = register(client)
    payload = _sync_payload()
    log_id = payload["review_logs"][0]["id"]
    progress_id = payload["progress_items"][0]["id"]

    first = user.post("/api/v1/sync/push", json=payload)
    assert first.status_code == 200, first.text
    assert first.json()["data"]["synced_progress_ids"] == [progress_id]
    assert first.json()["data"]["synced_log_ids"] == [log_id]
    assert first.json()["data"]["synced_checkin_dates"] == [_today()]

    # 1 vocab_review + 1 checkin; progress is an aggregate state, not a study action.
    assert _events(user)["total"] == 2
    review = _events(user, "vocab_review")["items"][0]
    assert review["event_id"] == "vocab-review:" + log_id
    assert review["word"] == "address" and review["book_id"] == "CET4"
    assert review["duration_sec"] == 3
    assert review["outcome"] == "correct"
    assert review["payload_obj"]["bridge_source"] == "sync_review"
    checkin = _events(user, "checkin")["items"][0]
    assert checkin["event_id"] == f"checkin:{user.data['user']['id']}:{_today()}"
    assert checkin["local_date"] == _today()

    # Re-pushing the same batch never double counts.
    again = user.post("/api/v1/sync/push", json=payload)
    assert again.status_code == 200
    assert _events(user)["total"] == 2


def test_sync_reviews_submit_alias_same_dedupe_key(client):
    user = register(client)
    payload = _sync_payload()
    payload["checkins"] = []
    log_id = payload["review_logs"][0]["id"]

    assert user.post("/api/v1/reviews/submit", json=payload).status_code == 200
    assert _events(user, "vocab_review")["total"] == 1
    assert user.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(user, "vocab_review")["total"] == 1
    assert _events(user, "vocab_review")["items"][0]["event_id"] == "vocab-review:" + log_id


def test_sync_push_operation_id_replay_backfills_a_failed_bridge(client, monkeypatch, caplog):
    """L1: an idempotent operation_id replay must still repair a bridge that failed first."""
    user = register(client)
    payload = _sync_payload()
    payload["operation_id"] = "op-" + uuid.uuid4().hex[:12]
    log_id = payload["review_logs"][0]["id"]
    day = payload["checkins"][0]["checkin_date"]
    original = _break_ingest(monkeypatch)

    with caplog.at_level(logging.WARNING):
        first = user.post("/api/v1/sync/push", json=payload)
    assert first.status_code == 200, first.text
    assert first.json()["data"]["replayed"] is False
    assert first.json()["data"]["synced_log_ids"] == [log_id]
    assert first.json()["data"]["synced_checkin_dates"] == [day]
    assert _events(user)["total"] == 0  # committed to the main DB, nothing reached P14

    # Store healthy again: replaying the SAME operation_id backfills from the recorded result.
    monkeypatch.setattr("app.services.p14.store.ingest_events", original)
    replay = user.post("/api/v1/sync/push", json=payload)
    assert replay.status_code == 200, replay.text
    body = replay.json()["data"]
    assert body["replayed"] is True
    assert body["synced_log_ids"] == [log_id]
    assert body["synced_checkin_dates"] == [day]
    assert _events(user)["total"] == 2  # 1 vocab_review + 1 checkin
    review = _events(user, "vocab_review")["items"][0]
    assert review["event_id"] == "vocab-review:" + log_id
    assert review["word"] == "address" and review["book_id"] == "CET4"
    assert _events(user, "checkin")["items"][0]["event_id"] == f"checkin:{user.data['user']['id']}:{day}"

    # A second replay stays idempotent.
    again = user.post("/api/v1/sync/push", json=payload)
    assert again.status_code == 200
    assert again.json()["data"]["replayed"] is True
    assert _events(user)["total"] == 2


def test_rebridge_recorded_ignores_other_accounts_and_voided_logs(client):
    """The compensation only re-derives rows the replaying account actually owns."""
    from app.services import sync_service

    owner = register(client)
    other = register(client)
    payload = _sync_payload()
    payload["checkins"] = []
    log_id = payload["review_logs"][0]["id"]
    assert owner.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 1

    from app.database.session import SessionLocal
    from app.models.all_models import ReviewLogModel

    with SessionLocal() as db:
        log = db.get(ReviewLogModel, log_id)
        # 1) another account replaying a result that names our log must not bridge anything
        sync_service.rebridge_recorded(db, other.data["user"]["id"], {"synced_log_ids": [log_id]})
        assert _events(other, "vocab_review")["total"] == 0
        # 2) a voided log is never (re)bridged
        log.voided_at = _now_ms()
        db.commit()
    assert owner.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 1


# --------------------------------------------------------------- regressions

def test_p11_still_reads_main_db(client):
    user = register(client)
    _review(user)
    assert user.get("/api/v1/p11/profile").status_code == 200
    assert user.post("/api/v1/p11/plans/generate", json={}).status_code == 200
    # P11 reads the main DB, so the bridge event does not appear in its own stats.
    assert user.get("/api/v1/p11/stats").status_code == 200


def test_p14_events_explicit_upload_still_works(client):
    user = register(client)
    response = user.post("/api/v1/p14/events", json={
        "event_id": "client-answer-1", "type": "answer", "tz": TZ, "occurred_at": _now_ms(),
        "word": "address", "outcome": "correct", "independent": True,
    })
    assert response.status_code == 200, response.text
    assert response.json()["data"]["counts"]["inserted"] == 1
    assert _events(user, "answer")["total"] == 1

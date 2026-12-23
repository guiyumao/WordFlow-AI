"""Independent QA probes for the cross-module integration (P0-1 ~ P0-4, P0-8).

Written by QA (not the implementation author) to close gaps left by
``tests/test_module_integration.py``:

* the sync batch path (``/api/v1/sync/push`` -> ``apply_batch``) under a broken P14 store,
  plus replay backfill (P0-3);
* conflict / voided review-log branches must NOT bridge (P0-2);
* one end-to-end chain asserted through the P14 overview calendar and daily challenges,
  with P11 still reading the main DB (P0-1 / P11 guard);
* defensive edge inputs into ``app.services.p14.bridge`` (bad tz / rating / empty ids) and
  the >500-event chunking path.

All cases stay inside the throw-away SQLite DB from ``tests/conftest.py`` plus a per-test
``tmp_path`` P14 directory; nothing touches the workspace ``p14_data/`` folder, the network,
a real database or any paid LLM.
"""
from __future__ import annotations

import logging
import time
import uuid
from datetime import datetime
from zoneinfo import ZoneInfo

import pytest

from tests.auth_helpers import register

BRIDGE_LOGGER = "wordflow.p14.bridge"
TZ = "Asia/Shanghai"


@pytest.fixture(scope="module")
def client():
    from app.main import app
    from fastapi.testclient import TestClient

    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def isolated_p14_store(tmp_path, monkeypatch):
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
    query = "/api/v1/p14/events?limit=200" + (f"&type={event_type}" if event_type else "")
    response = user.get(query)
    assert response.status_code == 200, response.text
    return response.json()["data"]


def _overview(user, range_name: str = "today") -> dict:
    response = user.get(
        f"/api/v1/p14/stats/overview?range={range_name}&tz=Asia%2FShanghai&nocache=true"
    )
    assert response.status_code == 200, response.text
    return response.json()["data"]


def _sync_payload(checkin_day: str | None = None) -> dict:
    now = _now_ms()
    suffix = uuid.uuid4().hex[:12]
    return {
        "progress_items": [{
            "id": f"prog-qa-{suffix}", "word_id": 1, "word_text": "address", "pack_id": "CET4",
            "mastery_level": 2, "fsrs_state": 2, "difficulty": 5.0, "stability": 3.0,
            "reps": 1, "lapses": 0, "last_review_at": now, "due_at": now + 86_400_000,
            "updated_at": now,
        }],
        "review_logs": [{
            "id": f"log-qa-{suffix}", "progress_id": f"prog-qa-{suffix}", "rating": 4,
            "state_before": 0, "stability_before": 0.0, "difficulty_before": 5.0, "elapsed_days": 0.0,
            "scheduled_days": 1.0, "review_duration_ms": 3000, "reviewed_at": now, "voided_at": 0,
        }],
        "checkins": [{"checkin_date": checkin_day or _today()}],
    }


def _break_ingest(monkeypatch):
    from app.services.p14 import store as p14_store

    original = p14_store.ingest_events

    def boom(*args, **kwargs):
        raise RuntimeError("sqlite read-only")

    monkeypatch.setattr(p14_store, "ingest_events", boom)
    return original


# --------------------------------------------------- P0-3 on the sync batch path

def test_qa_sync_push_bridge_failure_keeps_contract_and_replay_backfills(client, monkeypatch, caplog):
    """A broken P14 store must not fail ``/sync/push``; replay after recovery backfills once."""
    user = register(client)
    payload = _sync_payload()
    log_id = payload["review_logs"][0]["id"]
    progress_id = payload["progress_items"][0]["id"]
    day = payload["checkins"][0]["checkin_date"]
    original = _break_ingest(monkeypatch)

    with caplog.at_level(logging.WARNING):
        failed = user.post("/api/v1/sync/push", json=payload)
    assert failed.status_code == 200, failed.text
    body = failed.json()["data"]
    # Response contract unchanged: same keys as before the bridge (the API layer adds
    # `replayed`), and the batch still reports as synced.
    assert set(body) == {
        "synced_progress_ids", "synced_log_ids", "synced_attempt_ids", "synced_wrong_ids",
        "synced_checkin_dates", "conflicts", "cursor", "replayed",
    }
    assert body["replayed"] is False
    assert body["synced_progress_ids"] == [progress_id]
    assert body["synced_log_ids"] == [log_id]
    assert body["synced_checkin_dates"] == [day]
    assert body["conflicts"] == []

    # Main database really did receive the writes while P14 was broken.
    dashboard = user.get("/api/v1/statistics/dashboard")
    assert dashboard.status_code == 200
    assert dashboard.json()["data"]["vocab"]["total_reviews"] == 1
    assert user.get("/api/v1/checkins?tz=Asia%2FShanghai").json()["data"]["checked_today"] is True

    # Nothing reached P14 yet.
    assert _events(user)["total"] == 0

    # Both bridge sources logged with the fixed fields (P1-1).
    records = [r for r in caplog.records if r.name == BRIDGE_LOGGER]
    review_records = [r for r in records if r.p14_source_type == "sync_review"]
    assert review_records, "sync review bridge failure must be logged"
    assert any(log_id in r.p14_source_id for r in review_records)
    assert all(r.p14_user_id == user.data["user"]["id"] for r in review_records)
    assert any("error_type=RuntimeError" in r.getMessage() for r in review_records)
    assert any(r.p14_source_type == "checkin" and r.p14_source_id == day for r in records)

    # Store healthy again: the very same payload backfills exactly once.
    monkeypatch.setattr("app.services.p14.store.ingest_events", original)
    replayed = user.post("/api/v1/sync/push", json=payload)
    assert replayed.status_code == 200
    events = _events(user)
    assert events["total"] == 2  # 1 vocab_review + 1 checkin
    by_type = {e["type"] for e in events["items"]}
    assert by_type == {"vocab_review", "checkin"}
    review = _events(user, "vocab_review")["items"][0]
    assert review["event_id"] == "vocab-review:" + log_id
    assert review["word"] == "address" and review["book_id"] == "CET4"
    assert _events(user, "checkin")["items"][0]["event_id"] == f"checkin:{user.data['user']['id']}:{day}"

    # Second replay changes nothing.
    assert user.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(user)["total"] == 2


# ----------------------------------------- conflicts / voided branches skip bridge

def test_qa_sync_conflicts_and_voided_review_logs_are_not_bridged(client):
    owner = register(client)
    other = register(client)

    # 1) The owner pushes a review log -> one event.
    payload = _sync_payload()
    payload["checkins"] = []
    log_id = payload["review_logs"][0]["id"]
    assert owner.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 1

    # 2) Another account replays the same log id: conflict, nothing bridged for it, and the
    #    owner's event is neither duplicated nor stolen.
    foreign = _sync_payload()
    foreign["checkins"] = []
    foreign["review_logs"][0]["id"] = log_id
    response = other.post("/api/v1/sync/push", json=foreign)
    assert response.status_code == 200
    assert any(item["entity_type"] == "review_log" and item["reason"] == "owned_by_other_user"
               for item in response.json()["data"]["conflicts"])
    assert _events(other, "vocab_review")["total"] == 0
    assert _events(owner, "vocab_review")["total"] == 1

    # 3) A log that arrives already voided is stored but never bridged.
    voided = _sync_payload()
    voided["checkins"] = []
    voided["review_logs"][0]["voided_at"] = _now_ms()
    assert owner.post("/api/v1/sync/push", json=voided).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 1

    # 4) A log voided *after* being bridged: no new event. The already-written event is not
    #    revoked either (documented known limitation: no undo linkage in this round).
    later = _sync_payload()
    later["checkins"] = []
    assert owner.post("/api/v1/sync/push", json=later).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 2
    later["review_logs"][0]["voided_at"] = _now_ms()
    assert owner.post("/api/v1/sync/push", json=later).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 2


# ------------------------------------------------------- end-to-end data chain

def test_qa_end_to_end_chain_counts_metrics_calendar_and_challenges(client):
    user = register(client)

    # 1) Two web ratings on the same word with different ratings.
    first = user.post("/api/v1/vocab/review", json={
        "word_id": 1, "pack_id": "CET4", "rating": 4, "duration_ms": 2500,
    })
    second = user.post("/api/v1/vocab/review", json={
        "word_id": 1, "pack_id": "CET4", "rating": 2, "duration_ms": 500,
    })
    assert first.status_code == 200 and second.status_code == 200
    assert first.json()["data"]["review"]["id"] != second.json()["data"]["review"]["id"]

    # 2) Check-in twice (repeat is a no-op in P14).
    for _ in range(2):
        assert user.post("/api/v1/checkins/today?tz=Asia%2FShanghai").status_code == 200

    # 3) Scene practice (two phases) replayed twice -> two events, not four.
    practice = {
        "id": str(uuid.uuid4()), "scene_key": "wind|wind the cable", "target": "wind",
        "phrase": "wind the cable", "first_independent": True, "second_independent": False,
        "completed_at": _now_ms(),
    }
    for _ in range(2):
        assert user.post("/api/v1/scene-practice", json=practice).status_code == 200

    # 4) Sync batch (progress + review log + today's check-in) pushed twice.
    payload = _sync_payload()
    log_id = payload["review_logs"][0]["id"]
    for _ in range(2):
        assert user.post("/api/v1/sync/push", json=payload).status_code == 200

    events = _events(user)
    assert events["total"] == 6  # 3 vocab_review + 1 checkin + 2 scene_answer
    overview = _overview(user)
    assert overview["empty"] is False
    assert overview["by_type"]["vocab_review"] == 3
    assert overview["by_type"]["checkin"] == 1
    assert overview["by_type"]["scene_answer"] == 2

    # Metrics: vocab reviews never become "valid answers"; only the two scene phases do.
    metrics = overview["metrics"]
    assert metrics["valid_answers"]["value"] == 2
    assert metrics["first_independent_accuracy"]["value"] == 0.5  # phase 1 correct / 2 attempts
    assert metrics["vocab_review_events"]["value"] == 3
    assert metrics["review_words_distinct"]["value"] == 1
    assert metrics["effective_study_minutes"]["seconds"] == 5  # 2s + 0s + 0s + 3s
    assert metrics["checkins_distinct_days"]["value"] == 1
    assert overview["weak_words"] == []
    assert overview["streak"]["today_checked"] is True

    # Calendar: today carries every event and the check-in flag.
    today = _today()
    calendar = {day["date"]: day for day in overview["calendar"]}
    assert calendar[today]["events"] == 6
    assert calendar[today]["review_events"] == 3
    assert calendar[today]["checkin"] is True
    assert calendar[today]["valid_answers"] == 2

    # Daily challenges read the bridged events.
    challenge_response = user.get("/api/v1/p14/challenges/today?tz=Asia%2FShanghai")
    assert challenge_response.status_code == 200
    challenges = {c["id"]: c for c in challenge_response.json()["data"]["challenges"]}
    assert challenges["chk-daily"]["progress"] == 1
    assert challenges["ans-daily"]["progress"] == 2
    assert challenges["rev-daily"]["progress"] == 3
    assert challenges["chk-daily"]["condition_met"] is True

    # P11 keeps reading the main database and is unaffected by the analytics bridge.
    assert user.get("/api/v1/p11/profile").status_code == 200
    assert user.post("/api/v1/p11/plans/generate", json={}).status_code == 200
    assert user.get("/api/v1/p11/stats").status_code == 200

    # The explicit legacy upload path shares the bridge's primary key -> duplicate.
    manual = user.post("/api/v1/p14/events", json={
        "event_id": "vocab-review:" + log_id, "type": "vocab_review", "tz": TZ,
        "occurred_at": _now_ms(), "word": "address", "outcome": "wrong",
    })
    assert manual.status_code == 200
    assert manual.json()["data"]["counts"]["duplicate"] == 1
    assert _events(user, "vocab_review")["total"] == 3


# --------------------------------------------------------- bridge edge inputs

def test_qa_bridge_edge_inputs_never_raise_and_stay_isolated(client):
    from app.services.p14 import bridge

    user = register(client)
    uid = user.data["user"]["id"]

    # Bad tz / missing rating / missing duration / zero timestamp all normalise safely.
    assert bridge.record_vocab_review(
        uid, log_id="qa-edge-1", word="address", pack_id="CET4", rating=None,
        duration_ms=None, reviewed_at_ms=0, tz="Not/AZone",
    ) is True
    event = _events(user, "vocab_review")["items"][0]
    assert event["event_id"] == "vocab-review:qa-edge-1"
    assert event["tz"] == TZ
    assert event["outcome"] == "wrong"  # None/0 rating is a miss, never an error
    assert event["duration_sec"] == 0

    # Rating boundary: 2 -> wrong, 3 -> correct.
    assert bridge.record_vocab_review(uid, log_id="qa-edge-2", word="address", pack_id="CET4",
                                      rating=2, duration_ms=1000, reviewed_at_ms=_now_ms()) is True
    assert bridge.record_vocab_review(uid, log_id="qa-edge-3", word="address", pack_id="CET4",
                                      rating=3, duration_ms=1000, reviewed_at_ms=_now_ms()) is True
    by_id = {e["event_id"]: e for e in _events(user, "vocab_review")["items"]}
    assert by_id["vocab-review:qa-edge-2"]["outcome"] == "wrong"
    assert by_id["vocab-review:qa-edge-3"]["outcome"] == "correct"

    # Empty identifiers are silent no-ops (no phantom events).
    before = _events(user)["total"]
    assert bridge.record_checkin(uid, day="") is True
    assert bridge.record_checkins(uid, ["", "   ", None]) is True
    assert bridge.record_scene_practice(uid, practice_id="", scene_key="k", target="t", phrase="p",
                                        first_independent=True, second_independent=True,
                                        completed_at_ms=_now_ms()) is True
    assert bridge.record_vocab_reviews(uid, [{"log_id": ""}, {}, "not-a-dict"]) is True
    assert _events(user)["total"] == before

    # Scene practice with bad tz + both phases independent -> 2 correct, independent events.
    assert bridge.record_scene_practice(
        uid, practice_id="qa-scene-edge", scene_key="s", target="t", phrase="p",
        first_independent=True, second_independent=True, completed_at_ms=0, tz="Bad/Zone",
    ) is True
    scene = _events(user, "scene_answer")["items"]
    assert len(scene) == 2
    assert all(e["tz"] == TZ and e["outcome"] == "correct" and e["independent"] == 1 for e in scene)
    assert all(e["word"] == "" for e in scene)  # sentence never pollutes weak_words


def test_qa_bridge_invalid_result_and_missing_user_are_logged(client, monkeypatch, caplog):
    """P1-1 defensive branches: an ``invalid`` ingest result and an empty user id."""
    from app.services.p14 import bridge, store as p14_store

    user = register(client)
    uid = user.data["user"]["id"]

    def reports_invalid(_user, _body, *_args, **_kwargs):
        return {"results": [{"status": "invalid", "event_id": "x", "message": "timezone 无效"}],
                "counts": {"invalid": 1}}

    monkeypatch.setattr(p14_store, "ingest_events", reports_invalid)
    with caplog.at_level(logging.WARNING, logger=BRIDGE_LOGGER):
        assert bridge.record_vocab_review(
            uid, log_id="qa-invalid-1", word="address", pack_id="CET4", rating=3,
            duration_ms=1000, reviewed_at_ms=_now_ms(),
        ) is False
    records = [r for r in caplog.records if r.name == BRIDGE_LOGGER and r.p14_source_id == "qa-invalid-1"]
    assert records, "invalid ingest result must be logged"
    message = records[0].getMessage()
    assert message.startswith("p14.bridge event_invalid")
    assert "user_id=" + uid in message and "source_type=vocab_review" in message
    assert "InvalidEvent" in message

    # An empty user id is refused locally, logged, and never reaches the store.
    caplog.clear()
    with caplog.at_level(logging.WARNING, logger=BRIDGE_LOGGER):
        assert bridge.record_vocab_review(
            "", log_id="qa-invalid-2", word="address", pack_id="CET4", rating=3,
            duration_ms=1000, reviewed_at_ms=_now_ms(),
        ) is False
    records = [r for r in caplog.records if r.name == BRIDGE_LOGGER]
    assert any("write_failed" in r.getMessage() and "MissingUserId" in r.getMessage() for r in records)


def test_qa_operation_id_replay_rebridges_failed_bridge_and_keeps_contract(client, monkeypatch):
    """Round 2 / L1: an ``operation_id`` replay must repair a bridge that failed first."""
    user = register(client)
    payload = _sync_payload()
    payload["operation_id"] = "qa-op-" + uuid.uuid4().hex[:10]
    log_id = payload["review_logs"][0]["id"]
    day = payload["checkins"][0]["checkin_date"]
    original = _break_ingest(monkeypatch)

    first = user.post("/api/v1/sync/push", json=payload)
    assert first.status_code == 200, first.text
    assert first.json()["data"]["replayed"] is False
    assert _events(user)["total"] == 0  # main DB committed, P14 empty

    # Store healthy again: the SAME operation_id replay backfills from the recorded result.
    monkeypatch.setattr("app.services.p14.store.ingest_events", original)
    replay = user.post("/api/v1/sync/push", json=payload)
    assert replay.status_code == 200, replay.text
    body = replay.json()["data"]
    assert body["replayed"] is True
    # Response contract: exactly the recorded keys plus `replayed`, values identical.
    assert set(body) == {
        "synced_progress_ids", "synced_log_ids", "synced_attempt_ids", "synced_wrong_ids",
        "synced_checkin_dates", "conflicts", "cursor", "replayed",
    }
    first_body = first.json()["data"]
    assert {k: v for k, v in body.items() if k != "replayed"} == \
           {k: v for k, v in first_body.items() if k != "replayed"}

    events = _events(user)
    assert events["total"] == 2  # 1 vocab_review + 1 checkin
    review = _events(user, "vocab_review")["items"][0]
    assert review["event_id"] == "vocab-review:" + log_id
    assert review["word"] == "address" and review["book_id"] == "CET4"
    assert review["source"] == "bridge:sync_review"
    assert _events(user, "checkin")["items"][0]["event_id"] == f"checkin:{user.data['user']['id']}:{day}"

    # Replaying again (events already present) stays idempotent.
    again = user.post("/api/v1/sync/push", json=payload)
    assert again.status_code == 200
    assert again.json()["data"]["replayed"] is True
    assert _events(user)["total"] == 2


def test_qa_rebridge_skips_foreign_and_voided_logs_and_never_breaks_the_replay(client, monkeypatch, caplog):
    """Compensation is account-scoped, honours void, and can never turn a 200 into a 500."""
    from app.database.session import SessionLocal
    from app.models.all_models import ReviewLogModel
    from app.services import sync_service
    from app.services.p14 import bridge

    owner = register(client)
    other = register(client)
    owner_id = owner.data["user"]["id"]
    payload = _sync_payload()
    payload["checkins"] = []
    log_id = payload["review_logs"][0]["id"]
    assert owner.post("/api/v1/sync/push", json=payload).status_code == 200
    assert _events(owner, "vocab_review")["total"] == 1

    with SessionLocal() as db:
        # Malformed / empty recorded payloads are silent no-ops.
        assert sync_service.rebridge_recorded(db, owner_id, None) is None
        assert sync_service.rebridge_recorded(db, owner_id, {"synced_log_ids": [], "synced_checkin_dates": []}) is None
        # Another account naming our log id re-bridges nothing (account scope).
        sync_service.rebridge_recorded(db, other.data["user"]["id"], {"synced_log_ids": [log_id]})
        assert _events(other, "vocab_review")["total"] == 0
        # A voided owned log is skipped.
        log = db.get(ReviewLogModel, log_id)
        log.voided_at = _now_ms()
        db.commit()
        sync_service.rebridge_recorded(db, owner_id, {"synced_log_ids": [log_id]})
    assert _events(owner, "vocab_review")["total"] == 1

    # An internal error inside the compensation is logged and never reaches the caller.
    second = _sync_payload()
    second["operation_id"] = "qa-op-" + uuid.uuid4().hex[:10]
    second_log = second["review_logs"][0]["id"]
    assert owner.post("/api/v1/sync/push", json=second).status_code == 200

    def boom(*args, **kwargs):
        raise RuntimeError("bridge exploded")

    monkeypatch.setattr(bridge, "record_vocab_reviews", boom)
    with caplog.at_level(logging.WARNING, logger=BRIDGE_LOGGER):
        replay = owner.post("/api/v1/sync/push", json=second)
    assert replay.status_code == 200, replay.text
    assert replay.json()["data"]["replayed"] is True
    records = [r for r in caplog.records if r.name == BRIDGE_LOGGER and "rebridge_failed" in r.getMessage()]
    assert records, "compensation failure must be logged"
    message = records[-1].getMessage()
    assert message.startswith("p14.bridge rebridge_failed")
    assert "user_id=" + owner_id in message and "source_type=sync_replay" in message
    assert "error_type=RuntimeError" in message
    # The already-present event is untouched by the failed compensation.
    assert _events(owner, "vocab_review")["total"] == 2
    assert second_log  # documented: the recorded id is what the replay path uses


def test_qa_bridge_batch_over_500_events_is_chunked(client):
    from app.services.p14 import bridge

    user = register(client)
    uid = user.data["user"]["id"]
    now = _now_ms()
    items = [{
        "log_id": f"qa-bulk-{index}", "word": "address", "pack_id": "CET4", "rating": 3,
        "duration_ms": 1000, "reviewed_at_ms": now,
    } for index in range(501)]

    assert bridge.record_vocab_reviews(uid, items) is True
    overview = _overview(user)
    assert overview["by_type"]["vocab_review"] == 501
    assert overview["metrics"]["review_words_distinct"]["value"] == 1

    # Replaying the whole bulk batch adds nothing.
    assert bridge.record_vocab_reviews(uid, items) is True
    assert _overview(user)["by_type"]["vocab_review"] == 501

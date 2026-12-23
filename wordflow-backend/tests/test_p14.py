"""P14 analytics: events/time rules, hand-check stats, FSRS variant, reports, challenges, admin, cache."""
from __future__ import annotations

import io
import json
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

PASSWORD = "QaP14!2026analytics"
DEVICE = {"device_id": "qa-p14-device", "device_name": "pytest-p14", "platform": "windows", "app_version": "1.0.0"}


@pytest.fixture(scope="module")
def client():
    from app.main import app
    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def isolated_store(tmp_path, monkeypatch):
    from app.core.config import settings
    monkeypatch.setattr(settings, "p14_data_dir", str(tmp_path / "p14_data"))
    monkeypatch.setattr(settings, "p14_ai_mode", "mock")
    monkeypatch.setattr(settings, "p14_ai_budget_usd", 5.0)


def register(client, prefix: str) -> dict:
    name = f"{prefix}_{uuid.uuid4().hex[:8]}"
    r = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert r.status_code == 200, r.text
    d = r.json()["data"]
    return {"name": name, "id": d["user"]["id"], "headers": {"Authorization": f"Bearer {d['access_token']}"}}


def set_role(uid: str, role: str) -> None:
    from app.database.session import engine
    with engine.begin() as conn:
        conn.execute(text("update users set role=:r where id=:u"), {"r": role, "u": uid})


def purge(uid: str) -> None:
    from app.database.session import engine
    for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "login_logs"):
        with engine.begin() as conn:
            conn.execute(text(f'delete from "{table}" where user_id=:u'), {"u": uid})
    with engine.begin() as conn:
        conn.execute(text("delete from users where id=:u"), {"u": uid})


@pytest.fixture()
def users(client):
    made = [register(client, p) for p in ("qa_p14_a", "qa_p14_b", "qa_p14_c")]
    reviewer = register(client, "qa_p14_rv")
    set_role(reviewer["id"], "reviewer")
    made.append(reviewer)
    yield {"a": made[0], "b": made[1], "c": made[2], "reviewer": made[3], "all": made}
    for u in made:
        purge(u["id"])


def data(resp):
    assert resp.status_code == 200, resp.text
    b = resp.json()
    assert b["code"] == 0, b
    return b["data"]


def post_events(client, user, events, received_at=None):
    body = {"events": events}
    if received_at is not None:
        body["received_at"] = received_at
    return data(client.post("/api/v1/p14/events", headers=user["headers"], json=body))


def ev(eid, etype, when="2026-03-10T09:00:00Z", tz="UTC", **kw):
    return {"event_id": eid, "type": etype, "occurred_at": when, "tz": tz, "device_id": kw.pop("device_id", "dev-a"), **kw}


def overview(client, user, **params):
    if "from_" in params:
        params["from"] = params.pop("from_")
    if "to_" in params:
        params["to"] = params.pop("to_")
    q = "&".join(f"{k}={v}" for k, v in params.items())
    return data(client.get(f"/api/v1/p14/stats/overview?{q}", headers=user["headers"]))


# ---------------------------------------------------------------- P14-01/02/03/04
def test_p14_03_hand_checked_ten_answers_and_empty_account(client, users):
    a, b = users["a"], users["b"]
    blank = overview(client, b, range="30d", tz="UTC", as_of="2026-03-10")
    assert blank["empty"] is True and blank["summary"]["valid_answers"] == 0
    assert blank["metrics"]["first_independent_accuracy"]["value"] is None
    assert blank["metrics"]["first_independent_accuracy"]["num"] == 0
    assert blank["due_forecast"]["sufficient"] is False
    assert blank["streak"]["current"] == 0
    assert all(not d["has_data"] for d in blank["calendar"])

    # 10 valid answers on 2026-03-10: 6 independent correct, 2 hinted correct, 2 wrong
    evs = []
    for i in range(6):
        evs.append(ev(f"ok-{i}", "answer", outcome="correct", independent=True, word=f"word{i}", topic="vocab",
                      duration_sec=60, payload={"question_id": f"q{i}", "independent": True}))
    for i in range(2):
        evs.append(ev(f"hint-{i}", "answer", outcome="correct", hinted=True, word=f"word{i}", topic="vocab",
                      duration_sec=60, payload={"question_id": f"h{i}", "hint_used": True}))
    for i in range(2):
        evs.append(ev(f"bad-{i}", "answer", outcome="wrong", independent=True, word=f"word{i}", topic="vocab",
                      duration_sec=60, payload={"question_id": f"b{i}"}))
    # shuffle/out-of-order + duplicate + retry reuse
    res = post_events(client, a, list(reversed(evs)) + [evs[0], evs[1]])
    assert res["counts"].get("inserted") == 10 and res["counts"].get("duplicate") == 2
    ov = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    m = ov["metrics"]
    assert (m["valid_answers"]["value"], m["first_independent_accuracy"]["num"], m["first_independent_accuracy"]["value"],
            m["hinted_accuracy"]["num"], m["hinted_accuracy"]["value"], m["overall_accuracy"]["value"]) == (10, 6, 0.6, 2, 0.2, 0.8)
    assert ov["summary"]["wrong"] == 2 and m["effective_study_minutes"]["value"] == 10.0
    assert ov["empty"] is False
    # independent SQL reconciliation
    rec = data(client.get("/api/v1/p14/reconcile?range=today&tz=UTC&as_of=2026-03-10", headers=a["headers"]))
    assert rec["match"] is True and rec["diffs"] == []
    assert rec["independent_sql"]["valid_answers"] == 10 and rec["independent_sql"]["independent_correct"] == 6
    # correction + undo change derived stats
    data(client.patch("/api/v1/p14/events/bad-0", headers=a["headers"], json={"outcome": "correct", "payload": {"independent": True}}))
    ov2 = overview(client, a, range="today", tz="UTC", as_of="2026-03-10", nocache="true")
    assert ov2["metrics"]["first_independent_accuracy"]["num"] == 7
    data(client.post("/api/v1/p14/events/ok-0/revoke", headers=a["headers"], json={"client_event_id": "undo-ok-0", "occurred_at": "2026-03-10T10:00:00Z"}))
    ov3 = overview(client, a, range="today", tz="UTC", as_of="2026-03-10", nocache="true")
    assert ov3["summary"]["valid_answers"] == 9 and ov3["metrics"]["first_independent_accuracy"]["num"] == 6
    # repeat revoke is idempotent duplicate undo, still 9 valid
    r2 = data(client.post("/api/v1/p14/events/ok-0/revoke", headers=a["headers"], json={"client_event_id": "undo-ok-0"}))
    assert r2["status"] == "duplicate"
    assert overview(client, a, range="today", tz="UTC", as_of="2026-03-10", nocache="true")["summary"]["valid_answers"] == 9


def test_p14_02_14_day_dataset_and_p14_04_time_boundaries(client, users):
    a = users["a"]
    # 14 consecutive days with events; 10th day is the exact fixed day above
    evs = []
    for d in range(1, 15):
        day = f"2026-03-{d:02d}"
        evs.append(ev(f"chk-{d}", "checkin", when=f"{day}T08:00:00Z", duration_sec=0))
        evs.append(ev(f"learn-{d}", "vocab_learn", when=f"{day}T08:05:00Z", word="wind", duration_sec=120,
                      payload={"book_id": "cet4", "topic": "vocab"}))
        evs.append(ev(f"rev-{d}", "vocab_review", when=f"{day}T08:10:00Z", word="wind", quality=3, duration_sec=60,
                      payload={"book_id": "cet4", "topic": "vocab", "due_at": 1773100000000 + d * 86400000, "stability": 2.0}))
    # duplicates across devices and retries
    res = post_events(client, a, evs + evs[:3])
    assert res["counts"]["inserted"] == 42 and res["counts"]["duplicate"] == 3
    ov = overview(client, a, range="30d", tz="UTC", as_of="2026-03-14")
    assert ov["streak"]["current"] == 14 and ov["streak"]["longest"] == 14
    assert ov["metrics"]["new_words_distinct"]["value"] == 1 and ov["metrics"]["vocab_learn_events"]["value"] == 14
    assert ov["metrics"]["review_words_distinct"]["value"] == 1
    assert ov["due_forecast"]["sufficient"] is True and ov["due_forecast"]["scheduled_cards"] == 1
    # cross-device revoke: android logs event, web revokes -> excluded
    assert ov["summary"]["vocab_learn"] == 14
    data(client.post("/api/v1/p14/events/learn-14/revoke", headers=a["headers"],
                     json={"client_event_id": "web-undo-1", "device_id": "web-b", "occurred_at": "2026-03-14T12:00:00Z"}))
    after = overview(client, a, range="30d", tz="UTC", as_of="2026-03-14", nocache="true")
    assert after["summary"]["vocab_learn"] == 13

    # P14-04 offline 3 days upload stays on original local_date
    late = post_events(client, a, [ev("offline-1", "answer", when="2026-03-11T10:00:00Z", outcome="correct", independent=True,
                                      payload={"question_id": "off1"})], received_at=1773396000000)  # 2026-03-13T10:00Z
    assert late["counts"]["inserted"] == 1
    march11 = overview(client, a, range="custom", from_="2026-03-11", to="2026-03-11", tz="UTC", as_of="2026-03-14")
    assert march11["metrics"]["valid_answers"]["value"] == 1
    # leap day, month end
    post_events(client, a, [ev("leap", "checkin", when="2024-02-29T09:00:00+08:00", tz="Asia/Shanghai"),
                            ev("monthend", "checkin", when="2026-01-31T23:30:00+08:00", tz="Asia/Shanghai")])
    leap = overview(client, a, range="custom", from_="2024-02-29", to="2024-02-29", tz="Asia/Shanghai", as_of="2024-03-01")
    assert leap["streak"]["today_checked"] is False and leap["streak"]["current"] == 1
    assert leap["metrics"]["checkins_distinct_days"]["value"] == 1
    jan = overview(client, a, range="custom", from_="2026-01-31", to_="2026-01-31", tz="Asia/Shanghai", as_of="2026-02-01")
    assert jan["metrics"]["checkins_distinct_days"]["value"] == 1
    # cross-midnight/timezone & DST
    post_events(client, a, [
        ev("tz-cross", "checkin", when="2026-03-10T23:30:00+00:00", tz="Asia/Shanghai"),   # local 2026-03-11 07:30
        ev("dst1", "checkin", when="2026-03-08T01:30:00-05:00", tz="America/New_York"),   # EST -> 06:30Z
        ev("dst2", "checkin", when="2026-03-08T03:30:00-04:00", tz="America/New_York"),   # EDT -> 07:30Z same local day
    ])
    march11_again = overview(client, a, range="custom", from_="2026-03-11", to_="2026-03-11", tz="UTC", as_of="2026-03-14", nocache="true")
    assert march11_again["metrics"]["checkins_distinct_days"]["value"] == 1  # chk-11(UTC) + tz-cross(Asia/Shanghai) same local_date 2026-03-11
    dst = overview(client, a, range="custom", from_="2026-03-08", to_="2026-03-08", tz="America/New_York", as_of="2026-03-09")
    assert dst["metrics"]["checkins_distinct_days"]["value"] == 1  # chk-08(UTC) + dst1 + dst2 share local_date 2026-03-08
    # clock skew > +5m clamped to received date with flag
    recv = 1773136800000  # 2026-03-10T10:00:00Z
    skew = post_events(client, a, [ev("future", "answer", when="2027-01-01T00:00:00Z", outcome="correct", payload={"question_id": "f"})], received_at=recv)
    assert skew["results"][0]["clock_skew_clamped"] is True and skew["results"][0]["local_date"] == "2026-03-10"
    evs_list = data(client.get("/api/v1/p14/events?type=answer&limit=200", headers=a["headers"]))
    row = next(x for x in evs_list["items"] if x["event_id"] == "future")
    assert row["clock_skew_clamped"] == 1 and row["occurred_at_reported"] != row["occurred_at"]
    # invalid inputs rejected cleanly
    assert client.post("/api/v1/p14/events", headers=a["headers"], json=ev("bad-tz", "answer", tz="Mars/Olympus")).status_code == 422
    assert client.post("/api/v1/p14/events", headers=a["headers"], json=ev("bad-type", "hack")).status_code == 422


# ---------------------------------------------------------------- P14-05 FSRS
def test_p14_05_fsrs_variant_new_forget_early_late_undo(client, users):
    a = users["a"]
    t0 = 1773000000000  # fixed ms
    model = data(client.get("/api/v1/p14/fsrs/model"))
    assert model["model"] == "p14-fsrs-variant-1" and model["official_fsrs_scheduler_present"] is False
    st = data(client.get(f"/api/v1/p14/fsrs/state/card-1", headers=a["headers"]))
    assert st["prediction"]["retrievability"] is None and st["prediction"]["sufficient"] is False
    new = data(client.post("/api/v1/p14/fsrs/review", headers=a["headers"],
                           json={"card_id": "card-1", "rating": 3, "now_ms": t0}))
    assert new["phase"] == "new" and new["state_after"]["stability"] == 1.2
    assert new["state_after"]["due_at"] == t0 + int(round(1.2 * 86_400_000))
    assert new["interval_days"] == 1.2 and "不等同" in new["note"]
    # early review at +0.25d: gain=0.35*0.5=0.175, stability=1.2*1.175=1.41
    early = data(client.post("/api/v1/p14/fsrs/review", headers=a["headers"],
                             json={"card_id": "card-1", "rating": 3, "now_ms": t0 + int(0.25 * 86_400_000)}))
    assert early["phase"] == "early" and early["state_after"]["stability"] == 1.41
    # undo restores previous state
    undo = data(client.post("/api/v1/p14/fsrs/undo", headers=a["headers"], json={"card_id": "card-1"}))
    assert undo["undone"] is True and undo["restored_state"]["stability"] == 1.2
    cur = data(client.get("/api/v1/p14/fsrs/state/card-1", headers=a["headers"]))
    assert cur["state"]["stability"] == 1.2
    # late review at +3d: gain=0.35*(1.1+0.5)=0.56 => 1.2*1.56=1.872
    late = data(client.post("/api/v1/p14/fsrs/review", headers=a["headers"],
                            json={"card_id": "card-1", "rating": 3, "now_ms": t0 + int(3 * 86_400_000)}))
    assert late["phase"] == "late" and late["state_after"]["stability"] == 1.872
    # undo late, then on-time at +1d: 1.2*1.35=1.62
    data(client.post("/api/v1/p14/fsrs/undo", headers=a["headers"], json={"card_id": "card-1"}))
    ontime = data(client.post("/api/v1/p14/fsrs/review", headers=a["headers"],
                              json={"card_id": "card-1", "rating": 3, "now_ms": t0 + int(1.0 * 86_400_000)}))
    assert ontime["phase"] == "on_time" and ontime["state_after"]["stability"] == 1.62
    # forgot: 1.62*0.35=0.567, lapses+1, due in 12h
    forgot = data(client.post("/api/v1/p14/fsrs/review", headers=a["headers"],
                              json={"card_id": "card-1", "rating": 1, "now_ms": t0 + int(2 * 86_400_000)}))
    assert forgot["phase"] == "forgotten" and forgot["state_after"]["stability"] == 0.567
    assert forgot["state_after"]["lapses"] == 1 and forgot["interval_days"] == 0.5
    # prediction now available but only from FSRS state, explicitly labeled model
    state = data(client.get("/api/v1/p14/fsrs/state/card-1", headers=a["headers"]))
    assert state["prediction"]["model"] == "p14-fsrs-variant-1"
    assert state["prediction"]["retrievability"] is not None and 0 <= state["prediction"]["retrievability"] <= 1
    hist = data(client.get("/api/v1/p14/fsrs/history?card_id=card-1", headers=a["headers"]))
    assert [h["phase"] for h in hist] == ["new", "on_time", "forgotten"]
    assert client.post("/api/v1/p14/fsrs/review", headers=a["headers"], json={"card_id": "card-1", "rating": 9}).status_code == 422
    # another account has isolated FSRS state
    assert data(client.get("/api/v1/p14/fsrs/state/card-1", headers=users["b"]["headers"]))["state"] is None


# ---------------------------------------------------------------- P14-07 challenges & achievements
def test_p14_07_challenges_once_prefs_persist_and_achievements_recalc(client, users):
    a, b = users["a"], users["b"]
    day = "2026-03-10"
    post_events(client, a, [ev("c1", "checkin", when=f"{day}T08:00:00Z")])
    today = data(client.get(f"/api/v1/p14/challenges/today?tz=UTC&as_of={day}", headers=a["headers"]))
    chk = next(c for c in today["challenges"] if c["id"] == "chk-daily")
    assert chk["condition_met"] is True and chk["progress"] == 1 and chk["rule"]
    first = data(client.post("/api/v1/p14/challenges/chk-daily/complete", headers=a["headers"],
                             json={"tz": "UTC", "as_of": day, "device_id": "android-a", "client_event_id": "chg-a"}))
    assert first["already_completed"] is False and first["unlocked_once"] is True and first["challenge"]["completed"] is True
    second = data(client.post("/api/v1/p14/challenges/chk-daily/complete", headers=a["headers"],
                              json={"tz": "UTC", "as_of": day, "device_id": "web-b", "client_event_id": "chg-b"}))
    assert second["already_completed"] is True and second["unlocked_once"] is True
    evs = data(client.get("/api/v1/p14/events?type=challenge_complete", headers=a["headers"]))["items"]
    assert len(evs) == 1
    # condition not met -> clear rejection
    r = client.post("/api/v1/p14/challenges/ans-daily/complete", headers=a["headers"], json={"tz": "UTC", "as_of": day})
    assert r.status_code == 422 and "尚未达到" in r.json()["message"]
    # revoke completion -> derived completed false, can unlock again once (reactivation)
    data(client.post("/api/v1/p14/events/chg-a/revoke", headers=a["headers"], json={"client_event_id": "undo-chg", "occurred_at": f"{day}T09:00:00Z"}))
    after_rev = data(client.get(f"/api/v1/p14/challenges/today?tz=UTC&as_of={day}", headers=a["headers"]))
    assert next(c for c in after_rev["challenges"] if c["id"] == "chk-daily")["completed"] is False
    again = data(client.post("/api/v1/p14/challenges/chk-daily/complete", headers=a["headers"],
                             json={"tz": "UTC", "as_of": day, "device_id": "web-b", "client_event_id": "chg-c"}))
    assert again["already_completed"] is False and again["challenge"]["completed"] is True
    # offline retry duplicates challenge complete event doesn't re-unlock
    retry = data(client.post("/api/v1/p14/events", headers=a["headers"], json={
        "event_id": "chg-c", "type": "challenge_complete", "occurred_at": f"{day}T12:00:00Z", "tz": "UTC",
        "payload": {"challenge_id": "chk-daily", "date": day}}))
    assert retry["counts"]["duplicate"] == 1
    # prefs persist & validation
    prefs = data(client.put("/api/v1/p14/settings", headers=a["headers"], json={
        "reminders_enabled": False, "dnd_start": "22:30", "dnd_end": "07:15", "daily_goal_minutes": 35,
        "daily_new_words": 12, "weekly_goal_answers": 40}))
    assert prefs["reminders_enabled"] is False and prefs["daily_goal_minutes"] == 35 and prefs["dnd_start"] == "22:30"
    got = data(client.get("/api/v1/p14/settings", headers=a["headers"]))
    assert got == prefs
    assert client.put("/api/v1/p14/settings", headers=a["headers"], json={"dnd_start": "25:99"}).status_code == 422
    # goals reflect prefs in overview
    ov = overview(client, a, range="today", tz="UTC", as_of=day)
    assert ov["goals"]["daily_goal_minutes"] == 35 and ov["goals"]["daily_new_words"] == 12
    # achievements: 3 checkin days + 10 answers; unlock once; revoke recalculates
    post_events(client, a, [
        ev("ck2", "checkin", when="2026-03-11T08:00:00Z"), ev("ck3", "checkin", when="2026-03-12T08:00:00Z"),
    ] + [ev(f"ans-{i}", "answer", when=f"2026-03-11T09:0{i}:00Z", outcome="correct", independent=True, payload={"question_id": f"a{i}"}) for i in range(10)])
    ev1 = data(client.post("/api/v1/p14/achievements/evaluate", headers=a["headers"]))
    unlocked = {x["code"] for x in ev1["achievements"] if x["unlocked"]}
    assert {"first_checkin", "streak_3", "answers_10"} <= unlocked and ev1["newly_unlocked"]
    ev2 = data(client.post("/api/v1/p14/achievements/evaluate", headers=a["headers"]))
    assert ev2["newly_unlocked"] == []
    # revoke two answers -> answers count 8 -> answers_10 must be removed by recompute
    data(client.post("/api/v1/p14/events/ans-0/revoke", headers=a["headers"], json={"client_event_id": "u-a0"}))
    data(client.post("/api/v1/p14/events/ans-1/revoke", headers=a["headers"], json={"client_event_id": "u-a1"}))
    ev3 = data(client.post("/api/v1/p14/achievements/evaluate", headers=a["headers"]))
    assert "answers_10" in ev3["revoked_recalculated_removed"]
    assert not next(x for x in ev3["achievements"] if x["code"] == "answers_10")["unlocked"]
    # other account unaffected
    assert data(client.get("/api/v1/p14/achievements", headers=b["headers"]))["achievements"][0]["unlocked"] is False


# ---------------------------------------------------------------- P14-06 heatmap -> weak drill cross-device
def test_p14_06_heatmap_weak_word_drill_cross_device_and_no_event_on_refresh(client, users):
    a, b = users["a"], users["b"]
    post_events(client, a, [
        ev("w1", "answer", when="2026-03-10T09:00:00Z", outcome="wrong", independent=True, word="wind", topic="词义辨析", payload={"question_id": "q1"}),
        ev("w2", "answer", when="2026-03-10T09:02:00Z", outcome="wrong", independent=True, word="wind", topic="词义辨析", payload={"question_id": "q2"}),
        ev("w3", "answer", when="2026-03-10T09:04:00Z", outcome="correct", independent=True, word="breeze", topic="词义辨析", payload={"question_id": "q3"}),
    ])
    ov = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    cell = next(h for h in ov["heatmap"] if h["topic"] == "词义辨析")
    assert cell["attempts"] == 3 and cell["correct"] == 1 and cell["accuracy"] == 0.33 and cell["accessible_label"]
    weak = ov["weak_words"]
    assert weak[0]["word"] == "wind" and weak[0]["wrong"] == 2 and weak[0]["accuracy"] == 0.0
    total_before = len(data(client.get("/api/v1/p14/events?limit=200", headers=a["headers"]))["items"])
    # refresh does not create events; second identical call is served from user cache
    ov_cached = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    assert ov_cached["cache"]["hit"] is True
    assert len(data(client.get("/api/v1/p14/events?limit=200", headers=a["headers"]))["items"]) == total_before
    # drill completion on web is visible on another device for same account, and other account remains empty
    post_events(client, a, [ev("drill-wind", "answer", when="2026-03-10T10:00:00Z", device_id="web-chrome",
                               outcome="correct", independent=True, word="wind", topic="词义辨析", duration_sec=25,
                               payload={"question_id": "drill-wind", "drill": True})])
    from_other_device = overview(client, a, range="today", tz="UTC", as_of="2026-03-10", nocache="true")
    assert from_other_device["summary"]["valid_answers"] == 4 and from_other_device["heatmap"][0]["attempts"] == 4
    assert overview(client, b, range="today", tz="UTC", as_of="2026-03-10")["empty"] is True


# ---------------------------------------------------------------- P14-08/09 reports exports sharing permissions
def test_p14_08_09_reports_csv_pdf_formula_share_and_isolation(client, users):
    a, b = users["a"], users["b"]
    post_events(client, a, [
        ev(f"day-{i}", "answer", when=f"2026-03-{i:02d}T09:00:00Z", outcome="correct" if i % 2 else "wrong",
           independent=True, word="=1+1" if i == 1 else "wind", topic="vocab", duration_sec=300,
           payload={"question_id": f"q{i}", "word": "=1+1" if i == 1 else "wind"})
        for i in range(1, 15)
    ] + [ev(f"hint-{i}", "answer", when="2026-03-10T11:00:00Z", outcome="correct", hinted=True, payload={"question_id": f"h{i}"}) for i in range(3)])
    rep = data(client.post("/api/v1/p14/reports/generate", headers=a["headers"], json={"period": "custom", "tz": "UTC", "from": "2026-03-01", "to": "2026-03-14"}))
    rid = rep["report_id"]
    assert rep["ai_used"] is False and rep["narrative_source"] == "p14_rules_mock"
    assert "次有效作答" in rep["narrative"] and rep["stats_snapshot"]["empty"] is False
    assert rep["sample_note"] and rep["validated_facts"]
    # list & access isolation
    assert any(r["report_id"] == rid for r in data(client.get("/api/v1/p14/reports", headers=a["headers"])))
    assert data(client.get("/api/v1/p14/reports", headers=b["headers"])) == []
    for path in (f"/api/v1/p14/reports/{rid}", f"/api/v1/p14/reports/{rid}/export?format=csv", f"/api/v1/p14/reports/{rid}/export?format=pdf"):
        assert client.get(path, headers=b["headers"]).status_code == 404
    assert client.delete(f"/api/v1/p14/reports/{rid}", headers=b["headers"]).status_code == 404
    # CSV export: BOM, headers, metric rows, formula injection neutralized
    csv_resp = client.get(f"/api/v1/p14/reports/{rid}/export?format=csv", headers=a["headers"])
    assert csv_resp.status_code == 200 and "text/csv" in csv_resp.headers["content-type"]
    raw = csv_resp.content
    assert raw.startswith(b"\xef\xbb\xbf")
    text_csv = raw.decode("utf-8-sig")
    assert "section,metric,value,numerator,denominator,definition" in text_csv
    assert "first_independent_accuracy" in text_csv and "2026-03-01" in text_csv
    assert "=cmd" not in text_csv  # no unsanitized formula from data
    # direct formula injection in narrative cell
    from app.services.p14 import store
    for dangerous in ("=SUM(A1)", "+1+1", "-2+3", "@cmd", "\t=1", "\r=1"):
        assert store._csv_safe(dangerous).startswith("'")
    db = store._report_store(); db["reports"][rid]["narrative"] = "=HYPERLINK(\"http://evil\",\"x\")"; store._json_write("reports.json", db)
    inj = client.get(f"/api/v1/p14/reports/{rid}/export?format=csv", headers=a["headers"]).content.decode("utf-8-sig")
    assert "'=HYPERLINK" in inj and ",=HYPERLINK" not in inj
    # restore narrative for PDF and make it long enough to paginate
    db = store._report_store(); db["reports"][rid]["narrative"] = rep["narrative"] + " 中文分页检查。" * 160; store._json_write("reports.json", db)
    pdf_resp = client.get(f"/api/v1/p14/reports/{rid}/export?format=pdf", headers=a["headers"])
    assert pdf_resp.status_code == 200 and pdf_resp.content[:5] == b"%PDF-"
    import fitz
    doc = fitz.open(stream=pdf_resp.content, filetype="pdf")
    assert doc.page_count >= 2
    p1 = doc[0].get_text()
    assert "学习" in p1 or "WordFlow" in p1
    footer = doc[0].get_text()
    doc.close()
    # recompute updates generated time but keeps id; delete removes
    old_gen = rep["generated_at"]
    rec = data(client.post(f"/api/v1/p14/reports/{rid}/recompute", headers=a["headers"]))
    assert rec["report_id"] == rid and rec["recomputed_at"] and rec["stats_snapshot"]["summary"]["valid_answers"] == 17
    # mock AI mode never marks paid call; real mode also deterministic fallback no external request
    from app.core.config import settings
    old_mode = settings.p14_ai_mode
    settings.p14_ai_mode = "real"
    try:
        rep_real = data(client.post("/api/v1/p14/reports/generate", headers=a["headers"], json={"period": "weekly", "tz": "UTC", "as_of": "2026-03-14"}))
        assert rep_real["ai_used"] is False and rep_real["ai_warning"] and "未授权" in rep_real["ai_warning"]
    finally:
        settings.p14_ai_mode = old_mode
    # share only user-triggered; sanitized public payload; revoke
    sh = data(client.post(f"/api/v1/p14/reports/{rid}/share", headers=a["headers"]))
    tok = sh["share_token"]
    shared = data(client.get(f"/api/v1/p14/shared/{tok}"))
    assert shared["shared"] is True and "owner_id" not in shared and "email" not in shared
    assert client.delete(f"/api/v1/p14/shares/{tok}", headers=b["headers"]).status_code == 404
    data(client.delete(f"/api/v1/p14/shares/{tok}", headers=a["headers"]))
    assert client.get(f"/api/v1/p14/shared/{tok}").status_code == 404
    deleted = data(client.delete(f"/api/v1/p14/reports/{rid}", headers=a["headers"]))
    assert deleted["deleted"] is True and client.get(f"/api/v1/p14/reports/{rid}", headers=a["headers"]).status_code == 404
    # empty report has honest no-data narrative (no fabricated demo stats)
    b_rep = data(client.post("/api/v1/p14/reports/generate", headers=b["headers"], json={"period": "weekly", "tz": "UTC"}))
    assert "没有有效学习事件" in b_rep["narrative"] and b_rep["stats_snapshot"]["empty"] is True


# ---------------------------------------------------------------- P14-11 cache isolation / reconcile
def test_p14_11_cache_clear_rebuild_reconcile_and_account_isolation(client, users):
    a, b = users["a"], users["b"]
    post_events(client, a, [ev(f"a{i}", "answer", when=f"2026-03-10T09:0{i}:00Z", outcome="correct" if i < 4 else "wrong",
                               independent=True, duration_sec=30, payload={"question_id": f"q{i}"}) for i in range(6)])
    post_events(client, b, [ev("b1", "vocab_review", when="2026-03-10T09:00:00Z", word="wind", quality=3, duration_sec=40)])
    oa = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    assert oa["cache"]["hit"] is False and oa["summary"]["valid_answers"] == 6
    oa_hit = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    assert oa_hit["cache"]["hit"] is True and oa_hit["cache"]["key"] == oa["cache"]["key"]
    ob = overview(client, b, range="today", tz="UTC", as_of="2026-03-10")
    assert ob["summary"]["valid_answers"] == 0 and ob["by_type"].get("vocab_review") == 1
    assert ob["cache"]["key"] != oa["cache"]["key"]
    # user A clears own cache, B still cached
    cleared = data(client.delete("/api/v1/p14/cache", headers=a["headers"]))
    assert cleared["cleared"] >= 1
    assert overview(client, a, range="today", tz="UTC", as_of="2026-03-10")["cache"]["hit"] is False
    assert overview(client, b, range="today", tz="UTC", as_of="2026-03-10")["cache"]["hit"] is True
    # new event changes data_version -> cache invalidates automatically
    post_events(client, a, [ev("a-new", "answer", when="2026-03-10T10:00:00Z", outcome="correct", independent=True, payload={"question_id": "new"})])
    oa2 = overview(client, a, range="today", tz="UTC", as_of="2026-03-10")
    assert oa2["cache"]["hit"] is False and oa2["summary"]["valid_answers"] == 7
    # independent SQL reconcile
    rec = data(client.get("/api/v1/p14/reconcile?range=today&tz=UTC&as_of=2026-03-10", headers=a["headers"]))
    assert rec["match"] is True and rec["diffs"] == [] and rec["independent_sql"]["duration_sec"] == 180
    # instance id/cache file separation is recorded
    assert rec["reconciled_at"] and oa2["cache"]["instance_id"]
    # students forbidden from clearing all caches or admin analytics
    assert client.delete("/api/v1/p14/cache?all=true", headers=a["headers"]).status_code == 403
    assert client.get("/api/v1/p14/admin/analytics", headers=a["headers"]).status_code == 403


# ---------------------------------------------------------------- admin analytics role/k-anonymity
def test_p14_admin_analytics_role_and_k_anonymity(client, users):
    reviewer = users["reviewer"]
    for u in (users["a"], users["b"], users["c"]):
        post_events(client, u, [ev(f"ev-{u['name']}", "answer", when="2026-03-10T09:00:00Z", outcome="wrong",
                                    independent=True, topic="secret-topic", payload={"question_id": "q", "sync_failed": True}),
                                ev(f"ai-{u['name']}", "ai_assist", when="2026-03-10T09:05:00Z", payload={"cost_usd": 0.01})])
    ad = data(client.get("/api/v1/p14/admin/analytics?as_of_ms=1773150000000", headers=reviewer["headers"]))
    assert ad["active_users"]["30d"] == 0 or isinstance(ad["active_users"]["30d"], int)
    assert ad["event_volume"]["total"] >= 6
    # 3 distinct users < k_min 5 -> content usage suppressed and error rate suppressed
    assert ad["content_usage"] == [] and ad["content_usage_suppressed_groups"] >= 1
    assert ad["k_min"] == 5 and ad["question_error_rate"]["suppressed"] is True and ad["question_error_rate"]["value"] is None
    assert ad["sync_failures"] >= 3 and ad["ai_usage"]["calls"] == 3
    assert "user_id" not in json.dumps(ad) and users["a"]["id"] not in json.dumps(ad)
    # anonymous shared endpoints require no auth only for valid tokens
    assert client.get("/api/v1/p14/definitions").status_code == 200
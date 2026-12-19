"""Coaching slice tests: mastery gates, per-word diagnosis, immersion grading.

These are the rules a learner will feel, so each test states the behaviour that must not
silently drift: a single marathon session cannot promote a word, evidence spread over
days can, a dropped doubled letter is named instead of shrugged at, and a scenario turn
only earns "usage" evidence when the word is actually spoken.
"""

import json
import re
from types import SimpleNamespace

from fastapi.testclient import TestClient

from app.main import app
from app.services.coach import diagnosis, mastery, scenario
from tests.auth_helpers import register

DAY = 24 * 3600 * 1000
BASE = 1_700_000_000_000


def row(dimension, correct, days_ago=0, hint=False, answered="", word="committee"):
    return SimpleNamespace(
        dimension=dimension,
        outcome=bool(correct),
        hint_used=hint,
        answered_text=answered,
        created_at=BASE - days_ago * DAY,
        word_text=word,
    )


def test_one_marathon_session_is_capped_at_recognition():
    rows = [row("recognition", True, 0) for _ in range(6)]
    rows += [row("spelling", True, 0) for _ in range(6)]
    result = mastery.summarize(rows, 1, "committee")
    assert result["guard"]["false_mastery"] is True
    assert result["level"] <= 2
    assert "同一天" in result["guard"]["reason"]


def test_evidence_across_days_reaches_recall_but_not_usage():
    rows = [row("recognition", True, days) for days in (3, 2, 1)]
    rows += [row("spelling", True, days) for days in (2, 1, 0)]
    result = mastery.summarize(rows, 1, "committee")
    assert result["guard"]["false_mastery"] is False
    assert result["level"] == 3
    assert result["level_code"] == "Lv.3"
    assert result["next"]["code"] == "Lv.4"
    assert any(not item["met"] for item in result["next"]["requirements"])


def test_spelling_alone_never_promotes_past_recognition():
    rows = [row("spelling", True, days) for days in (3, 2, 1, 0)]
    result = mastery.summarize(rows, 2, "committee", None)
    # Lv.2 needs recognition evidence; without it the ladder stops at Lv.1.
    assert result["level"] == 1


def test_usage_and_ear_training_open_the_top_level():
    rows = [row("recognition", True, days) for days in (5, 4, 3, 2, 1)]
    rows += [row("spelling", True, days) for days in (3, 2, 1)]
    rows += [row("listening", True, days) for days in (3, 2, 1)]
    rows += [row("reading", True, days) for days in (3, 2, 1)]
    rows += [row("usage", True, days) for days in (2, 1, 0)]
    result = mastery.summarize(rows, 3, "committee")
    assert result["level"] == 5
    assert result["level_name"] == "运用"


def test_understanding_needs_context_and_not_only_ears():
    """Four dimensions were not five: listening + recognition + spelling must not open
    「理解」, or a learner who reads a word in context badly still looks fluent."""
    rows = [row("recognition", True, days) for days in (5, 4, 3, 2, 1)]
    rows += [row("spelling", True, days) for days in (3, 2, 1)]
    rows += [row("listening", True, days) for days in (3, 2, 1)]
    result = mastery.summarize(rows, 4, "committee")
    assert result["level"] == 3
    reading = next(item for item in result["dimensions"] if item["id"] == "reading")
    assert reading["samples"] == 0
    assert any("语境理解" in item["label"] for item in result["next"]["requirements"])

    rows += [row("reading", True, days) for days in (2, 1, 0)]
    upgraded = mastery.summarize(rows, 4, "committee")
    assert upgraded["level"] == 4


def test_dropped_double_letter_is_named():
    rows = [row("spelling", False, days, answered="begining", word="beginning")
            for days in (2, 1, 0)]
    result = diagnosis.diagnose(rows, "beginning", 1)
    codes = [finding["code"] for finding in result["findings"]]
    assert "spelling-dropped-double" in codes
    finding = next(f for f in result["findings"] if f["code"] == "spelling-dropped-double")
    assert "n" in finding["headline"]
    assert finding["drill"]["id"] == "spell-double"


def test_a_transposed_spelling_still_gets_a_verdict():
    """'begineing' is not a dropped double letter, but the learner is still wrong twice;
    staying silent there is how a learner concludes the diagnosis has nothing to say."""
    rows = [row("spelling", True, 3, word="beginning"),
            row("spelling", False, 2, answered="begineing", word="beginning"),
            row("spelling", False, 1, answered="begining", word="beginning")]
    result = diagnosis.diagnose(rows, "beginning", 6)
    codes = [finding["code"] for finding in result["findings"]]
    assert {"spelling-unstable", "spelling-shaky"} & set(codes)


def test_sound_alike_mistake_and_semantic_confusion_are_separate_findings():
    rows = [row("listening", False, 1, answered="effect", word="affect"),
            row("listening", False, 0, answered="effect", word="affect"),
            row("recognition", False, 1, answered="effect", word="affect"),
            row("recognition", False, 0, answered="effect", word="affect")]
    result = diagnosis.diagnose(rows, "affect", 9, known_words=["effect"])
    codes = [finding["code"] for finding in result["findings"]]
    assert "listening-soundalike" in codes
    assert "semantic-confusion" in codes
    sound = next(f for f in result["findings"] if f["code"] == "listening-soundalike")
    assert sound["evidence"]["confused_with"] == "effect"


def test_hint_dependency_and_usage_avoidance():
    rows = [row("recognition", True, days, hint=True) for days in (2, 1, 0, 1)]
    result = diagnosis.diagnose(rows, "committee", 4)
    codes = [finding["code"] for finding in result["findings"]]
    assert "hint-dependency" in codes
    assert "usage-avoidance" in codes
    plan = result["plan"]
    assert plan and plan[0]["step"] == 1


def test_no_evidence_is_reported_as_no_evidence():
    result = diagnosis.diagnose([], "committee", 5)
    assert result["findings"][0]["code"] == "no-evidence"
    assert result["evidence_total"] == 0


def test_confusable_pairs_come_from_the_studied_words():
    pairs = diagnosis.find_confusables(["affect", "effect", "adapt", "adopt", "apple"])
    keys = {(pair["a"], pair["b"]) for pair in pairs}
    assert ("affect", "effect") in keys
    assert ("adapt", "adopt") in keys
    assert all("apple" not in pair for pair in keys)


def test_scenario_spreads_the_words_and_marks_completion():
    challenge = scenario.build_challenge(
        ["reservation", "available", "confirm"], "hotel", "B1")
    assert challenge["scenario"] == "hotel"
    assert challenge["target_words"] == ["reservation", "available", "confirm"]
    assert challenge["tasks"][0]["words"]
    assert sum(len(task["words"]) for task in challenge["tasks"]) == 3

    first = scenario.evaluate_turn(challenge, "I have a reservation under Wang.")
    assert first["used_now"] == ["reservation"]
    assert first["completed"] is False
    assert "available" in first["next_word"] or first["next_word"] == "available"

    again = scenario.evaluate_turn(
        challenge,
        "I have a reservation, is a quiet room available? I'd like to confirm it.",
        first["used_total"])
    assert again["completed"] is True
    assert again["used_total"] == ["reservation", "available", "confirm"]
    assert again["reply"]


def test_scenario_reply_stays_english_and_never_leaks_chinese_place_names():
    challenge = scenario.build_challenge(["bank"], "hotel", "B1")
    first = scenario.evaluate_turn(challenge, "Thanks. I would like to check in.")
    assert not re.search(r"[一-龥]", first["reply"]), first["reply"]
    assert first["next_word"] == "bank"

    done = scenario.evaluate_turn(
        challenge, "I would like to use my bank app, please.", ["bank"])
    assert done["completed"] is True
    assert not re.search(r"[一-龥]", done["reply"]), done["reply"]
    assert "hotel front desk" in done["reply"]


def test_using_the_word_without_a_sentence_earns_nothing():
    """'bank bank bank bank' used to complete a challenge and be stored as an independent
    success, which made the usage score a count of attempts instead of accuracy."""
    challenge = scenario.build_challenge(["bank"], "hotel", "B1")

    spam = scenario.evaluate_turn(challenge, "bank bank bank bank")
    assert spam["completed"] is False
    assert spam["used_now"] == []
    assert spam["rejected"] == ["bank"]
    assert any(item["code"] == "not-a-sentence" or item["code"] == "repetition"
               for item in spam["problems"])

    listing = scenario.evaluate_turn(challenge, "reservation confirm hotel")
    assert listing["used_now"] == []
    assert listing["completed"] is False

    real = scenario.evaluate_turn(challenge, "Could I pay by bank transfer, please?")
    assert real["used_now"] == ["bank"]
    assert real["completed"] is True


def test_copying_the_hint_is_marked_as_hinted():
    challenge = scenario.build_challenge(["reservation"], "hotel", "B1")
    hinted = scenario.evaluate_turn(
        challenge, "I have a reservation under the name Wang, please.")
    assert hinted["used_now"] == ["reservation"]
    assert hinted["hint_used"] is True
    own = scenario.evaluate_turn(
        challenge, "Sorry, I booked a room last week and want to check it now.")
    assert own["hint_used"] is False


def test_grammar_checks_catch_article_and_politeness_changes_score():
    problems = scenario.grammar_checks("i want a apple")
    codes = {item["code"] for item in problems}
    assert "article" in codes
    assert "capital" in codes
    rude = scenario.evaluate_turn({"target_words": [], "polite": True}, "give me room")
    polite = scenario.evaluate_turn({"target_words": [], "polite": True},
                                    "Could I have a room, please?")
    assert polite["score"] > rude["score"]


def test_coach_api_end_to_end():
    with TestClient(app) as client:
        client = register(client)
        evidence = client.post("/api/v1/coach/evidence", json={
            "word_id": 501, "word_text": "reservation", "dimension": "recognition",
            "outcome": True, "hint_used": False, "answered_text": "",
            "detail": {"source": "pytest"}})
        assert evidence.status_code == 200, evidence.text
        assert evidence.json()["data"]["level"] >= 1

        mastery_resp = client.get("/api/v1/coach/words/501/mastery",
                                  params={"word_text": "reservation"})
        assert mastery_resp.status_code == 200
        assert len(mastery_resp.json()["data"]["dimensions"]) == 5
        labels = [item["label"] for item in mastery_resp.json()["data"]["dimensions"]]
        assert "语境理解" in labels

        start = client.post("/api/v1/coach/challenges", json={
            "scenario": "hotel", "cefr_level": "B1",
            "target_words": ["reservation", "confirm"]})
        assert start.status_code == 200, start.text
        challenge_id = start.json()["data"]["challenge_id"]
        assert start.json()["data"]["role"]

        turn = client.post(f"/api/v1/coach/challenges/{challenge_id}/turns",
                           json={"content": "I have a reservation under Li, and I'd like to "
                                            "confirm the check-in time."})
        assert turn.status_code == 200, turn.text
        body = turn.json()["data"]
        assert body["credited"] == ["reservation", "confirm"]
        assert body["completed"] is True
        assert json.loads(json.dumps(body["problems"])) == body["problems"]
        # The scenario reply is what the learner reads in English; it must not be
        # stitched together with Chinese place names from the UI layer.
        assert not re.search(r"[一-龥]", body["reply"]), body["reply"]

        state = client.get(f"/api/v1/coach/challenges/{challenge_id}")
        assert state.status_code == 200
        data = state.json()["data"]
        assert data["status"] == "completed"
        assert data["missing"] == []

        # The usage success is written with the word text and lands on the word's own page.
        mastery_after = client.get("/api/v1/coach/words/501/mastery",
                                   params={"word_text": "reservation"}).json()["data"]
        usage = next(item for item in mastery_after["dimensions"] if item["id"] == "usage")
        assert usage["samples"] >= 1


def test_saying_the_word_without_doing_the_task_does_not_finish_it():
    """Using the target word and answering the request are two different things."""
    with TestClient(app) as client:
        client = register(client)
        start = client.post("/api/v1/coach/challenges", json={
            "scenario": "hotel", "cefr_level": "B1", "target_words": ["bank"]})
        challenge_id = start.json()["data"]["challenge_id"]

        detour = client.post(f"/api/v1/coach/challenges/{challenge_id}/turns", json={
            "content": "I want to go to the bank."}).json()["data"]
        assert detour["credited"] == ["bank"], detour
        assert detour["completed"] is False, (
            "leaving the hotel to visit a bank does not confirm a reservation")
        assert detour["task_met"] is False
        assert "don't know what you need" in detour["reply"]

        # 每个目标词都说了、还带了 hotel，但仍然不是请求：仍是词表堆叠，不算办成。
        stacked = client.post(f"/api/v1/coach/challenges/{challenge_id}/turns", json={
            "content": "I bank confirm hotel"}).json()["data"]
        assert stacked["task_met"] is False, stacked
        assert stacked["completed"] is False, stacked
        assert "don't know what you need" in stacked["reply"]

        real = client.post(f"/api/v1/coach/challenges/{challenge_id}/turns", json={
            "content": "Could I confirm my reservation, and I will pay by bank card?"
        }).json()["data"]
        assert real["task_met"] is True
        assert real["completed"] is True


def test_a_nonsense_turn_is_not_credited_and_lowers_the_usage_score():
    with TestClient(app) as client:
        client = register(client)
        start = client.post("/api/v1/coach/challenges", json={
            "scenario": "hotel", "cefr_level": "B1", "target_words": ["bank"]})
        challenge_id = start.json()["data"]["challenge_id"]

        spam = client.post(f"/api/v1/coach/challenges/{challenge_id}/turns",
                           json={"content": "bank bank bank bank"})
        body = spam.json()["data"]
        assert body["credited"] == []
        assert body["completed"] is False
        assert body["status"] == "active"

        state = client.get(f"/api/v1/coach/challenges/{challenge_id}").json()["data"]
        assert state["used"] == [], "a rejected turn must not half-solve the challenge"
        assert state["status"] == "active"

        usage = next(item for item in client.get(
            "/api/v1/coach/words/9000/mastery",
            params={"word_text": "bank"}).json()["data"]["dimensions"]
            if item["id"] == "usage")
        assert usage["samples"] == 1
        assert usage["pct"] < 50, "a nonsense attempt must read as a miss, not a success"


def test_a_retried_upload_is_ignored_but_each_real_answer_is_kept():
    """A retry reuses the attempt id; three separate answers must all land.

    The old rule merged anything identical inside ten seconds, so three offline
    spelling rounds flushed together lost one. Identity comes from the client now.
    """
    with TestClient(app) as client:
        client = register(client)
        base = {"word_id": 502, "word_text": "confirm", "dimension": "spelling",
                "outcome": True, "hint_used": False, "answered_text": "confirm"}
        first = client.post("/api/v1/coach/evidence",
                            json={**base, "attempt_id": "attempt-1"}).json()["data"]
        replay = client.post("/api/v1/coach/evidence",
                             json={**base, "attempt_id": "attempt-1"}).json()["data"]
        assert first["duplicate"] is False
        assert replay["duplicate"] is True
        spelling = next(item for item in replay["dimensions"] if item["id"] == "spelling")
        assert spelling["samples"] == 1

        for index in (2, 3):
            client.post("/api/v1/coach/evidence",
                        json={**base, "attempt_id": f"attempt-{index}"})
        three = client.get("/api/v1/coach/words/502/mastery",
                           params={"word_text": "confirm"}).json()["data"]
        spelling = next(item for item in three["dimensions"] if item["id"] == "spelling")
        assert spelling["samples"] == 3, spelling

        # Without an attempt id (older builds) nothing is silently merged either.
        for _ in range(2):
            client.post("/api/v1/coach/evidence", json=base)
        four = client.get("/api/v1/coach/words/502/mastery",
                          params={"word_text": "confirm"}).json()["data"]
        spelling = next(item for item in four["dimensions"] if item["id"] == "spelling")
        assert spelling["samples"] == 5, spelling


def test_offline_evidence_keeps_the_time_the_learner_answered():
    with TestClient(app) as client:
        client = register(client)
        answered = 1_790_000_000_000
        client.post("/api/v1/coach/evidence", json={
            "word_id": 503, "word_text": "reservation", "dimension": "recognition",
            "outcome": True, "attempt_id": "offline-1", "answered_at": answered})
        rows = client.get("/api/v1/coach/words/503/mastery",
                          params={"word_text": "reservation"}).json()["data"]
        assert rows["dimensions"][0]["days"] >= 1
        detail = client.post("/api/v1/coach/evidence", json={
            "word_id": 503, "word_text": "reservation", "dimension": "recognition",
            "outcome": True, "attempt_id": "offline-2", "answered_at": answered + 86_400_000})
        recognition = next(item for item in detail.json()["data"]["dimensions"]
                           if item["id"] == "recognition")
        assert recognition["days"] == 2, (
            "answers a day apart must stay a day apart even when uploaded together")


def test_single_word_challenge_is_padded_towards_a_real_conversation():
    from app.api.v1 import coach as coach_api

    rows = [SimpleNamespace(word_text=word)
            for word in ("available", "confirm", "hotel", "the", "lobby", "bank")]

    class _Query:
        def filter(self, *args, **kwargs):
            return self

        def order_by(self, *args, **kwargs):
            return self

        def limit(self, count):
            return self

        def all(self):
            return rows

    class _Db:
        def query(self, *args, **kwargs):
            return _Query()

    learner = SimpleNamespace(id="user-1")
    widened = coach_api._widen_targets(_Db(), learner, ["bank"])
    assert widened[0] == "bank", "the caller's word must survive"
    assert len(widened) == 3
    assert "the" not in widened, "function words must never be targets"
    assert len([word for word in widened if word.lower() == "bank"]) == 1

    # Nothing to pad with yet: a brand-new account still gets a usable challenge.
    class _EmptyDb:
        def query(self, *args, **kwargs):
            return _Query()
    rows.clear()
    assert coach_api._widen_targets(_EmptyDb(), learner, ["bank"]) == ["bank"]

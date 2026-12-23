"""P11 acceptance tests: profile, daily plan, weak items, drills, coach and stats.

All data is synthetic and created on the isolated test database/account. Model
calls use the deterministic mock, a stored replay fixture, or monkeypatched
failure outputs — no network or paid request is made.
"""
import json
import unittest
from datetime import datetime, timedelta, timezone
from uuid import uuid4

from fastapi.testclient import TestClient

from app.core.config import settings
from app.database.session import SessionLocal
from app.main import app
from app.models.all_models import (
    AIResponseCacheModel,
    MasteryEvidenceModel,
    ReviewLogModel,
    UserWordProgressModel,
)
from app.services.p11 import coach, rules

API = "/api/v1/"
SH = timezone(timedelta(hours=8))
# Deterministic instants (Asia/Shanghai wall clock).
T_JAN15_2350 = int(datetime(2027, 1, 15, 23, 50, tzinfo=SH).timestamp() * 1000)
T_JAN16_0010 = int(datetime(2027, 1, 16, 0, 10, tzinfo=SH).timestamp() * 1000)
T_JAN18_1000 = int(datetime(2027, 1, 18, 10, 0, tzinfo=SH).timestamp() * 1000)
FIXED_NOW = int(datetime(2027, 1, 15, 16, 0, tzinfo=SH).timestamp() * 1000)


def progress_item(idx, word, *, due_at=0, reps=0, lapses=0, stability=2.0, mastery=0,
                  last_review_at=0, updated_at=FIXED_NOW - 1000, pack="CET4", word_text=None):
    return {
        "id": f"p-{uuid4().hex[:12]}-{idx}", "word_id": 100000 + idx,
        "word_text": word if word_text is None else word_text, "pack_id": pack,
        "is_in_wordbook": False, "is_favorite": False, "mastery_level": mastery,
        "fsrs_state": 2 if reps else 0, "difficulty": 5.0, "stability": stability,
        "reps": reps, "lapses": lapses, "last_review_at": last_review_at,
        "due_at": due_at, "updated_at": updated_at,
    }


def review_item(log_id, progress_id, rating, reviewed_at, voided_at=0):
    return {
        "id": log_id, "progress_id": progress_id, "rating": rating, "state_before": 2,
        "stability_before": 1.0, "difficulty_before": 5.0, "elapsed_days": 1.0,
        "scheduled_days": 1.0, "review_duration_ms": 1200, "reviewed_at": reviewed_at,
        "voided_at": voided_at,
    }


class P11Case(unittest.TestCase):
    def setUp(self):
        self.client = self.enterContext(TestClient(app))
        self._saved = {k: getattr(settings, k) for k in (
            "p11_ai_mode", "p11_ai_rate_limit", "p11_ai_rate_window_sec", "p11_ai_timeout_sec")}
        self.user, self.headers = self.register()
        self.other, self.other_headers = self.register()

    def tearDown(self):
        for k, v in self._saved.items():
            setattr(settings, k, v)

    def register(self):
        username = "p11" + uuid4().hex[:12]
        res = self.client.post(API + "auth/register", json={
            "username": username, "password": "TestWord9!",
            "device": {"device_id": "dev-" + uuid4().hex[:8], "device_name": "pytest p11",
                       "platform": "test", "app_version": "1.3.0"}})
        assert res.status_code == 200, res.text
        data = res.json()["data"]
        headers = {"Authorization": "Bearer " + data["access_token"]}
        return {"id": data["user"]["id"], "username": username}, headers

    def push(self, headers, *, progress=(), logs=(), operation_id=None):
        res = self.client.post(API + "sync/push", headers=headers, json={
            "operation_id": operation_id or uuid4().hex,
            "progress_items": list(progress), "review_logs": list(logs)})
        assert res.status_code == 200, res.text
        return res.json()["data"]

    def get(self, path, headers=None, **params):
        res = self.client.get(API + path, headers=headers or self.headers, params=params)
        assert res.status_code == 200, res.text
        return res.json()["data"]

    def post(self, path, body=None, headers=None, expect=200):
        res = self.client.post(API + path, headers=headers or self.headers, json=body or {})
        assert res.status_code == expect, (res.status_code, res.text)
        return res.json()

    def patch(self, path, body=None, headers=None, expect=200):
        res = self.client.patch(API + path, headers=headers or self.headers, json=body or {})
        assert res.status_code == expect, (res.status_code, res.text)
        return res.json()

    def put(self, path, body=None, headers=None):
        res = self.client.put(API + path, headers=headers or self.headers, json=body or {})
        assert res.status_code == 200, res.text
        return res.json()["data"]

    def add_evidence(self, word, dimension, outcome, hint_used=False, at=FIXED_NOW - 3600_000,
                     word_id=1, answered="x"):
        db = SessionLocal()
        try:
            db.add(MasteryEvidenceModel(
                id="ev-" + uuid4().hex[:16], user_id=self.user["id"], word_id=word_id, word_text=word,
                dimension=dimension, outcome=outcome, hint_used=hint_used, answered_text=answered,
                detail="{}", attempt_id="a-" + uuid4().hex[:8], answered_at=at, created_at=at))
            db.commit()
        finally:
            db.close()

    def add_scene_practice(self, target, phrase, first_independent, second_independent, at=None):
        # the scene-practice API validates device clock against the real server clock,
        # so this row uses real "now" (2026-12-21), which falls inside the 30d window ending FIXED_NOW.
        import time
        at = int(time.time() * 1000) if at is None else at
        res = self.post("scene-practice", {
            "id": str(uuid4()), "scene_key": f"k|{phrase}", "target": target, "phrase": phrase,
            "first_independent": first_independent, "second_independent": second_independent,
            "completed_at": at}, expect=200)
        return res["data"]


class ProfileTests(P11Case):
    def test_profile_insufficient_data_and_populated_metrics(self):
        p = self.get("p11/profile", days=30, now_ms=FIXED_NOW)
        words = {m["key"]: m for m in p["dimensions"]["words"]["metrics"]}
        self.assertFalse(words["tracked_words"]["sufficient"])
        self.assertIn("数据不足", words["tracked_words"]["note"])
        for dim in p["dimensions"].values():
            for m in dim["metrics"]:
                for key in ("source", "sample_count", "window", "computed_at", "definition", "sufficient"):
                    self.assertIn(key, m)
                self.assertEqual(m["window"]["days"], 30)
        reviews = {m["key"]: m for m in p["dimensions"]["reviews"]["metrics"]}
        self.assertIsNone(reviews["memory_probability"]["value"])
        self.assertFalse(reviews["memory_probability"]["sufficient"])
        self.assertIn("不能冒充", reviews["memory_probability"]["note"])

        due = progress_item(1, "state", due_at=FIXED_NOW - 86400_000, reps=3, stability=1.5, mastery=4)
        other = progress_item(2, "part", due_at=FIXED_NOW + 86400_000, reps=1, stability=4.0)
        logs = [
            review_item("r-1", due["id"], 3, FIXED_NOW - 7200_000),
            review_item("r-2", due["id"], 1, FIXED_NOW - 3600_000, voided_at=FIXED_NOW - 1000),
        ]
        self.push(self.headers, progress=[due, other], logs=logs)
        self.add_scene_practice("state", "state of mind", True, False)
        # a duplicate push of the same review log must not double count
        self.push(self.headers, progress=[due], logs=logs, operation_id="op-dup")

        p = self.get("p11/profile", days=30, now_ms=FIXED_NOW)
        words = {m["key"]: m for m in p["dimensions"]["words"]["metrics"]}
        self.assertEqual(words["tracked_words"]["value"], 2)
        self.assertEqual(words["due_now"]["value"], 1)
        self.assertEqual(words["mastered"]["value"], 1)
        reviews = {m["key"]: m for m in p["dimensions"]["reviews"]["metrics"]}
        self.assertEqual(reviews["reviews_in_window"]["value"], 1)       # voided excluded, dup not counted
        self.assertEqual(reviews["voided_reviews_in_window"]["value"], 1)
        self.assertEqual(reviews["practice_pass_rate"]["value"], 100.0)
        scenes = {m["key"]: m for m in p["dimensions"]["scenes"]["metrics"]}
        self.assertEqual(scenes["scene_practices"]["value"], 1)
        self.assertEqual(scenes["scene_second_independent_rate"]["value"], 0.0)
        hints = {m["key"]: m for m in p["dimensions"]["hints"]["metrics"]}
        self.assertFalse(hints["hint_used_attempts"]["sufficient"])
        # isolation: the other account sees nothing
        other_profile = self.get("p11/profile", days=30, now_ms=FIXED_NOW, headers=self.other_headers)
        self.assertEqual(
            {m["key"]: m for m in other_profile["dimensions"]["words"]["metrics"]}["tracked_words"]["value"], 0)


class PlanTests(P11Case):
    def seed_40_due_10_new_5_weak(self, headers=None, user=None, base_now=FIXED_NOW):
        progress = []
        for i in range(40):
            progress.append(progress_item(
                i, f"dueword{i}", due_at=base_now - (i + 1) * 3600_000, reps=2 + (i % 3),
                stability=round(1.0 + (i % 5) * 0.7, 2), lapses=1 if i % 4 == 0 else 0))
        # 5 repeated-forgetting words that are NOT due yet (lapses >= 2)
        for j in range(5):
            progress.append(progress_item(
                100 + j, f"weakword{j}", due_at=base_now + 5 * 86400_000, reps=4, lapses=3, stability=0.8))
        self.push(headers or self.headers, progress=progress)

    def test_priority_dedup_backlog_estimates_and_reproducibility(self):
        self.seed_40_due_10_new_5_weak()
        self.put("p11/settings", {"budget": {"minutes": 30, "new_cap": 10, "review_cap": 20}})
        plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        tasks = plan["tasks"]
        reviews = [t for t in tasks if t["type"] == "review"]
        weak = [t for t in tasks if t["type"] == "weak"]
        new = [t for t in tasks if t["type"] == "new"]
        self.assertEqual(len(reviews), 20)
        self.assertEqual(len(weak), 5)
        self.assertEqual(len(new), 10)
        self.assertEqual([t["type"] for t in tasks[:20]], ["review"] * 20)
        self.assertEqual([t["type"] for t in tasks[20:25]], ["weak"] * 5)
        self.assertEqual([t["type"] for t in tasks[25:]], ["new"] * 10)
        words = [t["word"].lower() for t in tasks]
        self.assertEqual(len(words), len(set(words)), "same word must not appear twice")
        for t in tasks:
            self.assertTrue(t["reason_text"])
            self.assertTrue(t["reason_code"])
            self.assertFalse(t["done"])
            self.assertEqual(t["est_sec"], rules.ESTIMATES[t["type"]])
        s = plan["summary"]
        self.assertEqual((s["due_total"], s["due_scheduled"], s["due_backlog"]), (40, 20, 20))
        self.assertEqual(s["est_source"], "configurable_default_v1")
        self.assertEqual(s["est_total_sec"], 20 * 20 + 5 * 40 + 10 * 45)
        self.assertLessEqual(s["est_total_sec"], s["budget_sec"])
        reasons = " ".join(d["reason"] for d in s["deferred"])
        self.assertIn("上限 20", reasons)
        self.assertEqual(plan["rules_version"], rules.RULES_VERSION)
        self.assertEqual(plan["reproducibility"]["rules_version"], rules.RULES_VERSION)
        # lexicon-derived new words are real English words and sorted by rank
        ranks = [t["rank"] for t in new]
        self.assertEqual(ranks, sorted(ranks))
        self.assertTrue(all(t["pack_id"] == "CET4" for t in new))

        # refresh with identical inputs: same version, same task ids, no duplicate tasks
        again = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(again["version"], plan["version"])
        self.assertEqual([t["task_id"] for t in again["tasks"]], [t["task_id"] for t in tasks])
        today = self.get("p11/plans/today", now_ms=FIXED_NOW, tz="Asia/Shanghai")
        self.assertEqual(today["plan"]["version"], plan["version"])

        # reproducibility: a second account with identical inputs gets identical words
        self.push(self.other_headers, progress=[
            progress_item(i, f"dueword{i}", due_at=FIXED_NOW - (i + 1) * 3600_000, reps=2 + (i % 3),
                          stability=round(1.0 + (i % 5) * 0.7, 2), lapses=1 if i % 4 == 0 else 0)
            for i in range(40)] + [
            progress_item(100 + j, f"weakword{j}", due_at=FIXED_NOW + 5 * 86400_000, reps=4, lapses=3, stability=0.8)
            for j in range(5)])
        self.put("p11/settings", {"budget": {"minutes": 30, "new_cap": 10, "review_cap": 20}}, headers=self.other_headers)
        other_plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"},
                               headers=self.other_headers)["data"]
        self.assertEqual([t["word"] for t in other_plan["tasks"]], [t["word"] for t in tasks])

        # baseline comparator: pure due-time ordering differs from the rule (overdue buckets + stability)
        due_items = [{"word": f"dueword{i}", "due_at": FIXED_NOW - (i + 1) * 3600_000} for i in range(40)]
        baseline = rules.order_due_only(due_items, 20)
        self.assertEqual(len(baseline), 20)
        self.assertNotEqual(baseline, [t["word"] for t in reviews])

    def test_empty_plan_explains_why_nothing_was_scheduled(self):
        self.put("p11/settings", {"budget": {"minutes": 15, "new_cap": 0, "review_cap": 0}})
        plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(plan["status"], "empty")
        self.assertEqual(plan["tasks"], [])
        self.assertIn("0", plan["message"])
        self.assertIn("上限", plan["summary"]["empty_note"])
        # normal caps, fresh account: new words are available; an unknown pack is rejected explicitly
        self.put("p11/settings", {"budget": {"minutes": 15, "new_cap": 10, "review_cap": 40}})
        res = self.client.put(API + "p11/settings", headers=self.headers, json={"budget": {"target_book": "NOPE"}})
        self.assertEqual(res.status_code, 422)
        self.assertIn("词书", res.json()["message"])
        # empty vocabulary (no due / weak / unfinished / new candidates): explicit note
        empty = rules.build_plan(plan_date="2027-01-15", budget={"minutes": 15, "new_cap": 10, "review_cap": 40,
                                  "target_book": "CET4", "target_exam": "CET4"},
                                 due_items=[], weak_items=[], unfinished_items=[], new_candidates=[])
        self.assertEqual(empty["tasks"], [])
        self.assertIn("目标词书为空", empty["summary"]["empty_note"])

    def test_weak_overlaps_due_dedup_and_unfinished_priority(self):
        due = progress_item(1, "state", due_at=FIXED_NOW - 86400_000, reps=2, stability=1.0, lapses=3)
        self.push(self.headers, progress=[due])
        plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        state_tasks = [t for t in plan["tasks"] if t["word"] == "state"]
        # state is both due and a repeated-forgetting weak word: it must appear once, as review
        self.assertEqual(len(state_tasks), 1)
        self.assertEqual(state_tasks[0]["type"], "review")
        self.assertEqual(plan["summary"]["weak_scheduled"], 0)

    def test_adjust_preserves_done_no_duplicate_tasks_and_actions(self):
        self.seed_40_due_10_new_5_weak()
        self.put("p11/settings", {"budget": {"minutes": 30, "new_cap": 10, "review_cap": 20}})
        plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        date = plan["date"]
        first = plan["tasks"][0]
        done1 = self.post(f"p11/plans/{date}/tasks/{first['task_id']}/complete",
                          {"done": True, "now_ms": FIXED_NOW + 1000})["data"]
        self.assertEqual(done1["progress"], {"done": 1, "total": len(plan["tasks"])})
        version_after_done = done1["version"]
        # completing the same task twice is idempotent (no new version, no extra task)
        done1b = self.post(f"p11/plans/{date}/tasks/{first['task_id']}/complete",
                           {"done": True, "now_ms": FIXED_NOW + 2000})["data"]
        self.assertEqual(done1b["version"], version_after_done)
        self.assertEqual(len(done1b["tasks"]), len(plan["tasks"]))
        # refresh after completion keeps the same version and the done flag
        refreshed = self.post("p11/plans/generate", {"now_ms": FIXED_NOW + 3000, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(refreshed["version"], version_after_done)
        self.assertTrue(next(t for t in refreshed["tasks"] if t["task_id"] == first["task_id"])["done"])

        # change budget 30 -> 45: version bumps, done task kept, no duplicates
        adjusted = self.patch(f"p11/plans/{date}", {"action": "adjust", "budget": {"minutes": 45},
                                                    "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(adjusted["version"], version_after_done + 1)
        done_tasks = [t for t in adjusted["tasks"] if t["done"]]
        self.assertEqual([t["task_id"] for t in done_tasks], [first["task_id"]])
        ids = [t["task_id"] for t in adjusted["tasks"]]
        self.assertEqual(len(ids), len(set(ids)))
        self.assertEqual(len({t["word"].lower() for t in adjusted["tasks"]}), len(ids))
        self.assertEqual(adjusted["budget"]["minutes"], 45)
        # regenerated under the new budget: the done review task is kept and the fresh
        # selection fills up to review_cap again -> 1 done + 20 review + 5 weak + 10 new
        self.assertEqual(len(adjusted["tasks"]), 36)
        self.assertEqual(sum(1 for t in adjusted["tasks"] if t["type"] == "review"), 21)

        # replace: a new-word task is swapped for a different word from the lexicon
        new_task = next(t for t in adjusted["tasks"] if t["type"] == "new" and not t["done"])
        replaced = self.patch(f"p11/plans/{date}", {"action": "replace", "word": new_task["word"], "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertNotIn(new_task["word"].lower(), [t["word"].lower() for t in replaced["tasks"]])
        self.assertTrue(any(t.get("reason_code") == "replaced_new_word" for t in replaced["tasks"]))

        # exclude ("暂不推荐"): removed today and not re-added on regenerate
        victim = next(t for t in replaced["tasks"] if not t["done"])
        excluded = self.patch(f"p11/plans/{date}", {"action": "exclude", "word": victim["word"], "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertNotIn(victim["word"].lower(), [t["word"].lower() for t in excluded["tasks"]])
        regenerated = self.post("p11/plans/generate", {"now_ms": FIXED_NOW + 5000, "tz": "Asia/Shanghai"})["data"]
        self.assertNotIn(victim["word"].lower(), [t["word"].lower() for t in regenerated["tasks"]])

        # snooze (延期) records a reason
        snoozed_target = next(t for t in regenerated["tasks"] if not t["done"])
        snoozed = self.patch(f"p11/plans/{date}", {"action": "snooze", "word": snoozed_target["word"], "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertTrue(any(p["word"] == snoozed_target["word"] for p in snoozed["postponed"]))

        # reduce: drops unfinished tasks from the lowest priority, done task stays
        reduced = self.patch(f"p11/plans/{date}", {"action": "reduce", "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertLess(len(reduced["tasks"]), len(adjusted["tasks"]))
        self.assertTrue(any(t["task_id"] == first["task_id"] and t["done"] for t in reduced["tasks"]))
        self.assertLessEqual(reduced["summary"]["est_total_sec"], int(adjusted["summary"]["est_total_sec"] * 0.6) + 45)
        self.assertTrue(any(a["action"] == "reduce" for a in reduced["adjustments"]))
        self.assertTrue(any("减少今日任务" in d.get("reason", "") for d in reduced["summary"]["deferred"]))

        # rest day toggles status and keeps only done tasks; toggling back regenerates
        rest = self.patch(f"p11/plans/{date}", {"action": "rest_day", "rest_day": True, "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(rest["status"], "rest")
        self.assertTrue(rest["rest_day"])
        self.assertTrue(all(t["done"] for t in rest["tasks"]))
        back = self.patch(f"p11/plans/{date}", {"action": "rest_day", "rest_day": False, "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertFalse(back["rest_day"])
        self.assertGreater(len(back["tasks"]), 1)

        # restore defaults resets the budget to 15 minutes
        defaults_budget = self.get("p11/settings")["defaults"]["budget"]
        restored = self.patch(f"p11/plans/{date}", {"action": "restore_defaults", "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(restored["budget"], defaults_budget)
        self.assertNotEqual(restored["budget"], adjusted["budget"])
        self.assertEqual(self.get("p11/settings")["budget"], defaults_budget)

        # settings validation
        res = self.client.put(API + "p11/settings", headers=self.headers, json={"budget": {"minutes": 2}})
        self.assertEqual(res.status_code, 422)
        res = self.client.put(API + "p11/settings", headers=self.headers, json={"budget": {"target_book": "XYZ"}})
        self.assertEqual(res.status_code, 422)

    def test_rest_day_cross_midnight_timezone_and_carried_tasks(self):
        self.push(self.headers, progress=[progress_item(1, "state", due_at=T_JAN15_2350 - 3600_000, reps=2)])
        self.put("p11/settings", {"budget": {"minutes": 15, "new_cap": 5, "review_cap": 10}})
        plan15 = self.post("p11/plans/generate", {"now_ms": T_JAN15_2350, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(plan15["date"], "2027-01-15")
        self.assertIn("review", [t["type"] for t in plan15["tasks"]])
        self.assertIn("new", [t["type"] for t in plan15["tasks"]])
        # 20 minutes later is a new local day: a new plan is created, previous day's plan stays
        plan16 = self.post("p11/plans/generate", {"now_ms": T_JAN16_0010, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(plan16["date"], "2027-01-16")
        self.assertEqual(plan16["version"], 1)
        unfinished = [t for t in plan16["tasks"] if t["type"] == "unfinished"]
        self.assertTrue(unfinished, "yesterday's incomplete tasks should be carried over")
        self.assertTrue(all(t["carried_from"] == "2027-01-15" for t in unfinished))
        self.assertTrue(all("顺延" in t["reason_text"] for t in unfinished))
        day15 = self.get("p11/plans/today", now_ms=T_JAN15_2350 + 1, tz="Asia/Shanghai")
        self.assertEqual(day15["plan"]["date"], "2027-01-15")
        # timezone switch at the same instant changes the local calendar day
        self.assertEqual(rules.local_date(T_JAN15_2350, "UTC"), "2027-01-15")
        self.assertEqual(rules.local_date(T_JAN15_2350 + 60_000, "Pacific/Kiritimati"), "2027-01-16")
        utc_plan = self.post("p11/plans/generate", {"now_ms": T_JAN15_2350, "tz": "UTC"})["data"]
        self.assertEqual(utc_plan["date"], "2027-01-15")
        self.assertEqual(utc_plan["tz"], "UTC")

        # weekly rest day: 2027-01-18 is a Monday (weekday 0)
        self.assertEqual(rules.weekday_of("2027-01-18"), 0)
        self.put("p11/settings", {"rest_weekdays": [0]})
        rest = self.post("p11/plans/generate", {"now_ms": T_JAN18_1000, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(rest["date"], "2027-01-18")
        self.assertEqual(rest["status"], "rest")
        self.assertEqual(rest["tasks"], [])
        self.assertTrue(rest["summary"]["rest_day"])
        self.assertEqual(rest["summary"]["est_total_sec"], 0)
        # old client rows without word_text must not crash the aggregations
        legacy = progress_item(9001, "state", word_text="", due_at=T_JAN18_1000 - 1000, reps=1)
        self.push(self.headers, progress=[legacy])
        self.get("p11/profile", days=30, now_ms=T_JAN18_1000)
        self.get("p11/weak-items", now_ms=T_JAN18_1000)


class WeakAndDrillTests(P11Case):
    def test_weak_classification_and_drills_never_touch_fsrs(self):
        p_rep = progress_item(1, "state", due_at=FIXED_NOW + 86400_000, reps=6, lapses=3, stability=0.6)
        p_once = progress_item(2, "might", due_at=FIXED_NOW + 86400_000, reps=1, lapses=1, stability=2.0)
        self.push(self.headers,
                  progress=[p_rep, p_once],
                  logs=[review_item("log-once", p_once["id"], 1, FIXED_NOW - 1800_000)])
        self.add_evidence("spell", "spelling", False, at=FIXED_NOW - 1000, word_id=11, answered="spelll")
        self.add_evidence("part", "recognition", False, at=FIXED_NOW - 2000, word_id=12, answered="部分")
        self.add_evidence("part", "recognition", False, at=FIXED_NOW - 900_000, word_id=12, answered="聚会")
        self.add_evidence("state", "usage", True, hint_used=True, at=FIXED_NOW - 3000, word_id=1)
        self.add_scene_practice("wind", "wind the cable", True, False)

        doc = self.get("p11/weak-items", now_ms=FIXED_NOW, tz="Asia/Shanghai")
        self.assertTrue(doc["window"]["from_date"] <= doc["window"]["to_date"])
        self.assertTrue(doc["window"]["days"] == 90)
        items = {i["word"]: i for i in doc["items"]}
        self.assertEqual(items["spell"]["primary_type"], "spelling")
        self.assertEqual(items["spell"]["suggested_modes"], ["dictation", "recall"])
        self.assertEqual(items["part"]["primary_type"], "meaning_confusion")
        self.assertEqual(items["part"]["confidence"], "high")
        self.assertEqual(items["wind"]["primary_type"], "scene_transfer")
        self.assertEqual(items["state"]["primary_type"], "repeated_forgetting")
        self.assertIn("hint_dependent", items["state"]["types"])
        self.assertEqual(items["might"]["status"], "unconfirmed")
        self.assertEqual(items["might"]["primary_type"], "unconfirmed")
        self.assertEqual(items["might"]["confidence"], "low")
        for item in doc["items"]:
            self.assertTrue(item["evidence"])
            self.assertIn(item["status"], ("weak", "unconfirmed"))
            self.assertTrue(item["evidence"][0]["sources"])
        # isolation
        other_doc = self.get("p11/weak-items", now_ms=FIXED_NOW, headers=self.other_headers)
        self.assertEqual(other_doc["summary"]["total"], 0)
        self.assertFalse(other_doc["summary"]["sufficient"])
        self.assertIn("数据不足", other_doc["summary"]["note"])

        db = SessionLocal()
        try:
            before_logs = db.query(ReviewLogModel).filter(ReviewLogModel.user_id == self.user["id"]).count()
            before_prog = db.get(UserWordProgressModel, p_rep["id"])
            snap = (before_prog.lapses, before_prog.stability, before_prog.due_at, before_prog.reps, before_prog.mastery_level)
        finally:
            db.close()

        # every entry mode works; confusable hides the answer before submit
        for mode in ("recall", "dictation", "cloze", "retry"):
            drill = self.post("p11/drills", {"word": "state", "mode": mode, "sentence": "The ___ is clear." if mode == "cloze" else None,
                                             "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
            self.assertEqual(drill["mode"], mode)
            self.assertTrue(drill["prompt"])
            self.assertNotIn("answer_index", drill)
            self.assertNotIn("answer_text", drill)
        multi = self.post("p11/drills", {"word": "state", "mode": "confusable", "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(len(multi["options"]), 4)
        self.assertEqual(len(set(multi["options"])), 4)
        self.assertNotIn("answer_index", multi)

        wrong = self.post(f"p11/drills/{multi['drill_id']}/submit",
                          {"answer": "definitely-not-the-meaning", "now_ms": FIXED_NOW + 1000, "tz": "Asia/Shanghai"})["data"]
        self.assertFalse(wrong["correct"])
        self.assertIn(wrong["correct_answer"], multi["options"])
        self.assertTrue(wrong["add_to_review"])
        self.assertFalse(wrong["fsrs_modified"])
        self.assertTrue(wrong["evidence"])
        self.assertEqual(wrong["retry_result"]["attempts"], 1)
        self.assertFalse(wrong["retry_result"]["first_attempt_correct"])

        correct = self.post(f"p11/drills/{multi['drill_id']}/submit",
                            {"answer": wrong["correct_answer"], "now_ms": FIXED_NOW + 2000, "tz": "Asia/Shanghai"})["data"]
        self.assertTrue(correct["correct"])
        self.assertEqual(correct["retry_result"]["attempts"], 2)
        self.assertFalse(correct["retry_result"]["first_attempt_correct"])
        self.assertTrue(correct["retry_result"]["this_attempt_correct"])
        self.assertEqual(correct["add_to_review_note"].count("FSRS"), 1)

        recall = self.post("p11/drills", {"word": "spell", "mode": "recall", "now_ms": FIXED_NOW + 3000, "tz": "Asia/Shanghai"})["data"]
        ok = self.post(f"p11/drills/{recall['drill_id']}/submit", {"answer": "SPELL", "now_ms": FIXED_NOW + 4000, "tz": "Asia/Shanghai"})["data"]
        self.assertTrue(ok["correct"])
        self.assertEqual(ok["evidence"][0]["type"], "spelling")

        hist = self.get("p11/drills/history", limit=10)
        self.assertEqual(len(hist["items"]), 6)
        done_items = [i for i in hist["items"] if i.get("result")]
        self.assertEqual(len(done_items), 2)
        self.assertEqual(next(i for i in done_items if i["drill_id"] == multi["drill_id"])["result"]["attempt_no"], 2)

        # FSRS / review_log untouched by drills
        db = SessionLocal()
        try:
            after_logs = db.query(ReviewLogModel).filter(ReviewLogModel.user_id == self.user["id"]).count()
            prog = db.get(UserWordProgressModel, p_rep["id"])
            self.assertEqual(before_logs, after_logs)
            self.assertEqual((prog.lapses, prog.stability, prog.due_at, prog.reps, prog.mastery_level), snap)
        finally:
            db.close()
        # other account cannot submit someone else's drill
        res = self.client.post(API + f"p11/drills/{recall['drill_id']}/submit", headers=self.other_headers,
                               json={"answer": "spell"})
        self.assertEqual(res.status_code, 404)


class CoachTests(P11Case):
    def test_mock_validation_cache_idempotency_privacy_and_history(self):
        calls = []
        original = coach._model_call

        def spy(kind, facts, mode, timeout):
            calls.append(facts)
            return original(kind, facts, mode, timeout)

        coach._model_call = spy
        try:
            req = {"request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice", "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"}
            first = self.post("p11/coach/suggest", req)["data"]
            self.assertEqual(first["status"], "ok")
            self.assertEqual(first["source"], "mock")
            self.assertTrue(first["valid"] and first["stored"])
            self.assertTrue(first["validation"]["passed"])
            self.assertGreaterEqual(len(first["content"]["tips"]), 1)
            self.assertTrue(any("\u4e00" <= ch <= "\u9fff" for ch in first["content"]["summary"]))
            self.assertEqual(len(calls), 1)
            # only whitelisted de-identified facts are sent, never username or account id
            raw_facts = json.dumps(calls[0], ensure_ascii=False)
            self.assertTrue(set(calls[0]).issubset(coach.ALLOWED_FACT_KEYS))
            self.assertNotIn(self.user["id"], raw_facts)
            self.assertNotIn(self.user["username"], raw_facts)
            self.assertNotIn("password", raw_facts.lower())
            self.assertNotIn("token", raw_facts.lower())

            # same request_id -> reused, no second model call
            second = self.post("p11/coach/suggest", req)["data"]
            self.assertTrue(second["reused"] and second["cached"])
            self.assertEqual(second["content"], first["content"])
            self.assertEqual(len(calls), 1)

            # different request id, identical facts -> validated cache hit, no model call
            cached = self.post("p11/coach/suggest", {**req, "request_id": "req-" + uuid4().hex[:10]})["data"]
            self.assertEqual(cached["source"], "cache")
            self.assertTrue(cached["cached"])
            self.assertEqual(len(calls), 1)

            # word-specific kinds carry the target word and are validated
            self.push(self.headers, progress=[progress_item(1, "state", due_at=FIXED_NOW - 3600_000, reps=3, lapses=3)])
            explain = self.post("p11/coach/suggest", {
                "request_id": "req-" + uuid4().hex[:10], "kind": "error_explain", "word": "state",
                "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
            self.assertEqual(explain["status"], "ok")
            self.assertIn("state", explain["content"]["example"].lower())
            self.assertIn("反复遗忘", explain["content"]["summary"])
            exercise = self.post("p11/coach/suggest", {
                "request_id": "req-" + uuid4().hex[:10], "kind": "weak_exercise", "word": "state",
                "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
            self.assertEqual(exercise["content"]["exercise"]["answer"], "state")
            missing_word = self.client.post(API + "p11/coach/suggest", headers=self.headers,
                                            json={"request_id": "req-x1", "kind": "error_explain"})
            self.assertEqual(missing_word.status_code, 422)

            hist = self.get("p11/coach/history")
            self.assertEqual(len(hist["items"]), 4)
            self.assertNotIn(self.user["username"], json.dumps(hist, ensure_ascii=False))

            # another account cannot see or delete this history
            other = self.post("p11/coach/suggest", {
                "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice", "word": "state",
                "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"}, headers=self.other_headers)["data"]
            self.assertEqual(other["status"], "ok")
            deleted_other = self.client.delete(API + "p11/coach/history", headers=self.other_headers).json()["data"]
            self.assertEqual(deleted_other["deleted"], 1)
            self.assertEqual(len(self.get("p11/coach/history")["items"]), 4)
            self.assertEqual(len(self.get("p11/coach/history", headers=self.other_headers)["items"]), 0)

            # disable personalization -> suggestions refused gracefully; plan still generated
            self.put("p11/settings", {"personalization_enabled": False})
            disabled = self.post("p11/coach/suggest", {
                "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice",
                "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
            self.assertEqual(disabled["status"], "disabled")
            self.assertFalse(disabled["stored"])
            self.assertIsNone(disabled["content"])
            self.assertEqual(len(self.get("p11/coach/history")["items"]), 4)
            plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
            self.assertIn("tasks", plan)
            self.put("p11/settings", {"personalization_enabled": True})

            # delete own history
            deleted = self.client.delete(API + "p11/coach/history", headers=self.headers).json()["data"]
            self.assertEqual(deleted["deleted"], 4)
            self.assertEqual(self.get("p11/coach/history")["items"], [])
        finally:
            coach._model_call = original

    def test_bad_model_outputs_degrade_do_not_store_and_keep_local_learning(self):
        self.push(self.headers, progress=[progress_item(1, "state", due_at=FIXED_NOW - 3600_000, reps=3, lapses=3)])
        original = coach._model_call
        db = SessionLocal()
        try:
            cache_before = db.query(AIResponseCacheModel).count()
        finally:
            db.close()
        cases = [
            ("empty", lambda *a: ""),
            ("bad_json", lambda *a: "{not valid json"),
            ("missing_target", lambda *a: {"summary": "这个词的错因是拼写。", "tips": ["先背释义"], "example": "This sentence avoids the target entirely."}),
            ("wrong_answer", lambda *a: {"summary": "专项题：请写出单词。", "tips": ["看释义"], "example": "Use state in a sentence.",
                                          "exercise": {"question": "请写出单词", "answer": "other", "target_word": "state"}}),
            ("timeout", lambda *a: (_ for _ in ()).throw(TimeoutError("model_timeout"))),
            ("upstream", lambda *a: (_ for _ in ()).throw(RuntimeError("upstream 502"))),
        ]
        try:
            for label, fn in cases:
                coach._model_call = fn
                kind = "weak_exercise" if label == "wrong_answer" else "error_explain"
                data = self.post("p11/coach/suggest", {
                    "request_id": "req-" + uuid4().hex[:10], "kind": kind, "word": "state",
                    "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
                self.assertEqual(data["status"], "degraded", label)
                self.assertEqual(data["source"], "local_fallback", label)
                self.assertFalse(data["valid"], label)
                self.assertFalse(data["stored"], label)
                self.assertTrue(data["degraded"], label)
                self.assertTrue(data["degraded_reason"], label)
                self.assertIn("本地规则建议", data["content"]["summary"], label)
                self.assertTrue(data["message"])
        finally:
            coach._model_call = original
        db = SessionLocal()
        try:
            cache_after = db.query(AIResponseCacheModel).count()
        finally:
            db.close()
        self.assertEqual(cache_before, cache_after, "invalid outputs must never be cached as formal records")
        self.assertEqual(self.get("p11/coach/history")["items"], [])
        # local learning remains usable
        self.assertEqual(self.get("p11/plans/today", now_ms=FIXED_NOW, tz="Asia/Shanghai")["date"], "2027-01-15")
        self.post("p11/plans/generate", {"now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})
        self.assertTrue(self.get("p11/weak-items", now_ms=FIXED_NOW)["items"])

        # replay mode returns the stored historical response
        settings.p11_ai_mode = "replay"
        replay = self.post("p11/coach/suggest", {
            "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice", "word": "state",
            "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(replay["status"], "ok")
        self.assertEqual(replay["source"], "replay")
        self.assertTrue(replay["content"]["summary"].startswith("回放历史响应"))
        settings.p11_ai_mode = "real"
        real = self.post("p11/coach/suggest", {
            "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice", "word": "part",
            "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})["data"]
        self.assertEqual(real["status"], "degraded")

    def test_rate_limit_and_cancel(self):
        settings.p11_ai_mode = "mock"
        settings.p11_ai_rate_limit = 2
        for _ in range(2):
            self.post("p11/coach/suggest", {
                "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice",
                "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})
        res = self.client.post(API + "p11/coach/suggest", headers=self.headers, json={
            "request_id": "req-" + uuid4().hex[:10], "kind": "daily_advice",
            "now_ms": FIXED_NOW, "tz": "Asia/Shanghai"})
        self.assertEqual(res.status_code, 429)
        self.assertEqual(res.json()["code"], 42901)
        self.assertIn("今日计划", res.json()["message"])

        from app.services.p11 import store as p11store
        db = SessionLocal()
        try:
            p11store.put(db, self.user["id"], p11store.KIND_REQUEST, "req-running", {
                "request_id": "req-running", "kind": "daily_advice", "status": "running",
                "created_at": FIXED_NOW, "completed_at": 0})
            db.commit()
        finally:
            db.close()
        cancelled = self.post("p11/coach/requests/req-running/cancel")["data"]
        self.assertEqual(cancelled["status"], "cancelled")


class StatsTests(P11Case):
    def test_stats_windows_denominators_and_dedup(self):
        empty = self.get("p11/stats", days=7, now_ms=FIXED_NOW, tz="Asia/Shanghai")
        self.assertFalse(empty["metrics"]["plan_completion"]["sufficient"])
        self.assertIsNone(empty["metrics"]["plan_completion"]["value"])
        self.assertIn("数据不足", empty["metrics"]["plan_completion"]["note"])
        for days in (7, 30):
            doc = self.get("p11/stats", days=days, now_ms=FIXED_NOW, tz="Asia/Shanghai")
            self.assertEqual(doc["window"]["days"], days)
            for key, metric in doc["metrics"].items():
                for field in ("windows", "sources", "dedup", "definition", "sufficient"):
                    self.assertIn(field, metric, f"{key}.{field}")
            for key in ("plan_completion", "weak_trend", "due_backlog"):
                for field in ("numerator", "denominator"):
                    self.assertIn(field, doc["metrics"][key], f"{key}.{field}")
        res = self.client.get(API + "p11/stats", headers=self.headers, params={"days": 14})
        self.assertEqual(res.status_code, 422)

        due = progress_item(1, "state", due_at=FIXED_NOW - 9 * 86400_000, reps=2, lapses=1,
                            last_review_at=FIXED_NOW - 86400_000)
        self.push(self.headers, progress=[due],
                  logs=[review_item("s-pass", due["id"], 3, FIXED_NOW - 3600_000),
                        review_item("s-fail", due["id"], 1, FIXED_NOW - 1800_000),
                        review_item("s-void", due["id"], 2, FIXED_NOW - 1200_000, voided_at=FIXED_NOW - 600_000)])
        # offline retry / repeated push of the same request must not double count
        self.push(self.headers, progress=[due],
                  logs=[review_item("s-pass", due["id"], 3, FIXED_NOW - 3600_000)],
                  operation_id="offline-retry-1")

        self.put("p11/settings", {"budget": {"minutes": 15, "new_cap": 5, "review_cap": 10}})
        plan = self.post("p11/plans/generate", {"now_ms": FIXED_NOW - 3600_000, "tz": "Asia/Shanghai"})["data"]
        done = [t["task_id"] for t in plan["tasks"][:3]]
        for tid in done:
            self.post(f"p11/plans/{plan['date']}/tasks/{tid}/complete", {"done": True, "now_ms": FIXED_NOW - 1800_000})
        # un-complete then re-complete: must not duplicate the task count
        self.post(f"p11/plans/{plan['date']}/tasks/{done[0]}/complete", {"done": False, "now_ms": FIXED_NOW - 1500_000})
        self.post(f"p11/plans/{plan['date']}/tasks/{done[0]}/complete", {"done": True, "now_ms": FIXED_NOW - 1400_000})

        drill = self.post("p11/drills", {"word": "state", "mode": "recall", "now_ms": FIXED_NOW - 1000,
                                         "tz": "Asia/Shanghai"})["data"]
        self.post(f"p11/drills/{drill['drill_id']}/submit", {"answer": "wrong", "now_ms": FIXED_NOW - 500,
                                                             "tz": "Asia/Shanghai"})
        drill2 = self.post("p11/drills", {"word": "state", "mode": "recall", "now_ms": FIXED_NOW - 400,
                                          "tz": "Asia/Shanghai"})["data"]
        self.post(f"p11/drills/{drill2['drill_id']}/submit", {"answer": "state", "now_ms": FIXED_NOW - 300,
                                                              "tz": "Asia/Shanghai"})

        stats7 = self.get("p11/stats", days=7, now_ms=FIXED_NOW, tz="Asia/Shanghai")["metrics"]
        pc = stats7["plan_completion"]
        self.assertEqual(pc["denominator"], len(plan["tasks"]))
        self.assertEqual(pc["numerator"], 3)
        self.assertEqual(pc["value"], round(3 / len(plan["tasks"]) * 100.0, 1))
        self.assertTrue(pc["sufficient"])
        ra = stats7["review_activity"]
        self.assertEqual(ra["value"], 2)                      # voided excluded; duplicate push not counted
        self.assertEqual(ra["voided_excluded"], 1)
        self.assertEqual(ra["numerator"], 1)
        self.assertEqual(ra["practice_pass_rate"], 50.0)
        backlog = stats7["due_backlog"]
        self.assertEqual(backlog["value"], 1)
        self.assertEqual(backlog["overdue_7d"], 1)
        load = stats7["study_load"]
        self.assertEqual(load["planned_days"], 1)
        self.assertEqual(load["est_source"], "configurable_default_v1")
        trend = stats7["weak_trend"]["value"]
        self.assertEqual(trend["drills_submitted"], 2)
        self.assertEqual(trend["drill_first_correct"], 1)
        # state has a single failed rating and one lapse -> "unconfirmed", not yet a confirmed weak item
        self.assertEqual(trend["current_weak"], 0)
        self.assertEqual(trend["unconfirmed"], 1)
        stats30 = self.get("p11/stats", days=30, now_ms=FIXED_NOW, tz="Asia/Shanghai")["metrics"]
        self.assertEqual(stats30["review_activity"]["value"], 2)
        self.assertEqual(self.get("p11/stats", days=7, now_ms=FIXED_NOW, headers=self.other_headers)["metrics"]
                         ["plan_completion"]["sufficient"], False)
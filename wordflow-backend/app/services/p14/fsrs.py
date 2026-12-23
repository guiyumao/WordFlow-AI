"""Transparent FSRS-style scheduling variant used by P14 (no external model/network).

This is NOT the official 17-weight FSRS optimizer. It keeps the project's existing
state fields (stability/difficulty/due_at/reps/lapses) and documents a small fixed
parameter set so every interval can be recomputed by hand.
"""
from __future__ import annotations

import copy
import time

MODEL_ID = "p14-fsrs-variant-1"
RATINGS = {1: "again", 2: "hard", 3: "good", 4: "easy"}
PARAMS = {
    "factor": 19 / 81,
    "decay": -0.5,
    "initial_stability": {"1": 0.4, "2": 0.8, "3": 1.2, "4": 2.5},
    "initial_difficulty": {"1": 7.0, "2": 5.5, "3": 4.5, "4": 3.5},
    "forget_multiplier": 0.35,
    "min_stability": 0.2,
    "early_ratio": 0.5,
    "early_gain_multiplier": 0.5,
    "late_ratio": 1.0,
    "late_gain_multiplier": 1.1,
    "late_gain_cap": 0.5,
    "gain": {"2": 0.15, "3": 0.35, "4": 0.60},
    "difficulty_delta": {"1": 1.0, "2": -0.15, "3": 0.0, "4": -0.4},
    "due_after_again_hours": 12,
}
DAY_MS = 86_400_000
MODEL_NOTE = (
    "项目未发现官方 FSRS 调度器，仅有 fsrs_state/difficulty/stability/due_at 字段；"
    "P14 采用固定参数的 p14-fsrs-variant-1 用于可解释模拟与预测，不等同于官方 FSRS-5/6 权重产物。"
)


class SchedulerError(ValueError):
    pass


def retrievability(stability: float, elapsed_days: float) -> float | None:
    """Power forgetting curve R=(1+FACTOR*t/S)^DECAY. None if no stability."""
    try:
        s = float(stability)
        t = max(0.0, float(elapsed_days))
    except Exception:
        return None
    if s <= 0:
        return None
    return max(0.0, min(1.0, (1.0 + PARAMS["factor"] * t / s) ** PARAMS["decay"]))


def predict(state: dict | None, at_ms: int | None = None) -> dict:
    if not state or state.get("stability") in (None, 0) or not state.get("last_review_at"):
        return {"model": MODEL_ID, "retrievability": None, "sufficient": False,
                "reason": "尚无稳定度/上次复习时间，无法预测可提取性；不能用练习正确率替代。"}
    at = int(at_ms if at_ms is not None else time.time() * 1000)
    elapsed_days = max(0.0, (at - int(state["last_review_at"])) / DAY_MS)
    r = retrievability(float(state["stability"]), elapsed_days)
    return {"model": MODEL_ID, "retrievability": None if r is None else round(r, 4),
            "sufficient": r is not None, "elapsed_days": round(elapsed_days, 3),
            "stability": round(float(state["stability"]), 4),
            "assumptions": "固定参数变体，未做参数优化；仅用于解释复习间隔，不等于考试成绩。"}


def schedule(state: dict | None, rating: int, now_ms: int | None = None) -> dict:
    if rating not in RATINGS:
        raise SchedulerError("rating 必须为 1=again, 2=hard, 3=good, 4=easy。")
    now = int(now_ms if now_ms is not None else time.time() * 1000)
    before = copy.deepcopy(state) if state else None
    if state and state.get("last_review_at"):
        elapsed_days = max(0.0, (now - int(state["last_review_at"])) / DAY_MS)
        r_before = retrievability(float(state.get("stability") or 0), elapsed_days)
    else:
        elapsed_days, r_before = 0.0, None
    if not state or not state.get("stability"):
        stability = PARAMS["initial_stability"][str(rating)]
        difficulty = PARAMS["initial_difficulty"][str(rating)]
        reps = int((state or {}).get("reps") or 0) + 1
        lapses = int((state or {}).get("lapses") or 0) + (1 if rating == 1 else 0)
        phase = "new"
        interval_days = PARAMS["due_after_again_hours"] / 24 if rating == 1 else stability
    else:
        s = float(state["stability"])
        d = float(state.get("difficulty") or 5.0)
        reps = int(state.get("reps") or 0) + 1
        lapses = int(state.get("lapses") or 0)
        if rating == 1:
            stability = max(PARAMS["min_stability"], s * PARAMS["forget_multiplier"])
            lapses += 1
            interval_days = PARAMS["due_after_again_hours"] / 24
            phase = "forgotten"
        else:
            gain = PARAMS["gain"][str(rating)]
            if elapsed_days < s * PARAMS["early_ratio"]:
                gain *= PARAMS["early_gain_multiplier"]
                phase = "early"
            elif elapsed_days > s * PARAMS["late_ratio"]:
                gain *= PARAMS["late_gain_multiplier"] + min(PARAMS["late_gain_cap"], elapsed_days / max(s * 4, 0.01))
                phase = "late"
            else:
                phase = "on_time"
            stability = max(PARAMS["min_stability"], s * (1.0 + gain))
            interval_days = stability
        difficulty = max(1.0, min(10.0, d + PARAMS["difficulty_delta"][str(rating)]))
    due_at = now + int(round(interval_days * DAY_MS))
    after = {"stability": round(stability, 4), "difficulty": round(difficulty, 4), "reps": reps,
             "lapses": lapses, "last_review_at": now, "due_at": due_at,
             "last_rating": rating, "state": "review"}
    return {"model": MODEL_ID, "params": {k: PARAMS[k] for k in
            ("factor", "decay", "initial_stability", "initial_difficulty", "forget_multiplier",
             "early_ratio", "early_gain_multiplier", "late_ratio", "late_gain_multiplier", "late_gain_cap",
             "gain", "difficulty_delta", "due_after_again_hours")},
            "rating_name": RATINGS[rating], "phase": phase, "elapsed_days": round(elapsed_days, 3),
            "retrievability_before": r_before, "state_before": before, "state_after": after,
            "interval_days": round(interval_days, 4), "reviewed_at": now, "note": MODEL_NOTE}


def post_review_retrievability(after: dict, at_ms: int) -> dict:
    """Early/late review sanity helper: R immediately after review is 1.0."""
    return predict(after, at_ms)
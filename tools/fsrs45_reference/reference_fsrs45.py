"""Independent FSRS-4.5 reference implementation + golden-vector generator.

Purpose
-------
``py-fsrs`` cannot be installed in this offline environment, so this module is a
*second, independent* transcription of the published FSRS-4.5 formulas. It is used to
produce expected values for the Android JVM differential test
``FsrsDifferentialTest``.

It validates:
  * the formula transcription in ``Fsrs45Core`` (typos, swapped weights, wrong exponent),
  * the state wiring (which stability formula runs after which grade),
  * interval projection and clamping.

It does NOT prove numeric parity with py-fsrs itself; that upstream comparison stays
BLOCKED until the package can be downloaded. This limitation is recorded in
``docs/vnext/06_fsrs_compatibility_report.md``.

Formulas (FSRS-4.5, 17 weights w0..w16, decay -0.5, factor 19/81):
    D0(G)  = w4 - (e^(w5*(G-1)) - 1)                     clamped to [1, 10]
    D'     = w7*D0(4) + (1-w7)*(D - w6*(G-3))             clamped to [1, 10]
    R(t,S) = (1 + 19/81 * t / S) ^ -0.5
    S'_rec = S * (1 + e^w8 * (11-D) * S^-w9 * (e^((1-R)*w10) - 1)
                  * (w15 if G==2 else 1) * (w16 if G==4 else 1))
    S'_fail= min(S, w11 * D^-w12 * ((S+1)^w13 - 1) * e^(w14*(1-R)))
    I(S)   = round(S / (19/81) * (0.9^(-2) - 1))          clamped to [1, 36500]
"""

from __future__ import annotations

import json
import math
import random
from pathlib import Path

W = [
    0.4072, 1.1829, 3.1262, 15.4722,
    7.2102, 0.5316, 1.0651, 0.0234,
    1.6160, 0.1544, 1.0824, 1.9813,
    0.0953, 0.2975, 2.2042, 0.2407,
    2.9466,
]

DECAY = -0.5
FACTOR = 19.0 / 81.0
REQUEST_RETENTION = 0.90
MAX_INTERVAL = 36500
MIN_STABILITY = 0.1

ALGORITHM_VERSION = "fsrs-4.5.wordflow.1"


def clamp_difficulty(d: float) -> float:
    return max(1.0, min(10.0, d))


def initial_difficulty(grade: int) -> float:
    return clamp_difficulty(W[4] - (math.exp(W[5] * (grade - 1)) - 1.0))


def initial_stability(grade: int) -> float:
    return max(MIN_STABILITY, W[grade - 1])


def next_difficulty(difficulty: float, grade: int) -> float:
    raw = difficulty - W[6] * (grade - 3)
    return clamp_difficulty(W[7] * initial_difficulty(4) + (1.0 - W[7]) * raw)


def retrievability(stability: float, elapsed_days: float) -> float:
    s = max(MIN_STABILITY, stability)
    t = max(0.0, elapsed_days)
    return (1.0 + FACTOR * t / s) ** DECAY


def next_recall_stability(difficulty: float, stability: float, r: float, grade: int) -> float:
    s = max(MIN_STABILITY, stability)
    hard_penalty = W[15] if grade == 2 else 1.0
    easy_bonus = W[16] if grade == 4 else 1.0
    return s * (
        1.0
        + math.exp(W[8])
        * (11.0 - difficulty)
        * s ** (-W[9])
        * (math.exp((1.0 - r) * W[10]) - 1.0)
        * hard_penalty
        * easy_bonus
    )


def next_forget_stability(difficulty: float, stability: float, r: float) -> float:
    s = max(MIN_STABILITY, stability)
    forget = (
        W[11]
        * max(1.0, difficulty) ** (-W[12])
        * ((s + 1.0) ** W[13] - 1.0)
        * math.exp(W[14] * (1.0 - r))
    )
    return min(s, max(MIN_STABILITY, forget))


def next_interval_days(stability: float, request_retention: float = REQUEST_RETENTION) -> int:
    s = max(MIN_STABILITY, stability)
    interval = (s / FACTOR) * (request_retention ** (1.0 / DECAY) - 1.0)
    return max(1, min(MAX_INTERVAL, int(round(interval))))


def simulate(seed: int, steps: int = 6) -> dict:
    """Simulate one review sequence, starting from a first exposure (grade on a new card)."""
    rnd = random.Random(seed)
    first_grade = rnd.randint(1, 4)
    difficulty = initial_difficulty(first_grade)
    stability = initial_stability(first_grade)
    out = []
    elapsed = 0.0
    for index in range(steps):
        if index == 0:
            grade = first_grade
        else:
            # Mix of on-time, early, same-day and heavily overdue reviews.
            bucket = rnd.random()
            if bucket < 0.15:
                elapsed = 0.0
            elif bucket < 0.45:
                elapsed = rnd.uniform(0.1, 1.0) * next_interval_days(stability)
            elif bucket < 0.80:
                elapsed = rnd.uniform(0.8, 1.2) * next_interval_days(stability)
            else:
                elapsed = rnd.uniform(1.2, 3.0) * next_interval_days(stability)
            grade = rnd.randint(1, 4)

        r = retrievability(stability, elapsed)
        d_before, s_before = difficulty, stability
        if index > 0:
            difficulty = next_difficulty(difficulty, grade)
            if grade == 1:
                stability = next_forget_stability(d_before, s_before, r)
            else:
                stability = next_recall_stability(d_before, s_before, r, grade)
            stability = max(MIN_STABILITY, stability)

        interval = next_interval_days(stability)
        out.append([
            grade,
            round(elapsed, 12),
            round(d_before, 12),
            round(s_before, 12),
            round(r, 12),
            round(difficulty, 12),
            round(stability, 12),
            interval,
        ])
    return {"seed": seed, "steps": out}


def build(sequences: int = 1000, steps: int = 6) -> dict:
    return {
        "algorithm_version": ALGORITHM_VERSION,
        "upstream": "FSRS-4.5 (py-fsrs 4.5 / ts-fsrs 4.x, w0..w16 default weights)",
        "generator": "tools/fsrs45_reference/reference_fsrs45.py",
        "request_retention": REQUEST_RETENTION,
        "max_interval_days": MAX_INTERVAL,
        "sequence_count": sequences,
        "steps_per_sequence": steps,
        "field_order": [
            "grade", "elapsed_days", "difficulty_before", "stability_before",
            "retrievability", "difficulty_after", "stability_after", "interval_days",
        ],
        "sequences": [simulate(seed, steps) for seed in range(1, sequences + 1)],
    }


if __name__ == "__main__":
    target = Path(__file__).resolve().parents[2] / "app" / "src" / "test" / "resources" / "fsrs45_vectors.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    payload = build()
    with target.open("w", encoding="utf-8") as handle:
        json.dump(payload, handle, separators=(",", ":"))
    total = sum(len(s["steps"]) for s in payload["sequences"])
    print(f"wrote {target} sequences={payload['sequence_count']} steps={total} bytes={target.stat().st_size}")

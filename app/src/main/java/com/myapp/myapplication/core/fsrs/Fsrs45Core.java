package com.myapp.myapplication.core.fsrs;

/**
 * FSRS-4.5-style core math with the project's calibrated 17-weight vector.
 *
 * <p>This class is the single place that owns the published FSRS-4.5 formulas and the
 * inherited project parameters. It contains no Android or Room dependency so it can be
 * differentially tested on the JVM against an independent implementation.</p>
 *
 * <p>Upstream reference: open-spaced-repetition published FSRS-4.5 formulas.
 * The weights below are NOT the upstream default vector; they are the previously
 * calibrated WordFlow vector retained for existing learner data and verified against
 * docs/acceptance/evidence/WF-20261208-global/data/fsrs45-independent-vectors.json.
 * Therefore this implementation is a WordFlow FSRS variant, not an upstream-default
 * numerical drop-in.</p>
 *
 * <p>Versioning: {@link #ALGORITHM_VERSION} is persisted with every review log entry so a
 * historical review can be traced back to the scheduling maths that produced it.</p>
 */
public final class Fsrs45Core {

    /**
     * Algorithm identity persisted per review log row.
     * Bump the suffix when the parameter vector or any formula changes.
     */
    public static final String ALGORITHM_VERSION = "fsrs-4.5.wordflow.1";

    /** Human readable upstream reference recorded in audit reports. */
    public static final String UPSTREAM_REFERENCE =
            "open-spaced-repetition FSRS-4.5 (py-fsrs 4.5 / ts-fsrs 4.x, 17 weights w0..w16)";

    /**
     * WordFlow-calibrated 17-weight vector retained from the previous scheduler.
     * Index 0..16 correspond to w0..w16. This is not the upstream default vector;
     * changing it invalidates stored difficulty/stability semantics and requires a
     * reviewed migration plus regenerated independent vectors.
     */
    public static final double[] DEFAULT_PARAMS = {
            0.4072, 1.1829, 3.1262, 15.4722, // w0..w3: initial stability for Again/Hard/Good/Easy
            7.2102, 0.5316, 1.0651, 0.0234,  // w4..w7: initial difficulty + difficulty update
            1.6160, 0.1544, 1.0824, 1.9813,  // w8..w11: recall stability and forgetting curve
            0.0953, 0.2975, 2.2042, 0.2407,  // w12..w15: forget stability, hard penalty
            2.9466                           // w16: easy bonus
    };

    /** Desired retention used for interval projection (upstream default). */
    public static final double REQUEST_RETENTION = 0.90;

    /** FSRS-4.5 forgetting curve decay. */
    public static final double DECAY = -0.5;

    /** FSRS-4.5 interval factor: (0.9^(1/DECAY) - 1) = 19/81. */
    public static final double FACTOR = 19.0 / 81.0;

    /** Upstream maximum interval in days (100 years). */
    public static final int MAX_INTERVAL_DAYS = 36500;

    public static final double MIN_STABILITY = 0.1;
    public static final double MIN_DIFFICULTY = 1.0;
    public static final double MAX_DIFFICULTY = 10.0;

    private Fsrs45Core() {
    }

    /** 1=Again, 2=Hard, 3=Good, 4=Easy (upstream grade numbering). */
    public static double initialDifficulty(int grade) {
        return clampDifficulty(DEFAULT_PARAMS[4] - Math.expm1(DEFAULT_PARAMS[5] * (grade - 1)));
    }

    public static double initialStability(int grade) {
        return Math.max(MIN_STABILITY, DEFAULT_PARAMS[grade - 1]);
    }

    /**
     * D' = w7 * D0(Easy) + (1 - w7) * (D - w6 * (grade - 3)), then mean-reverted toward
     * D0(Easy) and clamped to [1, 10].
     */
    public static double nextDifficulty(double difficulty, int grade) {
        double delta = -DEFAULT_PARAMS[6] * (grade - 3);
        double raw = difficulty + delta;
        double meanReverted = DEFAULT_PARAMS[7] * initialDifficulty(4)
                + (1.0 - DEFAULT_PARAMS[7]) * raw;
        return clampDifficulty(meanReverted);
    }

    /** R(t, S) = (1 + FACTOR * t / S) ^ DECAY. */
    public static double retrievability(double stability, double elapsedDays) {
        double s = Math.max(MIN_STABILITY, stability);
        double t = Math.max(0.0, elapsedDays);
        return Math.pow(1.0 + FACTOR * t / s, DECAY);
    }

    /** Successful review stability growth (grade 2..4). */
    public static double nextRecallStability(double difficulty, double stability, double retrievability,
                                             int grade) {
        double hardPenalty = (grade == 2) ? DEFAULT_PARAMS[15] : 1.0;
        double easyBonus = (grade == 4) ? DEFAULT_PARAMS[16] : 1.0;
        double s = Math.max(MIN_STABILITY, stability);
        return s * (1.0 + Math.exp(DEFAULT_PARAMS[8])
                * (11.0 - difficulty)
                * Math.pow(s, -DEFAULT_PARAMS[9])
                * (Math.exp((1.0 - retrievability) * DEFAULT_PARAMS[10]) - 1.0)
                * hardPenalty
                * easyBonus);
    }

    /** Lapse stability after a failed review (grade 1). Capped by the previous stability. */
    public static double nextForgetStability(double difficulty, double stability, double retrievability) {
        double s = Math.max(MIN_STABILITY, stability);
        double forget = DEFAULT_PARAMS[11]
                * Math.pow(Math.max(MIN_DIFFICULTY, difficulty), -DEFAULT_PARAMS[12])
                * (Math.pow(s + 1.0, DEFAULT_PARAMS[13]) - 1.0)
                * Math.exp(DEFAULT_PARAMS[14] * (1.0 - retrievability));
        return Math.min(s, Math.max(MIN_STABILITY, forget));
    }

    /** I(S) = round(S / FACTOR * (r^(1/DECAY) - 1)), clamped to [1, MAX_INTERVAL_DAYS]. */
    public static long nextIntervalDays(double stability, double requestRetention) {
        double s = Math.max(MIN_STABILITY, stability);
        double interval = (s / FACTOR) * (Math.pow(requestRetention, 1.0 / DECAY) - 1.0);
        long days = Math.round(interval);
        return Math.max(1L, Math.min(MAX_INTERVAL_DAYS, days));
    }

    public static long nextIntervalDays(double stability) {
        return nextIntervalDays(stability, REQUEST_RETENTION);
    }

    public static double clampDifficulty(double difficulty) {
        return Math.max(MIN_DIFFICULTY, Math.min(MAX_DIFFICULTY, difficulty));
    }
}

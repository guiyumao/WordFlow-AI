package com.myapp.myapplication.core.fsrs;

import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;

import java.util.concurrent.TimeUnit;

/**
 * WordFlow scheduling layer on top of the upstream-compatible {@link Fsrs45Core}.
 *
 * <p>Two layers are intentionally separated:</p>
 * <ul>
 *     <li><b>Standard FSRS-4.5 core</b> — difficulty, stability, retrievability and interval
 *     formulas. Differentially tested against an independent implementation.</li>
 *     <li><b>WordFlow product layer</b> — learning / relearning short steps (1 min, 5 min,
 *     10 min), graduation on Good/Easy and the "Easy multiplies stability" nudge. These are
 *     product decisions, not part of upstream FSRS, and are verified by a dedicated test.</li>
 * </ul>
 */
public class FsrsScheduler {

    /** Persisted with every review log row so history stays traceable across algorithm upgrades. */
    public static final String ALGORITHM_VERSION = Fsrs45Core.ALGORITHM_VERSION;

    public static final long LEARNING_STEP_MS = TimeUnit.MINUTES.toMillis(1);
    public static final long RELEARNING_STEP_MS = TimeUnit.MINUTES.toMillis(5);
    public static final long HARD_STEP_MS = TimeUnit.MINUTES.toMillis(5);
    public static final long HARD_REVIEW_STEP_MS = TimeUnit.MINUTES.toMillis(10);
    public static final double EASY_GRADUATION_MULTIPLIER = 1.5;

    public enum Rating {
        AGAIN(1),
        HARD(2),
        GOOD(3),
        EASY(4);

        public final int value;

        Rating(int value) {
            this.value = value;
        }

        public static Rating fromInt(int val) {
            for (Rating r : values()) {
                if (r.value == val) return r;
            }
            throw new IllegalArgumentException("Invalid FSRS rating: " + val);
        }
    }

    public static class SchedulingResult {
        public final int nextState;
        public final double nextDifficulty;
        public final double nextStability;
        public final int nextReps;
        public final int nextLapses;
        public final double elapsedDays;
        public final double scheduledDays;
        public final long nextDueAt;

        public SchedulingResult(int nextState, double nextDifficulty, double nextStability,
                                int nextReps, int nextLapses, double elapsedDays,
                                double scheduledDays, long nextDueAt) {
            this.nextState = nextState;
            this.nextDifficulty = nextDifficulty;
            this.nextStability = nextStability;
            this.nextReps = nextReps;
            this.nextLapses = nextLapses;
            this.elapsedDays = elapsedDays;
            this.scheduledDays = scheduledDays;
            this.nextDueAt = nextDueAt;
        }
    }

    public String algorithmVersion() {
        return ALGORITHM_VERSION;
    }

    public SchedulingResult schedule(UserWordProgressEntity card, Rating rating, long nowMs) {
        int state = card.fsrsState;
        double d = card.difficulty;
        double s = card.stability;
        int reps = card.reps;
        int lapses = card.lapses;

        double elapsedDays = card.lastReviewAt > 0
                ? Math.max(0.0, (nowMs - card.lastReviewAt) / (double) TimeUnit.DAYS.toMillis(1))
                : 0.0;

        if (state == UserWordProgressEntity.STATE_NEW) {
            double initD = Fsrs45Core.initialDifficulty(rating.value);
            double initS = Fsrs45Core.initialStability(rating.value);
            if (rating == Rating.AGAIN) {
                long due = nowMs + LEARNING_STEP_MS;
                return new SchedulingResult(UserWordProgressEntity.STATE_LEARNING, initD, initS, 1, lapses + 1, 0.0, 1.0 / 1440, due);
            } else if (rating == Rating.HARD) {
                long due = nowMs + HARD_STEP_MS;
                return new SchedulingResult(UserWordProgressEntity.STATE_LEARNING, initD, initS, 1, lapses, 0.0, 5.0 / 1440, due);
            } else {
                long intervalDays = Fsrs45Core.nextIntervalDays(initS);
                long due = nowMs + Math.round(intervalDays * (double) TimeUnit.DAYS.toMillis(1));
                return new SchedulingResult(UserWordProgressEntity.STATE_REVIEW, initD, initS, 1, lapses, 0.0, intervalDays, due);
            }
        }

        // Learning / Relearning -> graduate on Good/Easy, short step on Again/Hard
        if (state == UserWordProgressEntity.STATE_LEARNING || state == UserWordProgressEntity.STATE_RELEARNING) {
            double nextD = Fsrs45Core.nextDifficulty(d, rating.value);
            double nextS = Math.max(Fsrs45Core.MIN_STABILITY, s);
            if (rating == Rating.AGAIN) {
                long due = nowMs + LEARNING_STEP_MS;
                return new SchedulingResult(state, nextD, nextS, reps + 1, lapses + 1, elapsedDays, 1.0 / 1440, due);
            } else if (rating == Rating.HARD) {
                long due = nowMs + HARD_REVIEW_STEP_MS;
                return new SchedulingResult(state, nextD, nextS, reps + 1, lapses, elapsedDays, 10.0 / 1440, due);
            } else {
                double mult = (rating == Rating.EASY) ? EASY_GRADUATION_MULTIPLIER : 1.0;
                double graduatedS = nextS * mult;
                long intervalDays = Math.max(1L, Fsrs45Core.nextIntervalDays(graduatedS));
                long due = nowMs + Math.round(intervalDays * (double) TimeUnit.DAYS.toMillis(1));
                return new SchedulingResult(UserWordProgressEntity.STATE_REVIEW, nextD, graduatedS, reps + 1, lapses, elapsedDays, intervalDays, due);
            }
        }

        // Review state — standard FSRS-4.5 formulas
        double retrievability = Fsrs45Core.retrievability(s, elapsedDays);
        double nextD = Fsrs45Core.nextDifficulty(d, rating.value);

        if (rating == Rating.AGAIN) {
            double forgetS = Fsrs45Core.nextForgetStability(d, s, retrievability);
            long due = nowMs + RELEARNING_STEP_MS;
            return new SchedulingResult(UserWordProgressEntity.STATE_RELEARNING, nextD, forgetS, reps + 1, lapses + 1, elapsedDays, 5.0 / 1440, due);
        }

        double recallS = Fsrs45Core.nextRecallStability(d, s, retrievability, rating.value);
        long intervalDays = Fsrs45Core.nextIntervalDays(recallS);
        long due = nowMs + Math.round(intervalDays * (double) TimeUnit.DAYS.toMillis(1));
        return new SchedulingResult(UserWordProgressEntity.STATE_REVIEW, nextD, recallS, reps + 1, lapses, elapsedDays, intervalDays, due);
    }

    public String previewIntervalLabel(UserWordProgressEntity card, Rating rating, long nowMs) {
        SchedulingResult res = schedule(card, rating, nowMs);
        long diffMs = Math.max(0L, res.nextDueAt - nowMs);
        long mins = TimeUnit.MILLISECONDS.toMinutes(diffMs);
        if (mins < 60) {
            return Math.max(1, mins) + "分钟";
        }
        long hours = TimeUnit.MILLISECONDS.toHours(diffMs);
        if (hours < 24) {
            return hours + "小时";
        }
        long days = Math.max(1, Math.round(res.scheduledDays));
        return days + "天";
    }
}

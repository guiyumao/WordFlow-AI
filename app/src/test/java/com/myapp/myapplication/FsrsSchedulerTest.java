package com.myapp.myapplication;

import org.junit.Test;

import com.myapp.myapplication.core.fsrs.FsrsScheduler;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class FsrsSchedulerTest {

    private UserWordProgressEntity newCard() {
        long now = 1_700_000_000_000L;
        return new UserWordProgressEntity(
                "card-1", 1L, "CET4",
                false, false, 0,
                UserWordProgressEntity.STATE_NEW,
                5.0, 0.0, 0, 0,
                0L, now, 1, now
        );
    }

    @Test
    public void newCard_goodRating_graduatesToReview() {
        FsrsScheduler scheduler = new FsrsScheduler();
        long now = 1_700_000_000_000L;
        UserWordProgressEntity card = newCard();

        FsrsScheduler.SchedulingResult res = scheduler.schedule(card, FsrsScheduler.Rating.GOOD, now);
        assertEquals(UserWordProgressEntity.STATE_REVIEW, res.nextState);
        assertTrue(res.scheduledDays >= 1.0);
        assertTrue(res.nextDueAt > now);
        assertEquals(1, res.nextReps);
        assertEquals(0, res.nextLapses);
    }

    @Test
    public void newCard_againRating_entersLearningAndIncrementsLapses() {
        FsrsScheduler scheduler = new FsrsScheduler();
        long now = 1_700_000_000_000L;
        UserWordProgressEntity card = newCard();

        FsrsScheduler.SchedulingResult res = scheduler.schedule(card, FsrsScheduler.Rating.AGAIN, now);
        assertEquals(UserWordProgressEntity.STATE_LEARNING, res.nextState);
        assertEquals(1, res.nextLapses);
        assertTrue(res.nextDueAt > now);
    }

    @Test
    public void reviewCard_againRating_entersRelearning() {
        FsrsScheduler scheduler = new FsrsScheduler();
        long lastReview = 1_700_000_000_000L;
        long now = lastReview + TimeUnit.DAYS.toMillis(5);
        UserWordProgressEntity card = newCard();
        card.fsrsState = UserWordProgressEntity.STATE_REVIEW;
        card.stability = 5.0;
        card.difficulty = 5.0;
        card.reps = 2;
        card.lastReviewAt = lastReview;

        FsrsScheduler.SchedulingResult res = scheduler.schedule(card, FsrsScheduler.Rating.AGAIN, now);
        assertEquals(UserWordProgressEntity.STATE_RELEARNING, res.nextState);
        assertEquals(1, res.nextLapses);
        assertTrue(res.nextStability <= card.stability);
    }

    @Test
    public void reviewCard_easyIncreasesStabilityMoreThanGood() {
        FsrsScheduler scheduler = new FsrsScheduler();
        long lastReview = 1_700_000_000_000L;
        long now = lastReview + TimeUnit.DAYS.toMillis(5);
        UserWordProgressEntity card = newCard();
        card.fsrsState = UserWordProgressEntity.STATE_REVIEW;
        card.stability = 5.0;
        card.difficulty = 5.0;
        card.reps = 2;
        card.lastReviewAt = lastReview;

        FsrsScheduler.SchedulingResult goodRes = scheduler.schedule(card, FsrsScheduler.Rating.GOOD, now);
        FsrsScheduler.SchedulingResult easyRes = scheduler.schedule(card, FsrsScheduler.Rating.EASY, now);

        assertTrue(easyRes.nextStability > goodRes.nextStability);
        assertTrue(easyRes.scheduledDays >= goodRes.scheduledDays);
    }

    @Test
    public void firstHardSchedulesFiveMinutesAndUsesWordFlowDifficulty() {
        long now = 1_700_000_000_000L;
        var result = new FsrsScheduler().schedule(newCard(), FsrsScheduler.Rating.HARD, now);
        assertEquals(UserWordProgressEntity.STATE_LEARNING, result.nextState);
        assertEquals(6.508547223894037, result.nextDifficulty, 1e-9);
        assertEquals(TimeUnit.MINUTES.toMillis(5), result.nextDueAt - now);
        assertEquals(5.0 / 1440, result.scheduledDays, 1e-12);
    }

    @Test
    public void allRatingsMatchIndependentWordFlowDifficultyVectors() {
        var scheduler = new FsrsScheduler();
        var grades = FsrsScheduler.Rating.values();
        double[] initial = {7.2102, 6.508547223894037, 5.314577829570867, 3.28285649513529};
        double[] subsequent = {7.040172161986166, 5.999995501986166, 4.9598188419861655, 3.9196421819861658};
        long now = 1_700_000_000_000L;
        for (int i = 0; i < grades.length; i++) {
            var card = newCard();
            assertEquals(initial[i], scheduler.schedule(card, grades[i], now).nextDifficulty, 1e-10);
            card.fsrsState = UserWordProgressEntity.STATE_REVIEW;
            card.difficulty = 5.0;
            card.stability = 5.0;
            card.lastReviewAt = now - TimeUnit.DAYS.toMillis(5);
            assertEquals(subsequent[i], scheduler.schedule(card, grades[i], now).nextDifficulty, 1e-10);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidRatingIsRejectedInsteadOfBecomingGood() {
        FsrsScheduler.Rating.fromInt(0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void outOfRangeRatingIsRejectedInsteadOfBecomingGood() {
        FsrsScheduler.Rating.fromInt(5);
    }

    @Test
    public void overdueSuccessfulReviewUsesActualElapsedDays() {
        UserWordProgressEntity card = newCard();
        card.fsrsState = UserWordProgressEntity.STATE_REVIEW;
        card.difficulty = 5;
        card.stability = 5;
        card.lastReviewAt = 1_700_000_000_000L;
        var scheduler = new FsrsScheduler();
        var onTime = scheduler.schedule(card, FsrsScheduler.Rating.GOOD,
                card.lastReviewAt + TimeUnit.DAYS.toMillis(5));
        var late = scheduler.schedule(card, FsrsScheduler.Rating.GOOD,
                card.lastReviewAt + TimeUnit.HOURS.toMillis(8 * 24 + 12));
        assertEquals(8.5, late.elapsedDays, 1e-9);
        assertTrue(late.nextStability > onTime.nextStability);
    }
}

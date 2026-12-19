package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.checkin.StreakCalculator;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for the date arithmetic that drives streaks. These cover month/year boundaries and
 * skipped days without touching Android or Room.
 */
public class StreakCalculatorTest {

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    @Test
    public void countsAcrossMonthBoundary() {
        List<LocalDate> dates = Arrays.asList(d("2026-01-30"), d("2026-01-31"),
                d("2026-02-01"), d("2026-02-02"));
        assertEquals(4, StreakCalculator.currentStreak(dates, d("2026-02-02")));
        assertEquals(4, StreakCalculator.longestStreak(dates));
    }

    @Test
    public void countsAcrossYearBoundary() {
        List<LocalDate> dates = Arrays.asList(d("2026-12-30"), d("2026-12-31"), d("2027-01-01"));
        assertEquals(3, StreakCalculator.currentStreak(dates, d("2027-01-01")));
        assertEquals(3, StreakCalculator.longestStreak(dates));
    }

    @Test
    public void yesterdayKeepsStreakAliveUntilDayEnds() {
        List<LocalDate> dates = Arrays.asList(d("2026-03-01"), d("2026-03-02"));
        assertEquals(2, StreakCalculator.currentStreak(dates, d("2026-03-03")));
    }

    @Test
    public void missedDayResetsCurrentStreakButKeepsHistory() {
        List<LocalDate> dates = Arrays.asList(d("2026-03-01"), d("2026-03-02"),
                d("2026-03-04"), d("2026-03-05"));
        assertEquals(2, StreakCalculator.currentStreak(dates, d("2026-03-05")));
        assertEquals(2, StreakCalculator.longestStreak(dates));
        assertEquals(0, StreakCalculator.currentStreak(dates, d("2026-03-07")));
    }

    @Test
    public void duplicatedDatesDoNotInflateStreak() {
        List<LocalDate> dates = Arrays.asList(d("2026-04-01"), d("2026-04-01"), d("2026-04-02"));
        assertEquals(2, StreakCalculator.currentStreak(dates, d("2026-04-02")));
        assertEquals(2, StreakCalculator.longestStreak(dates));
    }

    @Test
    public void emptyHistoryIsZero() {
        assertEquals(0, StreakCalculator.currentStreak(Collections.emptyList(), d("2026-04-02")));
        assertEquals(0, StreakCalculator.longestStreak(Collections.emptyList()));
    }

    @Test
    public void futureDatesAreNeverCheckInTargets() {
        assertTrue(StreakCalculator.isFuture(d("2026-12-08"), d("2026-12-07")));
        assertFalse(StreakCalculator.isFuture(d("2026-12-07"), d("2026-12-07")));
    }
}

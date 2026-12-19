package com.myapp.myapplication.core.checkin;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure streak arithmetic. Kept free of Android and Room so it can be unit-tested for
 * month/year boundaries and gap handling.
 */
public final class StreakCalculator {

    private StreakCalculator() {
    }

    /**
     * Current consecutive run. A day still counts as "alive" when yesterday was checked in but
     * today has not been checked yet; missing a whole day breaks the run.
     */
    public static int currentStreak(Collection<LocalDate> dates, LocalDate today) {
        Set<LocalDate> set = new HashSet<>(dates);
        LocalDate cursor = set.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (set.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    /** Longest run ever recorded, independent of today. */
    public static int longestStreak(Collection<LocalDate> dates) {
        if (dates.isEmpty()) return 0;
        Set<LocalDate> set = new HashSet<>(dates);
        int longest = 0;
        for (LocalDate date : set) {
            if (set.contains(date.minusDays(1))) continue;
            int run = 0;
            LocalDate cursor = date;
            while (set.contains(cursor)) {
                run++;
                cursor = cursor.plusDays(1);
            }
            longest = Math.max(longest, run);
        }
        return longest;
    }

    /** True when the date is in the future and must never be checked in. */
    public static boolean isFuture(LocalDate date, LocalDate today) {
        return date.isAfter(today);
    }
}

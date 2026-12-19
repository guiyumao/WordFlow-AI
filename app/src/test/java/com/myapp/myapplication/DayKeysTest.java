package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.time.DayKeys;

import org.junit.Test;

import java.time.LocalDate;

public class DayKeysTest {

    @Test
    public void dateKeyRoundTrip() {
        LocalDate date = LocalDate.of(2026, 12, 7);
        assertEquals("2026-12-07", DayKeys.key(date));
        assertEquals(date, DayKeys.parse("2026-12-07"));
    }

    @Test
    public void dayWindowIsContiguousAndExclusive() {
        LocalDate date = LocalDate.of(2026, 12, 31);
        long start = DayKeys.startOfDay(date);
        long end = DayKeys.endOfDayExclusive(date);
        assertTrue(end > start);
        assertEquals(DayKeys.startOfDay(date.plusDays(1)), end);
    }

    @Test
    public void monthWindowCoversYearBoundary() {
        LocalDate december = LocalDate.of(2026, 12, 18);
        assertEquals(DayKeys.startOfDay(LocalDate.of(2027, 1, 1)),
                DayKeys.endOfMonthExclusive(december));
        assertEquals(2026 * 12 + 11, DayKeys.monthIndex(december));
        assertEquals(LocalDate.of(2026, 12, 1), DayKeys.fromMonthIndex(2026 * 12 + 11));
    }

    @Test
    public void weekdayLabelsFollowIsoOrder() {
        assertEquals("一", DayKeys.weekdayShort(LocalDate.of(2026, 12, 7)));
        assertEquals("日", DayKeys.weekdayShort(LocalDate.of(2026, 12, 13)));
    }
}

package com.myapp.myapplication.core.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Single source of truth for "what day is it" and for converting a local day into the
 * [start, end) millisecond window used by Room queries. All screens must go through this so a
 * check-in, a review and the calendar never disagree about the date.
 */
public final class DayKeys {

    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);

    private DayKeys() {
    }

    public static ZoneId zone() {
        return ZoneId.systemDefault();
    }

    public static LocalDate today() {
        return LocalDate.now(zone());
    }

    public static String key(LocalDate date) {
        return date.format(DATE);
    }

    public static LocalDate parse(String key) {
        return LocalDate.parse(key, DATE);
    }

    public static long startOfDay(LocalDate date) {
        return date.atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long endOfDayExclusive(LocalDate date) {
        return date.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long startOfMonth(LocalDate date) {
        return date.withDayOfMonth(1).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long endOfMonthExclusive(LocalDate date) {
        return date.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static int monthIndex(LocalDate date) {
        return date.getYear() * 12 + date.getMonthValue() - 1;
    }

    public static LocalDate fromMonthIndex(int index) {
        return LocalDate.of(index / 12, index % 12 + 1, 1);
    }

    public static LocalDateTime dateTime(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone());
    }

    public static String weekdayShort(LocalDate date) {
        return switch (date.getDayOfWeek()) {
            case MONDAY -> "一";
            case TUESDAY -> "二";
            case WEDNESDAY -> "三";
            case THURSDAY -> "四";
            case FRIDAY -> "五";
            case SATURDAY -> "六";
            case SUNDAY -> "日";
        };
    }
}

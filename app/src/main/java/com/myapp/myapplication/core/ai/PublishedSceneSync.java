package com.myapp.myapplication.core.ai;

import java.util.List;

/**
 * Pure scheduling rules for published-scene synchronisation (no Android types, unit-testable).
 *
 * <p>The console publishes rarely, so the app never polls: it refreshes once when the academy
 * opens, when the learner pulls to refresh, when the academy returns to the foreground after the
 * cached copy went stale, and when connectivity comes back after a failure. Requests are spaced by
 * a throttle, failed attempts back off exponentially and an in-flight request absorbs duplicates.</p>
 */
public final class PublishedSceneSync {
    /** Server maximum for /scenes is 200; paginate until total is reached. */
    public static final int PAGE_SIZE = 200;
    /** Safety cap: 50 pages x 200 = 10 000 released scenes. */
    public static final int MAX_PAGES = 50;
    /** Automatic refreshes (resume / network regained) never run closer together than this. */
    public static final long THROTTLE_MS = 15_000L;
    /** Returning to the foreground refreshes only when the last success is older than this. */
    public static final long RESUME_STALE_MS = 5 * 60_000L;
    public static final long BASE_BACKOFF_MS = 2_000L;
    public static final long MAX_BACKOFF_MS = 60_000L;

    private PublishedSceneSync() {}

    /** Exponential backoff after consecutive failures: 2s, 4s, 8s, 16s, 32s, capped at 60s. */
    public static long backoffMs(int failures) {
        if (failures <= 0) return 0L;
        int shift = Math.min(failures - 1, 5);
        return Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << shift);
    }

    /** Another page exists when the server total exceeds what has been collected so far. */
    public static boolean hasMore(int fetched, int total, int pagesRead) {
        return pagesRead < MAX_PAGES && total > fetched;
    }

    /** True while an automatic (non-forced) refresh would be too close to the previous attempt. */
    public static boolean withinThrottle(long now, long lastAttemptAt) {
        return lastAttemptAt > 0 && now >= lastAttemptAt && now - lastAttemptAt < THROTTLE_MS;
    }

    /** True while a failed attempt is still cooling down. */
    public static boolean inBackoff(long now, long lastAttemptAt, int failures) {
        return failures > 0 && lastAttemptAt > 0 && now >= lastAttemptAt
                && now - lastAttemptAt < backoffMs(failures);
    }

    /** A foreground return should refresh when nothing ever synced, or the cache is stale. */
    public static boolean staleOnResume(long now, long lastSuccessAt) {
        return lastSuccessAt <= 0 || now < lastSuccessAt || now - lastSuccessAt >= RESUME_STALE_MS;
    }

    /** Whether an automatic refresh is allowed right now (throttle + backoff). */
    public static boolean mayAutoRefresh(long now, long lastAttemptAt, long lastSuccessAt, int failures) {
        return !withinThrottle(now, lastAttemptAt) && !inBackoff(now, lastAttemptAt, failures)
                && staleOnResume(now, lastSuccessAt);
    }

    /**
     * Compact description of what a device holds: "id@version,id@version". A change here means the
     * learner's list should be replaced; an identical fingerprint means nothing was published,
     * edited, rolled back, taken down or re-listed since the last sync.
     */
    public static String fingerprint(List<MemoryLesson> lessons) {
        if (lessons == null || lessons.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (MemoryLesson lesson : lessons) {
            if (lesson == null) continue;
            if (out.length() > 0) out.append(',');
            out.append(lesson.sceneId).append('@').append(lesson.version);
        }
        return out.toString();
    }
}
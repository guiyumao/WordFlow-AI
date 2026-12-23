package com.myapp.myapplication.core.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** Scheduling rules for the published-scene synchronisation (throttle, backoff, paging, identity). */
public class PublishedSceneSyncTest {

    private static MemoryLesson lesson(int sceneId, int version) {
        MemoryLesson lesson = new MemoryLesson();
        lesson.sceneId = sceneId;
        lesson.version = version;
        return lesson;
    }

    @Test public void backoffGrowsExponentiallyAndIsCapped() {
        assertEquals(0L, PublishedSceneSync.backoffMs(0));
        assertEquals(0L, PublishedSceneSync.backoffMs(-3));
        assertEquals(2_000L, PublishedSceneSync.backoffMs(1));
        assertEquals(4_000L, PublishedSceneSync.backoffMs(2));
        assertEquals(8_000L, PublishedSceneSync.backoffMs(3));
        assertEquals(16_000L, PublishedSceneSync.backoffMs(4));
        assertEquals(32_000L, PublishedSceneSync.backoffMs(5));
        assertEquals(60_000L, PublishedSceneSync.backoffMs(6));
        assertEquals(60_000L, PublishedSceneSync.backoffMs(99));
    }

    @Test public void paginationStopsAtTotalOrSafetyCap() {
        assertFalse(PublishedSceneSync.hasMore(0, 0, 0));       // server answered: empty list
        assertFalse(PublishedSceneSync.hasMore(199, 199, 1));
        assertTrue(PublishedSceneSync.hasMore(200, 450, 1));     // full first page of a larger set
        assertTrue(PublishedSceneSync.hasMore(400, 450, 2));
        assertFalse(PublishedSceneSync.hasMore(450, 450, 3));
        assertFalse(PublishedSceneSync.hasMore(200, 999_999, PublishedSceneSync.MAX_PAGES));
    }

    @Test public void throttleSpacesAutomaticRefreshes() {
        assertFalse(PublishedSceneSync.withinThrottle(5_000L, 0L));
        assertTrue(PublishedSceneSync.withinThrottle(20_000L, 10_000L));
        assertFalse(PublishedSceneSync.withinThrottle(10_000L + PublishedSceneSync.THROTTLE_MS, 10_000L));
        // Clock jumped backwards: do not let the throttle block a refresh forever.
        assertFalse(PublishedSceneSync.withinThrottle(5_000L, 10_000L));
    }

    @Test public void failedAttemptsCoolDownBeforeAutomaticRetry() {
        assertFalse(PublishedSceneSync.inBackoff(100_000L, 0L, 3));
        assertTrue(PublishedSceneSync.inBackoff(10_000L + 3_000L, 10_000L, 2));   // 2 failures -> 4s window
        assertFalse(PublishedSceneSync.inBackoff(10_000L + 4_000L, 10_000L, 2));
        assertTrue(PublishedSceneSync.inBackoff(10_000L + 59_000L, 10_000L, 9));
        assertFalse(PublishedSceneSync.inBackoff(10_000L + 60_000L, 10_000L, 9));
    }

    @Test public void resumeRefreshesOnlyWhenCacheIsMissingOrStale() {
        long now = 10_000_000L;
        assertTrue(PublishedSceneSync.staleOnResume(now, 0L));
        assertFalse(PublishedSceneSync.staleOnResume(now, now - 60_000L));
        assertTrue(PublishedSceneSync.staleOnResume(now, now - PublishedSceneSync.RESUME_STALE_MS));
        assertTrue(PublishedSceneSync.staleOnResume(now, now + 1));
    }

    @Test public void automaticRefreshNeedsAStaleCacheAndNoActiveCooldown() {
        long now = 10_000_000L;
        long stale = now - PublishedSceneSync.RESUME_STALE_MS - 1;
        // Fresh cache: nothing to do.
        assertFalse(PublishedSceneSync.mayAutoRefresh(now, now - 1_000L, now - 1_000L, 0));
        // Stale cache, last attempt long ago: allowed.
        assertTrue(PublishedSceneSync.mayAutoRefresh(now, stale, stale, 0));
        // Stale cache but an attempt just ran: throttled.
        assertFalse(PublishedSceneSync.mayAutoRefresh(now, now - 1_000L, stale, 0));
        // Stale cache, last attempt in the middle of a backoff window: wait.
        assertFalse(PublishedSceneSync.mayAutoRefresh(now, now - 3_000L, stale, 2));
        // The auto throttle (15s) already covers the first few failure windows, so prove the longer
        // exponential backoff (5 failures -> 32s) still gates an attempt that is past the throttle.
        assertFalse(PublishedSceneSync.mayAutoRefresh(now, now - 20_000L, stale, 5));
        // After the backoff window: allowed again.
        assertTrue(PublishedSceneSync.mayAutoRefresh(now, now - 32_001L, stale, 5));
    }

    @Test public void fingerprintChangesOnlyWhenAnIdentityChanges() {
        assertEquals("", PublishedSceneSync.fingerprint(null));
        assertEquals("", PublishedSceneSync.fingerprint(Collections.emptyList()));
        String before = PublishedSceneSync.fingerprint(Arrays.asList(lesson(1, 3), lesson(2, 1)));
        assertEquals("1@3,2@1", before);
        assertEquals(before, PublishedSceneSync.fingerprint(Arrays.asList(lesson(1, 3), lesson(2, 1))));
        assertFalse(before.equals(PublishedSceneSync.fingerprint(Arrays.asList(lesson(1, 4), lesson(2, 1)))));
        assertFalse(before.equals(PublishedSceneSync.fingerprint(Collections.singletonList(lesson(2, 1)))));
    }
}
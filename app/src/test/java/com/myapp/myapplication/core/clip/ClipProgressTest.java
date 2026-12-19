package com.myapp.myapplication.core.clip;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Progress bookkeeping and cue lookup for one finished / unfinished clip pair. */
public class ClipProgressTest {

    private static Clip clip(String id, int durationMs, int... starts) {
        Clip clip = new Clip();
        clip.id = id;
        clip.title = id;
        clip.asset = "clips/" + id + ".mp4";
        clip.durationMs = durationMs;
        int span = durationMs / Math.max(1, starts.length);
        for (int i = 0; i < starts.length; i++) {
            int end = i == starts.length - 1 ? durationMs : starts[i + 1] - 100;
            clip.lines.add(new ClipLine(starts[i], end, "line " + i, "第 " + i + " 句"));
        }
        clip.words.add(new ClipWord("word", "n.", "词", "word", 1));
        return clip;
    }

    @Test public void lineLookupHandlesGaps() {
        Clip sample = clip("a", 10_000, 0, 2_000, 5_000);
        assertEquals(0, sample.lineIndexAt(0));
        assertEquals(0, sample.lineIndexAt(1_900));
        assertEquals(0, sample.lineIndexAt(1_950));   // inside the 100ms gap: keep the previous cue
        assertEquals(1, sample.lineIndexAt(2_050));
        assertEquals(1, sample.lineIndexAt(4_850));
        assertEquals(2, sample.lineIndexAt(9_900));
        assertEquals(2, sample.lineIndexAt(20_000));
        ClipLine line = sample.line(1);
        assertNotNull(line);
        assertTrue(line.contains(2_500));
        assertFalse(line.contains(1_900));
        assertNull(sample.line(9));
    }

    @Test public void watchKeepsTheFurthestPointAndPercent() {
        Clip sample = clip("a", 10_000, 0, 2_000, 5_000, 7_500);
        ClipProgress progress = new ClipProgress();
        assertEquals(0, progress.percent(sample));
        progress.watch("a", 2_400, 2);
        assertEquals(50, progress.percent(sample));
        progress.watch("a", 1_000, 1);            // rewinding must not erase progress
        assertEquals(2_400, progress.peek("a").lastMs);
        assertEquals(2, progress.peek("a").linesSeen);
        progress.watch("a", 9_000, 4);
        assertEquals(100, progress.percent(sample));
        progress.complete("a");
        assertEquals(100, progress.percent(sample));
        assertEquals(1, progress.completedCount());
    }

    @Test public void keptWordsAreUniqueAndCounted() {
        ClipProgress progress = new ClipProgress();
        assertTrue(progress.keep("a", "Jerk"));
        assertFalse(progress.keep("a", "jerk"));
        assertTrue(progress.keep("a", "passion"));
        assertTrue(progress.isKept("a", "JERK"));
        assertFalse(progress.isKept("b", "jerk"));
        assertEquals(2, progress.keptTotal());
    }

    @Test public void nextPrefersUnstartedThenLeastWatched() {
        ClipLibrary library = new ClipLibrary();
        library.version = 1;
        library.film = new ClipLibrary.Film();
        library.film.title = "t";
        Clip a = clip("a", 10_000, 0, 3_000, 6_000);
        Clip b = clip("b", 10_000, 0, 3_000, 6_000);
        library.clips.add(a);
        library.clips.add(b);

        ClipProgress progress = new ClipProgress();
        assertEquals(a, progress.next(library));
        List<Clip> untouched = progress.untouched(library);
        assertEquals(2, untouched.size());

        progress.watch("a", 3_000, 2);
        assertEquals(b, progress.next(library));
        progress.watch("b", 3_000, 1);
        assertEquals(b.id, progress.next(library).id);
        progress.complete("b");
        assertEquals(a.id, progress.next(library).id);
        // a was started and b is finished, so nothing is untouched any more.
        assertEquals(0, progress.untouched(library).size());
    }
}

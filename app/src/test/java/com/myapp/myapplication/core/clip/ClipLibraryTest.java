package com.myapp.myapplication.core.clip;

import org.junit.Test;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Reads the packaged library and the packaged mp4 files from their real bytes: a clip whose
 * media runs shorter than its declared subtitle timeline (or the other way round) fails here.
 */
public class ClipLibraryTest {

    private static final File ASSETS = new File("src/main/assets");

    private static String json() throws Exception {
        return Files.readString(new File(ASSETS, "clips/clips.json").toPath(),
                StandardCharsets.UTF_8);
    }

    @Test public void libraryIsCompleteAndConsistent() throws Exception {
        ClipLibrary library = ClipLibrary.parse(json());
        assertEquals(library.size(), library.clips.size());
        assertTrue("need at least a handful of clips", library.size() >= 4);
        assertEquals("Tears of Steel", library.film.title);
        assertTrue(library.film.license.contains("CC BY"));
        assertNotNull(library.film.source);

        Set<String> words = new HashSet<>();
        for (Clip clip : library.clips) {
            assertTrue(clip.valid());
            ClipLine previous = null;
            for (ClipLine line : clip.lines) {
                assertTrue(clip.id + " cue has no translation", line.zh != null && !line.zh.trim().isEmpty());
                if (previous != null) {
                    assertTrue(clip.id + " cues overlap or go backwards", line.startMs >= previous.endMs - 60);
                }
                previous = line;
            }
            for (ClipWord word : clip.words) words.add(word.w);
        }
        assertTrue("the library should teach a real vocabulary", words.size() >= 20);
    }

    @Test public void everyTargetWordAppearsInItsOwnLine() throws Exception {
        ClipLibrary library = ClipLibrary.parse(json());
        for (Clip clip : library.clips) {
            for (ClipWord word : clip.words) {
                ClipLine line = clip.line(word.line - 1);
                assertNotNull(clip.id + " word " + word.w, line);
                assertTrue(clip.id + " / " + word.w + " is not in line " + word.line,
                        line.en.toLowerCase(Locale.ROOT)
                                .contains(word.surface().toLowerCase(Locale.ROOT)));
            }
        }
    }

    @Test public void mediaFilesExistAndMatchTheDeclaredDuration() throws Exception {
        ClipLibrary library = ClipLibrary.parse(json());
        for (Clip clip : library.clips) {
            File file = new File(ASSETS, clip.asset);
            assertTrue("missing " + clip.asset, file.isFile());
            assertTrue(clip.asset + " is suspiciously small", file.length() > 80_000);
            byte[] header = new byte[8];
            try (FileInputStream in = new FileInputStream(file)) {
                assertEquals(8, in.read(header));
            }
            assertEquals(clip.asset + " is not an MP4", "ftyp",
                    new String(header, 4, 4, StandardCharsets.US_ASCII));
            long duration = mp4DurationMs(file);
            assertTrue(clip.asset + " has no readable duration", duration > 0);
            assertTrue(clip.asset + " media " + duration + "ms vs declared " + clip.durationMs + "ms",
                    Math.abs(duration - clip.durationMs) <= 300);
            // Subtitle must end inside the picture, otherwise the last cue is silently cut.
            ClipLine last = clip.lines.get(clip.lines.size() - 1);
            assertTrue(clip.asset + " last cue ends after the media", last.endMs <= duration + 300);
        }
    }

    @Test public void timelineLookupCoversGapsAndEdges() throws Exception {
        ClipLibrary library = ClipLibrary.parse(json());
        for (Clip clip : library.clips) {
            assertEquals(0, clip.lineIndexAt(0));
            assertEquals(0, clip.lineIndexAt(clip.lines.get(0).startMs));
            ClipLine first = clip.lines.get(0);
            int afterFirst = clip.lineIndexAt(first.endMs + 1);
            assertTrue(clip.id + " lookup returned " + afterFirst, afterFirst >= 0
                    && afterFirst <= Math.min(1, clip.lines.size() - 1));
            ClipLine last = clip.lines.get(clip.lines.size() - 1);
            assertEquals(clip.lines.size() - 1, clip.lineIndexAt(last.startMs));
            assertEquals(clip.lines.size() - 1, clip.lineIndexAt(clip.durationMs));
            for (int i = 0; i < clip.lines.size(); i++) {
                ClipLine line = clip.lines.get(i);
                assertEquals(i, clip.lineIndexAt(line.startMs));
                assertEquals(i, clip.lineIndexAt(line.endMs - 1));
            }
        }
    }

    @Test public void brokenJsonAndOutOfRangeCuesAreRejected() throws Exception {
        String json = json();
        assertTrue(json.contains("clips"));
        expectInvalid("{}");
        expectInvalid("{\"version\":2,\"film\":{\"title\":\"x\"},\"clips\":[]}");
        // A cue pushed past the end of the media must be rejected, not silently clipped.
        expectInvalid(json.replaceFirst("\"startMs\": 0", "\"startMs\": 999999"));
        assertFalse(json.isEmpty());
    }

    private void expectInvalid(String payload) {
        try {
            ClipLibrary.parse(payload);
            throw new AssertionError("invalid library accepted");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    /** Minimal mvhd reader: works for version 0 and 1 boxes. */
    static long mp4DurationMs(File file) throws Exception {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            long[] moov = findBox(raf, 0, raf.length(), "moov");
            if (moov == null) return -1;
            long[] mvhd = findBox(raf, moov[0], moov[1], "mvhd");
            if (mvhd == null) return -1;
            raf.seek(mvhd[0]);
            int version = raf.readUnsignedByte();
            raf.skipBytes(3);
            if (version == 1) {
                raf.skipBytes(16);
                long timescale = raf.readInt() & 0xFFFFFFFFL;
                long duration = raf.readLong();
                return timescale == 0 ? -1 : duration * 1000 / timescale;
            }
            raf.skipBytes(8);
            long timescale = raf.readInt() & 0xFFFFFFFFL;
            long duration = raf.readInt() & 0xFFFFFFFFL;
            return timescale == 0 ? -1 : duration * 1000 / timescale;
        }
    }

    /** @return {payload start, box end} of the first matching box. */
    private static long[] findBox(java.io.RandomAccessFile raf, long from, long to, String type)
            throws Exception {
        long position = from;
        while (position + 8 <= to) {
            raf.seek(position);
            long size = raf.readInt() & 0xFFFFFFFFL;
            byte[] name = new byte[4];
            raf.readFully(name);
            String id = new String(name, StandardCharsets.US_ASCII);
            long payload = position + 8;
            if (size == 1) {
                size = raf.readLong();
                payload += 8;
            } else if (size == 0) {
                size = to - position;
            }
            if (size < 8) return null;
            if (id.equals(type)) return new long[]{payload, position + size};
            position += size;
        }
        return null;
    }
}
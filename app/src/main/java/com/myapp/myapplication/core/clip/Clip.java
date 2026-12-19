package com.myapp.myapplication.core.clip;

import java.util.ArrayList;
import java.util.List;

/** One short film extract: a media file plus its bilingual lines and target words. */
public final class Clip {
    public String id;
    public String title;
    public String scene;
    /** Path inside assets, e.g. {@code clips/tos_jerk.mp4}. */
    public String asset;
    public int durationMs;
    /** Scene panel reused as the list cover. */
    public int coverFrame;
    public List<ClipLine> lines = new ArrayList<>();
    public List<ClipWord> words = new ArrayList<>();

    public Clip() {}

    /**
     * Binary search: the cue covering {@code ms}. Falls back to the nearest surrounding cue so
     * the caption never blanks out during a short pause in the dialogue.
     */
    public int lineIndexAt(long ms) {
        if (lines.isEmpty()) return -1;
        int low = 0, high = lines.size() - 1, candidate = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            ClipLine line = lines.get(mid);
            if (ms < line.startMs) {
                high = mid - 1;
            } else if (ms >= line.endMs) {
                candidate = mid;
                low = mid + 1;
            } else {
                return mid;
            }
        }
        if (candidate >= 0) return candidate;
        return 0;
    }

    public ClipLine line(int index) {
        return index < 0 || index >= lines.size() ? null : lines.get(index);
    }

    /** Words belonging to one cue, for the "本句生词" strip. */
    public List<ClipWord> wordsInLine(int lineNumber) {
        List<ClipWord> result = new ArrayList<>();
        for (ClipWord word : words) if (word.line == lineNumber) result.add(word);
        return result;
    }

    public boolean valid() {
        if (id == null || id.trim().isEmpty()) return false;
        if (title == null || title.trim().isEmpty()) return false;
        if (asset == null || !asset.startsWith("clips/") || !asset.endsWith(".mp4")) return false;
        if (durationMs < 2000) return false;
        if (lines.isEmpty() || words.isEmpty()) return false;
        int previousEnd = -1;
        for (ClipLine line : lines) {
            if (!line.valid(durationMs)) return false;
            if (line.startMs < previousEnd - 50) return false;
            previousEnd = line.endMs;
        }
        String script = script();
        for (ClipWord word : words) {
            if (word.w == null || word.w.trim().isEmpty()) return false;
            if (word.line < 1 || word.line > lines.size()) return false;
            if (!script.toLowerCase(java.util.Locale.ROOT)
                    .contains(word.surface().toLowerCase(java.util.Locale.ROOT))) return false;
        }
        return true;
    }

    private String script() {
        StringBuilder builder = new StringBuilder();
        for (ClipLine line : lines) builder.append(line.en).append(' ');
        return builder.toString();
    }

    public String duration() {
        return String.format(java.util.Locale.ROOT, "%d:%02d", durationMs / 60000, durationMs / 1000 % 60);
    }
}

package com.myapp.myapplication.core.clip;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-account watch progress for the clip library. Serialised as JSON inside
 * {@code user_settings} under {@link #KEY} so it survives restarts and follows the account.
 */
public final class ClipProgress {

    public static final String KEY = "clip.progress.v1";

    public static final class Entry {
        public long lastMs;
        public int linesSeen;
        public boolean completed;
        public Set<String> kept = new LinkedHashSet<>();
        public long updatedAt;
    }

    public HashMap<String, Entry> clips = new HashMap<>();

    public Entry entry(String id) {
        Entry entry = clips.get(id);
        if (entry == null) {
            entry = new Entry();
            clips.put(id, entry);
        }
        if (entry.kept == null) entry.kept = new LinkedHashSet<>();
        return entry;
    }

    public Entry peek(String id) {
        return clips.get(id);
    }

    /** Records the furthest cue the learner reached in this clip. */
    public void watch(String id, long positionMs, int linesSeen) {
        Entry entry = entry(id);
        entry.lastMs = Math.max(entry.lastMs, Math.max(0, positionMs));
        entry.linesSeen = Math.max(entry.linesSeen, Math.max(0, linesSeen));
        entry.updatedAt = System.currentTimeMillis();
    }

    public void complete(String id) {
        Entry entry = entry(id);
        entry.completed = true;
        entry.updatedAt = System.currentTimeMillis();
    }

    public boolean keep(String id, String word) {
        if (word == null) return false;
        return entry(id).kept.add(word.toLowerCase(java.util.Locale.ROOT));
    }

    public boolean isKept(String id, String word) {
        Entry entry = clips.get(id);
        return entry != null && word != null
                && entry.kept.contains(word.toLowerCase(java.util.Locale.ROOT));
    }

    public int keptTotal() {
        int total = 0;
        for (Entry entry : clips.values()) total += entry.kept == null ? 0 : entry.kept.size();
        return total;
    }

    public int completedCount() {
        int total = 0;
        for (Entry entry : clips.values()) if (entry.completed) total++;
        return total;
    }

    /** 0..100, based on the furthest cue reached, not on the raw video position. */
    public int percent(Clip clip) {
        Entry entry = clips.get(clip.id);
        if (entry == null) return 0;
        if (entry.completed) return 100;
        int lines = clip.lines.size();
        if (lines == 0) return 0;
        return Math.max(0, Math.min(100, Math.round(entry.linesSeen * 100f / lines)));
    }

    /** Next best clip: first unfinished in order, else the one with the fewest seen lines. */
    public Clip next(ClipLibrary library) {
        Clip best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Clip clip : library.clips) {
            Entry entry = clips.get(clip.id);
            int score = entry == null ? 0 : entry.completed ? 1000 + entry.linesSeen : entry.linesSeen;
            if (score < bestScore) {
                bestScore = score;
                best = clip;
            }
        }
        return best;
    }

    public List<Clip> untouched(ClipLibrary library) {
        List<Clip> result = new ArrayList<>();
        for (Clip clip : library.clips) {
            Entry entry = clips.get(clip.id);
            if (entry == null || (!entry.completed && entry.linesSeen == 0)) result.add(clip);
        }
        return result;
    }
}

package com.myapp.myapplication.core.clip;

/** One subtitle cue inside a clip; times are relative to the start of the clip file. */
public final class ClipLine {
    public int startMs;
    public int endMs;
    public String en;
    public String zh;

    public ClipLine() {}

    public ClipLine(int startMs, int endMs, String en, String zh) {
        this.startMs = startMs;
        this.endMs = endMs;
        this.en = en;
        this.zh = zh;
    }

    public boolean contains(long ms) {
        return ms >= startMs && ms < endMs;
    }

    public int durationMs() {
        return Math.max(1, endMs - startMs);
    }

    public boolean valid(int clipDurationMs) {
        return startMs >= 0 && endMs > startMs && endMs <= clipDurationMs + 400
                && en != null && !en.trim().isEmpty()
                && zh != null && !zh.trim().isEmpty();
    }
}

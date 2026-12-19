package com.myapp.myapplication.core.clip;

import java.util.Locale;

/** A word worth learning inside a clip, with the form that actually appears in the subtitle. */
public final class ClipWord {
    public String w;
    public String pos;
    public String zh;
    /** Surface form inside the subtitle, used for highlighting (defaults to {@link #w}). */
    public String match;
    /** 1-based line index that contains this word. */
    public int line;

    public ClipWord() {}

    public ClipWord(String w, String pos, String zh, String match, int line) {
        this.w = w;
        this.pos = pos;
        this.zh = zh;
        this.match = match == null || match.isEmpty() ? w : match;
        this.line = line;
    }

    public String surface() {
        return match == null || match.isEmpty() ? w : match;
    }

    /** True when the subtitle token belongs to this word (case-insensitive, ignoring 's). */
    public boolean matches(String token) {
        if (token == null) return false;
        String value = token.toLowerCase(Locale.ROOT).replaceAll("[^a-z'\\-]", "");
        String surface = surface().toLowerCase(Locale.ROOT);
        if (value.equals(surface)) return true;
        // Multi-word entries ("freaked out") match their first token as well.
        int space = surface.indexOf(' ');
        return space > 0 && value.equals(surface.substring(0, space));
    }
}

package com.myapp.myapplication.core.learn;

import java.util.ArrayList;
import java.util.List;

/** A correction never erases the first attempt. Only an independent pass clears a missed word. */
public final class DrillRound {
    public int index, streak, best, firstPass;
    public boolean correcting, solved;
    public List<String> misses = new ArrayList<>();

    public boolean check(String word, String input) {
        if (solved) throw new IllegalStateException("Already answered");
        solved = word.equalsIgnoreCase(input.trim());
        if (!correcting) {
            if (solved) {
                firstPass++;
                best = Math.max(best, ++streak);
            } else {
                misses.add(word);
                streak = 0;
                correcting = true;
            }
        }
        return solved;
    }

    public void advance() {
        if (!solved) throw new IllegalStateException("Correction required");
        index++;
        solved = correcting = false;
    }

    public static int mismatch(String word, String input) {
        String typed = input.trim();
        int i=0;
        while (i<word.length() && i<typed.length() &&
                Character.toLowerCase(word.charAt(i))==Character.toLowerCase(typed.charAt(i))) i++;
        return i;
    }
}

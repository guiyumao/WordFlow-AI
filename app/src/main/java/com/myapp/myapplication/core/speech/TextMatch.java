package com.myapp.myapplication.core.speech;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares a target sentence with what the recogniser heard.
 *
 * <p>The comparison is deliberately textual: tokenise, normalise case/punctuation, then align with
 * a longest-common-subsequence so that an inserted or dropped word does not cascade into a wall of
 * false "missed" tokens. Coverage is the fraction of target tokens that survived the alignment.</p>
 *
 * <p>Coverage is <em>not</em> a pronunciation score. A recogniser mishears accented speech, and a
 * low coverage can mean either a real mispronunciation or a limitation of the model; the UI must
 * say so.</p>
 */
public final class TextMatch {

    public static class Result {
        public final String normalizedTarget;
        public final String normalizedHeard;
        public final double coverage;
        public final boolean exact;
        public final List<String> missed;
        public final List<String> extra;

        Result(String normalizedTarget, String normalizedHeard, double coverage, boolean exact,
               List<String> missed, List<String> extra) {
            this.normalizedTarget = normalizedTarget;
            this.normalizedHeard = normalizedHeard;
            this.coverage = coverage;
            this.exact = exact;
            this.missed = missed;
            this.extra = extra;
        }

        public int percent() {
            return (int) Math.round(coverage * 100);
        }
    }

    private TextMatch() {
    }

    public static Result compare(String target, String heard) {
        List<String> targetTokens = tokens(target);
        List<String> heardTokens = tokens(heard);
        String normalizedTarget = join(targetTokens);
        String normalizedHeard = join(heardTokens);

        if (targetTokens.isEmpty()) {
            return new Result(normalizedTarget, normalizedHeard, 0, false,
                    new ArrayList<String>(), new ArrayList<String>());
        }
        if (heardTokens.isEmpty()) {
            return new Result(normalizedTarget, normalizedHeard, 0, false,
                    new ArrayList<>(targetTokens), new ArrayList<String>());
        }

        // Suffix LCS table: lengths[i][j] = LCS length of target[i..] and heard[j..].
        int[][] lengths = new int[targetTokens.size() + 1][heardTokens.size() + 1];
        for (int i = targetTokens.size() - 1; i >= 0; i--) {
            for (int j = heardTokens.size() - 1; j >= 0; j--) {
                if (targetTokens.get(i).equals(heardTokens.get(j))) {
                    lengths[i][j] = lengths[i + 1][j + 1] + 1;
                } else {
                    lengths[i][j] = Math.max(lengths[i + 1][j], lengths[i][j + 1]);
                }
            }
        }

        boolean[] targetAligned = new boolean[targetTokens.size()];
        boolean[] heardAligned = new boolean[heardTokens.size()];
        int matched = 0;
        int i = 0;
        int j = 0;
        while (i < targetTokens.size() && j < heardTokens.size()) {
            if (targetTokens.get(i).equals(heardTokens.get(j))) {
                targetAligned[i] = true;
                heardAligned[j] = true;
                matched++;
                i++;
                j++;
            } else if (lengths[i + 1][j] >= lengths[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }

        List<String> missed = new ArrayList<>();
        for (int index = 0; index < targetAligned.length; index++) {
            if (!targetAligned[index]) {
                missed.add(targetTokens.get(index));
            }
        }
        List<String> extra = new ArrayList<>();
        for (int index = 0; index < heardAligned.length; index++) {
            if (!heardAligned[index]) {
                extra.add(heardTokens.get(index));
            }
        }

        double coverage = (double) matched / targetTokens.size();
        boolean exact = normalizedTarget.equals(normalizedHeard);
        return new Result(normalizedTarget, normalizedHeard, coverage, exact, missed, extra);
    }

    /** Lowercase, drop apostrophes so "don't" equals "dont", strip punctuation, collapse spaces. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\u2019' || character == '\u2018') {
                continue;
            }
            if (Character.isLetterOrDigit(character)) {
                builder.append(Character.toLowerCase(character));
            } else if (character == ' ' || character == '\t' || character == '\n'
                    || character == '-' || character == '.') {
                builder.append(' ');
            }
            // Everything else (commas, quotes, question marks …) is dropped.
        }
        return builder.toString().trim().replaceAll(" +", " ");
    }

    public static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        String normalized = normalize(text);
        if (normalized.isEmpty()) {
            return tokens;
        }
        for (String token : normalized.split(" ")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static String join(List<String> tokens) {
        StringBuilder builder = new StringBuilder();
        for (String token : tokens) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(token);
        }
        return builder.toString();
    }
}

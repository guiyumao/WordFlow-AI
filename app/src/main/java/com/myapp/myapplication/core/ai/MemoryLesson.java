package com.myapp.myapplication.core.ai;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One target, one collocation and two independent retrieval contexts. */
public final class MemoryLesson {
    public String target, phrase, meaning, scene, first, firstZh, second, secondZh, tip, source;

    public static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace('’', (char)39)
                .replaceAll("\\s+", " ").replaceFirst("[.!?。！？]+$", "").trim();
    }

    public static Matcher find(String sentence, String term) {
        return Pattern.compile("(?<![a-z'-])" + Pattern.quote(term) + "(?![a-z'-])",
                Pattern.CASE_INSENSITIVE).matcher(sentence);
    }

    public static String mask(String sentence, String term) {
        return find(sentence,term).replaceAll("______");
    }

    private static boolean once(String sentence, String term) {
        Matcher m = find(sentence,term);
        return m.find() && !m.find();
    }

    public boolean validFor(String input) {
        for (String s : new String[]{target,phrase,meaning,scene,first,firstZh,second,secondZh,tip,source})
            if (s == null || s.trim().isEmpty()) return false;
        if (OfflineWordPractice.SOURCE.equals(source)) {
            return target.equals(normalize(input)) && target.equals(phrase)
                    && first.equals(target) && second.equals(target);
        }
        return target.equals(normalize(input)) && phrase.contains(" ") && !first.equalsIgnoreCase(second)
                && (!target.contains(" ") || phrase.equals(target)) && once(phrase,target)
                && once(first,phrase) && once(second,phrase) && once(first,target) && once(second,target);
    }

    public String narration(int stage, boolean checked) {
        if (OfflineWordPractice.SOURCE.equals(source)) return target;
        String sentence = stage == 2 ? second : first;
        if (!checked && (stage == 1 || stage == 2)) {
            return find(sentence, answer(stage)).replaceAll(" ... blank ... ");
        }
        return sentence;
    }

    public String answer(int stage) {
        if (OfflineWordPractice.SOURCE.equals(source)) return target;
        if (stage != 1) return phrase;
        if (!target.contains(" ")) return target;
        String[] parts = phrase.split(" ");
        String last = parts[parts.length-1];
        return once(first,last) ? last : phrase;
    }

    public String hint(int stage) {
        String[] words = answer(stage).split(" ");
        StringBuilder hint = new StringBuilder();
        for (String word : words) {
            if (hint.length() > 0) hint.append("   ");
            hint.append(word.charAt(0));
            for (int i=1; i<word.length(); i++) hint.append('·');
        }
        return hint.toString();
    }

    public String feedback(String input, int stage) {
        String expected = answer(stage);
        String actual = normalize(input);
        if (actual.equals(expected)) return "";
        String[] left = expected.split(" "), right = actual.split(" ");
        if (right.length != left.length) return "这个答案有 " + left.length + " 个词，留意冠词和介词。";
        for (int i=0; i<left.length; i++) {
            if (!left[i].equals(right[i])) return "再想想第 " + (i+1) + " 个词，它以 "
                    + left[i].charAt(0) + " 开头。";
        }
        return "请再试一次";
    }
}

package com.myapp.myapplication.core.ai;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One target, one collocation and two independent retrieval contexts. */
public final class MemoryLesson {
    public static final String LICENSED_CORPUS = "licensed_corpus";
    public static final String CORPUS_LICENSE_URL = "https://creativecommons.org/licenses/by/2.0/fr/";

    public static final String ALT_EN_LICENSE = "https://creativecommons.org/licenses/by/2.5/";
    public static final String ALT_ZH_LICENSE = "https://creativecommons.org/licenses/by/4.0/";
    public static final String ALT_REFERENCE = "https://att-astrec.nict.go.jp/member/mutiyama/ALT/index.html";

    public String target, phrase, meaning, scene, first, firstZh, second, secondZh, tip, source;
    /** Published-scene identity (0 for bundled / AI / offline cards). Stable across edits of other scenes. */
    public int sceneId, version;
    /** Release time of that version in epoch ms; 0 when unknown (bundled cards). */
    public long publishedAt;
    public TextCredit[] textCredits;
    public AltCredit[] altCredits;

    public record TextCredit(String side, String language, String author, long sentenceId, boolean edited) {
        public String canonicalUrl() { return "https://tatoeba.org/en/sentences/show/" + sentenceId; }
    }

    public record AltCredit(String side, String corpusId, String article, boolean englishEdited, boolean mandarinEdited) {}

    private static boolean validAltArticle(String value) {
        if (value == null || value.length() > 500) return false;
        try {
            java.net.URI url = java.net.URI.create(value);
            return "https".equals(url.getScheme()) && "en.wikinews.org".equals(url.getHost())
                    && url.getUserInfo() == null && url.getPort() == -1 && url.getFragment() == null
                    && url.getQuery() == null && url.getPath() != null && url.getPath().startsWith("/wiki/")
                    && url.getPath().length() > 6 && !url.getPath().contains("..");
        } catch (IllegalArgumentException error) { return false; }
    }

    private boolean validAltCredits() {
        if (textCredits != null || altCredits == null || altCredits.length != 2) return false;
        int seen = 0;
        var ids = new java.util.HashSet<String>();
        var articles = new java.util.HashSet<String>();
        for (var credit : altCredits) {
            if (credit == null || credit.corpusId == null || !credit.corpusId.matches("SNT\\.[0-9]+\\.[0-9]+")
                    || !ids.add(credit.corpusId) || !validAltArticle(credit.article) || !articles.add(credit.article)) return false;
            int bit = "first".equals(credit.side) ? 1 : "second".equals(credit.side) ? 2 : 0;
            if (bit == 0 || (seen & bit) != 0) return false;
            seen |= bit;
        }
        return seen == 3;
    }

    public boolean hasLicensedText() {
        if (!LICENSED_CORPUS.equals(source)) return false;
        if (altCredits != null) return validAltCredits();
        if (textCredits == null || textCredits.length != 4) return false;
        int seen = 0;
        var ids = new java.util.HashSet<Long>();
        for (var credit : textCredits) {
            if (credit == null || credit.sentenceId <= 0 || !ids.add(credit.sentenceId)
                    || credit.author == null || credit.author.isBlank()
                    || credit.author.length() > 120 || credit.author.matches("(?s).*\\p{Cntrl}.*")) return false;
            int first = "first".equals(credit.side) ? 0 : "second".equals(credit.side) ? 2 : -1;
            int lang = "english".equals(credit.language) ? 0 : "mandarin".equals(credit.language) ? 1 : -1;
            if (first < 0 || lang < 0) return false;
            int bit = 1 << (first + lang);
            if ((seen & bit) != 0) return false;
            seen |= bit;
        }
        return seen == 15;
    }

    public String textAttribution(boolean second) {
        if (!hasLicensedText()) return "";
        String side = second ? "second" : "first";
        if (altCredits != null) {
            for (var credit : altCredits) if (side.equals(credit.side))
                return "英文例句：English Wikinews 文章贡献者 · CC BY 2.5"
                        + (credit.englishEdited ? "（本应用有改写）" : "（未改动）")
                        + "\n" + credit.article + "\n" + ALT_EN_LICENSE
                        + "\n\n中文译文：NICT · Asian Language Treebank · CC BY 4.0"
                        + (credit.mandarinEdited ? "（本应用有修订）" : "（未改动）")
                        + "\n" + ALT_REFERENCE + "\n" + ALT_ZH_LICENSE
                        + "\nRiza 等，《Introduction of the Asian Language Treebank》（2016） · " + credit.corpusId;
            return "";
        }
        var value = new StringBuilder("Tatoeba · CC BY 2.0 FR\n" + CORPUS_LICENSE_URL);
        for (var credit : textCredits) if (side.equals(credit.side)) {
            value.append("\n\n").append("english".equals(credit.language) ? "英文例句：" : "中文翻译：")
                    .append(credit.author).append(credit.edited ? "（本应用有修订）" : "（未改动）")
                    .append("\n").append(credit.canonicalUrl());
        }
        return value.toString();
    }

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
        if (LICENSED_CORPUS.equals(source) && !hasLicensedText()) return false;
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

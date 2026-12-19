package com.myapp.myapplication.core.ai;

import java.util.ArrayList;
import java.util.List;

/** Honest offline practice for a dictionary entry without a dedicated scene.
 * Never invent a collocation, translation, illustration, or root. */
public final class OfflineWordPractice {
    private OfflineWordPractice() {}
    public static final String SOURCE = "offline_word";

    public static MemoryLesson build(String word, List<String> senses, String phonetic) {
        String target = MemoryLesson.normalize(word);
        if (target.isEmpty()) return null;
        var definitions = new ArrayList<String>();
        for (String sense : senses) {
            if (sense == null || sense.trim().isEmpty() || sense.contains("待补充释义")) continue;
            String safe = MemoryLesson.find(sense.trim(), target).replaceAll("______");
            if (!definitions.contains(safe)) definitions.add(safe);
        }
        if (definitions.isEmpty()) return null;
        var item = new MemoryLesson();
        item.target = item.phrase = item.first = item.second = target;
        item.meaning = String.join("\n", definitions);
        item.scene = "看义记词";
        item.firstZh = item.meaning;
        item.secondZh = "听到发音后，写出这个词。语音不可用时，可用首字母提示。";
        item.tip = (phonetic == null || phonetic.trim().isEmpty() ? "" : "音标 " + phonetic + "\n")
                + "这是词义与听写练习，不是专属场景。";
        item.source = SOURCE;
        return item;
    }
}

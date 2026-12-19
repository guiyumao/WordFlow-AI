package com.myapp.myapplication.core.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Keep existing and photo-backed scenes ahead of imported material on headword lookup. */
public final class BundledSceneLibrary {
    private BundledSceneLibrary() {}

    public static MemoryLesson[] merge(MemoryLesson[]... packs) {
        var lessons = new LinkedHashMap<String, MemoryLesson>();
        for (var pack : packs) if (pack != null) {
            for (var lesson : pack) {
                if (lesson != null && lesson.validFor(lesson.target)) {
                    lessons.putIfAbsent(lesson.phrase, lesson);
                }
            }
        }
        return lessons.values().toArray(new MemoryLesson[0]);
    }

    public static List<MemoryLesson> search(MemoryLesson[] lessons, String input) {
        var query = MemoryLesson.normalize(input);
        var exact = new ArrayList<MemoryLesson>();
        var other = new ArrayList<MemoryLesson>();
        for (var lesson : lessons) {
            if (!query.isEmpty() && (lesson.target.equals(query) || lesson.phrase.equals(query))) {
                exact.add(lesson);
            } else if (query.isEmpty() || lesson.target.contains(query) || lesson.phrase.contains(query)
                    || lesson.meaning.contains(query) || lesson.scene.contains(query)) {
                other.add(lesson);
            }
        }
        exact.addAll(other);
        return exact;
    }
}

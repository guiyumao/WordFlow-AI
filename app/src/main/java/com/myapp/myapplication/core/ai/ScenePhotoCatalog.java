package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/** Offline, curated photo assignments. Exact sentence keys prevent unrelated AI variants inheriting art. */
public final class ScenePhotoCatalog {
    public static final String DIRECTORY = "scene_photos/";
    public static final String MANIFEST = DIRECTORY + "manifest.json";
    private final Map<Key,Photo> photos = new HashMap<>();
    private record Key(String phrase, String stage, String sentence) {}
    public record Photo(String phrase, String stage, String sentence, String file,
                        String caption, String title, String author, String license,
                        String licenseUrl, String source, String changes) {}
    public ScenePhotoCatalog(Reader reader) {
        var entries = new Gson().fromJson(reader, Photo[].class);
        if (entries == null) return;
        for (var p : entries) {
            if (p == null || blank(p.phrase) || blank(p.sentence) || blank(p.caption) || blank(p.author)
                    || blank(p.title) || blank(p.license) || blank(p.changes)
                    || (!"first".equals(p.stage) && !"second".equals(p.stage))
                    || p.file == null || !p.file.matches("[a-z0-9_]{1,64}\\.jpg")
                    || p.source == null || !p.source.startsWith("https://commons.wikimedia.org/wiki/File:")
                    || p.licenseUrl == null || !p.licenseUrl.startsWith("https://creativecommons.org/")) continue;
            photos.putIfAbsent(new Key(p.phrase,p.stage,p.sentence), p);
        }
    }
    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    public Photo find(MemoryLesson lesson, boolean second) {
        if (lesson == null || "ai".equals(lesson.source)) return null;
        return photos.get(new Key(lesson.phrase,second ? "second" : "first",
                second ? lesson.second : lesson.first));
    }
}


package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.data.remote.dto.SceneDtos;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Released scenes published from the content console, in the same shape MemoryActivity practices.
 *
 * <p>Only lessons that pass the offline validator are kept: a malformed or truncated payload
 * degrades to "no online scene" instead of breaking the built-in library. The newest list is also
 * held in memory so MemoryActivity can merge it without touching disk on the main thread.</p>
 *
 * <p>P10: a released card is identified by its stable (sceneId, version) pair, never by its phrase
 * alone, so two published scenes that happen to share a phrase stay two separate cards and the
 * card the learner tapped is exactly the card that opens.</p>
 */
public final class PublishedSceneStore {
    /** Distinct from "ai" / LICENSED_CORPUS / OfflineWordPractice.SOURCE; no extra licence text applies. */
    public static final String SOURCE = "cloud_published";

    private static final Gson GSON = new Gson();
    private static final Type LIST_TYPE = new TypeToken<List<MemoryLesson>>() {}.getType();
    private static volatile MemoryLesson[] latest = new MemoryLesson[0];

    private PublishedSceneStore() {}

    /** Identity used for de-duplication and for opening exactly the tapped card. */
    public static String identity(MemoryLesson lesson) {
        if (lesson == null) return "";
        if (lesson.sceneId > 0) return "scene:" + lesson.sceneId + "@" + lesson.version;
        return "phrase:" + (lesson.phrase == null ? "" : lesson.phrase);
    }

    /** Converts one server item; returns null when it would not be a usable practice card. */
    public static MemoryLesson toLesson(SceneDtos.Item item) {
        if (item == null || item.content == null) return null;
        SceneDtos.Content c = item.content;
        MemoryLesson lesson = new MemoryLesson();
        String target = MemoryLesson.normalize(c.target);
        lesson.target = target;
        lesson.phrase = c.phrase;
        lesson.meaning = c.meaning;
        lesson.scene = c.scene;
        lesson.first = c.first;
        lesson.firstZh = c.firstZh;
        lesson.second = c.second;
        lesson.secondZh = c.secondZh;
        lesson.tip = c.tip;
        lesson.source = SOURCE;
        lesson.sceneId = item.id;
        lesson.version = item.version;
        lesson.publishedAt = item.publishedAt;
        if (target.isEmpty() || !lesson.validFor(target)) return null;
        return lesson;
    }

    /** Valid lessons in server order; duplicates of the same (sceneId, version) collapse to the first. */
    public static List<MemoryLesson> fromItems(List<SceneDtos.Item> items) {
        List<MemoryLesson> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        if (items != null) {
            for (SceneDtos.Item item : items) {
                MemoryLesson lesson = toLesson(item);
                if (lesson != null && seen.add(identity(lesson))) out.add(lesson);
            }
        }
        return out;
    }

    public static String serialize(List<MemoryLesson> lessons) {
        return GSON.toJson(lessons == null ? new ArrayList<MemoryLesson>() : lessons, LIST_TYPE);
    }

    /** Parses the cached payload; damaged entries are dropped one by one. */
    public static List<MemoryLesson> parse(String json) {
        List<MemoryLesson> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            List<MemoryLesson> stored = GSON.fromJson(json, LIST_TYPE);
            if (stored == null) return out;
            HashSet<String> seen = new HashSet<>();
            for (MemoryLesson lesson : stored) {
                if (lesson == null || lesson.target == null) continue;
                String target = MemoryLesson.normalize(lesson.target);
                if (target.isEmpty() || !lesson.validFor(target)) continue;
                lesson.target = target;
                if (seen.add(identity(lesson))) out.add(lesson);
            }
        } catch (RuntimeException ignored) {
            // A corrupted cache is treated the same as an empty one.
        }
        return out;
    }

    /** Exact card for a (sceneId, version) pair; a newer release of the same scene does not match. */
    public static MemoryLesson find(List<MemoryLesson> lessons, int sceneId, int version) {
        if (lessons == null || sceneId <= 0) return null;
        for (MemoryLesson lesson : lessons) {
            if (lesson != null && lesson.sceneId == sceneId && lesson.version == version) return lesson;
        }
        return null;
    }

    /** Publishes the freshest list to in-memory readers (MemoryActivity merges it into its library). */
    public static void remember(List<MemoryLesson> lessons) {
        latest = lessons == null ? new MemoryLesson[0] : lessons.toArray(new MemoryLesson[0]);
    }

    public static MemoryLesson[] snapshot() {
        return latest;
    }
}
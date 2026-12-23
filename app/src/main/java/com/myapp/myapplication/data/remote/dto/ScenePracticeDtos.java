package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Scene completion is not a review rating and must never change FSRS. */
public final class ScenePracticeDtos {
    private ScenePracticeDtos() {}

    public static class Completion {
        public String id;
        @SerializedName("scene_key") public String sceneKey;
        public String target;
        public String phrase;
        @SerializedName("first_independent") public boolean firstIndependent;
        @SerializedName("second_independent") public boolean secondIndependent;
        @SerializedName("completed_at") public long completedAt;

        public static Completion create(String target, String phrase, boolean first, boolean second, long completedAt) {
            Completion value = new Completion();
            value.id = UUID.randomUUID().toString();
            value.target = limit(normalize(target), 128);
            value.phrase = limit(normalize(phrase), 160);
            if (value.target.isEmpty() || value.phrase.isEmpty()) return null;
            value.sceneKey = limit(value.target + "|" + value.phrase, 128);
            value.firstIndependent = first;
            value.secondIndependent = second;
            value.completedAt = completedAt;
            return value;
        }

        public int independentCount() {
            return (firstIndependent ? 1 : 0) + (secondIndependent ? 1 : 0);
        }
    }

    public static final class Event extends Completion {
        public String platform;
    }

    public static final class History {
        public List<Event> items;
        public int total;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replace('’', '\'')
                .replaceAll("[\\s\\p{Z}\u0085]+", " ").trim().replaceAll("[.!?。！？]+$", "").trim();
    }

    private static String limit(String value, int maximum) {
        return value.codePointCount(0, value.length()) <= maximum ? value
                : value.substring(0, value.offsetByCodePoints(0, maximum)).trim();
    }
}

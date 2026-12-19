package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * Coach payloads: five-dimension mastery, per-word diagnosis and immersion challenges.
 *
 * The server speaks snake_case; Gson matches literal names, so every multi-word field is
 * annotated. A missed annotation here is invisible on screen: the ladder simply never
 * fills or the diagnosis arrives empty.
 */
public class CoachDtos {

    public static class Dimension {
        public String id;        // recognition | listening | spelling | usage
        public String label;
        public int samples;
        public int correct;
        @SerializedName("no_hint")
        public int noHint;
        public int days;
        public float score;
        public int pct;
        @SerializedName("hint_rate")
        public float hintRate;
    }

    public static class Requirement {
        public String label;
        public boolean met;
        public String detail;
    }

    public static class Gate {
        public int level;
        public String code;
        public String name;
        public List<Requirement> requirements;
    }

    public static class Level {
        public String code;
        public String name;
        public boolean opened;
    }

    public static class Guard {
        @SerializedName("false_mastery")
        public boolean falseMastery;
        public String reason;
    }

    public static class Mastery {
        @SerializedName("word_id")
        public long wordId;
        @SerializedName("word_text")
        public String wordText;
        public int level;
        @SerializedName("level_code")
        public String levelCode;
        @SerializedName("level_name")
        public String levelName;
        public List<Level> levels;
        public List<Dimension> dimensions;
        public Gate next;
        public Guard guard;
        @SerializedName("evidence_total")
        public int evidenceTotal;
    }

    public static class Drill {
        public String id;
        public String title;
        public List<String> steps;
        public int minutes;
    }

    public static class Finding {
        public String code;
        public String dimension;
        public String severity;   // high | medium | low | info
        public String headline;
        public String because;
        public Drill drill;
    }

    public static class PlanStep {
        public int step;
        public String drill;
        public int minutes;
    }

    public static class Diagnosis {
        @SerializedName("word_id")
        public long wordId;
        @SerializedName("word_text")
        public String wordText;
        public int level;
        @SerializedName("level_name")
        public String levelName;
        public List<Dimension> dimensions;
        public List<Finding> findings;
        public List<PlanStep> plan;
        public Guard guard;
        @SerializedName("evidence_total")
        public int evidenceTotal;
        @SerializedName("confusion_from_evidence")
        public List<String> confusionFromEvidence;
    }

    public static class Task {
        public int index;
        public String goal;
        public String hint;
        public List<String> words;
    }

    public static class Challenge {
        @SerializedName("challenge_id")
        public String challengeId;
        public String scenario;
        public String title;
        public String place;
        public String role;
        public String props;
        public String opening;
        @SerializedName("cefr_level")
        public String cefrLevel;
        @SerializedName("target_words")
        public List<String> targetWords;
        public List<Task> tasks;
        public boolean polite;
    }

    public static class Problem {
        public String code;
        public String message;
        public String suggest;
    }

    public static class Turn {
        @SerializedName("challenge_id")
        public String challengeId;
        public String status;
        public List<String> credited;
        @SerializedName("used_now")
        public List<String> usedNow;
        @SerializedName("used_total")
        public List<String> usedTotal;
        public List<String> missing;
        public List<Problem> problems;
        public int score;
        public boolean completed;
        public String reply;
        @SerializedName("next_word")
        public String nextWord;
    }

    private CoachDtos() {
    }
}

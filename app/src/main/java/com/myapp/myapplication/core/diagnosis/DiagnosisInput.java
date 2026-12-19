package com.myapp.myapplication.core.diagnosis;

/** Measured statistics handed to {@link DiagnosisEngine}. Every field is a count, never a guess. */
public class DiagnosisInput {

    public int learnedWords;
    public int reviewCount;
    public int lapseCount;
    public int weakWordCount;

    public int dueBacklog;
    public int dailyReviewTarget;

    public int wrongQuestionCount;
    public int examAttempts;

    public int speakingEventsLast7Days;
    public int writingEventsLast7Days;

    /** Tasks completed / total across the last 7 plan days. */
    public int planTasksDone;
    public int planTasksTotal;
    public int planDays;

    public int daysSinceLastEvent;

    /** Formal (non-preview) study events ever recorded — the sample-size gate. */
    public int formalEventCount;
}

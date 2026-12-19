package com.myapp.myapplication.core.plan;

/**
 * Immutable input snapshot for {@link PlanGenerator}. Everything here is measured from the
 * database; nothing is inferred about the learner, so a plan for a brand-new user is a default
 * plan rather than a fabricated ability profile.
 */
public class PlanInput {

    public String dateKey;
    public String goalRevisionId;
    public String examSystem;

    /** ISO date of the target exam, or null. */
    public String examDate;

    public int dailyMinutes;
    public int dailyNewTarget;
    public int dailyReviewTarget;

    /** Cards that are already due, ignoring the per-day review cap. */
    public int dueBacklog;

    /** Reviews already rated today (so a re-generation does not re-plan them). */
    public int reviewsDoneToday;
    public int newWordsDoneToday;

    /** Words the pack can still offer; 0 short-circuits new-word planning. */
    public int newWordsAvailable;
    public int weakWordCount;

    public int wrongQuestionCount;
    public int paperCount;

    /** Speaking attempts in the last 7 days; 0 triggers a gentle speaking suggestion. */
    public int speakingPracticesLast7Days;

    /** Formal AI dialogue turns in the last 7 days; 0 triggers an AI drill suggestion. */
    public int aiDialoguesLast7Days;

    public boolean aiConfigured;

    /** Sum of today's recorded study duration, used to show "spent vs planned". */
    public int minutesStudiedToday;

    public PlanInput() {
    }
}

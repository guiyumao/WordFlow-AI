package com.myapp.myapplication.core.ai;

import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;

/**
 * How an AI practice session maps into the study record.
 *
 * <p>Before this existed, AI practice was written to {@code ai_practice_record} and nowhere else:
 * the diagnosis rules never saw it, the daily task wrote nothing back, and a preview (the sample
 * the server returns when no model key is configured) counted exactly as much as a real session.
 * This enum is the single place that decides what an AI practice is worth.</p>
 */
public enum AiPracticeType {

    SPEAKING("speaking", StudyEventEntity.TYPE_SPEAKING, StudyTaskType.SPEAKING),
    WRITING("writing", StudyEventEntity.TYPE_WRITING_REVIEW, StudyTaskType.WRITING),
    READING("reading", StudyEventEntity.TYPE_PRACTICE, StudyTaskType.READING),
    DIALOGUE("dialogue", StudyEventEntity.TYPE_AI_DIALOGUE, StudyTaskType.AI_DRILL),
    TRANSLATION("translation", StudyEventEntity.TYPE_TRANSLATION_REVIEW, StudyTaskType.TRANSLATION),
    CONTEXT("context", StudyEventEntity.TYPE_CONTEXT_ANALYSIS, null);

    /** The module string also used as the {@code ai_practice_record.module} value. */
    public final String module;
    public final String eventType;
    /** The daily task this practice advances, or {@code null} when it feeds no task. */
    public final StudyTaskType taskType;

    AiPracticeType(String module, String eventType, StudyTaskType taskType) {
        this.module = module;
        this.eventType = eventType;
        this.taskType = taskType;
    }

    /** Unknown modules are ignored rather than guessed: a wrong event type pollutes diagnosis. */
    public static AiPracticeType fromModule(String module) {
        if (module == null) {
            return null;
        }
        for (AiPracticeType type : values()) {
            if (type.module.equalsIgnoreCase(module.trim())) {
                return type;
            }
        }
        return null;
    }

    /** True when this module's practice should count towards the daily plan. */
    public boolean advancesTask() {
        return taskType != null;
    }
}

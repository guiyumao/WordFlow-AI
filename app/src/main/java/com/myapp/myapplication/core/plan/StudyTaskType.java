package com.myapp.myapplication.core.plan;

/**
 * Task kinds the deterministic planner can emit. The {@code module} field tells the UI which
 * screen a task opens, so a generated card is never a dead end.
 */
public enum StudyTaskType {

    DUE_REVIEW("到期复习", Module.VOCABULARY, 100, 8),
    NEW_WORDS("新词学习", Module.VOCABULARY, 90, 10),
    WEAK_WORDS("错词复习", Module.VOCABULARY, 80, 6),
    WRONG_QUESTIONS("错题重练", Module.EXAM, 75, 10),
    READING("阅读训练", Module.EXAM, 65, 15),
    LISTENING("听力训练", Module.EXAM, 60, 10),
    SPEAKING("口语跟读", Module.SPEAKING, 55, 8),
    WRITING("写作训练", Module.AI, 50, 15),
    TRANSLATION("翻译训练", Module.AI, 45, 10),
    MOCK_EXAM("模考练习", Module.EXAM, 40, 30),
    AI_DRILL("AI 专项", Module.AI, 30, 10);

    public enum Module {
        VOCABULARY, EXAM, SPEAKING, AI
    }

    public final String label;
    public final Module module;
    /** Higher wins when the planner has to drop tasks to fit the time budget. */
    public final int priority;
    public final int defaultMinutes;

    StudyTaskType(String label, Module module, int priority, int defaultMinutes) {
        this.label = label;
        this.module = module;
        this.priority = priority;
        this.defaultMinutes = defaultMinutes;
    }

    public static StudyTaskType fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (StudyTaskType type : values()) {
            if (type.name().equals(code)) {
                return type;
            }
        }
        return null;
    }
}

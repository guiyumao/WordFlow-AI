package com.myapp.myapplication.core.exam;

/**
 * Provenance of an exam paper. The distinction matters because it decides whether an answer may
 * be presented as verified: only {@link #VERIFIED_OFFICIAL} content has had both its source and
 * its licence checked, and only it may carry {@code OFFICIAL_VERIFIED} answers.
 *
 * <p>Two legacy strings predate this enum and are still stored in existing databases:
 * {@code OFFICIAL_PAST_PAPER} (an official claim that was never re-checked) and
 * {@code AI_PRACTICE} (the two structural samples). They are mapped here once, in one place, so
 * no screen has to guess.</p>
 */
public enum ExamSourceType {

    VERIFIED_OFFICIAL("官方真题"),
    OPEN_LICENSED("开放授权练习"),
    USER_IMPORTED("用户导入"),
    ORIGINAL_MOCK("原创模拟练习"),
    AI_GENERATED("AI 生成练习"),
    STRUCTURAL_DEMO("结构示例");

    public final String label;

    ExamSourceType(String label) {
        this.label = label;
    }

    public static ExamSourceType fromStored(String raw) {
        if (raw == null) {
            return STRUCTURAL_DEMO;
        }
        switch (raw.trim()) {
            case "VERIFIED_OFFICIAL":
            case "OFFICIAL_PAST_PAPER":
                return VERIFIED_OFFICIAL;
            case "OPEN_LICENSED":
                return OPEN_LICENSED;
            case "USER_IMPORTED":
                return USER_IMPORTED;
            case "ORIGINAL_MOCK":
                return ORIGINAL_MOCK;
            case "AI_GENERATED":
                return AI_GENERATED;
            case "STRUCTURAL_DEMO":
            case "AI_PRACTICE":
            default:
                return STRUCTURAL_DEMO;
        }
    }

    /**
     * Whether an {@code OFFICIAL_VERIFIED} answer may be trusted. Never true for a demo or a
     * generated paper — that is the whole point of keeping the source type around.
     */
    public boolean allowsVerifiedAnswers() {
        return this == VERIFIED_OFFICIAL;
    }

    /**
     * Whether a curated practice key (an answer we stand behind but which is not an official
     * answer key) may be shown as such.
     *
     * <p>{@link #STRUCTURAL_DEMO} is included on purpose. Its answers were written by this
     * project, and excluding them made the built-in sample papers unscoreable — every submission
     * returned 0 points — which is a functional failure dressed up as caution. The label shown to
     * the learner is still "练习参考答案", never an official key.</p>
     *
     * <p>{@link #AI_GENERATED} stays excluded: a model's answer is an estimate, and the AI flow
     * already presents it with its own disclaimer rather than as a practice key.</p>
     */
    public boolean allowsPracticeKey() {
        return this == VERIFIED_OFFICIAL || this == OPEN_LICENSED
                || this == ORIGINAL_MOCK || this == USER_IMPORTED
                || this == STRUCTURAL_DEMO;
    }

    /** Stored string for a newly created row. */
    public String stored() {
        return name();
    }
}

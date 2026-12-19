package com.myapp.myapplication.core.diagnosis;

import com.myapp.myapplication.core.plan.StudyTaskType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Local, rule-based learning diagnosis. Runs with no network and no model, which is the point:
 * the app must be able to tell a learner something useful about their own data even when the AI
 * backend is not configured.
 *
 * <p>Every rule has an explicit sample-size guard. When the guard is not met the result is
 * "样本不足" rather than a confident-sounding rating, because a six-dimensional ability profile
 * derived from four answered questions would be fiction.</p>
 */
public final class DiagnosisEngine {

    /** All thresholds live here so they can be reviewed and tested in one place. */
    public static final class Thresholds {
        /** Below this many formal events nothing is reported except the sample warning. */
        public static final int MIN_FORMAL_EVENTS = 20;
        /** Forgotten-word ratio above which vocabulary repair is recommended. */
        public static final double LAPSE_RATIO = 0.25;
        /** Minimum learned words before the lapse ratio means anything. */
        public static final int MIN_LEARNED_FOR_LAPSE = 20;
        /** Backlog multiple of the daily target that counts as overload. */
        public static final double BACKLOG_OVERLOAD = 2.0;
        /** Plan completion below this (with enough days) suggests trimming the plan. */
        public static final double LOW_COMPLETION = 0.4;
        public static final int MIN_PLAN_DAYS = 3;
        /** Days of silence after which a speaking nudge is offered. */
        public static final int SPEAKING_STALE_DAYS = 7;
        public static final int WRONG_QUESTION_CLUSTER = 5;

        private Thresholds() {
        }
    }

    public enum Severity {
        HIGH, MEDIUM, LOW, INFO
    }

    public static class Finding {
        public final String code;
        public final Severity severity;
        public final String title;
        public final String detail;
        public final StudyTaskType suggests;
        /** How many records the finding is based on; 0 means "no measurement". */
        public final int sampleSize;

        Finding(String code, Severity severity, String title, String detail,
                StudyTaskType suggests, int sampleSize) {
            this.code = code;
            this.severity = severity;
            this.title = title;
            this.detail = detail;
            this.suggests = suggests;
            this.sampleSize = sampleSize;
        }
    }

    private DiagnosisEngine() {
    }

    public static boolean isSampleInsufficient(DiagnosisInput input) {
        return input.formalEventCount < Thresholds.MIN_FORMAL_EVENTS;
    }

    public static List<Finding> evaluate(DiagnosisInput input) {
        List<Finding> findings = new ArrayList<>();
        if (input == null) {
            return findings;
        }

        if (isSampleInsufficient(input)) {
            findings.add(new Finding("SAMPLE_LOW", Severity.INFO, "学习样本不足，暂无法形成可靠诊断",
                    "目前只有 " + input.formalEventCount + " 条正式学习记录，继续完成几次单词学习与复习后再来看。",
                    null, input.formalEventCount));
            return findings;
        }

        if (input.learnedWords >= Thresholds.MIN_LEARNED_FOR_LAPSE && input.learnedWords > 0) {
            double ratio = (double) input.lapseCount / input.learnedWords;
            if (ratio >= Thresholds.LAPSE_RATIO) {
                findings.add(new Finding("VOCAB_LEAK", Severity.HIGH, "遗忘率偏高",
                        "已学 " + input.learnedWords + " 个词，累计遗忘 " + input.lapseCount
                                + " 次（" + Math.round(ratio * 100) + "%）。建议先巩固高遗忘词，再推进新词。",
                        StudyTaskType.WEAK_WORDS, input.learnedWords));
            }
        }

        if (input.dailyReviewTarget > 0
                && input.dueBacklog > input.dailyReviewTarget * Thresholds.BACKLOG_OVERLOAD) {
            findings.add(new Finding("REVIEW_BACKLOG", Severity.HIGH, "复习任务积压",
                    "当前有 " + input.dueBacklog + " 张到期卡片，是每日复习目标 "
                            + input.dailyReviewTarget + " 的 "
                            + String.format(java.util.Locale.ROOT, "%.1f",
                            (double) input.dueBacklog / input.dailyReviewTarget)
                            + " 倍。建议暂时下调新词量，先把到期任务清掉。",
                    StudyTaskType.DUE_REVIEW, input.dueBacklog));
        }

        if (input.planDays >= Thresholds.MIN_PLAN_DAYS && input.planTasksTotal > 0) {
            double completion = (double) input.planTasksDone / input.planTasksTotal;
            if (completion < Thresholds.LOW_COMPLETION) {
                findings.add(new Finding("PLAN_OVERLOAD", Severity.MEDIUM, "计划完成率偏低",
                        "最近 " + input.planDays + " 天的任务完成率为 "
                                + Math.round(completion * 100) + "%。可以先减少每日任务量，避免计划长期挂空。",
                        null, input.planTasksTotal));
            }
        }

        if (input.wrongQuestionCount >= Thresholds.WRONG_QUESTION_CLUSTER) {
            findings.add(new Finding("WRONG_CLUSTER", Severity.MEDIUM, "错题有待消化",
                    "有 " + input.wrongQuestionCount + " 道错题还没有解决，建议做一次错题重练并回看解析。",
                    StudyTaskType.WRONG_QUESTIONS, input.wrongQuestionCount));
        }

        if (input.speakingEventsLast7Days == 0) {
            findings.add(new Finding("SPEAKING_STALE", Severity.LOW, "口语练习中断",
                    input.daysSinceLastEvent > 0
                            ? "已经 " + input.daysSinceLastEvent + " 天没有记录到口语练习，跟读 5 个单词即可。"
                            : "最近 7 天没有口语练习记录，跟读 5 个单词即可。",
                    StudyTaskType.SPEAKING, input.speakingEventsLast7Days));
        }

        if (input.speakingEventsLast7Days > 0 && input.speakingEventsLast7Days < 5) {
            findings.add(new Finding("SPEAKING_THIN", Severity.INFO, "口语样本偏少",
                    "近 7 天只有 " + input.speakingEventsLast7Days
                            + " 次口语记录，暂不评价流利度；继续积累再判断。",
                    StudyTaskType.SPEAKING, input.speakingEventsLast7Days));
        }

        if (input.examAttempts == 0) {
            findings.add(new Finding("EXAM_NONE", Severity.INFO, "还没有模考记录",
                    "完成一次模考才能得到题型层面的薄弱项统计。", StudyTaskType.MOCK_EXAM, 0));
        }

        if (input.daysSinceLastEvent >= 3 && input.formalEventCount > 0) {
            findings.add(new Finding("INACTIVE", Severity.MEDIUM, "学习中断",
                    "已经 " + input.daysSinceLastEvent + " 天没有学习记录，建议从到期复习开始恢复节奏。",
                    StudyTaskType.DUE_REVIEW, input.daysSinceLastEvent));
        }

        Collections.sort(findings, new Comparator<Finding>() {
            @Override
            public int compare(Finding left, Finding right) {
                int bySeverity = left.severity.ordinal() - right.severity.ordinal();
                return bySeverity != 0 ? bySeverity : left.code.compareTo(right.code);
            }
        });
        return findings;
    }
}

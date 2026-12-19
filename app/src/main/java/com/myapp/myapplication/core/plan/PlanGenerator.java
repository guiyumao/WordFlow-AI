package com.myapp.myapplication.core.plan;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Deterministic daily-plan generator. No model call, no randomness, no hidden state: the same
 * {@link PlanInput} always yields the same plan, which is what makes P4 testable offline.
 *
 * <p>Ordering of concerns is fixed: clear the review backlog, then feed new words, then repair
 * weak material, then exam-oriented drills, then whatever fits the remaining time. Any deviation
 * from the goal targets is reported through {@link Plan#adjustReason} so the user is never
 * silently re-planned.</p>
 */
public final class PlanGenerator {

    public static final int MAX_TASKS = 5;
    private static final int DEFAULT_MINUTES = 30;
    /** Backlog above this multiple of the daily review target is treated as "too much". */
    private static final double BACKLOG_PRESSURE = 1.5;
    private static final int EXAM_URGENT_DAYS = 30;
    private static final int EXAM_SOON_DAYS = 60;

    private PlanGenerator() {
    }

    public static class PlannedTask {
        public final StudyTaskType type;
        public final String sourceRef;
        public final String reason;
        public final int priority;
        public final int estMinutes;
        public final int targetCount;
        public final int sortOrder;

        PlannedTask(StudyTaskType type, String sourceRef, String reason, int estMinutes,
                    int targetCount, int sortOrder) {
            this.type = type;
            this.sourceRef = sourceRef;
            this.reason = reason;
            this.priority = type.priority;
            this.estMinutes = estMinutes;
            this.targetCount = targetCount;
            this.sortOrder = sortOrder;
        }
    }

    public static class Plan {
        public final List<PlannedTask> tasks;
        public final String adjustReason;
        public final int totalMinutes;
        public final int dueBacklog;

        Plan(List<PlannedTask> tasks, String adjustReason, int totalMinutes, int dueBacklog) {
            this.tasks = tasks;
            this.adjustReason = adjustReason;
            this.totalMinutes = totalMinutes;
            this.dueBacklog = dueBacklog;
        }
    }

    public static Plan generate(PlanInput input) {
        List<PlannedTask> tasks = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        int budget = Math.max(10, input.dailyMinutes > 0 ? input.dailyMinutes : DEFAULT_MINUTES);
        int remaining = budget;
        int reviewTarget = Math.max(0, input.dailyReviewTarget);

        // --- 1. Due reviews always come first ---------------------------------------------
        int reviewAllowance = Math.max(0, reviewTarget - Math.max(0, input.reviewsDoneToday));
        int dueForToday = Math.min(Math.max(0, input.dueBacklog), reviewAllowance);
        if (dueForToday > 0) {
            int est = clamp(Math.round(dueForToday * 0.4f), 3, Math.min(45, remaining));
            add(tasks, new PlannedTask(StudyTaskType.DUE_REVIEW, null,
                    dueForToday + " 张卡片已到期，先清复习再学新词",
                    est, dueForToday, tasks.size()));
            remaining -= est;
        } else if (input.dueBacklog > 0 && input.reviewsDoneToday > 0) {
            notes.add("今日复习配额已用完，仍有 " + input.dueBacklog + " 张卡片待复习");
        }

        // --- 2. New words, throttled by backlog pressure ----------------------------------
        int originalNewTarget = Math.max(0, input.dailyNewTarget
                - Math.max(0, input.newWordsDoneToday));
        int newTarget = originalNewTarget;
        boolean throttled = false;
        if (reviewTarget > 0 && input.dueBacklog > reviewTarget * BACKLOG_PRESSURE
                && newTarget > 0) {
            int reduced = Math.max(1, newTarget / 2);
            if (reduced < newTarget) {
                newTarget = reduced;
                throttled = true;
            }
        }
        if (input.newWordsAvailable <= 0 && newTarget > 0) {
            notes.add("当前词包没有更多新词，建议导入词库或切换词包");
            newTarget = 0;
        }
        newTarget = Math.min(newTarget, Math.max(0, input.newWordsAvailable));
        if (newTarget > 0 && remaining >= 5) {
            int est = clamp(Math.round(newTarget * 0.5f), 5, remaining);
            if (throttled) {
                notes.add("复习积压 " + input.dueBacklog + " 张，今日新词已从 "
                        + originalNewTarget + " 降到 " + newTarget);
            }
            add(tasks, new PlannedTask(StudyTaskType.NEW_WORDS, null,
                    throttled ? "复习压力较大，今日只安排 " + newTarget + " 个新词"
                            : "按每日目标 " + newTarget + " 个新词推进",
                    est, newTarget, tasks.size()));
            remaining -= est;
        } else if (newTarget > 0 && remaining < 5) {
            notes.add("今日时间只够清复习，新词留到明天");
        }

        // --- 3. Repair weak words ---------------------------------------------------------
        if (input.weakWordCount > 0 && remaining >= 5 && !hasType(tasks, StudyTaskType.WEAK_WORDS)) {
            int target = Math.min(input.weakWordCount, Math.max(3, budget / 4));
            int est = clamp(target / 3, 4, remaining);
            add(tasks, new PlannedTask(StudyTaskType.WEAK_WORDS, null,
                    input.weakWordCount + " 个词曾遗忘且未稳固，优先回炉", est, target, tasks.size()));
            remaining -= est;
        }

        // --- 4. Exam-oriented drills ------------------------------------------------------
        long daysToExam = daysToExam(input.dateKey, input.examDate);
        boolean examScheduled = daysToExam >= 0;
        if (input.paperCount > 0) {
            if (examScheduled && daysToExam <= EXAM_URGENT_DAYS && remaining >= 15) {
                int est = Math.min(30, remaining);
                add(tasks, new PlannedTask(StudyTaskType.MOCK_EXAM, null,
                        "距考试还有 " + daysToExam + " 天，建议完整模考一次",
                        est, 1, tasks.size()));
                remaining -= est;
            } else if (examScheduled && daysToExam <= EXAM_SOON_DAYS && remaining >= 10) {
                int est = Math.min(15, remaining);
                add(tasks, new PlannedTask(StudyTaskType.READING, null,
                        "距考试 " + daysToExam + " 天，保持阅读手感", est, 1, tasks.size()));
                remaining -= est;
            } else if (!examScheduled && remaining >= 10) {
                int est = Math.min(12, remaining);
                add(tasks, new PlannedTask(StudyTaskType.READING, null,
                        "巩固阅读与长难句理解", est, 1, tasks.size()));
                remaining -= est;
            }
        }

        // --- 5. Wrong questions -----------------------------------------------------------
        if (input.wrongQuestionCount > 0 && remaining >= 6
                && !hasType(tasks, StudyTaskType.WRONG_QUESTIONS)) {
            int target = Math.min(5, input.wrongQuestionCount);
            int est = clamp(target * 2, 6, remaining);
            add(tasks, new PlannedTask(StudyTaskType.WRONG_QUESTIONS, null,
                    input.wrongQuestionCount + " 道错题尚未攻克", est, target, tasks.size()));
            remaining -= est;
        }

        // --- 6. Speaking, only nudged when the learner has been silent ---------------------
        if (input.speakingPracticesLast7Days == 0 && remaining >= 6
                && !hasType(tasks, StudyTaskType.SPEAKING)) {
            int est = Math.min(8, remaining);
            add(tasks, new PlannedTask(StudyTaskType.SPEAKING, null,
                    "近 7 天没有口语练习，跟读 5 个单词即可", est, 5, tasks.size()));
            remaining -= est;
        }

        // --- 7. Output drills when there is still room ------------------------------------
        // A configured model is what makes an AI drill real rather than a canned sample, so these
        // two are gated on it. Dialogue is offered first because it costs fewer minutes than
        // composing a paragraph; the final sort still orders the list by priority.
        if (remaining >= 8 && input.aiConfigured && input.aiDialoguesLast7Days == 0
                && !hasType(tasks, StudyTaskType.AI_DRILL)) {
            int est = Math.min(10, remaining);
            add(tasks, new PlannedTask(StudyTaskType.AI_DRILL, null,
                    "近 7 天没有 AI 情景对话，聊 3 轮即可", est, 3, tasks.size()));
            remaining -= est;
        }
        if (remaining >= 10 && input.aiConfigured && !hasType(tasks, StudyTaskType.WRITING)) {
            int est = Math.min(15, remaining);
            add(tasks, new PlannedTask(StudyTaskType.WRITING, null,
                    "用一段英文写作检验今日词汇", est, 1, tasks.size()));
            remaining -= est;
        }

        sort(tasks);

        if (tasks.isEmpty()) {
            notes.add(0, "当前没有可执行的到期任务，先去词库选一个词包吧");
        }
        String adjustReason = notes.isEmpty() ? null : join(notes);
        return new Plan(tasks, adjustReason, budget - remaining, Math.max(0, input.dueBacklog));
    }

    private static void add(List<PlannedTask> tasks, PlannedTask task) {
        if (tasks.size() >= MAX_TASKS) {
            return;
        }
        tasks.add(task);
    }

    private static boolean hasType(List<PlannedTask> tasks, StudyTaskType type) {
        for (PlannedTask task : tasks) {
            if (task.type == type) {
                return true;
            }
        }
        return false;
    }

    private static void sort(List<PlannedTask> tasks) {
        Collections.sort(tasks, new Comparator<PlannedTask>() {
            @Override
            public int compare(PlannedTask left, PlannedTask right) {
                if (left.priority != right.priority) {
                    return right.priority - left.priority;
                }
                return left.sortOrder - right.sortOrder;
            }
        });
    }

    private static String join(List<String> notes) {
        StringBuilder builder = new StringBuilder();
        for (String note : notes) {
            if (builder.length() > 0) {
                builder.append("；");
            }
            builder.append(note);
        }
        return builder.toString();
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) {
            return Math.max(1, max);
        }
        return Math.max(min, Math.min(max, value));
    }

    /** Days from {@code todayKey} to {@code examDate}; -1 when unknown or already past. */
    static long daysToExam(String todayKey, String examDate) {
        if (todayKey == null || examDate == null || examDate.trim().isEmpty()) {
            return -1;
        }
        try {
            LocalDate today = LocalDate.parse(todayKey);
            LocalDate exam = LocalDate.parse(examDate.trim());
            long days = ChronoUnit.DAYS.between(today, exam);
            return days >= 0 ? days : -1;
        } catch (RuntimeException error) {
            return -1;
        }
    }
}

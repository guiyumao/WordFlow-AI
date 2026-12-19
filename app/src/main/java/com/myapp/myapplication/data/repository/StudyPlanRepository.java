package com.myapp.myapplication.data.repository;

import androidx.lifecycle.LiveData;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.plan.PlanGenerator;
import com.myapp.myapplication.core.plan.PlanInput;
import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.dao.ExamDao;
import com.myapp.myapplication.data.local.dao.LearningGoalDao;
import com.myapp.myapplication.data.local.dao.StudyEventDao;
import com.myapp.myapplication.data.local.dao.StudyPlanDao;
import com.myapp.myapplication.data.local.dao.StudyTaskDao;
import com.myapp.myapplication.data.local.dao.UserSettingDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.DailyStudyPlanEntity;
import com.myapp.myapplication.data.local.entity.LearningGoalRevisionEntity;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;
import com.myapp.myapplication.data.local.entity.StudyTaskEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Owns the dynamic study plan: goal revisions, the daily plan, its tasks and the unified study
 * event log.
 *
 * <p>All writes happen inside a single transaction so a plan regeneration can never leave a plan
 * row pointing at tasks it did not create. Task progress is keyed by {@link StudyTaskType}
 * rather than by task id because the review pipeline only knows "a review just happened".</p>
 */
public class StudyPlanRepository {

    public static final String SETTING_AI_CONFIGURED = "ai_configured";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final AppDatabase database;
    private final AppExecutors executors;
    private final LearningGoalDao goalDao;
    private final StudyPlanDao planDao;
    private final StudyTaskDao taskDao;
    private final StudyEventDao eventDao;
    private final com.myapp.myapplication.data.local.dao.LearningPlanDao legacyPlanDao;
    private final com.myapp.myapplication.data.local.dao.UserWordProgressDao progressDao;
    private final com.myapp.myapplication.data.local.dao.ReviewLogDao reviewLogDao;
    private final ExamDao examDao;
    private final UserSettingDao settingDao;

    public StudyPlanRepository(AppDatabase database, AppExecutors executors) {
        this.database = database;
        this.executors = executors;
        this.goalDao = database.learningGoalDao();
        this.planDao = database.studyPlanDao();
        this.taskDao = database.studyTaskDao();
        this.eventDao = database.studyEventDao();
        this.legacyPlanDao = database.learningPlanDao();
        this.progressDao = database.userWordProgressDao();
        this.reviewLogDao = database.reviewLogDao();
        this.examDao = database.examDao();
        this.settingDao = database.userSettingDao();
    }

    public interface GoalCallback {
        void onSaved(LearningGoalRevisionEntity goal);
    }

    public interface PlanCallback {
        void onPlan(DailyStudyPlanEntity plan);
    }

    public static class GoalDraft {
        public String examSystem = "CET4";
        public String examDate;
        public String activePackId;
        public int dailyMinutes = 30;
        public int dailyNewTarget = 20;
        public int dailyReviewTarget = 100;
        public String learnerLevel;
        public String weakSkills;
        public boolean aiRecommendEnabled = true;
    }

    // ---------------------------------------------------------------- observation

    public LiveData<LearningGoalRevisionEntity> observeActiveGoal() {
        return goalDao.observeActive();
    }

    public LiveData<List<LearningGoalRevisionEntity>> observeGoalHistory() {
        return goalDao.observeHistory();
    }

    public LiveData<DailyStudyPlanEntity> observePlanFor(String dateKey) {
        return planDao.observeByDate(dateKey);
    }

    public LiveData<List<StudyTaskEntity>> observeTasks(String planId) {
        return taskDao.observeByPlan(planId);
    }

    public LiveData<List<DailyStudyPlanEntity>> observeRecentPlans(int limit) {
        return planDao.observeRecent(limit);
    }

    public LiveData<List<StudyEventEntity>> observeRecentEvents(int limit) {
        return eventDao.observeRecent(limit);
    }

    // ---------------------------------------------------------------- goal

    /**
     * Saves a new goal revision. The previous revision is closed, never overwritten, so a plan
     * generated last week still knows which targets it was measured against.
     */
    public void savePackGoal(String pack, int newLimit, int reviewLimit, GoalCallback callback) {
        executors.diskIO().execute(() -> {
            var old = goalDao.getActiveSync();
            GoalDraft draft = new GoalDraft();
            if (old != null) {
                draft.dailyMinutes = old.dailyMinutes;
                draft.learnerLevel = old.learnerLevel;
                draft.weakSkills = old.weakSkills;
                draft.aiRecommendEnabled = old.aiRecommendEnabled == 1;
                draft.examDate = old.examDate;
                draft.examSystem = old.examSystem;
            }
            if (pack.startsWith("CET") || pack.startsWith("KAOYAN") || pack.equals("IELTS")) draft.examSystem = pack;
            draft.activePackId = pack;
            draft.dailyNewTarget = newLimit;
            draft.dailyReviewTarget = reviewLimit;
            saveGoal(draft, callback);
        });
    }

    public void saveGoal(GoalDraft draft, GoalCallback callback) {
        executors.diskIO().execute(() -> {
            LearningGoalRevisionEntity saved;
            try {
                saved = database.runInTransaction(() -> saveGoalSync(draft));
            } catch (RuntimeException error) {
                saved = null;
            }
            LearningGoalRevisionEntity result = saved;
            if (result != null) {
                generateTodaySync("学习目标已更新为每日 " + result.dailyNewTarget + " 新词 / "
                        + result.dailyReviewTarget + " 复习");
            }
            executors.mainThread().execute(() -> callback.onSaved(result));
        });
    }

    private LearningGoalRevisionEntity saveGoalSync(GoalDraft draft) {
        long now = System.currentTimeMillis();
        int nextRevision = goalDao.maxRevisionNoSync() + 1;
        goalDao.closeActive(now);

        String examSystem = isEmpty(draft.examSystem) ? "CET4" : draft.examSystem;
        LearningGoalRevisionEntity revision = new LearningGoalRevisionEntity(
                UUID.randomUUID().toString(),
                nextRevision,
                examSystem,
                emptyToNull(draft.examDate),
                clamp(draft.dailyMinutes, 5, 480),
                clamp(draft.dailyNewTarget, 0, 200),
                clamp(draft.dailyReviewTarget, 0, 800),
                emptyToNull(draft.learnerLevel),
                emptyToNull(draft.weakSkills),
                draft.aiRecommendEnabled ? 1 : 0,
                now,
                Long.MAX_VALUE,
                now,
                1);
        goalDao.insert(revision);

        // Keep the legacy single-row plan in sync: the review queue and the pack switcher still
        // read from it, and silently diverging limits would make "today's plan" a lie.
        String packId = isEmpty(draft.activePackId) ? examSystem : draft.activePackId;
        legacyPlanDao.upsert(new LearningPlanEntity(packId, revision.dailyNewTarget,
                revision.dailyReviewTarget, revision.examDate, now));

        insertEventSync(new StudyEventEntity(UUID.randomUUID().toString(),
                StudyEventEntity.TYPE_GOAL_CHANGED, "PLAN", null, packId, revision.id, 0, now,
                "goal:" + revision.id, 0, StudyEventEntity.ORIGIN_LOCAL, 1));
        return revision;
    }

    // ---------------------------------------------------------------- plan generation

    /** Generates today's plan unless one already exists for today. */
    public void ensureTodayPlan(PlanCallback callback) {
        executors.diskIO().execute(() -> {
            String todayKey = DayKeys.key(DayKeys.today());
            DailyStudyPlanEntity existing = planDao.getByDateSync(todayKey);
            DailyStudyPlanEntity plan = existing != null ? existing : generateTodaySync(null);
            executors.mainThread().execute(() -> callback.onPlan(plan));
        });
    }

    public void regenerateToday(String reason, PlanCallback callback) {
        executors.diskIO().execute(() -> {
            DailyStudyPlanEntity plan = generateTodaySync(reason);
            executors.mainThread().execute(() -> callback.onPlan(plan));
        });
    }

    private DailyStudyPlanEntity generateTodaySync(String reason) {
        String todayKey = DayKeys.key(DayKeys.today());
        LocalDate today = DayKeys.today();
        long now = System.currentTimeMillis();
        long startOfDay = DayKeys.startOfDay(today);

        LearningGoalRevisionEntity goal = goalDao.getActiveSync();
        if (goal == null) {
            goal = createDefaultGoalSync();
        }
        final LearningGoalRevisionEntity activeGoal = goal;
        LearningPlanEntity legacy = legacyPlanDao.getPlanSync();
        String packId = legacy != null && !isEmpty(legacy.activePackId)
                ? legacy.activePackId
                : goal.examSystem;

        PlanInput input = new PlanInput();
        input.dateKey = todayKey;
        input.goalRevisionId = goal.id;
        input.examSystem = goal.examSystem;
        input.examDate = goal.examDate;
        input.dailyMinutes = goal.dailyMinutes > 0 ? goal.dailyMinutes : 30;
        input.dailyNewTarget = Math.max(0, goal.dailyNewTarget);
        input.dailyReviewTarget = Math.max(0, goal.dailyReviewTarget);
        input.dueBacklog = progressDao.countDueSync(packId, now);
        input.reviewsDoneToday = reviewLogDao.countRatedCardsSince(
                packId, UserWordProgressEntity.STATE_REVIEW, startOfDay);
        input.newWordsDoneToday = reviewLogDao.countRatedCardsSince(
                packId, UserWordProgressEntity.STATE_NEW, startOfDay);
        input.newWordsAvailable = progressDao.countNewCandidatesSync(packId);
        input.weakWordCount = progressDao.countWeakWordsSync(packId);
        input.wrongQuestionCount = examDao.countUnresolvedWrongSync();
        input.paperCount = examDao.countPapersSync();
        input.speakingPracticesLast7Days = eventDao.countSince(
                StudyEventEntity.TYPE_SPEAKING, now - 7 * DAY_MS);
        input.aiDialoguesLast7Days = eventDao.countSince(
                StudyEventEntity.TYPE_AI_DIALOGUE, now - 7 * DAY_MS);
        input.aiConfigured = isAiConfiguredSync();
        input.minutesStudiedToday = eventDao.sumDurationBetween(startOfDay, now) / 60;

        PlanGenerator.Plan generated = PlanGenerator.generate(input);

        return database.runInTransaction(() -> {
            DailyStudyPlanEntity existing = planDao.getByDateSync(todayKey);
            int version = existing == null ? 1 : existing.planVersion + 1;
            String planId = existing == null ? UUID.randomUUID().toString() : existing.id;
            String adjust = joinReason(reason, generated.adjustReason);

            DailyStudyPlanEntity row = new DailyStudyPlanEntity(planId, todayKey,
                    activeGoal.id, now, input.dailyMinutes, "ACTIVE", adjust, version,
                    generated.dueBacklog);
            planDao.insert(row);

            if (existing != null) {
                // Keep finished/skipped work, drop stale pending cards, then rebuild.
                taskDao.deletePendingForPlan(planId);
            }
            List<StudyTaskEntity> rows = new ArrayList<>();
            for (PlanGenerator.PlannedTask planned : generated.tasks) {
                if (existing != null && hasFinished(todayKey, planned.type)) {
                    continue;
                }
                rows.add(new StudyTaskEntity(UUID.randomUUID().toString(), planId,
                        planned.type.name(), planned.sourceRef, planned.reason, planned.priority,
                        planned.estMinutes, planned.targetCount, 0,
                        StudyTaskEntity.STATUS_PENDING, now, 0, planned.sortOrder));
            }
            if (!rows.isEmpty()) {
                taskDao.insertAll(rows);
            }
            return row;
        });
    }

    private boolean hasFinished(String planDate, StudyTaskType type) {
        DailyStudyPlanEntity plan = planDao.getByDateSync(planDate);
        if (plan == null) {
            return false;
        }
        for (StudyTaskEntity task : taskDao.getByPlanSync(plan.id)) {
            if (type.name().equals(task.taskType)
                    && StudyTaskEntity.STATUS_DONE.equals(task.status)) {
                return true;
            }
        }
        return false;
    }

    private LearningGoalRevisionEntity createDefaultGoalSync() {
        long now = System.currentTimeMillis();
        LearningPlanEntity legacy = legacyPlanDao.getPlanSync();
        LearningGoalRevisionEntity goal = new LearningGoalRevisionEntity(
                UUID.randomUUID().toString(),
                1,
                legacy != null && !isEmpty(legacy.activePackId) ? legacy.activePackId : "CET4",
                legacy != null ? emptyToNull(legacy.targetExamDate) : null,
                legacy != null && legacy.dailyNewLimit > 0 ? 30 : 30,
                legacy != null && legacy.dailyNewLimit > 0 ? legacy.dailyNewLimit : 20,
                legacy != null && legacy.dailyReviewLimit > 0 ? legacy.dailyReviewLimit : 100,
                null, null, 1, now, Long.MAX_VALUE, now, 1);
        goalDao.insert(goal);
        return goal;
    }

    // ---------------------------------------------------------------- task progress

    /**
     * Moves the task of {@code type} by {@code delta}. Negative deltas (undo) restore the
     * previous status instead of deleting the task, so "撤销评分 → 进度回退" is visible.
     *
     * <p>Runs on the caller's thread and inside the caller's transaction when invoked from the
     * review pipeline; that is why the synchronous variant is package visible.</p>
     */
    public void advanceTask(StudyTaskType type, int delta, int durationSec, String sourceRecordId,
                            String idempotencyKey) {
        executors.diskIO().execute(() -> database.runInTransaction(() ->
                advanceTaskSync(type, delta, durationSec, sourceRecordId, idempotencyKey)));
    }

    void advanceTaskSync(StudyTaskType type, int delta, int durationSec, String sourceRecordId,
                         String idempotencyKey) {
        long now = System.currentTimeMillis();
        StudyTaskEntity task = resolveTask(type);
        if (task != null) {
            int done = Math.max(0, Math.min(Math.max(task.targetCount, task.doneCount),
                    task.doneCount + delta));
            boolean complete = task.targetCount > 0 && done >= task.targetCount;
            taskDao.updateProgress(task.id, done,
                    complete ? StudyTaskEntity.STATUS_DONE : StudyTaskEntity.STATUS_IN_PROGRESS,
                    complete ? now : 0);
            if (complete && !StudyTaskEntity.STATUS_DONE.equals(task.status)) {
                insertEventSync(new StudyEventEntity(UUID.randomUUID().toString(),
                        StudyEventEntity.TYPE_TASK_DONE, "PLAN", task.id, task.sourceRef,
                        null, 0, now, "task:" + task.id, 0,
                        StudyEventEntity.ORIGIN_LOCAL, 1));
            }
        }
        if (idempotencyKey != null) {
            insertEventSync(new StudyEventEntity(UUID.randomUUID().toString(),
                    eventTypeFor(type),
                    type.module.name(), task != null ? task.id : null, type.name(),
                    sourceRecordId, Math.max(0, durationSec), now, idempotencyKey, 0,
                    StudyEventEntity.ORIGIN_LOCAL, 1));
        }
    }

    /**
     * Maps a task to the study event it produces.
     *
     * <p>Every task used to be recorded as {@code WORD_REVIEW}, which silently polluted the
     * diagnosis: three speaking sessions would have counted as three vocabulary reviews. The event
     * type is what the statistics read, so it has to describe what actually happened.</p>
     */
    static String eventTypeFor(StudyTaskType type) {
        if (type == null) {
            return StudyEventEntity.TYPE_PRACTICE;
        }
        switch (type) {
            case NEW_WORDS:
                return StudyEventEntity.TYPE_WORD_FIRST_LEARN;
            case DUE_REVIEW:
            case WEAK_WORDS:
                return StudyEventEntity.TYPE_WORD_REVIEW;
            case WRONG_QUESTIONS:
                return StudyEventEntity.TYPE_WRONG_RETRY;
            case SPEAKING:
                return StudyEventEntity.TYPE_SPEAKING;
            case LISTENING:
                return StudyEventEntity.TYPE_LISTENING;
            case WRITING:
                return StudyEventEntity.TYPE_WRITING_REVIEW;
            case TRANSLATION:
                return StudyEventEntity.TYPE_TRANSLATION_REVIEW;
            case READING:
            case MOCK_EXAM:
                return StudyEventEntity.TYPE_EXAM_ATTEMPT;
            case AI_DRILL:
            default:
                return StudyEventEntity.TYPE_PRACTICE;
        }
    }

    /**
     * Reverses one review: the original event is voided (kept for audit) and the task counter
     * steps back. Called from inside the review undo transaction.
     */
    void undoReviewSync(StudyTaskType type, String logId) {
        long now = System.currentTimeMillis();
        eventDao.voidByKey("review:" + logId);
        StudyTaskEntity task = resolveTask(type);
        if (task != null) {
            int done = Math.max(0, task.doneCount - 1);
            boolean stillComplete = task.targetCount > 0 && done >= task.targetCount;
            taskDao.updateProgress(task.id, done,
                    stillComplete ? StudyTaskEntity.STATUS_DONE
                            : StudyTaskEntity.STATUS_IN_PROGRESS,
                    stillComplete ? task.completedAt : 0);
        }
        insertEventSync(new StudyEventEntity(UUID.randomUUID().toString(),
                StudyEventEntity.TYPE_RATING_UNDONE, "VOCABULARY", task != null ? task.id : null,
                type.name(), logId, 0, now, "undo:" + logId, 0,
                StudyEventEntity.ORIGIN_LOCAL, 1));
    }

    private StudyTaskEntity resolveTask(StudyTaskType type) {
        DailyStudyPlanEntity plan = planDao.getByDateSync(DayKeys.key(DayKeys.today()));
        StudyTaskEntity task = plan == null ? null
                : taskDao.findTaskInPlanSync(plan.id, type.name());
        return task != null ? task : taskDao.findOpenTaskSync(type.name());
    }

    public void completeTask(String taskId) {
        executors.diskIO().execute(() -> {
            long now = System.currentTimeMillis();
            StudyTaskEntity task = taskDao.getByIdSync(taskId);
            if (task == null) {
                return;
            }
            taskDao.updateProgress(taskId, Math.max(task.targetCount, task.doneCount),
                    StudyTaskEntity.STATUS_DONE, now);
            insertEventSync(new StudyEventEntity(UUID.randomUUID().toString(),
                    StudyEventEntity.TYPE_TASK_DONE, "PLAN", taskId, task.sourceRef, null, 0, now,
                    "taskdone:" + taskId, 0, StudyEventEntity.ORIGIN_LOCAL, 1));
        });
    }

    public void skipTask(String taskId) {
        executors.diskIO().execute(() ->
                taskDao.setStatus(taskId, StudyTaskEntity.STATUS_SKIPPED, System.currentTimeMillis()));
    }

    /** Records a non-vocabulary study event (speaking, writing, exam attempt …). */
    public void recordEvent(String eventType, String module, String resourceRef, int durationSec,
                            String idempotencyKey, boolean formal) {
        executors.diskIO().execute(() -> insertEventSync(new StudyEventEntity(
                UUID.randomUUID().toString(), eventType, module, null, resourceRef, null,
                Math.max(0, durationSec), System.currentTimeMillis(), idempotencyKey, 0,
                formal ? StudyEventEntity.ORIGIN_LOCAL : StudyEventEntity.ORIGIN_PREVIEW,
                formal ? 1 : 0)));
    }

    public void voidEvent(String idempotencyKey) {
        executors.diskIO().execute(() -> eventDao.voidByKey(idempotencyKey));
    }

    private void insertEventSync(StudyEventEntity event) {
        if (event == null || event.idempotencyKey == null) {
            return;
        }
        if (eventDao.countByKey(event.idempotencyKey) > 0) {
            return;
        }
        eventDao.insert(event);
    }

    private boolean isAiConfiguredSync() {
        com.myapp.myapplication.data.local.entity.UserSettingEntity setting =
                settingDao.getByKeySync(SETTING_AI_CONFIGURED);
        return setting != null && "1".equals(setting.value);
    }

    // ---------------------------------------------------------------- helpers

    private static String joinReason(String first, String second) {
        if (isEmpty(first)) {
            return isEmpty(second) ? null : second;
        }
        return isEmpty(second) ? first : first + "；" + second;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String emptyToNull(String value) {
        return isEmpty(value) ? null : value.trim();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

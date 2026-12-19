package com.myapp.myapplication.data.repository;

import android.util.Log;
import com.myapp.myapplication.core.learn.SensePrompt;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;

import androidx.lifecycle.LiveData;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.fsrs.FsrsScheduler;
import com.myapp.myapplication.data.local.dao.LearningPlanDao;
import com.myapp.myapplication.data.local.dao.ReviewLogDao;
import com.myapp.myapplication.data.local.dao.StudySessionDao;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao.DailyQueueCounts;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.ReviewLogEntity;
import com.myapp.myapplication.data.local.entity.StudySessionEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates FSRS study/review queues, rating updates, review logs, and learning plans.
 */
public class ReviewRepository {

    public static class StudyCard {
        public final UserWordProgressEntity progress;
        public final WordDetailPojo detail;
        public SensePrompt sense;

        public StudyCard(UserWordProgressEntity progress, WordDetailPojo detail) {
            this.progress = progress;
            this.detail = detail;
        }
    }

    public interface QueueCallback {
        void onLoaded(List<StudyCard> cards);
    }

    public interface RatingCallback {
        void onSaved(ReviewReceipt saved);
    }

    public static class ReviewReceipt {
        private final UserWordProgressEntity before;
        private final String logId;
        private final long reviewedAt;

        private ReviewReceipt(UserWordProgressEntity before, String logId, long reviewedAt) {
            this.before = before;
            this.logId = logId;
            this.reviewedAt = reviewedAt;
        }
    }

    private final AppDatabase database;
    private final UserWordProgressDao progressDao;
    private final WordDao wordDao;
    private final ReviewLogDao reviewLogDao;
    private final LearningPlanDao planDao;
    private final StudySessionDao sessionDao;
    private final AppExecutors executors;
    private final FsrsScheduler scheduler = new FsrsScheduler();
    private final StudyPlanRepository studyPlanRepository;

    public ReviewRepository(AppDatabase database, AppExecutors executors) {
        this(database, executors, new StudyPlanRepository(database, executors));
    }

    public ReviewRepository(AppDatabase database, AppExecutors executors,
                            StudyPlanRepository studyPlanRepository) {
        this.database = database;
        this.progressDao = database.userWordProgressDao();
        this.wordDao = database.wordDao();
        this.reviewLogDao = database.reviewLogDao();
        this.planDao = database.learningPlanDao();
        this.sessionDao = database.studySessionDao();
        this.executors = executors;
        this.studyPlanRepository = studyPlanRepository;
    }

    public FsrsScheduler getScheduler() {
        return scheduler;
    }

    public LiveData<LearningPlanEntity> observeLearningPlan() {
        return planDao.observePlan();
    }

    public LiveData<DailyQueueCounts> observeQueueCounts(LearningPlanEntity plan, long now) {
        ZoneId zone = ZoneId.systemDefault();
        long start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
        return progressDao.observeQueueCounts(plan == null ? "KAOYAN_1" : plan.activePackId,
                plan == null ? 20 : plan.dailyNewLimit, plan == null ? 100 : plan.dailyReviewLimit, now, start);
    }

    public void saveLearningPlan(String activePackId, int dailyNewLimit, int dailyReviewLimit, String targetExamDate) {
        executors.diskIO().execute(() ->
                planDao.upsert(new LearningPlanEntity(
                        activePackId,
                        Math.max(1, dailyNewLimit),
                        Math.max(5, dailyReviewLimit),
                        targetExamDate == null ? "" : targetExamDate,
                        System.currentTimeMillis()
                ))
        );
    }

    public LiveData<List<String>> observeRecentHistory() {
        return reviewLogDao.observeRecentHistory();
    }

    public LiveData<List<String>> observeTodayNewWords(int limit) {
        ZoneId zone = ZoneId.systemDefault();
        long startOfDay = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli();
        return reviewLogDao.observeWordsStartedSince(startOfDay, limit);
    }

    public void loadStudyQueue(String packId, boolean reviewOnly, QueueCallback callback) {
        loadStudyQueue(packId,reviewOnly,null,callback);
    }

    public void loadStudyQueue(String packId, boolean reviewOnly, android.content.Context context, QueueCallback callback) {
        executors.diskIO().execute(() -> {
            LearningPlanEntity plan = planDao.getPlanSync();
            int newLimit = plan != null ? plan.dailyNewLimit : 20;
            int reviewLimit = plan != null ? plan.dailyReviewLimit : 100;
            String resolvedPack = (packId != null && !packId.isEmpty())
                    ? packId
                    : (plan != null ? plan.activePackId : "KAOYAN_1");

            long now = System.currentTimeMillis();
            List<StudyCard> queue = new ArrayList<>();

            ZoneId zone = ZoneId.systemDefault();
            long startOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                    .atStartOfDay(zone).toInstant().toEpochMilli();
            int completedReviews = reviewLogDao.countRatedCardsSince(
                    resolvedPack, UserWordProgressEntity.STATE_REVIEW, startOfDay);
            List<UserWordProgressEntity> dueList = new ArrayList<>(progressDao.getDueShortStepsSync(resolvedPack, now));
            dueList.addAll(progressDao.getDueProgressSync(resolvedPack, now, Math.max(0, reviewLimit - completedReviews)));
            var library=context==null?null:com.myapp.myapplication.core.learn.LearnContent.library(context);
            for (UserWordProgressEntity progress : dueList) {
                WordDetailPojo detail = wordDao.getWordDetailSync(progress.wordId);
                if (detail != null) {
                    StudyCard card=new StudyCard(progress,detail);
                    if(library!=null && detail.senses.size()>1){
                        var candidates=SensePrompt.candidates(detail,library);
                        if(!candidates.isEmpty()){
                            var content=com.myapp.myapplication.core.learn.LearnContent.build(detail,resolvedPack,library);
                            if(content!=null) card.sense=SensePrompt.choose(candidates,content.focus(),
                                    LearnStore.senseHistory(database,resolvedPack,progress.wordId));
                        }
                    }
                    queue.add(card);
                }
            }

            // 2. New cards if not reviewOnly
            if (!reviewOnly) {
                int startedNew = reviewLogDao.countRatedCardsSince(
                        resolvedPack, UserWordProgressEntity.STATE_NEW, startOfDay);
                List<Long> newWordIds = progressDao.getFlashcardIdsForPackSync(
                        resolvedPack, Math.max(0, newLimit - startedNew));
                for (Long wordId : newWordIds) {
                    UserWordProgressEntity existing = progressDao.getProgressSync(wordId, resolvedPack);
                    if (existing == null) {
                        existing = new UserWordProgressEntity(
                                UUID.randomUUID().toString(),
                                wordId,
                                resolvedPack,
                                false,
                                false,
                                0,
                                UserWordProgressEntity.STATE_NEW,
                                5.0,
                                0.0,
                                0,
                                0,
                                0L,
                                now,
                                1,
                                now
                        );
                    }
                    WordDetailPojo detail = wordDao.getWordDetailSync(wordId);
                    if (detail != null) {
                        queue.add(new StudyCard(existing, detail));
                    }
                }
            }

            executors.mainThread().execute(() -> callback.onLoaded(queue));
        });
    }

    public void submitReview(UserWordProgressEntity preview, FsrsScheduler.Rating rating,
                             long durationMs, RatingCallback callback) {
        submitReview(preview,rating,durationMs,null,callback);
    }

    public void submitReview(UserWordProgressEntity preview, FsrsScheduler.Rating rating,
                             long durationMs, SensePrompt sense, RatingCallback callback) {
        executors.diskIO().execute(() -> {
            ReviewReceipt saved = null;
            try {
                saved = database.runInTransaction(() -> {
                    UserWordProgressEntity card = progressDao.getProgressSync(preview.wordId, preview.packId);
                    if (card == null) {
                        card = preview;
                    } else if (card.reps != preview.reps || card.lastReviewAt != preview.lastReviewAt) {
                        return null;
                    }
                    var receipt=saveReview(card, rating, durationMs);
                    if(sense!=null && card.fsrsState!=UserWordProgressEntity.STATE_NEW){
                        String outcome=rating==FsrsScheduler.Rating.AGAIN?"WRONG":
                                rating==FsrsScheduler.Rating.HARD?"HELP":"RIGHT";
                        var event=new StudyEventEntity(UUID.randomUUID().toString(),"LEARN_DRILL","VOCABULARY",
                                null,card.packId+"|"+card.wordId+"|SENSE|"+outcome+"|"+sense.meaning,
                                receipt.logId,0,receipt.reviewedAt,"sense:"+receipt.logId,0,"LOCAL",0);
                        if(database.studyEventDao().insert(event)<0) throw new IllegalStateException("Duplicate sense review");
                    }
                    return receipt;
                });
            } catch (RuntimeException error) {
                Log.e("ReviewRepository", "Could not persist review", error);
            }
            ReviewReceipt result = saved;
            executors.mainThread().execute(() -> callback.onSaved(result));
        });
    }

    ReviewReceipt saveReview(UserWordProgressEntity card, FsrsScheduler.Rating rating, long durationMs) {
        long now = System.currentTimeMillis();
        FsrsScheduler.SchedulingResult result = scheduler.schedule(card, rating, now);
        ReviewLogEntity log = new ReviewLogEntity(
                UUID.randomUUID().toString(), card.id, rating.value, card.fsrsState,
                card.stability, card.difficulty, result.elapsedDays, result.scheduledDays,
                Math.max(0L, durationMs), now, 1, scheduler.algorithmVersion());

        UserWordProgressEntity updated = new UserWordProgressEntity(
                card.id, card.wordId, card.packId, card.isInWordbook, card.isFavorite,
                computeMasteryLevel(result), result.nextState, result.nextDifficulty,
                result.nextStability, result.nextReps, result.nextLapses, now, result.nextDueAt, 1,
                Math.max(now, card.updatedAt + 1));
        progressDao.upsert(updated);
        reviewLogDao.insert(log);
        // Credit today's plan task and the unified event log in the same transaction, so a
        // rating can never land in FSRS without also moving the task it belongs to.
        studyPlanRepository.advanceTaskSync(
                card.fsrsState == UserWordProgressEntity.STATE_NEW
                        ? com.myapp.myapplication.core.plan.StudyTaskType.NEW_WORDS
                        : com.myapp.myapplication.core.plan.StudyTaskType.DUE_REVIEW,
                1, (int) Math.max(0, durationMs / 1000L), log.id, "review:" + log.id);
        return new ReviewReceipt(card, log.id, now);
    }

    public void undoReview(ReviewReceipt receipt, long sessionStartedAt, java.util.function.Consumer<Boolean> callback) {
        executors.diskIO().execute(() -> {
            boolean undone = false;
            try {
                undone = database.runInTransaction(() -> {
                    UserWordProgressEntity before = receipt.before;
                    UserWordProgressEntity current = progressDao.getProgressSync(before.wordId, before.packId);
                    if (current == null || current.reps != before.reps + 1 || current.lastReviewAt != receipt.reviewedAt) {
                        return false;
                    }
                    long now = System.currentTimeMillis();
                    if (reviewLogDao.voidRating(receipt.logId, now) != 1) return false;
                    progressDao.upsert(new UserWordProgressEntity(
                            before.id, before.wordId, before.packId, current.isInWordbook, current.isFavorite,
                            before.masteryLevel, before.fsrsState, before.difficulty, before.stability,
                            before.reps, before.lapses, before.lastReviewAt, before.dueAt, 1,
                            Math.max(now, current.updatedAt + 1)));
                    database.studyEventDao().voidByKey("sense:"+receipt.logId);
                    sessionDao.deleteVocabularySession(sessionStartedAt);
                    studyPlanRepository.undoReviewSync(
                            before.fsrsState == UserWordProgressEntity.STATE_NEW
                                    ? com.myapp.myapplication.core.plan.StudyTaskType.NEW_WORDS
                                    : com.myapp.myapplication.core.plan.StudyTaskType.DUE_REVIEW,
                            receipt.logId);
                    return true;
                });
            } catch (RuntimeException error) {
                Log.e("ReviewRepository", "Could not undo review", error);
            }
            boolean result = undone;
            executors.mainThread().execute(() -> callback.accept(result));
        });
    }

    public void recordStudySession(String moduleType, int durationSec, int itemsCount, long startedAt) {
        executors.diskIO().execute(() ->
                sessionDao.insert(new StudySessionEntity(
                        UUID.randomUUID().toString(),
                        moduleType,
                        Math.max(1, durationSec),
                        itemsCount,
                        startedAt,
                        System.currentTimeMillis()
                ))
        );
    }

    private int computeMasteryLevel(FsrsScheduler.SchedulingResult res) {
        if (res.nextState == UserWordProgressEntity.STATE_RELEARNING) {
            return 1;
        }
        if (res.nextState == UserWordProgressEntity.STATE_LEARNING) {
            return 2;
        }
        if (res.nextStability >= 21.0) {
            return 5;
        }
        if (res.nextStability >= 7.0) {
            return 4;
        }
        return 3;
    }
}

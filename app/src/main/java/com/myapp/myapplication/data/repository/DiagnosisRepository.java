package com.myapp.myapplication.data.repository;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.diagnosis.DiagnosisEngine;
import com.myapp.myapplication.core.diagnosis.DiagnosisInput;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;

import java.time.LocalDate;
import java.util.List;

/**
 * Assembles a {@link DiagnosisInput} from the database and runs {@link DiagnosisEngine}.
 * All numbers come from stored rows; nothing is estimated or smoothed.
 */
public class DiagnosisRepository {

    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final AppDatabase database;
    private final AppExecutors executors;

    public DiagnosisRepository(AppDatabase database, AppExecutors executors) {
        this.database = database;
        this.executors = executors;
    }

    public interface Callback {
        void onReport(DiagnosisReport report);
    }

    public static class DiagnosisReport {
        public final DiagnosisInput input;
        public final List<DiagnosisEngine.Finding> findings;

        DiagnosisReport(DiagnosisInput input, List<DiagnosisEngine.Finding> findings) {
            this.input = input;
            this.findings = findings;
        }

        public boolean sampleInsufficient() {
            return DiagnosisEngine.isSampleInsufficient(input);
        }
    }

    public void load(Callback callback) {
        executors.diskIO().execute(() -> {
            DiagnosisInput input = buildInput();
            DiagnosisReport report = new DiagnosisReport(input,
                    DiagnosisEngine.evaluate(input));
            executors.mainThread().execute(() -> callback.onReport(report));
        });
    }

    private DiagnosisInput buildInput() {
        long now = System.currentTimeMillis();
        LocalDate today = DayKeys.today();
        String sevenDaysAgo = DayKeys.key(today.minusDays(6));

        DiagnosisInput input = new DiagnosisInput();
        LearningPlanEntity legacy = database.learningPlanDao().getPlanSync();
        String packId = legacy != null && legacy.activePackId != null
                ? legacy.activePackId : "CET4";

        input.learnedWords = database.userWordProgressDao().countLearnedSync();
        input.lapseCount = database.userWordProgressDao().sumLapsesSync();
        input.weakWordCount = database.userWordProgressDao().countWeakWordsSync(packId);
        input.reviewCount = database.reviewLogDao().countTotalSinceSync(0L);
        input.dueBacklog = database.userWordProgressDao().countDueSync(packId, now);
        input.dailyReviewTarget = legacy != null && legacy.dailyReviewLimit > 0
                ? legacy.dailyReviewLimit : 100;
        input.wrongQuestionCount = database.examDao().countUnresolvedWrongSync();
        input.examAttempts = database.examDao().countSubmittedSync();
        input.speakingEventsLast7Days = database.studyEventDao().countSince(
                StudyEventEntity.TYPE_SPEAKING, now - 7 * DAY_MS);
        input.writingEventsLast7Days = database.studyEventDao().countSince(
                StudyEventEntity.TYPE_WRITING_REVIEW, now - 7 * DAY_MS);
        input.planTasksTotal = database.studyTaskDao().countTasksSince(sevenDaysAgo);
        input.planTasksDone = database.studyTaskDao().countDoneTasksSince(sevenDaysAgo);
        input.planDays = database.studyPlanDao().getRecentSync(7).size();
        input.formalEventCount = database.studyEventDao().countFormalSync();

        long lastEventAt = database.studyEventDao().lastFormalEventAtSync();
        input.daysSinceLastEvent = lastEventAt <= 0
                ? -1
                : (int) ((now - lastEventAt) / DAY_MS);
        return input;
    }
}

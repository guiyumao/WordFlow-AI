package com.myapp.myapplication.worker;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.ReviewLogEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.SyncDtos;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import retrofit2.Response;

/**
 * WorkManager background worker for incremental offline-first synchronization.
 */
public class SyncWorker extends Worker {
    public static final String MANUAL_WORK = "wordflow-manual-sync";

    public static Constraints networkRequired() {
        return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    }

    public static androidx.work.Data input(Context context) {
        return new androidx.work.Data.Builder().putString("epoch",
                com.myapp.myapplication.core.session.AccountStore.get(context).epoch()).build();
    }

    public static void schedule(Context context) {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(SyncWorker.class, 15, TimeUnit.MINUTES)
                .setInputData(input(context)).setConstraints(networkRequired()).build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "wordflow-periodic-sync", ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        // V1.3: sync is strictly account-scoped. Guest mode never talks to the server, and a
        // worker that was enqueued before an account switch must not upload another account's rows.
        com.myapp.myapplication.core.session.AccountStore store =
                com.myapp.myapplication.core.session.AccountStore.get(getApplicationContext());
        if (!store.hasSession()) return Result.success();
        String epoch = getInputData().getString("epoch");
        if (epoch == null || !store.bound(RetrofitClient.cachedBaseUrl(), epoch)) return Result.success();
        String scope = store.scopeName();
        if (!scope.equals(com.myapp.myapplication.core.session.AccountScope
                .activeDatabaseName(getApplicationContext()))) {
            return Result.success();
        }
        AppDatabase db = AppDatabase.getInstance(getApplicationContext());
        WordFlowApiService api = RetrofitClient.createService(db.userSettingDao(), WordFlowApiService.class);
        if (!epoch.equals(store.epoch()) || !scope.equals(db.getOpenHelper().getDatabaseName()))
            return Result.success();
        try {
            if (isStopped()) return Result.retry();
            int status = new CheckinSync(db,api).run();
            if (status != 200) {
                if (status == 408 || status == 429 || status >= 500) {
                    // Retryable: record it so the 句库/笔记 status row shows the failure instead of
                    // the previous "已同步" (the personal leg below is never reached on this path).
                    PersonalContentSync.recordFailure(db, status);
                    return Result.retry();
                }
                return Result.failure();
            }
            var app = (com.myapp.myapplication.WordFlowApp)getApplicationContext();
            if (!epoch.equals(store.epoch()) || app.getDatabase() != db) return Result.success();
            app.getCheckInRepository().refreshSummary(null);
        } catch (Exception error) {
            // CheckinSync blew up before the 句库/笔记 leg: offline / unreachable backend lands here.
            PersonalContentSync.recordFailure(db, PersonalContentSync.STATUS_NETWORK_ERROR);
            return Result.retry();
        }
        for (int batch = 0; batch < 8 && !isStopped(); batch++) {
            try {
                int status = sendBatch(db, api);
                if (status == 0) return finishPersonal(db, api);
                if (status >= 400) {
                    if (status == 408 || status == 429 || status >= 500) {
                        PersonalContentSync.recordFailure(db, status);
                        return Result.retry();
                    }
                    return Result.failure();
                }
            } catch (Exception error) {
                PersonalContentSync.recordFailure(db, PersonalContentSync.STATUS_NETWORK_ERROR);
                return Result.retry();
            }
        }
        return Result.retry();
    }

    /** P16: after progress/review batches are drained, push 句库/笔记 and replay local deletes. */
    private Result finishPersonal(AppDatabase db, WordFlowApiService api) {
        try {
            int status = PersonalContentSync.run(db, api);
            if (status == 200) return Result.success();
            return status == 408 || status == 429 || status >= 500 ? Result.retry() : Result.failure();
        } catch (Exception error) {
            return Result.retry();
        }
    }

    private int sendBatch(AppDatabase db, WordFlowApiService api) throws java.io.IOException {
        List<UserWordProgressEntity> dirtyProgress = db.userWordProgressDao().getDirtyProgressSync(100);
        List<ReviewLogEntity> dirtyLogs = db.reviewLogDao().getDirtyLogsSync(200);
        var dirtyAttempts = db.examDao().getDirtySubmissions(40);
        var dirtyWrong = db.examDao().getDirtyWrongQuestions(60);

        if (dirtyProgress.isEmpty() && dirtyLogs.isEmpty() && dirtyAttempts.isEmpty() && dirtyWrong.isEmpty()) {
            return 0;
        }

        List<SyncDtos.ProgressSyncItem> pItems = new ArrayList<>();
        for (UserWordProgressEntity p : dirtyProgress) {
            SyncDtos.ProgressSyncItem item = new SyncDtos.ProgressSyncItem();
            item.id = p.id;
            item.wordId = p.wordId;
            item.packId = p.packId;
            item.isInWordbook = p.isInWordbook;
            item.isFavorite = p.isFavorite;
            item.masteryLevel = p.masteryLevel;
            item.fsrsState = p.fsrsState;
            item.difficulty = p.difficulty;
            item.stability = p.stability;
            item.reps = p.reps;
            item.lapses = p.lapses;
            item.lastReviewAt = p.lastReviewAt;
            item.dueAt = p.dueAt;
            item.updatedAt = p.updatedAt;
            pItems.add(item);
        }

        List<SyncDtos.ReviewLogSyncItem> lItems = new ArrayList<>();
        for (ReviewLogEntity l : dirtyLogs) {
            SyncDtos.ReviewLogSyncItem item = new SyncDtos.ReviewLogSyncItem();
            item.id = l.id;
            item.progressId = l.progressId;
            item.rating = l.rating;
            item.stateBefore = l.stateBefore;
            item.stabilityBefore = l.stabilityBefore;
            item.difficultyBefore = l.difficultyBefore;
            item.elapsedDays = l.elapsedDays;
            item.scheduledDays = l.scheduledDays;
            item.reviewDurationMs = l.reviewDurationMs;
            item.reviewedAt = l.reviewedAt;
            item.voidedAt = l.voidedAt;
            lItems.add(item);
        }

        var exams = new ArrayList<SyncDtos.ExamAttemptSyncItem>();
        for (var attempt : dirtyAttempts) exams.add(new SyncDtos.ExamAttemptSyncItem(attempt));
        var wrongQuestions = new ArrayList<SyncDtos.WrongQuestionSyncItem>();
        for (var wrong : dirtyWrong) wrongQuestions.add(new SyncDtos.WrongQuestionSyncItem(wrong));
        Response<ApiResponse<SyncDtos.SyncBatchResponse>> resp =
                api.syncReviews(new SyncDtos.SyncBatchRequest(pItems, lItems, exams, wrongQuestions)).execute();
        if (!resp.isSuccessful()) return resp.code();
        if (resp.body() == null || resp.body().code != 0 || resp.body().data == null) return 502;

        SyncDtos.SyncBatchResponse data = resp.body().data;
        db.runInTransaction(() -> {
            if (data.syncedProgressIds != null) {
                for (var saved : dirtyProgress) {
                    if (data.syncedProgressIds.contains(saved.id)) {
                        db.userWordProgressDao().markSyncedIfUnchanged(saved.id, saved.updatedAt, saved.reps);
                    }
                }
            }
            if (data.syncedLogIds != null && !data.syncedLogIds.isEmpty()) {
                for (var sent : dirtyLogs) {
                    if (data.syncedLogIds.contains(sent.id)) {
                        db.reviewLogDao().markSyncedIfUnchanged(sent.id, sent.voidedAt);
                    }
                }
            }
            if (data.syncedAttemptIds != null) {
                for (var attempt : dirtyAttempts) {
                    if (data.syncedAttemptIds.contains(attempt.id)) {
                        db.examDao().markSubmissionSynced(attempt.id, attempt.submittedAt);
                    }
                }
            }
            if (data.syncedWrongIds != null) {
                for (var wrong : dirtyWrong) {
                    if (data.syncedWrongIds.contains(wrong.questionId)) {
                        db.examDao().markWrongQuestionSynced(wrong.questionId, wrong.updatedAt);
                    }
                }
            }
        });
        return 200;
    }
}

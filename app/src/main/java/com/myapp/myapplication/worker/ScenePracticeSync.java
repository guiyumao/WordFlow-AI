package com.myapp.myapplication.worker;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.gson.Gson;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.ScenePracticeDtos;

import java.io.IOException;

/** Dedicated scene practice upload. Existing review/check-in synchronization is unaffected. */
public final class ScenePracticeSync extends Worker {
    public static final String OUTBOX = "scene_practice_pending";

    public ScenePracticeSync(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static String activeEpoch(Context context, AppDatabase db) {
        AccountStore account = AccountStore.get(context);
        try {
            synchronized (account) {
                if (account.hasSession() && account.scopeName().equals(db.getOpenHelper().getDatabaseName())) {
                    return account.epoch();
                }
            }
        } catch (IllegalStateException ignored) {
            // Account switched and its database was closed while the UI was being dismissed.
        }
        return "";
    }

    public static void enqueue(Context context, AppDatabase db, String expectedEpoch) {
        if (expectedEpoch.isEmpty() || !expectedEpoch.equals(activeEpoch(context, db))) return;
        var request = new OneTimeWorkRequest.Builder(ScenePracticeSync.class)
                .setConstraints(SyncWorker.networkRequired())
                .setInputData(new androidx.work.Data.Builder().putString("epoch", expectedEpoch).build())
                .build();
        // One upload lane per session. A newly queued completion cannot be lost if a previous
        // worker happened to see an empty outbox just before that completion was committed.
        WorkManager.getInstance(context).enqueueUniqueWork("wordflow-scene-outbox-" + expectedEpoch,
                ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    public static WordFlowApiService connection(Context context, AppDatabase db, String expectedEpoch) {
        if (expectedEpoch.isEmpty() || !expectedEpoch.equals(activeEpoch(context, db))) return null;
        var api = RetrofitClient.createService(db.userSettingDao(), WordFlowApiService.class);
        return expectedEpoch.equals(activeEpoch(context, db)) ? api : null;
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        String epoch = getInputData().getString("epoch");
        if (epoch == null || !epoch.equals(AccountStore.get(context).epoch())) return Result.success();
        AppDatabase db = AppDatabase.getInstance(context);
        try {
            var dao = db.aiPracticeRecordDao();
            String scope = db.getOpenHelper().getDatabaseName();
            var pending = dao.sceneOutbox(scope, 40);
            if (pending.isEmpty()) return Result.success();
            var api = connection(context, db, epoch);
            if (api == null) return Result.success();
            Gson gson = new Gson();
            boolean failed = false;
            for (var row : pending) {
                if (isStopped()) return Result.retry();
                if (!epoch.equals(activeEpoch(context, db))) return Result.success();
                var event = gson.fromJson(row.result, ScenePracticeDtos.Completion.class);
                var response = api.saveScenePractice(event).execute();
                if (response.code() == 404 || response.code() == 401 || response.code() == 403)
                    return Result.success(); // Old backend or signed-out: keep the Room outbox.
                if (response.code() == 429 || response.code() >= 500) return Result.retry();
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || !event.id.equals(response.body().data.id)) {
                    failed = true; // Keep unacknowledged local records; don't block later rows in this batch.
                    continue;
                }
                if (!epoch.equals(activeEpoch(context, db))) return Result.success();
                dao.removeSceneOutbox(row.id);
            }
            return failed || !dao.sceneOutbox(scope, 1).isEmpty() ? Result.retry() : Result.success();
        } catch (IOException | RuntimeException error) {
            return epoch.equals(activeEpoch(context, db)) ? Result.retry() : Result.success();
        }
    }
}

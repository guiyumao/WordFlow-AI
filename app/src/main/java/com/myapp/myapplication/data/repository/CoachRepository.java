package com.myapp.myapplication.data.repository;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.CoachDtos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

/**
 * Coaching calls: mastery, diagnosis, immersion challenges.
 *
 * <p>Every call answers on the main thread and reports failure as a message instead of
 * swallowing it: a blank mastery card has to say "离线" rather than look like "you have
 * never studied this word".</p>
 */
public final class CoachRepository {

    public interface Result<T> {
        void onResult(T value, String error);
    }

    private final AppDatabase database;
    private final AppExecutors executors;

    private static final String QUEUE_KEY = "coach.evidence.queue";
    private static final int QUEUE_LIMIT = 200;

    public CoachRepository(AppDatabase database, AppExecutors executors) {
        this.database = database;
        this.executors = executors;
    }

    private WordFlowApiService api() {
        return RetrofitClient.createService(database.userSettingDao(), WordFlowApiService.class);
    }

    public void loadMastery(long wordId, String wordText, Result<CoachDtos.Mastery> callback) {
        executors.diskIO().execute(() -> {
            flushQueue();
            CoachDtos.Mastery value = null;
            String error = null;
            try {
                Response<ApiResponse<CoachDtos.Mastery>> response =
                        api().wordMastery(wordId, wordText).execute();
                if (response.isSuccessful() && response.body() != null) {
                    ApiResponse<CoachDtos.Mastery> body = response.body();
                    if (body.code == 0) {
                        value = body.data;
                    } else {
                        error = body.message;
                    }
                } else if (response.code() == 401) {
                    error = "登录后才会记录掌握度";
                } else {
                    error = "HTTP " + response.code();
                }
            } catch (Exception failure) {
                error = "离线：掌握度稍后再看";
            }
            CoachDtos.Mastery finalValue = value;
            String finalError = error;
            executors.mainThread().execute(() -> callback.onResult(finalValue, finalError));
        });
    }

    /**
     * Report one graded attempt. Called from real study, dictation and listening screens —
     * without this the mastery ladder could only ever be filled by the coach screens
     * themselves, which is exactly the "学习数据断链" the reviewer flagged.
     *
     * <p>Fire-and-forget: a learner answering a card must never wait for the network, and
     * an offline phone must not show an error on top of a correct answer.</p>
     */
    public void recordEvidence(long wordId, String wordText, String dimension,
                               boolean outcome, boolean hintUsed, String answeredText) {
        if (wordId <= 0 || dimension == null) {
            return;
        }
        Map<String, Object> request = new HashMap<>();
        request.put("word_id", wordId);
        request.put("word_text", wordText == null ? "" : wordText);
        request.put("dimension", dimension);
        request.put("outcome", outcome);
        request.put("hint_used", hintUsed);
        request.put("answered_text", answeredText == null ? "" : answeredText);
        // 一次作答一个 id：重试沿用同一个 id 由服务端忽略，新课/下一题生成新 id。
        // 之前靠「10 秒内同样内容算重复」去重，离线补传三轮独立作答会被合并成两条。
        request.put("attempt_id", java.util.UUID.randomUUID().toString());
        request.put("answered_at", System.currentTimeMillis());
        executors.diskIO().execute(() -> {
            flushQueue();
            if (!postEvidence(request)) {
                // Offline: keep the attempt in a per-account queue so a later sync can send
                // it. Dropping it silently is what lets a phone look like it never studied.
                enqueue(request);
            }
        });
    }

    /** Flush on demand, e.g. when the word card opens and the network is back. */
    public void flushPendingEvidence() {
        executors.diskIO().execute(this::flushQueue);
    }

    private boolean postEvidence(Map<String, Object> request) {
        try {
            Response<ApiResponse<CoachDtos.Mastery>> response =
                    api().coachEvidence(request).execute();
            return response.isSuccessful() && response.body() != null
                    && response.body().code == 0;
        } catch (Exception failure) {
            return false;
        }
    }

    private void enqueue(Map<String, Object> request) {
        try {
            List<Map<String, Object>> queue = readQueue();
            queue.add(request);
            while (queue.size() > QUEUE_LIMIT) {
                queue.remove(0);
            }
            UserSettingEntity row = database.userSettingDao().getByKeySync(QUEUE_KEY);
            database.userSettingDao().upsert(new UserSettingEntity(
                    QUEUE_KEY, gson().toJson(queue), System.currentTimeMillis()));
        } catch (RuntimeException ignored) {
            // A broken queue must never break the study screen.
        }
    }

    private void flushQueue() {
        try {
            List<Map<String, Object>> queue = readQueue();
            if (queue.isEmpty()) {
                return;
            }
            List<Map<String, Object>> left = new ArrayList<>();
            boolean stopped = false;
            for (Map<String, Object> item : queue) {
                if (stopped || !postEvidence(item)) {
                    stopped = true;
                    left.add(item);
                }
            }
            database.userSettingDao().upsert(new UserSettingEntity(
                    QUEUE_KEY, gson().toJson(left), System.currentTimeMillis()));
        } catch (RuntimeException ignored) {
            // Same rule as above: never surface queue problems to the learner.
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> readQueue() {
        List<Map<String, Object>> queue = new ArrayList<>();
        try {
            UserSettingEntity row = database.userSettingDao().getByKeySync(QUEUE_KEY);
            if (row == null || row.value == null || row.value.isEmpty()) {
                return queue;
            }
            List<Map<String, Object>> parsed = gson().fromJson(row.value, List.class);
            if (parsed != null) {
                queue.addAll(parsed);
            }
        } catch (RuntimeException ignored) {
            queue.clear();
        }
        return queue;
    }

    private static com.google.gson.Gson gson() {
        return new com.google.gson.Gson();
    }

    public void loadDiagnosis(long wordId, String wordText, List<String> knownWords,
                              Result<CoachDtos.Diagnosis> callback) {
        String joined = knownWords == null ? "" : String.join(",", knownWords);
        executors.diskIO().execute(() -> {
            CoachDtos.Diagnosis value = null;
            String error = null;
            try {
                Response<ApiResponse<CoachDtos.Diagnosis>> response =
                        api().wordDiagnosis(wordId, wordText, joined).execute();
                if (response.isSuccessful() && response.body() != null) {
                    ApiResponse<CoachDtos.Diagnosis> body = response.body();
                    if (body.code == 0) {
                        value = body.data;
                    } else {
                        error = body.message;
                    }
                } else if (response.code() == 401) {
                    error = "登录后才能做记忆诊断";
                } else {
                    error = "HTTP " + response.code();
                }
            } catch (Exception failure) {
                error = "离线：诊断需要连上后端";
            }
            CoachDtos.Diagnosis finalValue = value;
            String finalError = error;
            executors.mainThread().execute(() -> callback.onResult(finalValue, finalError));
        });
    }

    public void startChallenge(List<String> targetWords, String scenario, String cefr,
                               Result<CoachDtos.Challenge> callback) {
        Map<String, Object> request = new HashMap<>();
        request.put("target_words", targetWords);
        request.put("scenario", scenario == null ? "" : scenario);
        request.put("cefr_level", cefr == null ? "B1" : cefr);
        executors.diskIO().execute(() -> {
            CoachDtos.Challenge value = null;
            String error = null;
            try {
                Response<ApiResponse<CoachDtos.Challenge>> response =
                        api().startChallenge(request).execute();
                if (response.isSuccessful() && response.body() != null) {
                    ApiResponse<CoachDtos.Challenge> body = response.body();
                    if (body.code == 0) {
                        value = body.data;
                    } else {
                        error = body.message;
                    }
                } else {
                    error = "HTTP " + response.code();
                }
            } catch (Exception failure) {
                error = "离线：场景挑战需要连上后端";
            }
            CoachDtos.Challenge finalValue = value;
            String finalError = error;
            executors.mainThread().execute(() -> callback.onResult(finalValue, finalError));
        });
    }

    public void sendTurn(String challengeId, String text, Result<CoachDtos.Turn> callback) {
        Map<String, Object> request = new HashMap<>();
        request.put("content", text);
        executors.diskIO().execute(() -> {
            CoachDtos.Turn value = null;
            String error = null;
            try {
                Response<ApiResponse<CoachDtos.Turn>> response =
                        api().coachTurn(challengeId, request).execute();
                if (response.isSuccessful() && response.body() != null) {
                    ApiResponse<CoachDtos.Turn> body = response.body();
                    if (body.code == 0) {
                        value = body.data;
                    } else {
                        error = body.message;
                    }
                } else {
                    error = "HTTP " + response.code();
                }
            } catch (Exception failure) {
                error = "网络中断，这句话没有发出去";
            }
            CoachDtos.Turn finalValue = value;
            String finalError = error;
            executors.mainThread().execute(() -> callback.onResult(finalValue, finalError));
        });
    }

    public static List<String> oneWord(String word) {
        List<String> list = new ArrayList<>();
        if (word != null && !word.trim().isEmpty()) {
            list.add(word.trim());
        }
        return list;
    }
}

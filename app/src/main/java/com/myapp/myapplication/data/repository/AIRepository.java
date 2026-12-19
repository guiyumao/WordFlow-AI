package com.myapp.myapplication.data.repository;

import android.content.Context;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.Gson;
import com.myapp.myapplication.core.ai.AiPracticeType;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.dao.AIStoryDao;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.AIStoryEntity;
import com.myapp.myapplication.data.local.entity.AIPracticeRecordEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.remote.dto.ScenePracticeDtos;
import com.myapp.myapplication.worker.ScenePracticeSync;

import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Response;

/**
 * Coordinates AI Story, Dialogue, Speaking, Writing, Reading, and OCR Context Analysis.
 */
public class AIRepository {

    private final AppDatabase database;
    private final AIStoryDao storyDao;
    private final WordDao wordDao;
    private final UserWordProgressDao progressDao;
    private final AppExecutors executors;
    private final StudyPlanRepository studyPlanRepository;
    private final Gson gson = new Gson();

    public AIRepository(AppDatabase database, AppExecutors executors,
                        StudyPlanRepository studyPlanRepository) {
        this.database = database;
        this.storyDao = database.aiStoryDao();
        this.wordDao = database.wordDao();
        this.progressDao = database.userWordProgressDao();
        this.executors = executors;
        this.studyPlanRepository = studyPlanRepository;
    }

    public LiveData<Resource<com.myapp.myapplication.core.ai.MemoryLesson>> memory(String target, String scene) {
        var api = getApiServiceSync();
        Map<String,String> request = new LinkedHashMap<>();
        request.put("target",target);
        request.put("scene",scene);
        return executeApi(() -> api.generateMemory(request));
    }

    public void saveMemoryPractice(com.myapp.myapplication.core.ai.MemoryLesson lesson, int independent) {
        saveMemoryPractice(lesson, independent, null, false, false, false);
    }

    public void saveMemoryPractice(com.myapp.myapplication.core.ai.MemoryLesson lesson, int independent,
                                   Context context, boolean share, boolean first, boolean second) {
        // Take the account snapshot at completion, not when a queued lambda eventually runs.
        String epoch = context == null ? "" : ScenePracticeSync.activeEpoch(context, database);
        long now = System.currentTimeMillis();
        var event = share && !epoch.isEmpty()
                ? ScenePracticeDtos.Completion.create(lesson.target, lesson.phrase, first, second, now) : null;
        String id = event == null ? UUID.randomUUID().toString() : event.id;
        executors.diskIO().execute(() -> {
            var dao = database.aiPracticeRecordDao();
            database.runInTransaction(() -> {
                dao.put(new AIPracticeRecordEntity(id, "memory", lesson.phrase + " · 独立答对 " + independent + "/2",
                        lesson.scene, gson.toJson(lesson), now));
                if (event != null) {
                    dao.put(new AIPracticeRecordEntity("scene-outbox:" + id, ScenePracticeSync.OUTBOX,
                            "", database.getOpenHelper().getDatabaseName(), gson.toJson(event), now));
                }
            });
            if (event != null) ScenePracticeSync.enqueue(context, database, epoch);
        });
    }

    public void retryScenePractice(Context context) {
        String epoch = ScenePracticeSync.activeEpoch(context, database);
        ScenePracticeSync.enqueue(context, database, epoch);
    }

    public void cloudSceneHistory(Context context,
            java.util.function.BiConsumer<ScenePracticeDtos.History, String> done) {
        String epoch = ScenePracticeSync.activeEpoch(context, database);
        if (epoch.isEmpty()) {
            done.accept(null, "登录同一账号后，可查看 Web 和安卓的场景练习记录。");
            return;
        }
        ScenePracticeSync.enqueue(context, database, epoch);
        executors.networkIO().execute(() -> {
            ScenePracticeDtos.History history = null;
            String error = "暂时无法加载云端记录，仍可查看本地练习。";
            try {
                var api = ScenePracticeSync.connection(context, database, epoch);
                if (api != null) {
                    var response = api.scenePracticeHistory(20, 0).execute();
                    if (response.isSuccessful() && response.body() != null && response.body().code == 0
                            && response.body().data != null && response.body().data.items != null) {
                        history = response.body().data;
                    } else if (response.code() == 404) {
                        error = "当前服务器尚未启用场景记录同步。";
                    }
                }
            } catch (java.io.IOException | RuntimeException ignored) {
                // Offline uses the original Room-backed local history.
            }
            final var result = history;
            final var detail = error;
            executors.mainThread().execute(() -> {
                if (!epoch.equals(ScenePracticeSync.activeEpoch(context, database))) {
                    done.accept(null, "账号已变更，请重新打开记录。");
                } else done.accept(result, result == null ? detail : null);
            });
        });
    }

    public void readSavedPhrase(String phrase, java.util.function.Consumer<com.myapp.myapplication.core.ai.MemoryLesson> done) {
        executors.diskIO().execute(() -> {
            com.myapp.myapplication.core.ai.MemoryLesson item = null;
            try {
                String json = database.aiPracticeRecordDao().savedPhrase(phrase);
                if (json != null) item = gson.fromJson(json,com.myapp.myapplication.core.ai.MemoryLesson.class);
            } catch (RuntimeException ignored) { /* Imported records may predate this format. */ }
            var result = item;
            executors.mainThread().execute(() -> done.accept(result));
        });
    }

    /** Keep the phrase as a separate card. Do not change its FSRS schedule on repeat saves. */
    public void keepPhrase(com.myapp.myapplication.core.ai.MemoryLesson lesson, String selectedPack,
                           java.util.function.Consumer<String> callback) {
        executors.diskIO().execute(() -> {
            String pack;
            try {
                pack = database.runInTransaction(() -> {
                    var plan = database.learningPlanDao().getPlanSync();
                    String id = selectedPack != null && !selectedPack.isEmpty() ? selectedPack :
                            (plan == null ? "KAOYAN_1" : plan.activePackId);
                    long now = System.currentTimeMillis();
                    Long wordId = wordDao.findWordIdByText(lesson.phrase);
                    String source = "ai".equals(lesson.source) ? "AI 场景练习" : "本地场景练习";
                    if (wordId == null) {
                        WordEntity word = new WordEntity(lesson.phrase,"","","","",0);
                        word.source = source;
                        word.importedAt = now;
                        word.verificationStatus = "UNVERIFIED";
                        wordId = wordDao.insertWord(word);
                        if (wordId <= 0) throw new IllegalStateException("phrase insert failed");
                        wordDao.insertSense(new WordSenseEntity(wordId,"短语",lesson.meaning,"",
                                "[]","[]","[]",1));
                        wordDao.insertExamples(java.util.Arrays.asList(
                                new com.myapp.myapplication.data.local.entity.WordExampleEntity(
                                        wordId,null,lesson.first,lesson.firstZh,source),
                                new com.myapp.myapplication.data.local.entity.WordExampleEntity(
                                        wordId,null,lesson.second,lesson.secondZh,source)));
                    }
                    if ("ai".equals(lesson.source)) {
                        String key = "memory:" + UUID.nameUUIDFromBytes(lesson.phrase.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        database.aiPracticeRecordDao().put(new AIPracticeRecordEntity(key,"memory_saved",
                                lesson.phrase,lesson.scene,gson.toJson(lesson),now));
                    }
                    var progress = progressDao.getProgressSync(wordId,id);
                    if (progress == null) {
                        progressDao.upsert(new UserWordProgressEntity(UUID.randomUUID().toString(),wordId,id,
                                true,false,0,UserWordProgressEntity.STATE_NEW,5,0,0,0,0,now,1,now));
                    } else if (!progress.isInWordbook) {
                        progress.isInWordbook = true;
                        progress.syncStatus = 1;
                        progress.updatedAt = now;
                        progressDao.upsert(progress);
                    }
                    return id;
                });
            } catch (RuntimeException e) { pack = null; }
            String result = pack;
            executors.mainThread().execute(() -> callback.accept(result));
        });
    }

    public LiveData<List<AIStoryEntity>> observeRecentStories() {
        return storyDao.observeRecentStories();
    }

    public LiveData<Resource<AIStoryEntity>> generateStory(List<String> targetWords,
                                                           String examSystem,
                                                           String cefrLevel,
                                                           String theme) {
        MutableLiveData<Resource<AIStoryEntity>> result = new MutableLiveData<>();
        result.setValue(Resource.loading(null));

        executors.networkIO().execute(() -> {
            try {
                WordFlowApiService api = getApiServiceSync();
                Response<ApiResponse<AiDtos.StoryResponse>> resp = api.generateStory(
                        new AiDtos.StoryRequest(targetWords, examSystem, cefrLevel, theme)
                ).execute();

                if (resp.isSuccessful() && resp.body() != null && resp.body().code == 0 && resp.body().data != null) {
                    AiDtos.StoryResponse dto = resp.body().data;
                    String title = dto.title != null ? dto.title : theme;
                    AIStoryEntity entity = new AIStoryEntity(
                            dto.storyId != null ? dto.storyId : UUID.randomUUID().toString(),
                            examSystem,
                            dto.isPreview ? "示例预览 · " + title : title,
                            theme,
                            cefrLevel,
                            gson.toJson(targetWords),
                            dto.contentEn != null ? dto.contentEn : "",
                            gson.toJson(dto.sentences),
                            gson.toJson(dto.quiz),
                            System.currentTimeMillis()
                    );
                    storyDao.insert(entity);
                    result.postValue(Resource.success(entity));
                } else {
                    result.postValue(Resource.error("生成失败：" + responseMessage(resp), null));
                }
            } catch (Exception e) {
                result.postValue(Resource.error("无法连接后端服务 (" + e.getMessage() + ")，请检查「我的 -> FastAPI 后端地址」", null));
            }
        });
        return result;
    }

    public LiveData<Resource<AiDtos.DialogueStartResponse>> startDialogue(String scenario, String roleName,
                                                                          String cefrLevel, List<String> targetWords) {
        return executeApi(() -> getApiServiceSync().startDialogue(
                new AiDtos.DialogueStartRequest(scenario, roleName, cefrLevel, targetWords)
        ));
    }

    public LiveData<Resource<AiDtos.DialogueMessageResponse>> sendDialogueMessage(String convId, String content, boolean isVoice) {
        return executeApi(() -> getApiServiceSync().sendDialogueMessage(
                convId, new AiDtos.DialogueMessageRequest(content, isVoice)
        ), data -> {
            // Each answered turn is a speaking-and-listening practice. Preview turns (no model key)
            // are still stored so the user can keep reading, but they are not formal study events.
            saveDialogueTurn(convId, content, data);
        });
    }

    public LiveData<Resource<AiDtos.DialogueHistory>> loadDialogue(String id) {
        return executeApi(() -> getApiServiceSync().getDialogue(id));
    }

    public LiveData<Resource<AiDtos.ConversationListResponse>> listConversations(int limit) {
        return executeApi(() -> getApiServiceSync().listConversations(limit));
    }

    public LiveData<Resource<AiDtos.SpeakingCoachTurnResponse>> sendSpeakingCoachTurn(
            String convId, String requestId, String content, boolean isVoice, boolean skipFeedback) {
        return executeApi(() -> getApiServiceSync().sendSpeakingCoachTurn(
                convId, new AiDtos.SpeakingCoachTurnRequest(requestId, content, isVoice, skipFeedback)
        ));
    }

    public LiveData<Resource<AiDtos.SpeakingAnalyzeResponse>> analyzeSpeaking(String mode, String refText, String transcript) {
        return executeApi(() -> getApiServiceSync().analyzeSpeaking(
                new AiDtos.SpeakingAnalyzeRequest(mode, refText, transcript)
        ), data -> savePractice("speaking", mode, transcript, data, data.isPreview, 0));
    }

    public LiveData<Resource<AiDtos.WritingCorrectResponse>> correctWriting(String promptTitle, String text, String examType) {
        return executeApi(() -> getApiServiceSync().correctWriting(
                new AiDtos.WritingCorrectRequest(promptTitle, text, examType)
        ), data -> savePractice("writing", examType, text, data, data.isPreview, 0));
    }

    public LiveData<Resource<AiDtos.ReadingGenerateResponse>> generateReading(String cefrLevel, String examType, List<String> words) {
        return executeApi(() -> getApiServiceSync().generateReading(
                new AiDtos.ReadingGenerateRequest(cefrLevel, examType, words)
        ), data -> savePractice("reading", examType, data.contentEn, data, data.isPreview, 0));
    }

    public LiveData<Resource<AiDtos.ContextResponse>> analyzeOcrWords(String contextText, List<String> unknownWords) {
        return executeApi(() -> getApiServiceSync().analyzeOcr(
                new AiDtos.OcrAnalyzeRequest(contextText, unknownWords)
        ));
    }

    public void findUnknownWordDetails(List<String> candidates, String packId,
                                       java.util.function.Consumer<List<AiDtos.ContextAnalysisItem>> callback) {
        executors.diskIO().execute(() -> {
            var unknown = new LinkedHashMap<String, AiDtos.ContextAnalysisItem>();
            for (String w : candidates) {
                String clean = w.toLowerCase(Locale.ROOT);
                Long wordId = wordDao.findWordIdByText(clean);
                if (wordId == null && clean.length() > 4) {
                    for (String suffix : new String[]{"ies", "ing", "ed", "es", "s"}) {
                        if (!clean.endsWith(suffix)) continue;
                        String stem = clean.substring(0, clean.length() - suffix.length());
                        String lemma = "ies".equals(suffix) ? stem + "y" : stem;
                        wordId = wordDao.findWordIdByText(lemma);
                        if (wordId != null) {
                            clean = lemma;
                            break;
                        }
                    }
                }
                if (unknown.containsKey(clean)) continue;
                UserWordProgressEntity progress = wordId == null ? null : progressDao.getProgressSync(wordId, packId);
                if (progress != null && progress.masteryLevel >= 4) continue;
                var item = new AiDtos.ContextAnalysisItem();
                item.word = clean;
                item.pos = "—";
                item.contextMeaningZh = "待补充释义";
                var detail = wordId == null ? null : wordDao.getWordDetailSync(wordId);
                if (detail != null && !detail.senses.isEmpty()) {
                    var sense = detail.senses.get(0);
                    item.pos = sense.pos;
                    item.contextMeaningZh = sense.meaningZh;
                }
                unknown.put(clean, item);
            }
            executors.mainThread().execute(() -> callback.accept(new ArrayList<>(unknown.values())));
        });
    }

    public void saveConfirmedOcrWordsToWordbook(List<AiDtos.ContextAnalysisItem> items, String packId, Runnable onDone) {
        executors.diskIO().execute(() -> {
            String resolvedPack = (packId == null || packId.isEmpty()) ? "KAOYAN_1" : packId;
            long now = System.currentTimeMillis();
            for (AiDtos.ContextAnalysisItem item : items) {
                // Locale.ROOT: vocabulary normalisation must not depend on the device locale
                // (Turkish "I" would otherwise lower-case to a dotless "ı").
                String clean = item.word.trim().toLowerCase(java.util.Locale.ROOT);
                if (clean.isEmpty()) continue;
                Long wordId = wordDao.findWordIdByText(clean);
                if (wordId == null) {
                    wordId = wordDao.insertWord(new WordEntity(clean, "", "", "", "B2", 5000));
                    if (wordId > 0) {
                        wordDao.insertSense(new WordSenseEntity(
                                wordId,
                                item.pos != null ? item.pos : "n./v.",
                                item.contextMeaningZh != null ? item.contextMeaningZh : "拍照识词收录",
                                "", "[]", "[]", "[]", 1
                        ));
                    }
                }
                if (wordId != null && wordId > 0) {
                    UserWordProgressEntity existing = progressDao.getProgressSync(wordId, resolvedPack);
                    if (existing != null) {
                        existing.isInWordbook = true;
                        existing.syncStatus = 1;
                        existing.updatedAt = now;
                        progressDao.upsert(existing);
                    } else {
                        progressDao.upsert(new UserWordProgressEntity(
                                UUID.randomUUID().toString(),
                                wordId,
                                resolvedPack,
                                true,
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
                        ));
                    }
                }
            }
            executors.mainThread().execute(onDone);
        });
    }

    private <T> LiveData<Resource<T>> executeApi(java.util.function.Supplier<Call<ApiResponse<T>>> callSupplier) {
        return executeApi(callSupplier, data -> {});
    }

    private <T> LiveData<Resource<T>> executeApi(java.util.function.Supplier<Call<ApiResponse<T>>> callSupplier,
                                                java.util.function.Consumer<T> onSuccess) {
        MutableLiveData<Resource<T>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        executors.networkIO().execute(() -> {
            try {
                Response<ApiResponse<T>> resp = callSupplier.get().execute();
                if (resp.isSuccessful() && resp.body() != null && resp.body().code == 0 && resp.body().data != null) {
                    onSuccess.accept(resp.body().data);
                    live.postValue(Resource.success(resp.body().data));
                } else {
                    live.postValue(Resource.error("请求失败：" + responseMessage(resp), null));
                }
            } catch (Exception e) {
                live.postValue(Resource.error("无法连接后端服务: " + e.getMessage(), null));
            }
        });
        return live;
    }

    /**
     * Persists one dialogue turn. Storage is per turn on purpose: the conversation lives on the
     * backend, and a local copy is what makes the practice history readable after the server is
     * gone or the backend address changes.
     */
    private void saveDialogueTurn(String conversationId, String userText,
                                  AiDtos.DialogueMessageResponse reply) {
        String id = UUID.randomUUID().toString();
        String title = conversationId == null ? "" : conversationId;
        database.aiPracticeRecordDao().put(new AIPracticeRecordEntity(id, "dialogue", title,
                userText == null ? "" : userText, gson.toJson(reply), System.currentTimeMillis()));
        if (studyPlanRepository == null) return;
        AiPracticeType type = AiPracticeType.fromModule("dialogue");
        if (type == null) return;
        String key = "ai:turn:" + id;
        boolean preview = reply != null && reply.isPreview;
        studyPlanRepository.recordEvent(type.eventType, "dialogue", title, 0, key, !preview);
        if (!preview && type.advancesTask()) {
            studyPlanRepository.advanceTask(type.taskType, 1, 0, id, key + ":task");
        }
    }

    /**
     * Records one finished AI practice session.
     *
     * <p>The practice record is always stored so the user can re-read it, but only a non-preview
     * session becomes a formal study event. When no model key is configured the backend answers with
     * {@code isPreview=true}; treating that as real practice would inflate the diagnosis and quietly
     * complete study tasks the learner never actually did.</p>
     */
    private void savePractice(String module, String title, String text, Object response,
                              boolean preview, int durationSec) {
        String id = UUID.randomUUID().toString();
        database.aiPracticeRecordDao().put(new AIPracticeRecordEntity(id, module,
                title == null ? "" : title, text == null ? "" : text, gson.toJson(response),
                System.currentTimeMillis()));
        if (studyPlanRepository == null) return;
        AiPracticeType type = AiPracticeType.fromModule(module);
        if (type == null) return;
        String key = "ai:" + id;
        studyPlanRepository.recordEvent(type.eventType, module, title, durationSec, key, !preview);
        if (!preview && type.advancesTask()) {
            studyPlanRepository.advanceTask(type.taskType, 1, durationSec, id, key + ":task");
        }
    }

    public LiveData<List<AIPracticeRecordEntity>> observePracticeHistory(String module) {
        return database.aiPracticeRecordDao().observeRecent(module);
    }

    public void saveImportedReading(String packId, AiDtos.ReadingGenerateResponse article) {
        // Reading material the user kept for later is not practice: storing an event here would
        // count "generated an article" as "studied".
        executors.diskIO().execute(() -> database.aiPracticeRecordDao().put(new AIPracticeRecordEntity(
                UUID.randomUUID().toString(), "reading", packId == null ? "" : packId,
                article.contentEn == null ? "" : article.contentEn, gson.toJson(article),
                System.currentTimeMillis())));
    }

    public WordFlowApiService getApiServiceSync() {
        return RetrofitClient.createService(database.userSettingDao(), WordFlowApiService.class);
    }

    private String responseMessage(Response<? extends ApiResponse<?>> response) {
        if (response.body() != null && response.body().message != null) {
            return response.body().message;
        }
        try (var error = response.errorBody()) {
            if (error != null) {
                ApiResponse<?> parsed = gson.fromJson(error.charStream(), ApiResponse.class);
                if (parsed != null && parsed.message != null) {
                    return parsed.message;
                }
            }
        } catch (RuntimeException ignored) {
            // A reverse proxy can return a non-JSON error page.
        }
        return "HTTP " + response.code();
    }
}

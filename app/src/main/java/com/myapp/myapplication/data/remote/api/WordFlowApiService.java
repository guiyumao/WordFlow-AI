package com.myapp.myapplication.data.remote.api;

import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.remote.dto.CoachDtos;
import com.myapp.myapplication.data.remote.dto.ExamDtos;
import com.myapp.myapplication.data.remote.dto.SceneDtos;
import com.myapp.myapplication.data.remote.dto.SceneImageDtos;
import com.myapp.myapplication.data.remote.dto.ScenePracticeDtos;
import com.myapp.myapplication.data.remote.dto.SyncDtos;

import java.util.Map;

import okhttp3.MultipartBody;
import okhttp3.ResponseBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Multipart;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Part;
import retrofit2.http.Query;
import retrofit2.http.Streaming;
import retrofit2.http.Path;

public interface WordFlowApiService {

    /** Released scenes only: the editorial console publishes into the learner's library. */
    @GET("api/v1/scenes")
    Call<ApiResponse<SceneDtos.Page>> publishedScenes(@Query("limit") int limit, @Query("offset") int offset);

    @POST("api/v1/scene-practice")
    Call<ApiResponse<ScenePracticeDtos.Event>> saveScenePractice(@Body ScenePracticeDtos.Completion event);

    @GET("api/v1/scene-practice")
    Call<ApiResponse<ScenePracticeDtos.History>> scenePracticeHistory(@Query("limit") int limit,
                                                                      @Query("offset") int offset);

    @POST("api/v1/sync/push")
    Call<ApiResponse<SyncDtos.SyncBatchResponse>> pushCheckins(@Body SyncDtos.CheckinBatch batch);

    @POST("api/v1/sync/bootstrap")
    Call<ApiResponse<SyncDtos.Page>> bootstrap(@retrofit2.http.Query("limit") int limit);

    @GET("api/v1/sync/pull")
    Call<ApiResponse<SyncDtos.Page>> pull(@retrofit2.http.Query("cursor") long cursor,
                                         @retrofit2.http.Query("limit") int limit);

    @GET("api/v1/health")
    Call<ApiResponse<Map<String, Object>>> health();

    @POST("api/v1/ai/memory")
    Call<ApiResponse<com.myapp.myapplication.core.ai.MemoryLesson>> generateMemory(@Body Map<String,String> request);

    @POST("api/v1/ai/stories")
    Call<ApiResponse<AiDtos.StoryResponse>> generateStory(@Body AiDtos.StoryRequest request);

    @POST("api/v1/ai/context")
    Call<ApiResponse<AiDtos.ContextResponse>> analyzeContext(@Body AiDtos.ContextRequest request);

    @GET("api/v1/ai/conversations")
    Call<ApiResponse<AiDtos.ConversationListResponse>> listConversations(@Query("limit") int limit);

    @POST("api/v1/ai/conversations")
    Call<ApiResponse<AiDtos.DialogueStartResponse>> startDialogue(@Body AiDtos.DialogueStartRequest request);

    @GET("api/v1/ai/conversations/{id}")
    Call<ApiResponse<AiDtos.DialogueHistory>> getDialogue(@Path("id") String conversationId);

    @POST("api/v1/ai/conversations/{id}/messages")
    Call<ApiResponse<AiDtos.DialogueMessageResponse>> sendDialogueMessage(
            @Path("id") String conversationId,
            @Body AiDtos.DialogueMessageRequest request
    );

    @POST("api/v1/ai/conversations/{id}/speaking-turn")
    Call<ApiResponse<AiDtos.SpeakingCoachTurnResponse>> sendSpeakingCoachTurn(
            @Path("id") String conversationId,
            @Body AiDtos.SpeakingCoachTurnRequest request
    );

    @POST("api/v1/ai/speaking/analyze")
    Call<ApiResponse<AiDtos.SpeakingAnalyzeResponse>> analyzeSpeaking(@Body AiDtos.SpeakingAnalyzeRequest request);

    @POST("api/v1/ai/writing/correct")
    Call<ApiResponse<AiDtos.WritingCorrectResponse>> correctWriting(@Body AiDtos.WritingCorrectRequest request);

    @POST("api/v1/ai/reading/generate")
    Call<ApiResponse<AiDtos.ReadingGenerateResponse>> generateReading(@Body AiDtos.ReadingGenerateRequest request);

    @POST("api/v1/ai/ocr/analyze")
    Call<ApiResponse<AiDtos.ContextResponse>> analyzeOcr(@Body AiDtos.OcrAnalyzeRequest request);

    @Multipart
    @POST("api/v1/exams/papers/import")
    Call<ApiResponse<ExamDtos.ImportResponse>> importExamPaper(
            @Part MultipartBody.Part file,
            @Part("system_id") RequestBody systemId,
            @Part("year") RequestBody year,
            @Part("title") RequestBody title,
            @Part("preview_only") RequestBody previewOnly
    );

    @POST("api/v1/ai/exam/explain")
    Call<ApiResponse<ExamDtos.ExplainResponse>> explainExamQuestion(@Body ExamDtos.ExplainRequest request);

    @POST("api/v1/reviews/submit")
    Call<ApiResponse<SyncDtos.SyncBatchResponse>> syncReviews(@Body SyncDtos.SyncBatchRequest request);

    @GET("api/v1/statistics/dashboard")
    Call<ApiResponse<SyncDtos.DashboardResponse>> getDashboardStats();

    /** One picture for a word: searched first, generated only when nothing is found. */
    @GET("api/v1/ai/scene-image")
    Call<ApiResponse<SceneImageDtos.Meta>> sceneImage(
            @Query("word") String word,
            @Query("meaning_zh") String meaningZh,
            @Query("scene_zh") String sceneZh,
            @Query("sentence") String sentence,
            @Query("variant") int variant,
            @Query("sense") int sense
    );

    @Streaming
    @GET("api/v1/ai/scene-image/file")
    Call<ResponseBody> sceneImageFile(@Query("key") String key);

    /** Five-dimension mastery for one word (level ladder + per-skill evidence). */
    @GET("api/v1/coach/words/{id}/mastery")
    Call<ApiResponse<CoachDtos.Mastery>> wordMastery(
            @Path("id") long wordId,
            @Query("word_text") String wordText
    );

    /** Why this word will not stick, with the counts behind each finding. */
    @GET("api/v1/coach/words/{id}/diagnosis")
    Call<ApiResponse<CoachDtos.Diagnosis>> wordDiagnosis(
            @Path("id") long wordId,
            @Query("word_text") String wordText,
            @Query("known_words") String knownWords
    );

    /** One graded attempt (recognition / listening / spelling / reading / usage). */
    @POST("api/v1/coach/evidence")
    Call<ApiResponse<CoachDtos.Mastery>> coachEvidence(@Body Map<String, Object> request);

    @POST("api/v1/coach/challenges")
    Call<ApiResponse<CoachDtos.Challenge>> startChallenge(@Body Map<String, Object> request);

    @POST("api/v1/coach/challenges/{id}/turns")
    Call<ApiResponse<CoachDtos.Turn>> coachTurn(@Path("id") String challengeId,
                                               @Body Map<String, Object> request);

    /** P16: personal content (句库 / 笔记) cloud copy, browsable on the Web learner portal. */
    @PUT("api/v1/sentences")
    Call<ApiResponse<Map<String, Object>>> upsertSentence(@Body Map<String, Object> body);

    @DELETE("api/v1/sentences/{id}")
    Call<ApiResponse<Map<String, Object>>> deleteSentence(@Path("id") String id);

    @PUT("api/v1/notes")
    Call<ApiResponse<Map<String, Object>>> upsertNote(@Body Map<String, Object> body);

    @DELETE("api/v1/notes/{id}")
    Call<ApiResponse<Map<String, Object>>> deleteNote(@Path("id") String id);

    /**
     * P1-1: the account's cloud 句库, tombstoned rows included ({@code deleted_at > 0}) so the
     * device can mirror cloud deletions. Response data: {@code {items:[...], total, server_time}}.
     */
    @GET("api/v1/sentences")
    Call<ApiResponse<Map<String, Object>>> listSentences(@Query("include_deleted") boolean includeDeleted);

    /** P1-1: the account's cloud 笔记, tombstoned rows included. Same page shape as sentences. */
    @GET("api/v1/notes")
    Call<ApiResponse<Map<String, Object>>> listNotes(@Query("include_deleted") boolean includeDeleted);
}
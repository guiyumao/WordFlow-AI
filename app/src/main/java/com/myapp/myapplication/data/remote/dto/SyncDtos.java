package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.WrongQuestionEntity;

import java.util.List;
import java.util.Map;

public final class SyncDtos {

    private SyncDtos() {
    }

    public static class ProgressSyncItem {
        public String id;
        @SerializedName("word_id")
        public long wordId;
        @SerializedName("pack_id")
        public String packId;
        @SerializedName("is_in_wordbook")
        public boolean isInWordbook;
        @SerializedName("is_favorite")
        public boolean isFavorite;
        @SerializedName("mastery_level")
        public int masteryLevel;
        @SerializedName("fsrs_state")
        public int fsrsState;
        public double difficulty;
        public double stability;
        public int reps;
        public int lapses;
        @SerializedName("last_review_at")
        public long lastReviewAt;
        @SerializedName("due_at")
        public long dueAt;
        @SerializedName("updated_at")
        public long updatedAt;
    }

    public static class ReviewLogSyncItem {
        public String id;
        @SerializedName("progress_id")
        public String progressId;
        public int rating;
        @SerializedName("state_before")
        public int stateBefore;
        @SerializedName("stability_before")
        public double stabilityBefore;
        @SerializedName("difficulty_before")
        public double difficultyBefore;
        @SerializedName("elapsed_days")
        public double elapsedDays;
        @SerializedName("scheduled_days")
        public double scheduledDays;
        @SerializedName("review_duration_ms")
        public long reviewDurationMs;
        @SerializedName("reviewed_at")
        public long reviewedAt;
        @SerializedName("voided_at")
        public long voidedAt;
    }

    public static class SyncBatchRequest {
        @SerializedName("progress_items")
        public List<ProgressSyncItem> progressItems;
        @SerializedName("review_logs")
        public List<ReviewLogSyncItem> reviewLogs;
        @SerializedName("exam_attempts")
        public List<ExamAttemptSyncItem> examAttempts;
        @SerializedName("wrong_questions")
        public List<WrongQuestionSyncItem> wrongQuestions;

        public SyncBatchRequest(List<ProgressSyncItem> progressItems, List<ReviewLogSyncItem> reviewLogs,
                                List<ExamAttemptSyncItem> examAttempts, List<WrongQuestionSyncItem> wrongQuestions) {
            this.progressItems = progressItems;
            this.reviewLogs = reviewLogs;
            this.examAttempts = examAttempts;
            this.wrongQuestions = wrongQuestions;
        }
    }

    public static class ExamAttemptSyncItem {
        public String id;
        public String mode;
        @SerializedName("paper_id") public String paperId;
        @SerializedName("objective_score") public double objectiveScore;
        @SerializedName("elapsed_sec") public int elapsedSec;
        @SerializedName("answers_json") public String answersJson;
        @SerializedName("submitted_at") public long submittedAt;

        public ExamAttemptSyncItem(ExamAttemptEntity attempt) {
            id = attempt.id;
            mode = attempt.mode;
            paperId = attempt.paperId == null ? "" : attempt.paperId;
            objectiveScore = attempt.objectiveScore;
            elapsedSec = attempt.elapsedSec;
            answersJson = attempt.answersJson == null ? "{}" : attempt.answersJson;
            submittedAt = attempt.submittedAt;
        }
    }

    public static class WrongQuestionSyncItem {
        @SerializedName("question_id") public String questionId;
        @SerializedName("system_id") public String systemId;
        @SerializedName("paper_year") public int paperYear;
        @SerializedName("question_type") public String questionType;
        @SerializedName("wrong_count") public int wrongCount;
        @SerializedName("last_user_answer") public String lastUserAnswer;
        @SerializedName("ai_diagnosis") public String aiDiagnosis;
        @SerializedName("is_resolved") public boolean isResolved;
        @SerializedName("updated_at") public long updatedAt;

        public WrongQuestionSyncItem(WrongQuestionEntity wrong) {
            questionId = wrong.questionId;
            systemId = wrong.systemId;
            paperYear = wrong.paperYear;
            questionType = wrong.questionType;
            wrongCount = wrong.wrongCount;
            lastUserAnswer = wrong.lastUserAnswer == null ? "" : wrong.lastUserAnswer;
            aiDiagnosis = wrong.aiDiagnosis == null ? "" : wrong.aiDiagnosis;
            isResolved = wrong.isResolved;
            updatedAt = wrong.updatedAt;
        }
    }

    public static class Checkin {
        @SerializedName("checkin_date") public String date;
        @SerializedName("created_at") public long timestamp;
    }

    public static class CheckinBatch {
        @SerializedName("operation_id") public String operationId;
        public List<Checkin> checkins = new java.util.ArrayList<>();
    }

    public static class Change {
        public long seq;
        @SerializedName("entity_type") public String type;
        @SerializedName("entity_id") public String id;
        public String operation;
        public com.google.gson.JsonObject payload;
    }

    public static class Page {
        public List<Change> changes;
        public Long cursor;
        @SerializedName("has_more") public Boolean hasMore;
    }

    public static class SyncBatchResponse {
        @SerializedName("synced_checkin_dates") public List<String> dates;
        @SerializedName("synced_progress_ids")
        public List<String> syncedProgressIds;
        @SerializedName("synced_log_ids")
        public List<String> syncedLogIds;
        @SerializedName("synced_attempt_ids")
        public List<String> syncedAttemptIds;
        @SerializedName("synced_wrong_ids")
        public List<String> syncedWrongIds;
    }

    public static class DashboardResponse {
        public Map<String, Object> vocab;
        public Map<String, Object> exam;
        public Map<String, Object> ai;
        @SerializedName("weak_points")
        public List<String> weakPoints;
    }
}

package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "wrong_question",
        indices = {@Index(value = {"system_id"}), @Index(value = {"wrong_count"})}
)
public class WrongQuestionEntity {

    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "question_id")
    public String questionId;

    @ColumnInfo(name = "paper_id")
    public String paperId;

    @NonNull
    @ColumnInfo(name = "system_id")
    public String systemId;

    @ColumnInfo(name = "paper_year")
    public int paperYear;

    @NonNull
    @ColumnInfo(name = "question_type")
    public String questionType;

    @NonNull
    public String stem;

    public String passage;

    @ColumnInfo(name = "options_json")
    public String optionsJson;

    @ColumnInfo(name = "correct_answer")
    public String correctAnswer;

    @ColumnInfo(name = "answer_status")
    public String answerStatus;

    @ColumnInfo(name = "wrong_count")
    public int wrongCount;

    @ColumnInfo(name = "last_user_answer")
    public String lastUserAnswer;

    @ColumnInfo(name = "ai_diagnosis")
    public String aiDiagnosis;

    @ColumnInfo(name = "is_bookmarked")
    public boolean isBookmarked;

    @ColumnInfo(name = "is_resolved")
    public boolean isResolved;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    @ColumnInfo(name = "sync_status", defaultValue = "1")
    public int syncStatus = 1;

    public WrongQuestionEntity(@NonNull String questionId, String paperId, @NonNull String systemId,
                               int paperYear, @NonNull String questionType, @NonNull String stem,
                               String passage, String optionsJson, String correctAnswer,
                               String answerStatus, int wrongCount, String lastUserAnswer,
                               String aiDiagnosis, boolean isBookmarked, boolean isResolved, long updatedAt) {
        this.questionId = questionId;
        this.paperId = paperId;
        this.systemId = systemId;
        this.paperYear = paperYear;
        this.questionType = questionType;
        this.stem = stem;
        this.passage = passage;
        this.optionsJson = optionsJson;
        this.correctAnswer = correctAnswer;
        this.answerStatus = answerStatus;
        this.wrongCount = wrongCount;
        this.lastUserAnswer = lastUserAnswer;
        this.aiDiagnosis = aiDiagnosis;
        this.isBookmarked = isBookmarked;
        this.isResolved = isResolved;
        this.updatedAt = updatedAt;
    }
}

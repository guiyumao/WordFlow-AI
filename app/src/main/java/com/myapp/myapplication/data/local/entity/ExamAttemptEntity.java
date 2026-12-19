package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "exam_attempt",
        indices = {@Index(value = {"paper_id"}), @Index(value = {"status"})}
)
public class ExamAttemptEntity {

    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_SUBMITTED = "SUBMITTED";
    public static final String MODE_FULL_EXAM = "FULL_EXAM";
    public static final String MODE_PAPER_PRACTICE = "PAPER_PRACTICE";

    @PrimaryKey
    @NonNull
    public String id;

    @ColumnInfo(name = "paper_id")
    public String paperId;

    @NonNull
    public String mode;

    @NonNull
    public String status;

    @ColumnInfo(name = "objective_score")
    public double objectiveScore;

    @ColumnInfo(name = "subjective_ai_est_score")
    public double subjectiveAiEstScore;

    @ColumnInfo(name = "elapsed_sec")
    public int elapsedSec;

    @ColumnInfo(name = "remaining_sec")
    public int remainingSec;

    @ColumnInfo(name = "answers_json")
    public String answersJson;

    @ColumnInfo(name = "questions_json")
    public String questionsJson;

    @ColumnInfo(name = "question_index", defaultValue = "0")
    public int questionIndex;

    @ColumnInfo(name = "section_times_json")
    public String sectionTimesJson;

    @ColumnInfo(name = "started_at")
    public long startedAt;

    @ColumnInfo(name = "submitted_at")
    public long submittedAt;

    @ColumnInfo(name = "sync_status")
    public int syncStatus;

    public ExamAttemptEntity(@NonNull String id, String paperId, @NonNull String mode,
                             @NonNull String status, double objectiveScore, double subjectiveAiEstScore,
                             int elapsedSec, int remainingSec, String answersJson,
                             long startedAt, long submittedAt, int syncStatus) {
        this.id = id;
        this.paperId = paperId;
        this.mode = mode;
        this.status = status;
        this.objectiveScore = objectiveScore;
        this.subjectiveAiEstScore = subjectiveAiEstScore;
        this.elapsedSec = elapsedSec;
        this.remainingSec = remainingSec;
        this.answersJson = answersJson;
        this.startedAt = startedAt;
        this.submittedAt = submittedAt;
        this.syncStatus = syncStatus;
    }
}

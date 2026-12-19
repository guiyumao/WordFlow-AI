package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "exam_paper",
        indices = {@Index(value = {"system_id", "year"})}
)
public class ExamPaperEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    @ColumnInfo(name = "system_id")
    public String systemId;

    public int year;

    public int month;

    @ColumnInfo(name = "paper_no")
    public int paperNo;

    @NonNull
    public String title;

    @NonNull
    @ColumnInfo(name = "source_type")
    public String sourceType; // OFFICIAL_PAST_PAPER or AI_PRACTICE

    @ColumnInfo(name = "duration_min")
    public int durationMin;

    @ColumnInfo(name = "total_score")
    public double totalScore;

    @NonNull
    @ColumnInfo(name = "payload_json")
    public String payloadJson;

    @ColumnInfo(name = "is_completed")
    public boolean isCompleted;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public ExamPaperEntity(@NonNull String id, @NonNull String systemId, int year, int month,
                           int paperNo, @NonNull String title, @NonNull String sourceType,
                           int durationMin, double totalScore, @NonNull String payloadJson,
                           boolean isCompleted, long createdAt) {
        this.id = id;
        this.systemId = systemId;
        this.year = year;
        this.month = month;
        this.paperNo = paperNo;
        this.title = title;
        this.sourceType = sourceType;
        this.durationMin = durationMin;
        this.totalScore = totalScore;
        this.payloadJson = payloadJson;
        this.isCompleted = isCompleted;
        this.createdAt = createdAt;
    }
}

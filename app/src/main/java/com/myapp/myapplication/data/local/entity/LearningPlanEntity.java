package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "learning_plan")
public class LearningPlanEntity {

    @PrimaryKey
    public int id = 1;

    @NonNull
    @ColumnInfo(name = "active_pack_id")
    public String activePackId;

    @ColumnInfo(name = "daily_new_limit")
    public int dailyNewLimit;

    @ColumnInfo(name = "daily_review_limit")
    public int dailyReviewLimit;

    @ColumnInfo(name = "target_exam_date")
    public String targetExamDate;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    public LearningPlanEntity(@NonNull String activePackId, int dailyNewLimit,
                              int dailyReviewLimit, String targetExamDate, long updatedAt) {
        this.id = 1;
        this.activePackId = activePackId;
        this.dailyNewLimit = dailyNewLimit;
        this.dailyReviewLimit = dailyReviewLimit;
        this.targetExamDate = targetExamDate;
        this.updatedAt = updatedAt;
    }
}

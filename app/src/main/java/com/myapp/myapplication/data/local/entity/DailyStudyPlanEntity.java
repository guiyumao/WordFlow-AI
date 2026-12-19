package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * One generated plan per local calendar day. Regenerating the same day bumps
 * {@code plan_version} and rewrites {@code adjust_reason} instead of inserting a second plan,
 * which keeps "today" unambiguous while preserving why it changed.
 */
@Entity(
        tableName = "daily_study_plan",
        indices = {@Index(value = {"plan_date"}, unique = true)}
)
public class DailyStudyPlanEntity {

    @PrimaryKey
    @NonNull
    public String id;

    /** Local calendar day key, {@code yyyy-MM-dd}. */
    @NonNull
    @ColumnInfo(name = "plan_date")
    public String planDate;

    @ColumnInfo(name = "goal_revision_id")
    public String goalRevisionId;

    @ColumnInfo(name = "generated_at")
    public long generatedAt;

    @ColumnInfo(name = "available_minutes", defaultValue = "30")
    public int availableMinutes;

    /** ACTIVE while the day is open, CLOSED once the user finishes or the day is sealed. */
    @NonNull
    public String status;

    /** Human readable explanation when the generator deviated from the goal targets. */
    @ColumnInfo(name = "adjust_reason")
    public String adjustReason;

    @ColumnInfo(name = "plan_version", defaultValue = "1")
    public int planVersion;

    /** Snapshot of how many due reviews existed when this version was generated. */
    @ColumnInfo(name = "due_backlog", defaultValue = "0")
    public int dueBacklog;

    public DailyStudyPlanEntity(@NonNull String id, @NonNull String planDate, String goalRevisionId,
                               long generatedAt, int availableMinutes, @NonNull String status,
                               String adjustReason, int planVersion, int dueBacklog) {
        this.id = id;
        this.planDate = planDate;
        this.goalRevisionId = goalRevisionId;
        this.generatedAt = generatedAt;
        this.availableMinutes = availableMinutes;
        this.status = status;
        this.adjustReason = adjustReason;
        this.planVersion = planVersion;
        this.dueBacklog = dueBacklog;
    }
}

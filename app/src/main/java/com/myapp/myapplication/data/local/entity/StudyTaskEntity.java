package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * A single actionable unit inside a {@link DailyStudyPlanEntity}. Tasks are created by the
 * deterministic generator, never by the model layer, and every task references the module the
 * user must open to make progress.
 */
@Entity(
        tableName = "study_task",
        indices = {
                @Index(value = {"plan_id"}),
                @Index(value = {"task_type"}),
                @Index(value = {"status"})
        }
)
public class StudyTaskEntity {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_SKIPPED = "SKIPPED";

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    @ColumnInfo(name = "plan_id")
    public String planId;

    /** See {@code core.plan.StudyTaskType}. */
    @NonNull
    @ColumnInfo(name = "task_type")
    public String taskType;

    /** Pack id, paper id, scenario id … whatever the task points at. Nullable by design. */
    @ColumnInfo(name = "source_ref")
    public String sourceRef;

    /** Why this task exists. Shown verbatim to the user; never auto-generated prose. */
    @NonNull
    public String reason;

    @ColumnInfo(defaultValue = "50")
    public int priority;

    @ColumnInfo(name = "est_minutes", defaultValue = "5")
    public int estMinutes;

    @ColumnInfo(name = "target_count", defaultValue = "0")
    public int targetCount;

    @ColumnInfo(name = "done_count", defaultValue = "0")
    public int doneCount;

    @NonNull
    public String status;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    @ColumnInfo(name = "completed_at", defaultValue = "0")
    public long completedAt;

    @ColumnInfo(name = "sort_order", defaultValue = "0")
    public int sortOrder;

    public StudyTaskEntity(@NonNull String id, @NonNull String planId, @NonNull String taskType,
                           String sourceRef, @NonNull String reason, int priority, int estMinutes,
                           int targetCount, int doneCount, @NonNull String status, long createdAt,
                           long completedAt, int sortOrder) {
        this.id = id;
        this.planId = planId;
        this.taskType = taskType;
        this.sourceRef = sourceRef;
        this.reason = reason;
        this.priority = priority;
        this.estMinutes = estMinutes;
        this.targetCount = targetCount;
        this.doneCount = doneCount;
        this.status = status;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
        this.sortOrder = sortOrder;
    }
}

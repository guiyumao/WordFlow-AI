package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "review_log",
        foreignKeys = @ForeignKey(
                entity = UserWordProgressEntity.class,
                parentColumns = "id",
                childColumns = "progress_id",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index(value = {"progress_id"}), @Index(value = {"reviewed_at"})}
)
public class ReviewLogEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    @ColumnInfo(name = "progress_id")
    public String progressId;

    public int rating;

    @ColumnInfo(name = "state_before")
    public int stateBefore;

    @ColumnInfo(name = "stability_before")
    public double stabilityBefore;

    @ColumnInfo(name = "difficulty_before")
    public double difficultyBefore;

    @ColumnInfo(name = "elapsed_days")
    public double elapsedDays;

    @ColumnInfo(name = "scheduled_days")
    public double scheduledDays;

    @ColumnInfo(name = "review_duration_ms")
    public long reviewDurationMs;

    @ColumnInfo(name = "reviewed_at")
    public long reviewedAt;

    @ColumnInfo(name = "sync_status")
    public int syncStatus;

    @ColumnInfo(name = "voided_at", defaultValue = "0")
    public long voidedAt;

    /**
     * Scheduling algorithm that produced this review (e.g. {@code fsrs-4.5.wordflow.1}).
     * Nullable so rows written before Room v13 stay readable; a null value means
     * "legacy WordFlow FSRS variant".
     */
    @ColumnInfo(name = "algorithm_version")
    public String algorithmVersion;

    public ReviewLogEntity(@NonNull String id, @NonNull String progressId, int rating,
                           int stateBefore, double stabilityBefore, double difficultyBefore,
                           double elapsedDays, double scheduledDays, long reviewDurationMs,
                           long reviewedAt, int syncStatus, String algorithmVersion) {
        this.id = id;
        this.progressId = progressId;
        this.rating = rating;
        this.stateBefore = stateBefore;
        this.stabilityBefore = stabilityBefore;
        this.difficultyBefore = difficultyBefore;
        this.elapsedDays = elapsedDays;
        this.scheduledDays = scheduledDays;
        this.reviewDurationMs = reviewDurationMs;
        this.reviewedAt = reviewedAt;
        this.syncStatus = syncStatus;
        this.algorithmVersion = algorithmVersion;
    }

    /** Legacy constructor kept for pre-v13 fixtures and tests. */
    @androidx.room.Ignore
    public ReviewLogEntity(@NonNull String id, @NonNull String progressId, int rating,
                           int stateBefore, double stabilityBefore, double difficultyBefore,
                           double elapsedDays, double scheduledDays, long reviewDurationMs,
                           long reviewedAt, int syncStatus) {
        this(id, progressId, rating, stateBefore, stabilityBefore, difficultyBefore,
                elapsedDays, scheduledDays, reviewDurationMs, reviewedAt, syncStatus, null);
    }
}

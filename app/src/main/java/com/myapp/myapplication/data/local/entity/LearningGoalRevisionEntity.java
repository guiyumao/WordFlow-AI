package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Immutable snapshot of a learner's study goal. Editing a goal appends a new revision and
 * closes the previous one ({@code effective_until}), so historical completion rates keep the
 * targets that were actually in force on that day instead of being recalculated with new ones.
 */
@Entity(
        tableName = "learning_goal_revision",
        indices = {
                @Index(value = {"revision_no"}, unique = true),
                @Index(value = {"is_active"})
        }
)
public class LearningGoalRevisionEntity {

    @PrimaryKey
    @NonNull
    public String id;

    /** Monotonic per-device revision number; 1 for the first goal ever saved. */
    @ColumnInfo(name = "revision_no")
    public int revisionNo;

    @NonNull
    @ColumnInfo(name = "exam_system")
    public String examSystem;

    /** ISO-8601 date ({@code yyyy-MM-dd}) or null when the goal has no deadline. */
    @ColumnInfo(name = "exam_date")
    public String examDate;

    @ColumnInfo(name = "daily_minutes", defaultValue = "30")
    public int dailyMinutes;

    @ColumnInfo(name = "daily_new_target", defaultValue = "20")
    public int dailyNewTarget;

    @ColumnInfo(name = "daily_review_target", defaultValue = "100")
    public int dailyReviewTarget;

    /** Free-form self-assessment such as CET4 / CET6 / beginner; null means "not stated". */
    @ColumnInfo(name = "learner_level")
    public String learnerLevel;

    /** Comma separated skill codes the learner flagged as weak; never inferred. */
    @ColumnInfo(name = "weak_skills")
    public String weakSkills;

    @ColumnInfo(name = "ai_recommend_enabled", defaultValue = "1")
    public int aiRecommendEnabled;

    @ColumnInfo(name = "effective_from")
    public long effectiveFrom;

    /** {@link Long#MAX_VALUE} while the revision is still in force. */
    @ColumnInfo(name = "effective_until")
    public long effectiveUntil;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    @ColumnInfo(name = "is_active", defaultValue = "1")
    public int isActive;

    public LearningGoalRevisionEntity(@NonNull String id, int revisionNo, @NonNull String examSystem,
                                      String examDate, int dailyMinutes, int dailyNewTarget,
                                      int dailyReviewTarget, String learnerLevel, String weakSkills,
                                      int aiRecommendEnabled, long effectiveFrom, long effectiveUntil,
                                      long createdAt, int isActive) {
        this.id = id;
        this.revisionNo = revisionNo;
        this.examSystem = examSystem;
        this.examDate = examDate;
        this.dailyMinutes = dailyMinutes;
        this.dailyNewTarget = dailyNewTarget;
        this.dailyReviewTarget = dailyReviewTarget;
        this.learnerLevel = learnerLevel;
        this.weakSkills = weakSkills;
        this.aiRecommendEnabled = aiRecommendEnabled;
        this.effectiveFrom = effectiveFrom;
        this.effectiveUntil = effectiveUntil;
        this.createdAt = createdAt;
        this.isActive = isActive;
    }
}

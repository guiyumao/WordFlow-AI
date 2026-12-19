package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Per-user achievement progress, derived from real learning records (never from check-in alone).
 */
@Entity(tableName = "user_achievement",
        foreignKeys = @ForeignKey(entity = AchievementEntity.class,
                parentColumns = "code", childColumns = "achievement_code",
                onDelete = ForeignKey.CASCADE),
        indices = @Index(value = {"achievement_code"}, unique = true))
public class UserAchievementEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    @ColumnInfo(name = "achievement_code")
    public String achievementCode;

    public boolean unlocked;

    @ColumnInfo(name = "unlocked_at")
    public long unlockedAt;

    public int progress;

    public UserAchievementEntity(@NonNull String achievementCode, boolean unlocked,
                                 long unlockedAt, int progress) {
        this.achievementCode = achievementCode;
        this.unlocked = unlocked;
        this.unlockedAt = unlockedAt;
        this.progress = progress;
    }
}

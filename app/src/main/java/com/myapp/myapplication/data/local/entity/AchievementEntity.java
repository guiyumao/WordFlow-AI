package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Achievement definition. Rows are seeded by the v10 -> v11 migration so existing installs and
 * fresh installs share the same catalogue without touching user data.
 */
@Entity(tableName = "achievement")
public class AchievementEntity {

    public static final String TYPE_STREAK = "STREAK";
    public static final String TYPE_WORDS = "WORDS";
    public static final String TYPE_EXAM = "EXAM";
    public static final String TYPE_AI = "AI";

    @PrimaryKey
    @NonNull
    public String code;

    @NonNull
    public String title;

    @NonNull
    public String description;

    /** streak / words / exam / ai — mapped to a themed vector icon in the UI layer. */
    @NonNull
    public String icon;

    @ColumnInfo(name = "target_value")
    public int targetValue;

    @NonNull
    @ColumnInfo(name = "achievement_type")
    public String achievementType;

    @ColumnInfo(name = "sort_order")
    public int sortOrder;

    public AchievementEntity(@NonNull String code, @NonNull String title, @NonNull String description,
                             @NonNull String icon, int targetValue, @NonNull String achievementType,
                             int sortOrder) {
        this.code = code;
        this.title = title;
        this.description = description;
        this.icon = icon;
        this.targetValue = targetValue;
        this.achievementType = achievementType;
        this.sortOrder = sortOrder;
    }
}

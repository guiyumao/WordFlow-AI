package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Key-value store for personal app settings (theme mode, backend URL, preferences).
 */
@Entity(tableName = "user_settings")
public class UserSettingEntity {

    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "setting_key")
    public String key;

    @NonNull
    @ColumnInfo(name = "setting_value")
    public String value;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    public UserSettingEntity(@NonNull String key, @NonNull String value, long updatedAt) {
        this.key = key;
        this.value = value;
        this.updatedAt = updatedAt;
    }
}

package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "study_session",
        indices = {@Index(value = {"started_at"})}
)
public class StudySessionEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    @ColumnInfo(name = "module_type")
    public String moduleType;

    @ColumnInfo(name = "duration_sec")
    public int durationSec;

    @ColumnInfo(name = "items_count")
    public int itemsCount;

    @ColumnInfo(name = "started_at")
    public long startedAt;

    @ColumnInfo(name = "ended_at")
    public long endedAt;

    public StudySessionEntity(@NonNull String id, @NonNull String moduleType,
                              int durationSec, int itemsCount, long startedAt, long endedAt) {
        this.id = id;
        this.moduleType = moduleType;
        this.durationSec = durationSec;
        this.itemsCount = itemsCount;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
    }
}

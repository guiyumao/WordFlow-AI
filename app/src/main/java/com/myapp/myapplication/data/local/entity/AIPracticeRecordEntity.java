package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "ai_practice_record", indices = @Index(value = {"module", "created_at"}))
public class AIPracticeRecordEntity {
    @PrimaryKey @NonNull public String id;
    @NonNull public String module;
    @NonNull public String title;
    @NonNull @ColumnInfo(name = "source_text") public String sourceText;
    @NonNull public String result;
    @ColumnInfo(name = "created_at") public long createdAt;

    public AIPracticeRecordEntity(@NonNull String id, @NonNull String module, @NonNull String title,
                                  @NonNull String sourceText, @NonNull String result, long createdAt) {
        this.id = id;
        this.module = module;
        this.title = title;
        this.sourceText = sourceText;
        this.result = result;
        this.createdAt = createdAt;
    }
}

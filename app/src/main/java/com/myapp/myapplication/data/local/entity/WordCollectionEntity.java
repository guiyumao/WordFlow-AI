package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "word_collection",
        indices = {@Index(value = {"name"}, unique = true)}
)
public class WordCollectionEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name;

    public String description;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public WordCollectionEntity(@NonNull String name, String description, long createdAt) {
        this.name = name;
        this.description = description;
        this.createdAt = createdAt;
    }
}

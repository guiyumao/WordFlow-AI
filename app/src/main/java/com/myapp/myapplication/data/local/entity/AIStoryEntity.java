package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "ai_story")
public class AIStoryEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @ColumnInfo(name = "pack_id")
    public String packId;

    public String title;

    public String theme;

    @ColumnInfo(name = "cefr_level")
    public String cefrLevel;

    @ColumnInfo(name = "target_words_json")
    public String targetWordsJson;

    @ColumnInfo(name = "content_en")
    public String contentEn;

    @ColumnInfo(name = "sentences_json")
    public String sentencesJson;

    @ColumnInfo(name = "quiz_json")
    public String quizJson;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public AIStoryEntity(@NonNull String id, String packId, String title, String theme,
                         String cefrLevel, String targetWordsJson, String contentEn,
                         String sentencesJson, String quizJson, long createdAt) {
        this.id = id;
        this.packId = packId;
        this.title = title;
        this.theme = theme;
        this.cefrLevel = cefrLevel;
        this.targetWordsJson = targetWordsJson;
        this.contentEn = contentEn;
        this.sentencesJson = sentencesJson;
        this.quizJson = quizJson;
        this.createdAt = createdAt;
    }
}

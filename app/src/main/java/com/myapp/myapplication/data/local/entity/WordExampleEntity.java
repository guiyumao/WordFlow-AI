package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "word_example",
        foreignKeys = {
                @ForeignKey(
                        entity = WordEntity.class,
                        parentColumns = "id",
                        childColumns = "word_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = WordSenseEntity.class,
                        parentColumns = "id",
                        childColumns = "sense_id",
                        onDelete = ForeignKey.SET_NULL
                )
        },
        indices = {@Index(value = {"word_id"}), @Index(value = {"sense_id"})}
)
public class WordExampleEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "word_id")
    public long wordId;

    @ColumnInfo(name = "sense_id")
    public Long senseId;

    @NonNull
    @ColumnInfo(name = "sentence_en")
    public String sentenceEn;

    @NonNull
    @ColumnInfo(name = "sentence_zh")
    public String sentenceZh;

    @ColumnInfo(name = "source_tag")
    public String sourceTag;

    @ColumnInfo(name = "audio_url")
    public String audioUrl;

    public WordExampleEntity(long wordId, Long senseId, @NonNull String sentenceEn,
                             @NonNull String sentenceZh, String sourceTag) {
        this.wordId = wordId;
        this.senseId = senseId;
        this.sentenceEn = sentenceEn;
        this.sentenceZh = sentenceZh;
        this.sourceTag = sourceTag;
    }
}

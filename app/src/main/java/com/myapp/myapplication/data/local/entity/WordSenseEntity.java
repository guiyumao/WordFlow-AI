package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "word_sense",
        foreignKeys = @ForeignKey(
                entity = WordEntity.class,
                parentColumns = "id",
                childColumns = "word_id",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index(value = {"word_id"})}
)
public class WordSenseEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "word_id")
    public long wordId;

    @NonNull
    public String pos;

    @NonNull
    @ColumnInfo(name = "meaning_zh")
    public String meaningZh;

    @ColumnInfo(name = "meaning_en")
    public String meaningEn;

    @ColumnInfo(name = "synonyms_json")
    public String synonymsJson;

    @ColumnInfo(name = "antonyms_json")
    public String antonymsJson;

    @ColumnInfo(name = "collocations_json")
    public String collocationsJson;

    @ColumnInfo(name = "sense_order")
    public int senseOrder;

    public WordSenseEntity(long wordId, @NonNull String pos, @NonNull String meaningZh,
                           String meaningEn, String synonymsJson, String antonymsJson,
                           String collocationsJson, int senseOrder) {
        this.wordId = wordId;
        this.pos = pos;
        this.meaningZh = meaningZh;
        this.meaningEn = meaningEn;
        this.synonymsJson = synonymsJson;
        this.antonymsJson = antonymsJson;
        this.collocationsJson = collocationsJson;
        this.senseOrder = senseOrder;
    }
}

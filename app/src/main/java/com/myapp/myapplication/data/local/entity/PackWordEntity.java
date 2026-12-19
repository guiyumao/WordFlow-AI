package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "pack_word",
        foreignKeys = {
                @ForeignKey(
                        entity = VocabularyPackEntity.class,
                        parentColumns = "id",
                        childColumns = "pack_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = WordEntity.class,
                        parentColumns = "id",
                        childColumns = "word_id",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {
                @Index(value = {"pack_id", "word_id"}, unique = true),
                @Index(value = {"word_id"})
        }
)
public class PackWordEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    @ColumnInfo(name = "pack_id")
    public String packId;

    @ColumnInfo(name = "word_id")
    public long wordId;

    public int importance;

    @ColumnInfo(name = "exam_notes")
    public String examNotes;

    @ColumnInfo(name = "unit_no")
    public int unitNo;

    public PackWordEntity(@NonNull String packId, long wordId, int importance,
                          String examNotes, int unitNo) {
        this.packId = packId;
        this.wordId = wordId;
        this.importance = importance;
        this.examNotes = examNotes;
        this.unitNo = unitNo;
    }
}

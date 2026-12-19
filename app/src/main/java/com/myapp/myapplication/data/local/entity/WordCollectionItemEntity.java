package com.myapp.myapplication.data.local.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

@Entity(
        tableName = "word_collection_item",
        primaryKeys = {"collection_id", "word_id"},
        foreignKeys = {
                @ForeignKey(
                        entity = WordCollectionEntity.class,
                        parentColumns = "id",
                        childColumns = "collection_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = WordEntity.class,
                        parentColumns = "id",
                        childColumns = "word_id",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {@Index(value = {"word_id"})}
)
public class WordCollectionItemEntity {

    @ColumnInfo(name = "collection_id")
    public long collectionId;

    @ColumnInfo(name = "word_id")
    public long wordId;

    @ColumnInfo(name = "added_at")
    public long addedAt;

    public WordCollectionItemEntity(long collectionId, long wordId, long addedAt) {
        this.collectionId = collectionId;
        this.wordId = wordId;
        this.addedAt = addedAt;
    }
}

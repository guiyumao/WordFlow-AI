package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * 学习笔记：学习者为某个词写下的自由文本备忘，每词一条，覆盖更新。
 * 纯本地附加表，迁移到 v15 新增。
 */
@Entity(
        tableName = "word_note",
        indices = {
                @Index(value = {"word_id", "pack_id"}, unique = true),
                @Index(value = {"updated_at"})
        }
)
public class WordNoteEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @ColumnInfo(name = "word_id")
    public long wordId;

    @NonNull
    @ColumnInfo(name = "pack_id")
    public String packId;

    @NonNull
    @ColumnInfo(name = "word_text")
    public String wordText;

    @NonNull
    public String content;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    @ColumnInfo(name = "sync_status", defaultValue = "0")
    public int syncStatus;

    public WordNoteEntity(@NonNull String id, long wordId, @NonNull String packId,
                          @NonNull String wordText, @NonNull String content,
                          long updatedAt, int syncStatus) {
        this.id = id;
        this.wordId = wordId;
        this.packId = packId;
        this.wordText = wordText;
        this.content = content;
        this.updatedAt = updatedAt;
        this.syncStatus = syncStatus;
    }
}

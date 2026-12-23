package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * 句库：学习者从词卡或详情页收藏的例句，按词归档，供后续随身听复习。
 * 纯本地附加表，迁移到 v15 新增；不写既有学习进度。
 */
@Entity(
        tableName = "saved_sentence",
        indices = {
                @Index(value = {"word_id", "pack_id"}),
                @Index(value = {"created_at"})
        }
)
public class SavedSentenceEntity {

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
    @ColumnInfo(name = "sentence_en")
    public String sentenceEn;

    @ColumnInfo(name = "sentence_zh")
    public String sentenceZh;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    /** 0 本地待同步，1 已同步；与既有进度/复习记录口径一致。 */
    @ColumnInfo(name = "sync_status", defaultValue = "0")
    public int syncStatus;

    public SavedSentenceEntity(@NonNull String id, long wordId, @NonNull String packId,
                               @NonNull String wordText, @NonNull String sentenceEn,
                               String sentenceZh, long createdAt, int syncStatus) {
        this.id = id;
        this.wordId = wordId;
        this.packId = packId;
        this.wordText = wordText;
        this.sentenceEn = sentenceEn;
        this.sentenceZh = sentenceZh;
        this.createdAt = createdAt;
        this.syncStatus = syncStatus;
    }
}

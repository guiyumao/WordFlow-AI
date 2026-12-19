package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Per-system user learning progress and FSRS memory state for a word.
 */
@Entity(
        tableName = "user_word_progress",
        foreignKeys = {
                @ForeignKey(
                        entity = WordEntity.class,
                        parentColumns = "id",
                        childColumns = "word_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = VocabularyPackEntity.class,
                        parentColumns = "id",
                        childColumns = "pack_id",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {
                @Index(value = {"word_id", "pack_id"}, unique = true),
                @Index(value = {"pack_id", "due_at"})
        }
)
public class UserWordProgressEntity {

    public static final int STATE_NEW = 0;
    public static final int STATE_LEARNING = 1;
    public static final int STATE_REVIEW = 2;
    public static final int STATE_RELEARNING = 3;

    @PrimaryKey
    @NonNull
    public String id;

    @ColumnInfo(name = "word_id")
    public long wordId;

    @NonNull
    @ColumnInfo(name = "pack_id")
    public String packId;

    @ColumnInfo(name = "is_in_wordbook")
    public boolean isInWordbook;

    @ColumnInfo(name = "is_favorite")
    public boolean isFavorite;

    @ColumnInfo(name = "mastery_level")
    public int masteryLevel;

    @ColumnInfo(name = "fsrs_state")
    public int fsrsState;

    public double difficulty;

    public double stability;

    public int reps;

    public int lapses;

    @ColumnInfo(name = "last_review_at")
    public long lastReviewAt;

    @ColumnInfo(name = "due_at")
    public long dueAt;

    @ColumnInfo(name = "sync_status")
    public int syncStatus;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    public UserWordProgressEntity(@NonNull String id, long wordId, @NonNull String packId,
                                  boolean isInWordbook, boolean isFavorite, int masteryLevel,
                                  int fsrsState, double difficulty, double stability,
                                  int reps, int lapses, long lastReviewAt, long dueAt,
                                  int syncStatus, long updatedAt) {
        this.id = id;
        this.wordId = wordId;
        this.packId = packId;
        this.isInWordbook = isInWordbook;
        this.isFavorite = isFavorite;
        this.masteryLevel = masteryLevel;
        this.fsrsState = fsrsState;
        this.difficulty = difficulty;
        this.stability = stability;
        this.reps = reps;
        this.lapses = lapses;
        this.lastReviewAt = lastReviewAt;
        this.dueAt = dueAt;
        this.syncStatus = syncStatus;
        this.updatedAt = updatedAt;
    }
}

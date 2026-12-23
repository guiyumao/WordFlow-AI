package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;

import java.util.List;

@Dao
public interface SavedSentenceDao {

    @Upsert
    void upsert(SavedSentenceEntity sentence);

    @Query("SELECT * FROM saved_sentence ORDER BY created_at DESC")
    LiveData<List<SavedSentenceEntity>> observeAll();

    @Query("SELECT COUNT(*) FROM saved_sentence")
    LiveData<Integer> observeCount();

    @Query("SELECT * FROM saved_sentence WHERE word_id = :wordId AND pack_id = :packId ORDER BY created_at DESC")
    List<SavedSentenceEntity> listForWord(long wordId, String packId);

    @Query("SELECT * FROM saved_sentence ORDER BY created_at DESC")
    List<SavedSentenceEntity> listAllSync();

    @Query("SELECT COUNT(*) FROM saved_sentence WHERE word_id = :wordId AND pack_id = :packId " +
            "AND sentence_en = :sentenceEn")
    int countForWord(long wordId, String packId, String sentenceEn);

    @Query("DELETE FROM saved_sentence WHERE id = :id")
    void deleteById(String id);

    /** P1-1 cloud-to-device merge: one row by its stable id. */
    @Query("SELECT * FROM saved_sentence WHERE id = :id LIMIT 1")
    SavedSentenceEntity getByIdSync(String id);

    /** P1-1: rows still waiting to be uploaded (sync_status = 0). */
    @Query("SELECT COUNT(*) FROM saved_sentence WHERE sync_status = 0")
    int countDirtySync();

    @Query("SELECT * FROM saved_sentence WHERE sync_status = 0 ORDER BY created_at LIMIT :limit")
    List<SavedSentenceEntity> getDirtySync(int limit);

    @Query("UPDATE saved_sentence SET sync_status = 1 WHERE id = :id AND created_at = :createdAt")
    int markSyncedIfUnchanged(String id, long createdAt);
}

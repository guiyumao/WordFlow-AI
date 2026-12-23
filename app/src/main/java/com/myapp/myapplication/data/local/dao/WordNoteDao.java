package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

import com.myapp.myapplication.data.local.entity.WordNoteEntity;

import java.util.List;

@Dao
public interface WordNoteDao {

    @Upsert
    void upsert(WordNoteEntity note);

    @Query("SELECT * FROM word_note WHERE word_id = :wordId AND pack_id = :packId LIMIT 1")
    LiveData<WordNoteEntity> observeForWord(long wordId, String packId);

    @Query("SELECT * FROM word_note ORDER BY updated_at DESC")
    LiveData<List<WordNoteEntity>> observeAll();

    @Query("SELECT * FROM word_note ORDER BY updated_at DESC")
    List<WordNoteEntity> listAllSync();

    @Query("SELECT COUNT(*) FROM word_note")
    LiveData<Integer> observeCount();

    @Query("DELETE FROM word_note WHERE id = :id")
    void deleteById(String id);

    /** P1-1 cloud-to-device merge: one row by its stable id. */
    @Query("SELECT * FROM word_note WHERE id = :id LIMIT 1")
    WordNoteEntity getByIdSync(String id);

    /** P1-1: the note that owns a (word, pack) slot — the table has a unique index on it. */
    @Query("SELECT * FROM word_note WHERE word_id = :wordId AND pack_id = :packId LIMIT 1")
    WordNoteEntity getForWordSync(long wordId, String packId);

    /** P1-1: notes still waiting to be uploaded (sync_status = 0). */
    @Query("SELECT COUNT(*) FROM word_note WHERE sync_status = 0")
    int countDirtySync();

    @Query("SELECT * FROM word_note WHERE sync_status = 0 ORDER BY updated_at LIMIT :limit")
    List<WordNoteEntity> getDirtySync(int limit);

    @Query("UPDATE word_note SET sync_status = 1 WHERE id = :id AND updated_at = :updatedAt")
    int markSyncedIfUnchanged(String id, long updatedAt);
}

package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.StudySessionEntity;

import java.util.List;

@Dao
public interface StudySessionDao {
    @Query("DELETE FROM study_session WHERE module_type = 'VOCAB' AND started_at = :startedAt")
    void deleteVocabularySession(long startedAt);


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(StudySessionEntity session);

    @Query("SELECT * FROM study_session ORDER BY started_at DESC LIMIT :limit")
    LiveData<List<StudySessionEntity>> observeRecent(int limit);

    @Query("SELECT COALESCE(SUM(duration_sec), 0) FROM study_session WHERE started_at >= :sinceMs")
    LiveData<Integer> observeTotalSecondsSince(long sinceMs);

    @Query("SELECT COALESCE(SUM(duration_sec), 0) FROM study_session")
    LiveData<Integer> observeTotalSeconds();

    /** Most recent sessions of one module, used by instrumentation checks on session logging. */
    @Query("SELECT * FROM study_session WHERE module_type = :moduleType ORDER BY started_at DESC LIMIT 5")
    List<StudySessionEntity> recentByModuleSync(String moduleType);
}

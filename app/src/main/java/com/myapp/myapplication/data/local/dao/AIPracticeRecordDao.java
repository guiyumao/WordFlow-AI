package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.AIPracticeRecordEntity;

import java.util.List;

@Dao
public interface AIPracticeRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void put(AIPracticeRecordEntity record);

    @Query("SELECT result FROM ai_practice_record WHERE module = 'memory_saved' AND title = :phrase ORDER BY created_at DESC LIMIT 1")
    String savedPhrase(String phrase);

    @Query("SELECT * FROM ai_practice_record WHERE module = :module ORDER BY created_at DESC LIMIT 30")
    LiveData<List<AIPracticeRecordEntity>> observeRecent(String module);
}

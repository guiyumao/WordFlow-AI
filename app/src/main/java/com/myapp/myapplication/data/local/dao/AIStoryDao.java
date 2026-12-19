package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.AIStoryEntity;

import java.util.List;

@Dao
public interface AIStoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(AIStoryEntity story);

    @Query("SELECT * FROM ai_story ORDER BY created_at DESC LIMIT 20")
    LiveData<List<AIStoryEntity>> observeRecentStories();
}

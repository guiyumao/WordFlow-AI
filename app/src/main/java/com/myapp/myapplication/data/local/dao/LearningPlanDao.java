package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.LearningPlanEntity;

@Dao
public interface LearningPlanDao {

    @Query("SELECT * FROM learning_plan WHERE id = 1 LIMIT 1")
    LiveData<LearningPlanEntity> observePlan();

    @Query("SELECT * FROM learning_plan WHERE id = 1 LIMIT 1")
    LearningPlanEntity getPlanSync();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(LearningPlanEntity plan);
}

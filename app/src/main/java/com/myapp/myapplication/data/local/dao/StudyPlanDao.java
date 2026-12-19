package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.DailyStudyPlanEntity;

import java.util.List;

@Dao
public interface StudyPlanDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(DailyStudyPlanEntity plan);

    @Query("SELECT * FROM daily_study_plan WHERE plan_date = :date LIMIT 1")
    LiveData<DailyStudyPlanEntity> observeByDate(String date);

    @Query("SELECT * FROM daily_study_plan WHERE plan_date = :date LIMIT 1")
    DailyStudyPlanEntity getByDateSync(String date);

    @Query("SELECT * FROM daily_study_plan WHERE id = :id LIMIT 1")
    DailyStudyPlanEntity getByIdSync(String id);

    @Query("SELECT * FROM daily_study_plan ORDER BY plan_date DESC LIMIT :limit")
    LiveData<List<DailyStudyPlanEntity>> observeRecent(int limit);

    @Query("SELECT * FROM daily_study_plan ORDER BY plan_date DESC LIMIT :limit")
    List<DailyStudyPlanEntity> getRecentSync(int limit);

    @Query("SELECT * FROM daily_study_plan ORDER BY plan_date ASC")
    List<DailyStudyPlanEntity> getAllSync();

    @Query("UPDATE daily_study_plan SET status = :status WHERE id = :id")
    int updateStatus(String id, String status);

    @Query("SELECT COUNT(*) FROM daily_study_plan")
    int countSync();
}

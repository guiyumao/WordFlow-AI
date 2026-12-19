package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.StudyTaskEntity;

import java.util.List;

@Dao
public interface StudyTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<StudyTaskEntity> tasks);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(StudyTaskEntity task);

    @Query("SELECT * FROM study_task WHERE plan_id = :planId ORDER BY sort_order ASC, priority DESC")
    LiveData<List<StudyTaskEntity>> observeByPlan(String planId);

    @Query("SELECT * FROM study_task WHERE plan_id = :planId ORDER BY sort_order ASC")
    List<StudyTaskEntity> getByPlanSync(String planId);

    @Query("SELECT * FROM study_task WHERE id = :id LIMIT 1")
    StudyTaskEntity getByIdSync(String id);

    @Query("SELECT * FROM study_task WHERE plan_id = :planId AND task_type = :type LIMIT 1")
    StudyTaskEntity findTaskInPlanSync(String planId, String type);

    /**
     * Most recent still-open task of a type across all plans. Used by the review pipeline to
     * credit the task the user actually opened, instead of reopening a stale plan.
     */
    @Query("SELECT * FROM study_task WHERE task_type = :type " +
            "AND status IN ('PENDING', 'IN_PROGRESS') ORDER BY created_at DESC LIMIT 1")
    StudyTaskEntity findOpenTaskSync(String type);

    @Query("UPDATE study_task SET done_count = :done WHERE id = :id")
    int setDoneCount(String id, int done);

    @Query("UPDATE study_task SET status = :status, completed_at = :completedAt WHERE id = :id")
    int setStatus(String id, String status, long completedAt);

    @Query("UPDATE study_task SET done_count = :done, status = :status, completed_at = :completedAt " +
            "WHERE id = :id")
    int updateProgress(String id, int done, String status, long completedAt);

    @Query("DELETE FROM study_task WHERE plan_id = :planId AND status = 'PENDING'")
    int deletePendingForPlan(String planId);

    @Query("SELECT * FROM study_task ORDER BY created_at ASC")
    List<StudyTaskEntity> getAllSync();

    @Query("SELECT COUNT(*) FROM study_task WHERE plan_id = :planId AND status = 'DONE'")
    int countDoneForPlan(String planId);

    @Query("SELECT COUNT(*) FROM study_task WHERE plan_id = :planId")
    int countForPlan(String planId);

    @Query("SELECT COUNT(*) FROM study_task t INNER JOIN daily_study_plan p ON p.id = t.plan_id " +
            "WHERE p.plan_date >= :fromDate")
    int countTasksSince(String fromDate);

    @Query("SELECT COUNT(*) FROM study_task t INNER JOIN daily_study_plan p ON p.id = t.plan_id " +
            "WHERE p.plan_date >= :fromDate AND t.status = 'DONE'")
    int countDoneTasksSince(String fromDate);
}

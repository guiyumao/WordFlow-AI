package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.LearningGoalRevisionEntity;

import java.util.List;

@Dao
public interface LearningGoalDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(LearningGoalRevisionEntity revision);

    @Query("SELECT * FROM learning_goal_revision WHERE is_active = 1 " +
            "ORDER BY revision_no DESC LIMIT 1")
    LiveData<LearningGoalRevisionEntity> observeActive();

    @Query("SELECT * FROM learning_goal_revision WHERE is_active = 1 " +
            "ORDER BY revision_no DESC LIMIT 1")
    LearningGoalRevisionEntity getActiveSync();

    @Query("SELECT * FROM learning_goal_revision WHERE id = :id LIMIT 1")
    LearningGoalRevisionEntity getByIdSync(String id);

    @Query("SELECT COALESCE(MAX(revision_no), 0) FROM learning_goal_revision")
    int maxRevisionNoSync();

    @Query("UPDATE learning_goal_revision SET is_active = 0, effective_until = :until " +
            "WHERE is_active = 1")
    int closeActive(long until);

    @Query("SELECT * FROM learning_goal_revision ORDER BY revision_no DESC")
    LiveData<List<LearningGoalRevisionEntity>> observeHistory();

    @Query("SELECT * FROM learning_goal_revision ORDER BY revision_no ASC")
    List<LearningGoalRevisionEntity> getAllSync();

    @Query("SELECT COUNT(*) FROM learning_goal_revision")
    int countSync();
}

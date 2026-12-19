package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import com.myapp.myapplication.data.local.entity.AchievementEntity;
import com.myapp.myapplication.data.local.entity.UserAchievementEntity;

import java.util.List;

@Dao
public interface AchievementDao {

    @Query("SELECT * FROM achievement ORDER BY sort_order")
    LiveData<List<AchievementEntity>> observeDefinitions();

    @Query("SELECT * FROM achievement ORDER BY sort_order")
    List<AchievementEntity> getDefinitionsSync();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertDefinitions(List<AchievementEntity> definitions);

    @Query("SELECT * FROM user_achievement")
    LiveData<List<UserAchievementEntity>> observeUserStates();

    @Query("SELECT * FROM user_achievement WHERE achievement_code = :code LIMIT 1")
    UserAchievementEntity getUserStateSync(String code);

    /**
     * Room's @Upsert cannot key on a secondary unique index when the primary key is
     * auto-generated: the fallback UPDATE targets id = 0 and silently touches no row.
     * So achievement state is written as "update by code, insert when absent".
     */
    @Query("UPDATE user_achievement SET unlocked = :unlocked, unlocked_at = :unlockedAt,"
            + " progress = :progress WHERE achievement_code = :code")
    int updateUserState(String code, boolean unlocked, long unlockedAt, int progress);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertUserState(UserAchievementEntity state);
}

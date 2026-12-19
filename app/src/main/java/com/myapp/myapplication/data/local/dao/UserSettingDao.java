package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.UserSettingEntity;

import java.util.List;

@Dao
public interface UserSettingDao {
    @Query("SELECT count(*) FROM user_settings WHERE instr(setting_key,'dictation.miss.'||:pack||'.')=1")
    int spellingMisses(String pack);

    @Query("DELETE FROM user_settings WHERE setting_key=:key AND setting_key LIKE 'dictation.miss.%'")
    void clearDrillMistake(String key);


    @Query("SELECT * FROM user_settings WHERE setting_key = :key LIMIT 1")
    LiveData<UserSettingEntity> observeByKey(String key);

    @Query("SELECT * FROM user_settings WHERE setting_key = :key LIMIT 1")
    UserSettingEntity getByKeySync(String key);

    @Query("SELECT * FROM user_settings WHERE setting_key IN ('server_url', 'client_token')")
    List<UserSettingEntity> getConnectionSettings();

    @Query("SELECT * FROM user_settings")
    LiveData<List<UserSettingEntity>> observeAll();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(UserSettingEntity setting);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(UserSettingEntity... settings);
}

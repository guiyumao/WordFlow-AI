package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;

import java.util.List;

@Dao
public interface CheckInDao {

    /** IGNORE + unique index = the database is the single source of truth for "one per day". */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(CheckInRecordEntity record);

    @Query("SELECT EXISTS(SELECT 1 FROM check_in_record WHERE check_in_date = :date)")
    boolean exists(String date);

    @Query("SELECT * FROM check_in_record WHERE check_in_date = :date LIMIT 1")
    CheckInRecordEntity getByDateSync(String date);

    @Query("SELECT check_in_date FROM check_in_record ORDER BY check_in_date DESC")
    LiveData<List<String>> observeDates();

    @Query("SELECT check_in_date FROM check_in_record ORDER BY check_in_date DESC")
    List<String> getDatesSync();

    // Check-ins are immutable and unique by date. A missing receipt is the durable upload queue.
    @Query("SELECT * FROM check_in_record c WHERE NOT EXISTS (SELECT 1 FROM user_settings s " +
            "WHERE s.setting_key = 'sync.checkin.ack.' || c.check_in_date) ORDER BY check_in_date LIMIT 30")
    List<CheckInRecordEntity> pendingCheckins();

    @Query("SELECT COUNT(*) FROM check_in_record")
    int countAllSync();

    @Query("SELECT COUNT(*) FROM check_in_record WHERE check_in_date BETWEEN :startDate AND :endDate")
    int countBetweenSync(String startDate, String endDate);
}

package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * One row per checked-in calendar day. The unique index on {@code check_in_date} is what makes
 * a second check-in on the same day impossible, even for concurrent taps.
 */
@Entity(tableName = "check_in_record",
        indices = @Index(value = {"check_in_date"}, unique = true))
public class CheckInRecordEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    /** ISO local date, {@code yyyy-MM-dd}, resolved with the user's zone at check-in time. */
    @NonNull
    @ColumnInfo(name = "check_in_date")
    public String checkInDate;

    @ColumnInfo(name = "checked_at")
    public long checkedAt;

    @NonNull
    @ColumnInfo(name = "time_zone_id")
    public String timeZoneId;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public CheckInRecordEntity(@NonNull String checkInDate, long checkedAt,
                               @NonNull String timeZoneId, long createdAt) {
        this.checkInDate = checkInDate;
        this.checkedAt = checkedAt;
        this.timeZoneId = timeZoneId;
        this.createdAt = createdAt;
    }
}

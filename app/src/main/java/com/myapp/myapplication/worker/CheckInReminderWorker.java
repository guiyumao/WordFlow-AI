package com.myapp.myapplication.worker;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.db.AppDatabase;

/**
 * Fires once per scheduled day. Skips the notification when the user already checked in, then
 * re-arms itself for the following day.
 */
public class CheckInReminderWorker extends Worker {

    public CheckInReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        ThemePreferences prefs = new ThemePreferences(context);
        if (!prefs.reminderEnabled()) {
            CheckInReminder.cancel(context);
            return Result.success();
        }
        boolean checkedToday = AppDatabase.getInstance(context).checkInDao()
                .exists(DayKeys.key(DayKeys.today()));
        if (!checkedToday) {
            CheckInReminder.notifyCheckIn(context);
        }
        CheckInReminder.reschedule(context);
        return Result.success();
    }
}

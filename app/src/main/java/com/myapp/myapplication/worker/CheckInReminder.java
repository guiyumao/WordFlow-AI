package com.myapp.myapplication.worker;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.time.DayKeys;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.concurrent.TimeUnit;

/**
 * Daily check-in reminder built on WorkManager. It is a normal (non-exact) scheduled reminder:
 * the worker re-arms itself for the next day, so no SCHEDULE_EXACT_ALARM permission is needed.
 * Nothing is posted when today's check-in already exists or the user disabled reminders.
 */
public final class CheckInReminder {

    public static final String CHANNEL_ID = "checkin_reminder";
    public static final String WORK_NAME = "checkin_daily_reminder";
    public static final int NOTIFICATION_ID = 4201;
    public static final String EXTRA_OPEN_CHECKIN = "open_checkin_calendar";

    private CheckInReminder() {
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.checkin_reminder_channel),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.checkin_reminder_desc));
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
    }

    /** Re-arms the reminder according to the stored settings. Safe to call on every app start. */
    public static void reschedule(Context context) {
        ThemePreferences prefs = new ThemePreferences(context);
        if (!prefs.reminderEnabled()) {
            cancel(context);
            return;
        }
        ensureChannel(context);
        long delayMs = delayToNext(prefs.reminderHour(), prefs.reminderMinute());
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(CheckInReminderWorker.class)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .addTag(WORK_NAME)
                .build();
        WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME, ExistingWorkPolicy.REPLACE, request);
    }

    public static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME);
    }

    public static long delayToNext(int hour, int minute) {
        LocalDateTime now = LocalDateTime.now(DayKeys.zone());
        LocalDateTime target = now.toLocalDate().atTime(LocalTime.of(hour, minute));
        if (!target.isAfter(now)) target = target.plusDays(1);
        return Math.max(1000L, Duration.between(now, target).toMillis());
    }

    public static boolean canPostNotifications(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    /** Posts the reminder; callers must already have verified there is no check-in today. */
    public static void notifyCheckIn(Context context) {
        if (!canPostNotifications(context)) return;
        ensureChannel(context);
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(EXTRA_OPEN_CHECKIN, true);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 100,
                intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_flame)
                .setContentTitle(context.getString(R.string.checkin_today))
                .setContentText(context.getString(R.string.checkin_reminder_text))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pending);
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException ignored) {
            // Permission can be revoked between the check and the post; never crash the worker.
        }
    }

    public static void dismissTodayNotification(Context context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    }

    public static String formatTime(int hour, int minute) {
        return String.format(java.util.Locale.getDefault(), "%02d:%02d", hour, minute);
    }
}

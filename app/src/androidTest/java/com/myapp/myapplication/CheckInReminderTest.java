package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.core.content.ContextCompat;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.testing.TestListenableWorkerBuilder;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;
import com.myapp.myapplication.worker.CheckInReminder;
import com.myapp.myapplication.worker.CheckInReminderWorker;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Proves the reminder really reaches the system notification service and that the worker stays
 * silent on a day that is already checked in. Runs against the real NotificationManager, so the
 * assertions describe what a user would actually see in the shade.
 */
@RunWith(AndroidJUnit4.class)
public class CheckInReminderTest {

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        grantNotificationPermission();
        CheckInReminder.ensureChannel(context);
    }

    private void grantNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.getUiAutomation().adoptShellPermissionIdentity(
                "android.permission.GRANT_RUNTIME_PERMISSIONS");
        try {
            instrumentation.getUiAutomation().executeShellCommand(
                    "pm grant " + context.getPackageName()
                            + " android.permission.POST_NOTIFICATIONS").close();
        } catch (Exception ignored) {
            // The permission is granted through adb on the CI device; a failure here only means
            // the assertion below is skipped instead of reporting a false negative.
        } finally {
            instrumentation.getUiAutomation().dropShellPermissionIdentity();
        }
    }

    private StatusBarNotification activeReminder() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return null;
        for (StatusBarNotification item : manager.getActiveNotifications()) {
            if (item.getId() == CheckInReminder.NOTIFICATION_ID) return item;
        }
        return null;
    }

    /** notify()/cancel() reach the system service asynchronously, so poll instead of racing it. */
    private StatusBarNotification awaitReminder(boolean present, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        StatusBarNotification item = activeReminder();
        while ((item != null) != present && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L);
            item = activeReminder();
        }
        return item;
    }

    @Test
    public void reminderNotificationIsPostedOnItsOwnChannelAndCanBeDismissed()
            throws InterruptedException {
        Assume.assumeTrue("POST_NOTIFICATIONS not granted on this device",
                CheckInReminder.canPostNotifications(context));

        CheckInReminder.dismissTodayNotification(context);
        assertEquals(null, awaitReminder(false, 2000L));

        CheckInReminder.notifyCheckIn(context);

        StatusBarNotification posted = awaitReminder(true, 3000L);
        assertNotNull("Reminder notification was not posted", posted);
        assertEquals(CheckInReminder.CHANNEL_ID, posted.getNotification().getChannelId());
        assertEquals(context.getString(R.string.checkin_today),
                String.valueOf(posted.getNotification().extras
                        .getCharSequence(Notification.EXTRA_TITLE)));
        assertNotNull("Notification must deep-link into the app",
                posted.getNotification().contentIntent);
        assertTrue((posted.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0);

        CheckInReminder.dismissTodayNotification(context);
        assertEquals(null, awaitReminder(false, 3000L));
    }

    @Test
    public void workerStaysSilentWhenTodayIsAlreadyCheckedIn() throws Exception {
        Assume.assumeTrue("POST_NOTIFICATIONS not granted on this device",
                CheckInReminder.canPostNotifications(context));

        new ThemePreferences(context).setReminder(true, 20, 0);
        AppDatabase database = AppDatabase.getInstance(context);
        long fixtureId = database.checkInDao().insert(new CheckInRecordEntity(
                DayKeys.key(DayKeys.today()), System.currentTimeMillis(),
                DayKeys.zone().getId(), System.currentTimeMillis()));
        try {
            assertTrue(database.checkInDao().exists(DayKeys.key(DayKeys.today())));

            CheckInReminder.dismissTodayNotification(context);
            WorkManagerTestInitHelper.initializeTestWorkManager(context);

            CheckInReminderWorker worker = TestListenableWorkerBuilder
                    .from(context, CheckInReminderWorker.class)
                    .build();
            worker.startWork().get();

            assertEquals("A checked-in day must never produce a reminder", null,
                    awaitReminder(false, 2000L));
        } finally {
            // Keep a pre-existing check-in intact; only remove a row inserted by this test.
            if (fixtureId > 0) {
                database.getOpenHelper().getWritableDatabase().execSQL(
                        "DELETE FROM check_in_record WHERE id = ?", new Object[]{fixtureId});
            }
        }
    }
}

package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;
import com.myapp.myapplication.data.local.entity.ReviewLogEntity;
import com.myapp.myapplication.data.local.entity.StudySessionEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.util.List;

/**
 * Room-level guarantees for check-ins: one row per day, reversible ordering, month counting.
 */
@RunWith(AndroidJUnit4.class)
public class CheckInDaoTest {

    private AppDatabase database;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .build();
    }

    @After
    public void tearDown() {
        database.close();
    }

    @Test
    public void secondCheckInSameDayIsRejectedAndHistoryIsOrdered() {
        LocalDate today = DayKeys.today();
        long first = database.checkInDao().insert(new CheckInRecordEntity(
                DayKeys.key(today), 1000, "Asia/Shanghai", 1000));
        long second = database.checkInDao().insert(new CheckInRecordEntity(
                DayKeys.key(today), 2000, "Asia/Shanghai", 2000));

        assertTrue(first > 0);
        assertEquals(-1L, second);
        assertEquals(1, database.checkInDao().countAllSync());
        assertTrue(database.checkInDao().exists(DayKeys.key(today)));

        database.checkInDao().insert(new CheckInRecordEntity(
                DayKeys.key(today.minusDays(1)), 500, "Asia/Shanghai", 500));
        database.checkInDao().insert(new CheckInRecordEntity(
                DayKeys.key(today.minusDays(40)), 100, "Asia/Shanghai", 100));

        List<String> dates = database.checkInDao().getDatesSync();
        assertEquals(3, dates.size());
        assertEquals(DayKeys.key(today), dates.get(0));
        assertEquals(DayKeys.key(today.minusDays(1)), dates.get(1));
    }

    @Test
    public void monthCountUsesIsoDateRange() {
        LocalDate anchor = LocalDate.of(2026, 12, 15);
        database.checkInDao().insert(new CheckInRecordEntity("2026-11-30", 1, "UTC", 1));
        database.checkInDao().insert(new CheckInRecordEntity("2026-12-01", 1, "UTC", 1));
        database.checkInDao().insert(new CheckInRecordEntity("2026-12-31", 1, "UTC", 1));
        database.checkInDao().insert(new CheckInRecordEntity("2027-01-01", 1, "UTC", 1));

        assertEquals(2, database.checkInDao().countBetweenSync(
                DayKeys.key(anchor.withDayOfMonth(1)), DayKeys.key(anchor.withDayOfMonth(31))));
    }

    @Test
    public void achievementsAreSeededForFreshInstall() {
        database.achievementDao().insertDefinitions(
                com.myapp.myapplication.data.repository.CheckInRepository.defaultAchievements());
        assertEquals(13, database.achievementDao().getDefinitionsSync().size());
        assertFalse(database.achievementDao().getDefinitionsSync().isEmpty());
    }

    @Test
    public void learningCalendarCountsEachRatingAndKeepsTimeSeparate() {
        VocabularySeedData.seedIfEmpty(database);
        long start = DayKeys.startOfDay(LocalDate.of(2026, 12, 8));
        long at = start + 1000;
        long word = database.wordDao().findWordIdByText("address");
        database.userWordProgressDao().upsert(new UserWordProgressEntity(
                "progress", word, "CET4", false, false, 3,
                UserWordProgressEntity.STATE_REVIEW, 5, 8, 4, 0, at, at, 1, at));
        database.reviewLogDao().insert(new ReviewLogEntity("new", "progress", 1, 0, 0, 0, 0, 0, 0, at, 0));
        database.reviewLogDao().insert(new ReviewLogEntity("learning", "progress", 3, 1, 0, 0, 0, 0, 0, at, 0));
        database.reviewLogDao().insert(new ReviewLogEntity("review", "progress", 3, 2, 0, 0, 0, 0, 0, at, 0));
        database.reviewLogDao().insert(new ReviewLogEntity("undone", "progress", 2, 2, 0, 0, 0, 0, 0, at, 0));
        database.reviewLogDao().voidRating("undone", at + 1);
        database.studySessionDao().insert(new StudySessionEntity("session", "VOCAB", 60, 3, at, at + 60000));
        long end = DayKeys.endOfDayExclusive(LocalDate.of(2026, 12, 8));
        var stats = database.studyStatsDao().getDayStat(start, end);
        assertEquals(1, stats.newWords);
        assertEquals(1, stats.reviews);
        assertEquals(3, stats.activityTotal());
        assertEquals(60, stats.durationSec);
        assertEquals(3, database.studyStatsDao().getActivityBetween(start, end).get(0).count);
    }

    /**
     * Regression guard: the achievement state must really land in the table. The previous
     * implementation relied on @Upsert with an auto-generated primary key, which resolved the
     * conflict on the unique achievement_code index by issuing UPDATE ... WHERE id = 0 and
     * silently updated nothing, leaving every achievement at 0/N.
     */
    @Test
    public void achievementStateIsWrittenAndUpdatedByCode() {
        database.achievementDao().insertDefinitions(
                com.myapp.myapplication.data.repository.CheckInRepository.defaultAchievements());

        int beforeInsert = database.achievementDao()
                .updateUserState("FIRST_CHECKIN", true, 1000L, 1);
        assertEquals(0, beforeInsert);

        long rowId = database.achievementDao().insertUserState(
                new com.myapp.myapplication.data.local.entity.UserAchievementEntity(
                        "FIRST_CHECKIN", true, 1000L, 1));
        assertTrue(rowId > 0);

        com.myapp.myapplication.data.local.entity.UserAchievementEntity stored =
                database.achievementDao().getUserStateSync("FIRST_CHECKIN");
        assertTrue(stored.unlocked);
        assertEquals(1, stored.progress);
        assertEquals(1000L, stored.unlockedAt);

        int afterInsert = database.achievementDao()
                .updateUserState("FIRST_CHECKIN", true, 1000L, 1);
        assertEquals(1, afterInsert);
        assertEquals(1, database.achievementDao().getUserStateSync("FIRST_CHECKIN").progress);
    }
}

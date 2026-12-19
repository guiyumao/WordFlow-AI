package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.database.Cursor;

import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.myapp.myapplication.data.local.db.AppDatabase;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.Collections;

/**
 * Verifies the v10 -> v11 upgrade in place: existing learning rows survive, the three new tables
 * and unique check-in index exist, and the achievement catalogue is seeded.
 */
@RunWith(AndroidJUnit4.class)
public class CheckInMigrationTest {

    private static final String TEST_DB = "migration-checkin-test";

    @Rule
    public MigrationTestHelper helper = new MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            AppDatabase.class,
            Collections.emptyList(),
            new FrameworkSQLiteOpenHelperFactory());

    @Test
    public void migratesFrom10To11PreservingLearningData() throws IOException {
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB, 10);
        db.execSQL("INSERT INTO vocabulary_pack (id, code, name, description, total_words, version) " +
                "VALUES ('CET4', 'CET4', '四级', '', 10, 1)");
        db.execSQL("INSERT INTO word (id, word, frequency_rank) VALUES (1, 'address', 1)");
        db.execSQL("INSERT INTO user_word_progress (id, word_id, pack_id, is_in_wordbook, " +
                "is_favorite, mastery_level, fsrs_state, difficulty, stability, reps, lapses, " +
                "last_review_at, due_at, sync_status, updated_at) VALUES " +
                "('p1', 1, 'CET4', 1, 0, 3, 2, 5.0, 10.0, 2, 0, 1000, 2000, 1, 1000)");
        db.execSQL("INSERT INTO review_log (id, progress_id, rating, state_before, " +
                "stability_before, difficulty_before, elapsed_days, scheduled_days, " +
                "review_duration_ms, reviewed_at, sync_status) VALUES " +
                "('r1', 'p1', 3, 0, 1.0, 5.0, 0, 1, 1200, 1700000000000, 0)");
        db.close();

        db = helper.runMigrationsAndValidate(TEST_DB, 11, true, AppDatabase.MIGRATION_10_11);

        assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM review_log"));
        assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM user_word_progress"));
        assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM word"));

        assertTrue(queryCount(db, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' " +
                "AND name = 'check_in_record'") == 1);
        assertTrue(queryCount(db, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' " +
                "AND name = 'user_achievement'") == 1);
        assertEquals(13, queryCount(db, "SELECT COUNT(*) FROM achievement"));

        db.execSQL("INSERT INTO check_in_record (check_in_date, checked_at, time_zone_id, created_at) " +
                "VALUES ('2026-12-07', 1, 'Asia/Shanghai', 1)");
        boolean duplicateRejected = false;
        try {
            db.execSQL("INSERT INTO check_in_record (check_in_date, checked_at, time_zone_id, created_at) " +
                    "VALUES ('2026-12-07', 2, 'Asia/Shanghai', 2)");
        } catch (android.database.sqlite.SQLiteConstraintException duplicate) {
            duplicateRejected = true;
        }
        assertTrue("unique check_in_date index must reject a second row", duplicateRejected);
        assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM check_in_record"));
        db.close();
    }

    @Test
    public void repairsStalePackCountsWithoutChangingPackMembership() throws IOException {
        SupportSQLiteDatabase db = helper.createDatabase("migration-pack-count-test", 11);
        db.execSQL("INSERT INTO vocabulary_pack VALUES ('A','A','First',NULL,500,1), ('B','B','Second',NULL,10,1)");
        db.execSQL("INSERT INTO word (id, word, frequency_rank) VALUES (1, 'address', 1)");
        db.execSQL("INSERT INTO pack_word (pack_id, word_id, importance, unit_no) VALUES ('A', 1, 1, 1)");
        db.close();

        db = helper.runMigrationsAndValidate("migration-pack-count-test", 12, true, AppDatabase.MIGRATION_11_12);
        try {
            assertEquals(1, queryCount(db, "SELECT total_words FROM vocabulary_pack WHERE id = 'A'"));
            assertEquals(0, queryCount(db, "SELECT total_words FROM vocabulary_pack WHERE id = 'B'"));
            assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM pack_word"));
            assertEquals(1, queryCount(db, "SELECT COUNT(*) FROM word"));
        } finally {
            db.close();
        }
    }

    private int queryCount(SupportSQLiteDatabase db, String sql) {
        try (Cursor cursor = db.query(sql)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }
}

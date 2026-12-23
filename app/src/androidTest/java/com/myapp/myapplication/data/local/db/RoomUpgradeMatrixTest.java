package com.myapp.myapplication.data.local.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;

import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.IOException;
import java.util.Collections;
import java.util.UUID;

@RunWith(Parameterized.class)
public class RoomUpgradeMatrixTest {
    private static final int CURRENT_VERSION = 15;
    private final int sourceVersion;

    @Parameterized.Parameters(name = "v{0} to v15")
    public static Integer[] sourceVersions() {
        return new Integer[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14};
    }

    public RoomUpgradeMatrixTest(int sourceVersion) {
        this.sourceVersion = sourceVersion;
    }

    @Rule
    public final MigrationTestHelper helper = new MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(), AppDatabase.class,
            Collections.emptyList(), new FrameworkSQLiteOpenHelperFactory());

    @Test
    public void opensThroughAppBuilderAndPreservesData() throws IOException {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "upgrade-matrix-" + UUID.randomUUID();
        try {
            createFixture(name);
            AppDatabase room = AppDatabase.builder(context, name).build();
            try {
                SupportSQLiteDatabase db = room.getOpenHelper().getWritableDatabase();
                assertEquals(CURRENT_VERSION, db.getVersion());
                assertEquals("dark", value(db, "SELECT setting_value FROM user_settings"));
                verifyBusinessRows(db);
                try (Cursor violations = db.query("PRAGMA foreign_key_check")) {
                    assertFalse("foreign-key violations after upgrade", violations.moveToFirst());
                }
            } finally {
                room.close();
            }
        } finally {
            context.deleteDatabase(name);
        }
    }

    private void createFixture(String name) throws IOException {
        int exportedVersion = sourceVersion == 8 ? 7 : sourceVersion;
        try (SupportSQLiteDatabase db = helper.createDatabase(name, exportedVersion)) {
            if (sourceVersion == 8) {
                AppDatabase.MIGRATION_7_8.migrate(db);
                db.setVersion(8);
                // No v8 export exists. Remove the v7 identity from this reconstructed fixture.
                db.execSQL("DROP TABLE room_master_table");
            }
            db.execSQL("INSERT INTO user_settings VALUES ('theme', 'dark', 123)");
            if (sourceVersion >= 2) {
                // v12 already ships correct pack sizes, so the fixture only carries a stale
                // count for older versions where MIGRATION_11_12 has to repair it.
                int staleTotal = sourceVersion >= 12 ? 1 : 500;
                db.execSQL("INSERT INTO vocabulary_pack (id, code, name, description, total_words, version) " +
                        "VALUES ('A', 'A', 'Fixture', NULL, " + staleTotal + ", 1)");
                db.execSQL("INSERT INTO word (id, word, frequency_rank) VALUES (1, 'address', 1)");
                db.execSQL("INSERT INTO pack_word (pack_id, word_id, importance, unit_no) VALUES ('A', 1, 1, 1)");
                db.execSQL("INSERT INTO user_word_progress (id, word_id, pack_id, is_in_wordbook, " +
                        "is_favorite, mastery_level, fsrs_state, difficulty, stability, reps, lapses, " +
                        "last_review_at, due_at, sync_status, updated_at) VALUES " +
                        "('p1', 1, 'A', 1, 0, 3, 2, 5.0, 10.0, 2, 0, 1000, 2000, 1, 1000)");
                // A v14 fixture skips the 13→14 provenance backfill, so seed the legacy
                // provenance columns the way that migration would have produced.
                if (sourceVersion == 14) {
                    db.execSQL("UPDATE word SET verification_status = 'LEGACY_UNVERIFIED' WHERE id = 1");
                    db.execSQL("UPDATE vocabulary_pack SET pack_origin = 'BUILTIN', " +
                            "verification_status = 'LEGACY_UNVERIFIED' WHERE id = 'A'");
                }
            }
            if (sourceVersion >= 3) {
                // A real v13 database was produced by MIGRATION_12_13, which stamps pre-existing
                // reviews with the legacy marker. The fixture has to reproduce that, otherwise it
                // describes a database that never existed.
                String algorithmColumn = sourceVersion >= 13 ? ", algorithm_version" : "";
                String algorithmValue = sourceVersion >= 13 ? ", 'legacy.wordflow.v0'" : "";
                db.execSQL("INSERT INTO review_log (id, progress_id, rating, state_before, " +
                        "stability_before, difficulty_before, elapsed_days, scheduled_days, " +
                        "review_duration_ms, reviewed_at, sync_status" + algorithmColumn + ") VALUES " +
                        "('r1', 'p1', 3, 0, 1.0, 5.0, 0, 1, 1200, 1000, 0" + algorithmValue + ")");
            }
            if (sourceVersion >= 4) {
                db.execSQL("INSERT INTO ai_story (id, title, created_at) VALUES ('s1', 'Saved story', 123)");
            }
            if (sourceVersion >= 5) {
                db.execSQL("INSERT INTO exam_attempt (id, mode, status, objective_score, subjective_ai_est_score, " +
                        "elapsed_sec, remaining_sec, answers_json, started_at, submitted_at, sync_status) " +
                        "VALUES ('e1', 'MOCK', 'IN_PROGRESS', 0, 0, 20, 100, '{\"q1\":\"B\"}', 123, 0, 0)");
            }
            if (sourceVersion >= 6) {
                db.execSQL("UPDATE exam_attempt SET question_index = 1 WHERE id = 'e1'");
            }
            if (sourceVersion >= 7) {
                db.execSQL("INSERT INTO ai_practice_record VALUES ('a1', 'WRITING', 'Draft', 'A draft', 'Saved', 123)");
            }
            if (sourceVersion >= 8) {
                db.execSQL("UPDATE exam_attempt SET section_times_json = '{\"reading\":20}' WHERE id = 'e1'");
            }
            if (sourceVersion >= 9) {
                db.execSQL("UPDATE review_log SET voided_at = 2000 WHERE id = 'r1'");
            }
            if (sourceVersion >= 11) {
                db.execSQL("INSERT INTO check_in_record (check_in_date, checked_at, time_zone_id, created_at) " +
                        "VALUES ('2026-12-07', 123, 'Asia/Shanghai', 123)");
                db.execSQL("INSERT INTO achievement VALUES ('fixture', 'Fixture', 'Fixture', '', 5, 'REVIEW', 1)");
                db.execSQL("INSERT INTO user_achievement (achievement_code, unlocked, unlocked_at, progress) " +
                        "VALUES ('fixture', 0, 0, 4)");
            }
        }
    }

    private void verifyBusinessRows(SupportSQLiteDatabase db) {
        if (sourceVersion >= 2) {
            assertEquals("address", value(db, "SELECT word FROM word WHERE id = 1"));
            assertEquals("1", value(db, "SELECT is_in_wordbook FROM user_word_progress WHERE id = 'p1'"));
            assertEquals("1", value(db, "SELECT COUNT(*) FROM pack_word WHERE pack_id = 'A' AND word_id = 1"));
            assertEquals("1", value(db, "SELECT total_words FROM vocabulary_pack WHERE id = 'A'"));
        }
        if (sourceVersion >= 3) {
            assertEquals("3", value(db, "SELECT rating FROM review_log WHERE id = 'r1'"));
            assertEquals(sourceVersion >= 9 ? "2000" : "0",
                    value(db, "SELECT voided_at FROM review_log WHERE id = 'r1'"));
            // v13 backfills the scheduling-algorithm marker for pre-existing reviews.
            assertEquals("legacy.wordflow.v0",
                    value(db, "SELECT algorithm_version FROM review_log WHERE id = 'r1'"));
        }
        if (sourceVersion >= 4) {
            assertEquals("Saved story", value(db, "SELECT title FROM ai_story WHERE id = 's1'"));
        }
        if (sourceVersion >= 5) {
            assertEquals("{\"q1\":\"B\"}", value(db, "SELECT answers_json FROM exam_attempt WHERE id = 'e1'"));
            assertEquals(sourceVersion >= 6 ? "1" : "0",
                    value(db, "SELECT question_index FROM exam_attempt WHERE id = 'e1'"));
            assertEquals(sourceVersion >= 8 ? "{\"reading\":20}" : null,
                    value(db, "SELECT section_times_json FROM exam_attempt WHERE id = 'e1'"));
        }
        if (sourceVersion >= 7) {
            assertEquals("Saved", value(db, "SELECT result FROM ai_practice_record WHERE id = 'a1'"));
        }
        if (sourceVersion >= 11) {
            assertEquals("Asia/Shanghai", value(db, "SELECT time_zone_id FROM check_in_record"));
            assertEquals("4", value(db, "SELECT progress FROM user_achievement WHERE achievement_code = 'fixture'"));
        }
        if (sourceVersion >= 2) {
            // v14 must not invent provenance for content it did not import: legacy rows are
            // explicitly marked unverified so the UI can say "source unknown" honestly.
            assertEquals("LEGACY_UNVERIFIED",
                    value(db, "SELECT verification_status FROM word WHERE id = 1"));
            assertEquals("BUILTIN", value(db, "SELECT pack_origin FROM vocabulary_pack WHERE id = 'A'"));
            assertEquals("LEGACY_UNVERIFIED",
                    value(db, "SELECT verification_status FROM vocabulary_pack WHERE id = 'A'"));
        }
        // The v14 planning tables are new in this version and must start empty — an upgrade
        // may never fabricate a plan or a study event on the user's behalf.
        assertEquals("0", value(db, "SELECT COUNT(*) FROM learning_goal_revision"));
        assertEquals("0", value(db, "SELECT COUNT(*) FROM daily_study_plan"));
        assertEquals("0", value(db, "SELECT COUNT(*) FROM study_task"));
        assertEquals("0", value(db, "SELECT COUNT(*) FROM study_event"));
        // v15 sentence book and notes start empty — an upgrade must not fabricate any.
        assertEquals("0", value(db, "SELECT COUNT(*) FROM saved_sentence"));
        assertEquals("0", value(db, "SELECT COUNT(*) FROM word_note"));
    }

    private static String value(SupportSQLiteDatabase db, String sql) {
        try (Cursor cursor = db.query(sql)) {
            assertTrue(sql, cursor.moveToFirst());
            return cursor.getString(0);
        }
    }
}

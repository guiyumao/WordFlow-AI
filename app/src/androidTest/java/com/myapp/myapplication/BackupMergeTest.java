package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;

import androidx.room.Room;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.myapp.myapplication.core.backup.BackupMergePlanner;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.fsrs.FsrsScheduler.Rating;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.repository.LearningBackupRepository;
import com.myapp.myapplication.data.repository.ReviewRepository;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Restore used to erase the local database and re-insert the file. A merge must instead add and
 * update, never delete — these tests pin that, plus the promise that a preview writes nothing.
 */
@RunWith(AndroidJUnit4.class)
public class BackupMergeTest {

    private final AppExecutors local = new AppExecutors(Runnable::run, r -> {
        throw new AssertionError("Offline");
    }, Runnable::run);

    private static ByteArrayInputStream asInput(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    private static ByteArrayInputStream asInput(JsonObject json) {
        return new ByteArrayInputStream(json.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] backupOf(AppDatabase db, ThemePreferences preferences) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new LearningBackupRepository(db, preferences).write(out);
        return out.toByteArray();
    }

    private static long count(AppDatabase db, String sql) {
        try (Cursor cursor = db.getOpenHelper().getReadableDatabase().query(sql)) {
            assertTrue(sql, cursor.moveToFirst());
            return cursor.getLong(0);
        }
    }

    @Test public void checkinMergeUsesDateAndProtectsCursor() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase a = Room.inMemoryDatabaseBuilder(context,AppDatabase.class).build();
        AppDatabase b = Room.inMemoryDatabaseBuilder(context,AppDatabase.class).build();
        try {
            var prefs = new ThemePreferences(context);
            a.checkInDao().insert(new com.myapp.myapplication.data.local.entity.CheckInRecordEntity(
                    "2026-12-09",100,"UTC",100));
            b.checkInDao().insert(new com.myapp.myapplication.data.local.entity.CheckInRecordEntity(
                    "2026-12-10",50,"UTC",50));
            var repo = new LearningBackupRepository(b,prefs);
            byte[] data = backupOf(a,prefs);
            repo.previewMerge(asInput(data));
            assertEquals(1,b.checkInDao().countAllSync());
            repo.merge(asInput(data));
            repo.merge(asInput(data));
            assertEquals(2,b.checkInDao().countAllSync());
            assertEquals(2,b.checkInDao().pendingCheckins().size());
            var file = JsonParser.parseString(new String(data,StandardCharsets.UTF_8)).getAsJsonObject();
            var setting = new JsonObject();
            setting.addProperty("setting_key","sync.checkin.cursor");
            setting.addProperty("setting_value","999");
            setting.addProperty("updated_at",100);
            file.getAsJsonObject("tables").getAsJsonArray("user_settings").add(setting);
            try {
                repo.merge(asInput(file));
                org.junit.Assert.fail("sync metadata must stay local");
            } catch (IllegalArgumentException expected) {
                org.junit.Assert.assertNull(b.userSettingDao().getByKeySync("sync.checkin.cursor"));
            }
        } finally { a.close(); b.close(); }
    }

    private void review(AppDatabase db) {
        ReviewRepository repository = new ReviewRepository(db, local);
        repository.loadStudyQueue("KAOYAN_1", false, cards -> {
            assertNotNull(cards);
            repository.submitReview(cards.get(0).progress, Rating.GOOD, 15, saved -> { });
        });
    }

    @Test
    public void mergeKeepsNewerLocalProgressAndNeverDeletesLocalRows() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        try {
            VocabularySeedData.seedIfEmpty(source);
            review(source);
            byte[] bytes = backupOf(source, preferences);
            assertEquals(2, JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                    .getAsJsonObject().get("format_version").getAsInt());

            VocabularySeedData.seedIfEmpty(target);
            review(target);
            SupportSQLiteDatabase targetDb = target.getOpenHelper().getWritableDatabase();
            // The phone is ahead of the file: everything local is newer.
            targetDb.execSQL("UPDATE user_word_progress SET mastery_level = 5, updated_at = 9999999999999");
            targetDb.execSQL("INSERT INTO word (id, word, frequency_rank) VALUES (9999, 'localonlyword', 1)");

            long progressRows = count(target, "SELECT COUNT(*) FROM user_word_progress");
            long masteryFive = count(target, "SELECT COUNT(*) FROM user_word_progress WHERE mastery_level = 5");
            assertEquals("setup: every local progress row must be newer and marked 5 (rows="
                    + progressRows + ")", progressRows, masteryFive);

            LearningBackupRepository repository = new LearningBackupRepository(target, preferences);
            long wordsBefore = count(target, "SELECT COUNT(*) FROM word");
            long reviewsBefore = count(target, "SELECT COUNT(*) FROM review_log");

            LearningBackupRepository.MergePreview preview = repository.previewMerge(asInput(bytes));
            assertEquals(2, preview.formatVersion);
            // A preview must not write. This is the whole reason it exists.
            assertEquals(wordsBefore, count(target, "SELECT COUNT(*) FROM word"));
            assertEquals(reviewsBefore, count(target, "SELECT COUNT(*) FROM review_log"));

            LearningBackupRepository.MergePreview applied = repository.merge(asInput(bytes));

            BackupMergePlanner.TablePlan progress = applied.plan.table("user_word_progress");
            String diagnosis = applied.plan.summary()
                    + " | reconciled=" + applied.reconciled
                    + " | progress rows=" + count(target, "SELECT COUNT(*) FROM user_word_progress")
                    + " toInsert=" + (progress == null ? -1 : progress.toInsert.size())
                    + " toUpdate=" + (progress == null ? -1 : progress.toUpdate.size())
                    + " conflicts=" + (progress == null ? -1 : progress.conflicts.size())
                    + " keptNewer=" + (progress == null ? -1 : progress.keptNewer);

            assertEquals("local-only word must survive " + diagnosis, 1,
                    count(target, "SELECT COUNT(*) FROM word WHERE word = 'localonlyword'"));
            assertEquals("local progress must not be rolled back by a stale file " + diagnosis, 1,
                    count(target, "SELECT COUNT(*) FROM user_word_progress WHERE mastery_level = 5"));
            // The file has this word's progress under a different primary key. Two devices always
            // generate different ids for the same word, so a merge that keys on id alone would
            // either duplicate the word or drop the other device's history entirely.
            assertTrue("the file's row for an existing word is folded in, not duplicated " + diagnosis,
                    applied.reconciled > 0);
            assertEquals("word-progress uniqueness is preserved " + diagnosis,
                    progressRows, count(target, "SELECT COUNT(*) FROM user_word_progress"));
            // Folding only helps if the file's reviews now hang off the surviving local row.
            assertEquals("every restored review points at a live progress row " + diagnosis, 0,
                    count(target, "SELECT COUNT(*) FROM review_log WHERE progress_id NOT IN "
                            + "(SELECT id FROM user_word_progress)"));
            assertTrue("the file's review log is added " + diagnosis,
                    count(target, "SELECT COUNT(*) FROM review_log") > reviewsBefore);
        } finally {
            source.close();
            target.close();
        }
    }

    @Test
    public void mergeIntoEmptyDatabaseReproducesTheBackup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        try {
            VocabularySeedData.seedIfEmpty(source);
            review(source);
            byte[] bytes = backupOf(source, preferences);

            BackupMergePlanner.Plan plan =
                    new LearningBackupRepository(target, preferences).merge(asInput(bytes)).plan;
            assertTrue(plan.added() > 0);
            assertEquals(count(source, "SELECT COUNT(*) FROM review_log"),
                    count(target, "SELECT COUNT(*) FROM review_log"));
            assertEquals(count(source, "SELECT COUNT(*) FROM user_word_progress"),
                    count(target, "SELECT COUNT(*) FROM user_word_progress"));
        } finally {
            source.close();
            target.close();
        }
    }

    @Test
    public void formatOneBackupWithoutPlanningTablesStillMerges() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        try {
            VocabularySeedData.seedIfEmpty(source);
            review(source);
            byte[] bytes = backupOf(source, preferences);

            JsonObject old = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            old.addProperty("format_version", 1);
            JsonObject tables = old.getAsJsonObject("tables");
            for (String table : new String[]{"learning_goal_revision", "daily_study_plan",
                    "study_task", "study_event"}) {
                tables.remove(table);
            }

            LearningBackupRepository repository = new LearningBackupRepository(target, preferences);
            assertEquals(1, repository.previewMerge(asInput(old)).formatVersion);
            repository.merge(asInput(old));

            assertTrue(count(target, "SELECT COUNT(*) FROM word") > 0);
            // A v1 file carries no plans, and merging must not invent any.
            assertEquals(0, count(target, "SELECT COUNT(*) FROM daily_study_plan"));
        } finally {
            source.close();
            target.close();
        }
    }

    @Test
    public void formatOneBackupRestoresIntoV14WithoutColumnFailures() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        try {
            VocabularySeedData.seedIfEmpty(source);
            review(source);
            byte[] bytes = backupOf(source, preferences);

            // Simulate a backup written before v14: provenance columns simply do not exist in it.
            JsonObject old = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            old.addProperty("format_version", 1);
            JsonObject tables = old.getAsJsonObject("tables");
            for (String table : new String[]{"learning_goal_revision", "daily_study_plan",
                    "study_task", "study_event"}) {
                tables.remove(table);
            }
            var wordRows = tables.getAsJsonArray("word");
            for (var element : wordRows) {
                JsonObject row = element.getAsJsonObject();
                for (String column : new String[]{"source", "source_url", "license",
                        "data_version", "imported_at", "verification_status", "external_id"}) {
                    row.remove(column);
                }
            }

            new LearningBackupRepository(target, preferences).restore(asInput(old));
            assertTrue(count(target, "SELECT COUNT(*) FROM word") > 0);
            // Restored legacy rows must be marked as unknown provenance, not as verified content.
            assertEquals(count(target, "SELECT COUNT(*) FROM word"),
                    count(target, "SELECT COUNT(*) FROM word WHERE verification_status = 'LEGACY_UNVERIFIED'"));
        } finally {
            source.close();
            target.close();
        }
    }

    @Test
    public void rowsWithoutATimestampBecomeConflictsAndStayLocal() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        try {
            VocabularySeedData.seedIfEmpty(source);
            byte[] bytes = backupOf(source, preferences);

            VocabularySeedData.seedIfEmpty(target);
            // vocabulary_pack has no timestamp column at all, so a differing row cannot be ordered.
            target.getOpenHelper().getWritableDatabase().execSQL(
                    "UPDATE vocabulary_pack SET total_words = 7 WHERE id = 'CET4'");

            BackupMergePlanner.Plan plan =
                    new LearningBackupRepository(target, preferences).merge(asInput(bytes)).plan;
            BackupMergePlanner.TablePlan packPlan = plan.table("vocabulary_pack");
            assertNotNull(packPlan);
            assertTrue("a differing row without a timestamp must be reported", packPlan.conflicts.size() > 0);
            assertEquals("...and the local value must survive", 7,
                    count(target, "SELECT total_words FROM vocabulary_pack WHERE id = 'CET4'"));
        } finally {
            source.close();
            target.close();
        }
    }
}

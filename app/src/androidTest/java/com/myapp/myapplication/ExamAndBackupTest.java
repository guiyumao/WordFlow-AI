package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.fsrs.FsrsScheduler.Rating;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemeType;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.ExamSeedData;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.data.repository.LearningBackupRepository;
import com.myapp.myapplication.data.repository.ReviewRepository;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class ExamAndBackupTest {
    private final AppExecutors local = new AppExecutors(Runnable::run, r -> {
        throw new AssertionError("Offline");
    }, Runnable::run);

    @Test
    public void randomSessionRestoresExactQuestionsAnswersAndTimer() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "exam-test-" + UUID.randomUUID() + ".db";
        AppDatabase db = Room.databaseBuilder(context, AppDatabase.class, name).build();
        try {
            ExamSeedData.seedIfEmpty(db);
            ExamRepository repository = new ExamRepository(db, local);
            repository.startAttempt("attempt-1", "", "RANDOM", "", "KAOYAN_1", (attempt, questions) -> {
                assertEquals(2, questions.size());
                assertEquals("PRACTICE_KEY", questions.get(0).question.answerStatus);
                repository.saveProgress(attempt, Collections.singletonMap(questions.get(0).question.id,
                        questions.get(0).question.correctAnswer), 17, 3583, 1, Collections.emptyMap());
            });
            ExamAttemptEntity saved = db.examDao().getAttemptSync("attempt-1");
            assertNotNull(saved.questionsJson);
            db.close();
            db = Room.databaseBuilder(context, AppDatabase.class, name).build();
            ExamRepository restored = new ExamRepository(db, local);
            restored.checkInProgressAttempt((attempt, questions) -> {
                assertEquals(saved.questionsJson, attempt.questionsJson);
                assertEquals(saved.answersJson, attempt.answersJson);
                assertEquals(3583, attempt.remainingSec);
                assertEquals(1, attempt.questionIndex);
                restored.submitAttempt(attempt, questions,
                        Collections.singletonMap(questions.get(0).question.id, questions.get(0).question.correctAnswer),
                        17, () -> assertEquals(2.0, attempt.objectiveScore, 0.001));
            });
            assertEquals(ExamAttemptEntity.STATUS_SUBMITTED, db.examDao().getAttemptSync("attempt-1").status);
        } finally {
            db.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void practiceDraftResumesByIdAndKeepsMockCompletionSeparate() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase db = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        try {
            ExamSeedData.seedIfEmpty(db);
            ExamRepository repository = new ExamRepository(db, local);
            String paper = "sample-ky1-2025";
            repository.startAttempt("practice", paper, ExamAttemptEntity.MODE_PAPER_PRACTICE, "", "",
                    (attempt, questions) -> {
                        assertEquals(0, attempt.remainingSec);
                        assertEquals(2, questions.size());
                        var first = questions.get(0).question;
                        repository.saveProgress(attempt, Collections.singletonMap(first.id, first.correctAnswer),
                                23, 0, 1, Collections.emptyMap());
                    });
            repository.startAttempt("mock", paper, ExamAttemptEntity.MODE_FULL_EXAM, "", "",
                    (attempt, questions) -> assertEquals(180 * 60, attempt.remainingSec));

            repository.resumeAttempt("practice", (attempt, questions) -> {
                assertEquals("practice", attempt.id);
                assertEquals(ExamAttemptEntity.MODE_PAPER_PRACTICE, attempt.mode);
                assertEquals(23, attempt.elapsedSec);
                assertEquals(1, attempt.questionIndex);
                var first = questions.get(0).question;
                var restored = JsonParser.parseString(attempt.answersJson).getAsJsonObject();
                assertEquals(first.correctAnswer, restored.get(first.id).getAsString());
                repository.submitAttempt(attempt, questions,
                        Collections.singletonMap(first.id, first.correctAnswer), 24,
                        () -> assertEquals(2.0, attempt.objectiveScore, 0.001));
            });
            assertFalse(db.examDao().getPaperSync(paper).isCompleted);
            repository.resumeAttempt("practice", (attempt, questions) -> {
                assertNull(attempt);
                assertTrue(questions.isEmpty());
            });
            repository.startAttempt("practice", paper, ExamAttemptEntity.MODE_PAPER_PRACTICE, "", "",
                    (attempt, questions) -> assertNull(attempt));
            assertEquals(ExamAttemptEntity.STATUS_SUBMITTED, db.examDao().getAttemptSync("practice").status);
            repository.resumeAttempt("mock", (attempt, questions) -> repository.submitAttempt(
                    attempt, questions, Collections.emptyMap(), 10, () -> {}));
            assertTrue(db.examDao().getPaperSync(paper).isCompleted);
        } finally {
            db.close();
        }
    }

    @Test
    public void backupRoundTripIncludesReviewedWordsAndPreservesConnectionSettings() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        AppDatabase target = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        ThemePreferences preferences = new ThemePreferences(context);
        JsonObject originalAppearance = preferences.exportBackup();
        try {
            VocabularySeedData.seedIfEmpty(source);
            new ReviewRepository(source, local).loadStudyQueue("KAOYAN_1", false, cards ->
                    new ReviewRepository(source, local).submitReview(cards.get(0).progress, Rating.GOOD, 10,
                            saved -> assertNotNull(saved)));
            source.userSettingDao().upsert(new UserSettingEntity("client_token", "source-test-token", 1));
            source.userSettingDao().upsert(new UserSettingEntity("server_url", "https://backup.example/", 1));
            target.userSettingDao().upsert(new UserSettingEntity("client_token", "target-test-token", 1));
            target.userSettingDao().upsert(new UserSettingEntity("server_url", "https://current.example/", 1));
            preferences.setTheme(ThemeType.INK);
            preferences.setFollowSystem(true);
            preferences.setDynamicBackground(false);
            preferences.setAnimations(false);
            preferences.setHaptics(false);
            preferences.setReduceMotion(true);
            preferences.setCardAlpha(78);
            preferences.setGlassStrength(42);
            preferences.setFontScale(125);
            preferences.setLineSpacing(160);
            preferences.setReminder(true, 16, 24);
            JsonObject expectedAppearance = preferences.exportBackup();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            new LearningBackupRepository(source, preferences).write(bytes);
            String backup = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            assertFalse(backup.contains("source-test-token"));
            assertFalse(backup.contains("backup.example"));
            preferences.resetAppearance();
            preferences.setReminder(false, 20, 0);
            LearningBackupRepository loader = new LearningBackupRepository(target, preferences);
            assertTrue(loader.restore(new ByteArrayInputStream(bytes.toByteArray())));
            assertEquals(expectedAppearance, new ThemePreferences(context).exportBackup());
            assertEquals(1, target.reviewLogDao().countTotalSinceSync(0));
            assertEquals("target-test-token", target.userSettingDao().getByKeySync("client_token").value);
            assertEquals("https://current.example/", target.userSettingDao().getByKeySync("server_url").value);

            preferences.setTheme(ThemeType.FOREST);
            JsonObject currentAppearance = preferences.exportBackup();
            JsonObject damaged = JsonParser.parseString(backup).getAsJsonObject();
            damaged.getAsJsonObject("appearance").addProperty("font_scale", 125.5);
            damaged.getAsJsonObject("tables").getAsJsonArray("review_log").asList().clear();
            assertThrows(IllegalArgumentException.class, () -> loader.restore(asInput(damaged)));
            assertEquals(1, target.reviewLogDao().countTotalSinceSync(0));
            assertEquals(currentAppearance, preferences.exportBackup());

            JsonObject invalidTable = JsonParser.parseString(backup).getAsJsonObject();
            invalidTable.getAsJsonObject("tables").add("check_in_record", new JsonObject());
            assertThrows(IllegalArgumentException.class, () -> loader.restore(asInput(invalidTable)));
            assertEquals(currentAppearance, preferences.exportBackup());

            String damagedRows = backup.replaceFirst("\"word_id\"", "\"bad_word_id\"");
            assertThrows(RuntimeException.class,
                    () -> loader.restore(new ByteArrayInputStream(damagedRows.getBytes(StandardCharsets.UTF_8))));
            assertEquals(1, target.reviewLogDao().countTotalSinceSync(0));
            assertEquals(currentAppearance, preferences.exportBackup());

            JsonObject oldBackup = JsonParser.parseString(backup).getAsJsonObject();
            oldBackup.remove("appearance");
            JsonObject oldTables = oldBackup.getAsJsonObject("tables");
            oldTables.remove("check_in_record");
            oldTables.getAsJsonArray("review_log").get(0).getAsJsonObject().remove("voided_at");
            assertFalse(loader.restore(asInput(oldBackup)));
            assertEquals(1, target.reviewLogDao().countTotalSinceSync(0));
            assertEquals(currentAppearance, preferences.exportBackup());
        } finally {
            preferences.prepareRestore(originalAppearance).getAsBoolean();
            source.close();
            target.close();
        }
    }

    private static ByteArrayInputStream asInput(JsonObject backup) {
        return new ByteArrayInputStream(backup.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void bundledLatinOcrRecognizesPrintedWords() throws Exception {
        Bitmap photo = Bitmap.createBitmap(900, 350, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(photo);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(74);
        canvas.drawText("Address the issue.", 30, 115, paint);
        canvas.drawText("Read every day.", 30, 235, paint);
        var recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        try {
            String text = Tasks.await(recognizer.process(InputImage.fromBitmap(photo, 0)), 30, TimeUnit.SECONDS)
                    .getText();
            assertTrue(text, text.contains("Address the issue"));
            assertTrue(text, text.contains("Read every day"));
        } finally {
            recognizer.close();
            photo.recycle();
        }
    }
}

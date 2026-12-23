package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.fsrs.FsrsScheduler.Rating;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.local.entity.PackWordEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.data.repository.ReviewRepository.StudyCard;
import com.myapp.myapplication.data.repository.VocabularyRepository;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class ReviewPersistenceTest {
    private static final String PACK = "KAOYAN_1";
    private final AppExecutors executors = new AppExecutors(Runnable::run, command -> {
        throw new AssertionError("Local study should never schedule a network task");
    }, Runnable::run);

    @Test
    public void roomRetainsTwentyWordsAndBothGenerationsOfRatingsAfterReopen() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String filename = "review-test-" + UUID.randomUUID() + ".db";
        AppDatabase database = open(context, filename);
        try {
            {
                VocabularySeedData.seedIfEmpty(database);
                addTestWords(database, 20);
                ReviewRepository repository = new ReviewRepository(database, executors);
                repository.saveLearningPlan(PACK, 20, 20, "");
                List<StudyCard> cards = load(repository, false);
                assertEquals(20, cards.size());
                for (StudyCard card : cards) {
                    assertTrue(rate(repository, card, Rating.GOOD));
                }
                assertFalse(rate(repository, cards.get(0), Rating.GOOD));
                assertTrue(load(repository, false).isEmpty());
                assertEquals(20, database.reviewLogDao().countTotalSinceSync(0));

                // Make the first scheduled reviews due without changing the device clock.
                database.getOpenHelper().getWritableDatabase().execSQL(
                        "UPDATE user_word_progress SET due_at = 1, last_review_at = last_review_at - 259200000");
            }
            database.close();
            database = open(context, filename);
            {
                ReviewRepository repository = new ReviewRepository(database, executors);
                List<StudyCard> cards = load(repository, true);
                assertEquals(20, cards.size());
                StudyCard first = cards.get(0);
                VocabularyRepository vocabulary = new VocabularyRepository(database, executors);
                vocabulary.toggleWordbook(first.progress.wordId, PACK);
                assertTrue(rate(repository, first, Rating.AGAIN));
                for (StudyCard card : cards.subList(1, cards.size())) {
                    assertTrue(rate(repository, card, Rating.HARD));
                }
                assertTrue(load(repository, true).isEmpty());
                UserWordProgressEntity progress = database.userWordProgressDao()
                        .getProgressSync(first.progress.wordId, PACK);
                assertEquals(UserWordProgressEntity.STATE_RELEARNING, progress.fsrsState);
                assertTrue(progress.isInWordbook);
                assertEquals(2, progress.reps);
                assertEquals(40, database.reviewLogDao().countTotalSinceSync(0));

                database.getOpenHelper().getWritableDatabase().execSQL(
                        "UPDATE user_word_progress SET due_at = 1 WHERE id = ?", new Object[]{progress.id});
                assertEquals(1, load(repository, true).size());
            }
            database.close();
            database = open(context, filename);
            assertEquals(40, database.reviewLogDao().countTotalSinceSync(0));
        } finally {
            database.close();
            context.deleteDatabase(filename);
        }
    }

    @Test
    public void wordbookEntryOutsideThePackIsLearnableAndSeedSharesOneWord() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        try {
            VocabularySeedData.seedIfEmpty(database);
            long addressId = database.wordDao().findWordIdByText("ADDRESS");
            assertEquals(-1L, database.wordDao().insertWord(new WordEntity("address", "", "", "", "B1", 0)));
            assertTrue(database.wordDao().getWordDetailSync(addressId).senses.size() >= 2);
            long personalWord = database.wordDao().insertWord(new WordEntity("constellation", "", "", "", "B2", 0));
            VocabularyRepository vocabulary = new VocabularyRepository(database, executors);
            vocabulary.toggleWordbook(personalWord, PACK);
            ReviewRepository repository = new ReviewRepository(database, executors);
            repository.saveLearningPlan(PACK, 1, 20, "");
            List<StudyCard> cards = load(repository, false);
            assertEquals(1, cards.size());
            assertEquals(personalWord, cards.get(0).progress.wordId);
            assertTrue(rate(repository, cards.get(0), Rating.EASY));
            assertTrue(load(repository, false).isEmpty());
        } finally {
            database.close();
        }
    }

    @Test
    public void importsLargeCsvAndFindsEnglishOrChineseAcrossPages() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        // Room writes are synchronous in this test, with observable results delivered on the main thread.
        try {
            VocabularySeedData.seedIfEmpty(database);
            VocabularyRepository vocabulary = new VocabularyRepository(database, executors);
            StringBuilder csv = new StringBuilder("word,pos,meaning_zh,cefr\n");
            for (int i = 0; i < 10000; i++) {
                String word = "bench" + (char) ('a' + i / 676) + (char) ('a' + i / 26 % 26) + (char) ('a' + i % 26);
                csv.append(word).append(",n.,测试词汇").append(i).append(",B1\n");
            }
            byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
            var imported = first(vocabulary.importWords(PACK, () -> new ByteArrayInputStream(bytes)),
                    result -> result.status != Resource.Status.LOADING);
            assertEquals(Resource.Status.SUCCESS, imported.status);
            assertEquals(Integer.valueOf(10000), imported.data);
            assertEquals(31, search(vocabulary, "bench", 0).size());
            assertEquals(31, search(vocabulary, "bench", 30).size());
            assertEquals(1, search(vocabulary, "测试词汇9999", 0).size());
            long start = android.os.SystemClock.elapsedRealtime();
            List<WordListItem> result = search(vocabulary, "测试词汇9998", 0);
            long elapsed = android.os.SystemClock.elapsedRealtime() - start;
            assertEquals(1, result.size());
            android.util.Log.i("WordFlowAcceptance", "10,000-word search: " + elapsed + " ms");
        } finally {
            database.close();
        }
    }

    @Test
    public void upgradesVersionOneWithoutLosingSettings() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String filename = "migration-test-" + UUID.randomUUID() + ".db";
        try (SQLiteDatabase old = context.openOrCreateDatabase(filename, Context.MODE_PRIVATE, null)) {
            old.execSQL("CREATE TABLE user_settings (setting_key TEXT NOT NULL PRIMARY KEY, " +
                    "setting_value TEXT NOT NULL, updated_at INTEGER NOT NULL)");
            old.execSQL("INSERT INTO user_settings VALUES ('theme_mode', 'light', 1)");
            old.setVersion(1);
        }
        AppDatabase database = Room.databaseBuilder(context, AppDatabase.class, filename)
                .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3,
                        AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6,
                        AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9,
                        AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12,
                        AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14,
                        AppDatabase.MIGRATION_14_15)
                .build();
        try {
            assertEquals("light", database.userSettingDao().getByKeySync("theme_mode").value);
            assertEquals(15, database.getOpenHelper().getReadableDatabase().getVersion());
        } finally {
            database.close();
            context.deleteDatabase(filename);
        }
    }

    @Test
    public void undoRestoresPriorCardAndReleasesDailySlotAfterSyncAcknowledgement() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).build();
        try {
            VocabularySeedData.seedIfEmpty(database);
            ReviewRepository repository = new ReviewRepository(database, executors);
            repository.saveLearningPlan(PACK, 1, 100, "");
            StudyCard card = load(repository, false).get(0);
            AtomicReference<ReviewRepository.ReviewReceipt> receipt = new AtomicReference<>();
            repository.submitReview(card.progress, Rating.GOOD, 100, receipt::set);
            assertNotNull(receipt.get());
            var synced = database.reviewLogDao().getDirtyLogsSync(1).get(0);
            database.reviewLogDao().markSyncedIfUnchanged(synced.id, synced.voidedAt);
            assertTrue(load(repository, false).isEmpty());
            repository.undoReview(receipt.get(), 0, success -> assertTrue(success));
            assertEquals(0, database.reviewLogDao().countTotalSinceSync(0));
            var dirty = database.reviewLogDao().getDirtyLogsSync(1).get(0);
            assertEquals(synced.id, dirty.id);
            assertTrue(dirty.voidedAt > 0);
            assertEquals(card.progress.wordId, load(repository, false).get(0).progress.wordId);
        } finally {
            database.close();
        }
    }

    private List<WordListItem> search(VocabularyRepository repository, String query, int offset) throws Exception {
        return first(repository.searchWords(PACK, query, "n.", "B1", false, false, offset), rows -> true);
    }

    private <T> T first(LiveData<T> data, java.util.function.Predicate<T> ready) throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        AtomicReference<T> result = new AtomicReference<>();
        CountDownLatch delivered = new CountDownLatch(1);
        Observer<T> observer = value -> {
            if (value != null && ready.test(value)) {
                result.set(value);
                delivered.countDown();
            }
        };
        instrumentation.runOnMainSync(() -> data.observeForever(observer));
        try {
            assertTrue(delivered.await(10, TimeUnit.SECONDS));
            return result.get();
        } finally {
            instrumentation.runOnMainSync(() -> data.removeObserver(observer));
        }
    }

    private AppDatabase open(Context context, String filename) {
        return Room.databaseBuilder(context, AppDatabase.class, filename).build();
    }

    private void addTestWords(AppDatabase database, int count) {
        List<PackWordEntity> links = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            long id = database.wordDao().insertWord(new WordEntity("test-word-" + i, "", "", "", "B1", i));
            links.add(new PackWordEntity(PACK, id, 10, "", 1));
        }
        database.vocabularyPackDao().insertPackWords(links);
    }

    private List<StudyCard> load(ReviewRepository repository, boolean reviewOnly) {
        AtomicReference<List<StudyCard>> result = new AtomicReference<>();
        repository.loadStudyQueue(PACK, reviewOnly, result::set);
        assertNotNull(result.get());
        return result.get();
    }

    private boolean rate(ReviewRepository repository, StudyCard card, Rating rating) {
        AtomicBoolean saved = new AtomicBoolean();
        repository.submitReview(card.progress, rating, 100, receipt -> saved.set(receipt != null));
        return saved.get();
    }
}

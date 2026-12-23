package com.myapp.myapplication;

import static org.junit.Assert.*;

import android.os.SystemClock;
import android.widget.TextView;
import androidx.room.Room;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.gson.Gson;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.fsrs.FsrsScheduler;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.ui.ai.MemoryActivity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class MemoryPracticeTest {
    private final android.app.Instrumentation device = InstrumentationRegistry.getInstrumentation();
    private final android.content.Context context = device.getTargetContext();

    @Test public void allLessonsAndIndependentPhraseSchedule() throws Exception {
        MemoryLesson[] cards;
        try (var reader = new InputStreamReader(context.getResources().openRawResource(R.raw.memory_lessons),
                StandardCharsets.UTF_8)) {
            cards = new Gson().fromJson(reader,MemoryLesson[].class);
        }
        assertTrue(cards.length >= 18);
        for (var item : cards) assertTrue(item.phrase,item.validFor(item.target));
        var db = Room.inMemoryDatabaseBuilder(context,AppDatabase.class).build();
        try {
            VocabularySeedData.seedIfEmpty(db);
            var direct = new AppExecutors(Runnable::run,Runnable::run,Runnable::run);
            var ai = new AIRepository(db,direct,null);
            var reviews = new ReviewRepository(db,direct);
            var card = cards[0];
            String pack = "KAOYAN_1";
            Long base = db.wordDao().findWordIdByText(card.target);
            assertNotNull(base);
            ai.keepPhrase(card,pack,result -> assertEquals(pack,result));
            long id = db.wordDao().findWordIdByText(card.phrase);
            assertNotEquals(base.longValue(),id);
            assertEquals(2,db.wordDao().getWordDetailSync(id).examples.size());
            reviews.loadStudyQueue(pack,false,queue -> {
                assertEquals(id,queue.get(0).progress.wordId);
                reviews.submitReview(queue.get(0).progress,FsrsScheduler.Rating.GOOD,1200,receipt -> assertNotNull(receipt));
            });
            var before = db.userWordProgressDao().getProgressSync(id,pack);
            assertEquals(1,before.reps);
            ai.keepPhrase(card,pack,result -> assertEquals(pack,result));
            var after = db.userWordProgressDao().getProgressSync(id,pack);
            assertEquals(before.dueAt,after.dueAt);
            assertEquals(1,after.reps);
            assertNull(db.userWordProgressDao().getProgressSync(base,pack));
        } finally { db.close(); }
    }

    private void shot(String name) throws Exception {
        device.waitForIdleSync();
        SystemClock.sleep(450);
        var bitmap = device.getUiAutomation().takeScreenshot();
        try (var file = context.openFileOutput("memory-"+name+".png",0)) {
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file));
        } finally { bitmap.recycle(); }
    }

    @Test public void readRecallTransferAndKeep() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("memoryUi")));
        org.junit.Assume.assumeFalse(context.getSystemService(android.os.UserManager.class).isSystemUser());
        try (var screen = ActivityScenario.<MemoryActivity>launch(MemoryActivity.open(context,"mitigate","KAOYAN_1"))) {
            shot("read");
            screen.onActivity(a -> a.findViewById(R.id.next).performClick());
            screen.onActivity(a -> {
                assertFalse(((TextView)a.findViewById(R.id.line)).getText().toString().contains("mitigate"));
                ((TextView)a.findViewById(R.id.answer)).setText("mitigate");
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                ((TextView)a.findViewById(R.id.answer)).setText("mitigate risk");
                a.findViewById(R.id.next).performClick();
                assertTrue(((TextView)a.findViewById(R.id.feedback)).getText().toString().contains("3"));
            });
            screen.recreate();
            shot("transfer");
            screen.onActivity(a -> {
                ((TextView)a.findViewById(R.id.answer)).setText("Mitigate the risk.");
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(((TextView)a.findViewById(R.id.title)).getText().toString().contains("1 / 2"));
                a.findViewById(R.id.keep).performClick();
            });
            var saved = new java.util.concurrent.CountDownLatch(1);
            ((WordFlowApp)context.getApplicationContext()).getAppExecutors().diskIO().execute(saved::countDown);
            assertTrue(saved.await(30,java.util.concurrent.TimeUnit.SECONDS));
            shot("result");
            var db = ((WordFlowApp)context.getApplicationContext()).getDatabase();
            Long id = db.wordDao().findWordIdByText("mitigate the risk");
            assertNotNull(id);
            assertTrue(db.userWordProgressDao().getProgressSync(id,"KAOYAN_1").isInWordbook);
        }
    }
}

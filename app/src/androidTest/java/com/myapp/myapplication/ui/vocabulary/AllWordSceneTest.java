package com.myapp.myapplication.ui.vocabulary;

import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.ui.ai.MemoryActivity;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

public class AllWordSceneTest {
    private final android.app.Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private WordFlowApp app() {
        var app=(WordFlowApp)ins.getTargetContext().getApplicationContext();
        org.junit.Assume.assumeTrue("lexqa isolated build only",
                "com.myapp.myapplication.lexqa".equals(app.getPackageName()));
        assertFalse(app.getSystemService(android.os.UserManager.class).isSystemUser());
        return app;
    }

    private static String text(android.app.Activity activity,int id) {
        return ((TextView)activity.findViewById(id)).getText().toString();
    }

    private static void waitFor(ActivityScenario<MemoryActivity> page, String label) {
        var seen=new AtomicBoolean();
        for(int i=0;i<120&&!seen.get();i++){
            page.onActivity(a->seen.set(text(a,R.id.phase).contains(label)));
            if(!seen.get())android.os.SystemClock.sleep(100);
        }
        if (!seen.get()) page.onActivity(a -> fail(label+" / "+text(a,R.id.phase)+" / "+text(a,R.id.status)));
    }

    @Test public void actualRoomVocabularyEntersRecallAndDictationWithoutLogin() throws Exception {
        var app=app();
        assertFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
        var ready=new CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(ready::countDown);
        assertTrue(ready.await(90,TimeUnit.SECONDS));
        var db=app.getDatabase();
        String word="accountant";
        Long id=db.wordDao().findWordIdByText(word);
        assertNotNull(id);
        assertNull(db.userWordProgressDao().getProgressSync(id,"IELTS"));
        try(var page=ActivityScenario.<MemoryActivity>launch(MemoryActivity.open(app,word,"IELTS"))){
            waitFor(page,"离线词义练习");
            page.onActivity(a->{
                assertEquals(word,text(a,R.id.line));
                assertTrue(text(a,R.id.translation).contains("会计"));
                assertEquals(View.GONE,a.findViewById(R.id.keep).getVisibility());
                a.findViewById(R.id.next).performClick();
                assertEquals("______",text(a,R.id.line));
                assertEquals(View.GONE,a.findViewById(R.id.audio).getVisibility());
            });
            page.recreate();
            page.onActivity(a->{
                assertEquals("______",text(a,R.id.line));
                ((TextView)a.findViewById(R.id.answer)).setText(word);
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.phase).contains("听写"));
                assertEquals(View.VISIBLE,a.findViewById(R.id.audio).getVisibility());
                assertEquals("______",text(a,R.id.line));
                ((TextView)a.findViewById(R.id.answer)).setText(word);
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.title).contains("2 / 2"));
            });
        }
        assertNull(db.userWordProgressDao().getProgressSync(id,"IELTS"));
    }

    @Test public void newOriginalSceneKeepsRealContextsAndUnknownWordIsNotFaked(){
        var app=app();
        try(var page=ActivityScenario.<MemoryActivity>launch(MemoryActivity.open(app,"transport","CET4"))){
            waitFor(page,"本地原创");
            page.onActivity(a->{
                assertTrue(text(a,R.id.line).contains("public transport"));
                assertTrue(text(a,R.id.translation).contains("学校"));
                a.findViewById(R.id.next).performClick();
                ((TextView)a.findViewById(R.id.answer)).setText("transport");
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.translation).contains("酒店"));
                assertTrue(text(a,R.id.line).contains("______"));
            });
        }
        try(var page=ActivityScenario.<MemoryActivity>launch(MemoryActivity.open(app,"wordflowzzqneverfound","CET4"))){
            var missing=new AtomicBoolean();
            for(int i=0;i<120&&!missing.get();i++){
                page.onActivity(a->missing.set(text(a,R.id.status).contains("没有可用释义")));
                if(!missing.get())android.os.SystemClock.sleep(100);
            }
            assertTrue(missing.get());
            page.onActivity(a->assertEquals(View.GONE,a.findViewById(R.id.panel).getVisibility()));
        }
    }
}

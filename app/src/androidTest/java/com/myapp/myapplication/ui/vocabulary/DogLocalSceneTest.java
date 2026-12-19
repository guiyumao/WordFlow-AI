package com.myapp.myapplication.ui.vocabulary;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.ui.ai.MemoryActivity;
import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;
import static org.junit.Assume.*;

public class DogLocalSceneTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private String text(android.app.Activity a,int id) {
        return ((TextView)a.findViewById(id)).getText().toString();
    }
    private void screenshot(WordFlowApp app, String name) throws Exception {
        ins.waitForIdleSync(); SystemClock.sleep(240);
        var shot=ins.getUiAutomation().takeScreenshot();
        assertNotNull(shot);
        try(var out=new java.io.FileOutputStream(new java.io.File(app.getFilesDir(),name+".png"))){
            assertTrue(shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        }finally{shot.recycle();}
    }
    @Test public void entersFromDogDetailAndCompletesLocalTransferWithoutLogin() throws Exception {
        var app=(WordFlowApp)ins.getTargetContext().getApplicationContext();
        assumeFalse(app.getSystemService(android.os.UserManager.class).isSystemUser());
        assumeFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
        CountDownLatch ready=new CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(ready::countDown);
        assertTrue(ready.await(90,TimeUnit.SECONDS));
        var db=app.getDatabase();
        Long dogId=db.wordDao().findWordIdByText("dog");
        assertNotNull(dogId);
        var monitor=ins.addMonitor(MemoryActivity.class.getName(),null,false);
        MemoryActivity page=null;
        try(ActivityScenario<WordDetailActivity> detail=ActivityScenario.launch(WordDetailActivity.newIntent(app,dogId,"DAILY"))){
            for(int i=0;i<80;i++){
                java.util.concurrent.atomic.AtomicBoolean opened=new java.util.concurrent.atomic.AtomicBoolean();
                detail.onActivity(a->{if("dog".equals(text(a,R.id.tv_word))) opened.set(a.findViewById(R.id.memory).performClick());});
                if(opened.get())break;
                SystemClock.sleep(100);
            }
            page=(MemoryActivity)ins.waitForMonitorWithTimeout(monitor,8000);
            assertNotNull("dog detail must open scene memory",page);
            MemoryActivity a=page;
            boolean artReady=false;
            for(int i=0;i<80;i++){
                java.util.concurrent.atomic.AtomicBoolean shown=new java.util.concurrent.atomic.AtomicBoolean();
                ins.runOnMainSync(()->{var v=(ImageView)a.findViewById(R.id.illustration);shown.set(v.getVisibility()==View.VISIBLE&&v.getDrawable()!=null);});
                if(shown.get()){artReady=true;break;}
                SystemClock.sleep(100);
            }
            assertTrue("morning illustration",artReady);
            ins.runOnMainSync(()->{
                assertTrue(text(a,R.id.phase).contains("本地原创"));
                assertTrue(text(a,R.id.line).contains("walk the dog"));
                assertTrue(text(a,R.id.translation).contains("早饭"));
            });
            screenshot(app,"dog-local-read");
            ins.runOnMainSync(()->{
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.line).contains("______"));
                assertFalse(text(a,R.id.line).contains("walk the dog"));
                ((TextView)a.findViewById(R.id.answer)).setText("dog");
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.line).contains("by the pond"));
                assertFalse(text(a,R.id.line).contains("walk the dog"));
                assertTrue(text(a,R.id.translation).contains("池塘"));
                assertNotNull(((ImageView)a.findViewById(R.id.illustration)).getDrawable());
            });
            screenshot(app,"dog-local-transfer");
            ins.runOnMainSync(()->{
                ((TextView)a.findViewById(R.id.answer)).setText("walk the dog");
                a.findViewById(R.id.next).performClick();
                a.findViewById(R.id.next).performClick();
                assertTrue(text(a,R.id.title).contains("2 / 2"));
                a.findViewById(R.id.keep).performClick();
            });
            CountDownLatch saved=new CountDownLatch(1);
            app.getAppExecutors().diskIO().execute(saved::countDown);
            assertTrue(saved.await(12,TimeUnit.SECONDS));
            Long phrase=db.wordDao().findWordIdByText("walk the dog");
            assertNotNull(phrase);
            assertNotEquals(dogId,phrase);
            assertTrue(db.userWordProgressDao().getProgressSync(phrase,"DAILY").isInWordbook);
            screenshot(app,"dog-local-done");
        }finally{
            ins.removeMonitor(monitor);
            if(page!=null){MemoryActivity a=page;ins.runOnMainSync(a::finish);}
        }
    }
}


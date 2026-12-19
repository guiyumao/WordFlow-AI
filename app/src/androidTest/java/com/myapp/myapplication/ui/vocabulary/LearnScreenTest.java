package com.myapp.myapplication.ui.vocabulary;

import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.myapp.myapplication.*;
import com.myapp.myapplication.core.learn.LearnLoop;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.*;

/** Deliberately advances one CET4 group. Only run in the dedicated disposable guest profile. */
public class LearnScreenTest {
    private final android.app.Instrumentation device=InstrumentationRegistry.getInstrumentation();
    private final WordFlowApp app=(WordFlowApp)device.getTargetContext().getApplicationContext();
    private final Set<String> seen=new HashSet<>();

    private void capture(String name) throws Exception {
        if(!seen.add(name))return;
        device.waitForIdleSync();
        SystemClock.sleep(450);
        var bitmap=device.getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        try(var stream=new FileOutputStream(new File(app.getFilesDir(),"learn-"+name+".png"))){
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream));
        } finally { bitmap.recycle(); }
    }

    private LearnLoop waitFor(ActivityScenario<LearnActivity> screen,int after){
        AtomicReference<LearnLoop> snapshot=new AtomicReference<>();
        for(int i=0;i<160;i++){
            screen.onActivity(a->{
                var vm=new ViewModelProvider(a).get(LearnModel.class);
                assertFalse(Boolean.TRUE.equals(vm.error.getValue()));
                snapshot.set(vm.state.getValue());
            });
            if(snapshot.get()!=null && snapshot.get().revision>after) return snapshot.get();
            SystemClock.sleep(75);
        }
        throw new AssertionError("No transition after "+after);
    }

    @Test public void dueSense() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("learnUi")));
        assumeFalse(app.getSystemService(UserManager.class).isSystemUser());
        assumeFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
        try(ActivityScenario<WordStudyActivity> screen=ActivityScenario.launch(WordStudyActivity.newIntent(app,"CET4",true))){
            var card=new AtomicReference<com.myapp.myapplication.data.repository.ReviewRepository.StudyCard>();
            for(int i=0;i<100 && card.get()==null;i++){
                screen.onActivity(a->card.set(new ViewModelProvider(a).get(WordStudyViewModel.class).getCurrentCard()));
                SystemClock.sleep(100);
            }
            assertNotNull(card.get());
            assertEquals("address",card.get().detail.word.word);
            assertNotNull(card.get().sense);
            capture("due");
            screen.onActivity(a->a.findViewById(R.id.btn_show_answer).performClick());
            java.util.concurrent.atomic.AtomicBoolean revealed=new java.util.concurrent.atomic.AtomicBoolean();
            for(int i=0;i<120 && !revealed.get();i++){
                SystemClock.sleep(100);
                screen.onActivity(a->revealed.set(a.findViewById(R.id.layout_card_back).isShown()
                    && a.findViewById(R.id.btn_rate_good).isShown()
                    && a.findViewById(R.id.btn_show_answer).isEnabled()
                    && Math.abs(a.findViewById(R.id.card_flash).getRotationY())<0.1));
            }
            assertTrue("Answer and ratings must be visible after the flip",revealed.get());
            capture("due-answer");
            screen.onActivity(a->assertTrue(((TextView)a.findViewById(R.id.tv_card_senses)).getText().toString().contains(card.get().sense.meaning)));
        }
    }
    @Test public void fullGroup() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("learnUi")));
        assumeFalse(app.getSystemService(UserManager.class).isSystemUser());
        assumeFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
        var db=app.getDatabase();
        int initial=db.reviewLogDao().countTotalSinceSync(0);
        String pack=InstrumentationRegistry.getArguments().getString("learnPack","CET4");
        var intent=WordStudyActivity.newIntent(app,pack,false);
        String group;
        try(ActivityScenario<LearnActivity> screen=ActivityScenario.launch(intent)){
            var loop=waitFor(screen,-1);
            assertEquals(LearnLoop.Stage.CHOICE,loop.current().stage);
            capture("choice");
            group=loop.id;
            screen.onActivity(a->{
                LinearLayout body=a.findViewById(R.id.body);
                assertEquals(7,body.getChildCount());
                ((LinearLayout)a.findViewById(R.id.actions)).getChildAt(0).performClick();
            });
            assertEquals(LearnLoop.Result.WRONG,waitFor(screen,loop.revision).feedback);
            capture("feedback");
        }
        try(ActivityScenario<LearnActivity> screen=ActivityScenario.launch(intent)){
            var loop=waitFor(screen,-1);
            assertEquals(group,loop.id);
            assertEquals(LearnLoop.Result.WRONG,loop.feedback);
            while(loop.current()!=null){
                assertTrue(loop.revision<240);
                var c=loop.current();
                boolean feedback=loop.feedback!=null, confirming=loop.confirming;
                if(!feedback && !confirming) capture(c.stage.name().toLowerCase(Locale.ROOT));
                screen.onActivity(a->{
                    LinearLayout body=a.findViewById(R.id.body),actions=a.findViewById(R.id.actions);
                    if(feedback){actions.getChildAt(0).performClick();return;}
                    if(c.typing()){
                        for(int i=0;i<body.getChildCount();i++)
                            if(body.getChildAt(i) instanceof EditText field) field.setText(c.answer());
                    }else if(c.senseTask()||c.stage==LearnLoop.Stage.CHOICE){
                        for(int i=0;i<body.getChildCount();i++){
                            if(body.getChildAt(i) instanceof TextView t && t.getText().toString().endsWith("     "+c.target())){
                                assertTrue(t.performClick());return;
                            }
                        }
                        fail("Missing correct option");
                    }
                    assertTrue(actions.getChildAt(1).performClick());
                });
                loop=waitFor(screen,loop.revision);
            }
            capture("report");
            assertEquals(loop.cards.size(),loop.completed());
            assertEquals(initial+loop.completed(),db.reviewLogDao().countTotalSinceSync(0));
            assertTrue(seen.containsAll(Arrays.asList("sense","phrase","spell","recall","context")));
        }
    }
}

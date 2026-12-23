package com.myapp.myapplication;

import static org.junit.Assert.*;
import static org.junit.Assume.*;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.os.UserManager;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.myapp.myapplication.core.theme.*;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.ui.checkin.CheckInCalendarActivity;
import com.myapp.myapplication.ui.vocabulary.WordStudyActivity;
import org.junit.Before;
import org.junit.Test;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit opt-in. Never write a check-in or rating in the phone owner's profile. */
public class FocusHomeTest {
    private final Instrumentation device=InstrumentationRegistry.getInstrumentation();
    private final WordFlowApp app=(WordFlowApp)device.getTargetContext().getApplicationContext();

    private void isolated(){
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("focusUi")));
        assumeFalse(app.getSystemService(UserManager.class).isSystemUser());
        assumeFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
    }

    @Before public void enableFocusMode() throws Exception {
        isolated();
        app.getSharedPreferences("home_" + com.myapp.myapplication.core.session.AccountScope.activeDatabaseName(app),0)
                .edit().putBoolean("motion",false).putBoolean("guided",true).putBoolean("focusLayout",true).commit();
        var ready=new java.util.concurrent.FutureTask<Void>(() -> {
            var db=app.getDatabase();
            var plan=db.learningPlanDao().getPlanSync();
            String pack=plan==null?"KAOYAN_1":plan.activePackId;
            long now=System.currentTimeMillis();
            long id=db.wordDao().findWordIdByText("address");
            db.userWordProgressDao().upsert(new com.myapp.myapplication.data.local.entity.UserWordProgressEntity(
                    "focus-due",id,pack,true,false,2,com.myapp.myapplication.data.local.entity.UserWordProgressEntity.STATE_REVIEW,5,1,1,0,now-86400000,now-1000,0,now));
            return null;
        });
        app.getAppExecutors().diskIO().execute(ready);
        ready.get(60,java.util.concurrent.TimeUnit.SECONDS);
    }

    private void capture(String name) throws Exception {
        device.waitForIdleSync();
        SystemClock.sleep(650);
        Bitmap b=device.getUiAutomation().takeScreenshot();
        assertNotNull(b);
        try(var stream=new FileOutputStream(new java.io.File(app.getFilesDir(),"focus-"+name+".png"))){
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream));
        }finally{b.recycle();}
    }

    private void ready(ActivityScenario<MainActivity> s){
        AtomicBoolean ok=new AtomicBoolean();
        for(int i=0;i<100;i++){
            s.onActivity(a -> ok.set(a.findViewById(R.id.focusCheck).isEnabled()
                && ((TextView)a.findViewById(R.id.learnCount)).length()>0
                && a.findViewById(R.id.learn).getWidth()>0));
            if(ok.get())return;
            SystemClock.sleep(100);
        }
        fail("check-in and queues did not load");
    }

    private void bounds(ActivityScenario<MainActivity> s){
        ready(s);
        s.onActivity(a->{
            View tile=a.findViewById(R.id.focusCheck), left=a.findViewById(R.id.learn),
                 right=a.findViewById(R.id.review), layout=a.findViewById(R.id.immersiveScroll);
            assertEquals(tile.getWidth(),tile.getHeight());
            assertEquals(layout.getWidth()/2,tile.getLeft()+tile.getWidth()/2,2);
            assertTrue(tile.getBottom()<left.getTop());
            assertEquals(left.getWidth(),right.getWidth(),2);
            assertEquals(left.getTop(),right.getTop());
            assertTrue(left.getRight()<right.getLeft());
            assertTrue(left.getBottom()<=layout.getHeight()-layout.getPaddingBottom());
            for(View v:new View[]{tile,left,right,a.findViewById(R.id.avatar),a.findViewById(R.id.chooseScene)}){
                Rect rect=new Rect();
                assertTrue(v.getGlobalVisibleRect(rect));
                assertEquals(v.getHeight(),rect.height(),2);
            }
            assertEquals(DayKeys.today().format(java.time.format.DateTimeFormatter.ofPattern("MM/dd EEE'.'",java.util.Locale.US)),
                ((TextView)a.findViewById(R.id.checkDate)).getText().toString());
        });
    }

    @Test public void responsive() throws Exception {
        try(var s=ActivityScenario.launch(MainActivity.class)){
            bounds(s);capture("responsive");
        }
    }

    @Test public void themes() throws Exception {
        ThemePreferences prefs=ThemeManager.preferences(app);
        ThemeType old=prefs.theme(); boolean follow=prefs.followSystem();
        try{
            prefs.setFollowSystem(false);
            for(ThemeType type:ThemeType.values()){
                prefs.setTheme(type);
                device.runOnMainSync(()->ThemeManager.install(app));
                try(var s=ActivityScenario.launch(MainActivity.class)){
                    bounds(s);
                    s.onActivity(a->assertEquals(type,ThemeManager.currentType(a)));
                    capture(type.id);
                }
            }
        }finally{
            prefs.setTheme(old);prefs.setFollowSystem(follow);
            device.runOnMainSync(()->ThemeManager.install(app));
        }
    }

    private android.app.Activity launchFrom(ActivityScenario<MainActivity> s,int id,Class<?> target){
        var monitor=device.addMonitor(target.getName(),null,false);
        s.onActivity(a->a.findViewById(id).performClick());
        var activity=device.waitForMonitorWithTimeout(monitor,7000);
        device.removeMonitor(monitor);
        assertNotNull(target.getSimpleName(),activity);
        device.waitForIdleSync();
        return activity;
    }

    @Test public void flow() throws Exception {
        try(var s=ActivityScenario.launch(MainActivity.class)){
            bounds(s);
            capture("unchecked");
            s.onActivity(a->a.findViewById(R.id.focusCheck).performClick());
            SystemClock.sleep(900);
            capture("checked");
            s.recreate();ready(s);
            s.onActivity(a->assertEquals("已签到",((TextView)a.findViewById(R.id.checkLabel)).getText().toString()));
            var calendar=launchFrom(s,R.id.focusCheck,CheckInCalendarActivity.class);
            capture("calendar");
            device.runOnMainSync(calendar::finish);SystemClock.sleep(600);
            ready(s);
            var learn=launchFrom(s,R.id.learn,com.myapp.myapplication.ui.vocabulary.LearnActivity.class);
            capture("learn");
            device.runOnMainSync(()->((android.view.ViewGroup)learn.findViewById(R.id.actions)).getChildAt(0).performClick());
            capture("answer");
            device.runOnMainSync(()->((android.view.ViewGroup)learn.findViewById(R.id.actions)).getChildAt(0).performClick());
            SystemClock.sleep(1200);
            device.runOnMainSync(learn::finish);
        }
    }

    @Test public void due() throws Exception {
        try(var s=ActivityScenario.launch(MainActivity.class)){
            ready(s);
            capture("due-home");
            var review=launchFrom(s,R.id.review,WordStudyActivity.class);
            assertTrue(review.getIntent().getBooleanExtra(WordStudyActivity.EXTRA_REVIEW_ONLY,false));
            capture("review");
            device.runOnMainSync(review::finish);
        }
    }
}

package com.myapp.myapplication.data.repository;

import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.core.app.ActivityScenario;
import com.myapp.myapplication.*;
import com.myapp.myapplication.data.local.db.*;
import com.myapp.myapplication.ui.vocabulary.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.*;

public class LexiconTest {
    private final android.app.Instrumentation device=InstrumentationRegistry.getInstrumentation();
    private final WordFlowApp app=(WordFlowApp)device.getTargetContext().getApplicationContext();
    private static int number(AppDatabase db,String sql){
        try(var c=db.getOpenHelper().getReadableDatabase().query(sql)){
            assertTrue(c.moveToFirst());return c.getInt(0);
        }
    }
    @Test public void cleanInstallAndReplay(){
        var db=Room.inMemoryDatabaseBuilder(app,AppDatabase.class).build();
        try{
            VocabularySeedData.seedIfEmpty(db);
            LearnSeed.install(db);
            long id=db.wordDao().findWordIdByText("address");
            var p=new com.myapp.myapplication.data.local.entity.UserWordProgressEntity("prior",id,"CET4",true,true,3,2,4,9,8,1,123,456,0,100);
            db.userWordProgressDao().upsert(p);
            long started=android.os.SystemClock.elapsedRealtime();
            BundledLexicon.install(app,db);
            android.util.Log.i("LexiconTest","Import ms "+(android.os.SystemClock.elapsedRealtime()-started));
            BundledLexicon.install(app,db);
            assertEquals(8231,number(db,"SELECT COUNT(*) FROM word"));
            assertEquals(0,number(db,"SELECT COUNT(*) FROM word w WHERE NOT EXISTS (SELECT 1 FROM word_sense s WHERE s.word_id=w.id AND length(trim(meaning_zh))>0)"));
            assertEquals(0,number(db,"SELECT COUNT(*) FROM pragma_foreign_key_check"));
            assertEquals(4500,db.vocabularyPackDao().countWordsInPackSync("CET4"));
            assertEquals(3500,db.vocabularyPackDao().countWordsInPackSync("DAILY"));
            for(String book:new String[]{"CET6","KAOYAN_1","KAOYAN_2","IELTS"})
                assertEquals(book,6000,db.vocabularyPackDao().countWordsInPackSync(book));
            assertEquals(6000,db.userWordProgressDao().countNewCandidatesSync("IELTS"));
            assertEquals(10,db.wordDao().drillWords("IELTS",0,10).size());
            assertEquals("address",db.wordDao().drillWords("CET4",1,5).get(0).word);
            String key="dictation.miss.IELTS.academic";
            db.userSettingDao().upsert(new com.myapp.myapplication.data.local.entity.UserSettingEntity(key,"1",1));
            assertEquals("academic",db.wordDao().drillWords("IELTS",2,5).get(0).word);
            assertTrue(db.wordDao().drillWords("CET4",2,5).isEmpty());
            db.userSettingDao().clearDrillMistake(key);
            assertTrue(db.wordDao().drillWords("IELTS",2,5).isEmpty());
            assertEquals(4499,db.userWordProgressDao().countNewCandidatesSync("CET4"));
            assertEquals(id,db.wordDao().findWordIdByText("ADDRESS").longValue());
            assertEquals(8,db.userWordProgressDao().getProgressSync(id,"CET4").reps);
            assertTrue(db.userWordProgressDao().getProgressSync(id,"CET4").isFavorite);
            assertEquals(2,db.wordDao().getWordDetailSync(id).examples.size());
            assertNotNull(db.wordDao().findWordIdByText("accommodation"));
            assertEquals(0,number(db,"SELECT count(*) FROM vocabulary_pack p WHERE total_words!=(SELECT count(*) FROM pack_word WHERE pack_id=p.id)"));
        }finally{db.close();}
    }
    private void shot(String key)throws Exception{
        device.waitForIdleSync();
        android.os.SystemClock.sleep(900);
        var image=device.getUiAutomation().takeScreenshot();
        try(var out=new java.io.FileOutputStream(new java.io.File(app.getFilesDir(),"lex-"+key+".png"))){
            assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        }finally{image.recycle();}
    }
    private static android.widget.TextView find(android.view.View v,String label){
        if(v instanceof android.widget.TextView text && (!label.isEmpty() || v instanceof android.widget.EditText) && label.equals(text.getText().toString()))return text;
        if(v instanceof android.view.ViewGroup group){
            for(int i=0;i<group.getChildCount();i++){
                var result=find(group.getChildAt(i),label);
                if(result!=null)return result;
            }
        }
        return null;
    }
    private static void tap(android.app.Activity activity,String label){
        var view=find(activity.getWindow().getDecorView(),label);
        assertNotNull(label,view);
        view.performClick();
    }
    private void waitForInput(ActivityScenario<DictationActivity> screen)throws Exception{
        var done=new java.util.concurrent.atomic.AtomicBoolean();
        for(int i=0;i<120&&!done.get();i++){
            android.os.SystemClock.sleep(100);
            screen.onActivity(a->done.set(find(a.getWindow().getDecorView(),"检查拼写")!=null));
        }
        assertTrue(done.get());
    }
    private static android.view.View imageChoice(android.view.View view,int frame){
        if(view instanceof MotionSceneView scene && scene.frame()==frame)return view;
        if(view instanceof android.widget.ImageView && Integer.valueOf(frame).equals(view.getTag()))return view;
        if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var found=imageChoice(group.getChildAt(i),frame);
            if(found!=null)return found;
        }
        return null;
    }
    @Test public void insightsFlow()throws Exception{
        assumeTrue("com.myapp.myapplication.lexqa".equals(app.getPackageName()));
        var db=app.getDatabase();
        var barrier=new java.util.concurrent.CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(barrier::countDown);
        assertTrue(barrier.await(60,java.util.concurrent.TimeUnit.SECONDS));
        var dao=db.userWordProgressDao();
        long now=System.currentTimeMillis();
        var ids=new java.util.ArrayList<Long>();
        try{
            for(long id:dao.getNewWordIdsForPackSync("IELTS",65)){
                if(dao.getProgressSync(id,"IELTS")!=null)continue;
                int n=ids.size();
                dao.upsert(new com.myapp.myapplication.data.local.entity.UserWordProgressEntity("qa-insight-"+id,id,"IELTS",false,false,2,2,5,1+n%11,3,n%3,now-86400000L*(n%20),now+100000,0,now));
                ids.add(id);
            }
            assertTrue(ids.size()>30);
            var data=db.wordDao().memoryRows("IELTS");
            assertTrue(data.get(0).misses>=2);
            var intent=new android.content.Intent(app,InsightActivity.class).putExtra("pack","IELTS");
            try(ActivityScenario<InsightActivity> screen=ActivityScenario.launch(intent)){
                shot("memory");
                screen.onActivity(a->tap(a,"真题考频"));
                screen.onActivity(a->{
                    var root=a.getWindow().getDecorView();
                    ((android.widget.EditText)find(root,data.get(0).word)).setText("research");
                    tap(a,"查询原词及来源");
                    assertNotNull(find(root,"四级   2 次  /  1 篇"));
                    assertNotNull(find(root,"六级   5 次  /  3 篇"));
                });
                shot("frequency");
                screen.onActivity(a->{tap(a,"记忆分析");tap(a,"用高频错词生成专属阅读");});
                shot("words");
                var root=device.getUiAutomation().getRootInActiveWindow();
                var options=root.findAccessibilityNodeInfosByText("离线练习");
                assertFalse(options.isEmpty());
                assertTrue(options.get(0).performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));
                shot("offline");
                assertFalse(device.getUiAutomation().getRootInActiveWindow().findAccessibilityNodeInfosByText("The Missing Cards").isEmpty());
            }
        }finally{
            for(long id:ids)db.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM user_word_progress WHERE id=?",new Object[]{"qa-insight-"+id});
        }
    }
    @Test public void questRecommendations(){
        var db=Room.inMemoryDatabaseBuilder(app,AppDatabase.class).build();
        try{
            VocabularySeedData.seedIfEmpty(db);
            db.learningPlanDao().upsert(new com.myapp.myapplication.data.local.entity.LearningPlanEntity("CET4",10,20,"",1));
            var settings=db.userSettingDao();
            settings.upsert(new com.myapp.myapplication.data.local.entity.UserSettingEntity("dictation.miss.IELTS.address","1",1));
            var store=new com.myapp.myapplication.data.repository.QuestStore(db);
            assertEquals(0,store.misses);
            settings.upsert(new com.myapp.myapplication.data.local.entity.UserSettingEntity("dictation.miss.CET4.address","1",1));
            store=new com.myapp.myapplication.data.repository.QuestStore(db);
            assertTrue(store.reason().contains("听写"));
            store.quest.start(0,3);
            store.quest.choose(1);
            settings.upsert(store.snapshot());
            store=new com.myapp.myapplication.data.repository.QuestStore(db);
            assertEquals(1,store.quest.picked);
            assertTrue(store.reason().contains("还剩"));
            long id=db.wordDao().findWordIdByText("address");
            db.userWordProgressDao().upsert(new com.myapp.myapplication.data.local.entity.UserWordProgressEntity("test",id,"CET4",true,true,3,2,4,9,8,1,123,456,0,100));
            store=new com.myapp.myapplication.data.repository.QuestStore(db);
            assertEquals(1,store.due);
            assertTrue(store.reason().contains("到期"));
            assertEquals(456,db.userWordProgressDao().getProgressSync(id,"CET4").dueAt);
        }finally{db.close();}
    }
    @Test public void questFlow()throws Exception{
        assumeTrue("com.myapp.myapplication.lexqa".equals(app.getPackageName()));
        var db=app.getDatabase();
        var barrier=new java.util.concurrent.CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(barrier::countDown);
        assertTrue(barrier.await(60,java.util.concurrent.TimeUnit.SECONDS));
        String key=com.myapp.myapplication.data.repository.QuestStore.KEY;
        var dao=db.userSettingDao();
        var old=dao.getByKeySync(key);
        var fresh=new com.myapp.myapplication.core.learn.PictureQuest();
        var gson=new com.google.gson.Gson();
        dao.upsert(new com.myapp.myapplication.data.local.entity.UserSettingEntity(key,gson.toJson(fresh),1));
        var lessons=com.myapp.myapplication.core.learn.LearnContent.library(app);
        int formal=db.studyEventDao().countFormalSync();
        try{
            for(int n=0;n<31;n++){
                assertTrue(lessons[n].validFor(lessons[n].target));
                assertEquals(2*n,com.myapp.myapplication.core.ai.LessonArt.frame(lessons[n],false));
                assertEquals(2*n+1,com.myapp.myapplication.core.ai.LessonArt.frame(lessons[n],true));
            }
            try(var home=ActivityScenario.launch(MainActivity.class)){
                shot("quest-home");
                var monitor=device.addMonitor(QuestActivity.class.getName(),null,false);
                home.onActivity(a->{
                    var gate=a.findViewById(R.id.questGate);
                    assertTrue(gate.isShown());
                    assertTrue(gate.getBottom()<=a.findViewById(R.id.focusCheck).getTop());
                    gate.performClick();
                });
                var page=device.waitForMonitorWithTimeout(monitor,15000);
                device.removeMonitor(monitor);
                assertNotNull(page);
                for(int i=0;i<100;i++){
                    var ready=new java.util.concurrent.atomic.AtomicBoolean();
                    device.runOnMainSync(()->ready.set(find(page.getWindow().getDecorView(),"01   校园初遇")!=null));
                    if(ready.get())break;
                    android.os.SystemClock.sleep(100);
                }
                shot("quest-map");
                device.runOnMainSync(()->{
                    var name=find(page.getWindow().getDecorView(),"01   校园初遇");
                    ((android.view.View)name.getParent().getParent()).performClick();
                });
                shot("quest-images");
                int[] frames={0,2,22,34,1,3,23,35,0};
                for(int i=0;i<frames.length;i++){
                    int frame=frames[i],n=i;
                    if(i==4)shot("quest-gap");
                    device.runOnMainSync(()->{
                        if(frame%2==0){
                            var choice=imageChoice(page.getWindow().getDecorView(),n==0?2:frame);
                            assertNotNull(choice);
                            if(n==0 && choice instanceof android.widget.ImageView image)assertNotNull(image.getDrawable());
                            choice.performClick();
                        }else tap(page,lessons[frame/2].phrase);
                    });
                    if(i==0)shot("quest-feedback");
                    device.runOnMainSync(()->tap(page,n==8?"查看奖励":"继续"));
                }
                shot("quest-reward");
                device.runOnMainSync(page::finish);
            }
            var done=new java.util.concurrent.CountDownLatch(1);
            app.getAppExecutors().diskIO().execute(done::countDown);
            assertTrue(done.await(30,java.util.concurrent.TimeUnit.SECONDS));
            var loaded=new com.myapp.myapplication.data.repository.QuestStore(db);
            assertEquals(2,loaded.quest.total());
            assertTrue(loaded.quest.open(1));
            assertEquals(formal,db.studyEventDao().countFormalSync());
        }finally{
            if(old!=null)dao.upsert(old);
            else db.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM user_settings WHERE setting_key=?",new Object[]{key});
        }
    }
    @Test public void storyFlow()throws Exception{
        assumeTrue("com.myapp.myapplication.lexqa".equals(app.getPackageName()));
        var db=app.getDatabase();
        var ready=new java.util.concurrent.CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(ready::countDown);
        assertTrue(ready.await(90,java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(240,db.wordDao().choicePool("IELTS").size());
        for(var story:com.myapp.myapplication.core.learn.StoryBook.ALL)
            for(var line:story.lines)assertNotNull(db.wordDao().findWordIdByText(line.answer));
        int id=com.myapp.myapplication.core.learn.StoryBook.daily(com.myapp.myapplication.core.time.DayKeys.today().toEpochDay());
        var story=com.myapp.myapplication.core.learn.StoryBook.ALL[id];
        try(var home=ActivityScenario.launch(MainActivity.class)){
            shot("home");
            var monitor=device.addMonitor(StoryActivity.class.getName(),null,false);
            home.onActivity(a->{
                android.view.View card=a.findViewById(R.id.storyCard);
                assertTrue(card.isShown());
                assertTrue(a.findViewById(R.id.focusCheck).getBottom()<=card.getTop());
                assertTrue(card.getBottom()<=a.findViewById(R.id.learn).getTop());
                card.performClick();
            });
            var page=device.waitForMonitorWithTimeout(monitor,15000);
            device.removeMonitor(monitor);
            assertNotNull(page);
            shot("read");
            device.runOnMainSync(()->{tap(page,"加入 4 词");tap(page,"去填空");});
            shot("quiz");
            for(int i=0;i<4;i++){
                int n=i;
                device.runOnMainSync(()->{
                    tap(page,story.lines.get(n).options.get(n==0?1:0));
                    tap(page,n==3?"查看成绩":"下一题");
                });
            }
            shot("result");
            device.runOnMainSync(()->{
                tap(page,"只练错题");
                tap(page,story.lines.get(0).answer);
                tap(page,"查看成绩");
                assertNotNull(find(page.getWindow().getDecorView(),"答对 1 / 1"));
                page.finish();
            });
            var barrier=new java.util.concurrent.CountDownLatch(1);
            app.getAppExecutors().diskIO().execute(barrier::countDown);
            assertTrue(barrier.await(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("3",db.userSettingDao().getByKeySync("story.best."+id).value);
            String pack=page.getIntent().getStringExtra("pack");
            for(var line:story.lines) assertTrue(db.userWordProgressDao().getProgressSync(
                db.wordDao().findWordIdByText(line.answer),pack).isInWordbook);
        }
    }
    @Test public void drillAcrossSessions()throws Exception{
        assumeTrue("com.myapp.myapplication.lexqa".equals(app.getPackageName()));
        var db=app.getDatabase();
        var barrier=new java.util.concurrent.CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(barrier::countDown);
        assertTrue(barrier.await(60,java.util.concurrent.TimeUnit.SECONDS));
        String key="dictation.miss.IELTS.academic";
        db.userSettingDao().upsert(new com.myapp.myapplication.data.local.entity.UserSettingEntity(key,"1",1));
        var intent=new android.content.Intent(app,DictationActivity.class).putExtra("pack","IELTS").putExtra("title","雅思英语 IELTS");
        for(int attempt=0;attempt<2;attempt++){
            try(ActivityScenario<DictationActivity> screen=ActivityScenario.launch(intent)){
                screen.onActivity(a->{tap(a,"看义默写");tap(a,"错词重练");});
                if(attempt==0)shot("setup");
                screen.onActivity(a->tap(a,"开始训练"));
                waitForInput(screen);
                if(attempt==0){
                    screen.onActivity(a->tap(a,"不会"));
                    screen.recreate();
                    shot("correction");
                }
                boolean correction=attempt==0;
                screen.onActivity(a->{
                    var field=(android.widget.EditText)find(a.getWindow().getDecorView(),"");
                    assertNotNull(field);
                    field.setText("academic");
                    tap(a,correction?"确认订正":"检查拼写");
                    tap(a,"查看成绩");
                    assertNotNull(find(a.getWindow().getDecorView(),correction?"0%":"100%"));
                });
                if(attempt==1)shot("report");
            }
            var saved=new java.util.concurrent.CountDownLatch(1);
            app.getAppExecutors().diskIO().execute(saved::countDown);
            assertTrue(saved.await(10,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(attempt==0,db.userSettingDao().getByKeySync(key)!=null);
        }
    }
    @Test public void selectIelts()throws Exception{
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("lexUi")));
        assumeTrue(app.getPackageName().equals("com.myapp.myapplication.lexqa") ||
                !app.getSystemService(android.os.UserManager.class).isSystemUser());
        assumeFalse(com.myapp.myapplication.core.session.AccountSession.isLoggedIn(app));
        var db=app.getDatabase();
        var barrier=new java.util.concurrent.CountDownLatch(1);
        app.getAppExecutors().diskIO().execute(barrier::countDown);
        assertTrue(barrier.await(60,java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(6000,db.vocabularyPackDao().countWordsInPackSync("IELTS"));
        try(var screen=ActivityScenario.launch(MainActivity.class)){
            screen.onActivity(a->((com.google.android.material.bottomnavigation.BottomNavigationView)a.findViewById(R.id.bottom_nav)).setSelectedItemId(R.id.vocabularyFragment));
            var ready=new java.util.concurrent.atomic.AtomicBoolean();
            for(int i=0;i<120&&!ready.get();i++){
                android.os.SystemClock.sleep(150);
                screen.onActivity(a->ready.set(a.findViewById(R.id.currentBook)!=null && a.findViewById(R.id.currentBook).isShown()));
            }
            assertTrue(ready.get());
            screen.onActivity(a->a.findViewById(R.id.changeBook).performClick());
            shot("books");
            var nodes=device.getUiAutomation().getRootInActiveWindow().findAccessibilityNodeInfosByText("IELTS");
            assertFalse(nodes.isEmpty());
            var node=nodes.get(0);
            var rect=new android.graphics.Rect();
            node.getBoundsInScreen(rect);
            assertFalse(rect.isEmpty());
            long down=android.os.SystemClock.uptimeMillis();
            for(int action:new int[]{0,1}){
                var event=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),action,rect.centerX(),rect.centerY(),0);
                event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                device.sendPointerSync(event);
                event.recycle();
            }
            for(int i=0;i<120;i++){
                var plan=db.learningPlanDao().getPlanSync();
                if(plan!=null && "IELTS".equals(plan.activePackId))break;
                android.os.SystemClock.sleep(150);
            }
            assertEquals("IELTS",db.learningPlanDao().getPlanSync().activePackId);
            assertEquals("IELTS",db.learningGoalDao().getActiveSync().examSystem);
            shot("ielts");
            var monitor=device.addMonitor(LearnActivity.class.getName(),null,false);
            screen.onActivity(a->a.findViewById(R.id.continueBook).performClick());
            var learn=device.waitForMonitorWithTimeout(monitor,10000);
            device.removeMonitor(monitor);
            assertNotNull(learn);
            assertEquals("IELTS",learn.getIntent().getStringExtra(WordStudyActivity.EXTRA_PACK_ID));
            ready.set(false);
            for(int i=0;i<150&&!ready.get();i++){
                android.os.SystemClock.sleep(100);
                device.runOnMainSync(()->ready.set(((android.widget.LinearLayout)learn.findViewById(R.id.body)).getChildCount()==7));
            }
            shot("learn");
            device.runOnMainSync(()->assertEquals(7,((android.widget.LinearLayout)learn.findViewById(R.id.body)).getChildCount()));
            device.runOnMainSync(learn::finish);
        }
    }
}

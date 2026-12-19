package com.myapp.myapplication.data.repository;

import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.learn.LearnLoop;
import com.myapp.myapplication.data.local.db.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LearnStoreTest {
    @Test public void reviewUndoRestoresSenseEvidence() {
        var app=(WordFlowApp)InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        var db=Room.inMemoryDatabaseBuilder(app,AppDatabase.class).build();
        try {
            VocabularySeedData.seedIfEmpty(db);
            var reviews=new ReviewRepository(db,new com.myapp.myapplication.core.concurrency.AppExecutors(
                    Runnable::run,Runnable::run,Runnable::run));
            long id=db.wordDao().findWordIdByText("address");
            var progress=new com.myapp.myapplication.data.local.entity.UserWordProgressEntity("p",id,"CET4",false,false,0,2,5,1,1,0,1,1,1,1);
            db.userWordProgressDao().upsert(progress);
            var result=new ReviewRepository.StudyCard[1];
            reviews.loadStudyQueue("CET4",true,app,list->result[0]=list.get(0));
            assertEquals("处理；应对",result[0].sense.meaning);
            var receipt=new ReviewRepository.ReviewReceipt[1];
            reviews.submitReview(progress,com.myapp.myapplication.core.fsrs.FsrsScheduler.Rating.AGAIN,
                    2000,result[0].sense,r->receipt[0]=r);
            assertNotNull(receipt[0]);
            assertEquals(1,LearnStore.senseHistory(db,"CET4",id).get("处理；应对").errors);
            assertEquals(1,db.reviewLogDao().countTotalSinceSync(0));
            reviews.undoReview(receipt[0],10L,ok->assertTrue(ok));
            assertTrue(LearnStore.senseHistory(db,"CET4",id).isEmpty());
            assertEquals(0,db.reviewLogDao().countTotalSinceSync(0));
        } finally {db.close();}
    }

    @Test public void atomicResumeAndSingleCredit(){
        var app=(WordFlowApp)InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        var db=Room.inMemoryDatabaseBuilder(app,AppDatabase.class).build();
        try{
            VocabularySeedData.seedIfEmpty(db);
            LearnSeed.install(db);
            LearnSeed.install(db);
            var reviews=new ReviewRepository(db,app.getAppExecutors());
            var store=new LearnStore(app,db,reviews);
            var group=store.open("KAOYAN_1");
            assertEquals(10,group.cards.size());
            assertEquals("处理；应对",group.current().meaning);
            assertEquals("地址",store.open("DAILY").cards.stream().filter(x->x.word.equals("address")).findFirst().get().meaning);
            var before=group;
            group=store.apply(group,LearnStore.Action.WRONG,"",500);
            try{store.apply(before,LearnStore.Action.RIGHT,"",400);fail();}catch(IllegalStateException expected){}
            store=new LearnStore(app,db,reviews);
            group=store.open("KAOYAN_1");
            assertEquals(LearnLoop.Result.WRONG,group.feedback);
            assertEquals(0,db.reviewLogDao().countTotalSinceSync(0));
            while(group.current()!=null){
                assertTrue(group.attempts<80);
                group=store.apply(group,group.feedback==null?LearnStore.Action.RIGHT:LearnStore.Action.NEXT,"",700);
            }
            assertEquals(10,group.completed());
            var evidence=LearnStore.senseHistory(db,group.pack,group.cards.get(0).id);
            assertEquals(1,evidence.get("处理；应对").right);
            assertEquals(10,db.reviewLogDao().countTotalSinceSync(0));
            for(var card:group.cards) assertEquals(1,db.userWordProgressDao().getProgressSync(card.id,group.pack).reps);
            assertEquals(group.attempts,db.studyEventDao().getAllSync().stream().filter(e->e.eventType.startsWith("LEARN_")).count());
        } finally { db.close(); }
    }
}

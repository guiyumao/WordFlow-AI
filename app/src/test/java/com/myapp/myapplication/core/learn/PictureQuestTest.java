package com.myapp.myapplication.core.learn;
import java.time.LocalDate;
import java.util.*;
import com.google.gson.Gson;
import org.junit.Test;
import static org.junit.Assert.*;

public class PictureQuestTest {
    final LocalDate day=LocalDate.of(2026,12,15);
    private void pass(PictureQuest q){
        while(!q.queue.isEmpty()){q.choose(q.correct());q.advance(day);}
    }
    @Test public void fullCourseAndRestore(){
        PictureQuest q=new PictureQuest();
        Set<Integer> frames=new HashSet<>();
        for(int i=0;i<8;i++){
            assertTrue(q.open(i));assertFalse(q.open(i+1));
            q.start(i,i);
            frames.addAll(q.queue);
            for(int n=0;n<q.size();n++){
                assertTrue(q.options().contains(q.correct()));
                q.choose(q.correct());
                q=new Gson().fromJson(new Gson().toJson(q),PictureQuest.class);
                q.advance(day);
            }
            assertEquals(3,q.bonus);
        }
        assertEquals(62,frames.size());assertEquals(24,q.total());
        assertEquals(1,q.streak(day));
        q.start(0,12);pass(q);assertEquals(0,q.bonus);
        assertEquals(PictureQuest.Goal.LEARN,q.suggest(0,0,7));
    }
    @Test public void retryAndStreak(){
        var q=new PictureQuest();
        q.start(0,1);
        for(int x=0;x<3;x++){q.choose(q.options().stream().filter(i->i!=q.correct()).findFirst().get());q.advance(day);}
        assertEquals(8,q.queue.size());
        assertFalse(q.open(1));pass(q);
        assertEquals(1,q.total());assertEquals(5,q.best[0]);
        q.start(0,2);pass(q);assertEquals(2,q.bonus);
        q.days.put(day.minusDays(1).toString(),2);
        assertEquals(2,q.streak(day.plusDays(1)));assertEquals(0,q.streak(day.plusDays(2)));
    }
    @Test public void priority(){
        var q=new PictureQuest();
        assertEquals(PictureQuest.Goal.EXPLORE,q.suggest(0,0,2));
        assertEquals(PictureQuest.Goal.SPELL,q.suggest(0,2,2));
        q.start(0,23);
        assertEquals(PictureQuest.Goal.RESUME,q.suggest(0,2,2));
        assertEquals(PictureQuest.Goal.REVIEW,q.suggest(1,2,2));
    }
    @Test(expected=IllegalStateException.class)public void locked(){new PictureQuest().start(1,2);}
}

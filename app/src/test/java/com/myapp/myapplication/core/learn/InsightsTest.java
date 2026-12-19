package com.myapp.myapplication.core.learn;

import static org.junit.Assert.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.Test;
import com.myapp.myapplication.ui.ai.AIReadingActivity;
import com.myapp.myapplication.ui.vocabulary.InsightActivity;
import com.myapp.myapplication.data.local.dao.WordDao.MemoryRow;

public class InsightsTest {
    @Test public void curve(){
        MemoryRow w=new MemoryRow();
        assertEquals(-1,InsightActivity.recall(w,1,1),0);
        w.last=1;w.reps=1;w.stability=5;
        assertEquals(1,InsightActivity.recall(w,1,0),0.001);
        assertEquals(.9,InsightActivity.recall(w,1,5),.001);
        assertTrue(InsightActivity.recall(w,1,30)<.9);
        w.stability=30;
        assertEquals(.9,InsightActivity.recall(w,1,30),.001);
    }
    @Test public void rewards(){
        PictureQuest q=new PictureQuest();
        LocalDate day=LocalDate.of(2026,12,15);
        int sum=0;
        for(int delta:new int[]{0,0,1,3}){
            LocalDate d=day.plusDays(delta);
            int level=q.mission(d);
            q.start(level,2);
            while(!q.queue.isEmpty()){q.choose(q.correct());q.advance(d);}
            sum+=q.lastReward;
            assertEquals(sum,q.points);
        }
        assertEquals(38,sum);
        assertEquals(3,q.dailyWins.size());
    }
    @Test public void localPractice(){
        var a=AIReadingActivity.localReading(Arrays.asList("academic","research"),Arrays.asList("学术的","研究"));
        assertTrue(a.contentEn.contains("academic")&&a.contentEn.contains("research"));
        var quiz=a.quiz.get(0);
        assertEquals("academic",quiz.options.get(quiz.answerIndex));
    }
}

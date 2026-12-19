package com.myapp.myapplication;

import com.google.gson.Gson;
import com.myapp.myapplication.core.learn.*;
import com.myapp.myapplication.core.learn.LearnLoop.*;
import com.myapp.myapplication.core.ai.MemoryLesson;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class LearnLoopTest {
    private LearnLoop group(int n){
        LearnLoop loop=new LearnLoop();
        for(int i=0;i<n;i++){
            Card c=new Card();
            c.id=i;
            c.word="dog";
            c.meaning="狗";
            c.example="I saw a dog.";
            loop.add(c);
        }
        return loop;
    }
    private boolean step(LearnLoop loop,Result r){
        boolean done=loop.answer(r,"",1234);
        loop.advance();
        return done;
    }
    @Test public void delayTwoToFour(){
        var loop=group(10);
        var first=loop.current();
        assertFalse(step(loop,Result.RIGHT));
        assertTrue(loop.queue.indexOf(0)>=2 && loop.queue.indexOf(0)<=4);
        assertEquals(Stage.CONTEXT,first.stage);
        step(loop,Result.WRONG);
        assertEquals(2,loop.queue.indexOf(1));
    }
    @Test public void hintCannotGraduate(){
        var loop=group(1);
        step(loop,Result.RIGHT);
        step(loop,Result.RIGHT);
        assertEquals(Stage.RECALL,loop.current().stage);
        loop.hint(false);
        loop.hint(true);
        assertFalse(loop.answer(Result.RIGHT,"",300));
        assertEquals(Result.HELP,loop.feedback);
        assertFalse(loop.current().independent);
        loop.advance();
        assertEquals(Stage.CONTEXT,loop.current().stage);
        step(loop,Result.RIGHT);
        assertFalse(step(loop,Result.RIGHT));
        assertEquals(Stage.SPELL,loop.current().stage);
        assertTrue(step(loop,Result.RIGHT));
        assertEquals(1,loop.completed());
    }
    @Test public void parkWithoutCredit(){
        var loop=group(1);
        for(int i=0;i<5;i++) assertFalse(step(loop,Result.WRONG));
        assertTrue(loop.cards.get(0).parked);
        assertNull(loop.current());
        assertEquals(0,loop.completed());
    }
    @Test public void jsonResumeAndDoubleTap(){
        var loop=group(10);
        loop.answer(Result.WRONG,"苹果",1100);
        Gson gson=new Gson();
        LearnLoop restored=gson.fromJson(gson.toJson(loop),LearnLoop.class);
        assertEquals("苹果",restored.input);
        assertEquals(Result.WRONG,restored.feedback);
        try {restored.answer(Result.RIGHT,"",10);fail();}catch(IllegalStateException expected){}
        restored.advance();
        assertEquals(1,restored.current().id);
        assertEquals(1,restored.attempts);
    }
    @Test public void collocationRetry(){
        var loop=group(1);
        var c=loop.current();
        c.lesson=new MemoryLesson();
        c.lesson.phrase="take into account";
        c.lesson.first="We take into account the cost.";
        c.lesson.second="We take into account the risk.";
        c.exam=true;
        step(loop,Result.RIGHT);
        assertEquals(c.lesson.second,c.sentence());
        step(loop,Result.RIGHT);
        step(loop,Result.RIGHT);
        assertEquals(Stage.PHRASE,c.stage);
        assertFalse(step(loop,Result.WRONG));
        assertEquals(Stage.PHRASE,c.stage);
        assertTrue(c.matches("TAKE into account"));
        assertFalse(step(loop,Result.RIGHT));
        assertEquals(Stage.SPELL,c.stage);
        assertTrue(step(loop,Result.RIGHT));
    }
    @Test public void allPathsBounded(){
        Random random=new Random(17);
        for(int run=0;run<500;run++){
            var loop=group(10);
            int ratings=0;
            while(loop.current()!=null){
                assertTrue(loop.attempts<200);
                if(step(loop,random.nextInt(3)==0?Result.WRONG:Result.RIGHT)) ratings++;
            }
            assertEquals(ratings,loop.completed());
            for(Card c:loop.cards) assertTrue(c.parked || c.independent && c.done);
        }
    }
    @Test public void forms(){
        assertEquals("run",LearnContent.query("Running"));
        assertEquals("environment",LearnContent.query("enviroment"));
        assertEquals("take into account",LearnContent.query(" Take   into account "));
    }
}

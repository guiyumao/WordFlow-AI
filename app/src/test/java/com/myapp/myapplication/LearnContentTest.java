package com.myapp.myapplication;

import com.google.gson.Gson;
import com.myapp.myapplication.core.ai.*;
import com.myapp.myapplication.core.learn.*;
import com.myapp.myapplication.data.local.db.LearnSeed;
import com.myapp.myapplication.data.local.entity.*;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.file.*;
import java.util.*;

public class LearnContentTest {
    private MemoryLesson[] library(String file) throws Exception {
        return new Gson().fromJson(Files.readString(Path.of("src/main/res/raw/"+file+".json")),MemoryLesson[].class);
    }
    private WordDetailPojo detail(String word,String... meanings){
        WordDetailPojo d=new WordDetailPojo();
        d.word=new WordEntity(word,null,null,null,null,0);
        d.senses=new ArrayList<>();
        d.examples=new ArrayList<>();
        for(String m:meanings) d.senses.add(new WordSenseEntity(1,"n.",m,"","[]","[]","[]",d.senses.size()));
        return d;
    }
    @Test public void polysemyUsesPackContext() throws Exception {
        var lessons=library("memory_lessons");
        var d=detail("address","地址；演讲","处理；应对");
        var study=LearnContent.build(d,"KAOYAN_1",lessons);
        var daily=LearnContent.build(d,"DAILY",lessons);
        assertEquals("处理；应对",study.meaning);
        assertEquals("地址",daily.meaning);
        assertEquals("email address",daily.lesson.phrase);
        assertEquals("address the issue",study.lesson.phrase);
        assertNotEquals(LessonArt.frame(study.lesson,false),LessonArt.frame(daily.lesson,false));
        assertFalse(study.options.contains("地址"));
    }
    @Test public void alternativeCorrectSenseNeverUsedAsDistractor() throws Exception {
        var lessons=library("memory_lessons");
        for(int i=0;i<100;i++){
            var card=LearnContent.build(detail("bank","银行","河岸"),"CET4",lessons);
            assertEquals("河岸",card.meaning);
            assertFalse(card.options.contains("银行"));
            assertEquals(4,new HashSet<>(card.options).size());
            assertTrue(card.options.contains(card.meaning));
        }
    }
    @Test public void seedEveryExampleAndFrame() throws Exception {
        var lessons=library("memory_lessons");
        Set<String> seen=new HashSet<>();
        int index=0;
        for(var row:LearnSeed.ROWS){
            assertTrue(seen.add(row[0]));
            var d=detail(row[0],row[2]);
            d.word.source="WordFlow 原创练习";
            d.examples.add(new WordExampleEntity(1,0L,row[3],row[4],"原创练习"));
            var c=LearnContent.build(d,row[5].split(" ")[0],lessons);
            assertEquals(index<16?index:-1,c.art);
            assertTrue(c.sentence().toLowerCase(Locale.ROOT).contains(c.word));
            assertFalse(c.chinese().isEmpty());
            assertEquals(4,c.options.size());
            index++;
        }
        assertEquals(28,index);
    }
    @Test public void supplementalPhrasesPlayable() throws Exception {
        for(var lesson:library("learn_phrases")){
            assertTrue(lesson.validFor(lesson.target));
            assertEquals(-1,LessonArt.frame(lesson,false));
        }
    }
    @Test public void senseRetryChangesContextAndResumes() throws Exception {
        var lessons=library("memory_lessons");
        var d=detail("address","地址","处理");
        var c=LearnContent.build(d,"KAOYAN_1",lessons);
        var prompts=SensePrompt.candidates(d,lessons);
        c.sense=SensePrompt.choose(prompts,c.focus(),new HashMap<>());
        assertEquals(3,c.sense.choices.size());
        LearnLoop loop=new LearnLoop();
        loop.add(c);
        for(int i=0;i<2;i++){loop.answer(LearnLoop.Result.RIGHT,"",1);loop.advance();}
        assertTrue(c.senseTask());
        String first=c.sentence();
        assertFalse(loop.answer(LearnLoop.Result.WRONG,"地址",2));
        loop.advance();
        assertNotEquals(first,c.sentence());
        var restored=new Gson().fromJson(new Gson().toJson(loop),LearnLoop.class);
        assertEquals(c.target(),restored.current().target());
        assertEquals(1,restored.current().senseErrors);
        assertFalse(restored.answer(LearnLoop.Result.RIGHT,c.target(),4));
        restored.advance();
        assertEquals(LearnLoop.Stage.RECALL,restored.current().stage);
    }

    @Test public void weakSensePrecedesOtherTargets() throws Exception {
        var prompts=SensePrompt.candidates(detail("address","地址","处理"),library("memory_lessons"));
        var history=new HashMap<String,SensePrompt.Record>();
        var miss=new SensePrompt.Record();
        miss.add("HELP",1);
        history.put("地址",miss);
        assertEquals("地址",SensePrompt.choose(prompts,"处理；应对",history).meaning);
        miss.add("RIGHT",2);
        assertEquals("处理；应对",SensePrompt.choose(prompts,"处理；应对",history).meaning);
    }

    @Test public void importedSensesRequireExplicitExampleLinks() throws Exception {
        var d=detail("spring","春天","弹簧");
        d.senses.get(0).id=1;
        d.senses.get(1).id=2;
        d.examples.add(new WordExampleEntity(1,1L,"I love spring.","我喜欢春天。",""));
        d.examples.add(new WordExampleEntity(1,null,"The spring broke.","弹簧断了。",""));
        var lessons=library("memory_lessons");
        assertTrue(SensePrompt.candidates(d,lessons).isEmpty());
        d.examples.get(1).senseId=2L;
        assertEquals(2,SensePrompt.candidates(d,lessons).size());
    }

    @Test public void missingMeaningNotTested() throws Exception {
        assertNull(LearnContent.build(detail("unknown","待补充释义"),"CET4",library("memory_lessons")));
    }
}

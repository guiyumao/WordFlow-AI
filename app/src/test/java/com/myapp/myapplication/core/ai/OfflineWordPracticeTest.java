package com.myapp.myapplication.core.ai;
import com.google.gson.Gson;
import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.Assert.*;

public class OfflineWordPracticeTest {
    private static Path source(String name) {
        Path p=Path.of("src/main",name);
        return Files.exists(p) ? p : Path.of("app/src/main",name);
    }
    @Test public void coversEveryBundledEntryAndEveryPackMembership() throws Exception {
        var gson=new Gson();
        var words=new HashMap<String,MemoryLesson>();
        try(var rows=Files.lines(source("assets/lexicon/words.jsonl"))) {
            for(String row:(Iterable<String>)rows::iterator) {
                var json=gson.fromJson(row,com.google.gson.JsonArray.class);
                String word=json.get(0).getAsString(), key=MemoryLesson.normalize(word);
                var senses=new ArrayList<String>();
                for(var s:json.get(3).getAsJsonArray()) {
                    var sense=s.getAsJsonArray();
                    senses.add(sense.get(0).getAsString()+" "+sense.get(1).getAsString());
                }
                var lesson=OfflineWordPractice.build(word,senses,json.get(2).getAsString());
                assertNotNull(word,lesson);
                assertTrue(word,lesson.validFor(key));
                assertEquals(word,"______",MemoryLesson.mask(lesson.first,lesson.answer(1)));
                assertEquals(word,"______",MemoryLesson.mask(lesson.second,lesson.answer(2)));
                assertEquals(word,-1,LessonArt.frame(lesson,false));
                assertNull(word,words.put(word,lesson));
            }
        }
        assertEquals(8231,words.size());
        Map<String,Integer> packs=new HashMap<>();
        try(var rows=Files.lines(source("assets/lexicon/links.jsonl"))) {
            for(String row:(Iterable<String>)rows::iterator) {
                var json=gson.fromJson(row,String[].class);
                assertTrue(json[1],words.containsKey(json[1]));
                packs.merge(json[0],1,Integer::sum);
            }
        }
        assertEquals(Map.of("CET4",4500,"CET6",6000,"KAOYAN_1",6000,"KAOYAN_2",6000,"DAILY",3500,"IELTS",6000),packs);
    }
    @Test public void keepsCuratedBilingualContentValidForHeadwordAndPhrase() throws Exception {
        var gson=new Gson();
        Set<String> phrases=new HashSet<>();
        for(String asset:new String[]{"memory_lessons.json","learn_phrases.json"}) {
            var entries=gson.fromJson(Files.readString(source("res/raw/"+asset)),MemoryLesson[].class);
            for(var item:entries) {
                assertTrue(item.phrase,phrases.add(item.phrase));
                assertTrue(item.target,item.validFor(item.target));
                item.target=item.phrase;
                assertTrue(item.phrase,item.validFor(item.phrase));
            }
        }
        assertEquals(58,phrases.size());
    }
    @Test public void blankMeaningsAreNotInventedAndRecallDoesNotRevealEnglish() {
        assertNull(OfflineWordPractice.build("testing",List.of("待补充释义"),""));
        var item=OfflineWordPractice.build("testing",List.of("n. 测试；testing 用例"),"");
        assertFalse(item.meaning.contains("testing"));
        assertEquals("testing",item.narration(2,false));
        assertEquals("",item.feedback("TESTING",1));
        assertFalse(item.feedback("tested",1).isEmpty());
    }
}

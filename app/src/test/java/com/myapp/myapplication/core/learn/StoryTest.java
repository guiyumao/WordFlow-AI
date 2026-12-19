package com.myapp.myapplication.core.learn;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import com.myapp.myapplication.data.local.dao.WordDao;

public class StoryTest {
    @Test public void allGapsRoundTrip(){
        Set<String> keys=new HashSet<>();
        for(var story:StoryBook.ALL){
            assertEquals(4,story.lines.size());
            for(var l:story.lines){
                assertEquals(l.en,l.gap.replace("______",l.answer));
                assertEquals(l.en.indexOf(l.answer),l.en.lastIndexOf(l.answer));
                assertEquals(4,new HashSet<>(l.options).size());
                assertTrue(keys.add(l.answer));
            }
        }
        assertEquals(32,keys.size());
    }
    @Test public void distractorsUseSimilarMeaningsByLengthButNotSharedAnswers(){
        var card=new LearnLoop.Card();
        card.id=5;card.meaning="学习；研究";card.word="study";
        card.options.addAll(Arrays.asList("学习；研究","河流","苹果","图书馆"));
        List<WordDao.Choice> pool=new ArrayList<>();
        for(String s:new String[]{"学习","制作；生产","理解；明白","参考；查阅","其他特别长的释义应当排在最后","不合词性"}){
            var x=new WordDao.Choice();
            x.meaning=s;
            x.pos=s.equals("不合词性")?"n.":"vt.";
            pool.add(x);
        }
        LearnContent.matchChoices(card,"v.",pool);
        assertEquals(4,card.options.size());
        assertTrue(card.options.containsAll(Arrays.asList("学习；研究","制作；生产","理解；明白","参考；查阅")));
    }
}

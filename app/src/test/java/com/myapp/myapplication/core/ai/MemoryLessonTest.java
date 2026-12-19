package com.myapp.myapplication.core.ai;

import org.junit.Test;
import static org.junit.Assert.*;

public class MemoryLessonTest {
    @Test public void blanksAreWholeWords() {
        assertEquals("______ the issue at this addressable unit.",
                MemoryLesson.mask("Address the issue at this addressable unit.","address"));
        assertEquals("We can ______.",MemoryLesson.mask("We can reach a compromise.","reach a compromise"));
    }
    @Test public void stagesAndSpelling() {
        var card = new MemoryLesson();
        card.phrase = "reach a compromise";
        card.target = "compromise";
        assertEquals("compromise",card.answer(1));
        assertEquals("",card.feedback(" Reach  A compromise! ",2));
        assertTrue(card.feedback("reach compromise",2).contains("3"));
        assertTrue(card.feedback("reach an compromise",2).contains("第 2"));
        assertFalse(card.hint(2).contains("compromise"));
    }
    @Test public void multiwordInputIsNotSplit() {
        var card = new MemoryLesson();
        card.target = card.phrase = "get used to";
        card.first = "I need to get used to waking up early.";
        assertEquals(card.phrase,card.answer(1));
        card.first = "We get used to the noise.";
        assertEquals("to",card.answer(1));
        assertFalse(card.feedback("used to",1).isEmpty());
        assertEquals("",card.feedback("Get used to",2));
    }
}

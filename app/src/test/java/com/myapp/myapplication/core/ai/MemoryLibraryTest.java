package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Bundled scenes must each support the complete local practice flow. */
public class MemoryLibraryTest {

    private static MemoryLesson[] load() throws Exception {
        File file = new File("src/main/res/raw/memory_lessons.json");
        return new Gson().fromJson(Files.readString(file.toPath()), MemoryLesson[].class);
    }

    @Test public void everyLocalCardPassesThePlayabilityContract() throws Exception {
        MemoryLesson[] lessons = load();
        assertEquals(32, lessons.length);
        for (MemoryLesson lesson : lessons) {
            assertEquals("local", lesson.source);
            assertTrue(lesson.phrase + " is not playable: " + lesson.first + " / " + lesson.second,
                    lesson.validFor(lesson.target));
        }
    }

    @Test public void dogCanRecallTheWordAndTransferTheCollocation() throws Exception {
        var dog = java.util.Arrays.stream(load()).filter(card -> "dog".equals(card.target))
                .findFirst().orElseThrow();
        assertEquals("dog", dog.answer(1));
        assertEquals("walk the dog", dog.answer(2));
        assertTrue(dog.firstZh.contains("早饭"));
        assertTrue(dog.secondZh.contains("池塘"));
    }

    @Test public void bothScenesOfEveryCardAreDifferentSituations() throws Exception {
        for (MemoryLesson lesson : load()) {
            assertTrue(lesson.phrase, !lesson.first.equalsIgnoreCase(lesson.second));
            assertTrue(lesson.phrase, !lesson.firstZh.equals(lesson.secondZh));
            assertTrue(lesson.phrase, lesson.first.length() > 20 && lesson.second.length() > 20);
        }
    }

    @Test public void theComeUpWithSecondSceneMatchesItsBandIllustration() throws Exception {
        for (MemoryLesson lesson : load()) {
            if (!"come up with".equals(lesson.phrase)) continue;
            assertTrue("the second panel shows a band, so the sentence must be about a band: "
                    + lesson.second, lesson.second.toLowerCase().contains("band"));
            assertTrue(lesson.secondZh.contains("乐队"));
            return;
        }
        throw new AssertionError("come up with lesson is missing");
    }
}
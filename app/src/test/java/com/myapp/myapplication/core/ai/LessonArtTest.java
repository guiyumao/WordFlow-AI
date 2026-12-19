package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import static org.junit.Assert.*;

public class LessonArtTest {
    @Test public void offlineFramesAreDistinctAndPackaged() throws Exception {
        File raw = new File("src/main/res/raw");
        MemoryLesson[] lessons = new Gson().fromJson(
                Files.readString(new File(raw, "memory_lessons.json").toPath()), MemoryLesson[].class);
        var frames = new HashSet<Integer>();
        for (var lesson : lessons) {
            for (boolean second : new boolean[]{false, true}) {
                int frame = LessonArt.frame(lesson, second);
                if ("walk the dog".equals(lesson.phrase)) {
                    assertEquals(second ? LessonArt.DOG_PARK_FRAME : LessonArt.DOG_MORNING_FRAME, frame);
                } else {
                    assertTrue(lesson.phrase, frame >= 0 && frame < 64);
                }
                assertTrue(lesson.phrase, frames.add(frame));
                int stage = second ? 2 : 1;
                assertFalse(MemoryLesson.find(lesson.narration(stage, false), lesson.answer(stage)).find());
                assertEquals(second ? lesson.second : lesson.first, lesson.narration(stage, true));
            }
        }
        assertEquals(64, frames.size());
        assertTrue(new File(raw, "learn_art.png").length() > 0);
        assertTrue(new File(raw.getParentFile(), "drawable/scene_dog_park.xml").length() > 0);
        for (int i = 0; i < 4; i++) {
            assertTrue(new File(raw, "lesson_art_" + i + ".jpg").length() > 0);
        }
    }

    @Test public void customScenesUseCurrentSentenceOnly() {
        var card = new MemoryLesson();
        card.source = "ai";
        card.phrase = "come up with";
        card.scene = "校园生活";
        card.firstZh = "我们去图书馆吧。";
        card.second = "Can we change our flight?";
        assertEquals(54, LessonArt.frame(card,false));
        assertEquals(13, LessonArt.frame(card,true));
        card.second = "Think carefully.";
        assertEquals(-1, LessonArt.frame(card,true));
        card.firstZh = "我们明天见。";
        assertEquals(63, LessonArt.frame(card,false));
        card.scene = "求职面试";
        assertEquals(62, LessonArt.frame(card,false));
    }
}


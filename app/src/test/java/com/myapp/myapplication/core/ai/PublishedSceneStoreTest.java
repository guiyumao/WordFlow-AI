package com.myapp.myapplication.core.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.data.remote.dto.SceneDtos;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Released scenes from GET /api/v1/scenes become practice cards only when they are well formed. */
public class PublishedSceneStoreTest {

    private static SceneDtos.Item item(int id, int version, String target, String phrase) {
        SceneDtos.Item item = new SceneDtos.Item();
        item.id = id;
        item.version = version;
        SceneDtos.Content c = new SceneDtos.Content();
        c.target = target;
        c.phrase = phrase;
        c.meaning = "赶上截止时间";
        c.scene = "项目周会";
        c.first = "We must meet the deadline before the client call.";
        c.firstZh = "我们必须在客户电话会议前赶上截止时间。";
        c.second = "She always helps the team meet the deadline.";
        c.secondZh = "她总是帮助团队按时完成任务。";
        c.tip = "deadline 指最后期限，meet 表示刚好赶在期限内完成。";
        item.content = c;
        return item;
    }

    @Test public void releasedItemBecomesAPracticeLesson() {
        MemoryLesson lesson = PublishedSceneStore.toLesson(item(1, 3, "deadline", "meet the deadline"));
        assertNotNull(lesson);
        assertEquals(PublishedSceneStore.SOURCE, lesson.source);
        assertEquals("deadline", lesson.target);
        assertEquals("meet the deadline", lesson.phrase);
        assertEquals("赶上截止时间", lesson.meaning);
        assertEquals("项目周会", lesson.scene);
        assertTrue(lesson.validFor("deadline"));
        // The stored snapshot the server labels as the live version is what the learner sees.
        assertEquals("deadline 指最后期限，meet 表示刚好赶在期限内完成。", lesson.tip);
    }

    @Test public void headwordIsNormalisedLikeTheServerDoes() {
        MemoryLesson lesson = PublishedSceneStore.toLesson(item(1, 1, "  Deadline ", "meet the deadline"));
        assertNotNull(lesson);
        assertEquals("deadline", lesson.target);
    }

    @Test public void malformedOrIncompleteItemsAreDropped() {
        assertNull(PublishedSceneStore.toLesson(null));
        SceneDtos.Item noContent = item(2, 1, "deadline", "meet the deadline");
        noContent.content = null;
        assertNull(PublishedSceneStore.toLesson(noContent));

        SceneDtos.Item missingTip = item(3, 1, "deadline", "meet the deadline");
        missingTip.content.tip = " ";
        assertNull(PublishedSceneStore.toLesson(missingTip));

        // Target not inside the phrase: the offline cloze card could never be answered.
        SceneDtos.Item mismatch = item(4, 1, "deadline", "meet the schedule");
        assertNull(PublishedSceneStore.toLesson(mismatch));

        // Two identical examples cannot train two retrieval contexts.
        SceneDtos.Item cloned = item(5, 1, "deadline", "meet the deadline");
        cloned.content.second = cloned.content.first;
        assertNull(PublishedSceneStore.toLesson(cloned));
    }

    @Test public void listKeepsServerOrderAndDropsOnlyDuplicateIdentities() {
        SceneDtos.Item withTime = item(7, 4, "deadline", "meet the deadline");
        withTime.publishedAt = 1_797_771_886_935L;
        SceneDtos.Item wind = item(9, 2, "wind", "strong wind");
        wind.content.first = "The strong wind blew all night.";
        wind.content.second = "We stayed inside because the strong wind felt freezing.";
        wind.content.tip = "wind 指风，strong wind 表示强风。";
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Arrays.asList(
                withTime,
                item(7, 4, "deadline", "meet the deadline"), // same (sceneId, version) delivered twice
                item(8, 1, "deadline", "meet the deadline"), // a second scene that shares the phrase
                wind));
        assertEquals(3, lessons.size());
        assertEquals(7, lessons.get(0).sceneId);
        assertEquals(4, lessons.get(0).version);
        assertEquals(1_797_771_886_935L, lessons.get(0).publishedAt);
        assertEquals(8, lessons.get(1).sceneId);
        assertEquals("meet the deadline", lessons.get(1).phrase);
        assertFalse(PublishedSceneStore.identity(lessons.get(0))
                .equals(PublishedSceneStore.identity(lessons.get(1))));
        assertEquals("wind", lessons.get(2).target);
        assertTrue(PublishedSceneStore.fromItems(Collections.emptyList()).isEmpty());
        assertTrue(PublishedSceneStore.fromItems(null).isEmpty());
    }

    @Test public void exactCardIsFoundBySceneIdAndVersionOnly() {
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Arrays.asList(
                item(7, 4, "deadline", "meet the deadline"),
                item(8, 1, "deadline", "meet the deadline")));
        MemoryLesson found = PublishedSceneStore.find(lessons, 8, 1);
        assertNotNull(found);
        assertEquals(8, found.sceneId);
        // A newer release of the same scene is a different card; an old cached version must not match it.
        assertNull(PublishedSceneStore.find(lessons, 8, 2));
        assertNull(PublishedSceneStore.find(lessons, 7, 1));
        assertNull(PublishedSceneStore.find(lessons, 0, 1));
        assertNull(PublishedSceneStore.find(null, 8, 1));
    }

    @Test public void cacheRoundTripKeepsSceneIdentity() {
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Arrays.asList(
                item(7, 4, "deadline", "meet the deadline"),
                item(8, 2, "deadline", "meet the deadline")));
        List<MemoryLesson> restored = PublishedSceneStore.parse(PublishedSceneStore.serialize(lessons));
        assertEquals(2, restored.size());
        assertEquals(7, restored.get(0).sceneId);
        assertEquals(4, restored.get(0).version);
        assertEquals(8, restored.get(1).sceneId);
        assertEquals(2, restored.get(1).version);
        assertEquals(PublishedSceneStore.SOURCE, restored.get(1).source);
    }

    @Test public void cacheRoundTripSurvivesAndCorruptionDegradesGracefully() {
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Collections.singletonList(
                item(1, 3, "deadline", "meet the deadline")));
        String json = PublishedSceneStore.serialize(lessons);
        List<MemoryLesson> restored = PublishedSceneStore.parse(json);
        assertEquals(1, restored.size());
        assertEquals("meet the deadline", restored.get(0).phrase);
        assertEquals(PublishedSceneStore.SOURCE, restored.get(0).source);
        assertTrue(restored.get(0).validFor("deadline"));

        assertTrue(PublishedSceneStore.parse(null).isEmpty());
        assertTrue(PublishedSceneStore.parse("").isEmpty());
        assertTrue(PublishedSceneStore.parse("{not json").isEmpty());
        assertTrue(PublishedSceneStore.parse("[{\"phrase\":\"missing everything else\"}]").isEmpty());
    }

    @Test public void rememberPublishesSnapshotForThePracticeLibrary() {
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Collections.singletonList(
                item(1, 1, "deadline", "meet the deadline")));
        PublishedSceneStore.remember(lessons);
        assertEquals(1, PublishedSceneStore.snapshot().length);
        assertEquals("meet the deadline", PublishedSceneStore.snapshot()[0].phrase);

        // A library merge puts bundled phrases first and appends the released card.
        MemoryLesson[] merged = BundledSceneLibrary.merge(new MemoryLesson[0], PublishedSceneStore.snapshot());
        assertEquals(1, merged.length);
        assertEquals(PublishedSceneStore.SOURCE, merged[0].source);
        assertFalse(merged[0].phrase.isEmpty());

        PublishedSceneStore.remember(null);
        assertEquals(0, PublishedSceneStore.snapshot().length);
    }

    @Test public void publishedCardWinsOverABundledSceneWithTheSamePhrase() {
        List<MemoryLesson> lessons = PublishedSceneStore.fromItems(Collections.singletonList(
                item(1, 3, "deadline", "meet the deadline")));
        MemoryLesson builtin = new MemoryLesson();
        builtin.target = "deadline";
        builtin.phrase = "meet the deadline";
        builtin.meaning = "赶上截止日期";
        builtin.scene = "课程小组作业";
        builtin.first = "We divided the work so we could meet the deadline.";
        builtin.firstZh = "我们分了工，好赶上截止日期。";
        builtin.second = "The designer stayed late to meet the deadline.";
        builtin.secondZh = "设计师熬夜赶上了截止日期。";
        builtin.tip = "meet 这里不是见面。";
        builtin.source = "local";
        assertTrue(builtin.validFor("deadline"));

        // MemoryActivity merges online first so the academy card and the opened card agree.
        MemoryLesson[] merged = BundledSceneLibrary.merge(lessons.toArray(new MemoryLesson[0]),
                new MemoryLesson[]{builtin});
        assertEquals(1, merged.length);
        assertEquals(PublishedSceneStore.SOURCE, merged[0].source);
        assertEquals("赶上截止时间", merged[0].meaning);
        assertFalse(merged[0].scene.equals(builtin.scene));
    }
}
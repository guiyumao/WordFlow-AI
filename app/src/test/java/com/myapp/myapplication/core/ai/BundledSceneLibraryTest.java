package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import static org.junit.Assert.*;

public class BundledSceneLibraryTest {
    private static Path main(String name) {
        var local = Path.of("src/main", name);
        return Files.exists(local) ? local : Path.of("app/src/main", name);
    }

    private static MemoryLesson[] file(String name) throws Exception {
        return new Gson().fromJson(Files.readString(main("res/raw/" + name + ".json")), MemoryLesson[].class);
    }

    private static MemoryLesson[] library() throws Exception {
        return BundledSceneLibrary.merge(file("memory_lessons"), file("learn_phrases"),
                file("scene_photo_lessons"), file("scene_cloud_lessons"));
    }

    @Test public void allImportedScenesAreValidAndAll819HeadwordsReachable() throws Exception {
        var imported = file("scene_cloud_lessons");
        assertEquals(754, imported.length);
        assertEquals(51, Arrays.stream(imported).filter(MemoryLesson::hasLicensedText).count());
        var library = library();
        var destinations = new HashSet<String>();
        for (var lesson : library) assertTrue(lesson.phrase, destinations.add(lesson.phrase));
        for (var lesson : imported) {
            assertTrue(lesson.phrase, lesson.validFor(lesson.target));
            assertTrue(lesson.phrase, destinations.contains(lesson.phrase));
            assertNotEquals(lesson.phrase, OfflineWordPractice.SOURCE, lesson.source);
        }
        var keywords = new HashSet<String>();
        for (var lesson : library) {
            keywords.add(lesson.phrase);
            keywords.add(lesson.target);
        }
        try (var rows = Files.lines(main("assets/lexicon/words.jsonl"))) {
            assertEquals(819, rows.map(line -> JsonParser.parseString(line).getAsJsonArray().get(0).getAsString())
                    .map(MemoryLesson::normalize).distinct().filter(keywords::contains).count());
        }
    }

    @Test public void searchFindsNewScenesAndKeepsPhotoSensesDistinct() throws Exception {
        var library = library();
        assertEquals("outweigh the costs", BundledSceneLibrary.search(library, " OUTWEIGH ").get(0).phrase);
        assertEquals("outweigh the costs", BundledSceneLibrary.search(library, "比成本").get(0).phrase);
        var wind = BundledSceneLibrary.search(library, "wind");
        assertTrue(wind.stream().anyMatch(row -> row.phrase.equals("wind the usb cable")));
        assertTrue(wind.stream().anyMatch(row -> row.phrase.equals("strong wind")));
    }

    @Test public void exactDuplicateKeepsExistingRecordAndInvalidRowsDoNotShadowIt() throws Exception {
        var first = file("scene_photo_lessons")[0];
        var duplicate = new Gson().fromJson(new Gson().toJson(first), MemoryLesson.class);
        duplicate.meaning += "（副本）";
        var invalid = new MemoryLesson();
        invalid.phrase = first.phrase;
        assertArrayEquals(new MemoryLesson[]{first}, BundledSceneLibrary.merge(
                null, new MemoryLesson[]{invalid, first}, new MemoryLesson[]{duplicate}));
    }
}

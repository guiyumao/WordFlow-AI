package com.myapp.myapplication.ui.home;

import org.junit.Test;
import static org.junit.Assert.*;

public class StudySceneCatalogTest {
    @Test public void blankReturnsStableCuratedOrder() {
        assertEquals(6, StudySceneCatalog.search(null).size());
        assertEquals("a cup of coffee", StudySceneCatalog.search("  ").get(0).phrase());
    }
    @Test public void findsEnglishPhrasesAndChineseLabels() {
        assertEquals("strong wind", StudySceneCatalog.search(" STRONG    WIND ").get(0).phrase());
        assertEquals("library reading room", StudySceneCatalog.search("图书馆").get(0).phrase());
        assertTrue(StudySceneCatalog.search("not in the curated list").isEmpty());
    }
    @Test public void everySceneHasPhotoAttribution() {
        for (var scene: StudySceneCatalog.SCENES) {
            assertTrue(scene.sourceUrl().startsWith("https://commons.wikimedia.org/wiki/File:"));
            assertFalse(scene.credit().isEmpty());
            assertFalse(scene.license().isEmpty());
        }
    }
}

package com.myapp.myapplication.core.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

/**
 * The phone and the server must compute byte-identical asset ids; these expected values are
 * produced by {@code app/services/ai/scene_identity.py} and pinned here on purpose.
 */
public class SceneAssetKeyTest {

    @Test
    public void matches_the_server_side_pipeline() {
        assertEquals("c1450b48815305c9", SceneAssetKey.of("dog", 0, 0));
        assertEquals("2b05d419433b733e", SceneAssetKey.of("bank", 0, 0));
        assertEquals("9ea40cf55f5f61ad", SceneAssetKey.of("bank", 1, 0));
    }

    @Test
    public void normalises_case_and_spacing_only() {
        assertEquals(SceneAssetKey.of("dog", 0, 0), SceneAssetKey.of("  Dog ", 0, 0));
        assertEquals("dog", SceneAssetKey.normalize("  DOG "));
    }

    @Test
    public void excludes_page_text_and_separates_senses_and_variants() {
        assertNotEquals(SceneAssetKey.of("bank", 0, 0), SceneAssetKey.of("bank", 1, 0));
        assertNotEquals(SceneAssetKey.of("dog", 0, 0), SceneAssetKey.of("dog", 0, 1));
        assertNotEquals(SceneAssetKey.of("dog", 0, 0), SceneAssetKey.of("cat", 0, 0));
        assertEquals("bank#s1", SceneAssetKey.slotId("Bank ", 1));
    }

    @Test
    public void is_sixteen_lower_hex_characters_like_the_server_key() {
        String key = SceneAssetKey.of("resilient", 0, 2);
        assertEquals(16, key.length());
        assertEquals(key.toLowerCase(java.util.Locale.ROOT), key);
    }
}

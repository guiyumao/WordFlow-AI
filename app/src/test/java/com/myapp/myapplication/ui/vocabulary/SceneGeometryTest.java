package com.myapp.myapplication.ui.vocabulary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Portrait pictures must show their upper part; 1.7.0 anchored them the wrong way. */
public class SceneGeometryTest {

    @Test
    public void a_portrait_is_anchored_to_its_upper_third() {
        float[] place = SceneGeometry.place(900f, 1600f, 800f, 450f, 1f, 0f, 0f, 0f,
                SceneGeometry.focus(900f, 1600f));
        float scale = place[0];
        assertEquals(800f / 900f, scale, 0.001f);          // width fills the frame
        float visibleTop = -place[2];
        float slack = 1600f * scale - 450f;
        // The window sits in the upper part: at most a quarter of the crop is above it.
        assertTrue("top offset " + visibleTop + " of slack " + slack, visibleTop <= slack * 0.30f);
        assertTrue(visibleTop >= 0f);
    }

    @Test
    public void a_landscape_is_centred() {
        float[] place = SceneGeometry.place(1600f, 1000f, 800f, 450f, 1f, 0f, 0f, 0f,
                SceneGeometry.focus(1600f, 1000f));
        float scale = place[0];
        float slack = 1000f * scale - 450f;
        assertEquals(-slack / 2f, place[2], 0.5f);
        assertEquals(-(1600f * scale - 800f) / 2f, place[1], 0.5f);
    }

    @Test
    public void never_exposes_a_blank_edge_even_at_max_pan() {
        float[] place = SceneGeometry.place(900f, 1600f, 800f, 450f, 1.15f, 1f, 1f, 0.01f,
                SceneGeometry.focus(900f, 1600f));
        float slackX = 900f * place[0] - 800f;
        float slackY = 1600f * place[0] - 450f;
        assertTrue(place[1] <= 0f && place[1] >= -slackX);
        assertTrue(place[2] <= 0f && place[2] >= -slackY);
    }

    @Test
    public void focus_is_only_offset_for_tall_pictures() {
        assertEquals(SceneGeometry.FOCUS_PORTRAIT, SceneGeometry.focus(900f, 1600f), 0.0001f);
        assertEquals(SceneGeometry.FOCUS_DEFAULT, SceneGeometry.focus(1600f, 900f), 0.0001f);
        assertEquals(SceneGeometry.FOCUS_DEFAULT, SceneGeometry.focus(1000f, 1000f), 0.0001f);
    }

    @Test
    public void degenerate_input_is_not_a_crash() {
        assertEquals(1f, SceneGeometry.place(0f, 0f, 800f, 450f, 1f, 0f, 0f, 0f, 0.5f)[0], 0.0001f);
    }
}

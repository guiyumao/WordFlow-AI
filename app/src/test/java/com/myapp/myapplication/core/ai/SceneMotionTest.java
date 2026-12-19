package com.myapp.myapplication.core.ai;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** The generated camera move must be stable per scene and loop without a visible cut. */
public class SceneMotionTest {

    @Test public void sameFrameAlwaysProducesTheSameShot() {
        SceneMotion first = SceneMotion.of(17, "宿舍", "他把闹钟关掉。");
        SceneMotion again = SceneMotion.of(17, "宿舍", "他把闹钟关掉。");
        assertEquals(first.zoomFrom, again.zoomFrom, 0f);
        assertEquals(first.zoomTo, again.zoomTo, 0f);
        assertEquals(first.panFromX, again.panFromX, 0f);
        assertEquals(first.panToX, again.panToX, 0f);
        assertEquals(first.periodMs, again.periodMs);
        assertEquals(first.kind, again.kind);
    }

    @Test public void differentFramesMoveDifferently() {
        SceneMotion a = SceneMotion.of(3, "library");
        SceneMotion b = SceneMotion.of(4, "library");
        boolean differs = a.periodMs != b.periodMs || a.zoomTo != b.zoomTo
                || a.panFromX != b.panFromX || a.lightAngle != b.lightAngle;
        assertTrue("neighbouring scenes must not share one camera move", differs);
    }

    @Test public void movementStaysInsideSaneBounds() {
        for (int frame = 0; frame < 82; frame++) {
            SceneMotion motion = SceneMotion.of(frame, "test");
            assertTrue("period " + motion.periodMs,
                    motion.periodMs >= SceneMotion.MIN_PERIOD_MS && motion.periodMs <= SceneMotion.MAX_PERIOD_MS);
            assertTrue("zoom " + motion.zoomFrom, motion.zoomFrom >= 1.0f && motion.zoomFrom <= 1.3f);
            assertTrue("zoom " + motion.zoomTo, motion.zoomTo >= 1.0f && motion.zoomTo <= 1.3f);
            assertTrue("pan", Math.abs(motion.panFromX) <= 1f && Math.abs(motion.panToX) <= 1f);
            assertTrue("pan", Math.abs(motion.panFromY) <= 1f && Math.abs(motion.panToY) <= 1f);
            assertTrue("particles " + motion.particles, motion.particles > 0 && motion.particles < 40);
            assertTrue("vignette " + motion.vignette, motion.vignette > 0.1f && motion.vignette < 0.4f);
            assertTrue("light " + motion.lightStrength, motion.lightStrength > 0.05f && motion.lightStrength < 0.25f);
        }
    }

    @Test public void sceneWordsChooseTheAmbience() {
        assertEquals(SceneMotion.Kind.RAIN, SceneMotion.kindFor("洪水淹没了街道"));
        assertEquals(SceneMotion.Kind.RAIN, SceneMotion.kindFor("It is raining hard"));
        assertEquals(SceneMotion.Kind.SNOW, SceneMotion.kindFor("雪后的山谷"));
        assertEquals(SceneMotion.Kind.EMBER, SceneMotion.kindFor("篝火旁聊天"));
        assertEquals(SceneMotion.Kind.SHIMMER, SceneMotion.kindFor("harbor at night"));
        assertEquals(SceneMotion.Kind.SHIMMER, SceneMotion.kindFor("海边港口"));
        assertEquals(SceneMotion.Kind.DUST, SceneMotion.kindFor("图书馆自习"));
        assertEquals(SceneMotion.Kind.DUST, SceneMotion.kindFor((String[]) null));
    }

    @Test public void phaseLoopsSeamlessly() {
        SceneMotion motion = SceneMotion.of(9, "test");
        assertEquals(0f, motion.phase(0), 1e-4f);
        assertEquals(1f, motion.phase(motion.periodMs / 2), 1e-4f);
        assertEquals(0f, motion.phase(motion.periodMs), 1e-4f);
        float previous = -1f;
        for (int t = 0; t <= motion.periodMs / 2; t += 100) {
            float phase = motion.phase(t);
            assertTrue("phase monotonic in the first half at " + t, phase >= previous - 1e-4f);
            assertTrue("phase in range", phase >= 0f && phase <= 1.0001f);
            previous = phase;
        }
        // Out-of-range and negative clocks must not break the loop.
        assertEquals(motion.phase(100), motion.phase(motion.periodMs + 100), 1e-4f);
        assertEquals(motion.phase(100), motion.phase(-100 + motion.periodMs), 1e-4f);
    }

    @Test public void lightFadesInAndOutAndZoomStaysVisible() {
        SceneMotion motion = SceneMotion.of(21, "test");
        assertEquals(0f, motion.lightAlpha(0), 1e-4f);
        assertEquals(0f, motion.lightAlpha(1f), 1e-4f);
        assertTrue(motion.lightAlpha(0.5f) > 0.05f);
        assertEquals(-1f, motion.lightSweep(0f), 1e-4f);
        assertEquals(1f, motion.lightSweep(1f), 1e-4f);
        for (int i = 0; i <= 20; i++) {
            assertTrue(motion.zoom(i / 20f) >= 1.049f);
        }
        // Particles keep a stable layout so the scene does not flicker between redraws.
        assertEquals(motion.particleX(4), SceneMotion.of(21, "test").particleX(4), 0f);
        assertNotEquals(motion.particleX(4), motion.particleX(5), 0f);
    }
}

package com.myapp.myapplication.core.ai;

import java.util.Locale;
import java.util.Random;

/**
 * Turns one static scene panel into a looping "living picture".
 *
 * <p>The motion is generated, not authored: every frame gets a stable camera move
 * (push-in or pull-out plus a small pan), a light sweep and a kind of ambient particle
 * picked from the scene words. The same frame always produces the same motion, so the
 * picture is recognisable across sessions, and the phase loops seamlessly (cosine
 * ping-pong) so the loop point is invisible.
 *
 * <p>Pure Java on purpose: the numbers are unit tested on the JVM without a device.
 */
public final class SceneMotion {

    public enum Kind { DUST, RAIN, EMBER, SNOW, SHIMMER }

    /** Slow enough to read as a camera move, short enough to see the loop. */
    public static final int MIN_PERIOD_MS = 7000;
    public static final int MAX_PERIOD_MS = 13000;

    public final int frame;
    public final int periodMs;
    public final float zoomFrom;
    public final float zoomTo;
    public final float panFromX;
    public final float panFromY;
    public final float panToX;
    public final float panToY;
    public final int lightAngle;
    public final float lightStrength;
    public final float vignette;
    public final int particles;
    public final Kind kind;

    private SceneMotion(int frame, int periodMs, float zoomFrom, float zoomTo,
                        float panFromX, float panFromY, float panToX, float panToY,
                        int lightAngle, float lightStrength, float vignette,
                        int particles, Kind kind) {
        this.frame = frame;
        this.periodMs = periodMs;
        this.zoomFrom = zoomFrom;
        this.zoomTo = zoomTo;
        this.panFromX = panFromX;
        this.panFromY = panFromY;
        this.panToX = panToX;
        this.panToY = panToY;
        this.lightAngle = lightAngle;
        this.lightStrength = lightStrength;
        this.vignette = vignette;
        this.particles = particles;
        this.kind = kind;
    }

    /**
     * @param frame scene panel id, or any stable id for AI generated scenes
     * @param hints scene words (English sentence, Chinese translation, scene label); the
     *              first matching weather/light keyword decides the particle kind
     */
    public static SceneMotion of(int frame, String... hints) {
        long seed = frame * 0x9E3779B9L + 0x5DEECE66DL;
        Random random = new Random(seed);

        int period = MIN_PERIOD_MS + random.nextInt(MAX_PERIOD_MS - MIN_PERIOD_MS + 1);
        // Alternate push-in and pull-out so neighbouring scenes never move identically.
        boolean pushIn = random.nextBoolean();
        float span = 0.10f + random.nextFloat() * 0.06f;
        float zoomFrom = pushIn ? 1.05f : 1.05f + span;
        float zoomTo = pushIn ? 1.05f + span : 1.05f;

        float panRange = 0.55f;
        float panFromX = (random.nextFloat() * 2f - 1f) * panRange;
        float panFromY = (random.nextFloat() * 2f - 1f) * panRange * 0.6f;
        float panToX = -panFromX * (0.35f + random.nextFloat() * 0.4f);
        float panToY = (random.nextFloat() * 2f - 1f) * panRange;

        int lightAngle = 20 + random.nextInt(60) - 30;
        float lightStrength = 0.10f + random.nextFloat() * 0.10f;
        float vignette = 0.18f + random.nextFloat() * 0.10f;

        Kind kind = kindFor(hints);
        int particles = switch (kind) {
            case DUST -> 14 + random.nextInt(8);
            case RAIN -> 22 + random.nextInt(10);
            case SNOW -> 18 + random.nextInt(8);
            case EMBER -> 12 + random.nextInt(8);
            case SHIMMER -> 8 + random.nextInt(6);
        };

        return new SceneMotion(frame, period, zoomFrom, zoomTo, panFromX, panFromY,
                panToX, panToY, lightAngle, lightStrength, vignette, particles, kind);
    }

    /** Keywords are matched case-insensitively against the joined hints. */
    static Kind kindFor(String... hints) {
        if (hints == null) return Kind.DUST;
        StringBuilder joined = new StringBuilder();
        for (String hint : hints) {
            if (hint == null) continue;
            joined.append(' ').append(hint.toLowerCase(Locale.ROOT)).append(' ');
        }
        String text = joined.toString();
        if (containsAny(text, "雨", "洪水", "水灾", "暴风", "rain", "flood", "storm", "wet")) return Kind.RAIN;
        if (containsAny(text, "雪", "冬天", "snow", "winter")) return Kind.SNOW;
        if (containsAny(text, "篝火", "露营", "火光", "烧烤", "火焰", "fire", "campfire", "bbq", "burn")) return Kind.EMBER;
        if (containsAny(text, "海", "港", "湖", "河", "船", "水", "波", "sea", "ocean", "harbor", "harbour",
                "lake", "river", "boat", "wave", "beach", "reef")) return Kind.SHIMMER;
        return Kind.DUST;
    }

    private static boolean containsAny(String text, String... keys) {
        for (String key : keys) if (text.contains(key)) return true;
        return false;
    }

    /**
     * Smooth ping-pong in 0..1: starts and ends at 0 with zero velocity, peaks at 1.
     * A cycle can therefore repeat forever without a visible cut.
     */
    public float phase(long elapsedMs) {
        long mod = Math.floorMod(elapsedMs, (long) periodMs);
        double u = mod / (double) periodMs;
        return (float) ((1 - Math.cos(2 * Math.PI * u)) / 2);
    }

    public float zoom(float phase) {
        return zoomFrom + (zoomTo - zoomFrom) * phase;
    }

    public float panX(float phase) {
        return panFromX + (panToX - panFromX) * phase;
    }

    public float panY(float phase) {
        return panFromY + (panToY - panFromY) * phase;
    }

    /** Light band travels left to right while fading in and out of the loop. */
    public float lightSweep(float phase) {
        return -1f + 2f * phase;
    }

    public float lightAlpha(float phase) {
        return lightStrength * (float) Math.sin(Math.PI * phase);
    }

    /** Deterministic particle layout; the view only animates the vertical offset. */
    public float particleX(int index) {
        return new Random(frame * 131L + index * 17L).nextFloat();
    }

    public float particlePhase(int index) {
        return new Random(frame * 131L + index * 17L + 5L).nextFloat();
    }

    public float particleSize(int index) {
        Random random = new Random(frame * 131L + index * 17L + 11L);
        return 0.9f + random.nextFloat() * (kind == Kind.SHIMMER ? 2.4f : 2.0f);
    }
}

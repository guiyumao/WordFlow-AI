package com.myapp.myapplication.ui.vocabulary;

/**
 * Placement maths for a picture inside a rounded frame.
 *
 * <p>1.7.0 anchored tall pictures downwards ({@code -tall*0.26}), which shows the bottom of the
 * photo and cuts the head off a portrait — the exact opposite of what its comment promised.
 * This class keeps the arithmetic in one pure place so it can be tested without a device and
 * so the portrait bias always moves the picture <em>up</em> into view.</p>
 */
public final class SceneGeometry {

    /** Where the visible window sits inside a taller-than-frame picture. */
    public static final float FOCUS_PORTRAIT = 0.26f;
    public static final float FOCUS_DEFAULT = 0.5f;

    private SceneGeometry() {
    }

    public static float focus(float bitmapWidth, float bitmapHeight) {
        return bitmapWidth > 0 && bitmapHeight > bitmapWidth ? FOCUS_PORTRAIT : FOCUS_DEFAULT;
    }

    /**
     * @return {scale, dx, dy} for {@code canvas.drawBitmap} after scaling the bitmap.
     */
    public static float[] place(float bitmapWidth, float bitmapHeight,
                                float viewWidth, float viewHeight,
                                float zoom, float panX, float panY, float sway, float focus) {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return new float[]{1f, 0f, 0f};
        }
        float fill = Math.max(viewWidth / bitmapWidth, viewHeight / bitmapHeight);
        float scale = fill * (zoom <= 0 ? 1f : zoom);
        float slackX = Math.max(0f, bitmapWidth * scale - viewWidth);
        float slackY = Math.max(0f, bitmapHeight * scale - viewHeight);
        float dx = -(slackX / 2f) + (panX + sway) * (slackX / 2f);
        float dy = -slackY * clamp(focus);
        dy += panY * (slackY / 4f);
        // Never expose a blank edge: the window must stay inside the scaled bitmap.
        dy = Math.max(-slackY, Math.min(0f, dy));
        dx = Math.max(-slackX, Math.min(0f, dx));
        return new float[]{scale, dx, dy};
    }

    private static float clamp(float focus) {
        return Math.max(0f, Math.min(1f, focus));
    }
}

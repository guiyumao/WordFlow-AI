package com.myapp.myapplication.ui.vocabulary;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.*;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.myapp.myapplication.core.ai.SceneMotion;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Renders one scene panel with generated camera motion, a travelling light band and ambient
 * particles, so a still illustration reads as a short living shot.
 *
 * <p>Everything is driven by {@link SceneMotion}, which is deterministic per frame. The view
 * stops its clock when it is detached, hidden, paused or when the user turns motion off, so the
 * animation never burns battery in the background.
 */
public final class MotionSceneView extends View {

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint lightPaint = new Paint(Paint.DITHER_FLAG);
    private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignettePaint = new Paint(Paint.DITHER_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private final Path clip = new Path();

    private Bitmap bitmap;
    private SceneMotion motion;
    private int frame = -1;
    private String[] hints = new String[0];
    private boolean motionEnabled = true;
    private boolean paused;
    private boolean lightweight;
    private int cornerRadius;
    private int maxHeightPx;
    private long startedAt;
    private long lastDrawAt;
    private int widthPx, heightPx;
    private RadialGradient vignette;
    private int vignetteColor;
    private int lightColor;

    public MotionSceneView(Context context) {
        this(context, null);
    }

    public MotionSceneView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        bitmapPaint.setFilterBitmap(true);
        cornerRadius = ThemeManager.dp(context, 12);
        lightColor = 0xFFFFFFFF;
        if (attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs, new int[]{android.R.attr.maxHeight});
            maxHeightPx = a.getDimensionPixelSize(0, 0);
            a.recycle();
        }
    }

    /** Shows one atlas panel or the photo-backed frame, with generated motion. */
    public void setFrame(int frame, String... hints) {
        if (frame == this.frame && bitmap != null) {
            this.hints = hints == null ? new String[0] : hints;
            if (motion == null) motion = SceneMotion.of(frame, this.hints);
            invalidate();
            return;
        }
        this.frame = frame;
        this.hints = hints == null ? new String[0] : hints;
        this.motion = frame < 0 ? null : SceneMotion.of(frame, this.hints);
        bitmap = null;
        startedAt = 0;
        if (frame < 0) {
            setVisibility(GONE);
            invalidate();
            return;
        }
        LearnArt.load(getContext(), frame, loaded -> {
            if (frame != this.frame) return;
            bitmap = loaded;
            if (bitmap == null) {
                setVisibility(GONE);
                return;
            }
            setVisibility(VISIBLE);
            requestLayout();
            invalidate();
        });
    }

    /**
     * Shows a picture that did not come from the bundled atlas, for example the photo or
     * generated illustration fetched for one word. The seed keeps the camera move stable for
     * the same word across re-renders.
     */
    public void setImage(Bitmap bitmap, int seed, String... hints) {
        if (bitmap == null) {
            clear();
            return;
        }
        this.frame = 1_000_000 + Math.abs(seed % 100_000);
        this.hints = hints == null ? new String[0] : hints;
        this.motion = SceneMotion.of(this.frame, this.hints);
        this.bitmap = bitmap;
        startedAt = 0;
        setVisibility(VISIBLE);
        requestLayout();
        invalidate();
    }

    public void clear() {
        frame = -1;
        bitmap = null;
        motion = null;
        setVisibility(GONE);
        invalidate();
    }

    boolean hasImage() {
        return bitmap != null && !bitmap.isRecycled();
    }

    public int frame() {
        return frame;
    }

    public void setMotionEnabled(boolean enabled) {
        if (motionEnabled == enabled) return;
        motionEnabled = enabled;
        startedAt = 0;
        invalidate();
    }

    public boolean motionEnabled() {
        return motionEnabled;
    }

    /** Cheaper mode for thumbnails: no particles, no light band, 30 fps ceiling. */
    public void setLightweight(boolean lightweight) {
        this.lightweight = lightweight;
    }

    public void setCornerRadiusDp(float dp) {
        cornerRadius = ThemeManager.dp(getContext(), dp);
        clip.reset();
        invalidate();
    }

    /** Host activity must report its own lifecycle so the clock stops off screen. */
    public void setPaused(boolean paused) {
        if (this.paused == paused) return;
        this.paused = paused;
        if (!paused) {
            startedAt = 0;
            invalidate();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startedAt = 0;
    }

    @Override protected void onDetachedFromWindow() {
        startedAt = 0;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) startedAt = 0;
    }

    private boolean running() {
        return motion != null && bitmap != null && motionEnabled && !paused
                && isAttachedToWindow() && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) {
            width = getSuggestedMinimumWidth();
        }
        float aspect = bitmap == null ? 4f / 3f : bitmap.getWidth() / (float) bitmap.getHeight();
        int height = Math.round(width / Math.max(0.2f, aspect));
        if (maxHeightPx > 0) height = Math.min(height, maxHeightPx);
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        widthPx = w;
        heightPx = h;
        rect.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW);
        vignette = null;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (bitmap == null || motion == null) return;
        long now = SystemClock.uptimeMillis();
        if (startedAt == 0) startedAt = now;
        // Thumbnails redraw at ~30 fps: skip the frame and wait for the next vsync.
        if (lightweight && running() && now - lastDrawAt < 32) {
            postInvalidateOnAnimation();
            return;
        }
        lastDrawAt = now;
        long elapsed = now - startedAt;
        float phase = motion.phase(elapsed);

        int save = canvas.save();
        canvas.clipPath(clip);

        float sway = (float) Math.sin(elapsed / 1400.0) * (lightweight ? 0.004f : 0.010f);
        // Tall pictures are anchored towards their upper third so a face or a bottle neck stays
        // inside the 4:3 frame; SceneGeometry keeps that arithmetic testable off-device.
        float focus = SceneGeometry.focus(bitmap.getWidth(), bitmap.getHeight());
        float[] place = SceneGeometry.place(bitmap.getWidth(), bitmap.getHeight(), widthPx, heightPx,
                motion.zoom(phase), motion.panX(phase), motion.panY(phase), sway, focus);
        matrix.reset();
        matrix.setScale(place[0], place[0]);
        matrix.postTranslate(place[1], place[2]);
        canvas.drawBitmap(bitmap, matrix, bitmapPaint);

        if (!lightweight) {
            drawLight(canvas, motion, phase);
            drawParticles(canvas, motion, elapsed);
        }
        drawVignette(canvas, motion);
        canvas.restoreToCount(save);

        if (running()) postInvalidateOnAnimation();
    }

    private void drawLight(Canvas canvas, SceneMotion motion, float phase) {
        float alpha = motion.lightAlpha(phase);
        if (alpha <= 0.004f) return;
        float sweep = motion.lightSweep(phase);
        float band = widthPx * 0.42f;
        float center = widthPx * (0.5f + sweep * 0.55f);
        lightPaint.setShader(new LinearGradient(center - band, 0, center + band, heightPx * 0.6f,
                new int[]{withAlpha(lightColor, 0), withAlpha(lightColor, Math.round(255 * alpha)),
                        withAlpha(lightColor, 0)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        int save = canvas.save();
        canvas.rotate(motion.lightAngle, widthPx / 2f, heightPx / 2f);
        canvas.drawRect(-widthPx, -heightPx, widthPx * 2f, heightPx * 2f, lightPaint);
        canvas.restoreToCount(save);
    }

    private void drawParticles(Canvas canvas, SceneMotion motion, long elapsed) {
        int count = motion.particles;
        if (count <= 0) return;
        float unit = motion.periodMs / 1000f;
        for (int i = 0; i < count; i++) {
            float x = motion.particleX(i);
            float offset = motion.particlePhase(i);
            float size = motion.particleSize(i) * (getResources().getDisplayMetrics().density);
            float progress = ((elapsed / 1000f / unit) + offset) % 1f;
            float y;
            float alpha;
            switch (motion.kind) {
                case RAIN -> {
                    y = progress * 1.1f - 0.05f;
                    alpha = 0.20f;
                }
                case SNOW -> {
                    y = progress;
                    x = (x + 0.03f * (float) Math.sin(elapsed / 700.0 + i)) % 1f;
                    alpha = 0.30f;
                }
                case EMBER -> {
                    y = 1f - progress;
                    alpha = 0.16f + 0.22f * (float) Math.abs(Math.sin(elapsed / 180.0 + i));
                }
                case SHIMMER -> {
                    y = 0.45f + 0.35f * x;
                    alpha = 0.10f + 0.16f * (float) Math.abs(Math.sin(elapsed / 900.0 + i * 1.7));
                }
                default -> {
                    y = progress;
                    alpha = 0.14f;
                }
            }
            particlePaint.setColor(withAlpha(lightColor, Math.round(255 * Math.max(0f, Math.min(1f, alpha)))));
            canvas.drawCircle(x * widthPx, y * heightPx, size, particlePaint);
        }
    }

    private void drawVignette(Canvas canvas, SceneMotion motion) {
        int alpha = Math.round(255 * motion.vignette);
        if (vignette == null || vignetteColor != alpha) {
            vignetteColor = alpha;
            vignette = new RadialGradient(widthPx / 2f, heightPx / 2f,
                    Math.max(widthPx, heightPx) * 0.72f,
                    new int[]{0x00000000, withAlpha(0xFF000000, Math.round(alpha * 0.55f)),
                            withAlpha(0xFF000000, alpha)},
                    new float[]{0.55f, 0.82f, 1f}, Shader.TileMode.CLAMP);
            vignettePaint.setShader(vignette);
        }
        canvas.drawRect(0, 0, widthPx, heightPx, vignettePaint);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}

package com.myapp.myapplication.core.theme;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Theme-aware animated backdrop. Everything is drawn with pre-allocated paints and arrays;
 * the animator stops whenever the view is detached or not visible, so idle pages cost nothing.
 */
public class ThemeBackgroundView extends View {

    private static final int MAX_PARTICLES = 28;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[] px = new float[MAX_PARTICLES];
    private final float[] py = new float[MAX_PARTICLES];
    private final float[] pr = new float[MAX_PARTICLES];
    private final float[] pspeed = new float[MAX_PARTICLES];
    private final float[] pphase = new float[MAX_PARTICLES];

    private ThemePalette palette;
    private ThemeType type;
    private LinearGradient gradient;
    private RadialGradient glow;
    private ValueAnimator animator;
    private float progress;
    private int particleCount;
    private boolean motion;
    private boolean viewVisible = true;

    public ThemeBackgroundView(Context context) {
        this(context, null);
    }

    public ThemeBackgroundView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ThemeBackgroundView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
        palette = ThemeManager.palette(context);
        type = palette.type;
        motion = ThemeManager.backgroundMotionEnabled(context);
        randomizeParticles();
    }

    public void refreshTheme() {
        palette = ThemeManager.palette(getContext());
        type = palette.type;
        motion = ThemeManager.backgroundMotionEnabled(getContext());
        gradient = null;
        glow = null;
        randomizeParticles();
        invalidate();
    }

    private void randomizeParticles() {
        Random random = new Random(type.ordinal() * 7919L + 17L);
        particleCount = switch (type) {
            case TECH -> 26;
            case DREAM -> 20;
            case SAKURA -> 16;
            case FOREST -> 12;
            case INK -> 10;
            case LIGHT -> 6;
            default -> 0;
        };
        for (int i = 0; i < MAX_PARTICLES; i++) {
            px[i] = random.nextFloat();
            py[i] = random.nextFloat();
            pr[i] = 1f + random.nextFloat() * 2.6f;
            pspeed[i] = 0.25f + random.nextFloat() * 0.75f;
            pphase[i] = random.nextFloat() * 6.283f;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        int top = blend(palette.bg, palette.primary, 0.22f);
        int bottom = blend(palette.bg, Color.BLACK, type.dark ? 0.35f : 0.04f);
        gradient = new LinearGradient(0, 0, w * 0.35f, h, new int[]{top, palette.bg, bottom},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        glow = new RadialGradient(w * 0.82f, h * 0.12f, Math.max(w, h) * 0.55f,
                new int[]{ThemeManager.withAlpha(palette.accent, type.dark ? 58 : 34),
                        Color.TRANSPARENT},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        if (gradient == null) onSizeChanged(w, h, 0, 0);

        canvas.drawRect(0, 0, w, h, solid(palette.bg));
        paint.setShader(gradient);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        glowPaint.setShader(glow);
        canvas.drawRect(0, 0, w, h, glowPaint);
        glowPaint.setShader(null);

        switch (type) {
            case TECH -> drawTech(canvas, w, h);
            case DREAM -> drawDream(canvas, w, h);
            case SAKURA -> drawPetals(canvas, w, h, true);
            case FOREST -> drawForest(canvas, w, h);
            case LIGHT -> drawClouds(canvas, w, h);
            case INK -> drawInk(canvas, w, h);
            case PAPER -> drawPaper(canvas, w, h);
            case MONO -> drawMono(canvas, w, h);
        }
    }

    private void drawTech(Canvas canvas, int w, int h) {
        for (int i = 0; i < particleCount; i++) {
            float t = (py[i] + progress * pspeed[i]) % 1f;
            float x = (px[i] + 0.02f * (float) Math.sin(6.283f * (t + pphase[i]))) * w;
            float y = t * h;
            float twinkle = 0.35f + 0.55f * (float) Math.abs(Math.sin(6.283f * (t * 2f + pphase[i])));
            paint.setColor(ThemeManager.withAlpha(palette.accent,
                    Math.round(120 + twinkle * 110)));
            canvas.drawCircle(x, y, pr[i] * density(), paint);
        }
        paint.setColor(ThemeManager.withAlpha(palette.primary, 26));
        canvas.drawCircle(w * 0.12f, h * 0.72f, w * 0.42f, paint);
    }

    private void drawDream(Canvas canvas, int w, int h) {
        for (int i = 0; i < particleCount; i++) {
            float t = (py[i] + progress * pspeed[i] * 0.6f) % 1f;
            float x = (px[i] + 0.05f * (float) Math.sin(6.283f * (t + pphase[i]))) * w;
            float y = (1f - t) * h;
            float radius = pr[i] * density() * 3.2f;
            paint.setColor(ThemeManager.withAlpha(i % 2 == 0 ? palette.primaryEnd : palette.accent, 40));
            canvas.drawCircle(x, y, radius * 2.1f, paint);
            paint.setColor(ThemeManager.withAlpha(i % 2 == 0 ? palette.accent : palette.primary, 74));
            canvas.drawCircle(x, y, radius * 0.42f, paint);
        }
    }

    private void drawPetals(Canvas canvas, int w, int h, boolean pink) {
        int color = pink ? blend(palette.primary, Color.WHITE, 0.35f)
                : ThemeManager.withAlpha(palette.accent, 90);
        for (int i = 0; i < particleCount; i++) {
            float t = (py[i] + progress * pspeed[i] * 0.55f) % 1f;
            float x = (px[i] + 0.06f * (float) Math.sin(6.283f * (t + pphase[i]))) * w;
            float y = t * h;
            paint.setColor(ThemeManager.withAlpha(color, 150));
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate(pphase[i] * 57f + progress * 40f * pspeed[i]);
            canvas.drawOval(-pr[i] * density() * 2f, -pr[i] * density(),
                    pr[i] * density() * 2f, pr[i] * density(), paint);
            canvas.restore();
        }
    }

    private void drawForest(Canvas canvas, int w, int h) {
        paint.setColor(blend(palette.bg, palette.primary, 0.18f));
        path.reset();
        path.moveTo(0, h * 0.86f);
        float step = w / 4f;
        path.cubicTo(step * 0.7f, h * 0.76f, step * 1.3f, h * 0.95f, step * 2f, h * 0.86f);
        path.cubicTo(step * 2.8f, h * 0.74f, step * 3.3f, h * 0.94f, w, h * 0.83f);
        path.lineTo(w, h);
        path.lineTo(0, h);
        path.close();
        canvas.drawPath(path, paint);

        paint.setColor(ThemeManager.withAlpha(palette.primary, 22));
        path.reset();
        path.moveTo(0, h * 0.92f);
        path.cubicTo(w * 0.25f, h * 0.86f, w * 0.55f, h * 0.97f, w, h * 0.9f);
        path.lineTo(w, h);
        path.lineTo(0, h);
        path.close();
        canvas.drawPath(path, paint);

        for (int i = 0; i < particleCount; i++) {
            float t = (py[i] + progress * pspeed[i] * 0.4f) % 1f;
            float x = (px[i] + 0.015f * (float) Math.sin(6.283f * (t + pphase[i]))) * w;
            paint.setColor(ThemeManager.withAlpha(palette.accent, 80));
            canvas.drawCircle(x, (1f - t) * h * 0.72f, pr[i] * density() * 0.9f, paint);
        }
    }

    private void drawClouds(Canvas canvas, int w, int h) {
        for (int i = 0; i < particleCount; i++) {
            float x = (px[i] + progress * 0.06f * pspeed[i]) % 1.2f * w - w * 0.1f;
            float y = (0.08f + py[i] * 0.35f) * h;
            paint.setColor(ThemeManager.withAlpha(Color.WHITE, type.dark ? 26 : 165));
            canvas.drawCircle(x, y, 46 * density(), paint);
            canvas.drawCircle(x + 38 * density(), y + 8 * density(), 34 * density(), paint);
            canvas.drawCircle(x - 34 * density(), y + 10 * density(), 28 * density(), paint);
        }
    }

    private void drawInk(Canvas canvas, int w, int h) {
        for (int i = 0; i < particleCount; i++) {
            float t = (py[i] + progress * pspeed[i] * 0.35f) % 1f;
            float x = (px[i] + 0.03f * (float) Math.sin(6.283f * (t + pphase[i]))) * w;
            float y = (1f - t) * h;
            paint.setColor(ThemeManager.withAlpha(palette.primary, 18));
            canvas.drawCircle(x, y, pr[i] * density() * 5.5f, paint);
        }
        paint.setColor(ThemeManager.withAlpha(palette.accent, 10));
        canvas.drawCircle(w * 0.5f, h * 0.25f, w * 0.5f, paint);
    }

    private void drawPaper(Canvas canvas, int w, int h) {
        paint.setColor(ThemeManager.withAlpha(palette.stroke, 34));
        paint.setStrokeWidth(1f);
        float lineGap = 26 * density();
        for (float y = lineGap; y < h; y += lineGap) {
            canvas.drawLine(0, y, w, y, paint);
        }
        paint.setColor(ThemeManager.withAlpha(palette.primary, 8));
        canvas.drawCircle(w * 0.85f, h * 0.12f, w * 0.4f, paint);
    }

    private void drawMono(Canvas canvas, int w, int h) {
        paint.setColor(ThemeManager.withAlpha(palette.stroke, 26));
        paint.setStrokeWidth(1f);
        float gap = 44 * density();
        for (float y = gap; y < h; y += gap) {
            canvas.drawLine(gap, y, w - gap, y, paint);
        }
    }

    private Paint solid(int color) {
        paint.setShader(null);
        paint.setColor(color);
        return paint;
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private static int blend(int from, int to, float ratio) {
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * ratio);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * ratio);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * ratio);
        return Color.rgb(r, g, b);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        viewVisible = visibility == VISIBLE;
        updateAnimator();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        viewVisible = visibility == VISIBLE;
        updateAnimator();
    }

    private void updateAnimator() {
        if (!motion || !viewVisible || !isAttachedToWindow()) {
            stopAnimator();
            return;
        }
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(18_000L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(animation -> {
                progress = (float) animation.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else if (!animator.isStarted()) {
            animator.start();
        }
    }

    private void stopAnimator() {
        if (animator != null && animator.isStarted()) {
            animator.pause();
        }
    }
}

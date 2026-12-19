package com.myapp.myapplication.core.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Vector mock of the app rendered with a theme palette, so users can preview a theme on the
 * home / vocabulary / exam / AI dialogue layouts before applying it. No bitmaps required.
 */
public class ThemePreviewView extends View {

    public static final int MODE_HOME = 0;
    public static final int MODE_VOCAB = 1;
    public static final int MODE_EXAM = 2;
    public static final int MODE_AI = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private ThemePalette palette = null;
    private int mode = MODE_HOME;
    private boolean compact = false;

    public ThemePreviewView(Context context) {
        this(context, null);
    }

    public ThemePreviewView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ThemePreviewView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        palette = ThemeManager.palette(context);
    }

    public void setTheme(ThemeType type) {
        palette = ThemeManager.palette(getContext(), type);
        invalidate();
    }

    public void setMode(int mode) {
        this.mode = mode;
        invalidate();
    }

    public void setCompact(boolean compact) {
        this.compact = compact;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (palette == null) palette = ThemeManager.palette(getContext());
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        float radius = dp(compact ? 10 : 16);
        float d = getResources().getDisplayMetrics().density;

        rect.set(0, 0, w, h);
        paint.setShader(null);
        paint.setColor(palette.bg);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(new LinearGradient(0, 0, w, h,
                ThemeManager.withAlpha(palette.primary, 60), Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);

        float pad = w * (compact ? 0.07f : 0.06f);
        float top = h * 0.07f;
        drawHeader(canvas, pad, top, w, d);

        switch (mode) {
            case MODE_VOCAB -> drawVocab(canvas, pad, top + h * 0.13f, w, h, d);
            case MODE_EXAM -> drawExam(canvas, pad, top + h * 0.13f, w, h, d);
            case MODE_AI -> drawAi(canvas, pad, top + h * 0.13f, w, h, d);
            default -> drawHome(canvas, pad, top + h * 0.13f, w, h, d);
        }

        drawNav(canvas, w, h, d);
    }

    private void drawHeader(Canvas canvas, float x, float y, int w, float d) {
        paint.setColor(palette.textPrimary);
        rect.set(x, y, x + w * 0.34f, y + dp(compact ? 5 : 8));
        canvas.drawRoundRect(rect, dp(4), dp(4), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 170));
        rect.set(x, y + dp(compact ? 8 : 13), x + w * 0.24f, y + dp(compact ? 10 : 17));
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(ThemeManager.withAlpha(palette.accent, 70));
        rect.set(w - x - w * 0.18f, y, w - x, y + dp(compact ? 9 : 15));
        canvas.drawRoundRect(rect, dp(8), dp(8), paint);
    }

    private void drawHome(Canvas canvas, float x, float y, int w, int h, float d) {
        card(canvas, x, y, w - x * 2, h * 0.26f);
        paint.setColor(palette.accent);
        canvas.drawCircle(x + dp(16), y + dp(16), dp(7), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textPrimary, 220));
        rect.set(x + dp(28), y + dp(10), x + dp(72), y + dp(15));
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 160));
        rect.set(x + dp(28), y + dp(19), x + dp(64), y + dp(23));
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(palette.primary);
        rect.set(x + dp(10), y + dp(30), x + (w - x * 2) * 0.6f, y + dp(34));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);

        float cardW = (w - x * 2 - dp(8)) / 2f;
        card(canvas, x, y + h * 0.26f + dp(8), cardW, h * 0.16f);
        card(canvas, x + cardW + dp(8), y + h * 0.26f + dp(8), cardW, h * 0.16f);
        paint.setColor(ThemeManager.withAlpha(palette.accent, 150));
        canvas.drawCircle(x + dp(14), y + h * 0.26f + dp(20), dp(5), paint);
        paint.setColor(ThemeManager.withAlpha(palette.primary, 150));
        canvas.drawCircle(x + cardW + dp(22), y + h * 0.26f + dp(20), dp(5), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 120));
        rect.set(x + dp(10), y + h * 0.26f + dp(28), x + cardW - dp(8),
                y + h * 0.26f + dp(32));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        rect.set(x + cardW + dp(18), y + h * 0.26f + dp(28), x + cardW * 2 + dp(10),
                y + h * 0.26f + dp(32));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
    }

    private void drawVocab(Canvas canvas, float x, float y, int w, int h, float d) {
        paint.setColor(ThemeManager.withAlpha(palette.card, 235));
        paint.setStyle(Paint.Style.FILL);
        rect.set(x, y, w - x, y + dp(20));
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textHint, 150));
        rect.set(x + dp(10), y + dp(8), x + w * 0.45f, y + dp(12));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);

        float chipW = (w - x * 2 - dp(12)) / 4f;
        for (int i = 0; i < 4; i++) {
            paint.setColor(i == 0 ? palette.accent : ThemeManager.withAlpha(palette.card, 210));
            rect.set(x + i * (chipW + dp(4)), y + dp(26), x + i * (chipW + dp(4)) + chipW,
                    y + dp(40));
            canvas.drawRoundRect(rect, dp(7), dp(7), paint);
        }
        paint.setColor(palette.textPrimary);
        rect.set(x + dp(4), y + dp(52), x + w * 0.34f, y + dp(60));
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 150));
        rect.set(x + dp(4), y + dp(66), x + w * 0.26f, y + dp(71));
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 90));
        rect.set(x + dp(4), y + dp(78), w - x - dp(4), y + dp(82));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        paint.setColor(palette.primary);
        rect.set(x + dp(4), y + dp(92), x + (w * 0.3f), y + dp(104));
        canvas.drawRoundRect(rect, dp(7), dp(7), paint);
    }

    private void drawExam(Canvas canvas, float x, float y, int w, int h, float d) {
        paint.setColor(ThemeManager.withAlpha(palette.accent, 60));
        rect.set(w - x - dp(52), y, w - x, y + dp(14));
        canvas.drawRoundRect(rect, dp(7), dp(7), paint);
        card(canvas, x, y + dp(20), w - x * 2, h * 0.42f);
        paint.setColor(ThemeManager.withAlpha(palette.textPrimary, 210));
        rect.set(x + dp(9), y + dp(30), x + dp(60), y + dp(34));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textSecondary, 120));
        for (int i = 0; i < 3; i++) {
            rect.set(x + dp(9), y + dp(40 + i * 6), w - x - dp(30), y + dp(43 + i * 6));
            canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        }
        for (int i = 0; i < 3; i++) {
            paint.setColor(i == 1 ? ThemeManager.withAlpha(palette.primary, 70)
                    : ThemeManager.withAlpha(palette.card, 220));
            rect.set(x + dp(6), y + dp(60 + i * 15), w - x - dp(6), y + dp(71 + i * 15));
            canvas.drawRoundRect(rect, dp(6), dp(6), paint);
        }
        paint.setColor(palette.accent);
        rect.set(x + dp(6), y + dp(108), w - x - dp(6), y + dp(120));
        canvas.drawRoundRect(rect, dp(7), dp(7), paint);
    }

    private void drawAi(Canvas canvas, float x, float y, int w, int h, float d) {
        paint.setColor(palette.bubbleAi);
        rect.set(x, y, w * 0.68f, y + dp(h * 0.14f));
        canvas.drawRoundRect(rect, dp(9), dp(9), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textPrimary, 160));
        rect.set(x + dp(8), y + dp(8), w * 0.6f, y + dp(12));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        rect.set(x + dp(8), y + dp(14), w * 0.52f, y + dp(18));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);

        paint.setColor(palette.bubbleUser);
        rect.set(w * 0.34f, y + dp(h * 0.18f), w - x, y + dp(h * 0.3f));
        canvas.drawRoundRect(rect, dp(9), dp(9), paint);
        paint.setColor(ThemeManager.withAlpha(palette.textPrimary, 140));
        rect.set(w * 0.4f, y + dp(h * 0.22f), w - x - dp(8), y + dp(h * 0.25f));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);

        paint.setColor(palette.bubbleAi);
        rect.set(x, y + dp(h * 0.34f), w * 0.74f, y + dp(h * 0.44f));
        canvas.drawRoundRect(rect, dp(9), dp(9), paint);

        paint.setColor(ThemeManager.withAlpha(palette.card, 235));
        rect.set(x, y + dp(h * 0.52f), w - x, y + dp(h * 0.58f));
        canvas.drawRoundRect(rect, dp(12), dp(12), paint);
        paint.setColor(palette.primary);
        canvas.drawCircle(w - x - dp(14), y + dp(h * 0.55f), dp(8), paint);
    }

    private void card(Canvas canvas, float x, float y, float width, float height) {
        paint.setShader(new LinearGradient(x, y, x + width, y + height,
                ThemeManager.withAlpha(palette.card, 245),
                ThemeManager.withAlpha(palette.surface, 225), Shader.TileMode.CLAMP));
        rect.set(x, y, x + width, y + height);
        canvas.drawRoundRect(rect, dp(12), dp(12), paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(palette.stroke);
        canvas.drawRoundRect(rect, dp(12), dp(12), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawNav(Canvas canvas, int w, int h, float d) {
        float navH = h * 0.12f;
        paint.setColor(ThemeManager.withAlpha(palette.navBg, 240));
        rect.set(0, h - navH, w, h);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);
        for (int i = 0; i < 5; i++) {
            float cx = w * (0.1f + i * 0.2f);
            paint.setColor(i == 0 ? palette.accent
                    : ThemeManager.withAlpha(palette.textSecondary, 130));
            canvas.drawCircle(cx, h - navH / 2f, dp(3.2f), paint);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

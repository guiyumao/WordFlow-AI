package com.myapp.myapplication.core.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePalette;

import java.util.Random;

/**
 * Short-lived spark burst used after a successful check-in. It draws on the decor view layer,
 * reuses one paint, and removes itself when the animation ends so nothing leaks.
 */
public class ParticleBurstView extends View {

    private static final int COUNT = 18;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] angle = new float[COUNT];
    private final float[] distance = new float[COUNT];
    private final float[] size = new float[COUNT];
    private final int[] color = new int[COUNT];
    private final float centerX;
    private final float centerY;
    private float progress;
    private ValueAnimator animator;

    private ParticleBurstView(Context context, float centerX, float centerY, ThemePalette palette) {
        super(context);
        this.centerX = centerX;
        this.centerY = centerY;
        Random random = new Random();
        for (int i = 0; i < COUNT; i++) {
            angle[i] = (float) (Math.PI * 2 * i / COUNT + random.nextFloat() * 0.3);
            distance[i] = 60 + random.nextFloat() * 90;
            size[i] = 3 + random.nextFloat() * 4;
            color[i] = i % 3 == 0 ? palette.accent : (i % 3 == 1 ? palette.primary : palette.primaryEnd);
        }
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < COUNT; i++) distance[i] *= density;
    }

    /** Spawns the burst centered on the anchor view, on top of the activity window. */
    public static void burst(View anchor) {
        if (!ThemeManager.motionEnabled(anchor.getContext())) return;
        View root = anchor.getRootView();
        if (!(root instanceof ViewGroup group)) return;
        int[] anchorPos = new int[2];
        int[] rootPos = new int[2];
        anchor.getLocationOnScreen(anchorPos);
        root.getLocationOnScreen(rootPos);
        float cx = anchorPos[0] - rootPos[0] + anchor.getWidth() / 2f;
        float cy = anchorPos[1] - rootPos[1] + anchor.getHeight() / 2f;
        ParticleBurstView view = new ParticleBurstView(anchor.getContext(), cx, cy,
                ThemeManager.palette(anchor.getContext()));
        group.addView(view, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.start();
    }

    private void start() {
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(760);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            progress = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (getParent() instanceof ViewGroup group) group.removeView(ParticleBurstView.this);
            }
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float eased = 1f - (1f - progress) * (1f - progress);
        for (int i = 0; i < COUNT; i++) {
            float radius = distance[i] * eased;
            float x = centerX + (float) Math.cos(angle[i]) * radius;
            float y = centerY + (float) Math.sin(angle[i]) * radius + 38f * progress * progress;
            paint.setColor(color[i]);
            paint.setAlpha(Math.round(235 * (1f - progress)));
            canvas.drawCircle(x, y, size[i] * (1f - progress * 0.5f), paint);
        }
    }
}

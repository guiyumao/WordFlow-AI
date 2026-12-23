package com.myapp.myapplication.ui.home;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.ScrollView;

/**
 * Minimal pull-to-refresh ScrollView (no extra Gradle dependency).
 *
 * <p>When the content is already at the top and the finger moves down past the touch slop, the
 * gesture becomes a pull: {@link Listener#onPull(float, boolean)} reports progress 0..1 and whether
 * the release would trigger; {@link Listener#onRelease(boolean)} fires once on finger up.</p>
 */
public final class PullRefreshScrollView extends ScrollView {

    public interface Listener {
        void onPull(float progress, boolean armed);

        void onRelease(boolean trigger);
    }

    private final int touchSlop;
    private final float triggerPx;
    private Listener listener;
    private float startY;
    private boolean pulling;
    private float progress;

    public PullRefreshScrollView(Context context) {
        this(context, null);
    }

    public PullRefreshScrollView(Context context, AttributeSet attrs) {
        this(context, attrs, android.R.attr.scrollViewStyle);
    }

    public PullRefreshScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        triggerPx = 72f * getResources().getDisplayMetrics().density;
    }

    public void setListener(Listener value) {
        listener = value;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            startY = event.getY();
            pulling = false;
            progress = 0f;
        } else if (action == MotionEvent.ACTION_MOVE && !pulling && listener != null) {
            float dy = event.getY() - startY;
            if (dy > touchSlop && !canScrollVertically(-1)) {
                pulling = true;
                startY = event.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!pulling) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float dy = Math.max(0f, event.getY() - startY);
                progress = Math.min(1f, dy / (triggerPx * 2f));
                if (listener != null) listener.onPull(progress, progress >= 1f);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean trigger = event.getActionMasked() == MotionEvent.ACTION_UP && progress >= 1f;
                pulling = false;
                progress = 0f;
                getParent().requestDisallowInterceptTouchEvent(false);
                if (listener != null) listener.onRelease(trigger);
                return true;
            }
            default:
                return true;
        }
    }
}
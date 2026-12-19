package com.myapp.myapplication.core.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import com.myapp.myapplication.core.theme.ThemeManager;

public final class ProgressRingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int percent;
    public ProgressRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setPercent(0);
    }
    public void setPercent(int value) {
        percent = Math.max(0, Math.min(100, value));
        setContentDescription("今日目标完成 " + percent + "%");
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        var palette = ThemeManager.palette(getContext());
        float x = getWidth()/2f, y = getHeight()/2f, r = Math.min(x,y)*.86f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r*.14f);
        paint.setColor(palette.chartTrack);
        canvas.drawCircle(x,y,r,paint);
        paint.setColor(percent == 100 ? palette.success : palette.accent);
        canvas.drawArc(x-r,y-r,x+r,y+r,-90,3.6f*percent,false,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(r*.56f);
        paint.setColor(palette.textPrimary);
        canvas.drawText(percent+"%",x,y-(paint.ascent()+paint.descent())/2,paint);
    }
}

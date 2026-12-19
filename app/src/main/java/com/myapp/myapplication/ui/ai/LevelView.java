package com.myapp.myapplication.ui.ai;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.graphics.Canvas;
import android.graphics.Paint;
import com.myapp.myapplication.core.theme.ThemeManager;

/** Rolling RMS envelope, only visible when the recognizer supplies measurements. */
public final class LevelView extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] samples=new float[40];
    public LevelView(Context context,AttributeSet attrs) {
        super(context,attrs);
        pen.setColor(ThemeManager.palette(context).accent);
        pen.setStrokeCap(Paint.Cap.ROUND);
    }
    void reset(){java.util.Arrays.fill(samples,0);setVisibility(GONE);}
    void push(float db) {
        System.arraycopy(samples,1,samples,0,samples.length-1);
        samples[samples.length-1]=Math.min(1,Math.max(0,(db+2)/14f));
        setVisibility(VISIBLE);
        postInvalidateOnAnimation();
    }
    @Override protected void onDraw(Canvas canvas){
        float step=getWidth()/(float)samples.length,mid=getHeight()/2f;
        pen.setStrokeWidth(step*.38f);
        for(int i=0;i<samples.length;i++){
            float x=step*(i+.5f), amplitude=mid*.8f*samples[i];
            canvas.drawLine(x,mid-amplitude,x,mid+amplitude,pen);
        }
    }
}

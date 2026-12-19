package com.myapp.myapplication.core.ui;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.View;
import java.util.Random;

/** Original scalable artwork. Draw once per size or scene change. */
public final class SceneView extends View {
    public static final String[] NAMES = {"宇宙探索","科幻星环","星空银河","深海世界","森林山谷",
            "雨夜城市","安静图书馆","日落海岸","雪山晨曦","极简渐变"};
    private static final int[][] SKY = {
        {0xff080e28,0xff214681,0xff86e8ff},{0xff170d30,0xff5b3586,0xffffbb99},
        {0xff090d28,0xff343479,0xff92fff1},{0xff084762,0xff03283e,0xff53eee6},
        {0xff0a2936,0xff266760,0xffb5efcc},{0xff121630,0xff37335f,0xffef99a1},
        {0xff281629,0xff704639,0xffffd189},{0xff321e43,0xffac5454,0xffffc38d},
        {0xff12264b,0xff47769a,0xffffd9be},{0xff1b1941,0xff226577,0xff8dffe2}};
    private int scene;
    private Bitmap photo;
    private final RectF photoBounds = new RectF();
    private int shade;
    private android.animation.ObjectAnimator drift;

    public void setPhoto(Bitmap image) {
        photo = image;
        invalidate();
    }

    public void adjust(int brightness, int mask, int blur) {
        shade = Color.argb(Math.min(225, mask * 2 + Math.abs(brightness - 50)), 0, 8, 27);
        if (brightness > 50) shade = Color.argb(mask * 2, 0, 8, 27);
        light = Math.max(0, brightness - 50);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            float radius = blur * getResources().getDisplayMetrics().density;
            setRenderEffect(blur == 0 ? null : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
        invalidate();
    }

    private int light;

    public void motion(boolean enabled) {
        if (drift != null) drift.cancel();
        drift = null;
        setScaleX(1); setScaleY(1); setTranslationX(0);
        if (!enabled || !android.animation.ValueAnimator.areAnimatorsEnabled()
                || getContext().getSystemService(android.app.ActivityManager.class).isLowRamDevice()
                || getContext().getSystemService(android.os.PowerManager.class).isPowerSaveMode()) return;
        float shift = 6 * getResources().getDisplayMetrics().density;
        setScaleX(1.07f); setScaleY(1.07f);
        drift = android.animation.ObjectAnimator.ofFloat(this, TRANSLATION_X, -shift, shift);
        drift.setDuration(18000);
        drift.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        drift.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        drift.start();
    }

    @Override protected void onDetachedFromWindow() {
        motion(false);
        super.onDetachedFromWindow();
    }
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    public SceneView(Context context, AttributeSet attrs) { super(context,attrs); }
    public void select(int index) {
        scene = Math.max(0,Math.min(index,SKY.length-1));
        invalidate();
    }
    private void gradient(float h, int top, int bottom) {
        p.setShader(new LinearGradient(0,0,0,h,top,bottom,Shader.TileMode.CLAMP));
    }
    private void glow(Canvas c,float x,float y,float r,int color) {
        p.setShader(new RadialGradient(x,y,r,color,color & 0xffffff,Shader.TileMode.CLAMP));
        c.drawCircle(x,y,r,p);
        p.setShader(null);
    }
    @Override protected void onDraw(Canvas c) {
        float w=getWidth(), h=getHeight(), y=h*.61f;
        p.reset();
        p.setAntiAlias(true);
        if (photo != null) {
            float scale = Math.max(w / photo.getWidth(), h / photo.getHeight());
            float x = (w - photo.getWidth() * scale) / 2;
            float top = (h - photo.getHeight() * scale) / 2;
            p.setFilterBitmap(true);
            photoBounds.set(x, top, w-x, h-top);
            c.drawBitmap(photo, null, photoBounds, p);
            c.drawColor(0x88031023);
        } else {
            drawScene(c, w, h, y);
        }
        c.drawColor(Color.argb(light, 180, 213, 255));
        c.drawColor(shade);
    }

    private void drawScene(Canvas c, float w, float h, float y) {
        int[] colors=SKY[scene];
        Random rand=new Random(41);
        gradient(y,colors[0],colors[1]);
        c.drawPaint(p);
        glow(c,w*.72f,y,w*.73f,colors[2]);
        if(scene<=3) {
            p.setColor(Color.WHITE);
            for(int i=0;i<420;i++){
                float x=rand.nextFloat()*w;
                float sy=scene==2 ? (float)(y-.45*x+rand.nextGaussian()*.09*h) : rand.nextFloat()*h;
                p.setAlpha(35+rand.nextInt(180));
                c.drawCircle(x,sy,w*(.0006f+rand.nextFloat()*.002f),p);
            }
            if(scene<2) {
                float r=w*.24f, x=w*.69f;
                c.save();
                c.rotate(-21,x,y);
                p.setColor(colors[2]);
                c.drawCircle(x,y,r*1.015f,p);
                p.setShader(new RadialGradient(x-.4f*r,y+.4f*r,r*1.5f,colors[0],colors[1],Shader.TileMode.CLAMP));
                c.drawCircle(x,y+r*.02f,r,p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                for(int i=0;i<12;i++){
                    p.setColor(colors[2]); p.setAlpha(35+rand.nextInt(120));
                    p.setStrokeWidth(w*(i==3?.006f:.001f));
                    float a=r*(1.55f+.045f*i), b=a*.14f;
                    c.drawArc(x-a,y-b,x+a,y+b,-59,298,false,p);
                }
                p.setStyle(Paint.Style.FILL);
                c.restore();
            } else if(scene==3) {
                for(int i=0;i<22;i++){
                    float x=rand.nextFloat()*w;
                    p.setColor(0x1055ffff);
                    Path ray=new Path();
                    ray.moveTo(x,0); ray.lineTo(x+w*.09f,0); ray.lineTo(x-w*.5f,h*.86f);ray.close();
                    c.drawPath(ray,p);
                }
            }
        } else if(scene!=9) {
            p.setColor(colors[2]); c.drawCircle(w*.72f,y-h*.045f,w*.082f,p);
            for(int layer=0;layer<4;layer++){
                int ink=androidx.core.graphics.ColorUtils.blendARGB(colors[1],colors[0],.25f*(layer+1));
                float step=w/(scene==6?34:scene==8?7:18);
                float base=y+layer*h*.047f;
                Path ridge=new Path();ridge.moveTo(0,h);
                for(int i=0;i<=36;i++){
                    float x=i*step, top=base-rand.nextFloat()*h*.106f;
                    p.setColor(ink);
                    if(scene==5 || scene==6){
                        if(scene==6) top=base-rand.nextFloat()*h*.04f;
                        c.drawRect(x,top,x+step*.97f,h,p);
                        p.setColor(colors[2]);p.setAlpha(105);
                        if(scene==5) {
                            for(float k=top+step*.2f;k<base+step;k+=step*.4f)
                                if(rand.nextBoolean()) c.drawRect(x+step*.2f,k,x+step*.46f,k+step*.09f,p);
                        } else c.drawRect(x,top+step,x+step*.87f,top+step*1.3f,p);
                    } else if(scene==7){
                        c.drawRect(0,base,w,h,p);
                        p.setColor(colors[2]);p.setAlpha(100);
                        c.drawRect(w*.72f-rand.nextFloat()*w*.15f,base+i*3,w*.72f+rand.nextFloat()*w*.15f,base+i*3+1,p);
                    } else {
                        ridge.lineTo(x,top);
                        if(scene==4) {
                            ridge.lineTo(x+step*.5f,top-step*1.8f);
                            ridge.lineTo(x+step,top);
                        }
                    }
                }
                ridge.lineTo(w,h);ridge.close();p.setColor(ink);c.drawPath(ridge,p);
            }
            if(scene==5) {
                p.setColor(0x44b7dcff); p.setStrokeWidth(1.5f);
                for(int i=0;i<180;i++){
                    float x=rand.nextFloat()*w, t=rand.nextFloat()*h;
                    c.drawLine(x,t,x-w*.018f,t+h*.03f,p);
                }
            }
        }
        p.setShader(new LinearGradient(0,0,0,h,new int[]{0x50000a1a,0xbb000a1a,0x50000a1a,0xed00091b},
                new float[]{0,.49f,.63f,.85f},Shader.TileMode.CLAMP));
        c.drawPaint(p);p.setShader(null);
    }
}

package com.myapp.myapplication.ui.vocabulary;

import android.content.Context;
import android.graphics.*;
import android.widget.ImageView;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.ai.LessonArt;
import com.myapp.myapplication.core.learn.LearnLoop;

import java.util.function.Consumer;

public final class LearnArt {
    private static final int[] SHEETS={R.raw.lesson_art_0,R.raw.lesson_art_1,R.raw.lesson_art_2,R.raw.lesson_art_3,R.raw.learn_art};
    private static final android.util.LruCache<Integer,Bitmap> cache=new android.util.LruCache<>(8);

    static void bind(ImageView view, LearnLoop.Card c){
        var lesson=c.senseTask()?c.sense.lesson:c.lesson;
        int art=c.senseTask()?c.sense.art:c.art;
        int frame=lesson==null ? (art<0?-1:64+art) : LessonArt.frame(lesson,c.senseTask()?c.sense.alternate:c.second);
        showFrame(view,frame);
    }

    public static void showFrame(ImageView view,int frame){
        view.setTag(frame);
        view.setVisibility(ImageView.INVISIBLE);
        if(frame<0 || frame>80){view.setVisibility(ImageView.GONE);return;}
        var app=(WordFlowApp)view.getContext().getApplicationContext();
        var pool=app.getAppExecutors();
        pool.diskIO().execute(()->{
            Bitmap bitmap=loadSync(app,frame);
            if(bitmap==null) return;
            pool.mainThread().execute(()->{
                if(!Integer.valueOf(frame).equals(view.getTag()))return;
                view.setImageBitmap(bitmap);
                view.setVisibility(ImageView.VISIBLE);
            });
        });
    }

    /**
     * Decodes one panel on the calling thread (disk IO). Frame 80 is the photo-backed park
     * scene, 0..79 are the five atlases in reading order.
     */
    private static Bitmap loadSync(Context context,int frame){
        Bitmap bitmap=cache.get(frame);
        if(bitmap!=null) return bitmap;
        if(frame==LessonArt.DOG_PARK_FRAME){
            bitmap=BitmapFactory.decodeResource(context.getResources(),R.drawable.scene_dog_park);
            if(bitmap!=null) cache.put(frame,bitmap);
            return bitmap;
        }
        if(frame<0||frame>=SHEETS.length*16) return null;
        try(var stream=context.getResources().openRawResource(SHEETS[frame/16])){
            var decoder=BitmapRegionDecoder.newInstance(stream,false);
            if(decoder==null) return null;
            try {
                int w=decoder.getWidth()/4,h=decoder.getHeight()/4,x=frame%4*w,y=frame/4%4*h;
                bitmap=decoder.decodeRegion(new Rect(x+5,y+5,x+w-5,y+h-5),null);
                if(bitmap==null) return null;
                cache.put(frame,bitmap);
            } finally {decoder.recycle();}
        } catch(java.io.IOException | RuntimeException ignored){return null;}
        return bitmap;
    }

    /** Bitmap for one panel, delivered on the main thread; used by the motion renderer. */
    public static void load(Context context,int frame,Consumer<Bitmap> done){
        if(frame<0||frame>80){done.accept(null);return;}
        var app=(WordFlowApp)context.getApplicationContext();
        var pool=app.getAppExecutors();
        pool.diskIO().execute(()->{
            Bitmap bitmap=loadSync(app,frame);
            pool.mainThread().execute(()->done.accept(bitmap));
        });
    }
}

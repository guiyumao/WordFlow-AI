package com.myapp.myapplication.ui.vocabulary;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.learn.*;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.repository.QuestStore;
import java.util.*;

public final class QuestActivity extends AppCompatActivity {
    private WordFlowApp app;
    private QuestStore store;
    private PictureQuest q;
    private MemoryLesson[] lessons;
    private TtsHelper voice;
    private ScrollView scroll;
    private LinearLayout body;
    private int ink,muted,accent;
    private boolean map=true;
    private int generation;
    private boolean motion=true;
    private final java.util.ArrayList<MotionSceneView> moving=new java.util.ArrayList<>();
    private int dp(int x){return ThemeManager.dp(this,x);}
    private int color(int id){return ThemeManager.color(this,id);}

    @Override protected void onCreate(Bundle state){
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        app=(WordFlowApp)getApplication();
        voice=new TtsHelper(this);
        ink=color(R.attr.wfTextPrimary);muted=color(R.attr.wfTextSecondary);accent=color(R.attr.wfAccent);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(color(R.attr.wfBg));
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(15),dp(6),dp(15),dp(28));
        scroll.addView(body);
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll,(v,insets)->{
            var p=insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(p.left,p.top,p.right,p.bottom);
            return insets;
        });
        map=state==null||state.getBoolean("map",true);
        label(body,"正在准备图卡…",17,muted);
    }
    @Override protected void onResume(){
        super.onResume();
        for(var view:moving)view.setPaused(false);
        if(!map&&q!=null)return;
        int token=++generation;
        app.getAppExecutors().diskIO().execute(()->{
            var loaded=new QuestStore(app.getDatabase());
            var library=LearnContent.library(app);
            boolean enabled=com.myapp.myapplication.data.repository.SceneMotionStore.enabledSync(app.getDatabase());
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()||generation!=token)return;
                lessons=library;store=loaded;q=store.quest;
                motion=enabled
                        && ThemeManager.motionEnabled(this);
                if(library.length<31){label(body,"图卡加载失败，请重新进入",17,ink);return;}
                render();
            });
        });
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("map",map);
        super.onSaveInstanceState(state);
    }
    @Override protected void onPause(){
        voice.stop();
        for(var view:moving)view.setPaused(true);
        super.onPause();
    }
    @Override protected void onDestroy(){voice.shutdown();super.onDestroy();}
    private void save(){
        var snapshot=store.snapshot();
        var db=app.getDatabase();
        app.getAppExecutors().diskIO().execute(()->{
            try{db.userSettingDao().upsert(snapshot);}
            catch(RuntimeException ex){runOnUiThread(()->Toast.makeText(app,"闯关进度保存失败",Toast.LENGTH_LONG).show());}
        });
    }
    private LinearLayout row(){
        var r=new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        var p=new LinearLayout.LayoutParams(-1,-2);
        p.setMargins(0,dp(4),0,dp(4));
        body.addView(r,p);
        return r;
    }
    private TextView label(LinearLayout parent,String value,int size,int tint){
        TextView text=new TextView(this);
        text.setText(value);text.setTextSize(size);text.setTextColor(tint);
        text.setGravity(Gravity.CENTER_VERTICAL);
        if(size>=19)text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setPadding(dp(5),dp(4),dp(5),dp(4));
        parent.addView(text,parent.getOrientation()==LinearLayout.VERTICAL?-1:-2,-2);
        return text;
    }
    private TextView button(LinearLayout r,String value,boolean primary,Runnable run){
        var t=label(r,value,16,primary?color(R.attr.wfOnPrimary):ink);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(ThemeManager.pill(this,color(primary?R.attr.wfPrimary:R.attr.wfCard),0));
        t.setOnClickListener(v->run.run());
        var p=new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(3),0,dp(3),0);
        t.setLayoutParams(p);
        return t;
    }
    private void render(){
        voice.stop();body.removeAllViews();scroll.scrollTo(0,0);moving.clear();
        var top=row();
        var back=label(top,map?"‹  首页":"‹  关卡",16,accent);
        back.setMinHeight(dp(48));
        back.setOnClickListener(v->{if(map)finish();else{map=true;render();}});
        var title=label(top,map?"看图闯关":"第 "+(q.level+1)+" 关  ·  "+PictureQuest.NAMES[q.level],17,ink);
        title.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(!map){
            var toggle=label(top,motion?"动态 开":"动态 关",13,accent);
            toggle.setContentDescription("切换动态场景");
            toggle.setOnClickListener(v->toggleMotion());
        }
        if(map)dashboard();else if(q.report)report();else play();
    }
    private void toggleMotion(){
        motion=!motion;
        var db=app.getDatabase();
        boolean value=motion;
        app.getAppExecutors().diskIO().execute(()->com.myapp.myapplication.data.repository.SceneMotionStore.set(db,value));
        render();
        Toast.makeText(this,motion?"动态场景已开启":"已切换为静态图",Toast.LENGTH_SHORT).show();
    }
    private MotionSceneView scene(int frame,boolean lightweight,String... hints){
        var view=new MotionSceneView(this);
        view.setLightweight(lightweight);
        view.setCornerRadiusDp(lightweight?8:12);
        view.setMotionEnabled(motion);
        view.setFrame(frame,hints);
        moving.add(view);
        return view;
    }
    private void start(int i){
        q.start(i,System.nanoTime());
        save();map=false;render();
    }
    private void route(){
        switch(q.suggest(store.due,store.misses,store.fresh)){
            case REVIEW -> startActivity(WordStudyActivity.newIntent(this,store.pack,true));
            case LEARN -> startActivity(WordStudyActivity.newIntent(this,store.pack,false));
            case SPELL -> startActivity(new Intent(this,DictationActivity.class).putExtra("retryMisses",true)
                    .putExtra("pack",store.pack).putExtra("title",store.pack+" · 听写错词"));
            case RESUME -> {map=false;render();}
            default -> start(q.next());
        }
    }
    private void dashboard(){
        var today=DayKeys.today();
        label(body,"★ "+q.total()+" / 24     连续闯关 "+q.streak(today)+" 天",22,ink);
        var heat=row();
        for(int i=13;i>=0;i--){
            String date=today.minusDays(i).toString();
            int n=q.days.getOrDefault(date,0);
            var day=new View(this);
            var bg=new GradientDrawable();
            bg.setCornerRadius(dp(4));
            bg.setColor(n==0?color(R.attr.wfStroke):ThemeManager.withAlpha(accent,Math.min(255,110+45*n)));
            day.setBackground(bg);
            String detail=date+"  通关 "+n+" 次";
            day.setContentDescription(detail);
            day.setOnClickListener(v->Toast.makeText(this,detail,Toast.LENGTH_SHORT).show());
            var p=new LinearLayout.LayoutParams(0,dp(18),1);p.setMargins(dp(2),0,dp(2),0);
            heat.addView(day,p);
        }
        label(body,"近 14 天通关记录 · 最右侧为今天",12,muted);
        int target=q.mission(today);
        save();
        boolean won=q.dailyWins.containsKey(today.toString());
        label(body,"今日挑战  ·  "+PictureQuest.NAMES[target]+"    "+q.points+" 积分",16,ink);
        label(body,"每日首次完成指定关得 10 分，连续闯关每天加 2 分，最多加 14 分。",13,muted);
        button(row(),won?"今日已领取 +"+q.dailyWins.get(today.toString())+" 分 · 再练":"挑战第 "+(target+1)+" 关",!won,()->{
            if(q.queue.isEmpty())start(target);
            else{Toast.makeText(this,"先完成进行中的关卡",Toast.LENGTH_SHORT).show();map=false;render();}
        });
        label(body,"今日推荐  /  "+store.pack,14,accent);
        label(body,store.reason(),19,ink);
        String cta=switch(q.suggest(store.due,store.misses,store.fresh)){
            case REVIEW -> "开始复习";case RESUME -> "继续闯关";case SPELL -> "重练听写错词";
            case LEARN -> "学习新词";case REPAIR -> q.total()==24?"回顾第一关":"挑战三星";case EXPLORE -> "开始闯关";};
        button(row(),cta+"  ›",true,this::route);
        label(body,"场景路线   ·   31 组搭配",18,ink);
        for(int i=0;i<8;i++){
            final int level=i;
            var tile=row();
            tile.setBackground(ThemeManager.glassCard(this,16));
            tile.setPadding(dp(9),dp(9),dp(9),dp(9));
            var art=new ImageView(this);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(art,dp(70),dp(64));
            LearnArt.showFrame(art,PictureQuest.LEVELS[i][0]*2);
            var column=new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(dp(6),0,0,0);
            tile.addView(column,new LinearLayout.LayoutParams(0,-2,1));
            label(column,"0"+(i+1)+"   "+PictureQuest.NAMES[i],16,ink);
            boolean running=!q.queue.isEmpty()&&q.level==i;
            int count=PictureQuest.LEVELS[i].length*2;
            label(column,running?"继续 · 剩 "+q.queue.size()+" 题":q.stars[i]>0?
                "最佳 "+q.best[i]+" / "+count+"   "+"★★★".substring(0,q.stars[i]):count+" 题 · 看图与填空",14,muted);
            label(tile,!q.open(i)?"待解锁":running?"继续 ›":"进入 ›",13,q.open(i)?accent:muted);
            tile.setOnClickListener(v->{
                if(!q.open(level)){Toast.makeText(this,"完成上一关后解锁",Toast.LENGTH_SHORT).show();return;}
                if(!q.queue.isEmpty()){
                    if(!running){Toast.makeText(this,"请先完成第 "+(q.level+1)+" 关",Toast.LENGTH_SHORT).show();return;}
                    map=false;render();
                }else start(level);
            });
        }
        label(body,"每组先看图，再换场景填空。错题会在本关末尾重现。通关得一星，首答正确率达到 75% 得两星，全对得三星。星数按最高成绩累计。",14,muted);
    }

    private void answer(int choice){
        if(q.picked!=-1)return;
        q.choose(choice);save();render();
    }
    private void speak(String value){
        if(!voice.speakUs(value))Toast.makeText(this,"英语语音暂不可用",Toast.LENGTH_SHORT).show();
    }
    private void play(){
        var lesson=lessons[q.correct()];
        boolean second=q.current()%2==1;
        String sentence=second?lesson.second:lesson.first;
        boolean revealed=q.picked!=-1;
        label(body,(second?"换个场景填空":"根据例句选图")+"     ·     剩余 "+q.queue.size()+" 题",14,accent);
        if(!second&&!revealed){
            label(body,lesson.phrase,24,ink);
            label(body,sentence,17,ink);
            var options=q.options();
            LinearLayout group=null;
            for(int i=0;i<options.size();i++){
                if(i%2==0)group=row();
                int option=options.get(i);
                // Thumbnails move too, but in the lightweight mode (no light band or particles).
                var art=scene(option*2,true,lessons[option].scene);
                var p=new LinearLayout.LayoutParams(0,dp(138),1);
                p.setMargins(dp(4),0,dp(4),0);
                group.addView(art,p);
                art.setContentDescription("图 "+(i+1)+" · "+lessons[option].scene);
                art.setOnClickListener(v->answer(option));
            }
            button(row(),"▶  听例句",false,()->speak(sentence));
            return;
        }
        var scene=scene(q.current(),false,lesson.scene,sentence,lesson.phrase);
        scene.setContentDescription(second?"迁移场景":"例句场景");
        body.addView(scene,-1,dp(184));
        if(!revealed){
            label(body,MemoryLesson.mask(sentence,lesson.phrase),19,ink);
            for(int option:q.options())button(row(),lessons[option].phrase,false,()->answer(option));
            return;
        }
        boolean right=q.picked==q.correct();
        label(body,right?"✓  答对了":"本题稍后再练 · 你选了 "+lessons[q.picked].phrase,15,right?accent:color(R.attr.wfWarning));
        label(body,lesson.phrase,23,ink);
        label(body,lesson.meaning,16,accent);
        label(body,sentence,17,ink);
        label(body,second?lesson.secondZh:lesson.firstZh,15,muted);
        label(body,lesson.tip,14,muted);
        var controls=row();
        button(controls,"▶  朗读",false,()->speak(sentence));
        button(controls,right&&q.queue.size()==1?"查看奖励":"继续",true,()->{
            q.advance(DayKeys.today());save();render();
        });
    }
    private void report(){
        var reward=label(body,"★★★".substring(0,q.earned)+"☆☆☆".substring(q.earned),38,accent);
        reward.setGravity(Gravity.CENTER);
        reward.setScaleX(.8f);reward.setScaleY(.8f);
        reward.animate().scaleX(1).scaleY(1).setDuration(260).start();
        label(body,"第 "+(q.level+1)+" 关完成",24,ink);
        if(q.lastReward>0)label(body,"今日挑战达成  +"+q.lastReward+" 积分",18,accent);
        label(body,"首答正确 "+q.score()+" / "+q.size()+"    新增 "+q.bonus+" 星    共 "+q.total()+" / 24",16,muted);
        label(body,"连续闯关 "+q.streak(DayKeys.today())+" 天  ·  "+(q.total()==24?"全线三星":q.level<7?"可进入 "+PictureQuest.NAMES[q.level+1]:"已走完全部路线"),15,accent);
        for(int i:PictureQuest.LEVELS[q.level]){
            var l=lessons[i];
            label(body,l.phrase+"   ·   "+l.meaning,16,ink).setOnClickListener(v->speak(l.phrase));
        }
        if(q.level<7)button(row(),"进入下一关",true,()->start(q.level+1));
        button(row(),"再练本关",false,()->start(q.level));
        button(row(),"返回路线",false,()->{map=true;render();});
    }
}

package com.myapp.myapplication.ui.vocabulary;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.learn.StoryBook;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import java.util.*;

public final class StoryActivity extends AppCompatActivity {
    private WordFlowApp app;
    private String pack;
    private TtsHelper voice;
    private ScrollView scroll;
    private LinearLayout body;
    private int ink,accent,muted;
    private int id=StoryBook.daily(DayKeys.today().toEpochDay());
    private int translated, cursor=-1, missed, picked=-1;
    private int[] order={0,1,2,3};
    private long seed;
    private StoryBook story(){return StoryBook.ALL[id];}
    private int dp(int x){return ThemeManager.dp(this,x);}
    private int color(int x){return ThemeManager.color(this,x);}

    @Override protected void onCreate(Bundle saved){
        ThemeManager.apply(this);
        super.onCreate(saved);
        WindowCompat.enableEdgeToEdge(getWindow());
        app=(WordFlowApp)getApplication();
        pack=getIntent().getStringExtra("pack");
        voice=new TtsHelper(this);
        ink=color(R.attr.wfTextPrimary);
        accent=color(R.attr.wfAccent);
        muted=color(R.attr.wfTextSecondary);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(color(R.attr.wfBg));
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18),dp(8),dp(18),dp(30));
        scroll.addView(body);
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll,(v,insets)->{
            var pad=insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(pad.left,pad.top,pad.right,pad.bottom);
            return insets;
        });
        if(saved!=null){
            id=saved.getInt("id");
            translated=saved.getInt("translated");
            cursor=saved.getInt("cursor");
            missed=saved.getInt("missed");
            picked=saved.getInt("picked");
            order=saved.getIntArray("order");
            seed=saved.getLong("seed");
        }
        render();
        if(saved!=null)scroll.post(()->scroll.scrollTo(0,saved.getInt("scroll")));
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("id",id);
        out.putInt("translated",translated);
        out.putInt("cursor",cursor);
        out.putInt("missed",missed);
        out.putInt("picked",picked);
        out.putIntArray("order",order);
        out.putLong("seed",seed);
        out.putInt("scroll",scroll.getScrollY());
    }
    private LinearLayout row(){
        var r=new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(r,-1,-2);
        return r;
    }
    private Button action(LinearLayout row,String title,boolean primary,Runnable click){
        Button b=new androidx.appcompat.widget.AppCompatButton(this);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextSize(15);
        b.setMinHeight(dp(50));
        b.setTextColor(primary?color(R.attr.wfOnPrimary):ink);
        b.setBackgroundTintList(ColorStateList.valueOf(color(primary?R.attr.wfPrimary:R.attr.wfCard)));
        b.setOnClickListener(v->click.run());
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        return b;
    }
    private TextView text(CharSequence s,int size,int tint){
        TextView t=new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(tint);
        t.setLineSpacing(dp(4),1);
        t.setPadding(dp(4),dp(7),dp(4),dp(7));
        if(size>=23)t.setTypeface(Typeface.DEFAULT_BOLD);
        body.addView(t,-1,-2);
        return t;
    }
    private void speak(String sentence){
        if(!voice.speakUs(sentence))Toast.makeText(this,voice.isUnavailable()?"请先安装英语语音包":"语音准备中，请稍后再试",Toast.LENGTH_SHORT).show();
    }
    private void render(){
        voice.stop();
        body.removeAllViews();
        scroll.scrollTo(0,0);
        var top=row();
        action(top,"‹ 返回",false,()->{if(cursor<0)finish();else{cursor=-1;render();}});
        action(top,"全部短篇",false,this::shelf);
        if(cursor<0)read();
        else if(cursor<order.length)question();
        else report();
    }
    private void shelf(){
        var scores=new String[StoryBook.ALL.length];
        app.getAppExecutors().diskIO().execute(()->{
            for(int i=0;i<scores.length;i++){
                var s=app.getDatabase().userSettingDao().getByKeySync("story.best."+i);
                scores[i]=StoryBook.ALL[i].title+(s==null?"":"    "+s.value+"/4");
            }
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("图文精读 · 最佳成绩")
                    .setSingleChoiceItems(scores,id,(dialog,index)->{
                        dialog.dismiss();
                        id=index;cursor=-1;translated=0;render();
                    }).setNegativeButton("取消",null).show();
            });
        });
    }
    private void read(){
        var art=new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setContentDescription(story().title+"场景插画");
        body.addView(art,-1,dp(160));
        LearnArt.showFrame(art,story().frame);
        text(story().topic+"    /    "+(id+1)+" · "+StoryBook.ALL.length,14,accent);
        text(story().title,25,ink);
        var tools=row();
        action(tools,"▶  全文",false,()->{
            var s=new StringBuilder();
            for(var l:story().lines)s.append(l.en).append(" ");
            speak(s.toString());
        });
        action(tools,"加入 4 词",false,()->saveWords(15));
        action(tools,"去填空",true,()->quiz(15));
        text("点亮色单词查义，点句子看译文",13,muted);
        for(int i=0;i<4;i++){
            var l=story().lines.get(i);
            final int bit=1<<i;
            var s=new SpannableString(l.en);
            int start=l.en.indexOf(l.answer);
            int end=start+l.answer.length();
            TextView sentence=text("",18,ink);
            TextView zh=text(l.zh,15,muted);
            zh.setVisibility((translated&bit)!=0?View.VISIBLE:View.GONE);
            Runnable toggle=()->{
                translated^=bit;
                zh.setVisibility((translated&bit)!=0?View.VISIBLE:View.GONE);
            };
            span(s,0,start,ink,toggle);
            span(s,start,end,accent,()->lookup(l.answer));
            span(s,end,s.length(),ink,toggle);
            sentence.setText(s);
            sentence.setMovementMethod(LinkMovementMethod.getInstance());
            sentence.setOnLongClickListener(v->{speak(l.en);return true;});
            View divider=new View(this);
            divider.setBackgroundColor(color(R.attr.wfDivider));
            body.addView(divider,-1,dp(1));
        }
        text("长按句子可单独朗读",13,muted);
        action(row(),"原句填空  ·  4 题",true,()->quiz(15));
    }
    private void span(SpannableString s,int from,int to,int tint,Runnable click){
        if(from>=to)return;
        s.setSpan(new ClickableSpan(){
            @Override public void onClick(View v){click.run();}
            @Override public void updateDrawState(TextPaint p){
                p.setColor(tint);
                p.setFakeBoldText(tint==accent);
                p.setUnderlineText(tint==accent);
            }
        },from,to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private void lookup(String word){
        app.getAppExecutors().diskIO().execute(()->{
            var dao=app.getDatabase().wordDao();
            Long key=dao.findWordIdByText(word);
            var detail=key==null?null:dao.getWordDetailSync(key);
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||detail==null)return;
                StringBuilder meanings=new StringBuilder();
                for(var s:detail.senses)meanings.append(s.pos).append("  ").append(s.meaningZh).append("\n");
                new AlertDialog.Builder(this).setTitle(word).setMessage(meanings.toString().trim())
                    .setPositiveButton("看详情",(d,i)->startActivity(WordDetailActivity.newIntent(this,key,pack)))
                    .setNeutralButton("发音",(d,i)->speak(word)).setNegativeButton("关闭",null).show();
            });
        });
    }
    private void saveWords(int mask){
        var item=story();
        app.getAppExecutors().diskIO().execute(()->{
            List<Long> ids=new ArrayList<>();
            for(int i=0;i<4;i++)if((mask&(1<<i))!=0){
                Long key=app.getDatabase().wordDao().findWordIdByText(item.lines.get(i).answer);
                if(key!=null)ids.add(key);
            }
            app.getVocabularyRepository().collectReadingWords(ids,pack,()->
                Toast.makeText(app,ids.size()+" 个重点词已在单词本中",Toast.LENGTH_SHORT).show());
        });
    }
    private void quiz(int mask){
        order=new int[Integer.bitCount(mask)];
        for(int i=0,j=0;i<4;i++)if((mask&(1<<i))!=0)order[j++]=i;
        seed=System.nanoTime();
        cursor=missed=0;
        picked=-1;
        render();
    }
    private void question(){
        int index=order[cursor];
        var line=story().lines.get(index);
        text(story().title+"    /    "+(cursor+1)+" · "+order.length,15,accent);
        text(picked<0?line.gap:line.en,23,ink);
        text(line.zh,16,muted);
        var choices=new ArrayList<>(line.options);
        Collections.shuffle(choices,new Random(seed+index*9973L));
        for(int i=0;i<4;i++){
            int n=i;
            boolean right=line.answer.equals(choices.get(i));
            String mark=picked<0?"":right?"✓  ":picked==i?"×  ":"";
            Button b=action(row(),mark+choices.get(i),picked>=0&&right,()->{
                if(picked>=0)return;
                picked=n;
                if(!right)missed|=1<<index;
                render();
            });
            if(picked>=0)b.setClickable(false);
        }
        if(picked>=0){
            text((missed&(1<<index))!=0?"记住原句中的 "+line.answer:"答对了",16,accent);
            var buttons=row();
            action(buttons,"▶  听原句",false,()->speak(line.en));
            action(buttons,cursor+1==order.length?"查看成绩":"下一题",true,()->{
                cursor++;
                picked=-1;
                if(cursor==4)saveScore();
                render();
            });
        }
    }
    private void saveScore(){
        String key="story.best."+id;
        int score=4-Integer.bitCount(missed);
        app.getAppExecutors().diskIO().execute(()->{
            var dao=app.getDatabase().userSettingDao();
            var old=dao.getByKeySync(key);
            if(old==null||old.value.compareTo(String.valueOf(score))<0)
                dao.upsert(new UserSettingEntity(key,String.valueOf(score),System.currentTimeMillis()));
        });
    }
    private void report(){
        text(story().title,17,accent);
        text("答对 "+(order.length-Integer.bitCount(missed))+" / "+order.length,30,ink);
        text(order.length==4?"整篇练习 · 记录最佳成绩":"错题重练 · 单独计分",14,muted);
        for(int i:order){
            var line=story().lines.get(i);
            text(((missed&(1<<i))!=0?"×  ":"✓  ")+line.answer,18,ink).setOnClickListener(v->lookup(line.answer));
            text(line.en,15,muted).setOnClickListener(v->speak(line.en));
        }
        if(missed!=0){
            var actions=row();
            action(actions,"错词加入单词本",false,()->saveWords(missed));
            action(actions,"只练错题",true,()->quiz(missed));
        }
        action(row(),"阅读下一篇  ›",true,()->{id=(id+1)%StoryBook.ALL.length;translated=0;cursor=-1;render();});
    }
    @Override protected void onPause(){voice.stop();super.onPause();}
    @Override protected void onDestroy(){voice.shutdown();super.onDestroy();}
}

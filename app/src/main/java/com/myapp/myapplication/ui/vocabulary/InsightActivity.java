package com.myapp.myapplication.ui.vocabulary;

import android.os.Bundle;
import android.content.Intent;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.google.gson.Gson;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.fsrs.Fsrs45Core;
import com.myapp.myapplication.data.local.dao.WordDao.MemoryRow;
import com.myapp.myapplication.ui.ai.AIReadingActivity;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class InsightActivity extends AppCompatActivity {
    public static class Passage {
        public String title,url,sample;
        public Map<String,Integer> counts;
    }
    private String pack,word;
    private List<MemoryRow> rows;
    private Passage[] corpus;
    private boolean exams;
    private int ink,muted,accent,page;
    private long now;
    private ScrollView scroll;
    private LinearLayout body;
    private int dp(int x){return ThemeManager.dp(this,x);}
    private int color(int id){return ThemeManager.color(this,id);}
    @Override protected void onCreate(Bundle state){
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        ink=color(R.attr.wfTextPrimary);muted=color(R.attr.wfTextSecondary);accent=color(R.attr.wfAccent);
        pack=getIntent().getStringExtra("pack");
        word=getIntent().getStringExtra("word");
        if(state!=null){word=state.getString("word");page=state.getInt("page");exams=state.getBoolean("exams");}
        scroll=new ScrollView(this);scroll.setBackgroundColor(color(R.attr.wfBg));
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16),dp(10),dp(16),dp(24));scroll.addView(body);setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll,(v,insets)->{
            var p=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.ime());
            v.setPadding(p.left,p.top,p.right,p.bottom);return insets;
        });
        text("正在分析学习记录…",16,muted);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putString("word",word);out.putInt("page",page);out.putBoolean("exams",exams);
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();
        var app=(WordFlowApp)getApplication();
        app.getAppExecutors().diskIO().execute(()->{
            var data=app.getDatabase().wordDao().memoryRows(pack);
            try(var in=new InputStreamReader(getAssets().open("exam_counts.json"),StandardCharsets.UTF_8)){
                var sources=new Gson().fromJson(in,Passage[].class);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    now=System.currentTimeMillis();rows=data;corpus=sources;
                    if(word==null&&!rows.isEmpty())word=rows.get(0).word;
                    render();
                });
            }catch(IOException e){runOnUiThread(()->text("考频数据读取失败",16,ink));}
        });
    }
    private TextView text(String s,int size,int tint){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(tint);t.setTextSize(size);
        if(size>=19)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(3),dp(6),dp(3),dp(6));body.addView(t,-1,-2);return t;
    }
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(this);body.addView(r,-1,-2);return r;
    }
    private void button(LinearLayout r,String s,Runnable run){
        Button b=new androidx.appcompat.widget.AppCompatButton(this);
        b.setAllCaps(false);b.setText(s);b.setTextColor(accent);b.setMinHeight(dp(48));
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.attr.wfCard)));
        b.setOnClickListener(v->run.run());r.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void render(){
        body.removeAllViews();scroll.scrollTo(0,0);
        var nav=row();
        button(nav,"‹ 返回",this::finish);
        button(nav,"记忆分析",()->{exams=false;render();});
        button(nav,"真题考频",()->{exams=true;render();});
        if(exams){exam();return;}
        text("记忆曲线   ·   "+pack,21,ink);
        MemoryRow selected=null;
        for(var r:rows)if(r.word.equalsIgnoreCase(word)){selected=r;break;}
        if(selected==null||recall(selected,now,0)<0){
            text((word==null?"当前词书":word)+" 还没有足够评分。正式背词后可查看预测曲线。",16,muted);
        }else{
            var current=selected;
            text(current.word+"   ·   当前预计记得 "+percent(current,0),18,accent);
            text("已评分 "+current.reps+" 次   遗忘 "+current.lapses+" 次   稳定性 "+String.format(Locale.ROOT,"%.1f 天",current.stability),14,muted);
            body.addView(new View(this){
                @Override protected void onDraw(Canvas canvas){
                    Paint p=paint;
                    int w=getWidth()-dp(44),h=getHeight()-dp(28);
                    p.setTextSize(dp(12));p.setStrokeWidth(dp(1));
                    for(int i=0;i<=4;i++){
                        float y=dp(12)+i*h/4f;
                        p.setColor(muted);canvas.drawText((100-i*25)+"%",0,y+dp(4),p);
                        p.setColor(color(R.attr.wfStroke));canvas.drawLine(dp(40),y,getWidth(),y,p);
                    }
                    p.setColor(accent);p.setStrokeWidth(dp(3));
                    for(int i=1;i<=120;i++)canvas.drawLine(dp(40)+w*(i-1)/120f,y(i-1,h),dp(40)+w*i/120f,y(i,h),p);
                }
                final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                float y(int i,int h){return dp(12)+(float)(h*(1-recall(current,now,i/4.0)));}
            },-1,dp(145));
            text("今天 "+percent(current,0)+"    7 天 "+percent(current,7)+"    14 天 "+percent(current,14)+"    30 天 "+percent(current,30),14,ink);
            text("FSRS 预测 · 假设未来 30 天没有再次复习",13,muted);
            button(row(),"打开 "+current.word+" 词条",()->startActivity(WordDetailActivity.newIntent(this,current.id,pack)));
        }
        text("熟练度热力图  ·  "+rows.size()+" 词",19,ink);
        text("按累计错词优先排列。点击方格查看单词。灰色为未评分，颜色越鲜明预计记忆率越高。",14,muted);
        page=Math.max(0,Math.min(page,(rows.size()-1)/60));
        for(int i=page*60;i<Math.min(rows.size(),page*60+60);){
            var r=row();
            for(int k=0;k<10;k++,i++){
                View tile=new View(this);
                var lp=new LinearLayout.LayoutParams(0,dp(30),1);lp.setMargins(dp(2),dp(2),dp(2),dp(2));r.addView(tile,lp);
                if(i>=rows.size())continue;
                var item=rows.get(i);double p=recall(item,now,0);
                var bg=new android.graphics.drawable.GradientDrawable();bg.setCornerRadius(dp(5));
                bg.setColor(p<0?color(R.attr.wfStroke):ThemeManager.withAlpha(accent,50+(int)(p*205)));
                if(item.word.equalsIgnoreCase(word))bg.setStroke(dp(2),ink);
                tile.setBackground(bg);tile.setContentDescription(item.word+" "+(p<0?"未评分":percent(item,0)));
                tile.setOnClickListener(v->{word=item.word;render();});
            }
        }
        if(rows.size()>60){
            var pages=row();
            button(pages,"上一页",()->{page--;render();});button(pages,(page+1)+" / "+((rows.size()+59)/60)+"  下一页",()->{page++;render();});
        }
        text("长期错词   ·   "+pack,18,ink);
        int n=0;
        for(var r:rows)if(r.misses>0&&n++<8)text(r.word+"   × "+r.misses,15,accent).setOnClickListener(v->{word=r.word;render();});
        if(n==0)text("本书还没有错词记录",15,muted);
        else button(row(),"用高频错词生成专属阅读",()->startActivity(new Intent(this,AIReadingActivity.class).putExtra("mistakePack",pack)));
        button(row(),"每日闯关与连续奖励",()->startActivity(new Intent(this,QuestActivity.class)));
    }
    public static double recall(MemoryRow row,long now,double days){
        if(row.reps<=0||row.stability<=0||row.last<=0)return -1;
        return Fsrs45Core.retrievability(row.stability,Math.max(0,now-row.last)/86400000d+days);
    }
    private String percent(MemoryRow r,int d){return Math.round(100*recall(r,now,d))+"%";}

    private void exam(){
        text("真题阅读词频",22,ink);
        text("样本为南京大学公开整理的 2024–2025 年四级 2 套、六级 4 套，共 12 篇仔细阅读正文。按英文字母连续串统计，忽略大小写，不合并词形。未收录的考试不计入。",14,muted);
        var query=new EditText(this);
        query.setSingleLine();query.setTextColor(ink);query.setText(word==null?"research":word);
        body.addView(query,-1,-2);
        button(row(),"查询原词及来源",()->{word=query.getText().toString().trim();render();});
        String key=query.getText().toString().toLowerCase(Locale.ROOT);
        for(String category:new String[]{"四级","六级"}){
            int total=0,hits=0;
            for(var source:corpus)if(source.title.startsWith(category)&&source.counts.containsKey(key)){
                total+=source.counts.get(key);hits++;
            }
            text(category+"   "+total+" 次  /  "+hits+" 篇",19,ink);
            for(var source:corpus)if(source.title.startsWith(category)&&source.counts.containsKey(key)){
                sourceRow(source.title+"  × "+source.counts.get(key),source,key);
                if(java.util.regex.Pattern.compile("(?i)\\b"+java.util.regex.Pattern.quote(key)+"\\b").matcher(source.sample).find())
                    text(source.sample,16,ink);
                else text("点上方来源，在原卷中搜索 "+key+" 查看上下文",13,muted);
            }
        }
        text("真题语境摘选",19,ink);
        for(var source:corpus){
            sourceRow(source.title,source,"");
            text(source.sample,16,ink);
        }
    }
    /** Title plus an explicit "open the original paper" button; both reuse {@link #open}. */
    private void sourceRow(String label,Passage source,String target){
        var r=row();
        var title=new TextView(this);
        title.setText(String.format(Locale.ROOT,"%s   ›",label));title.setTextColor(accent);title.setTextSize(15);
        title.setPadding(dp(3),dp(6),dp(3),dp(6));
        title.setOnClickListener(v->open(source,target));
        r.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        var open=new androidx.appcompat.widget.AppCompatButton(this);
        open.setAllCaps(false);open.setText("打开原卷");open.setTextColor(accent);
        open.setMinHeight(dp(44));open.setContentDescription("打开原卷 "+source.title);
        open.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.attr.wfCard)));
        open.setOnClickListener(v->open(source,target));
        r.addView(open,new LinearLayout.LayoutParams(dp(104),-2));
    }
    private void open(Passage p,String target){
        try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(p.url+(target.isEmpty()?"":"#search="+android.net.Uri.encode(target)))));}
        catch(android.content.ActivityNotFoundException e){Toast.makeText(this,"没有可打开原卷的浏览器",Toast.LENGTH_SHORT).show();}
    }
}

package com.myapp.myapplication.ui.vocabulary;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.google.gson.Gson;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.coach.CoachEvidence;
import com.myapp.myapplication.core.learn.DrillRound;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.dao.WordDao.DrillWord;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import java.util.*;

public final class DictationActivity extends AppCompatActivity {
    static final class Session {
        int mode, scope, size=10;
        List<DrillWord> words;
        DrillRound round=new DrillRound();
        String draft="", note="";
    }
    private Session session;
    private WordFlowApp app;
    private String pack;
    private TtsHelper voice;
    private LinearLayout body;
    private ScrollView scroll;
    private EditText input;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int ink, muted, accent;
    private boolean active;

    @Override protected void onCreate(Bundle state){
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        app=(WordFlowApp)getApplication();
        pack=getIntent().getStringExtra("pack");
        voice=new TtsHelper(this);
        ink=color(R.attr.wfTextPrimary);
        muted=color(R.attr.wfTextSecondary);
        accent=color(R.attr.wfAccent);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(color(R.attr.wfBg));
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18),dp(12),dp(18),dp(20));
        scroll.addView(body);
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll,(v,insets)->{
            var pad=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.ime());
            v.setPadding(pad.left,pad.top,pad.right,pad.bottom);
            return insets;
        });
        session=state==null?new Session():new Gson().fromJson(state.getString("session"),Session.class);
        if(state==null && getIntent().getBooleanExtra("retryMisses",false))session.scope=2;
        if(session.words==null) setup("");
        else render();
    }

    private int color(int id){return ThemeManager.color(this,id);}
    private int dp(int value){return ThemeManager.dp(this,value);}
    private TextView line(String text,int size,int tint){
        TextView label=new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(tint);
        label.setGravity(Gravity.CENTER);
        if(size>=22) label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(0,dp(9),0,dp(9));
        body.addView(label,-1,-2);
        return label;
    }
    private LinearLayout row(){
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(row,-1,-2);
        return row;
    }
    private Button button(LinearLayout row,String text,boolean primary,Runnable run){
        Button b=new androidx.appcompat.widget.AppCompatButton(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(15);
        b.setMinHeight(dp(52));
        b.setTextColor(primary?color(R.attr.wfOnPrimary):ink);
        b.setBackgroundTintList(ColorStateList.valueOf(color(primary?R.attr.wfPrimary:R.attr.wfCard)));
        b.setOnClickListener(v->run.run());
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        return b;
    }
    private void reset(){
        voice.stop();
        handler.removeCallbacksAndMessages(null);
        input=null;
        body.removeAllViews();
        scroll.scrollTo(0,0);
    }
    private void hideKeyboard(){
        WindowCompat.getInsetsController(getWindow(),scroll).hide(WindowInsetsCompat.Type.ime());
    }
    private void setup(String message){
        reset();
        hideKeyboard();
        session.words=null;
        line("听写训练",25,ink);
        line(getIntent().getStringExtra("title"),16,accent);
        line("练习方式",14,muted);
        var modes=row();
        button(modes,"听音拼写",session.mode==0,()->{session.mode=0;setup("");});
        button(modes,"看义默写",session.mode==1,()->{session.mode=1;setup("");});
        line("选词范围",14,muted);
        var scopes=row();
        String[] names={"全书随机","本书收藏","错词重练"};
        for(int i=0;i<names.length;i++){
            int scope=i;
            button(scopes,names[i],session.scope==i,()->{session.scope=scope;setup("");});
        }
        line("每组词数",14,muted);
        var sizes=row();
        for(int n:new int[]{5,10,20})
            button(sizes,n+" 词",session.size==n,()->{session.size=n;setup("");});
        line(message.isEmpty()?"拼错后重输一次。错词在下次独立答对后移出。\n本次训练不改变复习时间。":message,14,message.isEmpty()?muted:accent);
        button(row(),"开始训练",true,this::start);
        button(row(),"返回词库",false,this::finish);
    }
    private void start(){
        reset();
        line("正在抽取单词…",18,muted);
        int scope=session.scope, count=session.size;
        app.getAppExecutors().diskIO().execute(()->{
            try{
                var words=app.getDatabase().wordDao().drillWords(pack,scope,count);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(words.isEmpty()){
                        setup(scope==2?"本书还没有听写错词。":scope==1?"本书暂无可练习的收藏词。":"本书暂无可听写的单词。");
                        return;
                    }
                    session.words=words;
                    session.round=new DrillRound();
                    session.draft=session.note="";
                    render();
                });
            }catch(RuntimeException e){
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())setup("读取词书失败，请重试。");});
            }
        });
    }
    private void record(String word,boolean correct){
        String key="dictation.miss."+pack+"."+word;
        app.getAppExecutors().diskIO().execute(()->{
            try{
                var settings=app.getDatabase().userSettingDao();
                if(correct)settings.clearDrillMistake(key);
                else settings.upsert(new UserSettingEntity(key,"1",System.currentTimeMillis()));
            }catch(RuntimeException e){
                runOnUiThread(()->Toast.makeText(app,"错词记录未保存",Toast.LENGTH_SHORT).show());
            }
        });
    }
    private void play(boolean slow,int retries){
        if(!active||session.words==null||session.round.index>=session.words.size())return;
        String word=session.words.get(session.round.index).word;
        if(slow?voice.speakUsSlow(word):voice.speakUs(word))return;
        if(!voice.isUnavailable()&&retries>0){
            handler.postDelayed(()->play(slow,retries-1),300);
            return;
        }
        if(session.mode==0&&!session.round.solved&&!session.round.correcting){
            session.mode=1;
            if(input!=null) session.draft=input.getText().toString();
            render();
        }
        Toast.makeText(this,"英语语音暂不可用，可看释义默写",Toast.LENGTH_SHORT).show();
    }
    private void render(){
        reset();
        var round=session.round;
        int total=session.words.size();
        if(round.index==total){
            hideKeyboard();
            line("本组完成",25,ink);
            line(round.firstPass*100/total+"%",38,accent);
            line("首次答对 "+round.firstPass+" / "+total+"    ·    最长连对 "+round.best,16,ink);
            if(!round.misses.isEmpty()){
                line("本组错词",16,muted);
                for(var w:session.words)if(round.misses.contains(w.word)){
                    var item=line(w.word+"   ·   "+w.meaning,16,ink);
                    item.setOnClickListener(v->voice.speakUs(w.word));
                }
                button(row(),"重练本组错词",true,()->{
                    session.words.removeIf(w->!round.misses.contains(w.word));
                    Collections.shuffle(session.words);
                    session.round=new DrillRound();
                    render();
                });
            }
            button(row(),"再抽一组",false,()->{session.words=null;start();});
            button(row(),"调整训练",false,()->setup(""));
            button(row(),"返回词库",false,this::finish);
            return;
        }
        var w=session.words.get(round.index);
        line((session.mode==0?"听音拼写":"看义默写")+"     "+(round.index+1)+" / "+total+"     ·     连对 "+round.streak,16,accent);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(total);
        bar.setProgress(round.index+(round.solved?1:0));
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        body.addView(bar,-1,dp(10));
        if(round.correcting||round.solved){
            line(w.word,28,ink);
            line(w.meaning,17,muted);
        }else line(session.mode==0?"听发音，写出单词":w.meaning,22,ink);
        var audio=row();
        button(audio,"▶  正常语速",false,()->play(false,0));
        button(audio,"▶  慢速",false,()->play(true,0));
        if(round.solved){
            hideKeyboard();
            line(round.correcting?"已订正 · 已加入错词重练":"拼写正确",18,accent);
            button(row(),round.index+1==total?"查看成绩":"下一个",true,()->{round.advance();render();});
            return;
        }
        if(round.correcting)line(session.note,15,color(R.attr.wfWarning));
        input=new EditText(this);
        input.setSingleLine(true);
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setHint(round.correcting?"重新拼写正确单词":"输入英文");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setText(session.draft);
        input.setSelection(input.length());
        body.addView(input,-1,dp(60));
        input.setOnEditorActionListener((v,id,e)->{
            if(id==EditorInfo.IME_ACTION_DONE||(e!=null&&e.getKeyCode()==KeyEvent.KEYCODE_ENTER&&e.getAction()==KeyEvent.ACTION_DOWN)){
                submit(false);
                return true;
            }
            return false;
        });
        var actions=row();
        if(!round.correcting)button(actions,"不会",false,()->submit(true));
        button(actions,round.correcting?"确认订正":"检查拼写",true,()->submit(false));
        input.requestFocus();
        if(session.mode==0&&!round.correcting)handler.postDelayed(()->play(false,4),350);
    }
    private void submit(boolean reveal){
        if(input==null)return;
        var round=session.round;
        String word=session.words.get(round.index).word;
        String guess=reveal?"":input.getText().toString().trim();
        if(!reveal&&guess.isEmpty()){input.setError("请先输入单词");return;}
        boolean first=!round.correcting;
        boolean ok=round.check(word,guess);
        if(first){
            record(word,ok);
            var item=session.words.get(round.index);
            // 听音拼写 counts as ear training, 看义默写 counts as spelling: the two skills
            // are graded separately because a learner can hear a word and still not spell it.
            CoachEvidence.report(app,item.id,word,
                    session.mode==0?CoachEvidence.LISTENING:CoachEvidence.SPELLING,
                    ok,reveal,guess);
        }
        int at=DrillRound.mismatch(word,guess);
        session.note=reveal?"请按上方答案再拼一次":at==word.length()?"末尾多输了字符，请重新拼写":"第 "+(at+1)+" 个字符有误，请重新拼写";
        session.draft="";
        render();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(input!=null)session.draft=input.getText().toString();
        state.putString("session",new Gson().toJson(session));
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume(){super.onResume();active=true;}
    @Override protected void onPause(){active=false;handler.removeCallbacksAndMessages(null);voice.stop();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);voice.shutdown();super.onDestroy();}
}

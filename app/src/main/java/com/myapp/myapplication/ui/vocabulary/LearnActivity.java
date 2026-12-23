package com.myapp.myapplication.ui.vocabulary;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import androidx.lifecycle.ViewModelProvider;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.learn.LearnLoop;
import com.myapp.myapplication.core.learn.LearnLoop.*;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.repository.LearnStore.Action;
import com.myapp.myapplication.databinding.ActivityLearnBinding;
import com.myapp.myapplication.ui.ai.MemoryActivity;

public final class LearnActivity extends AppCompatActivity {
    private ActivityLearnBinding b;
    private LearnModel model;
    private TtsHelper tts;
    private String pack;
    private int ink,muted,accent;
    private TextView audioButton;
    private String audioLabel;
    private final android.os.Handler audioHandler=new android.os.Handler(android.os.Looper.getMainLooper());

    @Override protected void onCreate(Bundle state){
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        b=ActivityLearnBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(b.getRoot(),(v,insets)->{
            var i=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.ime());
            v.setPadding(i.left,i.top,i.right,i.bottom);
            return insets;
        });
        ink=color(R.attr.wfTextPrimary);
        muted=color(R.attr.wfTextSecondary);
        accent=color(R.attr.wfAccent);
        tts=new TtsHelper(this);
        pack=getIntent().getStringExtra(WordStudyActivity.EXTRA_PACK_ID);
        b.closeLearn.setOnClickListener(v->finish());
        model=new ViewModelProvider(this).get(LearnModel.class);
        model.state.observe(this,this::render);
        model.error.observe(this,failed->{
            if(failed){
                clear();
                line("进度有变化或保存失败，请重新读取本组。",17,ink);
                action("重新读取",true,()->model.load(pack,getIntent().getBooleanExtra("hard",false)));
            }
        });
        if(model.state.getValue()==null){
            line("正在准备本组单词…",17,muted);
            model.load(pack,getIntent().getBooleanExtra("hard",false));
        }
    }

    private int color(int attr){return ThemeManager.color(this,attr);}
    private int dp(int value){return ThemeManager.dp(this,value);}
    private TextView line(CharSequence value,int size,int color){
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(dp(4),1);
        t.setPadding(dp(6),dp(size>=30?14:7),dp(6),dp(size>=30?14:7));
        if(size>=30){
            t.setTypeface(Typeface.create(Typeface.SERIF,Typeface.BOLD));
            t.setLetterSpacing(0.01f);
        }else if(size>=24) t.setTypeface(Typeface.DEFAULT_BOLD);
        else if(size>=17) t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.body.addView(t,new LinearLayout.LayoutParams(-1,-2));
        return t;
    }
    private void action(String title,boolean primary,Runnable run){
        Button t=new androidx.appcompat.widget.AppCompatButton(this);
        t.setAllCaps(false);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMinHeight(dp(54));
        t.setTextColor(primary?color(R.attr.wfOnPrimary):ink);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(primary?27:20));
        if(primary){
            bg.setColors(new int[]{color(R.attr.wfPrimary),color(R.attr.wfPrimaryEnd)});
            bg.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT);
        }else{
            bg.setColor(color(R.attr.wfSurface));
            bg.setStroke(dp(1),color(R.attr.wfStroke));
        }
        t.setBackground(bg);
        t.setElevation(dp(primary?3:1));
        t.setStateListAnimator(null);
        t.setOnClickListener(v->run.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.setMargins(dp(5),0,dp(5),0);
        b.actions.addView(t,lp);
    }
    private void clear(){
        audioHandler.removeCallbacksAndMessages(null);
        audioButton=null;
        tts.stop();
        b.actions.removeAllViews();
        b.body.removeAllViews();
        b.scroll.scrollTo(0,0);
        b.lookup.setVisibility(View.INVISIBLE);
        WindowCompat.getInsetsController(getWindow(),b.getRoot()).hide(WindowInsetsCompat.Type.ime());
    }
    private void speak(String text){
        audioHandler.removeCallbacksAndMessages(null);
        if(audioButton!=null) audioButton.setText(audioLabel);
        if(!tts.speakUs(text) && audioButton!=null)
            audioButton.setText(tts.isUnavailable()?R.string.tts_unavailable:R.string.tts_not_ready);
    }
    private void answer(boolean right,String input){model.act(right?Action.RIGHT:Action.WRONG,input);}
    private void render(LearnLoop group){
        clear();
        pack=group.pack;
        Card c=group.current();
        b.count.setText("Learn   "+group.completed()+" / "+group.cards.size()+"    ·    强化 "+group.retries);
        b.progress.setMax(Math.max(1,group.cards.size()));
        b.progress.setProgress(group.completed());
        if(c==null){report(group);return;}
        boolean feedback=group.feedback!=null;
        boolean reveal=feedback || group.confirming;
        if(reveal || !c.typing()){
            b.lookup.setVisibility(View.VISIBLE);
            b.lookup.setOnClickListener(v->{
                if(!reveal && !group.hinted) model.act(Action.HINT,"");
                startActivity(WordDetailActivity.newIntent(this,c.id,pack));
            });
        }
        String stage=switch(c.stage){
            case CHOICE -> "首次见面  ·  选择中文释义";
            case CONTEXT -> "语境回忆  ·  想想句中的意思";
            case SENSE -> "义项辨析  ·  选出句中含义";
            case RECALL -> "独立回忆  ·  不看提示想一想";
            case SPELL -> "拼写强化  ·  写出英文";
            case PHRASE -> "搭配强化  ·  补全短语";
        };
        if(feedback) stage=switch(group.feedback){
            case RIGHT -> c.done?"已完成  ·  已安排复习":"答对了";
            case WRONG -> c.parked?"已暂存  ·  下组再练":"再记一次";
            case HELP -> c.parked?"已暂存  ·  下组再练":"辅助回忆  ·  稍后独立再试";
        };
        line(group.confirming&&!feedback?"核对刚才想起的意思":stage,13,accent);
        if(!c.typing() || reveal){
            line(c.word,c.word.length()>14?30:39,ink);
            audioLabel="▶  发音  "+c.phonetic;
            TextView sound=audioButton=line(audioLabel,15,accent);
            sound.setMinHeight(dp(48));
            sound.setOnClickListener(v->speak(c.word));
        }
        if(reveal){
            explain(group,c);
            return;
        }
        if(c.stage==Stage.CHOICE || c.senseTask()){
            if(c.senseTask()) line(c.sentence(),19,ink).setOnClickListener(v->speak(c.sentence()));
            int i=0;
            for(String choice:c.senseTask()?c.sense.choices:c.options){
                String full=(char)('A'+i++)+"     "+choice;
                SpannableString label=new SpannableString(full);
                label.setSpan(new ForegroundColorSpan(accent),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView option=line(label,17,ink);
                option.setGravity(Gravity.CENTER_VERTICAL);
                option.setPadding(dp(18),dp(14),dp(18),dp(14));
                option.setMinHeight(dp(60));
                option.setBackgroundResource(R.drawable.bg_option_card);
                option.setElevation(dp(2));
                ((LinearLayout.LayoutParams)option.getLayoutParams()).topMargin=dp(10);
                option.setOnClickListener(v->answer(choice.equals(c.target()),choice));
            }
        } else if(c.typing()){
            line(c.stage==Stage.SPELL?c.meaning:MemoryLesson.mask(c.sentence(),c.lesson.phrase),22,ink);
            if(c.stage==Stage.PHRASE) line(c.lesson.meaning,16,muted);
            EditText field=new EditText(this);
            field.setSingleLine();
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Math.max(128,c.answer().length()))});
            field.setTextColor(ink);
            field.setHintTextColor(muted);
            field.setHint("输入英文");
            field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            b.body.addView(field,new LinearLayout.LayoutParams(-1,-2));
            Runnable submit=()->{
                String input=field.getText().toString().trim();
                if(input.isEmpty()){field.setError("请先输入答案");return;}
                answer(c.matches(input),input);
            };
            field.setOnEditorActionListener((v,id,event)->{submit.run();return true;});
            action("跳过",false,()->answer(false,""));
            action("核对",true,submit);
        } else {
            if(c.stage==Stage.CONTEXT) line(c.sentence(),21,ink).setOnClickListener(v->speak(c.sentence()));
            else line("想好后再核对答案",16,muted);
        }
        if(group.hinted) line("已使用提示  ·  不计独立掌握\n"+(c.typing()?c.answer().substring(0,1)+"…":c.target()),16,accent);
        else if(c.stage!=Stage.CHOICE) {
            var hint=line("看提示",15,accent);
            hint.setMinHeight(dp(48));
            hint.setOnClickListener(v->model.act(Action.HINT,""));
        }
        if(!c.typing()){
            action("不认识",false,()->answer(false,""));
            if(c.stage!=Stage.CHOICE && !c.senseTask()) action("认识，核对",true,()->model.act(Action.CHECK,""));
        }
    }

    private void explain(LearnLoop group,Card c){
        line(c.target(),23,ink);
        if(group.feedback==null){
            if(c.stage==Stage.CONTEXT) line(c.sentence()+"\n"+c.chinese(),17,muted);
            action("想错了",false,()->answer(false,""));
            action("想对了",true,()->answer(true,""));
            return;
        }
        if(c.typing()){
            String target=c.answer(),typed=MemoryLesson.normalize(group.input);
            SpannableString marked=new SpannableString(target);
            for(int i=0;i<target.length();i++)
                if(i>=typed.length() || Character.toLowerCase(target.charAt(i))!=typed.charAt(i))
                    marked.setSpan(new ForegroundColorSpan(color(R.attr.wfError)),i,i+1,0);
            line(marked,21,ink);
            if(!typed.isEmpty()&&!c.matches(typed)) line("你的输入  "+group.input,15,muted);
        }
        ImageView art=new ImageView(this);
        art.setAdjustViewBounds(true);
        art.setMaxHeight(dp(196));
        art.setContentDescription(c.target());
        b.body.addView(art,new LinearLayout.LayoutParams(-1,-2));
        LearnArt.bind(art,c);
        var lesson=c.senseTask()?c.sense.lesson:c.lesson;
        if(lesson!=null) line(lesson.phrase+"  ·  "+lesson.meaning,16,accent);
        if(c.senseTask() && group.feedback==Result.WRONG && !group.input.isEmpty())
            line("你选了「"+group.input+"」，请对照例句辨别。",15,muted);
        if(!c.sentence().isEmpty()){
            line(c.sentence(),18,ink).setOnClickListener(v->speak(c.sentence()));
            line(c.chinese(),16,muted);
        }
        if(!c.root.isEmpty()) line(c.root,16,accent);
        if(group.feedback!=Result.RIGHT || c.failures>0){
            if(lesson!=null) line(lesson.tip,16,ink);
            if(!c.other.trim().isEmpty()) line(c.other.trim(),15,muted);
            if(group.feedback==Result.WRONG){
                String audio=c.stage==Stage.PHRASE?c.lesson.phrase:c.word;
                audioHandler.postDelayed(()->{
                    if(!tts.speakUs(audio) && !tts.isUnavailable())
                        audioHandler.postDelayed(()->tts.speakUs(audio),700);
                },300);
            }
        }
        line(lesson==null?"词义记忆与 AI 定制  ›":"场景跟读与 AI 定制  ›",16,accent).setOnClickListener(v->
            startActivity(MemoryActivity.open(this,lesson==null?c.word:lesson.phrase,pack)));
        action(group.queue.size()==1 && group.next==null?"查看本组报告":"继续学习",true,()->model.act(Action.NEXT,""));
    }

    private void report(LearnLoop group){
        if(group.cards.isEmpty()) {
            line(group.hard?"暂无可练难词":"今日暂无待学新词",24,ink);
            line("可以到词汇页换一本词书，或复习到期词。",16,muted);
        } else {
            line("本组完成 "+group.completed()+" 词",26,ink);
            line("作答 "+group.attempts+" 次   ·   强化 "+group.retries+" 次",16,muted);
            int parked=0;
            long due=Long.MAX_VALUE;
            for(Card c:group.cards){
                if(c.parked) parked++;
                if(c.done && c.dueAt>0) due=Math.min(due,c.dueAt);
            }
            if(due<Long.MAX_VALUE){
                long minutes=(due-System.currentTimeMillis()+59999)/60000;
                String when=minutes<=0?"现在可复习":minutes<=60?minutes+" 分钟后可复习":
                        java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("M 月 d 日 HH:mm"));
                line("最早复习  ·  "+when,16,accent);
            }
            for(Card c:group.cards) if(c.failures>0){
                java.util.ArrayList<String> notes=new java.util.ArrayList<>();
                int choice=c.failures-c.senseErrors-c.spellingErrors-c.phraseErrors-c.contextErrors;
                if(choice>0) notes.add("选义 "+choice);
                if(c.contextErrors>0) notes.add("回忆 "+c.contextErrors);
                if(c.senseErrors>0) notes.add("辨析 "+c.senseErrors);
                if(c.spellingErrors>0) notes.add("拼写 "+c.spellingErrors);
                if(c.phraseErrors>0) notes.add("搭配 "+c.phraseErrors);
                String meaning=c.senseErrors>0 && c.sense!=null?c.sense.meaning:c.focus();
                TextView item=line(c.word+"  ·  "+meaning+"\n"+(c.parked?"暂存难词":"已安排复习")+"    "+String.join("  ·  ",notes),16,ink);
                item.setBackgroundResource(R.drawable.bg_card_modern);
                item.setElevation(dp(2));
                item.setPadding(dp(16),dp(14),dp(16),dp(14));
                ((LinearLayout.LayoutParams)item.getLayoutParams()).topMargin=dp(10);
                item.setOnClickListener(v->startActivity(WordDetailActivity.newIntent(this,c.id,pack)));
            }
            if(parked>0) line("暂存 "+parked+" 词，可在「词汇 → 难词强化」集中练习。",15,muted);
            java.util.ArrayList<String> weak=new java.util.ArrayList<>();
            for(Card card:group.cards) if(card.failures>0) weak.add(card.word);
            if(!weak.isEmpty()) line("用易错词编故事  ›",17,accent).setOnClickListener(v->startActivity(
                new android.content.Intent(this,com.myapp.myapplication.ui.ai.AIStoryActivity.class)
                    .putExtra("learnWords",String.join(", ",weak)).putExtra("learnPack",pack)));
            if(group.completed()>0) line("到期后从首页 Review 继续复习。",15,muted);
            action("下一组",false,()->model.load(pack,getIntent().getBooleanExtra("hard",false)));
        }
        action("完成",true,this::finish);
    }
    @Override protected void onStop(){audioHandler.removeCallbacksAndMessages(null);tts.stop();super.onStop();}
    @Override protected void onDestroy(){tts.shutdown();super.onDestroy();}
}

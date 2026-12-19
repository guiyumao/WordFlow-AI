package com.myapp.myapplication.ui.ai;

import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.data.repository.VocabularyRepository;
import com.myapp.myapplication.databinding.ActivityAiReadingBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import com.myapp.myapplication.core.theme.ThemeManager;

public class AIReadingActivity extends AppCompatActivity {

    private ActivityAiReadingBinding binding;
    private AIRepository aiRepository;
    private VocabularyRepository vocabularyRepository;
    private TtsHelper ttsHelper;
    private String currentText = "";
    private final List<String> wordsToPractice = new ArrayList<>();
    private final Map<Integer, Boolean> answerGrades = new HashMap<>();
    private int addedWords;
    private long readingStartedAt;
    private String packId = "KAOYAN_1";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiReadingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAiReading, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        WordFlowApp app = (WordFlowApp) getApplication();
        aiRepository = app.getAiRepository();
        vocabularyRepository = app.getVocabularyRepository();
        app.getReviewRepository().observeTodayNewWords(10).observe(this, words -> {
            wordsToPractice.clear();
            if (words != null) wordsToPractice.addAll(words);
        });
        ttsHelper = new TtsHelper(this);

        String[] cefr = {"B2", "A1", "A2", "B1", "C1", "C2"};
        String[] exams = {"KAOYAN_1", "KAOYAN_2", "CET4", "CET6", "ACADEMIC", "IELTS", "DAILY", "SOFTWARE"};
        binding.spCefr.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cefr));
        binding.spExam.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, exams));

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnReadAloud.setOnClickListener(v -> ttsHelper.speakUs(currentText));
        binding.btnReadingHistory.setOnClickListener(v -> PracticeHistoryDialog.show(this,
                aiRepository.observePracticeHistory("reading"), record -> {
                    var response = new com.google.gson.Gson().fromJson(record.result, AiDtos.ReadingGenerateResponse.class);
                    packId = record.title;
                    renderReading(response);
                }));
        binding.btnImportReading.setOnClickListener(v -> enterReadingText());

        String selected=getIntent().getStringExtra("mistakePack");
        for(int i=0;i<exams.length;i++)if(exams[i].equals(selected))binding.spExam.setSelection(i);
        binding.readingMistakes.setOnClickListener(v->mistakeReading((String)binding.spExam.getSelectedItem()));
        if(selected!=null&&savedInstanceState==null)mistakeReading(selected);
        binding.btnGenerateReading.setOnClickListener(v -> {
            String level = (String) binding.spCefr.getSelectedItem();
            String exam = (String) binding.spExam.getSelectedItem();
            packId = exam;
            aiRepository.generateReading(level, exam, new ArrayList<>(wordsToPractice))
                    .observe(this, res -> {
                        if (res == null) return;
                        binding.btnGenerateReading.setEnabled(res.status != Resource.Status.LOADING);
                        if (res.status == Resource.Status.SUCCESS && res.data != null) {
                            renderReading(res.data);
                        } else if (res.status == Resource.Status.ERROR) {
                            Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
                        }
                    });
        });
    }

    private void mistakeReading(String pack){
        var app=(WordFlowApp)getApplication();
        app.getAppExecutors().diskIO().execute(()->{
            var dao=app.getDatabase().wordDao();
            List<String> words=new ArrayList<>(), meanings=new ArrayList<>();
            for(var r:dao.memoryRows(pack)){
                if(r.misses<=0||words.size()==8)break;
                var detail=dao.getWordDetailSync(r.id);
                if(detail==null||detail.senses.isEmpty())continue;
                words.add(r.word);meanings.add(detail.senses.get(0).meaningZh);
            }
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                if(words.isEmpty()){Toast.makeText(this,"本书暂无错词，先完成学习或听写",Toast.LENGTH_LONG).show();return;}
                new AlertDialog.Builder(this).setTitle("本书错词 · "+pack)
                    .setMessage(String.join("  ·  ",words)+"\n\n按累计错题与未清除听写错词选取。AI 阅读将把这些单词发送给已配置的服务。")
                    .setNeutralButton("离线练习",(d,i)->{packId=pack;renderReading(localReading(words,meanings));})
                    .setNegativeButton("取消",null)
                    .setPositiveButton("生成 AI 阅读",(d,i)->{
                        packId=pack;
                        aiRepository.generateReading((String)binding.spCefr.getSelectedItem(),pack,words).observe(this,res->{
                            if(res==null)return;
                            boolean loading=res.status==Resource.Status.LOADING;
                            binding.readingMistakes.setEnabled(!loading);
                            binding.btnGenerateReading.setEnabled(!loading);
                            if(loading)return;
                            if(res.status==Resource.Status.SUCCESS&&res.data!=null&&!res.data.isPreview&&res.data.contentEn!=null){
                                renderReading(res.data);
                                int hits=0;
                                for(String w:words)if(com.myapp.myapplication.core.ai.MemoryLesson.find(res.data.contentEn,w).find())hits++;
                                binding.tvReadingTitle.append("  ·  错词覆盖 "+hits+"/"+words.size());
                            }else{
                                Toast.makeText(this,"未获得正式 AI 文章，已使用本地练习",Toast.LENGTH_LONG).show();
                                renderReading(localReading(words,meanings));
                            }
                        });
                    }).show();
            });
        });
    }
    public static AiDtos.ReadingGenerateResponse localReading(List<String> words,List<String> meanings){
        var data=new AiDtos.ReadingGenerateResponse();
        data.title="离线错词练习 · The Missing Cards";
        data.sentences=new ArrayList<>();
        add(data,"When I reached the library, my vocabulary cards were gone.","到图书馆时，我发现单词卡不见了。","when 引导时间状语从句。");
        for(int i=0;i<words.size();i++){
            String prefix=i==0?"On the desk, I found a card marked ":i%2==1?"Inside a book, I spotted another card that read ":"My friend then handed me a card labelled ";
            add(data,prefix+"“"+words.get(i)+"”.",i==0?"我在桌上找到一张卡片。":i%2==1?"我在书中发现了另一张卡片。":"朋友又递给我一张卡片。",words.get(i)+" · "+meanings.get(i));
        }
        add(data,"I turned the cards over and tried to recall every meaning without looking.","我把卡片翻过去，试着不看答案回忆每一个意思。","try to do 表示努力做某事。");
        var all=new StringBuilder();
        for(var s:data.sentences)all.append(s.en).append(' ');
        data.contentEn=all.toString();
        data.quiz=new ArrayList<>();
        if(words.size()>1){
            var q=new AiDtos.QuizItem();
            q.question="Which word was on the first card?";
            q.options=new ArrayList<>(words.subList(0,Math.min(4,words.size())));
            Collections.shuffle(q.options);q.answerIndex=q.options.indexOf(words.get(0));
            q.explanationZh="桌上第一张卡写着 "+words.get(0);
            data.quiz.add(q);
        }
        return data;
    }
    private static void add(AiDtos.ReadingGenerateResponse data,String en,String zh,String note){
        var s=new AiDtos.ReadingSentence();s.en=en;s.zh=zh;s.syntaxAnalysisZh=note;data.sentences.add(s);
    }

    private void renderReading(AiDtos.ReadingGenerateResponse data) {
        binding.layoutReadingBody.setVisibility(View.VISIBLE);
        binding.tvReadingTitle.setText((data.isPreview ? "示例预览 · " : "") + data.title);
        currentText = data.contentEn != null ? data.contentEn : "";
        readingStartedAt = android.os.SystemClock.elapsedRealtime();
        answerGrades.clear();
        addedWords = 0;

        binding.containerReadingSentences.removeAllViews();
        int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        if (data.sentences != null) {
            var readingPrefs = com.myapp.myapplication.core.theme.ThemeManager.preferences(this);
            float readingScale = readingPrefs.fontScale() / 100f;
            float readingLineSpacing = readingPrefs.lineSpacing() / 100f;
            for (AiDtos.ReadingSentence s : data.sentences) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundColor(themeColor(R.attr.wfSurfaceGlass));
                card.setPadding(pad, pad, pad, pad);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                );
                lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
                card.setLayoutParams(lp);

                TextView tvEn = new TextView(this);
                tvEn.setText(linkWords(s.en));
                tvEn.setMovementMethod(LinkMovementMethod.getInstance());
                tvEn.setTextColor(themeColor(R.attr.wfTextPrimary));
                tvEn.setTextSize(17f * readingScale);
                tvEn.setLineSpacing(0, readingLineSpacing + .09f);
                card.addView(tvEn);

                TextView tvZh = new TextView(this);
                tvZh.setText((s.isLongSentence ? "长难句 · " : "") + s.zh + "\n" + s.syntaxAnalysisZh);
                tvZh.setTextColor(themeColor(R.attr.wfTextSecondary));
                tvZh.setTextSize(14f * readingScale);
                tvZh.setLineSpacing(0, readingLineSpacing);
                tvZh.setPadding(0, pad, 0, 0);
                card.addView(tvZh);
                binding.containerReadingSentences.addView(card);
            }
        }

        binding.containerReadingQuiz.removeAllViews();
        binding.tvReadingQuizHeading.setVisibility(data.quiz == null || data.quiz.isEmpty() ? View.GONE : View.VISIBLE);
        if (data.quiz != null) {
            for (int i = 0; i < data.quiz.size(); i++) {
                int questionIndex = i;
                AiDtos.QuizItem q = data.quiz.get(i);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_glass_card);
                card.setPadding(pad, pad, pad, pad);

                TextView tvQ = new TextView(this);
                tvQ.setText((i + 1) + ". " + q.question);
                tvQ.setTextColor(themeColor(R.attr.wfTextPrimary));
                card.addView(tvQ);

                RadioGroup rg = new RadioGroup(this);
                if (q.options != null) {
                    for (int j = 0; j < q.options.size(); j++) {
                        RadioButton rb = new RadioButton(this);
                        rb.setId(View.generateViewId());
                        rb.setTag(j);
                        rb.setText(q.options.get(j));
                        rb.setTextColor(themeColor(R.attr.wfTextSecondary));
                        rg.addView(rb);
                    }
                }
                card.addView(rg);

                TextView tvFb = new TextView(this);
                tvFb.setVisibility(View.GONE);
                card.addView(tvFb);

                rg.setOnCheckedChangeListener((g, id) -> {
                    View v = g.findViewById(id);
                    if (v != null && v.getTag() instanceof Integer) {
                        boolean ok = ((Integer) v.getTag()) == q.answerIndex;
                        answerGrades.put(questionIndex, ok);
                        tvFb.setVisibility(View.VISIBLE);
                        tvFb.setTextColor(themeColor(ok ? R.attr.wfSuccess : R.attr.wfError));
                        tvFb.setText((ok ? "✓ 正确！" : "✗ 有误。") + q.explanationZh);
                    }
                });
                binding.containerReadingQuiz.addView(card);
            }
        }
        binding.btnReadingSummary.setOnClickListener(view -> {
            long seconds = (android.os.SystemClock.elapsedRealtime() - readingStartedAt) / 1000;
            long correct = answerGrades.values().stream().filter(Boolean.TRUE::equals).count();
            int total = data.quiz == null ? 0 : data.quiz.size();
            new AlertDialog.Builder(this).setTitle("阅读复盘")
                    .setMessage("本次用时 " + seconds + " 秒\n加入生词本 " + addedWords + " 词\n答对 "
                            + correct + " 题，已答 " + answerGrades.size() + " / " + total + " 题")
                    .setPositiveButton("关闭", null).show();
        });
    }

    private void enterReadingText() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("粘贴英文文章");
        input.setMinLines(4);
        new AlertDialog.Builder(this).setTitle("导入英文文章").setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("开始阅读", (dialog, choice) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    packId = (String) binding.spExam.getSelectedItem();
                    AiDtos.ReadingGenerateResponse article = new AiDtos.ReadingGenerateResponse();
                    article.title = "导入文章";
                    article.contentEn = text;
                    AiDtos.ReadingSentence paragraph = new AiDtos.ReadingSentence();
                    paragraph.en = text;
                    paragraph.zh = "";
                    paragraph.syntaxAnalysisZh = "";
                    article.sentences = Collections.singletonList(paragraph);
                    aiRepository.saveImportedReading(packId, article);
                    renderReading(article);
                }).show();
    }

    private SpannableString linkWords(String sentence) {
        String text = sentence == null ? "" : sentence;
        SpannableString linked = new SpannableString(text);
        var matches = Pattern.compile("[A-Za-z]{2,}(?:['-][A-Za-z]+)*").matcher(text);
        while (matches.find()) {
            String word = matches.group();
            linked.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View view) {
                    showWord(word);
                }
            }, matches.start(), matches.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return linked;
    }

    private void showWord(String word) {
        vocabularyRepository.lookupLocal(word, detail -> {
            if (isFinishing() || isDestroyed()) return;
            StringBuilder definition = new StringBuilder();
            if (detail != null) {
                for (var sense : detail.senses) {
                    definition.append(sense.pos).append(' ').append(sense.meaningZh).append('\n');
                }
            }
            if (definition.length() == 0) definition.append("待补充释义");
            new AlertDialog.Builder(this).setTitle(word).setMessage(definition.toString().trim())
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("加入生词本", (dialog, choice) -> {
                        var item = new AiDtos.ContextAnalysisItem();
                        item.word = word;
                        item.pos = "—";
                        item.contextMeaningZh = definition.toString().trim();
                        aiRepository.saveConfirmedOcrWordsToWordbook(Collections.singletonList(item), packId, () -> {
                            addedWords++;
                            Toast.makeText(this, "已加入生词本", Toast.LENGTH_SHORT).show();
                        });
                    }).show();
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsHelper != null) ttsHelper.shutdown();
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

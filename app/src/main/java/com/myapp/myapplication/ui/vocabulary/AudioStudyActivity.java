package com.myapp.myapplication.ui.vocabulary;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.Phonetics;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.data.repository.ReviewRepository.StudyCard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 随身听：只听不打分的听力复习/预习队列。
 * 回顾 = 到期与学习中词（reviewOnly）；预习 = 到期词 + 新词。
 * 本模式不写 FSRS 评分，仅作发音跟读与耳感熟悉；停留时长记入 study_session（module LISTEN）。
 */
public class AudioStudyActivity extends AppCompatActivity {

    public static final String EXTRA_PACK_ID = "extra_pack_id";
    public static final String EXTRA_MODE = "extra_mode";
    public static final String MODE_REVIEW = "review";
    public static final String MODE_PREVIEW = "preview";

    private static final long ENTER_DELAY_MS = 300;
    private static final long AUTO_ADVANCE_GAP_MS = 900;

    private TtsHelper ttsHelper;
    private ReviewRepository repository;
    private List<StudyCard> queue = new ArrayList<>();
    private int index = 0;
    private boolean reviewOnly;
    private String packId = "";

    private TextView titleView;
    private TextView progressView;
    private ProgressBar progressBar;
    private TextView wordView;
    private TextView phoneticView;
    private TextView meaningView;
    private TextView exampleView;
    private TextView emptyView;
    private TextView emptyActionView;
    private LinearLayout actionsRow;
    private LinearLayout navRow;
    private TextView prevBtn;
    private TextView nextBtn;
    private TextView meaningAction;
    private TextView speakWordBtn;
    private TextView speakExampleBtn;
    private TextView autoBtn;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean autoPlay = true;
    private int playbackToken = 0;
    private Runnable pendingAdvance;

    private final Set<Integer> sessionHeard = new HashSet<>();
    private long sessionStartedAt = 0;
    private boolean pausedBefore = false;

    public static Intent intentFor(Context context, String packId, String mode) {
        Intent intent = new Intent(context, AudioStudyActivity.class);
        intent.putExtra(EXTRA_PACK_ID, packId == null ? "" : packId);
        intent.putExtra(EXTRA_MODE, mode == null ? MODE_REVIEW : mode);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);

        String intentPack = getIntent().getStringExtra(EXTRA_PACK_ID);
        packId = intentPack == null ? "" : intentPack;
        String mode = getIntent().getStringExtra(EXTRA_MODE);
        if (TextUtils.isEmpty(mode)) mode = MODE_REVIEW;
        reviewOnly = MODE_REVIEW.equals(mode);

        ttsHelper = new TtsHelper(this);
        WordFlowApp app = (WordFlowApp) getApplication();
        repository = new ReviewRepository(app.getDatabase(), app.getAppExecutors());

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView back = new TextView(this);
        back.setText("← 返回");
        back.setTextColor(themeColor(R.attr.wfTextPrimary));
        back.setTextSize(15);
        back.setPadding(0, dp(6), 0, dp(12));
        back.setOnClickListener(v -> finish());
        root.addView(back);

        titleView = new TextView(this);
        titleView.setText(reviewOnly ? "随身听 · 回顾" : "随身听 · 预习");
        titleView.setTextColor(themeColor(R.attr.wfTextPrimary));
        titleView.setTextSize(22);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        titleView.setPadding(0, 0, 0, dp(8));
        root.addView(titleView);

        progressView = new TextView(this);
        progressView.setTextColor(themeColor(R.attr.wfTextSecondary));
        progressView.setTextSize(13);
        root.addView(progressView);

        // 可见进度条：自动连读时能看出队列在往前走，而不是只有文字悄悄跳词。
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(themeColor(R.attr.wfAccent)));
        progressBar.setProgressBackgroundTintList(
                ColorStateList.valueOf(ThemeManager.withAlpha(themeColor(R.attr.wfAccent), 40)));
        LinearLayout.LayoutParams progressBarParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
        progressBarParams.topMargin = dp(8);
        root.addView(progressBar, progressBarParams);

        emptyView = new TextView(this);
        emptyView.setTextColor(themeColor(R.attr.wfTextSecondary));
        emptyView.setTextSize(14);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(0, dp(40), 0, 0);
        emptyView.setVisibility(android.view.View.GONE);
        root.addView(emptyView);

        // 空队列时的出口按钮：回顾为空可一键转入预习，预习为空返回换词书。
        emptyActionView = new TextView(this);
        emptyActionView.setGravity(Gravity.CENTER);
        emptyActionView.setTextColor(themeColor(R.attr.wfAccent));
        emptyActionView.setTextSize(15);
        emptyActionView.setTypeface(null, android.graphics.Typeface.BOLD);
        emptyActionView.setPadding(dp(22), dp(12), dp(22), dp(12));
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(dp(24));
        pill.setColor(ThemeManager.withAlpha(themeColor(R.attr.wfAccent), 28));
        emptyActionView.setBackground(pill);
        emptyActionView.setVisibility(android.view.View.GONE);
        emptyActionView.setOnClickListener(v -> onEmptyAction());
        LinearLayout.LayoutParams emptyActionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        emptyActionParams.topMargin = dp(18);
        root.addView(emptyActionView, emptyActionParams);

        wordView = new TextView(this);
        wordView.setTextColor(themeColor(R.attr.wfTextPrimary));
        wordView.setTextSize(34);
        wordView.setTypeface(null, android.graphics.Typeface.BOLD);
        wordView.setPadding(0, dp(36), 0, 0);
        root.addView(wordView);

        phoneticView = new TextView(this);
        phoneticView.setTextColor(themeColor(R.attr.wfTextSecondary));
        phoneticView.setTextSize(15);
        phoneticView.setPadding(0, dp(8), 0, dp(20));
        root.addView(phoneticView);

        meaningView = new TextView(this);
        meaningView.setTextColor(themeColor(R.attr.wfTextPrimary));
        meaningView.setTextSize(16);
        meaningView.setVisibility(android.view.View.GONE);
        meaningView.setPadding(0, dp(8), 0, dp(8));
        root.addView(meaningView);

        exampleView = new TextView(this);
        exampleView.setTextColor(themeColor(R.attr.wfTextSecondary));
        exampleView.setTextSize(14);
        exampleView.setVisibility(android.view.View.GONE);
        exampleView.setPadding(0, dp(8), 0, dp(20));
        root.addView(exampleView);

        actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setPadding(0, dp(16), 0, dp(16));
        speakWordBtn = action("🔊 朗读单词", v -> speakWord());
        meaningAction = action("显示释义", v -> toggleMeaning());
        speakExampleBtn = action("▶ 朗读例句", v -> speakExample());
        actionsRow.addView(speakWordBtn);
        actionsRow.addView(meaningAction);
        actionsRow.addView(speakExampleBtn);
        root.addView(actionsRow);

        navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        prevBtn = action("‹ 上一个", v -> step(-1));
        autoBtn = action(autoLabel(), v -> toggleAuto());
        nextBtn = action("下一个 ›", v -> step(1));
        navRow.addView(prevBtn);
        navRow.addView(autoBtn);
        navRow.addView(nextBtn);
        root.addView(navRow);

        scroll.addView(root);
        setContentView(scroll);

        // 稳定标签供仪器测试定位程序生成的控件。
        titleView.setTag("audio_title");
        progressView.setTag("audio_progress");
        progressBar.setTag("audio_progress_bar");
        emptyView.setTag("audio_empty");
        emptyActionView.setTag("audio_empty_action");
        actionsRow.setTag("audio_actions");
        navRow.setTag("audio_nav");
        wordView.setTag("audio_word");
        meaningView.setTag("audio_meaning");
        exampleView.setTag("audio_example");
        speakWordBtn.setTag("audio_speak_word");
        meaningAction.setTag("audio_meaning_action");
        speakExampleBtn.setTag("audio_speak_example");
        prevBtn.setTag("audio_prev");
        nextBtn.setTag("audio_next");
        autoBtn.setTag("audio_auto");

        loadQueue(packId);
    }

    private String autoLabel() {
        return autoPlay ? "自动连读 · 开" : "自动连读 · 关";
    }

    private void loadQueue(String forPack) {
        repository.loadStudyQueue(forPack, reviewOnly, cards -> {
            queue = cards != null ? cards : new ArrayList<>();
            index = 0;
            sessionHeard.clear();
            renderCurrent();
        });
    }

    /** 空队列出口：回顾没有可听的词时切到预习；预习也没词则返回词库换书。 */
    private void onEmptyAction() {
        if (reviewOnly) {
            reviewOnly = false;
            titleView.setText("随身听 · 预习");
            loadQueue(packId);
        } else {
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sessionStartedAt == 0) {
            sessionStartedAt = System.currentTimeMillis();
        }
        if (pausedBefore && !queue.isEmpty()) {
            // 回到页面时接着当前词播放；暂停期间不推进进度。
            autoReadCurrent();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausedBefore = true;
        cancelPlayback();
        if (ttsHelper != null) ttsHelper.stop();
        flushSession();
    }

    /** 停留时长写入 study_session（module LISTEN），不计入 FSRS 也不产生评分。 */
    private void flushSession() {
        if (sessionStartedAt == 0) return;
        long startedAt = sessionStartedAt;
        sessionStartedAt = 0;
        int seconds = (int) ((System.currentTimeMillis() - startedAt) / 1000);
        int items = sessionHeard.size();
        if (seconds < 1 || items == 0) return;
        repository.recordStudySession("LISTEN", seconds, items, startedAt);
        sessionHeard.clear();
    }

    private void renderCurrent() {
        cancelPlayback();
        if (ttsHelper != null) ttsHelper.stop();

        if (queue.isEmpty()) {
            emptyView.setVisibility(android.view.View.VISIBLE);
            emptyView.setText(reviewOnly
                    ? "回顾队列里暂时没有到期的词。\n学过的词到复习时间后会出现在这里。"
                    : "预习队列里暂时没有新词了，换一本词书或等新词加入后再来听。");
            emptyActionView.setText(reviewOnly ? "去预习听一组 ›" : "返回词库换一本词书 ›");
            emptyActionView.setVisibility(android.view.View.VISIBLE);
            // 队列为空时不展示整排死按钮，只留可点的出口。
            actionsRow.setVisibility(android.view.View.GONE);
            navRow.setVisibility(android.view.View.GONE);
            wordView.setText("");
            phoneticView.setText("");
            meaningView.setVisibility(android.view.View.GONE);
            exampleView.setVisibility(android.view.View.GONE);
            meaningAction.setText("显示释义");
            progressView.setText("0 / 0");
            progressBar.setVisibility(android.view.View.GONE);
            progressBar.setProgress(0);
            setActionEnabled(speakWordBtn, false);
            setActionEnabled(meaningAction, false);
            setActionEnabled(speakExampleBtn, false);
            setActionEnabled(prevBtn, false);
            setActionEnabled(nextBtn, false);
            setActionEnabled(autoBtn, false);
            return;
        }
        emptyView.setVisibility(android.view.View.GONE);
        emptyActionView.setVisibility(android.view.View.GONE);
        actionsRow.setVisibility(android.view.View.VISIBLE);
        navRow.setVisibility(android.view.View.VISIBLE);
        StudyCard card = queue.get(index);
        if (card.detail == null || card.detail.word == null) {
            step(1);
            return;
        }
        progressView.setText((index + 1) + " / " + queue.size());
        progressBar.setVisibility(android.view.View.VISIBLE);
        progressBar.setMax(queue.size());
        progressBar.setProgress(index + 1);
        wordView.setText(card.detail.word.word);
        String phonetic = !TextUtils.isEmpty(card.detail.word.usPhonetic)
                ? card.detail.word.usPhonetic : card.detail.word.ukPhonetic;
        phoneticView.setText(Phonetics.wrap(phonetic));

        meaningView.setVisibility(android.view.View.GONE);
        meaningAction.setText("显示释义");
        meaningView.setText(buildMeaning(card));
        exampleView.setText(buildExample(card));
        exampleView.setVisibility(TextUtils.isEmpty(buildExample(card))
                ? android.view.View.GONE : android.view.View.VISIBLE);

        setActionEnabled(speakWordBtn, true);
        setActionEnabled(meaningAction, true);
        setActionEnabled(speakExampleBtn, true);
        setActionEnabled(prevBtn, index > 0);
        setActionEnabled(nextBtn, index < queue.size() - 1);
        setActionEnabled(autoBtn, true);
        autoBtn.setText(autoLabel());

        final int cardIndex = index;
        wordView.postDelayed(() -> {
            if (index == cardIndex && !isFinishing() && !isDestroyed()) {
                autoReadCurrent();
            }
        }, ENTER_DELAY_MS);
    }

    private void toggleMeaning() {
        if (queue.isEmpty()) return;
        boolean shown = meaningView.getVisibility() == android.view.View.VISIBLE;
        meaningView.setVisibility(shown ? android.view.View.GONE : android.view.View.VISIBLE);
        meaningAction.setText(shown ? "显示释义" : "隐藏释义");
    }

    private String buildMeaning(StudyCard card) {
        if (card.detail.senses == null || card.detail.senses.isEmpty()) {
            return "暂无释义";
        }
        StringBuilder sb = new StringBuilder();
        for (WordSenseEntity sense : card.detail.senses) {
            if (sb.length() > 0) sb.append("；");
            sb.append(sense.pos == null ? "" : sense.pos + " ").append(sense.meaningZh);
        }
        return sb.toString();
    }

    private String buildExample(StudyCard card) {
        String sentence = exampleSentence(card);
        if (sentence.isEmpty()) return "";
        if (card.detail.examples == null || card.detail.examples.isEmpty()) return sentence;
        WordExampleEntity ex = card.detail.examples.get(0);
        String text = ex.sentenceEn;
        if (!TextUtils.isEmpty(ex.sentenceZh)) {
            text += "\n" + ex.sentenceZh;
        }
        return text;
    }

    private String exampleSentence(StudyCard card) {
        if (card == null || card.detail == null || card.detail.examples == null
                || card.detail.examples.isEmpty()) return "";
        String sentence = card.detail.examples.get(0).sentenceEn;
        return sentence == null ? "" : sentence;
    }

    private void cancelPlayback() {
        playbackToken++;
        removePendingAdvance();
    }

    private void removePendingAdvance() {
        if (pendingAdvance != null) {
            handler.removeCallbacks(pendingAdvance);
            pendingAdvance = null;
        }
    }

    /**
     * 进入卡片后的朗读：自动连读开启时按 单词 → 例句 → 停顿后下一词 的顺序播放；
     * 关闭时只读一遍单词。语音引擎未就绪时停在当前词，不会空转跳过队列。
     */
    private void autoReadCurrent() {
        removePendingAdvance();
        final int token = ++playbackToken;
        if (queue.isEmpty() || index < 0 || index >= queue.size()) return;
        StudyCard card = queue.get(index);
        if (card.detail == null || card.detail.word == null) return;
        sessionHeard.add(index);
        if (!autoPlay) {
            ttsHelper.speakUs(card.detail.word.word);
            return;
        }
        ttsHelper.speakUs(card.detail.word.word, spoken -> {
            if (token != playbackToken || !spoken || !autoPlay) return;
            String example = exampleSentence(card);
            if (example.isEmpty()) {
                scheduleAdvance(token);
                return;
            }
            ttsHelper.speakUs(example, done -> {
                if (token != playbackToken) return;
                scheduleAdvance(token);
            });
        });
    }

    private void scheduleAdvance(int token) {
        if (token != playbackToken || !autoPlay) return;
        if (index >= queue.size() - 1) {
            progressView.setText("已听完全部 " + queue.size() + " 个词");
            progressBar.setMax(queue.size());
            progressBar.setProgress(queue.size());
            return;
        }
        pendingAdvance = () -> {
            pendingAdvance = null;
            if (token != playbackToken || !autoPlay) return;
            step(1);
        };
        handler.postDelayed(pendingAdvance, AUTO_ADVANCE_GAP_MS);
    }

    private void speakWord() {
        cancelPlayback();
        if (queue.isEmpty() || index < 0 || index >= queue.size()) return;
        StudyCard card = queue.get(index);
        if (card.detail == null || card.detail.word == null) return;
        sessionHeard.add(index);
        boolean spoken = ttsHelper.speakUs(card.detail.word.word);
        if (!spoken && ttsHelper.isUnavailable()) {
            Toast.makeText(this, R.string.tts_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void speakExample() {
        cancelPlayback();
        if (queue.isEmpty() || index < 0 || index >= queue.size()) return;
        StudyCard card = queue.get(index);
        String sentence = exampleSentence(card);
        if (sentence.isEmpty()) return;
        sessionHeard.add(index);
        ttsHelper.speakUs(sentence);
    }

    private void toggleAuto() {
        if (queue.isEmpty()) return;
        autoPlay = !autoPlay;
        autoBtn.setText(autoLabel());
        cancelPlayback();
        ttsHelper.stop();
        if (autoPlay) {
            autoReadCurrent();
        }
    }

    private void step(int delta) {
        int next = index + delta;
        if (next < 0 || next >= queue.size()) return;
        index = next;
        renderCurrent();
    }

    private void setActionEnabled(TextView view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.35f);
    }

    private TextView action(String text, android.view.View.OnClickListener click) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(themeColor(R.attr.wfAccent));
        view.setTextSize(13);
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        view.setOnClickListener(click);
        return view;
    }

    private int dp(int value) {
        return ThemeManager.dp(this, value);
    }

    private int themeColor(int attr) {
        return ThemeManager.color(this, attr);
    }

    @Override
    protected void onDestroy() {
        cancelPlayback();
        super.onDestroy();
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
    }
}
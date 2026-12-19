package com.myapp.myapplication.ui.coach;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.coach.CoachEvidence;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Targeted practice launched straight from a diagnosis finding.
 *
 * <p>The reviewer's point was fair: a diagnosis that only says "you should recall without
 * hints" leaves the learner with nothing to do. This screen turns three drills into
 * something that actually runs — spelling, ear training and context choice — and writes
 * real evidence back for each answer, so the next diagnosis has new data instead of the
 * same complaint.</p>
 */
public final class CoachDrillActivity extends AppCompatActivity {

    public static final String MODE_SPELLING = "spelling";
    public static final String MODE_LISTENING = "listening";
    public static final String MODE_READING = "reading";
    /** Not a drill of its own: the scenario challenge is the usage practice. */
    public static final String MODE_CHALLENGE = "challenge";

    private static final String EXTRA_WORD_ID = "extra_word_id";
    private static final String EXTRA_WORD = "extra_word";
    private static final String EXTRA_MEANING = "extra_meaning";
    private static final String EXTRA_PACK = "extra_pack";
    private static final String EXTRA_MODE = "extra_mode";

    private static final int ROUNDS = 3;

    private WordFlowApp app;
    private String mode = MODE_SPELLING;
    private String word = "";
    private String meaning = "";
    private String pack = "CET4";
    private long wordId;

    private LinearLayout body;
    private ScrollView scroll;
    private TtsHelper voice;
    private EditText input;
    private List<String> sentences = new ArrayList<>();
    private List<String> readingChoices = new ArrayList<>();
    private String readingProblem;
    private boolean readingReady;

    private int round;
    private int correctCount;
    private boolean hintThisRound;
    private boolean judging = false;

    public static Intent intentFor(Context context, long wordId, String word, String meaning,
                                   String pack, String mode) {
        Intent intent = new Intent(context, CoachDrillActivity.class);
        intent.putExtra(EXTRA_WORD_ID, wordId);
        intent.putExtra(EXTRA_WORD, word);
        intent.putExtra(EXTRA_MEANING, meaning);
        intent.putExtra(EXTRA_PACK, pack);
        intent.putExtra(EXTRA_MODE, mode);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        app = (WordFlowApp) getApplication();
        voice = new TtsHelper(this);

        wordId = getIntent().getLongExtra(EXTRA_WORD_ID, 0L);
        word = TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_WORD))
                ? "" : getIntent().getStringExtra(EXTRA_WORD);
        meaning = TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_MEANING))
                ? "" : getIntent().getStringExtra(EXTRA_MEANING);
        pack = TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_PACK))
                ? "CET4" : getIntent().getStringExtra(EXTRA_PACK);
        mode = TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_MODE))
                ? MODE_SPELLING : getIntent().getStringExtra(EXTRA_MODE);

        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        body.setPadding(pad, dp(20), pad, dp(24));
        scroll.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        // 语境题要用例句和干扰项，两者都在 Room 里；Room 不允许主线程查询，
        // 所以先画一个「准备中」占位，数据读完再出题。之前 reading 模式直接在
        // renderReading 里查库，进入即闪退。
        boolean needsDetail = wordId > 0 && (TextUtils.isEmpty(word)
                || TextUtils.isEmpty(meaning) || MODE_READING.equals(mode));
        if (needsDetail) {
            renderLoading();
            loadDetailAsync();
        } else {
            render();
        }
    }

    private void renderLoading() {
        body.removeAllViews();
        TextView title = new TextView(this);
        title.setText(modeTitle());
        title.setTextSize(19f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        body.addView(title);
        TextView hint = new TextView(this);
        hint.setText("正在从本地词库准备题目…");
        hint.setTextSize(13f);
        hint.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
        hint.setPadding(0, dp(10), 0, 0);
        body.addView(hint);
    }

    private void loadDetailAsync() {
        app.getAppExecutors().diskIO().execute(() -> {
            WordDetailPojo detail = app.getDatabase().wordDao().getWordDetailSync(wordId);
            String loadedWord = word;
            String loadedMeaning = meaning;
            List<String> loadedSentences = new ArrayList<>();
            List<String> loadedOptions = new ArrayList<>();
            String problem = null;
            if (detail != null && detail.word != null) {
                if (TextUtils.isEmpty(loadedWord)) {
                    loadedWord = detail.word.word;
                }
                if (TextUtils.isEmpty(loadedMeaning)) {
                    loadedMeaning = firstMeaning(detail);
                }
                if (detail.examples != null && !TextUtils.isEmpty(loadedWord)) {
                    for (WordExampleEntity example : detail.examples) {
                        String text = example == null ? "" : example.sentenceEn;
                        if (!TextUtils.isEmpty(text)
                                && text.toLowerCase().contains(loadedWord.toLowerCase())) {
                            loadedSentences.add(text.trim());
                        }
                    }
                }
            }
            if (MODE_READING.equals(mode)) {
                loadedOptions.addAll(choiceOptions(loadedMeaning));
                if (loadedSentences.isEmpty()) {
                    problem = "本地词库还没有这个词的例句，换一个词或先去背几轮再来练语境。";
                } else if (loadedOptions.size() < 2) {
                    problem = "词库干扰项不足（只有 " + loadedOptions.size()
                            + " 个释义），先去背几个词，系统才有可选的错误释义。";
                }
            }
            String finalWord = loadedWord;
            String finalMeaning = loadedMeaning;
            String finalProblem = problem;
            app.getAppExecutors().mainThread().execute(() -> {
                word = finalWord;
                meaning = finalMeaning;
                sentences = loadedSentences;
                readingChoices = loadedOptions;
                readingProblem = finalProblem;
                readingReady = true;
                render();
            });
        });
    }

    private List<String> choiceOptions(String correctMeaning) {
        List<String> options = new ArrayList<>();
        if (!TextUtils.isEmpty(correctMeaning)) {
            options.add(correctMeaning);
        }
        try {
            List<com.myapp.myapplication.data.local.dao.WordDao.Choice> pool =
                    app.getDatabase().wordDao().choicePool(pack);
            Collections.shuffle(pool);
            for (var choice : pool) {
                if (options.size() >= 4) {
                    break;
                }
                if (choice == null || TextUtils.isEmpty(choice.meaning)
                        || options.contains(choice.meaning)) {
                    continue;
                }
                options.add(choice.meaning);
            }
        } catch (RuntimeException ignored) {
            // 词库为空时由调用方给出明确提示，而不是让题目只剩一个选项。
        }
        Collections.shuffle(options);
        return options;
    }

    private int dp(int value) {
        return ThemeManager.dp(this, value);
    }

    private String modeTitle() {
        if (MODE_LISTENING.equals(mode)) {
            return "听音辨词训练";
        }
        if (MODE_READING.equals(mode)) {
            return "语境理解训练";
        }
        return "拼写强化训练";
    }

    private String modeDimension() {
        if (MODE_LISTENING.equals(mode)) {
            return CoachEvidence.LISTENING;
        }
        if (MODE_READING.equals(mode)) {
            return CoachEvidence.READING;
        }
        return CoachEvidence.SPELLING;
    }

    private void render() {
        body.removeAllViews();
        input = null;

        TextView title = new TextView(this);
        title.setText(modeTitle());
        title.setTextSize(19f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        body.addView(title);

        TextView target = new TextView(this);
        // 训练题的题干不能自带答案：拼写题只给中文释义，听音题什么都不给，
        // 语境题给挖空句子。之前这里直接把 word 印在标题下，等于把答案摊开。
        String header;
        if (MODE_SPELLING.equals(mode)) {
            header = TextUtils.isEmpty(meaning) ? "看中文写英文" : meaning;
        } else if (MODE_READING.equals(mode)) {
            header = "选一个最贴合句子的释义";
        } else {
            header = "只靠发音写出来";
        }
        target.setText(header);
        target.setTextSize(13f);
        target.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
        target.setPadding(0, dp(4), 0, dp(10));
        body.addView(target);

        TextView counter = new TextView(this);
        counter.setText("第 " + (round + 1) + " / " + ROUNDS + " 题     ·     已对 " + correctCount + " 题");
        counter.setTextSize(12f);
        counter.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        body.addView(counter);

        if (MODE_READING.equals(mode)) {
            renderReading();
        } else {
            renderTyping();
        }

        TextView footer = new TextView(this);
        footer.setText("每答一题都会记进掌握度：" + labelFor(modeDimension())
                + (hintThisRound ? "（这一题用了提示，不计入无提示）" : ""));
        footer.setTextSize(11f);
        footer.setTextColor(ThemeManager.color(this, R.attr.wfTextHint));
        footer.setPadding(0, dp(12), 0, 0);
        body.addView(footer);
    }

    private String labelFor(String dimension) {
        if (CoachEvidence.LISTENING.equals(dimension)) {
            return "听音辨词";
        }
        if (CoachEvidence.READING.equals(dimension)) {
            return "语境理解";
        }
        return "单词拼写";
    }

    private void renderTyping() {
        if (MODE_LISTENING.equals(mode) && voice != null) {
            voice.speakUs(word);
        }
        TextView prompt = new TextView(this);
        if (MODE_LISTENING.equals(mode)) {
            prompt.setText("听发音，写出这个单词");
        } else if (round == 0) {
            prompt.setText("看释义拼写（首字母提示：" + firstLetterHint() + "）");
        } else if (round == 1) {
            prompt.setText("看释义拼写（这一题没有首字母提示）");
        } else {
            prompt.setText("看释义默写，不许看提示");
        }
        prompt.setTextSize(14f);
        prompt.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        prompt.setPadding(0, dp(10), 0, dp(8));
        body.addView(prompt);

        if (MODE_LISTENING.equals(mode)) {
            TextView replay = new TextView(this);
            replay.setText(hintThisRound ? "已用过重听（这一题算提示）" : "再听一次（会算作提示）");
            replay.setTextSize(12f);
            replay.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
            replay.setPadding(0, 0, 0, dp(8));
            replay.setOnClickListener(view -> {
                hintThisRound = true;
                voice.speakUsSlow(word);
                render();
            });
            body.addView(replay);
        }

        input = new EditText(this);
        input.setHint("输入英文");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setTextSize(15f);
        body.addView(input);

        TextView check = new TextView(this);
        check.setText("检查");
        check.setTextSize(14f);
        check.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        check.setGravity(Gravity.END);
        check.setPadding(0, dp(10), 0, dp(6));
        check.setOnClickListener(view -> judgeTyping());
        body.addView(check);
    }

    private void judgeTyping() {
        if (judging || input == null) {
            return;
        }
        String guess = input.getText() == null ? "" : input.getText().toString().trim();
        if (guess.isEmpty()) {
            input.setError("先输入单词");
            return;
        }
        judging = true;
        hideKeyboard();
        boolean ok = word.equalsIgnoreCase(guess.trim());
        // Round 0 always carries a hint (first letter), later rounds only when the learner
        // asked for a replay; that is what the mastery gate reads as "independent".
        boolean hinted = hintThisRound || (MODE_SPELLING.equals(mode) && round == 0);
        CoachEvidence.report(app, wordId, word, modeDimension(), ok, hinted, guess);
        if (ok) {
            correctCount++;
        }
        advance(ok, guess);
    }

    private void renderReading() {
        if (!readingReady) {
            TextView waiting = new TextView(this);
            waiting.setText("正在准备例句…");
            waiting.setTextSize(14f);
            waiting.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
            waiting.setPadding(0, dp(10), 0, dp(10));
            body.addView(waiting);
            return;
        }
        if (readingProblem != null) {
            TextView blocked = new TextView(this);
            blocked.setText(readingProblem);
            blocked.setTextSize(14f);
            blocked.setTextColor(ThemeManager.color(this, R.attr.wfWarning));
            blocked.setPadding(0, dp(10), 0, dp(10));
            body.addView(blocked);
            TextView back = new TextView(this);
            back.setText("回到单词卡");
            back.setTextSize(14f);
            back.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
            back.setGravity(Gravity.CENTER);
            back.setPadding(0, dp(16), 0, dp(6));
            back.setOnClickListener(view -> finish());
            body.addView(back);
            return;
        }
        String sentence = sentences.isEmpty() ? "" : sentences.get(round % sentences.size());
        String blanked = blankOut(sentence);

        TextView prompt = new TextView(this);
        prompt.setText(blanked.isEmpty()
                ? "这个词出现在哪句话里最合适？"
                : blanked);
        prompt.setTextSize(15f);
        prompt.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        prompt.setPadding(0, dp(10), 0, dp(10));
        body.addView(prompt);

        for (String option : readingChoices) {
            TextView line = new TextView(this);
            line.setText("○  " + option);
            line.setTextSize(14f);
            line.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
            line.setPadding(dp(8), dp(10), dp(8), dp(10));
            line.setOnClickListener(view -> judgeReading(option));
            body.addView(line);
        }
    }

    private void judgeReading(String option) {
        if (judging) {
            return;
        }
        judging = true;
        boolean ok = !TextUtils.isEmpty(option) && option.equals(meaning);
        CoachEvidence.report(app, wordId, word, CoachEvidence.READING, ok, false, option);
        if (ok) {
            correctCount++;
        }
        advance(ok, option);
    }

    private void advance(boolean ok, String answer) {
        TextView verdict = new TextView(this);
        verdict.setText((ok ? "✓ 正确" : "✗ 不对，正确答案是 " + word)
                + (ok ? "" : "（你写的是 " + answer + "）"));
        verdict.setTextSize(13f);
        verdict.setTextColor(ThemeManager.color(this,
                ok ? R.attr.wfAccent : R.attr.wfWarning));
        verdict.setPadding(0, dp(12), 0, dp(6));
        body.addView(verdict);

        TextView next = new TextView(this);
        boolean last = round + 1 >= ROUNDS;
        next.setText(last ? "看本轮结果" : "下一题");
        next.setTextSize(14f);
        next.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        next.setGravity(Gravity.END);
        next.setPadding(0, dp(8), 0, dp(6));
        next.setOnClickListener(view -> {
            judging = false;
            if (last) {
                summary();
                return;
            }
            round++;
            hintThisRound = false;
            render();
        });
        body.addView(next);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void summary() {
        body.removeAllViews();
        input = null;
        TextView title = new TextView(this);
        title.setText("本轮完成");
        title.setTextSize(20f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        body.addView(title);

        TextView result = new TextView(this);
        result.setText(word + "  ·  " + correctCount + " / " + ROUNDS + " 题正确");
        result.setTextSize(15f);
        result.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        result.setPadding(0, dp(8), 0, dp(6));
        body.addView(result);

        TextView note = new TextView(this);
        note.setText(correctCount == ROUNDS
                ? "全对。证据已经记进掌握度，隔天再复测一次才会升级——同一天刷满不会再涨。"
                : "证据已记录。错的那几题说明这个词还没稳，回词卡看诊断会给出下一轮练法。");
        note.setTextSize(13f);
        note.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
        body.addView(note);

        TextView again = new TextView(this);
        again.setText("再练一轮");
        again.setTextSize(14f);
        again.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        again.setGravity(Gravity.CENTER);
        again.setPadding(0, dp(18), 0, dp(8));
        again.setOnClickListener(view -> {
            round = 0;
            correctCount = 0;
            hintThisRound = false;
            judging = false;
            render();
        });
        body.addView(again);

        TextView back = new TextView(this);
        back.setText("回到单词卡");
        back.setTextSize(14f);
        back.setTextColor(ThemeManager.color(this, R.attr.wfTextSecondary));
        back.setGravity(Gravity.CENTER);
        back.setPadding(0, dp(8), 0, dp(8));
        back.setOnClickListener(view -> finish());
        body.addView(back);
    }

    private String firstLetterHint() {
        if (word.length() <= 1) {
            return word;
        }
        StringBuilder hint = new StringBuilder();
        hint.append(word.charAt(0));
        for (int index = 1; index < word.length(); index++) {
            char character = word.charAt(index);
            hint.append(character == ' ' ? ' ' : '_');
        }
        return hint.toString();
    }

    private String firstMeaning(WordDetailPojo detail) {
        if (detail == null || detail.senses == null) {
            return "";
        }
        for (var sense : detail.senses) {
            if (sense != null && !TextUtils.isEmpty(sense.meaningZh)) {
                return sense.meaningZh;
            }
        }
        return "";
    }

    private String blankOut(String sentence) {
        if (TextUtils.isEmpty(sentence) || TextUtils.isEmpty(word)) {
            return sentence;
        }
        return sentence.replaceAll("(?i)\\b" + java.util.regex.Pattern.quote(word) + "\\b", "____");
    }

    private List<String> readingOptions() {
        List<String> options = new ArrayList<>();
        if (!TextUtils.isEmpty(meaning)) {
            options.add(meaning);
        }
        try {
            List<com.myapp.myapplication.data.local.dao.WordDao.Choice> pool =
                    app.getDatabase().wordDao().choicePool(pack);
            Collections.shuffle(pool);
            for (var choice : pool) {
                if (options.size() >= 4) {
                    break;
                }
                if (choice == null || TextUtils.isEmpty(choice.meaning)
                        || options.contains(choice.meaning)) {
                    continue;
                }
                options.add(choice.meaning);
            }
        } catch (RuntimeException ignored) {
            // A missing pack pool just makes the drill a one-option question instead of crashing.
        }
        Collections.shuffle(options);
        return options;
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager)
                getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null && input != null) {
            manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    @Override
    protected void onDestroy() {
        if (voice != null) {
            voice.shutdown();
        }
        super.onDestroy();
    }
}

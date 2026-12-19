package com.myapp.myapplication.ui.ai;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.AIStoryEntity;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.databinding.ActivityAiStoryBinding;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * AI contextual story generator, sentence-by-sentence reader, and comprehension quiz.
 */
public class AIStoryActivity extends AppCompatActivity {

    private ActivityAiStoryBinding binding;
    private AIStoryViewModel viewModel;
    private TtsHelper ttsHelper;
    private final Gson gson = new Gson();
    private String currentStoryEn = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiStoryBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAiStory, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ttsHelper = new TtsHelper(this);
        viewModel = new ViewModelProvider(this).get(AIStoryViewModel.class);

        setupSpinners();
        if(savedInstanceState==null && getIntent().hasExtra("learnWords")){
            binding.etTargetWords.setText(getIntent().getStringExtra("learnWords"));
            String pack=getIntent().getStringExtra("learnPack");
            for(int i=0;i<binding.spExamSystem.getCount();i++)
                if(binding.spExamSystem.getItemAtPosition(i).equals(pack)) binding.spExamSystem.setSelection(i);
        }
        setupListeners();
        observeCachedStories();
        ((WordFlowApp) getApplication()).getReviewRepository().observeTodayNewWords(15).observe(this, words -> {
            if (binding.etTargetWords.getText().length() == 0 && words != null && !words.isEmpty()) {
                binding.etTargetWords.setText(android.text.TextUtils.join(", ", words));
            }
        });
    }

    private void setupSpinners() {
        String[] systems = {"KAOYAN_1", "KAOYAN_2", "CET4", "CET6", "DAILY", "ACADEMIC"};
        String[] levels = {"B2", "B1", "C1", "A2", "C2"};
        binding.spExamSystem.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, systems));
        binding.spCefrLevel.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, levels));
    }

    private void setupListeners() {
        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnReadAloud.setOnClickListener(v -> ttsHelper.speakUs(currentStoryEn));

        binding.btnGenerateStory.setOnClickListener(v -> {
            List<String> words = parseWords(binding.etTargetWords.getText().toString());
            if (words.isEmpty()) {
                binding.tvErrorMsg.setVisibility(View.VISIBLE);
                binding.tvErrorMsg.setText("请至少输入 1 个目标英文单词");
                return;
            }
            String exam = (String) binding.spExamSystem.getSelectedItem();
            String cefr = (String) binding.spCefrLevel.getSelectedItem();
            String theme = binding.etTheme.getText().toString().trim();
            if (theme.isEmpty()) theme = "Academic Growth";

            viewModel.generateStory(words, exam, cefr, theme).observe(this, res -> {
                if (res == null) return;
                if (res.status == Resource.Status.LOADING) {
                    binding.btnGenerateStory.setEnabled(false);
                    binding.progressLoading.setVisibility(View.VISIBLE);
                    binding.tvErrorMsg.setVisibility(View.GONE);
                } else if (res.status == Resource.Status.SUCCESS && res.data != null) {
                    binding.btnGenerateStory.setEnabled(true);
                    binding.btnGenerateStory.setText("生成故事");
                    binding.progressLoading.setVisibility(View.GONE);
                    renderStory(res.data);
                } else if (res.status == Resource.Status.ERROR) {
                    binding.btnGenerateStory.setEnabled(true);
                    binding.btnGenerateStory.setText("重试生成");
                    binding.progressLoading.setVisibility(View.GONE);
                    binding.tvErrorMsg.setVisibility(View.VISIBLE);
                    binding.tvErrorMsg.setText(res.message);
                }
            });
        });
    }

    private void observeCachedStories() {
        viewModel.observeRecentStories().observe(this, stories -> {
            if (stories != null && !stories.isEmpty() && currentStoryEn.isEmpty()) {
                renderStory(stories.get(0));
            }
        });
    }

    private void renderStory(AIStoryEntity story) {
        binding.layoutStoryResult.setVisibility(View.VISIBLE);
        binding.tvStoryTitle.setText(story.title);
        currentStoryEn = story.contentEn != null ? story.contentEn : "";

        Type listStrType = new TypeToken<List<String>>() {}.getType();
        List<String> targetWords = gson.fromJson(story.targetWordsJson, listStrType);
        binding.tvStoryContent.setText(highlightTargetWords(currentStoryEn, targetWords));
        var readingPrefs = com.myapp.myapplication.core.theme.ThemeManager.preferences(this);
        binding.tvStoryContent.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                15f * readingPrefs.fontScale() / 100f);
        binding.tvStoryContent.setLineSpacing(0, readingPrefs.lineSpacing() / 100f);

        Type sentType = new TypeToken<List<AiDtos.StorySentence>>() {}.getType();
        List<AiDtos.StorySentence> sentences = gson.fromJson(story.sentencesJson, sentType);
        renderSentences(sentences);

        Type quizType = new TypeToken<List<AiDtos.QuizItem>>() {}.getType();
        List<AiDtos.QuizItem> quizList = gson.fromJson(story.quizJson, quizType);
        renderQuiz(quizList);
    }

    private SpannableString highlightTargetWords(String text, List<String> words) {
        SpannableString ss = new SpannableString(text);
        if (words == null) return ss;
        String lowerText = text.toLowerCase(Locale.ROOT);
        int cyan = themeColor(R.attr.wfAccent);
        for (String w : words) {
            if (TextUtils.isEmpty(w)) continue;
            String lw = w.trim().toLowerCase(Locale.ROOT);
            int idx = lowerText.indexOf(lw);
            while (idx >= 0) {
                ss.setSpan(new ForegroundColorSpan(cyan), idx, idx + lw.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ss.setSpan(new StyleSpan(Typeface.BOLD), idx, idx + lw.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                idx = lowerText.indexOf(lw, idx + lw.length());
            }
        }
        return ss;
    }

    private void renderSentences(List<AiDtos.StorySentence> sentences) {
        binding.containerSentences.removeAllViews();
        if (sentences == null) return;
        int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        for (AiDtos.StorySentence s : sentences) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_glass_card);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
            card.setLayoutParams(lp);

            TextView tvEn = new TextView(this);
            tvEn.setText(s.en);
            tvEn.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvEn.setTextSize(14f);
            card.addView(tvEn);

            TextView tvZh = new TextView(this);
            tvZh.setText(s.zh);
            tvZh.setTextColor(themeColor(R.attr.wfTextSecondary));
            tvZh.setTextSize(13f);
            tvZh.setPadding(0, 6, 0, 0);
            card.addView(tvZh);

            if (!TextUtils.isEmpty(s.grammarNote)) {
                TextView tvGrammar = new TextView(this);
                tvGrammar.setText("语法：" + s.grammarNote);
                tvGrammar.setTextColor(themeColor(R.attr.wfAccent));
                tvGrammar.setTextSize(12f);
                tvGrammar.setPadding(0, 6, 0, 0);
                card.addView(tvGrammar);
            }
            card.setOnClickListener(v -> ttsHelper.speakUs(s.en));
            binding.containerSentences.addView(card);
        }
    }

    private void renderQuiz(List<AiDtos.QuizItem> quizList) {
        binding.containerQuiz.removeAllViews();
        if (quizList == null) return;
        int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        for (int i = 0; i < quizList.size(); i++) {
            AiDtos.QuizItem q = quizList.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_glass_card);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
            card.setLayoutParams(lp);

            TextView tvQ = new TextView(this);
            tvQ.setText((i + 1) + ". " + q.question);
            tvQ.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvQ.setTextSize(14f);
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

            TextView tvFeedback = new TextView(this);
            tvFeedback.setVisibility(View.GONE);
            tvFeedback.setTextSize(12f);
            tvFeedback.setPadding(0, 8, 0, 0);
            card.addView(tvFeedback);

            rg.setOnCheckedChangeListener((group, checkedId) -> {
                View selected = group.findViewById(checkedId);
                if (selected != null && selected.getTag() instanceof Integer) {
                    int chosen = (Integer) selected.getTag();
                    boolean correct = chosen == q.answerIndex;
                    tvFeedback.setVisibility(View.VISIBLE);
                    tvFeedback.setTextColor(themeColor(correct ? R.attr.wfSuccess : R.attr.wfError));
                    tvFeedback.setText((correct ? "✓ 回答正确！" : "✗ 回答有误。") + " 解析：" + q.explanationZh);
                }
            });

            binding.containerQuiz.addView(card);
        }
    }

    private List<String> parseWords(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) return list;
        for (String part : raw.split("[,，\\s]+")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

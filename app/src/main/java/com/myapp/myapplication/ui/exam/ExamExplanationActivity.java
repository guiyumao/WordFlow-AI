package com.myapp.myapplication.ui.exam;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.remote.dto.ExamDtos;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.databinding.ActivityExamExplanationBinding;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Displays AI exam question explanation with explicit answer verification status and follow-up Q&A.
 */
public class ExamExplanationActivity extends AppCompatActivity {

    public static final String EXTRA_Q_ID = "extra_q_id";
    public static final String EXTRA_STEM = "extra_stem";
    public static final String EXTRA_OPTIONS_JSON = "extra_options_json";
    public static final String EXTRA_PASSAGE = "extra_passage";
    public static final String EXTRA_OFFICIAL_ANS = "extra_official_ans";
    public static final String EXTRA_ANS_STATUS = "extra_ans_status";
    public static final String EXTRA_USER_ANS = "extra_user_ans";

    private ActivityExamExplanationBinding binding;
    private ExamRepository examRepository;
    private final Gson gson = new Gson();

    private String qId, stem, passage, officialAns, ansStatus, userAns;
    private List<String> options = Collections.emptyList();
    private boolean bookmarked = false;

    public static Intent newIntent(Context context, String qId, String stem, String optionsJson,
                                   String passage, String officialAns, String ansStatus, String userAns) {
        Intent i = new Intent(context, ExamExplanationActivity.class);
        i.putExtra(EXTRA_Q_ID, qId);
        i.putExtra(EXTRA_STEM, stem);
        i.putExtra(EXTRA_OPTIONS_JSON, optionsJson);
        i.putExtra(EXTRA_PASSAGE, passage);
        i.putExtra(EXTRA_OFFICIAL_ANS, officialAns);
        i.putExtra(EXTRA_ANS_STATUS, ansStatus);
        i.putExtra(EXTRA_USER_ANS, userAns);
        return i;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityExamExplanationBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootExamExplain, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        examRepository = ((WordFlowApp) getApplication()).getExamRepository();

        qId = getIntent().getStringExtra(EXTRA_Q_ID);
        stem = getIntent().getStringExtra(EXTRA_STEM);
        passage = getIntent().getStringExtra(EXTRA_PASSAGE);
        officialAns = getIntent().getStringExtra(EXTRA_OFFICIAL_ANS);
        ansStatus = getIntent().getStringExtra(EXTRA_ANS_STATUS);
        userAns = getIntent().getStringExtra(EXTRA_USER_ANS);
        String optJson = getIntent().getStringExtra(EXTRA_OPTIONS_JSON);
        if (!TextUtils.isEmpty(optJson)) {
            Type t = new TypeToken<List<String>>() {}.getType();
            List<String> parsed = gson.fromJson(optJson, t);
            if (parsed != null) options = parsed;
        }

        binding.tvStem.setText(stem);
        boolean practice = "PRACTICE_KEY".equals(ansStatus);
        boolean official = "OFFICIAL_VERIFIED".equals(ansStatus) && !TextUtils.isEmpty(officialAns);
        binding.tvAnswerCompare.setText("你的作答：" + (TextUtils.isEmpty(userAns) ? "未作答" : userAns)
                + (official ? "   |   官方答案：" + officialAns
                : practice ? "   |   练习参考答案：" + officialAns : "   |   答案待核对"));

        if (!official) {
            binding.tvUnverifiedBanner.setVisibility(View.VISIBLE);
            binding.tvUnverifiedBanner.setText(practice ? "练习题 · AI 解析仅供参考"
                    : "⚠ 缺少官方核实答案，AI 解析仅供参考。");
        }

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnBookmark.setOnClickListener(v -> {
            bookmarked = !bookmarked;
            examRepository.setBookmarked(qId, bookmarked);
            binding.btnBookmark.setText(bookmarked ? "★ 已收藏" : "☆ 收藏");
        });

        binding.btnSendFollowUp.setOnClickListener(v -> {
            String followUp = binding.etFollowUp.getText().toString().trim();
            if (!followUp.isEmpty()) {
                binding.etFollowUp.setText("");
                requestExplanation(followUp);
            }
        });

        requestExplanation("");
    }

    private void requestExplanation(String followUp) {
        ExamDtos.ExplainRequest req = new ExamDtos.ExplainRequest(
                qId, stem, options, passage == null ? "" : passage,
                officialAns == null ? "" : officialAns,
                ansStatus == null ? "UNVERIFIED" : ansStatus,
                followUp
        );
        examRepository.explainQuestion(req).observe(this, res -> {
            if (res == null) return;
            if (res.status == Resource.Status.LOADING) {
                binding.progressExplain.setVisibility(View.VISIBLE);
            } else if (res.status == Resource.Status.SUCCESS && res.data != null) {
                binding.progressExplain.setVisibility(View.GONE);
                binding.layoutExplainResult.setVisibility(View.VISIBLE);
                renderExplain(res.data);
            } else if (res.status == Resource.Status.ERROR) {
                binding.progressExplain.setVisibility(View.GONE);
                Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void renderExplain(ExamDtos.ExplainResponse data) {
        StringBuilder sb = new StringBuilder();
        if (!Boolean.FALSE.equals(data.isPreview) && (data.disclaimerZh == null
                || !data.disclaimerZh.startsWith("示例预览"))) {
            sb.append("【示例预览】\n\n");
        }
        if (!TextUtils.isEmpty(data.disclaimerZh)) {
            sb.append("【说明】").append(data.disclaimerZh).append("\n\n");
        }
        sb.append("【原文定位】\n").append(data.passageLocation).append("\n\n");
        if (data.optionAnalyses != null && !data.optionAnalyses.isEmpty()) {
            sb.append("【选项逐一分析】\n");
            for (String o : data.optionAnalyses) {
                sb.append("• ").append(o).append("\n");
            }
            sb.append("\n");
        }
        if (data.keyVocab != null && !data.keyVocab.isEmpty()) {
            sb.append("【核心词汇】").append(TextUtils.join(" · ", data.keyVocab)).append("\n\n");
        }
        if (data.grammarPoints != null && !data.grammarPoints.isEmpty()) {
            sb.append("【语法长难句】\n").append(TextUtils.join("\n", data.grammarPoints)).append("\n\n");
        }
        sb.append("【解题技巧】\n").append(data.solvingTipsZh);
        binding.tvExplainBody.setText(sb.toString());
    }
}

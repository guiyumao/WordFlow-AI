package com.myapp.myapplication.ui.ai;

import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.databinding.ActivityAiWritingBinding;
import com.myapp.myapplication.core.theme.ThemeManager;

public class AIWritingActivity extends AppCompatActivity {

    private ActivityAiWritingBinding binding;
    private AIRepository aiRepository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiWritingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAiWriting, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        aiRepository = ((WordFlowApp) getApplication()).getAiRepository();
        String[] types = {"KAOYAN_1", "KAOYAN_2", "CET4", "CET6", "ACADEMIC"};
        binding.spExamType.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, types));

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnWritingHistory.setOnClickListener(view -> PracticeHistoryDialog.show(this,
                aiRepository.observePracticeHistory("writing"), record -> {
                    binding.etEssayInput.setText(record.sourceText);
                    var response = new com.google.gson.Gson().fromJson(record.result, AiDtos.WritingCorrectResponse.class);
                    renderResult(record.sourceText, response);
                }));
        binding.btnCorrectWriting.setOnClickListener(v -> {
            String text = binding.etEssayInput.getText().toString().trim();
            if (text.length() < 5) {
                Toast.makeText(this, "请输入至少 5 个字符的英文内容", Toast.LENGTH_SHORT).show();
                return;
            }
            String exam = (String) binding.spExamType.getSelectedItem();
            aiRepository.correctWriting("Personal Essay", text, exam).observe(this, res -> {
                if (res == null) return;
                binding.btnCorrectWriting.setEnabled(res.status != Resource.Status.LOADING);
                if (res.status == Resource.Status.SUCCESS && res.data != null) {
                    renderResult(text, res.data);
                } else if (res.status == Resource.Status.ERROR) {
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void renderResult(String original, AiDtos.WritingCorrectResponse r) {
        binding.layoutWritingResult.setVisibility(View.VISIBLE);
        SpannableString marked = new SpannableString(original);
        highlightWriting(r, marked);
        binding.tvWritingOriginal.setText(marked);
        StringBuilder sb = new StringBuilder();
        sb.append("【综合评价】\n").append(r.summaryZh).append("\n\n");
        sb.append("【客观语法/拼写错误】\n");
        if (r.objectiveErrors == null || r.objectiveErrors.isEmpty()) {
            sb.append(r.isPreview ? "• 配置 AI 模型后可获取批改。\n" : "• 未发现明显客观语法错误。\n");
        } else {
            for (AiDtos.WritingErrorItem e : r.objectiveErrors) {
                sb.append("• ").append(e.original).append(" → ").append(e.correction)
                        .append("（").append(e.reasonZh).append("）\n");
            }
        }
        sb.append("\n【表达风格建议】\n");
        if (r.styleSuggestions != null) {
            for (AiDtos.WritingStyleItem s : r.styleSuggestions) {
                sb.append("• ").append(s.suggestion).append("（").append(s.reasonZh).append("）\n");
            }
        }
        sb.append("\n【修正参考文本】\n").append(r.correctedText).append("\n\n");
        sb.append("【参考估分说明】\n").append(r.estScoreNote);
        binding.tvWritingReport.setText(sb.toString());
    }

    private void highlightWriting(AiDtos.WritingCorrectResponse report, SpannableString marked) {
        if (report.objectiveErrors == null) return;
        for (var error : report.objectiveErrors) {
            if (error == null || error.original == null || error.original.isEmpty()) continue;
            int at = marked.toString().indexOf(error.original);
            if (at >= 0) marked.setSpan(new ForegroundColorSpan(themeColor(R.attr.wfError)),
                    at, at + error.original.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

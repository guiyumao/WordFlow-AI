package com.myapp.myapplication.ui.diagnosis;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.diagnosis.DiagnosisEngine;
import com.myapp.myapplication.core.diagnosis.DiagnosisInput;
import com.myapp.myapplication.data.repository.DiagnosisRepository;
import com.myapp.myapplication.databinding.ActivityDiagnosisBinding;
import com.myapp.myapplication.ui.plan.TodayPlanActivity;

/**
 * Read-only diagnosis screen. Findings are rendered from {@link DiagnosisEngine} output; the raw
 * counters are always shown alongside so the user can judge whether the conclusion is warranted.
 */
public class DiagnosisActivity extends AppCompatActivity {

    private ActivityDiagnosisBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.myapp.myapplication.core.theme.ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        binding = ActivityDiagnosisBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(),(v,insets)->{
            var bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnGoPlan.setOnClickListener(v ->
                startActivity(new Intent(this, TodayPlanActivity.class)));
        binding.tvStats.setText("正在统计本机学习记录…");

        DiagnosisRepository repository = new DiagnosisRepository(
                ((WordFlowApp) getApplication()).getDatabase(),
                ((WordFlowApp) getApplication()).getAppExecutors());
        repository.load(this::render);
    }

    private void render(DiagnosisRepository.DiagnosisReport report) {
        if (report == null) {
            binding.tvStats.setText("统计失败，请稍后重试");
            return;
        }
        DiagnosisInput in = report.input;
        if(in.planTasksTotal>0){
            binding.taskRatio.setVisibility(View.VISIBLE);
            binding.taskRatio.setText(getString(R.string.task_ratio,in.planTasksDone,in.planTasksTotal));
            binding.taskBar.setVisibility(View.VISIBLE);
            binding.taskBar.setMax(in.planTasksTotal);
            binding.taskBar.setProgress(in.planTasksDone);
        }
        binding.tvStats.setText(
                "已学单词 " + in.learnedWords + " 个 · 复习记录 " + in.reviewCount + " 条\n"
                        + "累计遗忘 " + in.lapseCount + " 次 · 到期卡片 " + in.dueBacklog + " 张\n"
                        + "未解决错题 " + in.wrongQuestionCount + " 道 · 已完成模考 "
                        + in.examAttempts + " 次\n"
                        + "近 7 天口语 " + in.speakingEventsLast7Days + " 次 · 写作 "
                        + in.writingEventsLast7Days + " 次\n"
                        + "近 7 天任务完成 " + in.planTasksDone + "/" + in.planTasksTotal
                        + " · 正式学习事件 " + in.formalEventCount + " 条");

        binding.containerFindings.removeAllViews();
        for (DiagnosisEngine.Finding finding : report.findings) {
            binding.containerFindings.addView(buildCard(finding));
        }
    }

    private View buildCard(DiagnosisEngine.Finding finding) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        card.setTag("wf_glass");
        int padding = Math.round(getResources().getDisplayMetrics().density * 14);
        card.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = padding / 2;
        card.setLayoutParams(params);

        TextView title = new TextView(this);
        title.setText(severityLabel(finding.severity) + " · " + finding.title);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(themeColor(R.attr.wfTextPrimary, 0xFF222222));
        card.addView(title);

        TextView detail = new TextView(this);
        detail.setText(finding.detail);
        detail.setTextSize(12);
        detail.setPadding(0, padding / 2, 0, 0);
        detail.setTextColor(themeColor(R.attr.wfTextSecondary, 0xFF666666));
        card.addView(detail);

        if (finding.sampleSize > 0) {
            TextView sample = new TextView(this);
            sample.setText("依据样本：" + finding.sampleSize + " 条记录");
            sample.setTextSize(10);
            sample.setPadding(0, padding / 2, 0, 0);
            sample.setTextColor(themeColor(R.attr.wfTextHint, 0xFF999999));
            card.addView(sample);
        }
        return card;
    }

    private int themeColor(int attr, int fallback) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (getTheme().resolveAttribute(attr, value, true)) {
            return value.data;
        }
        return fallback;
    }

    private static String severityLabel(DiagnosisEngine.Severity severity) {
        switch (severity) {
            case HIGH:
                return "优先处理";
            case MEDIUM:
                return "建议关注";
            case LOW:
                return "可以改进";
            default:
                return "说明";
        }
    }
}

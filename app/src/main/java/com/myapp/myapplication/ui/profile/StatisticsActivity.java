package com.myapp.myapplication.ui.profile;

import android.os.Bundle;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.SyncDtos;
import com.myapp.myapplication.databinding.ActivityStatisticsBinding;

import retrofit2.Response;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Personal learning analytics dashboard combining local Room metrics and backend diagnostics.
 */
public class StatisticsActivity extends AppCompatActivity {

    private ActivityStatisticsBinding binding;
    private int masteredCount = 0;
    private int wordbookCount = 0;
    private int completedExams = 0;
    private int unresolvedWrong = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityStatisticsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootStatistics, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.btnBack.setOnClickListener(v -> finish());

        WordFlowApp app = (WordFlowApp) getApplication();
        AppDatabase db = app.getDatabase();
        binding.dashboardCalendar.setOnClickListener(v -> startActivity(new android.content.Intent(this,
                com.myapp.myapplication.ui.checkin.CheckInCalendarActivity.class)));
        app.getCheckInRepository().observeSummary().observe(this, summary -> {
            if (summary == null) return;
            var group = binding.dashboardCheckinWeek;
            group.removeAllViews();
            var palette = ThemeManager.palette(this);
            var today = com.myapp.myapplication.core.time.DayKeys.today();
            for (int offset = 6; offset >= 0; offset--) {
                var date = today.minusDays(offset);
                var cell = com.myapp.myapplication.databinding.ItemCheckinDayBinding.inflate(
                        getLayoutInflater(), group, false);
                cell.tvDayLabel.setText(com.myapp.myapplication.core.time.DayKeys.weekdayShort(date));
                cell.tvDayNumber.setText(String.valueOf(date.getDayOfMonth()));
                boolean checked = summary.checkedDates.contains(date);
                var shape = new android.graphics.drawable.GradientDrawable();
                shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                shape.setColor(checked ? palette.primary : palette.surface);
                cell.dayCircle.setBackground(shape);
                if (checked) cell.tvDayNumber.setTextColor(palette.onPrimary);
                cell.getRoot().setContentDescription(date + (checked ? " 已签到" : " 未签到"));
                group.addView(cell.getRoot());
            }
        });
        app.getCheckInRepository().refreshSummary(null);

        db.userWordProgressDao().observeMasteredCount().observe(this, c -> {
            masteredCount = c != null ? c : 0;
            renderLocal();
        });
        db.userWordProgressDao().observeWordbookCount().observe(this, c -> {
            wordbookCount = c != null ? c : 0;
            renderLocal();
        });
        db.examDao().observeCompletedAttemptCount().observe(this, c -> {
            completedExams = c != null ? c : 0;
            renderLocal();
        });
        db.examDao().observeUnresolvedWrongCount().observe(this, c -> {
            unresolvedWrong = c != null ? c : 0;
            renderLocal();
        });

        var firstDay = java.time.LocalDate.now().minusDays(6);
        long start = firstDay.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        db.reviewLogDao().observeDailyTotals(start).observe(this, days -> {
            if (days == null) return;
            binding.weeklyReviewChart.showWeek(firstDay, days);
            int total = 0;
            int passed = 0;
            for (var day : days) {
                total += day.ratings;
                passed += day.passed;
            }
            binding.tvWeeklyReview.setText(total == 0 ? "近 7 天暂无评分记录"
                    : "近 7 天评分 " + total + " 次 · 掌握和简单 " + Math.round(100f * passed / total) + "%");
        });
        db.userWordProgressDao().observePackTotals().observe(this, packs -> {
            if (packs == null) return;
            StringBuilder overview = new StringBuilder();
            for (var pack : packs) {
                if (overview.length() > 0) overview.append('\n');
                overview.append(pack.name).append("  ").append(pack.mastered).append(" / ").append(pack.total);
            }
            binding.tvPackStats.setText(overview);
        });

        loadBackendInsights(app, db);
    }

    private void renderLocal() {
        binding.tvStatsVocab.setText(
                "已掌握词汇：" + masteredCount + " 词\n生词本收录：" + wordbookCount + " 词"
        );
        binding.tvStatsExam.setText(
                "已完成模考/真题：" + completedExams + " 次\n待解决错题：" + unresolvedWrong + " 题"
        );
    }

    private void loadBackendInsights(WordFlowApp app, AppDatabase db) {
        app.getAppExecutors().networkIO().execute(() -> {
            try {
                WordFlowApiService api = RetrofitClient.createService(db.userSettingDao(), WordFlowApiService.class);
                Response<ApiResponse<SyncDtos.DashboardResponse>> resp = api.getDashboardStats().execute();
                if (resp.isSuccessful() && resp.body() != null && resp.body().data != null
                        && resp.body().data.weakPoints != null) {
                    String joined = "• " + TextUtils.join("\n• ", resp.body().data.weakPoints);
                    runOnUiThread(() -> binding.tvWeakPoints.setText(joined));
                    return;
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> binding.tvWeakPoints.setText(
                    unresolvedWrong > 0
                            ? "• 当前有 " + unresolvedWrong + " 道真题错题待巩固，建议前往「错题本」重练。"
                            : "• 本地学习状态良好，建议坚持每日 FSRS 复习与 AI 语境短文训练。"
            ));
        });
    }
}

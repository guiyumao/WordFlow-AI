package com.myapp.myapplication.ui.checkin;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePalette;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.repository.CheckInRepository;
import com.myapp.myapplication.databinding.ActivityCheckinCalendarBinding;
import com.myapp.myapplication.databinding.ItemAchievementBinding;
import com.myapp.myapplication.databinding.ItemCalendarDayBinding;
import com.myapp.myapplication.databinding.DialogDayDetailBinding;
import com.myapp.myapplication.data.local.dao.StudyStatsDao;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Standalone learning calendar: real check-in history plus activity derived from the user's
 * review / exam / AI records. Month switching is data driven, never a static mock.
 */
public class CheckInCalendarActivity extends AppCompatActivity {

    private ActivityCheckinCalendarBinding binding;
    private CheckInRepository repository;
    private YearMonth displayedMonth = YearMonth.now();
    private CheckInRepository.MonthData currentMonthData;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        binding = ActivityCheckinCalendarBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        repository = ((WordFlowApp) getApplication()).getCheckInRepository();
        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnPrevMonth.setOnClickListener(v -> {
            displayedMonth = displayedMonth.minusMonths(1);
            loadMonth();
        });
        binding.btnNextMonth.setOnClickListener(v -> {
            displayedMonth = displayedMonth.plusMonths(1);
            loadMonth();
        });
        binding.btnBackToday.setOnClickListener(v -> {
            displayedMonth = YearMonth.now();
            loadMonth();
        });

        buildWeekHeader();
        loadMonth();
        observeAchievements();
        repository.refreshSummary(null);
        repository.refreshAchievements();
    }

    private void buildWeekHeader() {
        binding.layoutWeekHeader.removeAllViews();
        String[] labels = {"一", "二", "三", "四", "五", "六", "日"};
        for (String label : labels) {
            TextView view = new TextView(this);
            view.setText(label);
            view.setTextSize(11);
            view.setGravity(Gravity.CENTER);
            view.setTextColor(ThemeManager.palette(this).textSecondary);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            binding.layoutWeekHeader.addView(view, params);
        }
    }

    private void loadMonth() {
        binding.tvMonthLabel.setText(displayedMonth.getYear() + " 年 "
                + displayedMonth.getMonthValue() + " 月");
        binding.btnBackToday.setVisibility(
                displayedMonth.equals(YearMonth.now()) ? View.GONE : View.VISIBLE);
        repository.loadMonth(displayedMonth, data -> {
            currentMonthData = data;
            renderCalendar(data);
            binding.tvMonthCount.setText(String.valueOf(data.checkInCount));
            binding.tvLongestStreak.setText(String.valueOf(data.longest));
            binding.tvCurrentStreak.setText(String.valueOf(data.currentStreak));
            binding.tvMonthDuration.setText("本月学习时长 "
                    + CheckInRepository.formatDuration(data.monthSeconds));
        });
        repository.observeSummary().observe(this, summary -> {
            if (summary == null) return;
            binding.tvCalendarTotal.setText("总签到 " + summary.total + " 天");
            binding.tvCurrentStreak.setText(String.valueOf(summary.streak));
            binding.tvLongestStreak.setText(String.valueOf(summary.longest));
        });
    }

    private void renderCalendar(CheckInRepository.MonthData data) {
        binding.layoutCalendarGrid.removeAllViews();
        ThemePalette palette = ThemeManager.palette(this);
        LocalDate today = DayKeys.today();
        int offset = displayedMonth.atDay(1).getDayOfWeek().getValue() - 1; // Monday-first
        int days = displayedMonth.lengthOfMonth();
        int totalCells = offset + days;
        int rows = (int) Math.ceil(totalCells / 7.0);

        LinearLayout row = null;
        for (int index = 0; index < rows * 7; index++) {
            if (index % 7 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                binding.layoutCalendarGrid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            int dayOfMonth = index - offset + 1;
            if (dayOfMonth < 1 || dayOfMonth > days) {
                View spacer = new View(this);
                row.addView(spacer, cellParams);
                continue;
            }
            LocalDate date = displayedMonth.atDay(dayOfMonth);
            ItemCalendarDayBinding cell = ItemCalendarDayBinding.inflate(
                    LayoutInflater.from(this), row, false);
            cell.tvCalendarDay.setText(String.valueOf(dayOfMonth));
            boolean checked = data.checkInKeys.contains(DayKeys.key(date));
            boolean isToday = date.equals(today);
            boolean future = date.isAfter(today);
            Integer activityCount = data.activity.get(DayKeys.key(date));

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            if (checked) {
                circle.setColor(palette.accent);
                cell.tvCalendarDay.setTextColor(palette.onPrimary);
                cell.tvCalendarDay.setTypeface(null, android.graphics.Typeface.BOLD);
            } else if (isToday) {
                circle.setColor(ThemeManager.withAlpha(palette.accent, 26));
                circle.setStroke(ThemeManager.dp(this, 1.4f), palette.accent);
                cell.tvCalendarDay.setTextColor(palette.accent);
                cell.tvCalendarDay.setTypeface(null, android.graphics.Typeface.BOLD);
            } else {
                circle.setColor(android.graphics.Color.TRANSPARENT);
                cell.tvCalendarDay.setTextColor(future
                        ? ThemeManager.withAlpha(palette.textHint, 120) : palette.textPrimary);
                cell.tvCalendarDay.setTypeface(null, android.graphics.Typeface.NORMAL);
            }
            cell.dayBadge.setBackground(circle);

            if (activityCount != null && activityCount > 0) {
                cell.activityDot.setVisibility(View.VISIBLE);
                int levelAlpha = activityCount >= 12 ? 235 : (activityCount >= 5 ? 170 : 105);
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(ThemeManager.withAlpha(palette.primary, levelAlpha));
                cell.activityDot.setBackground(dot);
            } else {
                cell.activityDot.setVisibility(View.GONE);
            }

            cell.getRoot().setOnClickListener(v -> showDayDetail(date));
            row.addView(cell.getRoot(), cellParams);
        }
    }

    private void showDayDetail(LocalDate date) {
        repository.loadDayDetail(date, detail -> {
            DialogDayDetailBinding dialogBinding = DialogDayDetailBinding.inflate(getLayoutInflater());
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setView(dialogBinding.getRoot())
                    .create();
            // The card itself is the only background: drop the window's own panel so the
            // rounded dialog never shows a second, offset rectangle behind it.
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(
                        new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                android.view.WindowManager.LayoutParams params =
                        dialog.getWindow().getAttributes();
                params.width = getResources().getDisplayMetrics().widthPixels
                        - ThemeManager.dp(this, 48);
                dialog.getWindow().setAttributes(params);
            }
            String[] weekdays = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
            dialogBinding.tvDayTitle.setText(date.getMonthValue() + " 月 "
                    + date.getDayOfMonth() + " 日 · "
                    + weekdays[date.getDayOfWeek().getValue() - 1]);
            if (detail.future) {
                dialogBinding.tvDayStatus.setText("未来日期 · 不可提前签到");
                dialogBinding.tvDayStatus.setTextColor(ThemeManager.palette(this).textHint);
                dialogBinding.tvDayMetrics.setText("签到只能记录当天，日历不会生成任何虚假的学习数据。");
            } else if (!detail.checkedIn) {
                dialogBinding.tvDayStatus.setText("未签到");
                if (detail.stat.activityTotal() > 0) {
                    dialogBinding.tvDayMetrics.setText("当天有学习记录但未主动签到：\n"
                            + metricsText(detail));
                } else {
                    dialogBinding.tvDayMetrics.setText("当天没有签到，也没有学习记录。");
                }
            } else {
                dialogBinding.tvDayStatus.setText("已签到");
                if (detail.stat.activityTotal() == 0) {
                    dialogBinding.tvDayMetrics.setText(R.string.checkin_no_record);
                } else {
                    dialogBinding.tvDayMetrics.setText(metricsText(detail));
                }
            }
            dialogBinding.btnDayClose.setOnClickListener(v -> dialog.dismiss());
            dialog.show();
        });
    }

    private String metricsText(CheckInRepository.DayDetail detail) {
        StudyStatsDao.DayStat stat = detail.stat;
        StringBuilder builder = new StringBuilder();
        builder.append("新学单词：").append(stat.newWords).append(" 个\n");
        builder.append("复习评分：").append(stat.reviews).append(" 次\n");
        builder.append("真题练习：").append(stat.exams).append(" 套\n");
        builder.append("AI 学习：").append(stat.aiSessions).append(" 次\n");
        builder.append("学习时长：").append(CheckInRepository.formatDuration(stat.durationSec));
        if (detail.goalPercent > 0) {
            builder.append("\n当日目标完成率：").append(detail.goalPercent).append("%");
        }
        return builder.toString();
    }

    private void observeAchievements() {
        repository.observeAchievements().observe(this, this::renderAchievements);
    }

    private void renderAchievements(List<CheckInRepository.AchievementRow> rows) {
        if (rows == null || binding == null) return;
        binding.layoutAchievements.removeAllViews();
        ThemePalette palette = ThemeManager.palette(this);
        for (CheckInRepository.AchievementRow row : rows) {
            ItemAchievementBinding item = ItemAchievementBinding.inflate(
                    getLayoutInflater(), binding.layoutAchievements, false);
            item.tvAchievementTitle.setText(row.title);
            item.tvAchievementDesc.setText(row.description);
            item.ivAchievementIcon.setImageResource(iconFor(row.icon));
            item.ivAchievementIcon.setImageTintList(
                    android.content.res.ColorStateList.valueOf(
                            row.unlocked ? palette.accent : palette.textSecondary));
            item.tvAchievementState.setText(row.unlocked ? "已解锁" : row.progress + "/" + row.target);
            item.tvAchievementState.setTextColor(row.unlocked ? palette.accent : palette.textSecondary);
            item.pbAchievement.setProgress(row.target == 0 ? 0
                    : Math.round(row.progress * 100f / row.target));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = ThemeManager.dp(this, 8);
            item.getRoot().setOnClickListener(v -> showAchievementDetail(row));
            binding.layoutAchievements.addView(item.getRoot(), params);
        }
    }

    private void showAchievementDetail(CheckInRepository.AchievementRow row) {
        String unlocked = row.unlocked
                ? "解锁时间：" + DayKeys.dateTime(row.unlockedAt)
                .toLocalDate().toString() + " "
                + String.format(java.util.Locale.getDefault(), "%02d:%02d",
                DayKeys.dateTime(row.unlockedAt).getHour(), DayKeys.dateTime(row.unlockedAt).getMinute())
                : "尚未解锁，继续学习即可推进进度";
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(row.title)
                .setMessage(row.description + "\n\n当前进度：" + row.progress + " / " + row.target
                        + "\n" + unlocked)
                .setPositiveButton("知道了", null)
                .create();
        dialog.show();
        if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setTextColor(ThemeManager.palette(this).accent);
        }
    }

    private int iconFor(String icon) {
        return switch (icon) {
            case "words" -> R.drawable.ic_nav_vocab;
            case "exam" -> R.drawable.ic_nav_exam;
            case "ai" -> R.drawable.ic_nav_ai;
            default -> R.drawable.ic_flame;
        };
    }
}

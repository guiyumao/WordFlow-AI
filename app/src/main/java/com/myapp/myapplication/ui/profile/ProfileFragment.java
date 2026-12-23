package com.myapp.myapplication.ui.profile;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.BackoffPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.data.repository.CheckInRepository;
import com.myapp.myapplication.data.repository.LearningBackupRepository;
import com.myapp.myapplication.data.repository.SettingsRepository;
import com.myapp.myapplication.databinding.FragmentProfileBinding;
import com.myapp.myapplication.ui.checkin.CheckInCalendarActivity;
import com.myapp.myapplication.ui.settings.ThemeSettingsActivity;
import com.myapp.myapplication.worker.CheckInReminder;
import com.myapp.myapplication.worker.SyncWorker;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

public class ProfileFragment extends Fragment {

    private FragmentProfileBinding binding;
    private ProfileViewModel viewModel;
    private CheckInRepository checkInRepository;
    private ThemePreferences themePreferences;
    private int pendingReminderHour = 20;
    private int pendingReminderMinute = 0;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    themePreferences.setReminder(true, pendingReminderHour, pendingReminderMinute);
                    CheckInReminder.reschedule(requireContext());
                    refreshReminderState();
                    Toast.makeText(requireContext(), "签到提醒已开启", Toast.LENGTH_SHORT).show();
                } else {
                    themePreferences.setReminder(false, pendingReminderHour, pendingReminderMinute);
                    refreshReminderState();
                    Toast.makeText(requireContext(), "未获得通知权限，提醒保持关闭", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String> exportLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"),
            this::exportBackupToUri
    );
    private final ActivityResultLauncher<String[]> restoreLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::confirmRestore);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(ProfileViewModel.class);
        WordFlowApp app = (WordFlowApp) requireActivity().getApplication();
        checkInRepository = app.getCheckInRepository();
        themePreferences = ThemeManager.preferences(requireContext());

        observeData();
        setupListeners();
        refreshReminderState();
        refreshThemeState();
        CheckInReminder.reschedule(requireContext());
    }

    private void observeData() {
        checkInRepository.observeSummary().observe(getViewLifecycleOwner(), summary -> {
            if (summary == null || binding == null) return;
            binding.tvProfileStreak.setText("连续签到 " + summary.streak + " 天 · 本月 "
                    + summary.monthCount + " 天");
            binding.tvProfileTotal.setText("总签到 " + summary.total + " 天");
            binding.tvProfileMonthWords.setText("本月学习时长 "
                    + CheckInRepository.formatDuration(summary.monthSeconds)
                    + " · 最长连续 " + summary.longest + " 天");
        });

        viewModel.observeServerUrl().observe(getViewLifecycleOwner(), setting -> {
            // The account database is empty right after login, so prefer the device-level cache
            // instead of resetting the field to the emulator default.
            String url = setting != null ? setting.value : RetrofitClient.cachedBaseUrl();
            if (binding != null && binding.etServerUrl.getText().length() == 0) {
                binding.etServerUrl.setText(url);
            }
        });

        viewModel.observeClientToken().observe(getViewLifecycleOwner(), setting -> {
            if (binding != null && setting != null && binding.etClientToken.getText().length() == 0) {
                binding.etClientToken.setText(setting.value);
            }
        });

        viewModel.getSaveSuccessEvent().observe(getViewLifecycleOwner(), saved -> {
            if (Boolean.TRUE.equals(saved)) {
                Toast.makeText(requireContext(), R.string.profile_saved, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void refreshThemeState() {
        if (binding == null) return;
        binding.tvThemeState.setText(getString(ThemeManager.currentType(requireContext()).titleRes));
    }

    private void refreshReminderState() {
        if (binding == null) return;
        boolean enabled = themePreferences.reminderEnabled();
        String time = CheckInReminder.formatTime(themePreferences.reminderHour(),
                themePreferences.reminderMinute());
        binding.tvReminderState.setText(enabled ? "每日 " + time + " · 已开启" : "提醒未开启");
    }

    private void openTab(int id) {
        androidx.navigation.fragment.NavHostFragment.findNavController(this).navigate(id);
    }

    private void setupListeners() {
        binding.openProfileAcademy.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.home.StudyAcademyActivity.open(requireContext(), null, false)));
        binding.openProfileSceneHistory.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.openHistory(requireContext(), null)));
        binding.openWords.setOnClickListener(v -> openTab(R.id.vocabularyFragment));
        binding.openExam.setOnClickListener(v -> openTab(R.id.examFragment));
        binding.openAi.setOnClickListener(v -> openTab(R.id.aiLearningFragment));
        binding.openServer.setOnClickListener(v -> {
            var panel=binding.serverPanel;
            if (!(panel.getParent() instanceof android.widget.LinearLayout parent)) return;
            int index=parent.indexOfChild(panel);
            var params=panel.getLayoutParams();
            parent.removeView(panel);
            var dialog=new com.myapp.myapplication.core.ui.WfBottomSheet(requireContext(),"服务器设置");
            dialog.body.addView(panel);
            panel.setVisibility(View.VISIBLE);
            dialog.setOnDismissListener(d -> {
                dialog.body.removeView(panel);
                panel.setVisibility(View.GONE);
                if(binding!=null) parent.addView(panel,index,params);
            });
            dialog.show();
        });
        binding.homeSettings.setOnClickListener(v -> {
            var prefs = requireContext().getSharedPreferences("home_" +
                    com.myapp.myapplication.core.session.AccountScope.activeDatabaseName(requireContext()),0);
            var sheet = new com.myapp.myapplication.core.ui.WfBottomSheet(requireContext(),"默认首页");
            sheet.row("沉浸学习", () -> { prefs.edit().putBoolean("focusLayout",true).apply(); sheet.dismiss(); });
            sheet.row("学习工作台", () -> { prefs.edit().putBoolean("focusLayout",false).apply(); sheet.dismiss(); });
            sheet.row("选择场景  ›", () -> new AlertDialog.Builder(requireContext())
                    .setSingleChoiceItems(com.myapp.myapplication.core.ui.SceneView.NAMES,
                            prefs.getInt("scene",0),(dialog,index) -> {
                                prefs.edit().remove("photo").putInt("scene",index).apply();
                                dialog.dismiss();
                                sheet.dismiss();
                            }).show());
            sheet.show();
        });
        binding.btnOpenStats.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), StatisticsActivity.class))
        );

        binding.btnProfileCalendar.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), CheckInCalendarActivity.class)));
        binding.btnProfileAchievements.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), CheckInCalendarActivity.class)));
        binding.btnProfileTheme.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ThemeSettingsActivity.class)));
        binding.btnProfileGoal.setOnClickListener(v -> showGoalAndReminderDialog());

        binding.btnAccountSync.setOnClickListener(v ->
                startActivity(new Intent(requireContext(),
                        com.myapp.myapplication.ui.account.SyncCenterActivity.class)));
        if (com.myapp.myapplication.core.session.AccountSession.isLoggedIn(requireContext())) {
            binding.tvAccountState.setText("已登录："
                    + com.myapp.myapplication.core.session.AccountSession.username(requireContext()));
        } else {
            binding.tvAccountState.setText(R.string.account_logged_out);
        }

        binding.btnSyncNow.setOnClickListener(v -> {
            var store = com.myapp.myapplication.core.session.AccountStore.get(requireContext());
            if (!store.bound(RetrofitClient.cachedBaseUrl(),store.epoch())) {
                Toast.makeText(requireContext(),"请先登录当前服务器",Toast.LENGTH_SHORT).show();
                return;
            }
            // 手动同步不设网络约束：局域网 / partialConnectivity 下系统判定「无外网」会把任务一直
            // 取消掉，用户点了却没上传也没报错。这里改为立即尝试，失败由 SyncWorker 返回 retry，
            // 退避 10s（只在重试时生效，不延迟首次执行）；账号/epoch/scope 校验仍在 SyncWorker 内。
            OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(SyncWorker.class)
                    .setInputData(SyncWorker.input(requireContext()))
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 10L, TimeUnit.SECONDS)
                    .build();
            WorkManager.getInstance(requireContext()).enqueueUniqueWork(
                    SyncWorker.MANUAL_WORK, ExistingWorkPolicy.KEEP, req);
            Toast.makeText(requireContext(), "已加入后台增量同步队列", Toast.LENGTH_SHORT).show();
        });

        binding.btnExportBackup.setOnClickListener(v ->
                exportLauncher.launch("wordflow_ai_backup.json"));
        binding.btnRestoreBackup.setOnClickListener(v ->
                restoreLauncher.launch(new String[]{"application/json", "application/octet-stream"}));

        binding.btnSaveConfig.setOnClickListener(v -> {
            if (com.myapp.myapplication.core.session.AccountSession.isLoggedIn(requireContext())) {
                Toast.makeText(requireContext(),"请退出账号后再切换服务器",Toast.LENGTH_LONG).show();
                return;
            }
            if (!viewModel.saveConnection(binding.etServerUrl.getText().toString(),
                    binding.etClientToken.getText().toString())) {
                Toast.makeText(requireContext(), "请输入有效的 HTTP(S) 地址和访问令牌", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showGoalAndReminderDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(requireContext(), 20);
        layout.setPadding(pad, ThemeManager.dp(requireContext(), 8), pad, 0);

        Switch toggle = new Switch(requireContext());
        toggle.setText(R.string.checkin_reminder);
        toggle.setChecked(themePreferences.reminderEnabled());
        layout.addView(toggle);

        TimePicker picker = new TimePicker(requireContext());
        picker.setIs24HourView(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            picker.setHour(themePreferences.reminderHour());
            picker.setMinute(themePreferences.reminderMinute());
        } else {
            picker.setCurrentHour(themePreferences.reminderHour());
            picker.setCurrentMinute(themePreferences.reminderMinute());
        }
        layout.addView(picker);

        builder.setTitle(R.string.checkin_goal_title)
                .setView(layout)
                .setMessage("提醒使用普通定时（非精确闹钟），无需额外系统权限；已签到当天不会推送通知。")
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    int hour = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? picker.getHour() : picker.getCurrentHour();
                    int minute = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? picker.getMinute() : picker.getCurrentMinute();
                    pendingReminderHour = hour;
                    pendingReminderMinute = minute;
                    if (!toggle.isChecked()) {
                        themePreferences.setReminder(false, hour, minute);
                        CheckInReminder.cancel(requireContext());
                        refreshReminderState();
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            && !CheckInReminder.canPostNotifications(requireContext())) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                        return;
                    }
                    themePreferences.setReminder(true, hour, minute);
                    CheckInReminder.reschedule(requireContext());
                    refreshReminderState();
                    Toast.makeText(requireContext(), "签到提醒已保存", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static final int MODE_EXPORT = 0;
    private static final int MODE_RESTORE = 1;
    private static final int MODE_MERGE = 2;

    private void exportBackupToUri(Uri uri) {
        if (uri != null) runBackupOperation(uri, MODE_EXPORT);
    }

    /**
     * Shows what a merge would change before touching anything, and keeps the destructive
     * "replace everything" path one deliberate tap further away.
     */
    private void confirmRestore(Uri uri) {
        if (uri == null) return;
        var resolver = requireContext().getContentResolver();
        var app = (WordFlowApp) requireActivity().getApplication();
        var backup = new LearningBackupRepository(app.getDatabase(), themePreferences);
        binding.btnRestoreBackup.setEnabled(false);
        app.getAppExecutors().diskIO().execute(() -> {
            String detail;
            boolean mergeable;
            try (var input = resolver.openInputStream(uri)) {
                if (input == null) throw new IOException("无法打开备份文件");
                detail = backup.previewMerge(input).summary();
                mergeable = true;
            } catch (Exception error) {
                detail = error.getMessage() == null ? error.toString() : error.getMessage();
                mergeable = false;
            }
            String preview = detail;
            boolean canMerge = mergeable;
            app.getAppExecutors().mainThread().execute(() -> {
                if (binding == null) return;
                binding.btnRestoreBackup.setEnabled(true);
                AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                        .setTitle(canMerge ? "导入备份" : "恢复 WordFlow 备份")
                        .setNegativeButton("取消", null);
                if (canMerge) {
                    builder.setMessage("与备份文件对比：" + preview
                            + "\n\n合并导入只增补和更新，不会删除本机任何数据。"
                            + "覆盖恢复会用文件内容替换本地学习数据，请仅在确认本机数据不需要时使用。")
                            .setNeutralButton("合并导入", (dialog, choice) -> runBackupOperation(uri, MODE_MERGE))
                            .setPositiveButton("覆盖恢复", (dialog, choice) -> runBackupOperation(uri, MODE_RESTORE));
                } else {
                    builder.setMessage("无法预览合并：" + preview
                                    + "\n\n仍可用覆盖恢复，但这会替换本机学习数据。")
                            .setPositiveButton("覆盖恢复", (dialog, choice) -> runBackupOperation(uri, MODE_RESTORE));
                }
                builder.show();
            });
        });
    }

    private void runBackupOperation(Uri uri, int mode) {
        var resolver = requireContext().getContentResolver();
        var app = (WordFlowApp) requireActivity().getApplication();
        var backup = new LearningBackupRepository(app.getDatabase(), themePreferences);
        binding.btnExportBackup.setEnabled(false);
        binding.btnRestoreBackup.setEnabled(false);
        app.getAppExecutors().diskIO().execute(() -> {
            String message;
            boolean preferencesRestored = false;
            boolean restoring = mode == MODE_RESTORE;
            String failureLabel = mode == MODE_MERGE ? "合并失败：" : restoring ? "恢复失败：" : "导出失败：";
            try {
                if (mode == MODE_MERGE) {
                    try (var input = resolver.openInputStream(uri)) {
                        if (input == null) throw new IOException("无法打开备份文件");
                        message = "已合并：" + backup.merge(input).summary();
                    }
                    app.getCheckInRepository().refreshSummary(null);
                    app.getCheckInRepository().refreshAchievements();
                } else if (restoring) {
                    try (var input = resolver.openInputStream(uri)) {
                        if (input == null) throw new IOException("无法打开备份文件");
                        preferencesRestored = backup.restore(input);
                    }
                    app.getCheckInRepository().refreshSummary(null);
                    app.getCheckInRepository().refreshAchievements();
                    message = "备份已恢复";
                } else {
                    try (var output = resolver.openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException("无法打开目标文件");
                        backup.write(output);
                    }
                    message = "学习数据已导出";
                }
            } catch (Exception error) {
                message = failureLabel + error.getMessage();
            }
            String result = message;
            boolean applyPreferences = preferencesRestored;
            app.getAppExecutors().mainThread().execute(() -> {
                if (binding != null) {
                    binding.btnExportBackup.setEnabled(true);
                    binding.btnRestoreBackup.setEnabled(true);
                    Toast.makeText(requireContext(), result, Toast.LENGTH_LONG).show();
                }
                if (applyPreferences) {
                    CheckInReminder.reschedule(app);
                    int previousNightMode = AppCompatDelegate.getDefaultNightMode();
                    ThemeManager.install(app);
                    // A same-mode palette, typography or motion change still requires a new view.
                    if (binding != null && previousNightMode == AppCompatDelegate.getDefaultNightMode()) {
                        requireActivity().recreate();
                    }
                }
            });
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshThemeState();
        refreshReminderState();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

package com.myapp.myapplication.ui.plan;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.data.local.entity.DailyStudyPlanEntity;
import com.myapp.myapplication.data.local.entity.LearningGoalRevisionEntity;
import com.myapp.myapplication.data.local.entity.StudyTaskEntity;
import com.myapp.myapplication.data.repository.StudyPlanRepository;
import com.myapp.myapplication.databinding.ActivityTodayPlanBinding;
import com.myapp.myapplication.databinding.ItemStudyTaskBinding;
import com.myapp.myapplication.ui.exam.WrongQuestionActivity;
import com.myapp.myapplication.ui.vocabulary.WordStudyActivity;

import java.util.List;

/**
 * Today's plan: the tasks the generator produced, why it produced them, and one tap to the module
 * that fulfils each.
 *
 * <p>Editing the goal writes a new {@link LearningGoalRevisionEntity} revision; it never rewrites
 * the previous one, so last week's completion rate still refers to last week's targets.</p>
 */
public class TodayPlanActivity extends AppCompatActivity {

    private ActivityTodayPlanBinding binding;
    private StudyPlanRepository studyPlan;
    private String currentPlanId;
    private String currentExam="CET4";
    private String activePackId = "CET4";
    /** Rebuilt on every emission so the meta line never concatenates itself twice. */
    private String goalMeta = "";
    private String planMeta = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.myapp.myapplication.core.theme.ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTodayPlanBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(),(v,insets)->{
            var bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        studyPlan = ((WordFlowApp) getApplication()).getStudyPlanRepository();

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnEditGoal.setOnClickListener(v -> showGoalDialog());
        binding.btnRegenerate.setOnClickListener(v -> {
            studyPlan.regenerateToday("用户手动重新生成计划", plan -> {
                if (plan != null) {
                    currentPlanId = plan.id;
                    toast("已按当前情况重新生成");
                }
            });
        });

        ((com.myapp.myapplication.WordFlowApp)getApplication()).getReviewRepository().observeLearningPlan()
                .observe(this,plan->{if(plan!=null)activePackId=plan.activePackId;});
        studyPlan.observeActiveGoal().observe(this, this::renderGoal);
        studyPlan.observePlanFor(com.myapp.myapplication.core.time.DayKeys
                .key(com.myapp.myapplication.core.time.DayKeys.today()))
                .observe(this, this::renderPlan);

        studyPlan.ensureTodayPlan(plan -> {
            if (plan != null) {
                currentPlanId = plan.id;
                observeTasks(plan.id);
            }
        });
    }

    private void observeTasks(String planId) {
        studyPlan.observeTasks(planId).observe(this, this::renderTasks);
    }

    private void renderGoal(LearningGoalRevisionEntity goal) {
        if (goal == null) {
            binding.tvGoal.setText("还没有设置学习目标");
            return;
        }
        // Vocabulary tasks follow the selected book, including non-exam packs.
        currentExam=goal.examSystem;
        String deadline = goal.examDate == null ? "未设定考试日期"
                : "考试日期 " + goal.examDate;
        binding.tvGoal.setText("目标 " + goal.examSystem + " · 每日 " + goal.dailyMinutes
                + " 分钟 · " + goal.dailyNewTarget + " 新词 / "
                + goal.dailyReviewTarget + " 复习");
        goalMeta = deadline + " · 目标版本 v" + goal.revisionNo;
        binding.tvPlanMeta.setText(goalMeta + planMeta);
    }

    private void renderPlan(DailyStudyPlanEntity plan) {
        if (plan == null) {
            return;
        }
        currentPlanId = plan.id;
        planMeta = " · 计划 v" + plan.planVersion + " · 可用 " + plan.availableMinutes + " 分钟";
        binding.tvPlanMeta.setText(goalMeta + planMeta);
        if (plan.adjustReason == null || plan.adjustReason.trim().isEmpty()) {
            binding.tvPlanReason.setVisibility(View.GONE);
        } else {
            binding.tvPlanReason.setVisibility(View.VISIBLE);
            binding.tvPlanReason.setText("调整说明：" + plan.adjustReason);
        }
    }

    private void renderTasks(List<StudyTaskEntity> tasks) {
        binding.containerTasks.removeAllViews();
        if (tasks == null || tasks.isEmpty()) {
            binding.tvEmpty.setVisibility(View.VISIBLE);
            binding.pbPlan.setProgress(0);
            return;
        }
        binding.tvEmpty.setVisibility(View.GONE);
        int done = 0;
        for (StudyTaskEntity task : tasks) {
            if (StudyTaskEntity.STATUS_DONE.equals(task.status)) {
                done++;
            }
            binding.containerTasks.addView(buildRow(task));
        }
        binding.pbPlan.setProgress(Math.round(done * 100f / tasks.size()));
    }

    private View buildRow(StudyTaskEntity task) {
        ItemStudyTaskBinding row = ItemStudyTaskBinding.inflate(
                LayoutInflater.from(this), binding.containerTasks, false);
        StudyTaskType type = StudyTaskType.fromCode(task.taskType);
        String label = type == null ? task.taskType : type.label;
        row.tvTaskTitle.setText(label);
        row.tvTaskReason.setText(task.reason);

        String statusText;
        switch (task.status) {
            case StudyTaskEntity.STATUS_DONE:
                statusText = "已完成";
                break;
            case StudyTaskEntity.STATUS_SKIPPED:
                statusText = "已跳过";
                break;
            case StudyTaskEntity.STATUS_IN_PROGRESS:
                statusText = "进行中 " + task.doneCount + "/" + task.targetCount;
                break;
            default:
                statusText = task.targetCount > 0
                        ? "0/" + task.targetCount : "待开始";
                break;
        }
        row.tvTaskStatus.setText(statusText);
        row.tvTaskMeta.setText("预计 " + task.estMinutes + " 分钟 · 优先级 " + task.priority);

        row.getRoot().setOnClickListener(v -> openTask(task, type));
        row.getRoot().setOnLongClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle(label)
                    .setItems(new String[]{"标记为完成", "暂时跳过"}, (dialog, which) -> {
                        if (which == 0) {
                            studyPlan.completeTask(task.id);
                        } else {
                            studyPlan.skipTask(task.id);
                        }
                    })
                    .show();
            return true;
        });
        return row.getRoot();
    }

    /** Every task type must land on a screen that can actually move its counter. */
    private void openTask(StudyTaskEntity task, StudyTaskType type) {
        if (type == null) {
            toast("这类任务暂未开放");
            return;
        }
        switch (type) {
            case DUE_REVIEW:
                startActivity(WordStudyActivity.newIntent(this, activePackId, true));
                break;
            case NEW_WORDS:
            case WEAK_WORDS:
                startActivity(WordStudyActivity.newIntent(this, activePackId, false));
                break;
            case WRONG_QUESTIONS:
                startActivity(new android.content.Intent(this, WrongQuestionActivity.class));
                break;
            case SPEAKING:
                startActivity(com.myapp.myapplication.ui.speech.ShadowingActivity
                        .intentFor(this, "Practice makes progress.", null));
                break;
            case READING:
            case MOCK_EXAM:
            case LISTENING:
                openExamTab();
                break;
            case WRITING:
                startActivity(new android.content.Intent(this,
                        com.myapp.myapplication.ui.ai.AIWritingActivity.class));
                break;
            case TRANSLATION:
                // Translation lives inside the writing coach, which offers a translation brief.
                startActivity(new android.content.Intent(this,
                        com.myapp.myapplication.ui.ai.AIWritingActivity.class));
                break;
            case AI_DRILL:
                // A drill task means "practise a scenario out loud"; the writing page cannot
                // complete it, and sending the learner there made the task unreachable.
                startActivity(new android.content.Intent(this,
                        com.myapp.myapplication.ui.ai.AIDialogueActivity.class));
                break;
            default:
                toast("这类任务暂未开放");
                break;
        }
    }

    private void openExamTab() {
        android.content.Intent intent = new android.content.Intent(this,
                com.myapp.myapplication.MainActivity.class);
        intent.putExtra(com.myapp.myapplication.MainActivity.EXTRA_NAV_TARGET,
                R.id.examFragment);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void showGoalDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(getResources().getDisplayMetrics().density * 20);
        container.setPadding(padding, padding, padding, 0);

        EditText minutes = numberField(container, "每日学习分钟数", "30");
        EditText newWords = numberField(container, "每日新词目标", "20");
        EditText reviews = numberField(container, "每日复习上限", "100");
        EditText examDate = new EditText(this);
        examDate.setHint("考试日期 yyyy-MM-dd（可留空）");
        examDate.setInputType(InputType.TYPE_CLASS_TEXT);
        container.addView(examDate);

        new AlertDialog.Builder(this)
                .setTitle("修改学习目标")
                .setView(container)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存为新版本", (dialog, which) -> {
                    StudyPlanRepository.GoalDraft draft = new StudyPlanRepository.GoalDraft();
                    draft.examSystem = currentExam;
                    draft.activePackId = activePackId;
                    draft.dailyMinutes = parseInt(minutes, 30);
                    draft.dailyNewTarget = parseInt(newWords, 20);
                    draft.dailyReviewTarget = parseInt(reviews, 100);
                    String date = examDate.getText().toString().trim();
                    draft.examDate = date.isEmpty() ? null : date;
                    studyPlan.saveGoal(draft, goal -> {
                        if (goal == null) {
                            toast("目标保存失败");
                            return;
                        }
                        toast("已保存为目标版本 v" + goal.revisionNo);
                        studyPlan.ensureTodayPlan(plan -> {
                            if (plan != null) {
                                observeTasks(plan.id);
                            }
                        });
                    });
                })
                .show();
    }

    private EditText numberField(LinearLayout container, String hint, String value) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(value);
        container.addView(field);
        return field;
    }

    private static int parseInt(EditText field, int fallback) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}

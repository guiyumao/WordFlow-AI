package com.myapp.myapplication.ui.coach;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.remote.dto.CoachDtos;
import com.myapp.myapplication.data.repository.CoachRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * Immersive scenario challenge: the room speaks first, the learner answers, the app grades
 * target-word use and hands out one correction at a time.
 *
 * <p>The reply text comes from the scenario template on the server, so this screen works
 * without an LLM. What it must never do is award a word the learner did not say — the
 * checklist and the "本次记账" line are both driven by the server's graded response.</p>
 */
public class CoachChallengeActivity extends AppCompatActivity {

    private static final String EXTRA_WORD = "extra_word";

    private CoachRepository repository;
    private CoachDtos.Challenge challenge;

    private LinearLayout transcript;
    private LinearLayout checklist;
    private TextView goal;
    private TextView status;
    private EditText input;
    private LinearLayout inputRow;
    private ScrollView scroll;

    private final List<String> used = new ArrayList<>();

    public static Intent intentFor(Context context, String word) {
        Intent intent = new Intent(context, CoachChallengeActivity.class);
        intent.putExtra(EXTRA_WORD, word);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());

        WordFlowApp app = (WordFlowApp) getApplication();
        repository = new CoachRepository(app.getDatabase(), app.getAppExecutors());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_glass_card);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return insets;
        });

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(24f);
        back.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        back.setOnClickListener(view -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView title = new TextView(this);
        title.setText("场景挑战");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        header.addView(title);
        root.addView(header);

        goal = new TextView(this);
        goal.setTextSize(13f);
        goal.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        goal.setPadding(0, dp(6), 0, 0);
        root.addView(goal);

        checklist = new LinearLayout(this);
        checklist.setOrientation(LinearLayout.VERTICAL);
        checklist.setPadding(0, dp(6), 0, dp(6));
        root.addView(checklist);

        scroll = new ScrollView(this);
        transcript = new LinearLayout(this);
        transcript.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(transcript);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        status = new TextView(this);
        status.setTextSize(11f);
        status.setTextColor(ThemeManager.color(this, R.attr.wfTextHint));
        status.setPadding(0, dp(4), 0, dp(4));
        root.addView(status);

        inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setHint("用英语回答，尽量把清单里的词说出来");
        input.setTextSize(14f);
        input.setMaxLines(3);
        inputRow.addView(input, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = new TextView(this);
        send.setText("发送");
        send.setTextSize(14f);
        send.setTextColor(ThemeManager.color(this, R.attr.wfAccent));
        send.setPadding(dp(12), dp(8), dp(4), dp(8));
        send.setOnClickListener(view -> submit());
        inputRow.addView(send);
        root.addView(inputRow);

        String word = getIntent().getStringExtra(EXTRA_WORD);
        if (TextUtils.isEmpty(word)) {
            Toast.makeText(this, "缺少目标词", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        status.setText("正在布置场景…");
        repository.startChallenge(CoachRepository.oneWord(word), "", "B1", (value, error) -> {
            if (isFinishing()) {
                return;
            }
            if (value == null) {
                status.setText(error == null ? "场景暂时不可用" : error);
                return;
            }
            bind(value);
        });
    }

    private void bind(CoachDtos.Challenge value) {
        challenge = value;
        titleOf(value);
        goal.setText("任务：" + (value.tasks == null || value.tasks.isEmpty()
                ? "用这个词说一句完整的话" : value.tasks.get(0).goal));
        appendBubble("AI", value.opening, null);
        renderChecklist();
        status.setText(value.place + " · " + value.role + " · " + value.cefrLevel);
    }

    private void titleOf(CoachDtos.Challenge value) {
        TextView heading = new TextView(this);
        heading.setText((value.props == null ? "" : value.props + " ") + value.title);
        heading.setTextSize(15f);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setTextColor(ThemeManager.color(this, R.attr.wfTextPrimary));
        heading.setPadding(0, dp(8), 0, 0);
        checklist.addView(heading, 0);
    }

    private void submit() {
        if (challenge == null) {
            return;
        }
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "先说一句再发送", Toast.LENGTH_SHORT).show();
            return;
        }
        input.setText("");
        appendBubble("我", text, null);
        status.setText("正在评估这句话…");
        repository.sendTurn(challenge.challengeId, text, (turn, error) -> {
            if (isFinishing()) {
                return;
            }
            if (turn == null) {
                status.setText(error == null ? "评估失败" : error);
                return;
            }
            appendBubble("AI", turn.reply, null);
            if (turn.usedTotal != null) {
                used.clear();
                used.addAll(turn.usedTotal);
            }
            renderChecklist();
            StringBuilder feedback = new StringBuilder();
            feedback.append("自然度 ").append(turn.score).append("/100");
            if (turn.credited != null && !turn.credited.isEmpty()) {
                feedback.append("  ·  记账 ").append(String.join("、", turn.credited));
            }
            if (turn.completed) {
                // 完成时不能再列「本轮没说的词」，否则和「任务完成」自相矛盾。
                feedback.append("  ·  全部目标词都用上了");
                if (turn.usedTotal != null && !turn.usedTotal.isEmpty()) {
                    feedback.append("：").append(String.join("、", turn.usedTotal));
                }
            } else if (turn.missing != null && !turn.missing.isEmpty()) {
                feedback.append("  ·  还没用上 ").append(String.join("、", turn.missing));
            }
            if (turn.problems != null) {
                for (CoachDtos.Problem problem : turn.problems) {
                    feedback.append("\n· ").append(problem.message);
                    if (!TextUtils.isEmpty(problem.suggest)) {
                        feedback.append("  → ").append(problem.suggest);
                    }
                }
            }
            if (turn.completed) {
                feedback.append("\n任务完成：这些词在句子里都用上了。");
            }
            appendBubble("评", feedback.toString(), R.attr.wfAccent);
            status.setText(turn.completed ? "已完成挑战" : "继续对话，把剩下的词说出来");
            if (turn.completed && inputRow != null) {
                // 任务结束后不再接受输入，避免把已经完成的场次变成刷证据的口子。
                inputRow.setVisibility(android.view.View.GONE);
                input.clearFocus();
                hideKeyboard();
            }
        });
    }

    private void renderChecklist() {
        checklist.removeAllViews();
        titleOf(challenge);
        if (challenge.targetWords == null) {
            return;
        }
        for (String word : challenge.targetWords) {
            TextView line = new TextView(this);
            boolean done = used.contains(word);
            line.setText((done ? "✅ " : "⬜ ") + word);
            line.setTextSize(13f);
            line.setTextColor(done
                    ? ThemeManager.color(this, R.attr.wfAccent)
                    : ThemeManager.color(this, R.attr.wfTextSecondary));
            checklist.addView(line);
        }
    }

    private void appendBubble(String who, String text, Integer colorAttr) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        bubble.setPadding(pad, pad, pad, pad);
        bubble.setBackgroundResource(colorAttr == null && "AI".equals(who)
                ? R.drawable.bg_glass_card : R.drawable.bg_glass_card);

        TextView speaker = new TextView(this);
        speaker.setText(who);
        speaker.setTextSize(10f);
        speaker.setTextColor(ThemeManager.color(this, R.attr.wfTextHint));
        bubble.addView(speaker);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(13f);
        body.setTextColor(ThemeManager.color(this,
                colorAttr == null ? R.attr.wfTextPrimary : colorAttr));
        body.setPadding(0, dp(2), 0, 0);
        bubble.addView(body);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        bubble.setLayoutParams(lp);
        transcript.addView(bubble);
        scroll.post(() -> scroll.fullScroll(android.view.View.FOCUS_DOWN));
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager)
                getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null && input != null) {
            manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    private int dp(int value) {
        return ThemeManager.dp(this, value);
    }
}

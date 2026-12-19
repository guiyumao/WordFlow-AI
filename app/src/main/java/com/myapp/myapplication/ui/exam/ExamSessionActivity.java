package com.myapp.myapplication.ui.exam;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.RadioButton;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.databinding.ActivityExamSessionBinding;

import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Timed exam & practice session with auto-save, crash recovery, answer sheet, and passage word lookup.
 */
public class ExamSessionActivity extends AppCompatActivity {

    public static final String EXTRA_PAPER_ID = "extra_paper_id";
    public static final String EXTRA_MODE = "extra_mode";
    public static final String EXTRA_SECTION_FILTER = "extra_section_filter";
    public static final String EXTRA_SYSTEM_FILTER = "extra_system_filter";
    public static final String EXTRA_RESUME_EXISTING = "extra_resume_existing";
    private static final String EXTRA_ATTEMPT_ID = "extra_attempt_id";

    private ActivityExamSessionBinding binding;
    private ExamRepository examRepository;
    private final Gson gson = new Gson();
    private String sessionId;
    private boolean submitting;

    private ExamAttemptEntity attempt;
    private List<ExamRepository.SessionQuestion> questions;
    private final Map<String, String> answers = new HashMap<>();
    private final Map<String, Integer> sectionTimes = new HashMap<>();
    private int currentIndex = 0;
    private int remainingSec = 3600;
    private int initialDurationSec = 3600;
    private CountDownTimer timer;
    private boolean isBindingQuestion = false;
    private boolean foreground;
    private long practiceElapsedMs;
    private long practiceStartedAt = -1;

    public static Intent newIntent(Context context, String paperId, String mode,
                                   String sectionFilter, String systemFilter, boolean resumeExisting) {
        Intent intent = new Intent(context, ExamSessionActivity.class);
        intent.putExtra(EXTRA_PAPER_ID, paperId == null ? "" : paperId);
        intent.putExtra(EXTRA_MODE, mode == null ? ExamAttemptEntity.MODE_FULL_EXAM : mode);
        intent.putExtra(EXTRA_SECTION_FILTER, sectionFilter == null ? "" : sectionFilter);
        intent.putExtra(EXTRA_SYSTEM_FILTER, systemFilter == null ? "" : systemFilter);
        intent.putExtra(EXTRA_RESUME_EXISTING, resumeExisting);
        return intent;
    }

    static Intent resumeIntent(Context context, String attemptId) {
        return new Intent(context, ExamSessionActivity.class)
                .putExtra(EXTRA_RESUME_EXISTING, true)
                .putExtra(EXTRA_ATTEMPT_ID, attemptId);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityExamSessionBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootExamSession, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        examRepository = ((WordFlowApp) getApplication()).getExamRepository();
        setupListeners();

        boolean resume = getIntent().getBooleanExtra(EXTRA_RESUME_EXISTING, false);
        sessionId = savedInstanceState == null ? null : savedInstanceState.getString("session_id");
        if (resume) {
            String existingId = sessionId == null ? getIntent().getStringExtra(EXTRA_ATTEMPT_ID) : sessionId;
            examRepository.resumeAttempt(existingId, this::onSessionReady);
        } else {
            if (sessionId == null) {
                sessionId = java.util.UUID.randomUUID().toString();
            }
            String paperId = getIntent().getStringExtra(EXTRA_PAPER_ID);
            String mode = getIntent().getStringExtra(EXTRA_MODE);
            String secFilter = getIntent().getStringExtra(EXTRA_SECTION_FILTER);
            String sysFilter = getIntent().getStringExtra(EXTRA_SYSTEM_FILTER);
            examRepository.startAttempt(sessionId, paperId, mode, secFilter, sysFilter, this::onSessionReady);
        }
    }

    private void onSessionReady(ExamAttemptEntity loadedAttempt, List<ExamRepository.SessionQuestion> loadedQuestions) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (loadedAttempt == null || loadedQuestions == null || loadedQuestions.isEmpty()) {
            Toast.makeText(this, "当前模式下暂无可用题目", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        this.attempt = loadedAttempt;
        this.sessionId = loadedAttempt.id;
        this.questions = loadedQuestions;
        this.remainingSec = Math.max(0, loadedAttempt.remainingSec);
        this.initialDurationSec = Math.max(remainingSec, loadedAttempt.elapsedSec + remainingSec);
        if (isPaperPractice()) {
            practiceElapsedMs = 1000L * Math.max(0, loadedAttempt.elapsedSec);
            if (foreground) practiceStartedAt = SystemClock.elapsedRealtime();
            binding.btnPracticeAnswer.setVisibility(View.VISIBLE);
        }

        if (loadedAttempt.answersJson != null && !loadedAttempt.answersJson.isEmpty()) {
            Type mapType = new TypeToken<Map<String, String>>() {}.getType();
            Map<String, String> saved = gson.fromJson(loadedAttempt.answersJson, mapType);
            if (saved != null) answers.putAll(saved);
        }
        if (loadedAttempt.sectionTimesJson != null) {
            Type type = new TypeToken<Map<String, Integer>>() {}.getType();
            Map<String, Integer> stored = gson.fromJson(loadedAttempt.sectionTimesJson, type);
            if (stored != null) sectionTimes.putAll(stored);
        }

        int target = Math.min(Math.max(0, loadedAttempt.questionIndex), questions.size() - 1);
        if (sectionRemaining(questions.get(target)) == 0) {
            target = findAvailableQuestion();
        }
        if (target >= 0) {
            renderQuestion(target);
            if (!isPaperPractice()) startTimer();
        } else {
            submitExam();
        }
    }

    private void startTimer() {
        if (timer != null) timer.cancel();
        timer = new CountDownTimer(remainingSec * 1000L, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                int previous = remainingSec;
                remainingSec = (int) ((millisUntilFinished + 999) / 1000L);
                ExamRepository.SessionQuestion question = questions.get(currentIndex);
                int section = sectionRemaining(question);
                if (section > 0) {
                    int left = Math.max(0, section - Math.max(0, previous - remainingSec));
                    sectionTimes.put(question.sectionId, left);
                    if (left == 0) {
                        advanceExpiredSection();
                        return;
                    }
                }
                showClock();
                if (remainingSec % 5 == 0) {
                    saveCurrentProgress();
                }
            }

            @Override
            public void onFinish() {
                remainingSec = 0;
                binding.tvTimer.setText("00:00");
                submitExam();
            }
        }.start();
    }

    private void setupListeners() {
        binding.btnExitExam.setOnClickListener(v -> {
            saveCurrentProgress();
            finish();
        });

        binding.btnPrevQ.setOnClickListener(v -> {
            if (currentIndex > 0) renderQuestion(currentIndex - 1);
        });

        binding.btnNextQ.setOnClickListener(v -> {
            if (questions != null && currentIndex < questions.size() - 1) {
                renderQuestion(currentIndex + 1);
            }
        });

        binding.btnAnswerSheet.setOnClickListener(v -> showAnswerSheet());
        binding.btnPracticeAnswer.setOnClickListener(v -> showPracticeAnswer());
        binding.btnSubmitExam.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("确认交卷？")
                        .setMessage("已作答 " + answers.size() + " / " + (questions != null ? questions.size() : 0) + " 题。")
                        .setPositiveButton("交卷", (d, w) -> submitExam())
                        .setNegativeButton("继续作答", null)
                        .show()
        );

        binding.rgOptions.setOnCheckedChangeListener((group, checkedId) -> {
            if (isBindingQuestion || questions == null) return;
            View rb = group.findViewById(checkedId);
            if (rb != null && rb.getTag() instanceof String) {
                String qid = questions.get(currentIndex).question.id;
                answers.put(qid, (String) rb.getTag());
                saveCurrentProgress();
            }
        });

        binding.etSubjectiveAnswer.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (isBindingQuestion || questions == null) return;
                String qid = questions.get(currentIndex).question.id;
                answers.put(qid, s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!isBindingQuestion) saveCurrentProgress();
            }
        });
    }

    private void renderQuestion(int index) {
        if (questions == null || index < 0 || index >= questions.size()) return;
        if (sectionRemaining(questions.get(index)) == 0) {
            Toast.makeText(this, "该模块作答时间已结束", Toast.LENGTH_SHORT).show();
            return;
        }
        currentIndex = index;
        isBindingQuestion = true;

        ExamRepository.SessionQuestion sq = questions.get(index);
        binding.tvQuestionHeader.setText("第 " + (index + 1) + " / " + questions.size() + " 题  [" + sq.systemId + " · " + sq.sectionType + "]");
        binding.tvQuestionStem.setText(sq.question.stem);

        if (sq.passageText != null && !sq.passageText.trim().isEmpty()) {
            binding.cardPassage.setVisibility(View.VISIBLE);
            binding.tvPassage.setText(makeWordsClickable(sq.passageText, sq.systemId));
            binding.tvPassage.setMovementMethod(LinkMovementMethod.getInstance());
        } else {
            binding.cardPassage.setVisibility(View.GONE);
        }

        String savedAns = answers.getOrDefault(sq.question.id, "");
        binding.rgOptions.removeAllViews();

        if ("SUBJECTIVE".equalsIgnoreCase(sq.question.questionType) || sq.question.options == null || sq.question.options.isEmpty()) {
            binding.rgOptions.setVisibility(View.GONE);
            binding.etSubjectiveAnswer.setVisibility(View.VISIBLE);
            binding.etSubjectiveAnswer.setText(savedAns);
        } else {
            binding.rgOptions.setVisibility(View.VISIBLE);
            binding.etSubjectiveAnswer.setVisibility(View.GONE);
            String[] keys = {"A", "B", "C", "D", "E", "F"};
            for (int i = 0; i < sq.question.options.size(); i++) {
                String optText = sq.question.options.get(i);
                String optKey = i < keys.length ? keys[i] : String.valueOf(i + 1);
                RadioButton rb = new RadioButton(this);
                rb.setId(View.generateViewId());
                rb.setTag(optKey);
                rb.setText(optText);
                rb.setTextColor(themeColor(R.attr.wfTextPrimary));
                int gap=getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
                rb.setMinHeight(getResources().getDimensionPixelSize(R.dimen.wf_touch));
                rb.setPadding(gap,gap,gap,gap);
                rb.setLineSpacing(0,1.18f);
                rb.setOnCheckedChangeListener((button,checked) ->
                        button.setTextColor(themeColor(checked ? R.attr.wfAccent : R.attr.wfTextPrimary)));
                if (optKey.equalsIgnoreCase(savedAns)) {
                    rb.setChecked(true);
                }
                binding.rgOptions.addView(rb);
            }
        }

        binding.btnPrevQ.setEnabled(index > 0);
        binding.btnNextQ.setEnabled(index < questions.size() - 1);
        isBindingQuestion = false;
        showClock();
        saveCurrentProgress();
    }

    private int sectionRemaining(ExamRepository.SessionQuestion question) {
        if (attempt == null || !ExamAttemptEntity.MODE_FULL_EXAM.equals(attempt.mode) || question.sectionId == null
                || question.sectionTimeSec <= 0) {
            return -1;
        }
        return sectionTimes.getOrDefault(question.sectionId, question.sectionTimeSec);
    }

    private int findAvailableQuestion() {
        for (int index = 0; index < questions.size(); index++) {
            if (sectionRemaining(questions.get(index)) != 0) return index;
        }
        return -1;
    }

    private void advanceExpiredSection() {
        saveCurrentProgress();
        int next = findAvailableQuestion();
        if (next >= 0) {
            renderQuestion(next);
        } else {
            submitExam();
        }
    }

    private void showClock() {
        if (isPaperPractice()) {
            binding.tvTimer.setText(R.string.exam_practice_untimed);
            return;
        }
        int section = sectionRemaining(questions.get(currentIndex));
        String total = String.format(Locale.US, "%02d:%02d", remainingSec / 60, remainingSec % 60);
        binding.tvTimer.setText(section < 0 ? total : total + " · 模块 "
                + String.format(Locale.US, "%02d:%02d", section / 60, section % 60));
    }

    private void showPracticeAnswer() {
        if (!isPaperPractice() || questions == null) return;
        var question = questions.get(currentIndex).question;
        String answer = question.correctAnswer;
        String message = getString(R.string.exam_practice_unverified);
        if (answer != null && !answer.trim().isEmpty()) {
            if ("PRACTICE_KEY".equals(question.answerStatus)) {
                message = getString(R.string.exam_practice_reference_answer, answer);
            } else if ("OFFICIAL_VERIFIED".equals(question.answerStatus)) {
                message = getString(R.string.exam_practice_verified_answer, answer);
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.exam_practice_show_answer)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private boolean isPaperPractice() {
        return attempt != null && ExamAttemptEntity.MODE_PAPER_PRACTICE.equals(attempt.mode);
    }

    private long practiceElapsed() {
        return practiceElapsedMs + (practiceStartedAt < 0 ? 0 : SystemClock.elapsedRealtime() - practiceStartedAt);
    }

    private int elapsedSeconds() {
        return isPaperPractice() ? (int) (practiceElapsed() / 1000)
                : Math.max(0, initialDurationSec - remainingSec);
    }

    private SpannableString makeWordsClickable(String text, String systemId) {
        SpannableString ss = new SpannableString(text);
        Matcher m = Pattern.compile("[A-Za-z]{3,}").matcher(text);
        while (m.find()) {
            final String word = m.group();
            ss.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    showPassageWord(word, text, systemId);
                }
            }, m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ss;
    }

    private void showPassageWord(String word, String passage, String systemId) {
        WordFlowApp app = (WordFlowApp) getApplication();
        String pack = "GENERAL".equals(systemId) ? "DAILY" : systemId;
        app.getVocabularyRepository().lookupLocal(word, detail -> {
            if (isFinishing() || isDestroyed()) return;
            StringBuilder meaning = new StringBuilder();
            if (detail != null) {
                for (var sense : detail.senses) {
                    meaning.append(sense.pos).append(' ').append(sense.meaningZh).append('\n');
                }
            }
            new AlertDialog.Builder(this)
                    .setTitle(word)
                    .setMessage(meaning.length() == 0 ? "本地词库暂无释义" : meaning.toString().trim())
                    .setPositiveButton("加入生词本", (dialog, item) -> savePassageWord(word, pack, "待补充释义"))
                    .setNeutralButton("语境解析", (dialog, item) ->
                            examRepository.lookupWordInPassage(word, passage, (label, body, contextMeaning) -> {
                                if (isFinishing() || isDestroyed()) return;
                                new AlertDialog.Builder(this).setTitle(label).setMessage(body)
                                        .setPositiveButton("加入生词本", (preview, selected) ->
                                                savePassageWord(label, pack, contextMeaning == null ? "待补充释义" : contextMeaning))
                                        .setNegativeButton("关闭", null).show();
                            }))
                    .setNegativeButton("关闭", null).show();
        });
    }

    private void savePassageWord(String word, String pack, String meaning) {
        var item = new com.myapp.myapplication.data.remote.dto.AiDtos.ContextAnalysisItem();
        item.word = word;
        item.pos = "—";
        item.contextMeaningZh = meaning;
        ((WordFlowApp) getApplication()).getAiRepository().saveConfirmedOcrWordsToWordbook(
                java.util.Collections.singletonList(item), pack,
                () -> Toast.makeText(this, "已加入生词本与 FSRS 队列", Toast.LENGTH_SHORT).show());
    }

    private void showAnswerSheet() {
        if (questions == null) return;
        String[] labels = new String[questions.size()];
        for (int i = 0; i < questions.size(); i++) {
            String ans = answers.getOrDefault(questions.get(i).question.id, "");
            labels[i] = "第 " + (i + 1) + " 题  " + (ans.isEmpty() ? "[未答]" : "[已答: " + ans + "]");
        }
        new AlertDialog.Builder(this)
                .setTitle("答题卡（点击跳转）")
                .setItems(labels, (d, which) -> renderQuestion(which))
                .show();
    }

    private void saveCurrentProgress() {
        if (attempt == null || submitting) return;
        examRepository.saveProgress(attempt, answers, elapsedSeconds(), remainingSec, currentIndex, sectionTimes);
    }

    private void submitExam() {
        if (attempt == null || questions == null || submitting) return;
        saveCurrentProgress();
        submitting = true;
        if (timer != null) timer.cancel();
        int elapsed = Math.max(1, elapsedSeconds());
        final int wrongAdded = countNewlyRecordedWrongAnswers();
        examRepository.submitAttempt(attempt, questions, answers, elapsed, () -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            ExamRepository.SessionQuestion first = questions.get(0);
            String report = "客观题得分：" + attempt.objectiveScore + "\n用时：" + elapsed + " 秒"
                    + (wrongAdded > 0 ? "\n（" + wrongAdded + " 道错题已自动收入错题本）" : "\n（本次没有新增错题）");
            new AlertDialog.Builder(this)
                    .setTitle("考试报告")
                    .setMessage(report)
                    .setCancelable(false)
                    .setPositiveButton("查看 AI 题目解析", (d, w) -> {
                        startActivity(ExamExplanationActivity.newIntent(
                                this,
                                first.question.id,
                                first.question.stem,
                                gson.toJson(first.question.options),
                                first.passageText,
                                first.question.correctAnswer,
                                first.question.answerStatus,
                                answers.getOrDefault(first.question.id, "")
                        ));
                        finish();
                    })
                    .setNegativeButton("完成退出", (d, w) -> finish())
                    .show();
        });
    }

    /**
     * Mirrors {@link ExamRepository} submission rules so the report only mentions the wrong book
     * when an answered objective question actually got stored there.
     */
    private int countNewlyRecordedWrongAnswers() {
        if (questions == null) {
            return 0;
        }
        int wrong = 0;
        for (ExamRepository.SessionQuestion sq : questions) {
            String userAnswer = answers.getOrDefault(sq.question.id, "");
            userAnswer = userAnswer == null ? "" : userAnswer.trim();
            String correct = sq.question.correctAnswer == null ? "" : sq.question.correctAnswer.trim();
            boolean verifiable = !"SUBJECTIVE".equalsIgnoreCase(sq.question.questionType)
                    && !correct.isEmpty()
                    && ("PRACTICE_KEY".equals(sq.question.answerStatus)
                    || "OFFICIAL_VERIFIED".equals(sq.question.answerStatus));
            if (verifiable && !userAnswer.isEmpty() && !userAnswer.equalsIgnoreCase(correct)) {
                wrong++;
            }
        }
        return wrong;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("session_id", sessionId);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (isPaperPractice()) practiceStartedAt = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onPause() {
        foreground = false;
        practiceElapsedMs = practiceElapsed();
        practiceStartedAt = -1;
        super.onPause();
        if (attempt != null && ExamAttemptEntity.STATUS_IN_PROGRESS.equals(attempt.status)) {
            saveCurrentProgress();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (timer != null) timer.cancel();
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

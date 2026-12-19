package com.myapp.myapplication.ui.exam;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.remote.dto.ExamDtos;
import com.myapp.myapplication.databinding.ActivityExamPaperDetailBinding;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class ExamPaperDetailActivity extends AppCompatActivity {
    private static final String EXTRA_PAPER_ID = "paper_id";
    private final NumberFormat scores = NumberFormat.getNumberInstance();
    private final Gson gson = new Gson();
    private ActivityExamPaperDetailBinding binding;
    private ExamPaperEntity paper;

    public static Intent newIntent(Context context, String paperId) {
        return new Intent(context, ExamPaperDetailActivity.class).putExtra(EXTRA_PAPER_ID, paperId);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityExamPaperDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        binding.btnBack.setOnClickListener(view -> finish());
        binding.btnPaperMock.setOnClickListener(view -> start(ExamAttemptEntity.MODE_FULL_EXAM));
        binding.btnPaperPractice.setOnClickListener(view -> start(ExamAttemptEntity.MODE_PAPER_PRACTICE));

        String paperId = getIntent().getStringExtra(EXTRA_PAPER_ID);
        if (paperId == null) {
            renderPaper(null);
            renderHistory(Collections.emptyList());
            return;
        }
        var repository = ((WordFlowApp) getApplication()).getExamRepository();
        repository.observePaper(paperId).observe(this, this::renderPaper);
        repository.observePaperAttempts(paperId).observe(this, this::renderHistory);
    }

    private void renderPaper(ExamPaperEntity loaded) {
        paper = loaded;
        binding.layoutPaperSections.removeAllViews();
        binding.tvAudioNotice.setVisibility(View.GONE);
        int questionCount = 0;
        if (loaded == null) {
            binding.tvPaperTitle.setText(R.string.exam_paper_missing);
            binding.tvPaperSource.setText(null);
            binding.tvPaperSummary.setText(null);
        } else {
            binding.tvPaperTitle.setText(loaded.title);
            binding.tvPaperSource.setText(sourceLabel(this, loaded.sourceType));
            questionCount = renderSections(readSections(loaded));
            String identity = loaded.year > 0 ? loaded.systemId + " · " + loaded.year : loaded.systemId;
            binding.tvPaperSummary.setText(getString(R.string.exam_paper_summary, identity, questionCount,
                    loaded.durationMin, scores.format(loaded.totalScore)));
        }
        if (questionCount == 0) {
            addRow(binding.layoutPaperSections, getString(R.string.exam_paper_empty_sections), null);
        }
        binding.btnPaperMock.setEnabled(questionCount > 0);
        binding.btnPaperPractice.setEnabled(questionCount > 0);
    }

    private List<ExamDtos.SectionPayload> readSections(ExamPaperEntity loaded) {
        try {
            ExamDtos.PaperPayload payload = gson.fromJson(loaded.payloadJson, ExamDtos.PaperPayload.class);
            return payload == null || payload.sections == null ? Collections.emptyList() : payload.sections;
        } catch (JsonParseException invalid) {
            return Collections.emptyList();
        }
    }

    private int renderSections(List<ExamDtos.SectionPayload> sections) {
        int total = 0;
        for (int index = 0; index < sections.size(); index++) {
            ExamDtos.SectionPayload section = sections.get(index);
            if (section == null || section.questions == null || section.questions.isEmpty()) continue;
            int count = 0;
            double score = 0;
            for (ExamDtos.QuestionPayload question : section.questions) {
                if (question == null) continue;
                count++;
                score += question.score;
            }
            if (count == 0) continue;
            total += count;
            String title = section.title == null || section.title.trim().isEmpty()
                    ? getString(R.string.exam_paper_section_unnamed, index + 1) : section.title;
            String summary = getString(R.string.exam_paper_section_summary, count, scores.format(score));
            if (section.timeLimitMin > 0) {
                summary = getString(R.string.exam_paper_section_timing, summary, section.timeLimitMin);
            }
            addRow(binding.layoutPaperSections, title, summary);
            if ("LISTENING".equalsIgnoreCase(section.sectionType)) binding.tvAudioNotice.setVisibility(View.VISIBLE);
        }
        return total;
    }

    private void renderHistory(List<ExamAttemptEntity> attempts) {
        binding.layoutPaperHistory.removeAllViews();
        if (attempts == null || attempts.isEmpty()) {
            addRow(binding.layoutPaperHistory, getString(R.string.exam_paper_empty_history), null);
            return;
        }
        DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (ExamAttemptEntity attempt : attempts) {
            boolean draft = ExamAttemptEntity.STATUS_IN_PROGRESS.equals(attempt.status);
            int mode = switch (attempt.mode) {
                case ExamAttemptEntity.MODE_PAPER_PRACTICE -> R.string.exam_paper_practice;
                case ExamAttemptEntity.MODE_FULL_EXAM -> R.string.exam_paper_mock;
                default -> R.string.exam_paper_generic_attempt;
            };
            String timestamp = date.format(new Date(draft ? attempt.startedAt : attempt.submittedAt));
            String summary = draft ? getString(R.string.exam_paper_attempt_draft, timestamp)
                    : getString(R.string.exam_paper_attempt_summary, timestamp,
                            scores.format(attempt.objectiveScore), attempt.elapsedSec);
            LinearLayout row = addRow(binding.layoutPaperHistory, getString(mode), summary);
            if (draft) {
                MaterialButton resume = new MaterialButton(this, null,
                        com.google.android.material.R.attr.materialButtonOutlinedStyle);
                resume.setText(R.string.exam_paper_resume);
                resume.setOnClickListener(view -> startActivity(ExamSessionActivity.resumeIntent(this, attempt.id)));
                row.addView(resume, new LinearLayout.LayoutParams(-2, -2));
            }
        }
    }

    private LinearLayout addRow(LinearLayout parent, String title, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(ThemeManager.glassCard(this, 14));
        int padding = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        row.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
        addLabel(row, title, 16, R.attr.wfTextPrimary);
        if (subtitle != null) addLabel(row, subtitle, 14, R.attr.wfTextSecondary);
        parent.addView(row, params);
        return row;
    }

    private void addLabel(LinearLayout row, String label, int size, @AttrRes int color) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(ThemeManager.color(this, color));
        row.addView(text);
    }

    private void start(String mode) {
        if (paper != null) startActivity(ExamSessionActivity.newIntent(this, paper.id, mode, "", paper.systemId, false));
    }

    static String sourceLabel(Context context, String type) {
        com.myapp.myapplication.core.exam.ExamSourceType source =
                com.myapp.myapplication.core.exam.ExamSourceType.fromStored(type);
        int label;
        switch (source) {
            case VERIFIED_OFFICIAL:
                label = R.string.exam_paper_source_verified;
                break;
            case OPEN_LICENSED:
                label = R.string.exam_paper_source_open;
                break;
            case ORIGINAL_MOCK:
                label = R.string.exam_paper_source_original;
                break;
            case USER_IMPORTED:
                label = R.string.exam_paper_source_imported;
                break;
            case AI_GENERATED:
                label = R.string.exam_paper_source_generated;
                break;
            case STRUCTURAL_DEMO:
            default:
                // Legacy "OFFICIAL_PAST_PAPER" claims were never re-verified, so they are shown
                // with the honest "user-marked" wording rather than as confirmed official papers.
                label = "OFFICIAL_PAST_PAPER".equals(type)
                        ? R.string.exam_paper_source_marked
                        : R.string.exam_paper_source_sample;
                break;
        }
        return context.getString(label);
    }
}

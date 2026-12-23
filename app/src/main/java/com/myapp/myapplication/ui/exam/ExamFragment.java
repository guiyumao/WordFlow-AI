package com.myapp.myapplication.ui.exam;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.exam.ExamPaperImport;
import com.myapp.myapplication.core.exam.ExamSourceType;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.databinding.FragmentExamBinding;

import com.myapp.myapplication.data.remote.dto.ExamDtos;
import java.util.ArrayList;
import java.util.List;

public class ExamFragment extends Fragment {

    private FragmentExamBinding binding;
    private ExamRepository examRepository;
    private final MutableLiveData<String> selectedSystem = new MutableLiveData<>("");
    private final List<ExamPaperEntity> paperList = new ArrayList<>();
    private RecyclerView.Adapter<PaperVH> adapter;

    private final ActivityResultLauncher<String[]> filePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            this::handleSelectedFile
    );

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentExamBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        examRepository = ((WordFlowApp) requireActivity().getApplication()).getExamRepository();

        setupRecyclerView();
        setupListeners();
        observeData();
    }

    @Override
    public void onResume() {
        super.onResume();
        examRepository.checkInProgressAttempt((attempt, questions) -> {
            if (binding == null) return;
            boolean has = attempt != null && questions != null && !questions.isEmpty();
            binding.bannerResumeExam.setVisibility(has ? View.VISIBLE : View.GONE);
        });
    }

    private void setupRecyclerView() {
        adapter = new RecyclerView.Adapter<>() {
            @NonNull
            @Override
            public PaperVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                LinearLayout card = new LinearLayout(parent.getContext());
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(com.myapp.myapplication.R.drawable.bg_card_modern);
                card.setElevation(com.myapp.myapplication.core.theme.ThemeManager.dp(requireContext(), 1));
                int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_lg);
                card.setPadding(pad, pad - pad/4, pad, pad - pad/4);
                card.setClickable(true);
                card.setFocusable(true);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.bottomMargin = com.myapp.myapplication.core.theme.ThemeManager.dp(requireContext(), 10);
                card.setLayoutParams(lp);
                return new PaperVH(card);
            }

            @Override
            public void onBindViewHolder(@NonNull PaperVH holder, int position) {
                holder.bind(paperList.get(position));
            }

            @Override
            public int getItemCount() {
                return paperList.size();
            }
        };
        binding.rvExamPapers.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvExamPapers.setAdapter(adapter);
    }

    private void setupListeners() {
        binding.btnWrongBook.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), WrongQuestionActivity.class))
        );

        binding.btnResumeExam.setOnClickListener(v ->
                startActivity(ExamSessionActivity.newIntent(requireContext(), "", "FULL_EXAM", "", "", true))
        );

        binding.cgExamSystems.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chip_sys_ky1) selectedSystem.setValue("KAOYAN_1");
            else if (id == R.id.chip_sys_ky2) selectedSystem.setValue("KAOYAN_2");
            else if (id == R.id.chip_sys_cet4) selectedSystem.setValue("CET4");
            else if (id == R.id.chip_sys_cet6) selectedSystem.setValue("CET6");
            else selectedSystem.setValue("");
        });

        binding.btnModeRandom.setOnClickListener(v ->
                startActivity(ExamSessionActivity.newIntent(requireContext(), "", "RANDOM", "", selectedSystem.getValue(), false))
        );

        binding.btnModeSection.setOnClickListener(v -> {
            String[] types = {"READING", "CLOZE", "NEW_TYPE", "TRANSLATION", "WRITING"};
            new AlertDialog.Builder(requireContext())
                    .setTitle("选择专项训练题型")
                    .setItems(types, (d, which) ->
                            startActivity(ExamSessionActivity.newIntent(
                                    requireContext(), "", "SECTION", types[which], selectedSystem.getValue(), false
                            ))
                    )
                    .show();
        });

        binding.btnImportPaper.setOnClickListener(v ->
                filePicker.launch(new String[]{"application/json", "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"})
        );
    }

    private void observeData() {
        Transformations.switchMap(selectedSystem, sys -> examRepository.observePapers(sys))
                .observe(getViewLifecycleOwner(), papers -> {
                    paperList.clear();
                    if (papers != null) paperList.addAll(papers);
                    adapter.notifyDataSetChanged();
                });

        examRepository.observeUnresolvedWrongCount().observe(getViewLifecycleOwner(), count ->
                binding.btnWrongBook.setText("错题本 " + (count != null ? count : 0))
        );
    }

    private void handleSelectedFile(Uri uri) {
        if (uri == null || binding == null) {
            return;
        }
        String name = getFileName(uri);
        // Two JSON shapes are supported: the documented bundle (schema_version + papers) and a
        // single paper payload. Sniff the head instead of guessing from the extension, so the
        // right validator reports the errors the user actually needs to fix.
        if (name.toLowerCase().endsWith(".json") && looksLikeBundle(uri)) {
            importBundle(uri);
            return;
        }
        var resolver = requireContext().getContentResolver();
        String system = selectedSystem.getValue();
        examRepository.previewPaper(name, system == null || system.isEmpty() ? "KAOYAN_1" : system,
                () -> resolver.openInputStream(uri)).observe(getViewLifecycleOwner(), result -> {
            binding.btnImportPaper.setEnabled(result.status != Resource.Status.LOADING);
            if (result.status == Resource.Status.SUCCESS && result.data != null) {
                showImportPreview(result.data);
            } else if (result.status == Resource.Status.ERROR) {
                Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private boolean looksLikeBundle(Uri uri) {
        try (java.io.InputStream stream = requireContext().getContentResolver().openInputStream(uri)) {
            if (stream == null) {
                return false;
            }
            byte[] head = new byte[512];
            int read = stream.read(head);
            if (read <= 0) {
                return false;
            }
            String text = new String(head, 0, read, java.nio.charset.StandardCharsets.UTF_8);
            return text.contains("\"schema_version\"");
        } catch (Exception error) {
            return false;
        }
    }

    private void importBundle(Uri uri) {
        var resolver = requireContext().getContentResolver();
        examRepository.importPapers(() -> resolver.openInputStream(uri))
                .observe(getViewLifecycleOwner(), result -> {
                    if (binding != null) {
                        binding.btnImportPaper.setEnabled(result.status != Resource.Status.LOADING);
                    }
                    if (result.status == Resource.Status.LOADING) {
                        return;
                    }
                    if (result.data != null) {
                        showBundleReport(result.data);
                    } else {
                        Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    /** Shows what was stored and, more importantly, every entry that was refused and why. */
    private void showBundleReport(ExamPaperImport.Report report) {
        StringBuilder body = new StringBuilder(report.summary());
        for (var paper : report.papers) {
            body.append("\n· ").append(paper.title)
                    .append("（").append(paper.sections.size()).append(" 章，来源 ")
                    .append(ExamSourceType.fromStored(paper.sourceType).label).append("）");
        }
        if (!report.errors.isEmpty()) {
            body.append("\n\n被跳过：");
            for (String error : report.errors) {
                body.append("\n· ").append(error);
            }
        }
        if (!report.warnings.isEmpty()) {
            body.append("\n\n提示：");
            for (String warning : report.warnings) {
                body.append("\n· ").append(warning);
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("导入结果")
                .setMessage(body.toString())
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showImportPreview(ExamDtos.PaperPayload paper) {
        List<String> questions = new ArrayList<>();
        for (var section : paper.sections) {
            for (var question : section.questions) {
                String options = question.options == null ? "" : android.text.TextUtils.join("\n", question.options);
                String answer = "UNVERIFIED".equals(question.answerStatus) ? "答案待核对"
                        : "导入答案 " + question.correctAnswer;
                questions.add(question.stem + (options.isEmpty() ? "" : "\n" + options) + "\n" + answer);
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("核对导入内容 · " + questions.size() + " 题")
                .setItems(questions.toArray(new String[0]), null)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认入库", (dialog, which) -> examRepository.confirmPaperImport(paper, () -> {
                    if (isAdded()) Toast.makeText(requireContext(), "试卷已收入本地", Toast.LENGTH_SHORT).show();
                }))
                .show();
    }

    private String getFileName(Uri uri) {
        String result = "imported_paper.json";
        try (Cursor cursor = requireContext().getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) result = cursor.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    class PaperVH extends RecyclerView.ViewHolder {
        TextView tvBadge, tvTitle, tvMeta;

        PaperVH(LinearLayout root) {
            super(root);
            tvBadge = new TextView(root.getContext());
            tvBadge.setTextColor(themeColor(R.attr.wfAccent));
            tvBadge.setTextSize(12f);
            tvBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            root.addView(tvBadge);

            tvTitle = new TextView(root.getContext());
            tvTitle.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvTitle.setTextSize(17f);
            tvTitle.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
            int gap=getResources().getDimensionPixelSize(R.dimen.wf_space_xs);
            tvTitle.setPadding(0,gap+2,gap+2,gap);
            root.addView(tvTitle);

            tvMeta = new TextView(root.getContext());
            tvMeta.setTextColor(themeColor(R.attr.wfTextSecondary));
            tvMeta.setTextSize(13f);
            root.addView(tvMeta);
        }

        void bind(ExamPaperEntity p) {
            String srcLabel = ExamPaperDetailActivity.sourceLabel(requireContext(), p.sourceType);
            tvBadge.setText(p.systemId + (p.year > 0 ? " · " + p.year : "")
                    + " · " + srcLabel + (p.isCompleted ? " · 已完成" : ""));
            tvTitle.setText(p.title);
            tvMeta.setText("时长 " + p.durationMin + " 分钟 · 总分 " + (int) p.totalScore + " 分 · "
                    + getString(R.string.exam_paper_view));

            itemView.setOnClickListener(v ->
                    startActivity(ExamPaperDetailActivity.newIntent(requireContext(), p.id))
            );
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(requireContext(), attr);
    }
}

package com.myapp.myapplication.ui.vocabulary;

import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.chip.Chip;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;
import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.data.repository.VocabularyRepository;
import com.myapp.myapplication.databinding.FragmentVocabularyBinding;

import java.util.List;

/**
 * Multi-system vocabulary browser, search, filter, and wordbook management screen.
 */
public class VocabularyFragment extends Fragment {

    private FragmentVocabularyBinding binding;
    private VocabularyViewModel viewModel;
    private WordListAdapter adapter;
    private com.myapp.myapplication.core.ui.WfBottomSheet filterSheet;
    private TtsHelper ttsHelper;
    private boolean packsRendered = false;
    private final ActivityResultLauncher<String[]> importLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importWords);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentVocabularyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ttsHelper = new TtsHelper(requireContext());
        viewModel = new ViewModelProvider(this).get(VocabularyViewModel.class);
        binding.etWordSearch.setText(viewModel.getCurrentFilter().query);
        updateCefrLabel();

        setupRecyclerView();
        setupListeners();
        observeData();
    }

    private void setupRecyclerView() {
        adapter = new WordListAdapter(new WordListAdapter.Listener() {
            @Override
            public void onWordClick(WordListItem item) {
                startActivity(WordDetailActivity.newIntent(requireContext(), item.wordId, item.packId));
            }

            @Override
            public void onSpeakClick(WordListItem item) {
                ttsHelper.speakUs(item.word);
            }

            @Override
            public void onWordbookToggle(WordListItem item) {
                viewModel.toggleWordbook(item);
            }
        });
        binding.rvWords.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvWords.setAdapter(adapter);
        binding.detailToggle.setSelected(true);
        adapter.showDetails(true);
    }

    private void setupListeners() {
        binding.closeLibrary.setOnClickListener(v -> {
            com.google.android.material.bottomnavigation.BottomNavigationView nav =
                    requireActivity().findViewById(R.id.bottom_nav);
            nav.setSelectedItemId(R.id.homeFragment);
        });
        binding.etWordSearch.setVisibility(View.VISIBLE);
        binding.searchToggle.setOnClickListener(v -> {
            boolean open = binding.etWordSearch.getVisibility() != View.VISIBLE;
            binding.etWordSearch.setVisibility(open ? View.VISIBLE : View.GONE);
            if (open) {
                binding.etWordSearch.requestFocus();
            } else {
                binding.etWordSearch.setText("");
                requireContext().getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(v.getWindowToken(), 0);
            }
            displayBook();
        });
        binding.detailToggle.setOnClickListener(v -> {
            boolean details = !v.isSelected();
            v.setSelected(details);
            v.setContentDescription(getString(details ? R.string.word_detail_off : R.string.word_detail_on));
            adapter.showDetails(details);
        });
        filterSheet = new com.myapp.myapplication.core.ui.WfBottomSheet(requireContext(), "词书与筛选");
        ((ViewGroup) binding.filterPanel.getParent()).removeView(binding.filterPanel);
        binding.filterPanel.setVisibility(View.VISIBLE);
        filterSheet.body.addView(binding.filterPanel);
        filterSheet.row("完成", filterSheet::dismiss);
        binding.filters.setOnClickListener(v -> filterSheet.show());
        binding.dailyEntry.setOnClickListener(v -> {
            filterSheet.dismiss();
            var host=(com.myapp.myapplication.MainActivity)requireActivity();
            host.openStudyDesk();
        });
        binding.btnPreviousWords.setOnClickListener(view -> changePage(-1));
        binding.btnNextWords.setOnClickListener(view -> changePage(1));
        binding.btnCefr.setOnClickListener(view -> selectCefr());
        binding.btnImportWords.setOnClickListener(view -> {
            filterSheet.dismiss();
            chooseImportFile();
        });
        binding.etWordSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                displayBook();
                viewModel.setQuery(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        binding.cgListMode.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            viewModel.setProgressMode(id == R.id.chip_mode_learned ? "learned"
                    : id == R.id.chip_mode_due ? "due" : id == R.id.chip_mode_weak ? "weak" : "all");
            binding.rvWords.scrollToPosition(0);
            if (id == R.id.chip_mode_wordbook) {
                viewModel.setListMode(true, false);
            } else if (id == R.id.chip_mode_favorite) {
                viewModel.setListMode(false, true);
            } else {
                viewModel.setListMode(false, false);
            }
        });

        binding.cgPos.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chip_pos_n) {
                viewModel.setPos("n.");
            } else if (id == R.id.chip_pos_v) {
                viewModel.setPos("v.");
            } else if (id == R.id.chip_pos_adj) {
                viewModel.setPos("adj.");
            } else {
                viewModel.setPos("");
            }
        });
    }

    @Override public void onResume() {
        super.onResume();
        viewModel.refreshProgress();
    }

    private void changePage(int direction) {
        binding.btnPreviousWords.setEnabled(false);
        binding.btnNextWords.setEnabled(false);
        viewModel.movePage(direction);
        binding.rvWords.scrollToPosition(0);
    }

    private void selectCefr() {
        String[] levels = {"难度不限", "A1", "A2", "B1", "B2", "C1", "C2"};
        int selected = java.util.Arrays.asList(levels).indexOf(viewModel.getCurrentFilter().cefr);
        new AlertDialog.Builder(requireContext())
                .setTitle("按 CEFR 等级筛选")
                .setSingleChoiceItems(levels, Math.max(0, selected), (dialog, choice) -> {
                    viewModel.setCefr(choice == 0 ? "" : levels[choice]);
                    updateCefrLabel();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateCefrLabel() {
        String level = viewModel.getCurrentFilter().cefr;
        binding.btnCefr.setText(level.isEmpty() ? "难度不限" : "难度 " + level);
    }

    private void chooseImportFile() {
        if (viewModel.getCurrentFilter().packId.isEmpty()) {
            Toast.makeText(requireContext(), "请先选择要导入的词书", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("导入 JSON 或 CSV 词库")
                .setMessage("文件须为 UTF-8。CSV 表头包含 word、pos、meaning_zh。"
                        + "\nJSON 为数组，每个词包含 word 和 senses，义项含 pos、meaning_zh。")
                .setPositiveButton("选择文件", (dialog, choice) -> importLauncher.launch(new String[]{"*/*"}))
                .setNegativeButton("取消", null)
                .show();
    }

    private void importWords(Uri uri) {
        if (uri == null || binding == null) {
            return;
        }
        var resolver = requireContext().getContentResolver();
        // Preview first: the user must see what will be created before anything is written.
        androidx.lifecycle.LiveData<Resource<com.myapp.myapplication.data.repository
                .VocabularyRepository.ImportPreview>> live =
                viewModel.previewImport(() -> resolver.openInputStream(uri));
        binding.btnImportWords.setEnabled(false);
        live.observe(getViewLifecycleOwner(), result -> {
            boolean loading = result.status == Resource.Status.LOADING;
            binding.btnImportWords.setEnabled(!loading);
            if (loading) {
                return;
            }
            if (result.status != Resource.Status.SUCCESS || result.data == null) {
                Toast.makeText(requireContext(),
                        result.message == null ? "无法预览该文件" : result.message,
                        Toast.LENGTH_LONG).show();
                return;
            }
            showPreviewDialog(uri, result.data);
        });
    }

    private void showPreviewDialog(Uri uri, com.myapp.myapplication.data.repository
            .VocabularyRepository.ImportPreview preview) {
        if (binding == null) {
            return;
        }
        StringBuilder message = new StringBuilder();
        if (preview.isEmpty()) {
            message.append("没有可导入的词条。\n\n");
        } else {
            message.append("原始记录 ").append(preview.rawRows).append(" 行\n")
                    .append("有效词条 ").append(preview.validRows).append(" 个\n")
                    .append("新增单词 ").append(preview.newWords).append(" · 已存在 ")
                    .append(preview.existingWords).append("\n")
                    .append("新增词包关联 ").append(preview.newLinks).append(" · 已关联 ")
                    .append(preview.existingLinks).append("\n");
            if (preview.duplicateRows > 0) {
                message.append("文件内重复 ").append(preview.duplicateRows).append(" 条\n");
            }
            if (preview.missingSenseRows > 0) {
                message.append("缺少释义 ").append(preview.missingSenseRows).append(" 条\n");
            }
            if (preview.invalidRows > 0) {
                message.append("无效记录 ").append(preview.invalidRows).append(" 条\n");
            }
            if (!preview.samples.isEmpty()) {
                message.append("\n示例：\n");
                for (String sample : preview.samples) {
                    message.append("· ").append(sample).append('\n');
                }
            }
            if (!preview.errors.isEmpty()) {
                message.append("\n被跳过：\n");
                int count = 0;
                for (String error : preview.errors) {
                    if (count++ >= 3) {
                        message.append("…共 ").append(preview.errors.size()).append(" 条\n");
                        break;
                    }
                    message.append("· ").append(error).append('\n');
                }
            }
        }

        androidx.appcompat.app.AlertDialog.Builder builder =
                new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                        .setTitle("导入预览")
                        .setMessage(message.toString().trim())
                        .setNegativeButton("取消", null);
        if (!preview.isEmpty()) {
            builder.setPositiveButton("确认导入", (dialog, which) -> commitImport(uri));
        }
        builder.show();
    }

    private void commitImport(Uri uri) {
        var resolver = requireContext().getContentResolver();
        viewModel.importWords(() -> resolver.openInputStream(uri))
                .observe(getViewLifecycleOwner(), result -> {
                    boolean loading = result.status == Resource.Status.LOADING;
                    binding.btnImportWords.setEnabled(!loading);
                    if (loading) {
                        return;
                    }
                    String message = result.status == Resource.Status.SUCCESS
                            ? "已导入 " + result.data + " 条词库记录" : result.message;
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                });
    }

    private int dailyNew=20,dailyReview=100;
    private String currentPack = "KAOYAN_1";
    private List<com.myapp.myapplication.data.local.dao.UserWordProgressDao.PackTotals> totals;

    private static long startOfDayMs() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static int secondsToMin(Integer seconds) {
        if (seconds == null) return 0;
        return Math.max(0, Math.round(seconds / 60.0f));
    }

    private void displayBook() {
        if(totals==null)return;
        binding.currentBook.setVisibility(View.GONE);
        for(var pack:totals) {
            if(!pack.packId.equals(currentPack))continue;
            binding.cover.setText(switch(currentPack){
                case "IELTS" -> "雅思";
                case "CET4" -> "四级";
                case "CET6" -> "六级";
                case "DAILY" -> "日常";
                case "ACADEMIC" -> "学术";
                case "SOFTWARE" -> "软件";
                default -> currentPack.startsWith("KAOYAN_")?currentPack.replace("KAOYAN_","考研\n"):"词书";
            });
            binding.bookName.setText(pack.name + "  ▾");
            int learned = pack.learned;
            int total = pack.total;
            binding.bookInfo.setText("已学 " + learned + " / " + total + " 词");
            binding.bookProgress.setMax(100);
            binding.bookProgress.setProgress(total > 0 ? Math.min(100, learned * 100 / total) : 0);
            binding.currentBook.setVisibility(binding.etWordSearch.length()>0 || getResources().getConfiguration().screenHeightDp<555 ? View.GONE : View.VISIBLE);
            break;
        }
    }

    private void chooseBook(){
        if(totals==null || totals.isEmpty())return;
        var books=new java.util.ArrayList<>(totals);
        String[] labels=new String[books.size()];
        int selected=-1;
        for(int i=0;i<books.size();i++){
            var book=books.get(i);
            if(book.packId.equals(currentPack))selected=i;
            labels[i]=book.name.replace("大学英语四级 CET-4","英语四级 CET-4").replace("大学英语六级 CET-6","英语六级 CET-6")+" · "+book.total+" 词";
        }
        new AlertDialog.Builder(requireContext()).setTitle("切换学习词书")
            .setSingleChoiceItems(labels,selected,(dialog,index)->{
                dialog.dismiss();
                var pack=books.get(index);
                if(pack.total<=0){
                    Toast.makeText(requireContext(),"这本词书还没有单词",Toast.LENGTH_SHORT).show();
                    return;
                }
                var app=(com.myapp.myapplication.WordFlowApp)requireActivity().getApplication();
                app.getStudyPlanRepository().savePackGoal(pack.packId,dailyNew,dailyReview,goal->{
                    if(binding==null)return;
                    if(goal==null){Toast.makeText(requireContext(),"切换失败，请重试",Toast.LENGTH_SHORT).show();return;}
                    viewModel.setPackId(pack.packId);
                    for(int i=0;i<binding.cgPacks.getChildCount();i++){
                        var chip=binding.cgPacks.getChildAt(i);
                        if(pack.packId.equals(chip.getTag()))binding.cgPacks.check(chip.getId());
                    }
                    binding.rvWords.scrollToPosition(0);
                    Toast.makeText(requireContext(),"已切换至"+pack.name,Toast.LENGTH_SHORT).show();
                });
            }).setNeutralButton("词表来源",(dialog,index)->new AlertDialog.Builder(requireContext())
                .setTitle("离线词书说明")
                .setMessage("四级、六级、考研、雅思采用 ECDICT 对应标签词，并补充常用基础词。日常英语按通用词频选词。考研一和二共用词表，分别记录进度。\n\n这些是学习用选词，非官方考纲或真题考频。部分词条没有音标、例句或配图。\n\nECDICT · MIT License\nCopyright (c) 2025 Linwei\ngithub.com/skywind3000/ECDICT")
                .setPositiveButton("知道了",null).show())
            .setNegativeButton("取消",null).show();
    }

    private void observeData() {
        var app=(com.myapp.myapplication.WordFlowApp)requireActivity().getApplication();
        app.getReviewRepository().observeLearningPlan().observe(getViewLifecycleOwner(),plan->{
            if(plan!=null){dailyNew=plan.dailyNewLimit;dailyReview=plan.dailyReviewLimit;}
            currentPack=plan==null?"KAOYAN_1":plan.activePackId;
            displayBook();
        });
        app.getDatabase().userWordProgressDao().observePackTotals().observe(getViewLifecycleOwner(),items->{
            totals=items;
            displayBook();
        });
        long startOfDay = startOfDayMs();
        app.getDatabase().reviewLogDao().observeTodayReviewedCount(startOfDay)
                .observe(getViewLifecycleOwner(), count ->
                        binding.statsTodayWords.setText(String.valueOf(count == null ? 0 : count)));
        app.getDatabase().userWordProgressDao().observeLearnedCount()
                .observe(getViewLifecycleOwner(), count ->
                        binding.statsLearnedWords.setText(String.valueOf(count == null ? 0 : count)));
        app.getDatabase().studySessionDao().observeTotalSecondsSince(startOfDay)
                .observe(getViewLifecycleOwner(), seconds ->
                        binding.statsTodayMin.setText(String.valueOf(secondsToMin(seconds))));
        app.getDatabase().studySessionDao().observeTotalSeconds()
                .observe(getViewLifecycleOwner(), seconds ->
                        binding.statsTotalMin.setText(String.valueOf(secondsToMin(seconds))));
        binding.insights.setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),InsightActivity.class).putExtra("pack",currentPack)));
        binding.storyShelf.setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),StoryActivity.class).putExtra("pack",currentPack)));
        binding.dictation.setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),DictationActivity.class)
                .putExtra("pack",currentPack).putExtra("title",binding.bookName.getText().toString())));
        binding.campusWords.setOnClickListener(v->LearnTopics.campus(requireActivity(),currentPack));
        binding.familyWords.setOnClickListener(v->LearnTopics.family(requireActivity(),currentPack));
        binding.phraseBook.setOnClickListener(v->LearnTopics.phrases(requireActivity(),currentPack));
        binding.weakWords.setOnClickListener(v->LearnTopics.hard(requireActivity(),currentPack));
        binding.continueBook.setOnClickListener(v->startActivity(WordStudyActivity.newIntent(requireContext(),currentPack,false)));
        binding.bookName.setOnClickListener(v->chooseBook());
        binding.cover.setOnClickListener(v->chooseBook());
        binding.wordbookEntry.setOnClickListener(v -> binding.cgListMode.check(R.id.chip_mode_wordbook));
        viewModel.observePacks().observe(getViewLifecycleOwner(), packs -> {
            if (packs != null && !packs.isEmpty() && (!packsRendered || binding.cgPacks.getChildCount()!=packs.size()+1)) {
                renderPackChips(packs);
                packsRendered = true;
            }
        });

        viewModel.observeWords().observe(getViewLifecycleOwner(), words -> {
            boolean empty = words == null || words.isEmpty();
            boolean more = words != null && words.size() > VocabularyRepository.PAGE_SIZE;
            int offset = viewModel.getCurrentFilter().offset;
            if (empty && offset > 0) {
                viewModel.movePage(-1);
                return;
            }
            adapter.submitList(more ? words.subList(0, VocabularyRepository.PAGE_SIZE) : words);
            binding.tvEmptyWords.setVisibility(empty ? View.VISIBLE : View.GONE);
            binding.rvWords.setVisibility(empty ? View.GONE : View.VISIBLE);
            binding.layoutWordPages.setVisibility(more || offset > 0 ? View.VISIBLE : View.GONE);
            binding.btnPreviousWords.setEnabled(offset > 0);
            binding.btnNextWords.setEnabled(more);
            binding.tvWordPage.setText("第 " + (1 + offset / VocabularyRepository.PAGE_SIZE) + " 页");
        });

        viewModel.observeWordbookCount().observe(getViewLifecycleOwner(), count -> {
            int val = count != null ? count : 0;
            binding.chipModeWordbook.setText("生词本 " + val);
            binding.wordbookEntry.setText("生词本 " + val);
        });

        app.getDatabase().savedSentenceDao().observeCount()
                .observe(getViewLifecycleOwner(), count -> {
                    int val = count != null ? count : 0;
                    binding.sentenceEntry.setText("句库 " + val + " 句");
                });
        app.getDatabase().wordNoteDao().observeCount()
                .observe(getViewLifecycleOwner(), count -> {
                    int val = count != null ? count : 0;
                    binding.noteEntry.setText("笔记 " + val + " 条");
                });
        binding.sentenceEntry.setOnClickListener(v -> startActivity(
                PersonalContentActivity.intentFor(requireContext(),
                        PersonalContentActivity.TYPE_SENTENCE)));
        binding.noteEntry.setOnClickListener(v -> startActivity(
                PersonalContentActivity.intentFor(requireContext(),
                        PersonalContentActivity.TYPE_NOTE)));
        binding.audioReview.setOnClickListener(v -> startActivity(
                AudioStudyActivity.intentFor(requireContext(), currentPack,
                        AudioStudyActivity.MODE_REVIEW)));
        binding.audioPreview.setOnClickListener(v -> startActivity(
                AudioStudyActivity.intentFor(requireContext(), currentPack,
                        AudioStudyActivity.MODE_PREVIEW)));
    }

    private void renderPackChips(List<VocabularyPackEntity> packs) {
        binding.cgPacks.setOnCheckedStateChangeListener(null);
        binding.cgPacks.removeAllViews();

        Chip allChip = createFilterChip("全部体系", "");
        binding.cgPacks.addView(allChip);

        String active = viewModel.getCurrentFilter().packId;
        int checkedId = allChip.getId();
        for (VocabularyPackEntity pack : packs) {
            Chip chip = createFilterChip(pack.name+" · "+pack.totalWords, pack.id);
            binding.cgPacks.addView(chip);
            if (pack.id.equals(active)) {
                checkedId = chip.getId();
            }
        }
        binding.cgPacks.check(checkedId);

        binding.cgPacks.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            Chip selected = group.findViewById(checkedIds.get(0));
            if (selected != null && selected.getTag() instanceof String) {
                viewModel.setPackId((String) selected.getTag());
            }
        });
    }

    private Chip createFilterChip(String label, String packId) {
        Chip chip = new Chip(requireContext());
        chip.setId(View.generateViewId());
        chip.setText(label);
        chip.setTag(packId);
        chip.setCheckable(true);
        return chip;
    }

    @Override
    public void onDestroyView() {
        filterSheet.dismiss();
        filterSheet = null;
        super.onDestroyView();
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
        packsRendered = false;
        binding = null;
    }
}

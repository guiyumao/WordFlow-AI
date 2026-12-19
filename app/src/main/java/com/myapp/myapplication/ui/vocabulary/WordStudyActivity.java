package com.myapp.myapplication.ui.vocabulary;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.myapp.myapplication.core.fsrs.FsrsScheduler;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.databinding.ActivityWordStudyBinding;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * FSRS flashcard study and review activity with 4-grade rating and interval preview.
 */
public class WordStudyActivity extends AppCompatActivity {

    public static final String EXTRA_PACK_ID = "extra_pack_id";
    public static final String EXTRA_NEW_ONLY = "new_only";
    public static final String EXTRA_REVIEW_ONLY = "extra_review_only";

    private ActivityWordStudyBinding binding;
    private WordStudyViewModel viewModel;
    private TtsHelper ttsHelper;
    private com.myapp.myapplication.core.ai.MemoryLesson[] library;

    public static Intent newIntent(Context context, String packId, boolean reviewOnly) {
        Intent intent = new Intent(context, reviewOnly ? WordStudyActivity.class : LearnActivity.class);
        intent.putExtra(EXTRA_PACK_ID, packId == null ? "" : packId);
        intent.putExtra(EXTRA_REVIEW_ONLY, reviewOnly);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityWordStudyBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootWordStudy, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ttsHelper = new TtsHelper(this);
        viewModel = new ViewModelProvider(this).get(WordStudyViewModel.class);

        String packId = getIntent().getStringExtra(EXTRA_PACK_ID);
        boolean reviewOnly = getIntent().getBooleanExtra(EXTRA_REVIEW_ONLY, false);

        setupListeners();
        observeData();
        viewModel.startSession(packId, reviewOnly, getIntent().getBooleanExtra(EXTRA_NEW_ONLY,false));
    }

    private void setupListeners() {
        binding.btnCloseStudy.setOnClickListener(v -> finish());
        binding.btnFinishDone.setOnClickListener(v -> finish());
        binding.btnUndoRating.setOnClickListener(v -> viewModel.undoLastRating());

        View.OnClickListener flipListener = v -> flipCard();
        binding.cardFlash.setOnClickListener(flipListener);
        binding.btnShowAnswer.setOnClickListener(flipListener);

        binding.btnCardSpeak.setOnClickListener(v -> {
            ReviewRepository.StudyCard card = viewModel.getCurrentCard();
            if (card != null && card.detail != null && card.detail.word != null) {
                ttsHelper.speakUs(card.detail.word.word);
            }
        });

        binding.btnRateAgain.setOnClickListener(v -> viewModel.submitRating(FsrsScheduler.Rating.AGAIN));
        binding.btnRateHard.setOnClickListener(v -> viewModel.submitRating(FsrsScheduler.Rating.HARD));
        binding.btnRateGood.setOnClickListener(v -> viewModel.submitRating(FsrsScheduler.Rating.GOOD));
        binding.btnRateEasy.setOnClickListener(v -> viewModel.submitRating(FsrsScheduler.Rating.EASY));
    }

    private void observeData() {
        viewModel.getCurrentIndexLive().observe(this, idx -> renderCurrentCard());
        viewModel.getQueueLive().observe(this, q -> renderCurrentCard());

        viewModel.getAnswerShownLive().observe(this, shown -> {
            boolean isShown = Boolean.TRUE.equals(shown);
            renderPrompt(viewModel.getCurrentCard(),isShown);
            binding.layoutCardBack.setVisibility(isShown ? View.VISIBLE : View.GONE);
            binding.tvTapHint.setVisibility(isShown ? View.GONE : View.VISIBLE);
            binding.btnShowAnswer.setVisibility(isShown ? View.GONE : View.VISIBLE);
            binding.layoutRatings.setVisibility(isShown ? View.VISIBLE : View.GONE);

            if (isShown) {
                binding.btnRateAgain.setText("生疏\n" + viewModel.previewInterval(FsrsScheduler.Rating.AGAIN));
                binding.btnRateHard.setText("困难\n" + viewModel.previewInterval(FsrsScheduler.Rating.HARD));
                binding.btnRateGood.setText("掌握\n" + viewModel.previewInterval(FsrsScheduler.Rating.GOOD));
                binding.btnRateEasy.setText("简单\n" + viewModel.previewInterval(FsrsScheduler.Rating.EASY));
            }
        });

        viewModel.getSavingLive().observe(this, saving -> {
            boolean enabled = !Boolean.TRUE.equals(saving);
            binding.btnRateAgain.setEnabled(enabled);
            binding.btnRateHard.setEnabled(enabled);
            binding.btnRateGood.setEnabled(enabled);
            binding.btnRateEasy.setEnabled(enabled);
            updateUndoButton();
        });
        viewModel.getCanUndo().observe(this, canUndo -> updateUndoButton());
        viewModel.getSaveFailedLive().observe(this, failed -> {
            if (Boolean.TRUE.equals(failed)) {
                Toast.makeText(this, "操作未保存，请重试或重新打开本次学习。", Toast.LENGTH_LONG).show();
            }
        });

        viewModel.getCompletedLive().observe(this, done -> {
            if (Boolean.TRUE.equals(done)) {
                binding.cardFlash.setVisibility(View.GONE);
                binding.bottomRatingBar.setVisibility(View.GONE);
                binding.layoutStudyDone.setVisibility(View.VISIBLE);
                int count = viewModel.getReviewedCount();
                binding.tvDoneSummary.setText(count > 0
                        ? "本次共完成 " + count + " 个单词的 FSRS 记忆调度。"
                        : "当前词库暂无待学习或到期复习的单词。");
            } else {
                binding.cardFlash.setVisibility(View.VISIBLE);
                binding.bottomRatingBar.setVisibility(View.VISIBLE);
                binding.layoutStudyDone.setVisibility(View.GONE);
            }
        });
    }

    private void updateUndoButton() {
        binding.btnUndoRating.setEnabled(Boolean.TRUE.equals(viewModel.getCanUndo().getValue())
                && !Boolean.TRUE.equals(viewModel.getSavingLive().getValue()));
    }

    private void flipCard() {
        if (Boolean.TRUE.equals(viewModel.getAnswerShownLive().getValue())
                || viewModel.getCurrentCard() == null || !binding.btnShowAnswer.isEnabled()) {
            return;
        }
        if (!com.myapp.myapplication.core.theme.ThemeManager.motionEnabled(this)) {
            viewModel.showAnswer();
            return;
        }
        View card = binding.cardFlash;
        card.setCameraDistance(8000 * getResources().getDisplayMetrics().density);
        binding.btnShowAnswer.setEnabled(false);
        card.animate().rotationY(90f).setDuration(110).withEndAction(() -> {
            viewModel.showAnswer();
            card.setRotationY(-90f);
            card.animate().rotationY(0f).setDuration(110)
                    .withEndAction(() -> binding.btnShowAnswer.setEnabled(true)).start();
        }).start();
    }

    private void renderCurrentCard() {
        ReviewRepository.StudyCard card = viewModel.getCurrentCard();
        if (card == null || card.detail == null || card.detail.word == null) {
            return;
        }
        int total = viewModel.getQueueLive().getValue() != null ? viewModel.getQueueLive().getValue().size() : 0;
        int idx = viewModel.getCurrentIndexLive().getValue() != null ? viewModel.getCurrentIndexLive().getValue() : 0;

        binding.tvStudyCounter.setText((idx + 1) + " / " + total);
        binding.progressStudy.setMax(Math.max(1, total));
        binding.progressStudy.setProgress(idx + 1);

        binding.tvCardState.setText(card.progress.packId + " · " + formatStateLabel(card.progress.fsrsState));
        binding.memory.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.open(this,card.detail.word.word,card.progress.packId)));
        renderPrompt(card,Boolean.TRUE.equals(viewModel.getAnswerShownLive().getValue()));

        StringBuilder sensesSb = new StringBuilder();
        if (card.detail.senses != null) {
            for (WordSenseEntity s : card.detail.senses) {
                if (sensesSb.length() > 0) sensesSb.append("\n");
                sensesSb.append(s.pos).append(" ").append(s.meaningZh);
            }
        }
        if(library==null) library=com.myapp.myapplication.core.learn.LearnContent.library(this);
        var focus=com.myapp.myapplication.core.learn.LearnContent.build(card.detail,card.progress.packId,library);
        binding.tvCardSenses.setText(focus==null?sensesSb.toString():"本词书重点  ·  "+focus.focus()+"\n"+sensesSb);

        StringBuilder exSb = new StringBuilder();
        if (card.detail.examples != null && !card.detail.examples.isEmpty()) {
            WordExampleEntity ex = card.detail.examples.get(0);
            exSb.append(ex.sentenceEn).append("\n").append(ex.sentenceZh);
        }
        binding.tvCardExample.setText(focus!=null&&!focus.sentence().isEmpty()
                ?focus.sentence()+"\n"+focus.chinese():exSb.toString());

        if (!TextUtils.isEmpty(card.detail.word.rootAffix)) {
            binding.tvCardRoot.setVisibility(View.VISIBLE);
            binding.tvCardRoot.setText("构词联想  ·  " + card.detail.word.rootAffix);
        } else {
            binding.tvCardRoot.setVisibility(View.GONE);
        }
        if(card.sense!=null){
            binding.tvCardSenses.setText("本句义项  ·  "+card.sense.meaning+"\n"+sensesSb);
            binding.tvCardExample.setText(card.sense.sentence()+"\n"+card.sense.translation());
            if(card.sense.lesson!=null) binding.memory.setOnClickListener(v->startActivity(
                    com.myapp.myapplication.ui.ai.MemoryActivity.open(this,card.sense.lesson.phrase,card.progress.packId)));
        }
    }

    private void renderPrompt(ReviewRepository.StudyCard card, boolean shown) {
        if (card == null || card.detail == null || card.detail.word == null) return;
        var word = card.detail.word;
        binding.tvCardWord.setTextSize(word.word.contains(" ") ? 32 : 40);
        binding.tvCardWord.setText(word.word);
        binding.tvCardPhonetic.setText(TextUtils.isEmpty(word.usPhonetic) ? "" : "美 " + word.usPhonetic);
        if(!shown && card.sense!=null){
            binding.tvCardPhonetic.setText(card.sense.sentence());
            return;
        }
        if (!shown && word.word.contains(" ") && card.detail.examples != null) {
            for (var ex : card.detail.examples) {
                String blank = com.myapp.myapplication.core.ai.MemoryLesson.mask(ex.sentenceEn,word.word);
                if (!blank.equals(ex.sentenceEn)) {
                    binding.tvCardWord.setTextSize(21);
                    binding.tvCardWord.setText(blank);
                    binding.tvCardPhonetic.setText(ex.sentenceZh);
                    break;
                }
            }
        }
    }

    private String formatStateLabel(int fsrsState) {
        switch (fsrsState) {
            case UserWordProgressEntity.STATE_LEARNING:
                return "学习中";
            case UserWordProgressEntity.STATE_REVIEW:
                return "到期复习";
            case UserWordProgressEntity.STATE_RELEARNING:
                return "重学中";
            default:
                return "新词";
        }
    }

    @Override
    protected void onDestroy() {
        binding.cardFlash.animate().cancel();
        super.onDestroy();
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
    }
}

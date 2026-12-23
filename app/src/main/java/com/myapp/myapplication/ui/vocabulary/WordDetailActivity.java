package com.myapp.myapplication.ui.vocabulary;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.myapp.myapplication.R;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.databinding.ActivityWordDetailBinding;
import com.myapp.myapplication.ui.coach.CoachChallengeActivity;
import com.myapp.myapplication.ui.coach.CoachDrillActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Displays full multi-sense word details, examples, TTS audio, wordbook & collection controls.
 */
public class WordDetailActivity extends AppCompatActivity {

    public static final String EXTRA_WORD_ID = "extra_word_id";
    public static final String EXTRA_PACK_ID = "extra_pack_id";

    private ActivityWordDetailBinding binding;
    private WordDetailViewModel viewModel;
    private TtsHelper ttsHelper;
    private com.myapp.myapplication.data.repository.CoachRepository coachRepository;
    private LinearLayout coachCard;
    private LinearLayout coachLadder;
    private LinearLayout coachDimensions;
    private TextView coachNext;
    private TextView coachNote;

    private long wordId;
    private String packId;
    private String currentWordText = "";
    private String currentPhonetic;
    private List<WordCollectionEntity> allCollections = Collections.emptyList();
    private Set<Long> assignedCollectionIds = new HashSet<>();
    private final Map<String, String> savedSentenceByEn = new HashMap<>();
    private WordNoteEntity currentNote;
    private android.widget.Button noteButton;

    public static Intent newIntent(Context context, long wordId, String packId) {
        Intent intent = new Intent(context, WordDetailActivity.class);
        intent.putExtra(EXTRA_WORD_ID, wordId);
        intent.putExtra(EXTRA_PACK_ID, packId == null || packId.isEmpty() ? "CET4" : packId);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityWordDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootWordDetail, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        wordId = getIntent().getLongExtra(EXTRA_WORD_ID, 0L);
        packId = getIntent().getStringExtra(EXTRA_PACK_ID);
        if (packId == null || packId.isEmpty()) {
            packId = "CET4";
        }
        binding.tvPackBadge.setText(packId);

        ttsHelper = new TtsHelper(this);
        viewModel = new ViewModelProvider(this).get(WordDetailViewModel.class);
        coachRepository = new com.myapp.myapplication.data.repository.CoachRepository(
                ((com.myapp.myapplication.WordFlowApp) getApplication()).getDatabase(),
                ((com.myapp.myapplication.WordFlowApp) getApplication()).getAppExecutors());

        setupListeners();
        observeData();
    }

    /**
     * Pronunciation buttons must never fail silently: when the device has no bound TTS engine we
     * tell the user what is missing instead of leaving them with a button that does nothing.
     */
    private void speakOrExplain(String text, boolean us) {
        boolean spoken = us ? ttsHelper.speakUs(text) : ttsHelper.speakUk(text);
        if (spoken) {
            return;
        }
        if (ttsHelper.isUnavailable()) {
            Toast.makeText(this, R.string.tts_unavailable, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, R.string.tts_not_ready, Toast.LENGTH_SHORT).show();
        }
    }

    private void startShadowing() {
        if (currentWordText == null || currentWordText.trim().isEmpty()) {
            Toast.makeText(this, "还没有加载到单词", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(com.myapp.myapplication.ui.speech.ShadowingActivity
                .intentFor(this, currentWordText, currentPhonetic));
    }

    private void setupListeners() {        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnUsAudio.setOnClickListener(v -> speakOrExplain(currentWordText, true));
        binding.btnUkAudio.setOnClickListener(v -> speakOrExplain(currentWordText, false));
        binding.btnShadowing.setOnClickListener(v -> startShadowing());
        binding.btnToggleWordbook.setOnClickListener(v -> viewModel.toggleWordbook(wordId, packId));
        binding.btnFavorite.setOnClickListener(v -> viewModel.toggleFavorite(wordId, packId));
        binding.btnManageCollections.setOnClickListener(v -> showCollectionDialog());

        binding.seekMastery.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                binding.tvMasteryLabel.setText("掌握程度：" + progress + " / 5");
                if (fromUser) {
                    viewModel.updateMasteryLevel(wordId, packId, progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void observeData() {
        viewModel.observeWordDetail(wordId).observe(this, this::renderWordDetail);

        viewModel.observeProgress(wordId, packId).observe(this, progress -> {
            boolean inWordbook = progress != null && progress.isInWordbook;
            boolean isFavorite = progress != null && progress.isFavorite;
            int mastery = progress != null ? progress.masteryLevel : 0;

            binding.btnToggleWordbook.setText(inWordbook ? "✓ 已在生词本（点击移除）" : "+ 加入生词本");
            binding.btnFavorite.setText(isFavorite ? "★ 已收藏" : "☆ 收藏");
            binding.seekMastery.setProgress(mastery);
            binding.tvMasteryLabel.setText("掌握程度：" + mastery + " / 5");
        });

        viewModel.observeAllCollections().observe(this, collections ->
                allCollections = collections != null ? collections : Collections.emptyList()
        );

        viewModel.observeCollectionIdsForWord(wordId).observe(this, ids ->
                assignedCollectionIds = ids != null ? new HashSet<>(ids) : new HashSet<>()
        );

        ((com.myapp.myapplication.WordFlowApp) getApplication()).getDatabase()
                .wordNoteDao().observeForWord(wordId, packId).observe(this, note -> {
                currentNote = note;
                refreshNoteButton();
        });
    }

    private com.myapp.myapplication.core.ai.MemoryLesson[] library;
    private void renderWordDetail(WordDetailPojo detail) {
        if (detail == null || detail.word == null) {
            return;
        }
        currentWordText = detail.word.word;
        currentPhonetic = detail.word.usPhonetic;
        if(library==null) library=com.myapp.myapplication.core.learn.LearnContent.library(this);
        binding.memory.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.open(this,currentWordText,packId)));
        binding.tvWord.setText(detail.word.word);
        binding.tvCefr.setText(TextUtils.isEmpty(detail.word.cefrLevel) ? "-" : detail.word.cefrLevel);
        binding.btnUsAudio.setText("美 " + (detail.word.usPhonetic != null ? detail.word.usPhonetic : ""));
        binding.btnUkAudio.setText("英 " + (detail.word.ukPhonetic != null ? detail.word.ukPhonetic : ""));

        if (!TextUtils.isEmpty(detail.word.rootAffix)) {
            binding.tvRootAffix.setVisibility(View.VISIBLE);
            binding.tvRootAffix.setText(("WordFlow 原创练习".equals(detail.word.source)?"构词  ·  ":"联想提示（未经词源核验）  ·  ") + detail.word.rootAffix);
        } else {
            binding.tvRootAffix.setVisibility(View.GONE);
        }

        renderSenses(detail.senses);
        var focus=com.myapp.myapplication.core.learn.LearnContent.build(detail,packId==null?"":packId,library);
        if(focus!=null){
            TextView heading=new TextView(this);
            heading.setText("本词书重点  ·  "+focus.focus());
            heading.setTextColor(themeColor(R.attr.wfAccent));
            heading.setTextSize(18);
            heading.setPadding(0,12,0,22);
            binding.containerSenses.addView(heading,0);
            var image=new android.widget.ImageView(this);
            image.setAdjustViewBounds(true);
            image.setMaxHeight(com.myapp.myapplication.core.theme.ThemeManager.dp(this,180));
            image.setContentDescription(focus.focus());
            binding.containerSenses.addView(image,1,new LinearLayout.LayoutParams(-1,-2));
            LearnArt.bind(image,focus);
            var app=(com.myapp.myapplication.WordFlowApp)getApplication();
            var db=app.getDatabase();
            var pool=app.getAppExecutors();
            pool.diskIO().execute(()->{
                int errors=db.studyEventDao().learnErrors(packId+"|"+wordId+"|");
                var records=com.myapp.myapplication.data.repository.LearnStore.senseHistory(db,packId,wordId);
                StringBuilder evidence=new StringBuilder();
                if(errors>0) evidence.append("  ·  曾需帮助 ").append(errors).append(" 次");
                for(var entry:records.entrySet()){
                    var record=entry.getValue();
                    evidence.append("\n").append(entry.getKey()).append("    独立答对 ").append(record.right)
                            .append("  ·  需帮助 ").append(record.errors);
                }
                pool.mainThread().execute(()->heading.append(evidence.toString()));
            });
            java.util.List<String> family=java.util.Arrays.asList("transport","import","export","portable");
            if(family.contains(currentWordText)){
                for(String relative:family) if(!relative.equals(currentWordText)){
                    var link=new TextView(this);
                    link.setText("port 词族    "+relative+"   ›");
                    link.setTextColor(themeColor(R.attr.wfAccent));
                    link.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    link.setMinHeight(com.myapp.myapplication.core.theme.ThemeManager.dp(this,48));
                    link.setOnClickListener(view->pool.diskIO().execute(()->{
                        Long id=db.wordDao().findWordIdByText(relative);
                        if(id!=null) pool.mainThread().execute(()->{
                            if(!isFinishing()&&!isDestroyed()) startActivity(newIntent(this,id,packId));
                        });
                    }));
                    binding.containerSenses.addView(link);
                }
            }
        }
        if("ECDICT".equals(detail.word.source)){
            TextView credit=new TextView(this);
            credit.setText("释义与参考音标来自 ECDICT · MIT 授权");
            credit.setTextSize(13);
            credit.setTextColor(themeColor(R.attr.wfTextSecondary));
            binding.containerSenses.addView(credit);
            binding.btnUsAudio.setText("美音");
            binding.btnUkAudio.setText("英音");
            if(!TextUtils.isEmpty(detail.word.usPhonetic))
                binding.tvCefr.setText(detail.word.usPhonetic);
        }
        android.widget.Button stats=new android.widget.Button(this);
        stats.setText("查看记忆曲线与真题考频");
        stats.setOnClickListener(v->startActivity(new Intent(this,InsightActivity.class).putExtra("pack",packId).putExtra("word",currentWordText)));
        binding.containerSenses.addView(stats);

        android.widget.Button noteBtn = new android.widget.Button(this);
        noteBtn.setOnClickListener(v -> showNoteDialog());
        binding.containerSenses.addView(noteBtn);
        noteButton = noteBtn;
        refreshNoteButton();

        loadSavedSentences(() -> renderExamples(detail.examples));
        renderCoachPanel();
    }

    /**
     * Five-dimension mastery panel: the level ladder, the four skill bars, and what is still
     * missing for the next level. The panel is built even before the network answers, so the
     * word page never looks like it has nothing to say about how well this word is known.
     */
    private void renderCoachPanel() {
        if (binding == null || TextUtils.isEmpty(currentWordText)) {
            return;
        }
        if (coachCard != null) {
            binding.containerSenses.removeView(coachCard);
        }
        coachCard = new LinearLayout(this);
        coachCard.setOrientation(LinearLayout.VERTICAL);
        coachCard.setBackgroundResource(R.drawable.bg_glass_card);
        int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        coachCard.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
        coachCard.setLayoutParams(lp);

        TextView title = new TextView(this);
        title.setText("掌握度 · 五维能力");
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(themeColor(R.attr.wfTextPrimary));
        coachCard.addView(title);

        coachLadder = new LinearLayout(this);
        coachLadder.setOrientation(LinearLayout.HORIZONTAL);
        coachLadder.setPadding(0, dp(8), 0, dp(6));
        coachCard.addView(coachLadder);

        coachDimensions = new LinearLayout(this);
        coachDimensions.setOrientation(LinearLayout.VERTICAL);
        coachCard.addView(coachDimensions);

        coachNote = new TextView(this);
        coachNote.setTextSize(11f);
        coachNote.setTextColor(themeColor(R.attr.wfAccent));
        coachNote.setPadding(0, dp(6), 0, 0);
        coachNote.setVisibility(View.GONE);
        coachCard.addView(coachNote);

        coachNext = new TextView(this);
        coachNext.setTextSize(12f);
        coachNext.setTextColor(themeColor(R.attr.wfTextSecondary));
        coachNext.setPadding(0, dp(8), 0, 0);
        coachNext.setText("正在读取掌握度…");
        coachCard.addView(coachNext);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);
        actions.addView(coachAction("为什么记不住", v -> showDiagnosis()));
        actions.addView(coachAction("进场景用一用", v -> startActivity(
                com.myapp.myapplication.ui.coach.CoachChallengeActivity.intentFor(this,
                        currentWordText))));
        coachCard.addView(actions);

        binding.containerSenses.addView(coachCard, 0);
        coachRepository.loadMastery(wordId, currentWordText, (mastery, error) -> {
            if (isFinishing() || isDestroyed() || coachCard == null) {
                return;
            }
            if (mastery == null) {
                coachNext.setText(error == null ? "掌握度暂时不可用" : error);
                return;
            }
            renderMastery(mastery);
        });
    }

    private void renderMastery(com.myapp.myapplication.data.remote.dto.CoachDtos.Mastery mastery) {
        coachLadder.removeAllViews();
        if (mastery.levels != null) {
            for (var level : mastery.levels) {
                TextView chip = new TextView(this);
                chip.setText((level.opened ? "● " : "○ ") + level.name);
                chip.setTextSize(11f);
                chip.setTextColor(level.opened ? themeColor(R.attr.wfAccent)
                        : themeColor(R.attr.wfTextHint));
                chip.setPadding(0, 0, dp(10), 0);
                coachLadder.addView(chip);
            }
        }
        coachDimensions.removeAllViews();
        if (mastery.dimensions != null) {
            for (var dimension : mastery.dimensions) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, 0);

                TextView label = new TextView(this);
                label.setText(dimension.label);
                label.setTextSize(11f);
                label.setTextColor(themeColor(R.attr.wfTextSecondary));
                label.setWidth(dp(64));
                row.addView(label);

                android.widget.ProgressBar bar = new android.widget.ProgressBar(this,
                        null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress(dimension.samples == 0 ? 0 : dimension.pct);
                row.addView(bar, new LinearLayout.LayoutParams(0, dp(10), 1f));

                TextView value = new TextView(this);
                value.setText(dimension.samples == 0
                        ? "无记录" : dimension.pct + "% · " + dimension.samples + " 次");
                value.setTextSize(10f);
                value.setTextColor(themeColor(R.attr.wfTextHint));
                value.setPadding(dp(8), 0, 0, 0);
                row.addView(value);
                coachDimensions.addView(row);
            }
        }
        if (mastery.guard != null && mastery.guard.falseMastery) {
            coachNote.setVisibility(View.VISIBLE);
            coachNote.setText(mastery.guard.reason);
        } else {
            coachNote.setVisibility(View.GONE);
        }
        StringBuilder next = new StringBuilder();
        next.append("当前：").append(mastery.level == 0 ? "未开始" : mastery.levelName)
                .append("  ·  证据 ").append(mastery.evidenceTotal).append(" 条");
        if (mastery.next != null && mastery.next.requirements != null) {
            next.append("\n距离「").append(mastery.next.name).append("」");
            for (var requirement : mastery.next.requirements) {
                next.append("\n").append(requirement.met ? "✓ " : "○ ")
                        .append(requirement.label);
                if (!requirement.met && !TextUtils.isEmpty(requirement.detail)) {
                    next.append("（").append(requirement.detail).append("）");
                }
            }
        }
        coachNext.setText(next.toString());
    }

    private void showDiagnosis() {
        coachNext.setText("正在分析这个词为什么记不住…");
        coachRepository.loadDiagnosis(wordId, currentWordText, null, (diagnosis, error) -> {
            if (coachNext == null) {
                return;
            }
            if (diagnosis == null) {
                coachNext.setText(error == null ? "诊断暂时不可用" : error);
                return;
            }
            coachNext.setText("当前：" + (diagnosis.level == 0 ? "未开始" : diagnosis.levelName)
                    + "  ·  证据 " + diagnosis.evidenceTotal + " 条");
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            body.setPadding(pad, dp(8), pad, dp(4));
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.addView(body);

            if (diagnosis.findings != null) {
                for (var finding : diagnosis.findings) {
                    TextView headline = new TextView(this);
                    headline.setText(severityMark(finding.severity) + finding.headline);
                    headline.setTextSize(14f);
                    headline.setTypeface(null, android.graphics.Typeface.BOLD);
                    headline.setTextColor(themeColor(R.attr.wfTextPrimary));
                    headline.setPadding(0, dp(10), 0, 0);
                    body.addView(headline);

                    TextView because = new TextView(this);
                    because.setText(finding.because);
                    because.setTextSize(12f);
                    because.setTextColor(themeColor(R.attr.wfTextSecondary));
                    because.setPadding(0, dp(4), 0, 0);
                    body.addView(because);

                    if (finding.drill != null && finding.drill.steps != null) {
                        StringBuilder steps = new StringBuilder();
                        steps.append("怎么练（约 ").append(finding.drill.minutes).append(" 分钟）");
                        for (int index = 0; index < finding.drill.steps.size(); index++) {
                            steps.append("\n").append(index + 1).append(". ")
                                    .append(finding.drill.steps.get(index));
                        }
                        TextView drill = new TextView(this);
                        drill.setText(steps.toString());
                        drill.setTextSize(12f);
                        drill.setTextColor(themeColor(R.attr.wfAccent));
                        drill.setPadding(0, dp(6), 0, 0);
                        body.addView(drill);

                        // 诊断给出练法，就顺手给一个能立刻开始的入口；只写建议不给练习，
                        // 学习者只能看着「该怎么练」而没法练。
                        String mode = drillMode(finding.drill.id);
                        if (!TextUtils.isEmpty(mode)) {
                            TextView start = new TextView(this);
                            start.setText("▶ 开始「" + finding.drill.title + "」");
                            start.setTextSize(12f);
                            start.setTextColor(themeColor(R.attr.wfTextPrimary));
                            start.setPadding(0, dp(8), 0, 0);
                            start.setOnClickListener(view -> {
                                if (CoachDrillActivity.MODE_CHALLENGE.equals(mode)) {
                                    startActivity(CoachChallengeActivity.intentFor(
                                            this, currentWordText));
                                } else {
                                    startActivity(CoachDrillActivity.intentFor(
                                            this, wordId, currentWordText, "", packId, mode));
                                }
                            });
                            body.addView(start);
                        }
                    }
                }
            }
            if (diagnosis.findings == null || diagnosis.findings.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("这个词暂时没有明确薄弱点：证据还太少，先把五个维度各练一轮，"
                        + "系统才有东西可诊断。");
                empty.setTextSize(13f);
                empty.setTextColor(themeColor(R.attr.wfTextSecondary));
                body.addView(empty);
            }
            if (diagnosis.plan != null && !diagnosis.plan.isEmpty()) {
                TextView plan = new TextView(this);
                plan.setText("本轮优先：" + diagnosis.plan.get(0).drill);
                plan.setTextSize(12f);
                plan.setTextColor(themeColor(R.attr.wfTextHint));
                plan.setPadding(0, dp(12), 0, 0);
                body.addView(plan);
            }
            new AlertDialog.Builder(this)
                    .setTitle(currentWordText + " · 记忆诊断")
                    .setView(scroll)
                    .setPositiveButton("知道了", null)
                    .setNeutralButton("开始场景练习", (dialog, which) -> startActivity(
                            com.myapp.myapplication.ui.coach.CoachChallengeActivity
                                    .intentFor(this, currentWordText)))
                    .show();
        });
    }

    private static String drillMode(String drillId) {
        if (drillId == null) {
            return null;
        }
        switch (drillId) {
            case "spell-double":
            case "spell-shape":
            case "recall-no-hint":
                return CoachDrillActivity.MODE_SPELLING;
            case "listen-pair":
            case "listen-dictate":
                return CoachDrillActivity.MODE_LISTENING;
            case "read-context":
                return CoachDrillActivity.MODE_READING;
            case "usage-scene":
                return CoachDrillActivity.MODE_CHALLENGE;
            default:
                return null;
        }
    }

    private static String severityMark(String severity) {
        if ("high".equals(severity)) {
            return "【优先】 ";
        }
        if ("medium".equals(severity)) {
            return "【关注】 ";
        }
        if ("info".equals(severity)) {
            return "【说明】 ";
        }
        return "【可以改进】 ";
    }

    private TextView coachAction(String text, View.OnClickListener click) {
        TextView action = new TextView(this);
        action.setText(text);
        action.setTextSize(12f);
        action.setTextColor(themeColor(R.attr.wfAccent));
        action.setPadding(dp(10), dp(8), dp(10), dp(8));
        action.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        action.setLayoutParams(lp);
        return action;
    }

    private int dp(int value) {
        return com.myapp.myapplication.core.theme.ThemeManager.dp(this, value);
    }

    private void renderSenses(List<WordSenseEntity> senses) {
        binding.containerSenses.removeAllViews();
        if (senses == null) {
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(this);
        for (WordSenseEntity sense : senses) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_glass_card);
            int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
            card.setPadding(pad, pad, pad, pad);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
            card.setLayoutParams(lp);

            TextView tvTitle = new TextView(this);
            tvTitle.setText(sense.pos + "  " + sense.meaningZh);
            tvTitle.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvTitle.setTextSize(15f);
            card.addView(tvTitle);

            if (!TextUtils.isEmpty(sense.meaningEn)) {
                TextView tvEn = new TextView(this);
                tvEn.setText(sense.meaningEn);
                tvEn.setTextColor(themeColor(R.attr.wfTextSecondary));
                tvEn.setTextSize(13f);
                tvEn.setPadding(0, 6, 0, 0);
                card.addView(tvEn);
            }

            String extra = buildExtraMeta(sense);
            if (!extra.isEmpty()) {
                TextView tvExtra = new TextView(this);
                tvExtra.setText(extra);
                tvExtra.setTextColor(themeColor(R.attr.wfAccent));
                tvExtra.setTextSize(12f);
                tvExtra.setPadding(0, 8, 0, 0);
                card.addView(tvExtra);
            }

            if (!TextUtils.isEmpty(sense.collocationsJson)) {
                try {
                    var phrases = new org.json.JSONArray(sense.collocationsJson);
                    for (int i=0; i<phrases.length(); i++) {
                        String phrase = phrases.optString(i,"").trim();
                        if (phrase.isEmpty()) continue;
                        TextView entry = new TextView(this);
                        var lesson=com.myapp.myapplication.core.learn.LearnContent.find(library,phrase);
                        entry.setText(phrase + "  ›" + (lesson==null?"":"  "+lesson.meaning+"\n"+lesson.first+"\n"+lesson.firstZh+"\n"+lesson.tip));
                        entry.setPadding(0,16,0,16);
                        entry.setTextColor(themeColor(R.attr.wfAccent));
                        entry.setTextSize(15);
                        entry.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
                        entry.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        entry.setOnClickListener(v -> startActivity(
                                com.myapp.myapplication.ui.ai.MemoryActivity.open(this,phrase,packId)));
                        card.addView(entry);
                    }
                } catch (org.json.JSONException ignored) {
                    TextView raw = new TextView(this);
                    raw.setText("搭配：" + cleanJsonArray(sense.collocationsJson));
                    raw.setTextColor(themeColor(R.attr.wfTextSecondary));
                    card.addView(raw);
                }
            }
            binding.containerSenses.addView(card);
        }
    }

    private String buildExtraMeta(WordSenseEntity sense) {
        List<String> parts = new ArrayList<>();

        String syn = cleanJsonArray(sense.synonymsJson);
        if (!syn.isEmpty()) parts.add("近义：" + syn);
        String ant = cleanJsonArray(sense.antonymsJson);
        if (!ant.isEmpty()) parts.add("反义：" + ant);
        return TextUtils.join("  |  ", parts);
    }

    private String cleanJsonArray(String json) {
        if (TextUtils.isEmpty(json) || "[]".equals(json)) {
            return "";
        }
        return json.replace("[", "").replace("]", "").replace("\"", "").replace(",", " · ");
    }

    private void renderExamples(List<WordExampleEntity> examples) {
        binding.containerExamples.removeAllViews();
        if (examples == null) {
            return;
        }
        for (WordExampleEntity ex : examples) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_glass_card);
            int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
            card.setPadding(pad, pad, pad, pad);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
            card.setLayoutParams(lp);

            TextView tvEn = new TextView(this);
            tvEn.setText(ex.sentenceEn);
            tvEn.setTextColor(themeColor(R.attr.wfTextPrimary));
            tvEn.setTextSize(14f);
            card.addView(tvEn);

            TextView tvZh = new TextView(this);
            tvZh.setText(ex.sentenceZh);
            tvZh.setTextColor(themeColor(R.attr.wfTextSecondary));
            tvZh.setTextSize(13f);
            tvZh.setPadding(0, 6, 0, 0);
            card.addView(tvZh);

            TextView saveBtn = new TextView(this);
            saveBtn.setText(savedSentenceByEn.containsKey(ex.sentenceEn)
                    ? "✓ 已收藏到句库" : "☆ 收藏到句库");
            saveBtn.setTextColor(themeColor(R.attr.wfAccent));
            saveBtn.setTextSize(12f);
            saveBtn.setPadding(0, dp(10), 0, 0);
            saveBtn.setOnClickListener(v -> toggleSentence(ex, saveBtn));
            card.addView(saveBtn);

            card.setOnClickListener(v -> ttsHelper.speakUs(ex.sentenceEn));
            binding.containerExamples.addView(card);
        }
    }

    private void loadSavedSentences(Runnable after) {
        var app = (com.myapp.myapplication.WordFlowApp) getApplication();
        var db = app.getDatabase();
        var pool = app.getAppExecutors();
        pool.diskIO().execute(() -> {
            List<SavedSentenceEntity> saved = db.savedSentenceDao().listForWord(wordId, packId);
            pool.mainThread().execute(() -> {
                savedSentenceByEn.clear();
                for (SavedSentenceEntity e : saved) {
                    savedSentenceByEn.put(e.sentenceEn, e.id);
                }
                if (after != null) {
                    after.run();
                }
            });
        });
    }

    private void toggleSentence(WordExampleEntity ex, TextView btn) {
        var app = (com.myapp.myapplication.WordFlowApp) getApplication();
        var db = app.getDatabase();
        var pool = app.getAppExecutors();
        if (savedSentenceByEn.containsKey(ex.sentenceEn)) {
            String id = savedSentenceByEn.remove(ex.sentenceEn);
            pool.diskIO().execute(() -> {
                com.myapp.myapplication.worker.PersonalContentSync.queueSentenceDelete(db, id);
                db.savedSentenceDao().deleteById(id);
            });
            btn.setText("☆ 收藏到句库");
        } else {
            SavedSentenceEntity entity = new SavedSentenceEntity(
                    java.util.UUID.randomUUID().toString(), wordId, packId, currentWordText,
                    ex.sentenceEn, ex.sentenceZh, System.currentTimeMillis(), 0);
            savedSentenceByEn.put(ex.sentenceEn, entity.id);
            pool.diskIO().execute(() -> db.savedSentenceDao().upsert(entity));
            btn.setText("✓ 已收藏到句库");
        }
    }

    private void refreshNoteButton() {
        if (noteButton == null) {
            return;
        }
        noteButton.setText(currentNote != null ? "✎ 编辑笔记（已记）" : "✎ 记笔记");
    }

    private void showNoteDialog() {
        EditText input = new EditText(this);
        input.setMinLines(3);
        input.setHint("记下搭配、易混点或自己的记忆联想…");
        if (currentNote != null) {
            input.setText(currentNote.content);
        }
        new AlertDialog.Builder(this)
                .setTitle(currentWordText + " · 笔记")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    String content = input.getText().toString().trim();
                    var app = (com.myapp.myapplication.WordFlowApp) getApplication();
                    var db = app.getDatabase();
                    var pool = app.getAppExecutors();
                    if (content.isEmpty()) {
                        if (currentNote != null) {
                            String id = currentNote.id;
                            pool.diskIO().execute(() -> {
                                com.myapp.myapplication.worker.PersonalContentSync.queueNoteDelete(db, id);
                                db.wordNoteDao().deleteById(id);
                            });
                        }
                        Toast.makeText(this, "笔记已清空", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String id = currentNote != null ? currentNote.id
                            : java.util.UUID.randomUUID().toString();
                    WordNoteEntity note = new WordNoteEntity(id, wordId, packId, currentWordText,
                            content, System.currentTimeMillis(), 0);
                    pool.diskIO().execute(() -> db.wordNoteDao().upsert(note));
                    Toast.makeText(this, "笔记已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCollectionDialog() {
        String[] names = new String[allCollections.size()];
        boolean[] checked = new boolean[allCollections.size()];
        for (int i = 0; i < allCollections.size(); i++) {
            WordCollectionEntity c = allCollections.get(i);
            names[i] = c.name;
            checked[i] = assignedCollectionIds.contains(c.id);
        }

        new AlertDialog.Builder(this)
                .setTitle("选择词汇分类")
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> {
                    WordCollectionEntity c = allCollections.get(which);
                    viewModel.toggleCollection(c.id, wordId, isChecked);
                })
                .setNeutralButton("新建分类", (dialog, which) -> showCreateCollectionDialog())
                .setPositiveButton("完成", null)
                .show();
    }

    private void showCreateCollectionDialog() {
        EditText input = new EditText(this);
        input.setHint("输入新分类名称（如：真题核心动词）");
        new AlertDialog.Builder(this)
                .setTitle("新建自定义分类")
                .setView(input)
                .setPositiveButton("创建", (dialog, which) ->
                        viewModel.createCollection(input.getText().toString())
                )
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

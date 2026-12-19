package com.myapp.myapplication.ui.ai;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.audio.SpeechRecognizerGateway;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.databinding.ActivityAiSpeakingCoachBinding;
import com.myapp.myapplication.worker.ScenePracticeSync;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Multi-turn AI speaking coach (Java + XML).
 *
 * Flow:
 * 1. Pick scenario (点咖啡 / 问路 / 面试) and CEFR level -> opening sentence (Chinese collapsed).
 * 2. RECORDING -> RECOGNIZING -> CONFIRMING (edit / re-record / cancel; never auto-sent).
 * 3. SCORING -> show score + Chinese feedback FIRST (AI reply stays hidden and silent).
 * 4. Tap「继续对话」-> reveal and speak AI's next English reply (play / stop / replay / zh toggle).
 * 5. TTS and mic recording are mutually exclusive; stale responses are guarded by sessionEpoch.
 */
public class AISpeakingCoachActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "wordflow_speaking_coach";
    private static final String KEY_LAST_CONV_PREFIX = "last_conv_id:";

    private enum TurnState {
        PICKING,
        IDLE,
        RECORDING,
        RECOGNIZING,
        CONFIRMING,
        SCORING,
        FEEDBACK_GATE,
        SCORING_ERROR
    }

    private static final String[] SCENARIOS = {"点咖啡", "问路", "面试"};
    private static final String[] ROLES = {"Barista", "Local Resident", "Interviewer"};
    private static final String[] ROLES_ZH = {"咖啡店店员（Barista）", "热心路人（Local Resident）", "面试官（Interviewer）"};
    private static final String[] LEVELS = {"A2", "B1", "B2"};

    private ActivityAiSpeakingCoachBinding binding;
    private AIRepository aiRepository;
    private SpeechRecognizerGateway speechGateway;
    private TtsHelper ttsHelper;
    private SharedPreferences prefs;
    private AccountStore accountStore;

    private String accountEpoch = "";
    private String conversationId = "";
    private String pendingRequestId = "";
    private String pendingUserText = "";
    private boolean pendingIsVoice = false;
    private boolean pendingSkip = false;
    private boolean historyLoaded;
    private AiDtos.SpeakingCoachTurnResponse pendingTurnResponse;

    private TurnState state = TurnState.PICKING;
    private int sessionEpoch = 0;

    private final ActivityResultLauncher<String> micPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (TextUtils.isEmpty(conversationId) || (state != TurnState.IDLE && state != TurnState.CONFIRMING)) return;
                if (granted) {
                    beginVoiceRecording();
                } else {
                    setState(TurnState.IDLE, "未开启麦克风权限，可点击「改用文字」继续练习。");
                    Toast.makeText(this, "可在系统设置中开启麦克风权限", Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiSpeakingCoachBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootSpeakingCoach, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        WordFlowApp app = (WordFlowApp) getApplication();
        aiRepository = app.getAiRepository();
        speechGateway = new SpeechRecognizerGateway();
        ttsHelper = new TtsHelper(this);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        accountStore = AccountStore.get(this);
        accountEpoch = safeAccountEpoch(app);

        setupScenarioPickers();
        setupButtons();
        checkResumableSession();
    }

    private String safeAccountEpoch(WordFlowApp app) {
        try {
            String ep = ScenePracticeSync.activeEpoch(this, app.getDatabase());
            return ep == null ? "" : ep;
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private boolean sameAccount() {
        return !accountEpoch.isEmpty() && accountEpoch.equals(
                safeAccountEpoch((WordFlowApp) getApplication()));
    }

    private SpeakingTurnRecovery.Draft readDraft(String id) {
        String raw = accountStore.readSpeakingDraft(accountEpoch);
        if (raw.isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(raw);
            var draft = new SpeakingTurnRecovery.Draft(json.getString("conversation"),
                    json.getString("request"), json.getString("text"),
                    json.getBoolean("voice"), json.getBoolean("skip"));
            return draft.validFor(id) ? draft : null;
        } catch (JSONException ignored) {
            return null;
        }
    }

    private boolean writeDraft(SpeakingTurnRecovery.Draft draft) {
        try {
            JSONObject json = new JSONObject()
                    .put("conversation", draft.conversationId).put("request", draft.requestId)
                    .put("text", draft.text).put("voice", draft.voice).put("skip", draft.skip);
            return accountStore.saveSpeakingDraft(accountEpoch, json.toString());
        } catch (JSONException ignored) {
            return false;
        }
    }

    private String lastConvKey() {
        return KEY_LAST_CONV_PREFIX + accountEpoch;
    }

    private String gateKey(String id) {
        return KEY_LAST_CONV_PREFIX + "unrevealed_" + accountEpoch + "_" + id;
    }

    private void setupScenarioPickers() {
        binding.spScenario.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SCENARIOS));
        binding.spLevel.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LEVELS));
        binding.spLevel.setSelection(1); // B1 default

        binding.spScenario.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < ROLES_ZH.length) {
                    binding.tvRolePreview.setText("AI 角色：" + ROLES_ZH[position]);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void setupButtons() {
        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnNewSession.setOnClickListener(v -> resetToPicker());
        binding.btnStartSession.setOnClickListener(v -> {
            String lastId = prefs.getString(lastConvKey(), "");
            if (readDraft(lastId) == null) {
                startNewSession();
            } else {
                new AlertDialog.Builder(this)
                        .setMessage("开始新会话会放弃上一轮保留的草稿。服务器已保存的历史不会被删除。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("开始新会话", (dialog, which) -> startNewSession())
                        .show();
            }
        });
        binding.btnResumeLast.setOnClickListener(v -> resumeLastSession());

        binding.btnMic.setOnClickListener(v -> onMicButtonClick());
        binding.btnUseText.setOnClickListener(v -> openManualTextConfirm());

        binding.btnConfirmSend.setOnClickListener(v -> confirmAndSendTurn(false));
        binding.btnRerecord.setOnClickListener(v -> {
            binding.etTranscriptConfirm.setText("");
            onMicButtonClick();
        });
        binding.btnCancelTranscript.setOnClickListener(v -> {
            pendingRequestId = "";
            pendingUserText = "";
            setState(TurnState.IDLE, "已取消本次输入，随时可以重新开始说话。");
        });

        binding.btnContinueConversation.setOnClickListener(v -> revealPendingAiReply());
        binding.btnRetryScoring.setOnClickListener(v -> {
            if (historyLoaded) submitTurn(pendingSkip);
            else resumeLastSession();
        });
        binding.btnDiscardTurn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("本机将不再保留此句。服务器已保存的轮次不会被删除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("放弃草稿", (dialog, which) -> discardDraft())
                .show());
        binding.btnSkipFeedback.setOnClickListener(v -> submitTurn(true));
    }

    private void discardDraft() {
        if (!sameAccount()) return;
        accountStore.clearSpeakingDraft(accountEpoch);
        resetToPicker();
        // Keep the old gate until the server confirms whether the sentence was committed.
        // This prevents a lost response from revealing a scored reply before Continue.
        resumeLastSession();
    }

    private void showSavedDraft(String message) {
        binding.tvScoringErrorDetail.setText(message);
        binding.tvSavedTurnText.setText("本轮英文：" + pendingUserText);
        binding.btnRetryScoring.setText(!historyLoaded ? "重新连接" : pendingSkip ? "重试接话" : "重试评分");
        binding.btnSkipFeedback.setVisibility(!historyLoaded || pendingSkip ? View.GONE : View.VISIBLE);
        setState(TurnState.SCORING_ERROR, "这轮暂未完成");
        scrollToBottom();
    }

    private void checkResumableSession() {
        String savedId = prefs.getString(lastConvKey(), "");
        if (!TextUtils.isEmpty(savedId)) {
            binding.btnResumeLast.setVisibility(View.VISIBLE);
        } else {
            binding.btnResumeLast.setVisibility(View.GONE);
        }
    }

    private void resetToPicker() {
        sessionEpoch++;
        stopAudioAndMic();
        conversationId = "";
        pendingRequestId = "";
        pendingUserText = "";
        pendingTurnResponse = null;
        pendingSkip = false;
        historyLoaded = false;
        binding.containerMessages.removeAllViews();
        binding.btnStartSession.setEnabled(true);
        binding.btnResumeLast.setEnabled(true);
        binding.tvTtsHint.setVisibility(View.GONE);
        binding.tvSessionMeta.setText("选一个场景，说一句就能开始");
        checkResumableSession();
        setState(TurnState.PICKING, "");
    }

    private void startNewSession() {
        if (!sameAccount()) {
            Toast.makeText(this, "请先登录，再开始口语陪练。", Toast.LENGTH_LONG).show();
            return;
        }
        stopAudioAndMic();
        int idx = Math.max(0, Math.min(binding.spScenario.getSelectedItemPosition(), SCENARIOS.length - 1));
        String scenario = SCENARIOS[idx];
        String role = ROLES[idx];
        String level = LEVELS[Math.max(0, Math.min(binding.spLevel.getSelectedItemPosition(), LEVELS.length - 1))];

        final int epoch = ++sessionEpoch;
        binding.btnStartSession.setEnabled(false);
        binding.btnResumeLast.setEnabled(false);
        binding.tvSessionMeta.setText("正在创建场景会话…");

        aiRepository.startDialogue(scenario, role, level, Collections.emptyList()).observe(this, res -> {
            if (epoch != sessionEpoch || !sameAccount() || res == null || res.status == Resource.Status.LOADING) return;
            binding.btnStartSession.setEnabled(true);
            binding.btnResumeLast.setEnabled(true);
            if (res.status == Resource.Status.SUCCESS && res.data != null && !TextUtils.isEmpty(res.data.conversationId)) {
                accountStore.clearSpeakingDraft(accountEpoch);
                String previousId = prefs.getString(lastConvKey(), "");
                conversationId = res.data.conversationId;
                historyLoaded = true;
                prefs.edit().remove(gateKey(previousId)).putString(lastConvKey(), conversationId).apply();
                binding.containerMessages.removeAllViews();
                binding.tvSessionMeta.setText(scenario + " · " + role + " · " + level);
                appendAiMessageCard(res.data.openingMessage, res.data.openingZh, true);
                setState(TurnState.IDLE, "准备好后点击「开始说话」，或「改用文字」");
                speakWithFeedback(res.data.openingMessage);
                scrollToBottom();
            } else {
                String msg = res.message != null ? res.message : "创建会话失败，请检查网络或后端地址。";
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                binding.tvSessionMeta.setText("创建失败，请重试");
            }
        });
    }

    private void resumeLastSession() {
        String savedId = prefs.getString(lastConvKey(), "");
        if (!sameAccount() || TextUtils.isEmpty(savedId)) {
            Toast.makeText(this, "没有可恢复的会话", Toast.LENGTH_SHORT).show();
            return;
        }
        stopAudioAndMic();
        final int epoch = ++sessionEpoch;
        binding.btnResumeLast.setEnabled(false);
        binding.btnStartSession.setEnabled(false);
        binding.btnRetryScoring.setEnabled(false);
        binding.btnDiscardTurn.setEnabled(false);
        binding.tvSessionMeta.setText("正在恢复上次会话…");

        aiRepository.loadDialogue(savedId).observe(this, res -> {
            if (epoch != sessionEpoch || !sameAccount() || res == null || res.status == Resource.Status.LOADING) return;
            binding.btnResumeLast.setEnabled(true);
            binding.btnStartSession.setEnabled(true);
            binding.btnRetryScoring.setEnabled(true);
            binding.btnDiscardTurn.setEnabled(true);
            if (res.status == Resource.Status.SUCCESS && res.data != null && res.data.messages != null) {
                conversationId = savedId;
                historyLoaded = true;
                binding.containerMessages.removeAllViews();
                String meta = (res.data.scenario != null ? res.data.scenario : "口语陪练")
                        + " · " + (res.data.role != null ? res.data.role : "AI")
                        + " · " + (res.data.cefrLevel != null ? res.data.cefrLevel : "B1");
                binding.tvSessionMeta.setText(meta);

                List<AiDtos.DialogueHistoryMessage> msgs = res.data.messages;
                String heldId = prefs.getString(gateKey(savedId), "");
                AiDtos.DialogueHistoryMessage last = msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
                boolean lastIsAi = last != null && "AI".equalsIgnoreCase(last.sender);
                SpeakingTurnRecovery.Draft draft = readDraft(savedId);
                boolean draftCommitted = false;
                if (draft != null) {
                    for (AiDtos.DialogueHistoryMessage m : msgs) {
                        if ("AI".equalsIgnoreCase(m.sender) && draft.requestId.equals(m.requestId)) {
                            draftCommitted = true;
                            break;
                        }
                    }
                }
                var recovery = SpeakingTurnRecovery.resolve(savedId, heldId,
                        lastIsAi ? last.requestId : null, lastIsAi && last.score != null,
                        draftCommitted, draft);
                boolean holdLast = recovery == SpeakingTurnRecovery.Next.FEEDBACK_FIRST;
                if (draftCommitted) accountStore.clearSpeakingDraft(accountEpoch);
                for (AiDtos.DialogueHistoryMessage m : msgs) {
                    if ("USER".equalsIgnoreCase(m.sender)) {
                        appendUserMessageCard(m.content);
                    } else {
                        if (holdLast && m == last) continue;
                        if (m.score != null) {
                            appendScoreSummaryCard(m.score, m.highlightedFragment, m.issuesZh, m.naturalRewrite);
                        } else if (m.feedbackSkipped) {
                            appendSkippedNoticeCard();
                        }
                        appendAiMessageCard(m.content, m.replyZh, m.isOpening);
                    }
                }
                if (holdLast) {
                    pendingTurnResponse = new AiDtos.SpeakingCoachTurnResponse();
                    pendingTurnResponse.requestId = heldId;
                    pendingTurnResponse.conversationId = savedId;
                    pendingTurnResponse.score = last.score;
                    pendingTurnResponse.highlightedFragment = last.highlightedFragment;
                    pendingTurnResponse.issuesZh = last.issuesZh;
                    pendingTurnResponse.naturalRewrite = last.naturalRewrite;
                    pendingTurnResponse.summaryZh = last.summaryZh;
                    pendingTurnResponse.reply = last.content;
                    pendingTurnResponse.replyZh = last.replyZh;
                    pendingTurnResponse.pronunciationNote = last.pronunciationNote;
                    pendingRequestId = heldId;
                    renderPendingFeedbackGate(pendingTurnResponse);
                    setState(TurnState.FEEDBACK_GATE, "已恢复本轮反馈，点「继续对话」再听 AI 接话。");
                } else if (recovery == SpeakingTurnRecovery.Next.RETRY_DRAFT) {
                    pendingRequestId = draft.requestId;
                    pendingUserText = draft.text;
                    pendingIsVoice = draft.voice;
                    pendingSkip = draft.skip;
                    showSavedDraft("已恢复上次的英文句子。重试会沿用原来的请求，不会重新计一轮。");
                } else {
                    prefs.edit().remove(gateKey(savedId)).apply();
                    setState(TurnState.IDLE, "已恢复历史对话，可以继续下一轮。");
                }
                scrollToBottom();
            } else {
                String msg = res.message != null ? res.message : "会话无法恢复，可能已过期或属于其他账号。";
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                SpeakingTurnRecovery.Draft draft = readDraft(savedId);
                if (draft != null) {
                    conversationId = savedId;
                    historyLoaded = false;
                    pendingRequestId = draft.requestId;
                    pendingUserText = draft.text;
                    pendingIsVoice = draft.voice;
                    pendingSkip = draft.skip;
                    binding.tvSessionMeta.setText("无法同步上次会话");
                    showSavedDraft("原句仍保存在本机。重新连接后再核对服务器记录。");
                } else {
                    binding.tvSessionMeta.setText("恢复失败，可重试或开始新会话");
                }
            }
        });
    }

    private void onMicButtonClick() {
        if (state == TurnState.RECORDING) {
            setState(TurnState.RECOGNIZING, "正在识别…");
            speechGateway.stop();
            return;
        }
        if (state == TurnState.SCORING || state == TurnState.FEEDBACK_GATE) {
            return;
        }
        // Mutual exclusion: never record while TTS is speaking.
        ttsHelper.stop();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        beginVoiceRecording();
    }

    private boolean isCaptureActive() {
        return state == TurnState.RECORDING || state == TurnState.RECOGNIZING;
    }

    private void beginVoiceRecording() {
        if (!SpeechRecognizerGateway.isAvailable(this)) {
            setState(TurnState.IDLE, "当前设备不支持系统语音识别，请点击「改用文字」。");
            return;
        }
        // Guarantee TTS is stopped before microphone opens.
        ttsHelper.stop();
        final int epoch = sessionEpoch;
        setState(TurnState.RECORDING, "正在录音…说完后点「停止录音」");
        boolean started = speechGateway.start(this, new SpeechRecognizerGateway.Listener() {
            @Override
            public void onReadyForSpeech() {
                if (epoch != sessionEpoch || !isCaptureActive()) return;
                binding.tvStateLabel.setText("正在录音…请说英文");
            }

            @Override
            public void onPartial(String text) {
                if (epoch != sessionEpoch || !isCaptureActive() || TextUtils.isEmpty(text)) return;
                binding.tvStateLabel.setText("识别中：" + text);
            }

            @Override
            public void onEndOfSpeech() {
                if (epoch != sessionEpoch || !isCaptureActive()) return;
                if (state == TurnState.RECORDING) {
                    setState(TurnState.RECOGNIZING, "正在识别…");
                }
            }

            @Override
            public void onFinal(String text) {
                if (epoch != sessionEpoch || !isCaptureActive()) return;
                String trimmed = text == null ? "" : text.trim();
                if (trimmed.isEmpty()) {
                    setState(TurnState.IDLE, "没有听清楚内容，请重录或改用文字。");
                    return;
                }
                pendingIsVoice = true;
                pendingRequestId = UUID.randomUUID().toString();
                binding.etTranscriptConfirm.setText(trimmed);
                binding.etTranscriptConfirm.setSelection(trimmed.length());
                setState(TurnState.CONFIRMING, "确认转写后点击发送");
                scrollToBottom();
            }

            @Override
            public void onError(int code, String message) {
                if (epoch != sessionEpoch || !isCaptureActive()) return;
                String desc = !TextUtils.isEmpty(message) ? message : SpeechRecognizerGateway.describeError(code);
                setState(TurnState.IDLE, desc + "（可重录或改用文字）");
            }
        });
        if (!started) {
            setState(TurnState.IDLE, "无法启动录音识别，请改用文字。");
        }
    }

    private void openManualTextConfirm() {
        stopAudioAndMic();
        pendingIsVoice = false;
        pendingRequestId = UUID.randomUUID().toString();
        binding.etTranscriptConfirm.setText("");
        setState(TurnState.CONFIRMING, "输入英文句子后确认发送");
        scrollToBottom();
    }

    private void confirmAndSendTurn(boolean skipFeedback) {
        String text = binding.etTranscriptConfirm.getText() == null
                ? "" : binding.etTranscriptConfirm.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            Toast.makeText(this, "内容为空，请先说话或输入英文。", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(conversationId)) {
            Toast.makeText(this, "请先开始一个场景会话。", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingUserText = text;
        if (TextUtils.isEmpty(pendingRequestId)) {
            pendingRequestId = UUID.randomUUID().toString();
        }
        submitTurn(skipFeedback);
    }

    private void submitTurn(boolean skipFeedback) {
        if (!sameAccount() || !historyLoaded || TextUtils.isEmpty(conversationId) || TextUtils.isEmpty(pendingUserText)) return;
        stopAudioAndMic();
        final int epoch = sessionEpoch;
        final String reqId = pendingRequestId;
        final String submittedConversation = conversationId;
        pendingSkip = skipFeedback;
        var draft = new SpeakingTurnRecovery.Draft(
                submittedConversation, reqId, pendingUserText, pendingIsVoice, skipFeedback);
        // A request is not dispatched until both the encrypted text and unrevealed marker are durable.
        // No recording is kept, and the encrypted draft is in the already-excluded account preferences.
        if (!draft.validFor(submittedConversation) || !writeDraft(draft)
                || !prefs.edit().putString(gateKey(submittedConversation), reqId).commit()) {
            showSavedDraft("无法保存此句，未发送。请保留当前页面并重试。");
            return;
        }
        setState(TurnState.SCORING, skipFeedback ? "正在请求 AI 接话…" : "正在评分…");

        aiRepository.sendSpeakingCoachTurn(conversationId, reqId, pendingUserText, pendingIsVoice, skipFeedback)
                .observe(this, res -> {
                    if (epoch != sessionEpoch || !sameAccount() || !submittedConversation.equals(conversationId)
                            || !reqId.equals(pendingRequestId) || res == null
                            || res.status == Resource.Status.LOADING) {
                        return;
                    }
                    if (res.status == Resource.Status.SUCCESS && res.data != null) {
                        accountStore.clearSpeakingDraft(accountEpoch);
                        pendingTurnResponse = res.data;
                        appendUserMessageCard(draft.text);
                        if (res.data.feedbackSkipped || res.data.score == null) {
                            appendSkippedNoticeCard();
                            revealPendingAiReply();
                        } else {
                            renderPendingFeedbackGate(res.data);
                            setState(TurnState.FEEDBACK_GATE, "看完反馈后点击「继续对话」听 AI 接话");
                        }
                        scrollToBottom();
                    } else {
                        // Never fabricate fake scores on error!
                        String err = res.message != null ? res.message : "网络连接异常或 AI 服务未配置。";
                        showSavedDraft(err);
                    }
                });
    }

    private void renderPendingFeedbackGate(AiDtos.SpeakingCoachTurnResponse turn) {
        AiDtos.SpeakingCoachScore s = turn.score;
        binding.tvFeedbackScore.setText("本轮参考分：" + s.total + " / 100");
        binding.tvFeedbackSubScores.setText("切题 " + s.relevance + "/35 · 语法 " + s.grammar
                + "/25 · 用词 " + s.vocabulary + "/25 · 清晰 " + s.clarity + "/15");

        if (!TextUtils.isEmpty(turn.highlightedFragment)) {
            binding.tvFeedbackFragment.setVisibility(View.VISIBLE);
            binding.tvFeedbackFragment.setText("可优化片段：「" + turn.highlightedFragment + "」");
        } else {
            binding.tvFeedbackFragment.setVisibility(View.GONE);
        }

        StringBuilder issuesBuilder = new StringBuilder();
        if (turn.issuesZh != null && !turn.issuesZh.isEmpty()) {
            for (int i = 0; i < turn.issuesZh.size(); i++) {
                if (i > 0) issuesBuilder.append("\n");
                issuesBuilder.append(i + 1).append(". ").append(turn.issuesZh.get(i));
            }
        } else if (!TextUtils.isEmpty(turn.summaryZh)) {
            issuesBuilder.append(turn.summaryZh);
        } else {
            issuesBuilder.append("这句表达清晰自然，没有发现需要优先修改的问题。");
        }
        binding.tvFeedbackIssues.setText(issuesBuilder.toString());

        if (!TextUtils.isEmpty(turn.naturalRewrite)) {
            binding.tvFeedbackRewrite.setVisibility(View.VISIBLE);
            binding.tvFeedbackRewrite.setText("更自然的说法：" + turn.naturalRewrite);
        } else {
            binding.tvFeedbackRewrite.setVisibility(View.GONE);
        }

        if (!TextUtils.isEmpty(turn.pronunciationNote)) {
            binding.tvFeedbackNote.setText(turn.pronunciationNote);
        }
    }

    private void revealPendingAiReply() {
        if (!sameAccount() || pendingTurnResponse == null) return;
        AiDtos.SpeakingCoachTurnResponse turn = pendingTurnResponse;
        if (!turn.feedbackSkipped && turn.score != null) {
            appendScoreSummaryCard(turn.score, turn.highlightedFragment, turn.issuesZh, turn.naturalRewrite);
        }
        appendAiMessageCard(turn.reply, turn.replyZh, false);
        String replyToSpeak = turn.reply;

        // Clear the gate only when Continue has actually been tapped (or feedback was explicitly skipped).
        prefs.edit().remove(gateKey(conversationId)).apply();
        pendingTurnResponse = null;
        pendingRequestId = "";
        pendingUserText = "";
        setState(TurnState.IDLE, "轮到你接话了，点击「开始说话」继续练习。");
        speakWithFeedback(replyToSpeak);
        scrollToBottom();
    }

    private void speakWithFeedback(String englishText) {
        if (!sameAccount() || TextUtils.isEmpty(englishText)
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        if (isCaptureActive()) {
            Toast.makeText(this, "请完成录音后再播放英文。", Toast.LENGTH_SHORT).show();
            return;
        }
        // Mutual exclusion: never keep mic running while TTS speaks.
        speechGateway.cancel();
        boolean ok = ttsHelper.speakUs(englishText);
        if (!ok) {
            binding.tvTtsHint.setVisibility(View.VISIBLE);
            binding.tvTtsHint.setText("语音朗读暂时不可用，仍可阅读上方英文并继续对话（可点「重播」重试）。");
        } else {
            binding.tvTtsHint.setVisibility(View.GONE);
        }
    }

    private void stopAudioAndMic() {
        if (speechGateway != null) speechGateway.cancel();
        if (ttsHelper != null) ttsHelper.stop();
    }

    private void setState(TurnState newState, String statusLabel) {
        state = newState;
        binding.panelScenarioPicker.setVisibility(newState == TurnState.PICKING ? View.VISIBLE : View.GONE);
        binding.panelBottomControls.setVisibility(
                (newState == TurnState.PICKING || newState == TurnState.FEEDBACK_GATE
                        || newState == TurnState.SCORING_ERROR) ? View.GONE : View.VISIBLE);
        binding.panelConfirmTranscript.setVisibility(newState == TurnState.CONFIRMING ? View.VISIBLE : View.GONE);
        binding.panelPendingFeedback.setVisibility(newState == TurnState.FEEDBACK_GATE ? View.VISIBLE : View.GONE);
        binding.panelScoringError.setVisibility(newState == TurnState.SCORING_ERROR ? View.VISIBLE : View.GONE);

        if (!TextUtils.isEmpty(statusLabel)) {
            binding.tvStateLabel.setText(statusLabel);
        }

        boolean busy = newState == TurnState.RECOGNIZING || newState == TurnState.SCORING;
        binding.btnMic.setEnabled(!busy);
        binding.btnUseText.setEnabled(!busy);
        if (newState == TurnState.RECORDING) {
            binding.btnMic.setText("停止录音");
        } else if (newState == TurnState.RECOGNIZING) {
            binding.btnMic.setText("正在识别…");
        } else if (newState == TurnState.SCORING) {
            binding.btnMic.setText("正在评分…");
        } else {
            binding.btnMic.setText("开始说话");
        }
    }

    private void appendUserMessageCard(String text) {
        LinearLayout card = makeCard(10);
        TextView label = makeText("你", 12, true, com.myapp.myapplication.R.attr.wfAccent);
        TextView body = makeText(text, 15, false, com.myapp.myapplication.R.attr.wfTextPrimary);
        card.addView(label);
        card.addView(body);
        binding.containerMessages.addView(card);
    }

    private void appendScoreSummaryCard(AiDtos.SpeakingCoachScore s, String fragment,
                                        List<String> issuesZh, String rewrite) {
        LinearLayout card = makeCard(8);
        TextView title = makeText("练习参考分 " + s.total + "/100  （切题 " + s.relevance
                + "/35 · 语法 " + s.grammar + "/25 · 用词 " + s.vocabulary + "/25 · 清晰 " + s.clarity + "/15）",
                12, true, com.myapp.myapplication.R.attr.wfAccent);
        card.addView(title);
        if (!TextUtils.isEmpty(fragment)) {
            card.addView(makeText("片段：" + fragment, 12, false, com.myapp.myapplication.R.attr.wfTextSecondary));
        }
        if (issuesZh != null && !issuesZh.isEmpty()) {
            card.addView(makeText(TextUtils.join("；", issuesZh), 12, false, com.myapp.myapplication.R.attr.wfTextSecondary));
        }
        if (!TextUtils.isEmpty(rewrite)) {
            card.addView(makeText("改写：" + rewrite, 13, false, com.myapp.myapplication.R.attr.wfTextPrimary));
        }
        binding.containerMessages.addView(card);
    }

    private void appendSkippedNoticeCard() {
        LinearLayout card = makeCard(8);
        card.addView(makeText("已跳过本轮评分（未生成分数）", 12, false, com.myapp.myapplication.R.attr.wfTextSecondary));
        binding.containerMessages.addView(card);
    }

    private void appendAiMessageCard(String englishText, String chineseText, boolean isOpening) {
        LinearLayout card = makeCard(10);
        TextView label = makeText(isOpening ? "AI 开场" : "AI 陪练", 12, true, com.myapp.myapplication.R.attr.wfTextSecondary);
        TextView en = makeText(englishText, 15, false, com.myapp.myapplication.R.attr.wfTextPrimary);
        card.addView(label);
        card.addView(en);

        final TextView zhView = makeText(TextUtils.isEmpty(chineseText) ? "（暂无中文解释）" : chineseText,
                13, false, com.myapp.myapplication.R.attr.wfTextSecondary);
        zhView.setVisibility(View.GONE);
        zhView.setPadding(0, dp(6), 0, 0);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(6), 0, 0);

        Button btnPlay = makeActionChip("播放 / 重播");
        btnPlay.setOnClickListener(v -> speakWithFeedback(englishText));

        Button btnStop = makeActionChip("停止");
        btnStop.setOnClickListener(v -> ttsHelper.stop());

        Button btnZh = makeActionChip("中文解释");
        btnZh.setOnClickListener(v -> {
            boolean show = zhView.getVisibility() != View.VISIBLE;
            zhView.setVisibility(show ? View.VISIBLE : View.GONE);
            btnZh.setText(show ? "隐藏中文" : "中文解释");
        });

        actions.addView(btnPlay);
        actions.addView(btnStop);
        actions.addView(btnZh);
        card.addView(actions);
        card.addView(zhView);

        binding.containerMessages.addView(card);
    }

    private LinearLayout makeCard(int topMarginDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackgroundResource(com.myapp.myapplication.R.drawable.bg_glass_card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMarginDp);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeText(String content, float sp, boolean bold, int attrColor) {
        TextView tv = new TextView(this);
        tv.setText(content);
        tv.setTextSize(sp);
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        android.util.TypedValue out = new android.util.TypedValue();
        getTheme().resolveAttribute(attrColor, out, true);
        if (out.data != 0) tv.setTextColor(out.data);
        return tv;
    }

    private Button makeActionChip(String label) {
        Button b = new Button(this, null, 0, com.myapp.myapplication.R.style.WfListLink);
        b.setText(label);
        b.setTextSize(12f);
        b.setAllCaps(false);
        b.setMinHeight(dp(36));
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void scrollToBottom() {
        binding.scrollConversation.post(() -> binding.scrollConversation.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!accountEpoch.isEmpty() && !sameAccount()) {
            sessionEpoch++;
            stopAudioAndMic();
            finish();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isCaptureActive()) setState(TurnState.IDLE, "录音已暂停，回来后可以重新说话。");
        stopAudioAndMic();
    }

    @Override
    protected void onDestroy() {
        stopAudioAndMic();
        if (speechGateway != null) speechGateway.release();
        if (ttsHelper != null) ttsHelper.shutdown();
        super.onDestroy();
    }
}

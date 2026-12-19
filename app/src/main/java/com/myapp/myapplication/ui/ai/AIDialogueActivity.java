package com.myapp.myapplication.ui.ai;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.TextUtils;
import android.view.View;
import android.widget.ArrayAdapter;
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

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.data.repository.SettingsRepository;
import com.myapp.myapplication.databinding.ActivityAiDialogueBinding;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import com.myapp.myapplication.core.theme.ThemeManager;

public class AIDialogueActivity extends AppCompatActivity {

    private ActivityAiDialogueBinding binding;
    private AIRepository aiRepository;
    private SettingsRepository settings;
    private TtsHelper ttsHelper;
    private String conversationId = "";
    private String previousConversationId = "";
    private final List<String> todayWords = new ArrayList<>();
    private final List<String> targetWords = new ArrayList<>();
    private final Set<String> usedWords = new LinkedHashSet<>();
    private boolean speechInput;
    private int turns;

    private final ActivityResultLauncher<String> voicePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) openVoiceInput();
                else Toast.makeText(this, "可继续使用键盘。麦克风权限可在系统设置中开启。", Toast.LENGTH_LONG).show();
            });
    private final ActivityResultLauncher<Intent> recognizer = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    var phrases = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (phrases != null && !phrases.isEmpty()) {
                        binding.etMessage.setText(phrases.get(0));
                        speechInput = true;
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiDialogueBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAiDialogue, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        WordFlowApp app = (WordFlowApp) getApplication();
        aiRepository = app.getAiRepository();
        settings = app.getSettingsRepository();
        ttsHelper = new TtsHelper(this);

        String[] scenarios = {"日常聊天", "自我介绍", "餐厅点餐", "酒店入住", "机场出行", "旅游交流", "商务会议", "求职面试", "学术讨论", "自由对话"};
        String[] levels = {"B1", "A1", "A2", "B2", "C1", "C2"};
        binding.spScenario.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scenarios));
        binding.spLevel.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, levels));

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnStartDialogue.setOnClickListener(v -> startNewConversation());
        binding.btnSend.setOnClickListener(v -> sendMessage());
        binding.btnResumeDialogue.setOnClickListener(v -> resumeConversation(previousConversationId));
        binding.btnDialogueReport.setOnClickListener(v -> showReport());
        binding.btnVoiceReply.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                openVoiceInput();
            } else {
                voicePermission.launch(Manifest.permission.RECORD_AUDIO);
            }
        });
        app.getReviewRepository().observeTodayNewWords(10).observe(this, words -> {
            todayWords.clear();
            if (words != null) todayWords.addAll(words);
            if (conversationId.isEmpty()) {
                targetWords.clear();
                targetWords.addAll(todayWords);
                showTargets();
            }
        });
        settings.observeSetting("last_dialogue_id").observe(this, stored -> {
            previousConversationId = stored == null ? "" : stored.value;
            binding.btnResumeDialogue.setEnabled(!previousConversationId.isEmpty());
        });
        if (savedInstanceState != null) {
            String savedId = savedInstanceState.getString("dialogue_id", "");
            if (!savedId.isEmpty()) resumeConversation(savedId);
        }
    }

    private void startNewConversation() {
        String scenario = (String) binding.spScenario.getSelectedItem();
        String level = (String) binding.spLevel.getSelectedItem();
        String role = binding.etDialogueRole.getText().toString().trim();
        List<String> chosen = new ArrayList<>(todayWords);
        setSending(true);

        aiRepository.startDialogue(scenario, role.isEmpty() ? "AI Coach" : role, level, chosen).observe(this, res -> {
            if (res == null) return;
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                binding.containerMessages.removeAllViews();
                turns = 0;
                usedWords.clear();
                targetWords.clear();
                targetWords.addAll(chosen);
                conversationId = res.data.conversationId;
                settings.saveSetting("last_dialogue_id", conversationId);
                showTargets();
                setSending(false);
                appendBubble(res.data.isPreview ? "示例预览" : "AI", res.data.openingMessage, null);
                ttsHelper.speakUs(res.data.openingMessage);
            } else if (res.status == Resource.Status.ERROR) {
                setSending(false);
                Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void sendMessage() {
        String text = binding.etMessage.getText().toString().trim();
        if (text.isEmpty() || conversationId.isEmpty()) return;
        setSending(true);

        aiRepository.sendDialogueMessage(conversationId, text, speechInput).observe(this, res -> {
            if (res == null) return;
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                AiDtos.DialogueMessageResponse d = res.data;
                if (binding.etMessage.getText().toString().trim().equals(text)) {
                    binding.etMessage.setText("");
                }
                speechInput = false;
                turns++;
                appendBubble("你", text, null);
                StringBuilder extra = new StringBuilder();
                if (d.hasError && !TextUtils.isEmpty(d.correction)) {
                    extra.append("纠错：").append(d.correction).append("\n");
                }
                if (!TextUtils.isEmpty(d.betterExpression)) {
                    extra.append("更地道表达：").append(d.betterExpression);
                }
                if (d.usedTargetWords != null && !d.usedTargetWords.isEmpty()) {
                    usedWords.addAll(d.usedTargetWords);
                }
                showTargets();
                appendBubble(d.isPreview ? "示例预览" : "AI", d.reply, extra.toString().trim());
                ttsHelper.speakUs(d.reply);
                setSending(false);
            } else if (res.status == Resource.Status.ERROR) {
                setSending(false);
                Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void resumeConversation(String id) {
        setSending(true);
        aiRepository.loadDialogue(id).observe(this, result -> {
            if (result.status == Resource.Status.SUCCESS && result.data != null) {
                conversationId = id;
                targetWords.clear();
                if (result.data.targetWords != null) targetWords.addAll(result.data.targetWords);
                usedWords.clear();
                if (result.data.usedTargetWords != null) usedWords.addAll(result.data.usedTargetWords);
                binding.containerMessages.removeAllViews();
                turns = 0;
                if (result.data.messages != null) {
                    for (var message : result.data.messages) {
                        boolean user = "USER".equals(message.sender);
                        if (user) turns++;
                        appendBubble(user ? "你" : message.isPreview ? "示例预览" : "AI", message.content,
                                (message.correction == null ? "" : message.correction) + "\n"
                                        + (message.betterExpression == null ? "" : message.betterExpression));
                    }
                }
                showTargets();
                setSending(false);
            } else if (result.status == Resource.Status.ERROR) {
                setSending(false);
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openVoiceInput() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        try {
            recognizer.launch(intent);
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, "当前设备的语音识别不可用，可以直接输入英文。", Toast.LENGTH_LONG).show();
        }
    }

    private void setSending(boolean sending) {
        binding.btnStartDialogue.setEnabled(!sending);
        binding.btnResumeDialogue.setEnabled(!sending && !previousConversationId.isEmpty());
        binding.btnSend.setEnabled(!sending && !conversationId.isEmpty());
    }

    private void showTargets() {
        List<String> labels = new ArrayList<>();
        for (String word : targetWords) {
            labels.add(usedWords.contains(word) ? word + " ✓" : word);
        }
        binding.tvTargetChallenge.setText(labels.isEmpty() ? "今天还没有新学词汇" : TextUtils.join(" · ", labels));
    }

    private void showReport() {
        new AlertDialog.Builder(this).setTitle("对话学习报告")
                .setMessage("对话轮次 " + turns + "\n完成词汇任务 " + usedWords.size() + " / " + targetWords.size()
                        + "\n" + TextUtils.join(" · ", usedWords))
                .setPositiveButton("关闭", null).show();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("dialogue_id", conversationId);
    }

    private void appendBubble(String sender, String msg, String note) {
        if (note != null) note = note.trim();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        int pad = getResources().getDimensionPixelSize(R.dimen.wf_space_md);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = getResources().getDimensionPixelSize(R.dimen.wf_space_sm);
        card.setLayoutParams(lp);

        TextView tvSender = new TextView(this);
        tvSender.setText(sender);
        tvSender.setTextColor(themeColor("AI".equals(sender) ? R.attr.wfAccent : R.attr.wfPrimary));
        tvSender.setTextSize(11f);
        card.addView(tvSender);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(msg);
        tvMsg.setTextColor(themeColor(R.attr.wfTextPrimary));
        tvMsg.setTextSize(16f);
        tvMsg.setLineSpacing(0,1.2f);
        tvMsg.setPadding(0, 4, 0, 0);
        card.addView(tvMsg);

        if (!TextUtils.isEmpty(note)) {
            TextView tvNote = new TextView(this);
            tvNote.setText(note);
            tvNote.setTextColor(themeColor(R.attr.wfTextSecondary));
            tvNote.setTextSize(13f);
            tvNote.setPadding(0, 6, 0, 0);
            card.addView(tvNote);
        }

        binding.containerMessages.addView(card);
        binding.scrollChat.post(() -> binding.scrollChat.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsHelper != null) ttsHelper.shutdown();
    }

    private int themeColor(int attr) {
        return com.myapp.myapplication.core.theme.ThemeManager.color(this, attr);
    }
}

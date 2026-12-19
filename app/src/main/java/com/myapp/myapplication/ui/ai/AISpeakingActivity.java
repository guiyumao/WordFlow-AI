package com.myapp.myapplication.ui.ai;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import com.myapp.myapplication.R;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.databinding.ActivityAiSpeakingBinding;

import java.util.ArrayList;
import java.util.Locale;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Speaking practice with Android ASR transcription and honest AI expression feedback.
 */
public class AISpeakingActivity extends AppCompatActivity {

    private ActivityAiSpeakingBinding binding;
    private AIRepository aiRepository;
    private TtsHelper ttsHelper;
    private static final String[] MODE_IDS = {"FOLLOW_UP", "PRONUNCIATION", "SCENARIO", "FREE_SPEAKING"};
    private static final String[] EXERCISES = {
            "Consistent spaced repetition makes long-term vocabulary mastery feasible.",
            "Please read aloud: resilient, address, and feasible.",
            "At an interview, describe how you handled a difficult project.",
            "Choose any topic and speak in English."
    };

    private final ActivityResultLauncher<String> micPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                if (granted) launchAsrIntent();
                else Toast.makeText(this, "未授予麦克风权限，可手动输入口语文本进行表达评估", Toast.LENGTH_LONG).show();
            }
    );

    private final ActivityResultLauncher<Intent> asrLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    ArrayList<String> matches = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (matches != null && !matches.isEmpty()) {
                        binding.etTranscript.setText(matches.get(0));
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityAiSpeakingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAiSpeaking, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        aiRepository = ((WordFlowApp) getApplication()).getAiRepository();
        ttsHelper = new TtsHelper(this);
        String[] modes = {"跟读", "发音练习", "情景口语", "自由口语"};
        binding.spSpeakingMode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, modes));
        binding.spSpeakingMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                binding.tvRefSentence.setText(EXERCISES[position]);
                binding.btnPlayRef.setVisibility(position == 3 ? View.GONE : View.VISIBLE);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnSpeakingHistory.setOnClickListener(view -> PracticeHistoryDialog.show(this,
                aiRepository.observePracticeHistory("speaking"), record -> {
                    binding.etTranscript.setText(record.sourceText);
                    renderReport(new com.google.gson.Gson().fromJson(record.result, AiDtos.SpeakingAnalyzeResponse.class));
                }));
        binding.btnPlayRef.setOnClickListener(v -> ttsHelper.speakUs(binding.tvRefSentence.getText().toString()));

        binding.btnStartAsr.setOnClickListener(v -> {
            if (recognizer!=null) {
                binding.btnStartAsr.setEnabled(false);
                recognizer.stopListening();
                return;
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                launchAsrIntent();
            } else {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
            }
        });

        binding.btnAnalyzeSpeaking.setOnClickListener(v -> {
            String transcript = binding.etTranscript.getText().toString().trim();
            if (transcript.isEmpty()) {
                Toast.makeText(this, "请先语音录入或输入英文口语内容", Toast.LENGTH_SHORT).show();
                return;
            }
            String ref = binding.tvRefSentence.getText().toString();
            int position = Math.max(0, binding.spSpeakingMode.getSelectedItemPosition());
            aiRepository.analyzeSpeaking(MODE_IDS[position], position == 3 ? "" : ref, transcript).observe(this, res -> {
                if (res == null) return;
                binding.btnAnalyzeSpeaking.setEnabled(res.status != Resource.Status.LOADING);
                if (res.status == Resource.Status.SUCCESS && res.data != null) {
                    renderReport(res.data);
                } else if (res.status == Resource.Status.ERROR) {
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private SpeechRecognizer recognizer;
    private void releaseMic(){
        SpeechRecognizer previous=recognizer;
        recognizer=null;
        if(previous!=null) previous.destroy();
        binding.level.reset();
        binding.btnStartAsr.setEnabled(true);
        binding.btnStartAsr.setText(R.string.speech_start);
    }

    private void launchAsrIntent() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            externalAsr();
            return;
        }
        try {
            SpeechRecognizer current=SpeechRecognizer.createSpeechRecognizer(this);
            recognizer=current;
            boolean levels=ThemeManager.motionEnabled(this);
            current.setRecognitionListener(new android.speech.RecognitionListener(){
                public void onReadyForSpeech(Bundle args) {}
                public void onBeginningOfSpeech() {}
                public void onBufferReceived(byte[] buffer) {}
                public void onEvent(int type,Bundle args) {}
                public void onPartialResults(Bundle args) {}
                public void onRmsChanged(float db){
                    if (current==recognizer && levels) binding.level.push(db);
                }
                public void onEndOfSpeech(){
                    if(current==recognizer) binding.btnStartAsr.setEnabled(false);
                }
                public void onError(int code){
                    if(current!=recognizer)return;
                    releaseMic();
                    Toast.makeText(AISpeakingActivity.this,"未能识别，请重试或手动输入",Toast.LENGTH_SHORT).show();
                }
                public void onResults(Bundle data){
                    if(current!=recognizer)return;
                    var lines=data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if(lines!=null&&!lines.isEmpty())binding.etTranscript.setText(lines.get(0));
                    releaseMic();
                }
            });
            Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,Locale.US.toLanguageTag());
            binding.btnStartAsr.setText(R.string.speech_end);
            current.startListening(request);
        } catch(RuntimeException unavailable) {
            releaseMic();
            externalAsr();
        }
    }

    @Override protected void onStop(){
        releaseMic();
        super.onStop();
    }

    private void externalAsr() {
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toString());
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "请用英语朗读或自由表达...");
            asrLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "当前设备不支持系统语音识别服务，请直接输入文本评估", Toast.LENGTH_LONG).show();
        }
    }

    private void renderReport(AiDtos.SpeakingAnalyzeResponse r) {
        binding.layoutSpeakingReport.setVisibility(View.VISIBLE);
        StringBuilder sb = new StringBuilder();
        sb.append("【语法问题】\n").append(r.grammarIssues != null ? TextUtils.join("\n• ", r.grammarIssues) : "无").append("\n\n");
        sb.append("【词汇建议】\n").append(r.vocabIssues != null ? TextUtils.join("\n• ", r.vocabIssues) : "无").append("\n\n");
        sb.append("【自然度评价】\n").append(r.naturalness).append("\n\n");
        sb.append("【优化后表达】\n").append(r.optimizedText).append("\n\n");
        sb.append("【发音评测说明】\n").append(r.pronunciationNote);
        binding.tvSpeakingReport.setText(sb.toString());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsHelper != null) ttsHelper.shutdown();
    }
}

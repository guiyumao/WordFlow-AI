package com.myapp.myapplication.ui.speech;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.audio.RecordingController;
import com.myapp.myapplication.core.audio.SpeechRecognizerGateway;
import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.core.speech.TextMatch;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;
import com.myapp.myapplication.data.repository.StudyPlanRepository;
import com.myapp.myapplication.databinding.ActivityShadowingBinding;

import java.util.Locale;

/**
 * Shadowing practice for a single word or sentence.
 *
 * <p>Two mutually exclusive modes, because both need the microphone and the platform does not let
 * a recorder and a recogniser share it:</p>
 * <ul>
 *   <li><b>识别跟读</b> — {@link SpeechRecognizerGateway} turns speech into text and
 *       {@link TextMatch} compares it with the target. No audio file is kept.</li>
 *   <li><b>录音对比</b> — {@link RecordingController} records the learner so they can listen to
 *       themselves next to the model pronunciation. No transcript is produced.</li>
 * </ul>
 *
 * <p>Neither mode claims a pronunciation score. The UI states this explicitly, and the recorded
 * file is deleted on exit.</p>
 */
public class ShadowingActivity extends AppCompatActivity {

    public static final String EXTRA_TARGET = "extra_target";
    public static final String EXTRA_PHONETIC = "extra_phonetic";
    public static final String EXTRA_PACK_ID = "extra_pack_id";

    private static final int REQUEST_AUDIO = 4101;

    private ActivityShadowingBinding binding;
    private TtsHelper tts;
    private SpeechRecognizerGateway recognizer;
    private RecordingController recorder;
    private StudyPlanRepository studyPlan;
    private boolean recordMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityShadowingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        tts = new TtsHelper(this);
        recognizer = new SpeechRecognizerGateway();
        studyPlan = ((WordFlowApp) getApplication()).getStudyPlanRepository();
        recorder = new RecordingController(this, new RecordingController.Listener() {
            @Override
            public void onStateChanged(RecordingController.State state, String detail) {
                renderRecordingState(state, detail);
            }

            @Override
            public void onAmplitude(float level) {
                binding.pbLevel.setProgress(Math.round(level * 100));
            }

            @Override
            public void onTick(long elapsedMs) {
                binding.tvStatus.setText(getString(R.string.shadowing_recording,
                        formatMillis(elapsedMs)));
            }
        });

        String target = getIntent().getStringExtra(EXTRA_TARGET);
        binding.etTarget.setText(target == null ? "" : target);
        String phonetic = getIntent().getStringExtra(EXTRA_PHONETIC);
        if (phonetic != null && !phonetic.trim().isEmpty()) {
            binding.tvPhonetic.setText(phonetic);
            binding.tvPhonetic.setVisibility(View.VISIBLE);
        }

        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnPlayStandard.setOnClickListener(v -> speak(false));
        binding.btnPlaySlow.setOnClickListener(v -> speak(true));
        binding.btnModeRecognize.setOnClickListener(v -> setMode(false));
        binding.btnModeRecord.setOnClickListener(v -> setMode(true));
        binding.btnPrimaryAction.setOnClickListener(v -> onPrimaryAction());
        binding.btnStop.setOnClickListener(v -> stopCurrent());
        binding.btnPlayMine.setOnClickListener(v ->
                recorder.playLast(message -> toast(message)));

        setMode(false);
        if (!SpeechRecognizerGateway.isAvailable(this)) {
            binding.tvStatus.setText(R.string.shadowing_asr_unavailable);
        }
    }

    private void setMode(boolean record) {
        recordMode = record;
        binding.btnModeRecognize.setEnabled(record);
        binding.btnModeRecord.setEnabled(!record);
        binding.btnPrimaryAction.setText(record
                ? R.string.shadowing_start_record : R.string.shadowing_start_listen);
        binding.btnPlayMine.setVisibility(record ? View.VISIBLE : View.GONE);
        binding.tvStatus.setText(record
                ? getString(R.string.shadowing_recording_done, "—")
                : getString(R.string.shadowing_start_listen));
        if (!record) {
            resetResult();
        }
        if (record && !SpeechRecognizerGateway.isAvailable(this)) {
            binding.tvStatus.setText(R.string.shadowing_asr_unavailable);
        }
    }

    private void onPrimaryAction() {
        if (recordMode) {
            if (recorder.isRecording()) {
                recorder.stop();
                return;
            }
            ensurePermissionThen(this::startRecording);
        } else {
            if (recognizer.isListening()) {
                recognizer.stop();
                return;
            }
            ensurePermissionThen(this::startRecognition);
        }
    }

    private void stopCurrent() {
        if (recorder.isRecording()) {
            recorder.stop();
        }
        if (recognizer.isListening()) {
            recognizer.stop();
        }
        binding.btnStop.setEnabled(false);
        binding.btnPrimaryAction.setEnabled(true);
    }

    private void startRecording() {
        // The recogniser and the recorder must never hold the microphone at the same time.
        recognizer.cancel();
        if (!recorder.start()) {
            return;
        }
        binding.btnStop.setEnabled(true);
        binding.btnPrimaryAction.setEnabled(false);
        binding.btnPlayMine.setEnabled(false);
    }

    private void startRecognition() {
        if (!SpeechRecognizerGateway.isAvailable(this)) {
            binding.tvStatus.setText(R.string.shadowing_asr_unavailable);
            return;
        }
        recorder.cancel();
        binding.tvHeard.setText(R.string.shadowing_empty_heard);
        binding.tvCoverage.setVisibility(View.GONE);
        binding.tvMissed.setVisibility(View.GONE);
        binding.btnStop.setEnabled(true);
        binding.btnPrimaryAction.setEnabled(false);

        boolean started = recognizer.start(this, new SpeechRecognizerGateway.Listener() {
            @Override
            public void onReadyForSpeech() {
                binding.tvStatus.setText(R.string.shadowing_listening);
            }

            @Override
            public void onPartial(String text) {
                binding.tvHeard.setText(text);
            }

            @Override
            public void onFinal(String text) {
                binding.btnStop.setEnabled(false);
                binding.btnPrimaryAction.setEnabled(true);
                binding.tvStatus.setText(R.string.shadowing_start_listen);
                applyTranscript(text);
            }

            @Override
            public void onEndOfSpeech() {
                binding.tvStatus.setText("正在整理识别结果…");
            }

            @Override
            public void onError(int code, String message) {
                binding.btnStop.setEnabled(false);
                binding.btnPrimaryAction.setEnabled(true);
                binding.tvStatus.setText(message);
            }
        });
        if (!started) {
            binding.btnStop.setEnabled(false);
            binding.btnPrimaryAction.setEnabled(true);
            binding.tvStatus.setText(R.string.shadowing_asr_unavailable);
        }
    }

    /** Shows the transcript and the textual overlap with the target, with an honest caveat. */
    private void applyTranscript(String heard) {
        String target = binding.etTarget.getText().toString();
        if (heard == null || heard.trim().isEmpty()) {
            binding.tvHeard.setText(R.string.shadowing_empty_heard);
            return;
        }
        binding.tvHeard.setText(heard);
        TextMatch.Result match = TextMatch.compare(target, heard);
        binding.tvCoverage.setVisibility(View.VISIBLE);
        binding.tvCoverage.setText(match.exact
                ? getString(R.string.shadowing_exact) + " · "
                + getString(R.string.shadowing_coverage, match.percent())
                : getString(R.string.shadowing_coverage, match.percent()));
        binding.tvMissed.setVisibility(View.VISIBLE);
        binding.tvMissed.setText(match.missed.isEmpty()
                ? getString(R.string.shadowing_no_missed)
                : getString(R.string.shadowing_missed, joinWords(match.missed)));

        // One speaking event per completed attempt, idempotent per transcript timestamp.
        String key = "speak:" + System.currentTimeMillis();
        studyPlan.recordEvent(StudyEventEntity.TYPE_SPEAKING, "SPEAKING", "shadowing",
                estimateSeconds(target), key, true);
        studyPlan.advanceTask(StudyTaskType.SPEAKING, 1, estimateSeconds(target), key, null);
        toast(getString(R.string.shadowing_saved));
    }

    private void renderRecordingState(RecordingController.State state, String detail) {
        switch (state) {
            case RECORDING:
                binding.btnStop.setEnabled(true);
                binding.btnPrimaryAction.setEnabled(false);
                binding.tvStatus.setText(getString(R.string.shadowing_recording, "0:00"));
                break;
            case COMPLETED:
                binding.btnStop.setEnabled(false);
                binding.btnPrimaryAction.setEnabled(true);
                binding.btnPlayMine.setEnabled(true);
                binding.tvStatus.setText(getString(R.string.shadowing_recording_done,
                        formatMillis(recorder.getDurationMs())));
                // A recording-only attempt is still a speaking attempt; the transcript is what is
                // absent, not the practice.
                studyPlan.recordEvent(StudyEventEntity.TYPE_SPEAKING, "SPEAKING", "record-only",
                        (int) Math.max(1, recorder.getDurationMs() / 1000L),
                        "speak-rec:" + System.currentTimeMillis(), true);
                studyPlan.advanceTask(StudyTaskType.SPEAKING, 1, 0, null, null);
                break;
            case ERROR:
                binding.btnStop.setEnabled(false);
                binding.btnPrimaryAction.setEnabled(true);
                binding.pbLevel.setProgress(0);
                binding.tvStatus.setText(detail == null ? "录音失败" : detail);
                break;
            case CANCELLED:
            case IDLE:
            default:
                binding.btnStop.setEnabled(false);
                binding.btnPrimaryAction.setEnabled(true);
                binding.pbLevel.setProgress(0);
                break;
        }
    }

    private void resetResult() {
        binding.tvHeard.setText(R.string.shadowing_empty_heard);
        binding.tvCoverage.setVisibility(View.GONE);
        binding.tvMissed.setVisibility(View.GONE);
    }

    private void speak(boolean slow) {
        String target = binding.etTarget.getText().toString().trim();
        if (target.isEmpty()) {
            toast("先输入要跟读的内容");
            return;
        }
        boolean spoken = slow ? tts.speakUsSlow(target) : tts.speakUs(target);
        if (!spoken) {
            toast(getString(R.string.tts_unavailable));
        }
    }

    private void ensurePermissionThen(Runnable action) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            action.run();
            return;
        }
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_AUDIO) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            onPrimaryAction();
            return;
        }
        boolean permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(
                this, Manifest.permission.RECORD_AUDIO);
        toast(getString(permanentlyDenied
                ? R.string.shadowing_permission_denied_forever
                : R.string.shadowing_permission_needed));
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Leaving the screen must not keep the microphone or a player alive.
        if (recognizer.isListening()) {
            recognizer.cancel();
        }
        if (recorder.isRecording()) {
            recorder.cancel();
        }
        recorder.stopPlayback();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        recognizer.release();
        recorder.release();
        tts.shutdown();
    }

    private static String formatMillis(long millis) {
        long seconds = Math.max(0, millis / 1000L);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static int estimateSeconds(String text) {
        int words = text == null ? 0 : text.trim().split("\\s+").length;
        return Math.max(1, Math.round(words * 0.5f));
    }

    private static String joinWords(java.util.List<String> words) {
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(word);
        }
        return builder.toString();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    /** Convenience factory used by the word detail screen. */
    public static Intent intentFor(android.content.Context context, String target,
                                   String phonetic) {
        Intent intent = new Intent(context, ShadowingActivity.class);
        intent.putExtra(EXTRA_TARGET, target);
        intent.putExtra(EXTRA_PHONETIC, phonetic);
        return intent;
    }
}

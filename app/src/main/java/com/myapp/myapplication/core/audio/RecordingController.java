package com.myapp.myapplication.core.audio;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;

/**
 * Recording state machine for shadowing practice.
 *
 * <p>States: {@code IDLE → PREPARING → RECORDING → PROCESSING → COMPLETED}, plus
 * {@code CANCELLED} and {@code ERROR}. Amplitude is polled from
 * {@link MediaRecorder#getMaxAmplitude()}, so any waveform drawn from it reflects real input;
 * there is no synthetic animation anywhere in this class.</p>
 *
 * <p>The controller never asks for permission itself — the caller must have {@code RECORD_AUDIO}
 * already granted — and it never holds the microphone while a speech recogniser is running.</p>
 */
public class RecordingController {

    public enum State {
        IDLE, PREPARING, RECORDING, PROCESSING, COMPLETED, CANCELLED, ERROR
    }

    public interface Listener {
        void onStateChanged(State state, String detail);

        /** Normalised 0..1 amplitude derived from the real microphone level. */
        void onAmplitude(float level);

        /** Elapsed recording time in milliseconds. */
        void onTick(long elapsedMs);
    }

    private static final long AMPLITUDE_INTERVAL_MS = 100L;
    private static final long MAX_DURATION_MS = 60_000L;

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private MediaRecorder recorder;
    private MediaPlayer player;
    private File outputFile;
    private State state = State.IDLE;
    private long startedAt;
    private long durationMs;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            if (state != State.RECORDING || recorder == null) {
                return;
            }
            long elapsed = SystemClock.elapsedRealtime() - startedAt;
            listener.onTick(elapsed);
            try {
                int amplitude = recorder.getMaxAmplitude();
                // MediaRecorder reports 0..32767; map to a perceptual-ish 0..1 range.
                listener.onAmplitude(Math.min(1f, amplitude / 12000f));
            } catch (RuntimeException ignored) {
                // Recorder already released (e.g. another app took the microphone).
            }
            if (elapsed >= MAX_DURATION_MS) {
                stop();
                return;
            }
            handler.postDelayed(this, AMPLITUDE_INTERVAL_MS);
        }
    };

    public RecordingController(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public State getState() {
        return state;
    }

    public boolean isRecording() {
        return state == State.RECORDING;
    }

    /** Starts a new recording. Returns false when the recorder could not be prepared. */
    public boolean start() {
        if (state == State.RECORDING || state == State.PREPARING) {
            return false;
        }
        cancelQuietly();
        setState(State.PREPARING, null);
        outputFile = new File(context.getCacheDir(),
                "shadow-" + System.currentTimeMillis() + ".m4a");
        try {
            recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(context)
                    : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioEncodingBitRate(32000);
            recorder.setOutputFile(outputFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
        } catch (IOException | RuntimeException error) {
            releaseRecorder();
            deleteOutput();
            setState(State.ERROR, "无法开始录音，请检查麦克风是否被其他应用占用");
            return false;
        }
        startedAt = SystemClock.elapsedRealtime();
        setState(State.RECORDING, null);
        handler.postDelayed(poller, AMPLITUDE_INTERVAL_MS);
        return true;
    }

    /** Stops and keeps the file. */
    public void stop() {
        if (state != State.RECORDING) {
            return;
        }
        handler.removeCallbacks(poller);
        durationMs = SystemClock.elapsedRealtime() - startedAt;
        setState(State.PROCESSING, null);
        try {
            recorder.stop();
        } catch (RuntimeException error) {
            // stop() throws when the recording was too short to contain any frame.
            releaseRecorder();
            deleteOutput();
            setState(State.ERROR, "录音时间太短，请再说一次");
            return;
        }
        releaseRecorder();
        if (outputFile == null || !outputFile.exists() || outputFile.length() == 0) {
            setState(State.ERROR, "没有录到声音，请靠近麦克风再试");
            return;
        }
        listener.onAmplitude(0f);
        setState(State.COMPLETED, null);
    }

    /** Aborts and deletes the file. */
    public void cancel() {
        boolean wasRecording = state == State.RECORDING;
        handler.removeCallbacks(poller);
        if (wasRecording) {
            try {
                recorder.stop();
            } catch (RuntimeException ignored) {
                // Too short to stop cleanly; nothing to keep.
            }
        }
        releaseRecorder();
        deleteOutput();
        durationMs = 0;
        listener.onAmplitude(0f);
        setState(State.CANCELLED, null);
    }

    public File getOutputFile() {
        return outputFile;
    }

    public long getDurationMs() {
        return durationMs;
    }

    /** Plays the last recording, releasing any previous player first. */
    public void playLast(java.util.function.Consumer<String> onError) {
        stopPlayback();
        if (outputFile == null || !outputFile.exists()) {
            onError.accept("还没有可播放的录音");
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(outputFile.getAbsolutePath());
            player.setOnCompletionListener(mp -> stopPlayback());
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayback();
                onError.accept("录音播放失败");
                return true;
            });
            player.prepare();
            player.start();
        } catch (IOException | IllegalStateException error) {
            stopPlayback();
            onError.accept("录音播放失败");
        }
    }

    public void stopPlayback() {
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) {
                // Already stopped.
            }
            player.release();
            player = null;
        }
    }

    /** Releases everything and deletes the cached audio — recordings are not kept by default. */
    public void release() {
        handler.removeCallbacks(poller);
        if (state == State.RECORDING) {
            try {
                recorder.stop();
            } catch (RuntimeException ignored) {
                // Nothing usable was captured.
            }
        }
        releaseRecorder();
        stopPlayback();
        deleteOutput();
        state = State.IDLE;
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (RuntimeException ignored) {
                // Already in an invalid state.
            }
            recorder.release();
            recorder = null;
        }
    }

    private void deleteOutput() {
        if (outputFile != null && outputFile.exists() && !outputFile.delete()) {
            outputFile.deleteOnExit();
        }
        if (state == State.CANCELLED) {
            outputFile = null;
        }
    }

    /** Used by {@link #start()} to reclaim a previous recorder without emitting CANCELLED. */
    private void cancelQuietly() {
        handler.removeCallbacks(poller);
        releaseRecorder();
    }

    private void setState(State next, String detail) {
        state = next;
        listener.onStateChanged(next, detail);
    }
}

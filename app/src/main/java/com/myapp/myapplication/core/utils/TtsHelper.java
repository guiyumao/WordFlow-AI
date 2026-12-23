package com.myapp.myapplication.core.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Lightweight wrapper over Android TextToSpeech supporting US and UK English pronunciation.
 */
public class TtsHelper {

    /** Result of one utterance, delivered on the main thread. {@code spoken=false} means nothing played. */
    public interface SpeakCallback {
        void onFinished(boolean spoken);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ready = false;
    private boolean unavailable = false;
    private String pendingUtteranceId;
    private SpeakCallback pendingCallback;
    private int utteranceSeq;

    public TtsHelper(Context context) {
        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            // 初始化回调是异步的：页面可能在回调前已经 shutdown()（tts 置空），
            // 或引擎绑定失败；两种情况都不能在这里解引用空引用导致崩溃。
            final TextToSpeech engine = tts;
            if (status == TextToSpeech.SUCCESS && engine != null) {
                ready = true;
                engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        finishUtterance(utteranceId, true);
                    }

                    @Override
                    public void onError(String utteranceId) {
                        finishUtterance(utteranceId, false);
                    }

                    @Override
                    public void onError(String utteranceId, int errorCode) {
                        finishUtterance(utteranceId, false);
                    }
                });
            } else if (status != TextToSpeech.SUCCESS) {
                // No engine bound (e.g. tts_default_synth is null) - callers must be able to
                // tell the user instead of silently doing nothing.
                unavailable = true;
            }
        });
    }

    private void finishUtterance(String utteranceId, boolean ok) {
        if (utteranceId == null || !utteranceId.equals(pendingUtteranceId)) {
            return;
        }
        SpeakCallback callback = pendingCallback;
        pendingUtteranceId = null;
        pendingCallback = null;
        if (callback != null) {
            main.post(() -> callback.onFinished(ok));
        }
    }

    /** True when the device has no usable speech engine or the requested language is missing. */
    public boolean isUnavailable() {
        return unavailable;
    }

    public boolean speakUs(String text) {
        return speak(text, Locale.US, null);
    }

    /**
     * Speaks US English and reports completion on the main thread. The callback receives
     * {@code false} when nothing could be spoken (engine not ready, missing language data,
     * empty text), so callers such as auto-play can decide how to continue instead of stalling.
     */
    public boolean speakUs(String text, SpeakCallback callback) {
        boolean spoken = speak(text, Locale.US, callback);
        if (!spoken && callback != null) {
            main.post(() -> callback.onFinished(false));
        }
        return spoken;
    }

    public boolean speakUk(String text) {
        return speak(text, Locale.UK, null);
    }

    /** Same voice, slower rate, used by shadowing practice. Rate is always restored afterwards. */
    public boolean speakUsSlow(String text) {
        if (!ready || tts == null) {
            return false;
        }
        tts.setSpeechRate(0.7f);
        try {
            return speak(text, Locale.US, null);
        } finally {
            tts.setSpeechRate(1.0f);
        }
    }

    /**
     * @return false when nothing was spoken (engine not ready, no data for the language, empty
     *         text), so the caller can surface feedback rather than a dead button.
     */
    private boolean speak(String text, Locale locale, SpeakCallback callback) {
        if (!ready || tts == null || text == null || text.trim().isEmpty()) {
            return false;
        }
        int result = tts.setLanguage(locale);
        if (result == TextToSpeech.LANG_MISSING_DATA
                || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            unavailable = true;
            return false;
        }
        String utteranceId = "wf_" + (++utteranceSeq) + "_" + System.currentTimeMillis();
        pendingUtteranceId = utteranceId;
        pendingCallback = callback;
        int speakResult = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
        if (speakResult != TextToSpeech.SUCCESS) {
            pendingUtteranceId = null;
            pendingCallback = null;
            return false;
        }
        return true;
    }

    public void stop() {
        pendingUtteranceId = null;
        pendingCallback = null;
        if (tts != null) tts.stop();
    }

    public void shutdown() {
        pendingUtteranceId = null;
        pendingCallback = null;
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
            ready = false;
        }
    }
}

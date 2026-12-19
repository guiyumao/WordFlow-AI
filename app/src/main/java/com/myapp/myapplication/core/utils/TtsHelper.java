package com.myapp.myapplication.core.utils;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Lightweight wrapper over Android TextToSpeech supporting US and UK English pronunciation.
 */
public class TtsHelper {

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean unavailable = false;

    public TtsHelper(Context context) {
        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                ready = true;
            } else {
                // No engine bound (e.g. tts_default_synth is null) - callers must be able to
                // tell the user instead of silently doing nothing.
                unavailable = true;
            }
        });
    }

    /** True when the device has no usable speech engine or the requested language is missing. */
    public boolean isUnavailable() {
        return unavailable;
    }

    public boolean speakUs(String text) {
        return speak(text, Locale.US);
    }

    public boolean speakUk(String text) {
        return speak(text, Locale.UK);
    }

    /** Same voice, slower rate, used by shadowing practice. Rate is always restored afterwards. */
    public boolean speakUsSlow(String text) {
        if (!ready || tts == null) {
            return false;
        }
        tts.setSpeechRate(0.7f);
        try {
            return speak(text, Locale.US);
        } finally {
            tts.setSpeechRate(1.0f);
        }
    }

    /**
     * @return false when nothing was spoken (engine not ready, no data for the language, empty
     *         text), so the caller can surface feedback rather than a dead button.
     */
    private boolean speak(String text, Locale locale) {
        if (!ready || tts == null || text == null || text.trim().isEmpty()) {
            return false;
        }
        int result = tts.setLanguage(locale);
        if (result == TextToSpeech.LANG_MISSING_DATA
                || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            unavailable = true;
            return false;
        }
        return tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                "wf_" + System.currentTimeMillis()) == TextToSpeech.SUCCESS;
    }

    public void stop() {
        if (tts != null) tts.stop();
    }

    public void shutdown() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
            ready = false;
        }
    }
}

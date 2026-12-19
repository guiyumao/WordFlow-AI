package com.myapp.myapplication.core.audio;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Thin, defensive wrapper around Android's on-device speech recogniser.
 *
 * <p>Nothing is assumed about the device: {@link #isAvailable(Context)} is checked before every
 * attempt, and when no recognition service exists the caller is expected to fall back to typed
 * input rather than pretend. Only the final transcript is consumed — partial results are surfaced
 * for feedback but never stored.</p>
 *
 * <p>What this class deliberately does <em>not</em> do is turn a transcript into a pronunciation
 * score. A general-purpose recogniser reports what it heard, not how well it was pronounced.</p>
 */
public class SpeechRecognizerGateway {

    public interface Listener {
        void onReadyForSpeech();

        void onPartial(String text);

        void onFinal(String text);

        void onEndOfSpeech();

        /** {@code code} is one of the {@code SpeechRecognizer.ERROR_*} constants. */
        void onError(int code, String message);
    }

    private SpeechRecognizer recognizer;
    private Listener listener;
    private boolean listening;

    public static boolean isAvailable(Context context) {
        try {
            return SpeechRecognizer.isRecognitionAvailable(context);
        } catch (RuntimeException error) {
            return false;
        }
    }

    /** Human readable reason for {@code ERROR_*}, in the language the rest of the app uses. */
    public static String describeError(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "录音出错，请重试";
            case SpeechRecognizer.ERROR_CLIENT:
                return "识别被中断";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "没有麦克风权限";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "网络不可用，语音识别需要联网";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "没有听清，请再说一次";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "识别服务正忙，请稍后重试";
            case SpeechRecognizer.ERROR_SERVER:
                return "识别服务暂时不可用";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "没有检测到语音输入";
            default:
                return "语音识别失败";
        }
    }

    public boolean isListening() {
        return listening;
    }

    /**
     * Starts one recognition session. Returns false when the device has no recogniser or the
     * session could not be created, so the caller can show the typed-input fallback immediately.
     */
    public boolean start(Context context, Listener listener) {
        if (!isAvailable(context)) {
            return false;
        }
        this.listener = listener;
        release();
        recognizer = SpeechRecognizer.createSpeechRecognizer(context);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                listening = true;
                if (SpeechRecognizerGateway.this.listener != null) {
                    SpeechRecognizerGateway.this.listener.onReadyForSpeech();
                }
            }

            @Override
            public void onBeginningOfSpeech() {
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
                listening = false;
                if (SpeechRecognizerGateway.this.listener != null) {
                    SpeechRecognizerGateway.this.listener.onEndOfSpeech();
                }
            }

            @Override
            public void onError(int error) {
                listening = false;
                if (SpeechRecognizerGateway.this.listener != null) {
                    SpeechRecognizerGateway.this.listener.onError(error, describeError(error));
                }
            }

            @Override
            public void onResults(Bundle results) {
                listening = false;
                String text = bestResult(results);
                if (SpeechRecognizerGateway.this.listener != null) {
                    SpeechRecognizerGateway.this.listener.onFinal(text);
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                String text = bestResult(partialResults);
                if (!text.isEmpty() && SpeechRecognizerGateway.this.listener != null) {
                    SpeechRecognizerGateway.this.listener.onPartial(text);
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.US.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(intent);
            listening = true;
            return true;
        } catch (RuntimeException error) {
            release();
            return false;
        }
    }

    public void stop() {
        if (recognizer != null && listening) {
            try {
                recognizer.stopListening();
            } catch (RuntimeException ignored) {
                // Recogniser already finished.
            }
        }
        listening = false;
    }

    public void cancel() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (RuntimeException ignored) {
                // Already released.
            }
        }
        listening = false;
    }

    public void release() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (RuntimeException ignored) {
                // Already released.
            }
            recognizer.destroy();
            recognizer = null;
        }
        listening = false;
    }

    private static String bestResult(Bundle bundle) {
        if (bundle == null) {
            return "";
        }
        ArrayList<String> matches =
                bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) {
            return "";
        }
        String best = matches.get(0);
        return best == null ? "" : best.trim();
    }
}

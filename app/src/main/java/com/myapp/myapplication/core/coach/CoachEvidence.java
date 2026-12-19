package com.myapp.myapplication.core.coach;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.repository.CoachRepository;

/**
 * One place that reports graded attempts from the ordinary screens (flashcards, dictation,
 * listening, context drills) to the coaching backend.
 *
 * <p>Before this existed, only the coach screens themselves wrote evidence, so a learner
 * who studied normally could never leave Lv.1 — the ladder was disconnected from real
 * learning. Reporting stays fire-and-forget: an offline phone must not fail a correct
 * answer because the upload failed.</p>
 */
public final class CoachEvidence {

    public static final String RECOGNITION = "recognition";
    public static final String LISTENING = "listening";
    public static final String SPELLING = "spelling";
    public static final String READING = "reading";
    public static final String USAGE = "usage";

    private CoachEvidence() {
    }

    private static CoachRepository repo(WordFlowApp app) {
        return new CoachRepository(app.getDatabase(), app.getAppExecutors());
    }

    public static void report(WordFlowApp app, long wordId, String wordText, String dimension,
                              boolean outcome, boolean hintUsed, String answeredText) {
        if (app == null || wordId <= 0) {
            return;
        }
        repo(app).recordEvidence(wordId, wordText, dimension, outcome, hintUsed, answeredText);
    }
}

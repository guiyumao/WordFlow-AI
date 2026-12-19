package com.myapp.myapplication.ui.vocabulary;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.coach.CoachEvidence;
import com.myapp.myapplication.core.fsrs.FsrsScheduler;
import com.myapp.myapplication.data.repository.ReviewRepository;

import java.util.ArrayList;
import java.util.List;

public class WordStudyViewModel extends AndroidViewModel {

    private final ReviewRepository repository;
    private final WordFlowApp app;
    private final MutableLiveData<List<ReviewRepository.StudyCard>> queueLive = new MutableLiveData<>();
    private final MutableLiveData<Integer> currentIndexLive = new MutableLiveData<>(0);
    private final MutableLiveData<Boolean> answerShownLive = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> completedLive = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> savingLive = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> saveFailedLive = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> canUndo = new MutableLiveData<>(false);

    private final List<ReviewRepository.StudyCard> queue = new ArrayList<>();
    private long cardShownAtMs = 0L;
    private long sessionStartedAtMs = 0L;
    private int reviewedCount = 0;
    private boolean started;
    private ReviewRepository.ReviewReceipt lastReview;

    public WordStudyViewModel(@NonNull Application application) {
        super(application);
        this.app = (WordFlowApp) application;
        this.repository = app.getReviewRepository();
    }

    public void startSession(String packId, boolean reviewOnly, boolean newOnly) {
        if (started) {
            return;
        }
        started = true;
        sessionStartedAtMs = System.currentTimeMillis();
        repository.loadStudyQueue(packId, reviewOnly, getApplication(), cards -> {
            queue.clear();
            if (cards != null) {
                for (var card : cards) {
                    if (!newOnly || card.progress.fsrsState ==
                            com.myapp.myapplication.data.local.entity.UserWordProgressEntity.STATE_NEW)
                        queue.add(card);
                }
            }
            queueLive.setValue(queue);
            if (queue.isEmpty()) {
                completedLive.setValue(true);
            } else {
                currentIndexLive.setValue(0);
                answerShownLive.setValue(false);
                cardShownAtMs = System.currentTimeMillis();
            }
        });
    }

    public LiveData<List<ReviewRepository.StudyCard>> getQueueLive() {
        return queueLive;
    }

    public LiveData<Integer> getCurrentIndexLive() {
        return currentIndexLive;
    }

    public LiveData<Boolean> getAnswerShownLive() {
        return answerShownLive;
    }

    public LiveData<Boolean> getCompletedLive() {
        return completedLive;
    }

    public int getReviewedCount() {
        return reviewedCount;
    }

    public LiveData<Boolean> getSavingLive() {
        return savingLive;
    }

    public LiveData<Boolean> getSaveFailedLive() {
        return saveFailedLive;
    }

    public LiveData<Boolean> getCanUndo() {
        return canUndo;
    }

    public void showAnswer() {
        answerShownLive.setValue(true);
    }

    public ReviewRepository.StudyCard getCurrentCard() {
        Integer idx = currentIndexLive.getValue();
        if (idx == null || idx < 0 || idx >= queue.size()) {
            return null;
        }
        return queue.get(idx);
    }

    public String previewInterval(FsrsScheduler.Rating rating) {
        ReviewRepository.StudyCard card = getCurrentCard();
        if (card == null) return "";
        return repository.getScheduler().previewIntervalLabel(card.progress, rating, System.currentTimeMillis());
    }

    public void submitRating(FsrsScheduler.Rating rating) {
        ReviewRepository.StudyCard card = getCurrentCard();
        if (card == null || !Boolean.TRUE.equals(answerShownLive.getValue())
                || Boolean.TRUE.equals(savingLive.getValue()) || Boolean.TRUE.equals(completedLive.getValue())) {
            return;
        }

        long now = System.currentTimeMillis();
        long duration = cardShownAtMs > 0 ? (now - cardShownAtMs) : 3000L;
        savingLive.setValue(true);
        saveFailedLive.setValue(false);
        boolean answeredWithoutHelp = rating == FsrsScheduler.Rating.GOOD
                || rating == FsrsScheduler.Rating.EASY;
        String wordText = card.detail != null && card.detail.word != null ? card.detail.word.word : "";
        repository.submitReview(card.progress, rating, duration, card.sense, saved -> {
            if (saved != null) {
                // Every graded card is also evidence for 掌握度. GOOD/EASY means the meaning
                // came back without leaning on the revealed answer; AGAIN/HARD did.
                CoachEvidence.report(app, card.progress.wordId, wordText,
                        CoachEvidence.RECOGNITION,
                        rating != FsrsScheduler.Rating.AGAIN, !answeredWithoutHelp, "");
                lastReview = saved;
                canUndo.setValue(true);
                advanceAfterRating();
            } else {
                saveFailedLive.setValue(true);
            }
            savingLive.setValue(false);
        });
    }

    public void undoLastRating() {
        if (lastReview == null || Boolean.TRUE.equals(savingLive.getValue())) return;
        savingLive.setValue(true);
        saveFailedLive.setValue(false);
        repository.undoReview(lastReview, sessionStartedAtMs, undone -> {
            if (undone) {
                lastReview = null;
                canUndo.setValue(false);
                reviewedCount--;
                currentIndexLive.setValue(Math.max(0, currentIndexLive.getValue() - 1));
                completedLive.setValue(false);
                cardShownAtMs = System.currentTimeMillis();
                answerShownLive.setValue(true);
            } else {
                saveFailedLive.setValue(true);
            }
            savingLive.setValue(false);
        });
    }

    private void advanceAfterRating() {
        reviewedCount++;
        long now = System.currentTimeMillis();
        answerShownLive.setValue(false);

        int nextIdx = (currentIndexLive.getValue() != null ? currentIndexLive.getValue() : 0) + 1;
        currentIndexLive.setValue(nextIdx);
        if (nextIdx >= queue.size()) {
            int totalSec = (int) Math.max(1, (now - sessionStartedAtMs) / 1000L);
            repository.recordStudySession("VOCAB", totalSec, reviewedCount, sessionStartedAtMs);
            completedLive.setValue(true);
        } else {
            cardShownAtMs = System.currentTimeMillis();
        }
    }
}

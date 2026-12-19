package com.myapp.myapplication.ui.home;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.entity.DailyStudyPlanEntity;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.StudyTaskEntity;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao.DailyQueueCounts;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.data.repository.StudyPlanRepository;

import java.util.List;

public class HomeViewModel extends AndroidViewModel {

    private final ReviewRepository reviewRepository;
    private final StudyPlanRepository studyPlanRepository;
    private final LiveData<LearningPlanEntity> learningPlan;
    private final MutableLiveData<Long> clock = new MutableLiveData<>(System.currentTimeMillis());
    private final LiveData<DailyQueueCounts> queueCounts;
    private final LiveData<DailyStudyPlanEntity> todayPlan;
    private final LiveData<List<StudyTaskEntity>> todayTasks;

    public HomeViewModel(@NonNull Application application) {
        super(application);
        this.reviewRepository = ((WordFlowApp) application).getReviewRepository();
        this.studyPlanRepository = ((WordFlowApp) application).getStudyPlanRepository();
        this.learningPlan = reviewRepository.observeLearningPlan();

        this.queueCounts = Transformations.switchMap(learningPlan, plan ->
                Transformations.switchMap(clock, now -> reviewRepository.observeQueueCounts(plan, now)));

        this.todayPlan = studyPlanRepository.observePlanFor(DayKeys.key(DayKeys.today()));
        this.todayTasks = Transformations.switchMap(todayPlan, plan ->
                plan == null ? new MutableLiveData<List<StudyTaskEntity>>()
                        : studyPlanRepository.observeTasks(plan.id));
        // Idempotent: only writes a plan when today has none yet.
        studyPlanRepository.ensureTodayPlan(plan -> { });
    }

    public LiveData<DailyStudyPlanEntity> observeTodayPlan() {
        return todayPlan;
    }

    public LiveData<List<StudyTaskEntity>> observeTodayTasks() {
        return todayTasks;
    }

    public LiveData<LearningPlanEntity> observePlan() {
        return learningPlan;
    }

    public LiveData<DailyQueueCounts> observeQueueCounts() {
        return queueCounts;
    }

    public void refreshQueueClock() {
        clock.setValue(System.currentTimeMillis());
    }

    public LiveData<List<String>> observeReviewHistory() {
        return reviewRepository.observeRecentHistory();
    }

    public void savePlan(String activePackId, int newLimit, int reviewLimit,
                         StudyPlanRepository.GoalCallback callback) {
        studyPlanRepository.savePackGoal(activePackId, newLimit, reviewLimit, callback);
    }

}

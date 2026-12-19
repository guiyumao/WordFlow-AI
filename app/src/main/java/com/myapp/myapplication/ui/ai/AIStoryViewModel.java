package com.myapp.myapplication.ui.ai;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.local.entity.AIStoryEntity;
import com.myapp.myapplication.data.repository.AIRepository;

import java.util.List;

public class AIStoryViewModel extends AndroidViewModel {

    private final AIRepository repository;

    public AIStoryViewModel(@NonNull Application application) {
        super(application);
        this.repository = ((WordFlowApp) application).getAiRepository();
    }

    public LiveData<List<AIStoryEntity>> observeRecentStories() {
        return repository.observeRecentStories();
    }

    public LiveData<Resource<AIStoryEntity>> generateStory(List<String> targetWords,
                                                           String examSystem,
                                                           String cefrLevel,
                                                           String theme) {
        return repository.generateStory(targetWords, examSystem, cefrLevel, theme);
    }
}

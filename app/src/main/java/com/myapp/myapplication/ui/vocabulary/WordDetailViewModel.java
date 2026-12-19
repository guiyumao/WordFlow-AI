package com.myapp.myapplication.ui.vocabulary;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.data.repository.VocabularyRepository;

import java.util.List;

public class WordDetailViewModel extends AndroidViewModel {

    private final VocabularyRepository repository;

    public WordDetailViewModel(@NonNull Application application) {
        super(application);
        this.repository = ((WordFlowApp) application).getVocabularyRepository();
    }

    public LiveData<WordDetailPojo> observeWordDetail(long wordId) {
        return repository.observeWordDetail(wordId);
    }

    public LiveData<UserWordProgressEntity> observeProgress(long wordId, String packId) {
        return repository.observeProgress(wordId, packId);
    }

    public LiveData<List<WordCollectionEntity>> observeAllCollections() {
        return repository.observeAllCollections();
    }

    public LiveData<List<Long>> observeCollectionIdsForWord(long wordId) {
        return repository.observeCollectionIdsForWord(wordId);
    }

    public void toggleWordbook(long wordId, String packId) {
        repository.toggleWordbook(wordId, packId);
    }

    public void toggleFavorite(long wordId, String packId) {
        repository.toggleFavorite(wordId, packId);
    }

    public void updateMasteryLevel(long wordId, String packId, int level) {
        repository.updateMasteryLevel(wordId, packId, level);
    }

    public void toggleCollection(long collectionId, long wordId, boolean add) {
        repository.toggleWordInCollection(collectionId, wordId, add);
    }

    public void createCollection(String name) {
        repository.createCollection(name, "");
    }
}

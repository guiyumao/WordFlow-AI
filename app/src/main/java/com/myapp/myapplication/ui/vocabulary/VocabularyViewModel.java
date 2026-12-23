package com.myapp.myapplication.ui.vocabulary;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;
import com.myapp.myapplication.data.local.pojo.WordListItem;
import com.myapp.myapplication.data.repository.VocabularyRepository;

import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * Manages vocabulary pack selection, multi-criteria filtering, and wordbook actions.
 */
public class VocabularyViewModel extends AndroidViewModel {

    public static class FilterState {
        public final String packId;
        public final String query;
        public final String pos;
        public final String cefr;
        public final boolean onlyWordbook;
        public final boolean onlyFavorite;
        public final int offset;

        public FilterState(String packId, String query, String pos, String cefr,
                           boolean onlyWordbook, boolean onlyFavorite) {
            this(packId, query, pos, cefr, onlyWordbook, onlyFavorite, 0);
        }

        private FilterState(String packId, String query, String pos, String cefr,
                            boolean onlyWordbook, boolean onlyFavorite, int offset) {
            this.packId = packId;
            this.query = query;
            this.pos = pos;
            this.cefr = cefr;
            this.onlyWordbook = onlyWordbook;
            this.onlyFavorite = onlyFavorite;
            this.offset = offset;
        }
    }

    private String progressMode = "all";

    public void setProgressMode(String mode) {
        progressMode = mode;

    }

    public void refreshProgress() {
        if ("due".equals(progressMode)) filterState.setValue(getCurrentFilter());
    }

    private final VocabularyRepository repository;
    private final MutableLiveData<FilterState> filterState = new MutableLiveData<>(
            new FilterState("", "", "", "", false, false)
    );

    private final LiveData<List<WordListItem>> words;

    public VocabularyViewModel(@NonNull Application application) {
        super(application);
        this.repository = ((WordFlowApp) application).getVocabularyRepository();
        this.words = Transformations.switchMap(filterState, f ->
                repository.searchWords(f.packId, f.query, f.pos, f.cefr, f.onlyWordbook, f.onlyFavorite, f.offset, progressMode)
        );
    }

    public LiveData<List<VocabularyPackEntity>> observePacks() {
        return repository.observeAllPacks();
    }

    public LiveData<List<WordListItem>> observeWords() {
        return words;
    }

    public LiveData<Integer> observeWordbookCount() {
        return repository.observeWordbookCount();
    }

    public FilterState getCurrentFilter() {
        FilterState state = filterState.getValue();
        return state != null ? state : new FilterState("", "", "", "", false, false);
    }

    public void setPackId(String packId) {
        FilterState cur = getCurrentFilter();
        if (!Objects.equals(cur.packId, packId)) {
            filterState.setValue(new FilterState(packId, cur.query, cur.pos, cur.cefr, cur.onlyWordbook, cur.onlyFavorite));
        }
    }

    public void setQuery(String query) {
        FilterState cur = getCurrentFilter();
        if (!Objects.equals(cur.query, query)) {
            filterState.setValue(new FilterState(cur.packId, query, cur.pos, cur.cefr, cur.onlyWordbook, cur.onlyFavorite));
        }
    }

    public void setPos(String pos) {
        FilterState cur = getCurrentFilter();
        filterState.setValue(new FilterState(cur.packId, cur.query, pos, cur.cefr, cur.onlyWordbook, cur.onlyFavorite));
    }

    public void setCefr(String cefr) {
        FilterState cur = getCurrentFilter();
        filterState.setValue(new FilterState(cur.packId, cur.query, cur.pos, cefr, cur.onlyWordbook, cur.onlyFavorite));
    }

    public void setListMode(boolean onlyWordbook, boolean onlyFavorite) {
        FilterState cur = getCurrentFilter();
        filterState.setValue(new FilterState(cur.packId, cur.query, cur.pos, cur.cefr, onlyWordbook, onlyFavorite));
    }

    public void toggleWordbook(WordListItem item) {
        String resolvedPack = (item.packId == null || item.packId.isEmpty()) ? "CET4" : item.packId;
        repository.toggleWordbook(item.wordId, resolvedPack);
    }

    public void toggleFavorite(WordListItem item) {
        String resolvedPack = (item.packId == null || item.packId.isEmpty()) ? "CET4" : item.packId;
        repository.toggleFavorite(item.wordId, resolvedPack);
    }

    public void movePage(int direction) {
        FilterState cur = getCurrentFilter();
        int offset = Math.max(0, cur.offset + direction * VocabularyRepository.PAGE_SIZE);
        if (cur.offset != offset) {
            filterState.setValue(new FilterState(cur.packId, cur.query, cur.pos, cur.cefr,
                    cur.onlyWordbook, cur.onlyFavorite, offset));
        }
    }

    public LiveData<Resource<Integer>> importWords(Callable<InputStream> open) {
        return repository.importWords(getCurrentFilter().packId, open);
    }

    /** Dry run: parses and classifies the file without writing a single row. */
    public LiveData<Resource<VocabularyRepository.ImportPreview>> previewImport(
            Callable<InputStream> open) {
        return repository.previewImport(getCurrentFilter().packId, open);
    }
}

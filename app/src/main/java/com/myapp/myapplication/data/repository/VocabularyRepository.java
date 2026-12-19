package com.myapp.myapplication.data.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.annotations.SerializedName;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao;
import com.myapp.myapplication.data.local.dao.VocabularyPackDao;
import com.myapp.myapplication.data.local.dao.WordCollectionDao;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.VocabularySeedData;
import com.myapp.myapplication.data.local.entity.PackWordEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionItemEntity;
import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.data.local.pojo.WordListItem;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * Single source of truth repository for multi-system vocabulary, search, wordbook, and collections.
 */
public class VocabularyRepository {
    public static final int PAGE_SIZE = 30;

    private final AppDatabase database;
    private final VocabularyPackDao packDao;
    private final WordDao wordDao;
    private final UserWordProgressDao progressDao;
    private final WordCollectionDao collectionDao;
    private final AppExecutors executors;

    public VocabularyRepository(AppDatabase database, AppExecutors executors) {
        this.database = database;
        this.packDao = database.vocabularyPackDao();
        this.wordDao = database.wordDao();
        this.progressDao = database.userWordProgressDao();
        this.collectionDao = database.wordCollectionDao();
        this.executors = executors;
    }

    public void ensureSeeded() {
        executors.diskIO().execute(() -> VocabularySeedData.seedIfEmpty(database));
    }

    public LiveData<List<VocabularyPackEntity>> observeAllPacks() {
        return packDao.observeAllPacks();
    }

    public LiveData<List<WordListItem>> searchWords(String packId,
                                                    String query,
                                                    String pos,
                                                    String cefr,
                                                    boolean onlyWordbook,
                                                    boolean onlyFavorite,
                                                    int offset) {
        return searchWords(packId, query, pos, cefr, onlyWordbook, onlyFavorite, offset, "all");
    }

    public LiveData<List<WordListItem>> searchWords(String packId, String query, String pos,
            String cefr, boolean onlyWordbook, boolean onlyFavorite, int offset, String mode) {
        return wordDao.searchWords(
                packId == null ? "" : packId,
                com.myapp.myapplication.core.learn.LearnContent.query(query),
                pos == null ? "" : pos.trim(),
                cefr == null ? "" : cefr.trim(),
                onlyWordbook ? 1 : 0,
                onlyFavorite ? 1 : 0,
                PAGE_SIZE + 1,
                offset, mode, System.currentTimeMillis(),
                com.myapp.myapplication.core.time.DayKeys.today().toEpochDay()
        );
    }

    public LiveData<Resource<Integer>> importWords(String packId, Callable<InputStream> open) {
        MutableLiveData<Resource<Integer>> result = new MutableLiveData<>(Resource.loading(null));
        executors.diskIO().execute(() -> {
            try (InputStream raw = open.call()) {
                if (raw == null) {
                    throw new IllegalArgumentException("无法打开词库文件");
                }
                List<ImportWord> words = VocabularyImport.read(new BufferedInputStream(raw));
                if (!packDao.hasPack(packId)) {
                    throw new IllegalArgumentException("请选择一个词书");
                }
                database.runInTransaction(() -> importWordsSync(packId, words));
                result.postValue(Resource.success(words.size()));
            } catch (Exception error) {
                String detail = error instanceof IllegalArgumentException ? error.getMessage() : "请检查文件内容";
                result.postValue(Resource.error("导入失败：" + detail, null));
            }
        });
        return result;
    }

    /** Everything the confirmation screen needs before a single row is written. */
    public static class ImportPreview {
        public final String packId;
        public final int rawRows;
        public final int validRows;
        public final int duplicateRows;
        public final int invalidRows;
        public final int missingSenseRows;
        public final int newWords;
        public final int existingWords;
        public final int newLinks;
        public final int existingLinks;
        public final List<String> errors;
        public final List<String> samples;

        ImportPreview(String packId, VocabularyImport.ParseResult parsed, int newWords,
                      int existingWords, int newLinks, int existingLinks, List<String> samples) {
            this.packId = packId;
            this.rawRows = parsed.rawRows;
            this.validRows = parsed.validRows();
            this.duplicateRows = parsed.duplicateRows;
            this.invalidRows = parsed.invalidRows;
            this.missingSenseRows = parsed.missingSenseRows;
            this.newWords = newWords;
            this.existingWords = existingWords;
            this.newLinks = newLinks;
            this.existingLinks = existingLinks;
            this.errors = new ArrayList<>(parsed.errors);
            this.samples = samples;
        }

        public boolean isEmpty() {
            return validRows == 0;
        }
    }

    /**
     * Parses the chosen file and classifies every row without writing anything. The same grammar
     * is used by {@link #importWords}, so what the preview promises is what the commit does.
     */
    public LiveData<Resource<ImportPreview>> previewImport(String packId, Callable<InputStream> open) {
        MutableLiveData<Resource<ImportPreview>> result =
                new MutableLiveData<>(Resource.loading(null));
        executors.diskIO().execute(() -> {
            try (InputStream raw = open.call()) {
                if (raw == null) {
                    throw new IllegalArgumentException("无法打开词库文件");
                }
                if (!packDao.hasPack(packId)) {
                    throw new IllegalArgumentException("请选择一个词书");
                }
                VocabularyImport.ParseResult parsed =
                        VocabularyImport.readTolerant(new BufferedInputStream(raw));
                int newWords = 0;
                int existingWords = 0;
                int newLinks = 0;
                int existingLinks = 0;
                List<String> samples = new ArrayList<>();
                for (ImportWord entry : parsed.words) {
                    Long id = wordDao.findWordIdByText(entry.word);
                    boolean isNew = id == null;
                    if (isNew) {
                        newWords++;
                        newLinks++;
                    } else {
                        existingWords++;
                        if (packDao.countLinkSync(packId, id) == 0) {
                            newLinks++;
                        } else {
                            existingLinks++;
                        }
                    }
                    if (samples.size() < 5) {
                        String meaning = entry.senses.get(0).pos + " " + entry.senses.get(0).meaningZh;
                        samples.add(entry.word + " · " + meaning + (isNew ? "（新增）" : "（已存在）"));
                    }
                }
                result.postValue(Resource.success(new ImportPreview(packId, parsed, newWords,
                        existingWords, newLinks, existingLinks, samples)));
            } catch (Exception error) {
                String detail = error instanceof IllegalArgumentException
                        ? error.getMessage() : "请检查文件内容";
                result.postValue(Resource.error("无法预览：" + detail, null));
            }
        });
        return result;
    }

    private void importWordsSync(String packId, List<ImportWord> words) {
        List<PackWordEntity> links = new ArrayList<>();
        long importedAt = System.currentTimeMillis();
        String dataVersion = "user-import-" + importedAt;
        for (ImportWord entry : words) {
            Long id = wordDao.findWordIdByText(entry.word);
            if (id == null) {
                WordEntity word = new WordEntity(entry.word, entry.usPhonetic, entry.ukPhonetic,
                        entry.rootAffix, entry.cefr, 10000);
                // Provenance is stamped at creation time: a user file is not a licensed lexicon.
                word.source = "USER_IMPORT";
                word.verificationStatus = "USER_PROVIDED";
                word.importedAt = importedAt;
                word.dataVersion = dataVersion;
                id = wordDao.insertWord(word);
            }
            WordDetailPojo detail = wordDao.getWordDetailSync(id);
            Set<List<String>> senses = new HashSet<>();
            for (WordSenseEntity existing : detail.senses) {
                senses.add(Arrays.asList(existing.pos, existing.meaningZh));
            }
            int order = detail.senses.stream().mapToInt(sense -> sense.senseOrder).max().orElse(0);
            for (ImportSense sense : entry.senses) {
                if (senses.add(Arrays.asList(sense.pos, sense.meaningZh))) {
                    wordDao.insertSense(new WordSenseEntity(id, sense.pos, sense.meaningZh, sense.meaningEn,
                            null, null, null, ++order));
                }
            }
            links.add(new PackWordEntity(packId, id, 1, null, 1));
        }
        packDao.insertPackWords(links);
        packDao.refreshPackSize(packId);
    }

    /**
     * Creates an empty user pack so imported words have somewhere to live. The id is generated,
     * never derived from the display name, so two packs may share a name without colliding.
     */
    public void createCustomPack(String name, java.util.function.Consumer<String> onCreated) {
        executors.diskIO().execute(() -> {
            String trimmed = name == null ? "" : name.trim();
            String createdId = null;
            if (!trimmed.isEmpty()) {
                createdId = "CUSTOM_" + UUID.randomUUID().toString()
                        .substring(0, 8).toUpperCase(java.util.Locale.ROOT);
                VocabularyPackEntity pack = new VocabularyPackEntity(createdId, createdId,
                        trimmed, "用户自定义词包", 0, 1);
                pack.packOrigin = "USER_CUSTOM";
                pack.source = "USER_IMPORT";
                pack.verificationStatus = "USER_PROVIDED";
                pack.importedAt = System.currentTimeMillis();
                packDao.insertPacks(java.util.Collections.singletonList(pack));
            }
            String result = createdId;
            executors.mainThread().execute(() -> onCreated.accept(result));
        });
    }

    static class ImportWord {        String word;
        String cefr;
        @SerializedName("us_phonetic") String usPhonetic;
        @SerializedName("uk_phonetic") String ukPhonetic;
        @SerializedName("root_affix") String rootAffix;
        List<ImportSense> senses;
    }

    static class ImportSense {
        String pos;
        @SerializedName("meaning_zh") String meaningZh;
        @SerializedName("meaning_en") String meaningEn;
    }

    public LiveData<WordDetailPojo> observeWordDetail(long wordId) {
        return wordDao.observeWordDetail(wordId);
    }

    public void lookupLocal(String word, java.util.function.Consumer<WordDetailPojo> onResult) {
        executors.diskIO().execute(() -> {
            Long wordId = wordDao.findWordIdByText(com.myapp.myapplication.core.learn.LearnContent.query(word));
            WordDetailPojo detail = wordId == null ? null : wordDao.getWordDetailSync(wordId);
            executors.mainThread().execute(() -> onResult.accept(detail));
        });
    }

    public LiveData<UserWordProgressEntity> observeProgress(long wordId, String packId) {
        return progressDao.observeProgress(wordId, packId);
    }

    public LiveData<Integer> observeWordbookCount() {
        return progressDao.observeWordbookCount();
    }

    public void collectReadingWords(java.util.List<Long> ids,String packId,Runnable saved) {
        executors.diskIO().execute(()->{
            for(long id:ids){
                var p=getOrCreateProgressSync(id,packId);
                if(p.isInWordbook)continue;
                p.isInWordbook=true;
                p.syncStatus=1;
                p.updatedAt=System.currentTimeMillis();
                progressDao.upsert(p);
            }
            executors.mainThread().execute(saved);
        });
    }

    public void toggleWordbook(long wordId, String packId) {
        executors.diskIO().execute(() -> {
            UserWordProgressEntity progress = getOrCreateProgressSync(wordId, packId);
            progress.isInWordbook = !progress.isInWordbook;
            progress.syncStatus = 1;
            progress.updatedAt = System.currentTimeMillis();
            progressDao.upsert(progress);
        });
    }

    public void toggleFavorite(long wordId, String packId) {
        executors.diskIO().execute(() -> {
            UserWordProgressEntity progress = getOrCreateProgressSync(wordId, packId);
            progress.isFavorite = !progress.isFavorite;
            progress.syncStatus = 1;
            progress.updatedAt = System.currentTimeMillis();
            progressDao.upsert(progress);
        });
    }

    public void updateMasteryLevel(long wordId, String packId, int masteryLevel) {
        executors.diskIO().execute(() -> {
            UserWordProgressEntity progress = getOrCreateProgressSync(wordId, packId);
            progress.masteryLevel = Math.max(0, Math.min(5, masteryLevel));
            progress.syncStatus = 1;
            progress.updatedAt = System.currentTimeMillis();
            progressDao.upsert(progress);
        });
    }

    public LiveData<List<WordCollectionEntity>> observeAllCollections() {
        return collectionDao.observeAllCollections();
    }

    public LiveData<List<Long>> observeCollectionIdsForWord(long wordId) {
        return collectionDao.observeCollectionIdsForWord(wordId);
    }

    public void createCollection(String name, String description) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        executors.diskIO().execute(() ->
                collectionDao.insertCollection(new WordCollectionEntity(
                        name.trim(),
                        description == null ? "" : description.trim(),
                        System.currentTimeMillis()
                ))
        );
    }

    public void toggleWordInCollection(long collectionId, long wordId, boolean add) {
        executors.diskIO().execute(() -> {
            if (add) {
                collectionDao.addWordToCollection(new WordCollectionItemEntity(
                        collectionId, wordId, System.currentTimeMillis()
                ));
            } else {
                collectionDao.removeWordFromCollection(collectionId, wordId);
            }
        });
    }

    private UserWordProgressEntity getOrCreateProgressSync(long wordId, String packId) {
        String resolvedPack = (packId == null || packId.isEmpty()) ? "CET4" : packId;
        UserWordProgressEntity existing = progressDao.getProgressSync(wordId, resolvedPack);
        if (existing != null) {
            return existing;
        }
        long now = System.currentTimeMillis();
        return new UserWordProgressEntity(
                UUID.randomUUID().toString(),
                wordId,
                resolvedPack,
                false,
                false,
                0,
                UserWordProgressEntity.STATE_NEW,
                5.0,
                0.0,
                0,
                0,
                0L,
                now,
                1,
                now
        );
    }
}

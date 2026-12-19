package com.myapp.myapplication.data.repository;

import android.content.Context;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.myapp.myapplication.core.clip.ClipLibrary;
import com.myapp.myapplication.core.clip.ClipProgress;
import com.myapp.myapplication.core.clip.ClipWord;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.data.remote.dto.AiDtos;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Everything the clip feature needs from disk: the packaged library, the per-account progress
 * record, dictionary lookups and "add to wordbook".
 *
 * <p>All methods except {@link #library(Context)} are safe to call from a background thread.
 */
public final class ClipStore {

    private final AppDatabase database;
    private final AIRepository ai;
    private final Gson gson = new Gson();
    private ClipLibrary cachedLibrary;
    public ClipProgress progress;

    public ClipStore(AppDatabase database, AIRepository ai) {
        this.database = database;
        this.ai = ai;
        loadProgress();
    }

    private void loadProgress() {
        String json = null;
        try {
            var record = database.userSettingDao().getByKeySync(ClipProgress.KEY);
            if (record != null) json = record.value;
        } catch (RuntimeException ignored) {
            // A damaged row must not block the whole feature.
        }
        if (json != null && !json.trim().isEmpty()) {
            try {
                ClipProgress parsed = gson.fromJson(json, ClipProgress.class);
                if (parsed != null && parsed.clips != null) {
                    progress = parsed;
                }
            } catch (JsonSyntaxException ignored) {
                // Fall through to a fresh record; the next save overwrites the broken JSON.
            }
        }
        if (progress == null) progress = new ClipProgress();
    }

    public ClipLibrary library(Context context) {
        if (cachedLibrary != null) return cachedLibrary;
        StringBuilder json = new StringBuilder();
        try (var reader = new java.io.BufferedReader(new InputStreamReader(
                context.getAssets().open("clips/clips.json"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) json.append(line).append('\n');
        } catch (IOException error) {
            throw new IllegalStateException("读取片段库失败：" + error.getMessage(), error);
        }
        try {
            cachedLibrary = ClipLibrary.parse(json.toString());
            return cachedLibrary;
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("片段库无效：" + error.getMessage(), error);
        }
    }

    public void save() {
        database.userSettingDao().upsert(new UserSettingEntity(ClipProgress.KEY,
                gson.toJson(progress), System.currentTimeMillis()));
    }

    public String activePack() {
        var plan = database.learningPlanDao().getPlanSync();
        return plan == null || plan.activePackId == null ? "KAOYAN_1" : plan.activePackId;
    }

    /** Dictionary entry for a subtitle token, with a few conservative suffix retries. */
    public WordDetailPojo lookup(String token) {
        String word = clean(token);
        if (word.isEmpty()) return null;
        Long id = database.wordDao().findWordIdByText(word);
        for (String candidate : lemmas(word)) {
            if (id != null) break;
            id = database.wordDao().findWordIdByText(candidate);
        }
        return id == null ? null : database.wordDao().getWordDetailSync(id);
    }

    public static String clean(String token) {
        return token == null ? "" : token.toLowerCase(Locale.ROOT)
                .replaceAll("^[^a-z]+", "").replaceAll("[^a-z'\\-]+$", "");
    }

    static List<String> lemmas(String word) {
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        if (word.length() > 4) {
            if (word.endsWith("ies")) list.add(word.substring(0, word.length() - 3) + "y");
            if (word.endsWith("ied")) list.add(word.substring(0, word.length() - 3) + "y");
            if (word.endsWith("ing")) {
                String stem = word.substring(0, word.length() - 3);
                list.add(stem);
                list.add(stem + "e");
                if (stem.length() > 2 && stem.charAt(stem.length() - 1) == stem.charAt(stem.length() - 2))
                    list.add(stem.substring(0, stem.length() - 1));
            }
            if (word.endsWith("ed")) {
                String stem = word.substring(0, word.length() - 2);
                list.add(stem);
                list.add(stem + "e");
                if (word.endsWith("ied")) list.add(word.substring(0, word.length() - 3) + "y");
            }
            if (word.endsWith("es")) list.add(word.substring(0, word.length() - 2));
            if (word.endsWith("s") && !word.endsWith("ss")) list.add(word.substring(0, word.length() - 1));
        }
        if (word.endsWith("'s")) list.add(word.substring(0, word.length() - 2));
        return list;
    }

    /**
     * Adds one subtitle word to the selected pack's wordbook. The clip gloss is stored as the
     * first sense so a word the bundled lexicon has never seen still shows a usable meaning.
     */
    public void keepWord(String clipId, ClipWord word, String surface, Consumer<Boolean> done) {
        String pack = activePack();
        AiDtos.ContextAnalysisItem item = new AiDtos.ContextAnalysisItem();
        item.word = clean(surface);
        if (item.word.isEmpty()) item.word = clean(word.w);
        item.pos = word.pos == null ? "—" : word.pos;
        item.contextMeaningZh = word.zh == null ? "待补充释义" : word.zh;
        ai.saveConfirmedOcrWordsToWordbook(List.of(item), pack, () -> {
            progress.keep(clipId, word.w);
            save();
            done.accept(true);
        });
    }
}

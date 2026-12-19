package com.myapp.myapplication.data.repository;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fills the on-device picture cache for the whole wordbook, a few words per network call.
 *
 * <p>The wordbook has thousands of headwords and the server can only answer one picture at a
 * time, so the app downloads them in the background instead of shipping a huge APK. The cursor
 * lives in {@code user_settings} (same place as the other study switches), so stopping the app
 * mid-run and coming back later resumes where it left off. Words that already have a file are
 * skipped without touching the network.</p>
 */
public final class SceneImageWarmup {

    /** Where the run stopped, so a later session continues instead of restarting. */
    public static final String KEY_CURSOR = "scene.warm.cursor.v1";

    public interface Listener {
        void onWarmProgress(int cached, int total, boolean running);
    }

    private static final String[] SKIP_POS = {"art", "prep", "conj", "pron", "aux", "int",
            "num", "det", "modal", "abbr"};

    private final Context context;
    private final AppDatabase database;
    private final AppExecutors executors;
    private final SceneImageRepository images;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile int cached, total;

    public SceneImageWarmup(Context context, AppDatabase database, AppExecutors executors,
                            SceneImageRepository images) {
        this.context = context.getApplicationContext();
        this.database = database;
        this.executors = executors;
        this.images = images;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public boolean running() {
        return running;
    }

    public int cached() {
        return cached;
    }

    public int total() {
        return total;
    }

    /** Counts what is already on disk; cheap enough to call whenever the screen opens. */
    public void refreshCounts() {
        executors.diskIO().execute(() -> {
            List<Row> rows = lexicon();
            total = rows.size();
            int have = 0;
            for (Row row : rows) if (images.cached(row.word, row.meaning, 0)) have++;
            cached = have;
            notifyListeners();
        });
    }

    public void start() {
        if (running) return;
        running = true;
        stopRequested = false;
        notifyListeners();
        executors.networkIO().execute(this::loop);
    }

    public void pause() {
        stopRequested = true;
    }

    private void loop() {
        List<Row> rows;
        try {
            rows = lexicon();
        } catch (RuntimeException error) {
            running = false;
            notifyListeners();
            return;
        }
        total = rows.size();
        int cursor = Math.min(rows.size(), (int) Math.max(0, readCursor()));
        // 1.7.0 never reset `cached` here, so the progress label could exceed its total.
        int already = 0;
        for (int i = 0; i < cursor; i++) {
            if (images.cached(rows.get(i).word, 0, 0)) already++;
        }
        cached = already;
        int misses = 0;
        int sinceSave = 0;
        for (int i = cursor; i < rows.size(); i++) {
            if (stopRequested || Thread.currentThread().isInterrupted()) break;
            Row row = rows.get(i);
            if (images.cached(row.word, row.meaning, 0)) {
                cached++;
                continue;
            }
            SceneImageRepository.Art art = images.loadBlocking(row.word, row.meaning,
                    row.scene, row.sentence, 0);
            if (art == null) {
                // A short outage should not burn the rest of the book; a long one stops the run.
                if (++misses >= 8) {
                    cursor = i;
                    break;
                }
                continue;
            }
            misses = 0;
            cached++;
            cursor = i + 1;
            if (++sinceSave >= 5) {
                sinceSave = 0;
                saveCursor(cursor);
                notifyListeners();
            }
        }
        saveCursor(cursor);
        running = false;
        stopRequested = false;
        notifyListeners();
    }

    /** One row per picturable headword: what to search, and the scene used for generation. */
    private static final class Row {
        final String word, meaning, scene, sentence;

        Row(String word, String meaning, String scene, String sentence) {
            this.word = word;
            this.meaning = meaning;
            this.scene = scene;
            this.sentence = sentence;
        }
    }

    private List<Row> lexicon() {
        List<Row> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("lexicon/words.jsonl"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    JsonArray node = JsonParser.parseString(line).getAsJsonArray();
                    if (node.size() < 4 || !node.get(3).isJsonArray()) continue;
                    JsonArray senses = node.get(3).getAsJsonArray();
                    if (senses.size() == 0) continue;
                    JsonArray first = senses.get(0).getAsJsonArray();
                    String pos = first.get(0).getAsString().toLowerCase(java.util.Locale.ROOT);
                    String meaning = first.get(1).getAsString();
                    if (skipped(pos) || meaning.isEmpty() || meaning.contains("待补充释义")) continue;
                    String word = node.get(0).getAsString();
                    rows.add(new Row(word, meaning, "生活场景", ""));
                } catch (RuntimeException malformed) {
                    // A single broken line must not abort the whole warm-up.
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("无法读取内置词库", error);
        }
        return rows;
    }

    private static boolean skipped(String pos) {
        for (String prefix : SKIP_POS) if (pos.startsWith(prefix)) return true;
        return false;
    }

    private long readCursor() {
        try {
            var record = database.userSettingDao().getByKeySync(KEY_CURSOR);
            return record == null || record.value == null ? 0 : Long.parseLong(record.value.trim());
        } catch (RuntimeException error) {
            return 0;
        }
    }

    private void saveCursor(int cursor) {
        try {
            database.userSettingDao().upsert(new UserSettingEntity(KEY_CURSOR,
                    String.valueOf(cursor), System.currentTimeMillis()));
        } catch (RuntimeException ignored) {
            // Losing the cursor only costs a wasted re-check of files that already exist.
        }
    }

    /** Test hook: how many picture files the cache currently holds. */
    int filesOnDisk() {
        File[] files = new File(context.getFilesDir(), "scene-images")
                .listFiles((dir, name) -> name.endsWith(".img"));
        return files == null ? 0 : files.length;
    }

    private void notifyListeners() {
        int have = cached, all = total;
        boolean busy = running;
        executors.mainThread().execute(() -> {
            for (Listener listener : listeners) listener.onWarmProgress(have, all, busy);
        });
    }
}

package com.myapp.myapplication.data.repository;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.gson.Gson;
import com.myapp.myapplication.core.ai.SceneAssetKey;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.SceneImageDtos;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * One picture per word sense for the picture-memory practice.
 *
 * <p>Every surface — the prefetch job, the word card and (later) the dictionary — asks for the
 * same {@link SceneAssetKey}, so a picture downloaded once is never fetched twice. The server
 * refuses with HTTP 409 when a word has no further picture, which the card reports honestly
 * instead of showing the previous one again.</p>
 */
public final class SceneImageRepository {

    /** Whatever the backend answered, decoded and ready to draw. */
    public static final class Art {
        public final Bitmap bitmap;
        public final String credit;      // "图片：作者｜CC BY-SA 4.0" or "AI 生成配图"
        public final String provider;    // search | generate
        public final String sourceUrl;
        public final String auditStatus; // APPROVED | REVIEW_REQUIRED
        public final int sense;

        Art(Bitmap bitmap, String credit, String provider, String sourceUrl,
            String auditStatus, int sense) {
            this.bitmap = bitmap;
            this.credit = credit;
            this.provider = provider;
            this.sourceUrl = sourceUrl;
            this.auditStatus = auditStatus;
            this.sense = sense;
        }

        /** True when the picture was served before a human confirmed its meaning. */
        public boolean needsReview() {
            return "REVIEW_REQUIRED".equals(auditStatus);
        }
    }

    private static final int CACHE_LIMIT = 320;
    private static final int MAX_EDGE = 1280;
    private static final String PIPELINE = SceneAssetKey.PIPELINE;

    private final Context context;
    private final AppDatabase database;
    private final AppExecutors executors;
    private final Gson gson = new Gson();

    public SceneImageRepository(Context context, AppDatabase database, AppExecutors executors) {
        this.context = context.getApplicationContext();
        this.database = database;
        this.executors = executors;
    }

    public void load(String word, String meaningZh, String sceneZh, String sentence,
                     int variant, Consumer<Art> done) {
        load(word, 0, meaningZh, sceneZh, sentence, variant, done, notice -> { });
    }

    /**
     * Loads the picture for one word sense. {@code done} always runs on the main thread and
     * gets {@code null} when no picture could be produced; {@code notice} carries the reason
     * for the user ("没有更多合适的配图了").
     */
    public void load(String word, int sense, String meaningZh, String sceneZh, String sentence,
                     int variant, Consumer<Art> done, Consumer<String> notice) {
        String key = SceneAssetKey.of(word, sense, variant);
        executors.networkIO().execute(() -> {
            purgeLegacyOnce();
            Art cached = readCached(key, sense);
            if (cached != null) {
                post(done, cached);
                return;
            }
            Art fetched = null;
            String reason = null;
            try {
                fetched = fetch(word, sense, meaningZh, sceneZh, sentence, variant, key);
            } catch (NoMorePicturesException noMore) {
                reason = "没有更多合适的配图了";
            } catch (IOException refused) {
                // A 401/纪元不匹配会在发请求前就抛出；把真实原因说出来，别让用户去查网络。
                android.util.Log.w("SceneImage", "fetch " + word + " refused: " + refused, refused);
                String message = refused.getMessage();
                if (message != null && message.contains("会话")) reason = message;
            } catch (Exception ignored) {
                // Offline or server refused: the curated illustration stays on screen.
                android.util.Log.w("SceneImage", "fetch " + word + " failed: " + ignored, ignored);
            }
            post(done, fetched);
            if (fetched == null && reason != null) post(notice, reason);
        });
    }

    /** True when this exact word + sense + variant already sits in the on-device cache. */
    public boolean cached(String word, String meaningZh, int variant) {
        return new File(cacheDir(), SceneAssetKey.of(word, 0, variant) + ".img").isFile();
    }

    public boolean cached(String word, int sense, int variant) {
        return new File(cacheDir(), SceneAssetKey.of(word, sense, variant) + ".img").isFile();
    }

    /** Blocking variant for the background warm-up; never call this on the main thread. */
    public Art loadBlocking(String word, String meaningZh, String sceneZh, String sentence,
                            int variant) {
        return loadBlocking(word, 0, meaningZh, sceneZh, sentence, variant);
    }

    public Art loadBlocking(String word, int sense, String meaningZh, String sceneZh,
                            String sentence, int variant) {
        purgeLegacyOnce();
        String key = SceneAssetKey.of(word, sense, variant);
        Art cached = readCached(key, sense);
        if (cached != null) return cached;
        try {
            return fetch(word, sense, meaningZh, sceneZh, sentence, variant, key);
        } catch (Exception error) {
            return null;
        }
    }

    private Art fetch(String word, int sense, String meaningZh, String sceneZh, String sentence,
                      int variant, String key) throws IOException {
        WordFlowApiService api = RetrofitClient.createService(database.userSettingDao(),
                WordFlowApiService.class);
        Response<ApiResponse<SceneImageDtos.Meta>> response = api
                .sceneImage(word, safe(meaningZh), safe(sceneZh), safe(sentence), variant, sense)
                .execute();
        if (response.code() == 409) throw new NoMorePicturesException();
        SceneImageDtos.Meta meta = response.body() == null ? null : response.body().data;
        if (!response.isSuccessful() || meta == null || meta.key == null) return null;
        if (!key.equals(meta.key)) {
            // The server keys on the same semantic id; a mismatch would poison the cache.
            return null;
        }

        Response<ResponseBody> file = api.sceneImageFile(meta.key).execute();
        if (!file.isSuccessful() || file.body() == null) return null;
        byte[] bytes;
        try (ResponseBody body = file.body()) {
            bytes = body.bytes();
        }
        if (bytes.length < 4096) return null;
        Bitmap bitmap = decode(bytes);
        if (bitmap == null) return null;

        File dir = cacheDir();
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        try (FileOutputStream output = new FileOutputStream(new File(dir, key + ".img"))) {
            output.write(bytes);
        }
        Store store = new Store();
        store.pipeline = PIPELINE;
        store.assetId = meta.assetId == null ? key : meta.assetId;
        store.word = word;
        store.sense = sense;
        store.slot = meta.slot;
        store.credit = meta.attribution;
        store.provider = meta.provider;
        store.providerName = meta.providerName;
        store.license = meta.license;
        store.author = meta.author;
        store.sourceUrl = meta.sourceUrl;
        store.auditStatus = meta.auditStatus;
        store.at = System.currentTimeMillis();
        try {
            java.nio.file.Files.write(new File(dir, key + ".json").toPath(),
                    gson.toJson(store).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // The picture is still usable; only the credit line would be lost.
        }
        trim(dir);
        return new Art(bitmap, meta.attribution, meta.provider, meta.sourceUrl,
                meta.auditStatus, sense);
    }

    private Art readCached(String key, int sense) {
        File dir = cacheDir();
        File image = new File(dir, key + ".img");
        if (!image.isFile()) return null;
        byte[] bytes;
        try {
            bytes = java.nio.file.Files.readAllBytes(image.toPath());
        } catch (IOException error) {
            return null;
        }
        Bitmap bitmap = decode(bytes);
        if (bitmap == null) {
            image.delete();
            return null;
        }
        Store store = readStore(key);
        image.setLastModified(System.currentTimeMillis());
        return new Art(bitmap, store == null ? "本地缓存配图" : store.credit,
                store == null ? "search" : store.provider,
                store == null ? null : store.sourceUrl,
                store == null ? "APPROVED" : store.auditStatus, sense);
    }

    private Store readStore(String key) {
        File sidecar = new File(cacheDir(), key + ".json");
        if (!sidecar.isFile()) return null;
        try {
            return gson.fromJson(new String(java.nio.file.Files.readAllBytes(sidecar.toPath()),
                    StandardCharsets.UTF_8), Store.class);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static Bitmap decode(byte[] bytes) {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, probe);
        if (probe.outWidth <= 0 || probe.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = Math.max(1, Math.max(probe.outWidth, probe.outHeight) / MAX_EDGE);
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private File cacheDir() {
        return new File(context.getFilesDir(), "scene-images");
    }

    /**
     * 1.7.0 named files after the page text. Those entries can never be hit again, and they
     * would keep a wrong picture alive after the audit, so they are removed once.
     */
    private void purgeLegacyOnce() {
        if (purged) return;
        synchronized (SceneImageRepository.class) {
            if (purged) return;
            File dir = cacheDir();
            File[] images = dir.listFiles((folder, name) -> name.endsWith(".img"));
            if (images != null) {
                for (File image : images) {
                    String key = image.getName().replace(".img", "");
                    Store store = readStore(key);
                    if (store == null || store.pipeline == null || !PIPELINE.equals(store.pipeline)) {
                        image.delete();
                        new File(dir, key + ".json").delete();
                    }
                }
            }
            purged = true;
        }
    }

    private static volatile boolean purged = false;

    /** Keeps the newest {@link #CACHE_LIMIT} pictures; a word re-opened later re-downloads. */
    private static void trim(File dir) {
        File[] files = dir.listFiles((folder, name) -> name.endsWith(".img"));
        if (files == null || files.length <= CACHE_LIMIT) return;
        List<File> sorted = new ArrayList<>(Arrays.asList(files));
        sorted.sort(Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < sorted.size() - CACHE_LIMIT; i++) {
            File image = sorted.get(i);
            image.delete();
            new File(dir, image.getName().replace(".img", ".json")).delete();
        }
    }

    private static String safe(String text) {
        return text == null ? "" : text;
    }

    private <T> void post(Consumer<T> done, T value) {
        executors.mainThread().execute(() -> done.accept(value));
    }

    /** The server said this word has no further picture: never replay the previous one. */
    static final class NoMorePicturesException extends IOException {
    }

    /** Sidecar next to each picture: who took it, under which licence, from where. */
    private static final class Store {
        String credit, provider, providerName, license, author, sourceUrl, word;
        String pipeline, assetId, auditStatus;
        int sense, slot;
        long at;
    }
}

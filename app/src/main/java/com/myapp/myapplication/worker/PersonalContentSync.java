package com.myapp.myapplication.worker;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import retrofit2.Response;

/**
 * P16 / P1-1: two-way sync of the account's 句库 (saved sentences) and 笔记 (word notes).
 *
 * <p>The run is strictly "push, then pull":</p>
 * <ol>
 *   <li><b>Push</b> — rows with {@code sync_status = 0} go up with PUT /api/v1/sentences and
 *       /api/v1/notes; a row is flipped to {@code sync_status = 1} only when its timestamp has not
 *       moved meanwhile. Local hard deletes were remembered in a pending-delete queue (stored in
 *       user_settings, so no Room schema change) and are replayed with DELETE; a 404 means the
 *       cloud copy is already gone and counts as done.</li>
 *   <li><b>Pull</b> — GET /api/v1/sentences?include_deleted=true and the notes twin are merged
 *       into the local tables. Cloud tombstones ({@code deleted_at > 0}) delete the local copy,
 *       cloud edits overwrite older local copies, and a local row that is still dirty and newer
 *       than the cloud copy is left alone for the next push. Anything written by the merge is
 *       stored as {@code sync_status = 1}, so a pull can never re-queue an upload (no echo loop).</li>
 * </ol>
 *
 * <p>Row ids are created once on the device (UUID, see WordDetailActivity) and persisted, so the
 * PUTs are idempotent per id and re-running a sync never duplicates a sentence or a note.</p>
 */
public final class PersonalContentSync {

    public static final String PENDING_SENTENCE_DELETES = "sync.pendingDeletes.sentences";
    public static final String PENDING_NOTE_DELETES = "sync.pendingDeletes.notes";
    /** user_settings keys written by the last run (read by {@link #lastSyncStatus}). */
    public static final String KEY_LAST_RUN_AT = "sync.personal.lastRunAt";
    public static final String KEY_LAST_STATUS = "sync.personal.lastStatus";
    public static final String KEY_LAST_ERROR = "sync.personal.lastError";
    public static final String STATUS_OK = "ok";
    /** Pseudo status recorded when the device could not reach the server at all. */
    public static final int STATUS_NETWORK_ERROR = 599;

    private static final int PAGE = 100;
    private static final int MAX_PAGES = 8;
    private static final int HTTP_OK = 200;
    private static final Gson GSON = new Gson();
    private static final Type ID_LIST = new TypeToken<List<String>>() {}.getType();

    private PersonalContentSync() {
    }

    /**
     * Read-only snapshot for the UI: when the last run happened, whether it worked, and how much
     * is still waiting to be uploaded or tombstoned.
     */
    public static final class SyncStatus {

        public final long lastRunAt;
        public final String lastStatus;
        public final String lastError;
        public final int pendingSentenceDeletes;
        public final int pendingNoteDeletes;
        public final int pendingLocalRows;

        SyncStatus(long lastRunAt, String lastStatus, String lastError,
                   int pendingSentenceDeletes, int pendingNoteDeletes, int pendingLocalRows) {
            this.lastRunAt = lastRunAt;
            this.lastStatus = lastStatus == null ? "" : lastStatus;
            this.lastError = lastError == null ? "" : lastError;
            this.pendingSentenceDeletes = pendingSentenceDeletes;
            this.pendingNoteDeletes = pendingNoteDeletes;
            this.pendingLocalRows = pendingLocalRows;
        }

        /** True until the first completed run has been recorded. */
        public boolean neverSynced() {
            return lastRunAt <= 0L || lastStatus.isEmpty();
        }

        public boolean lastRunOk() {
            return STATUS_OK.equals(lastStatus);
        }

        public boolean lastRunFailed() {
            return !lastStatus.isEmpty() && !lastRunOk();
        }

        /** Dirty local rows plus queued local deletes. */
        public int pendingTotal() {
            return pendingLocalRows + pendingSentenceDeletes + pendingNoteDeletes;
        }
    }

    /** Queue a removed sentence id so the next sync can tombstone the cloud copy. */
    public static void queueSentenceDelete(AppDatabase db, String id) {
        queue(db, PENDING_SENTENCE_DELETES, id);
    }

    /** Queue a removed note id so the next sync can tombstone the cloud copy. */
    public static void queueNoteDelete(AppDatabase db, String id) {
        queue(db, PENDING_NOTE_DELETES, id);
    }

    private static void queue(AppDatabase db, String key, String id) {
        if (id == null || id.isEmpty()) return;
        db.runInTransaction(() -> {
            UserSettingEntity row = db.userSettingDao().getByKeySync(key);
            Set<String> ids = readIds(row == null ? null : row.value);
            if (ids.add(id)) {
                db.userSettingDao().upsert(new UserSettingEntity(key, GSON.toJson(new ArrayList<>(ids)),
                        System.currentTimeMillis()));
            }
        });
    }

    public static List<String> pendingDeletes(AppDatabase db, String key) {
        UserSettingEntity row = db.userSettingDao().getByKeySync(key);
        return new ArrayList<>(readIds(row == null ? null : row.value));
    }

    private static Set<String> readIds(String json) {
        Set<String> ids = new LinkedHashSet<>();
        if (json == null || json.isEmpty()) return ids;
        try {
            List<String> parsed = GSON.fromJson(json, ID_LIST);
            if (parsed != null) {
                for (String id : parsed) if (id != null && !id.isEmpty()) ids.add(id);
            }
        } catch (RuntimeException malformed) {
            // A corrupt queue must not block syncing other content.
        }
        return ids;
    }

    /**
     * Snapshot of the last run plus the current backlog, for the 句库 / 笔记 screen. Never throws:
     * a closed or not-yet-ready database simply reads as "never synced".
     */
    public static SyncStatus lastSyncStatus(AppDatabase db) {
        long lastRunAt = 0L;
        String lastStatus = "";
        String lastError = "";
        int pendingLocalRows = 0;
        int pendingSentenceDeletes = 0;
        int pendingNoteDeletes = 0;
        try {
            UserSettingEntity runAt = db.userSettingDao().getByKeySync(KEY_LAST_RUN_AT);
            lastRunAt = parseLong(runAt == null ? null : runAt.value, 0L);
            UserSettingEntity status = db.userSettingDao().getByKeySync(KEY_LAST_STATUS);
            lastStatus = status == null ? "" : status.value;
            UserSettingEntity error = db.userSettingDao().getByKeySync(KEY_LAST_ERROR);
            lastError = error == null ? "" : error.value;
            pendingLocalRows = db.savedSentenceDao().countDirtySync() + db.wordNoteDao().countDirtySync();
            pendingSentenceDeletes = readIds(valueOf(db, PENDING_SENTENCE_DELETES)).size();
            pendingNoteDeletes = readIds(valueOf(db, PENDING_NOTE_DELETES)).size();
        } catch (RuntimeException unavailable) {
            return new SyncStatus(0L, "", "", 0, 0, 0);
        }
        return new SyncStatus(lastRunAt, lastStatus, lastError,
                pendingSentenceDeletes, pendingNoteDeletes, pendingLocalRows);
    }

    private static String valueOf(AppDatabase db, String key) {
        UserSettingEntity row = db.userSettingDao().getByKeySync(key);
        return row == null ? null : row.value;
    }

    /**
     * Push dirty rows, replay pending deletes, then pull the cloud copy back down. Returns 200 when
     * everything was drained and merged, or the first HTTP/network status that should abort the run
     * (SyncWorker maps 408/429/5xx to retry and everything else to failure).
     */
    public static int run(AppDatabase db, WordFlowApiService api) throws IOException {
        try {
            int status = push(db, api);
            if (status == HTTP_OK) status = pull(db, api);
            record(db, status);
            return status;
        } catch (IOException error) {
            record(db, STATUS_NETWORK_ERROR);
            throw error;
        } catch (RuntimeException error) {
            record(db, STATUS_NETWORK_ERROR);
            throw error;
        }
    }

    // ------------------------------------------------------------------ push (device -> cloud)

    private static int push(AppDatabase db, WordFlowApiService api) throws IOException {
        for (int page = 0; page < MAX_PAGES; page++) {
            List<SavedSentenceEntity> sentences = db.savedSentenceDao().getDirtySync(PAGE);
            if (sentences.isEmpty()) break;
            for (SavedSentenceEntity s : sentences) {
                Map<String, Object> body = new HashMap<>();
                body.put("id", s.id);
                body.put("word_id", s.wordId);
                body.put("pack_id", s.packId);
                body.put("word_text", s.wordText);
                body.put("sentence_en", s.sentenceEn);
                body.put("sentence_zh", s.sentenceZh == null ? "" : s.sentenceZh);
                body.put("created_at", s.createdAt);
                Response<ApiResponse<Map<String, Object>>> resp = api.upsertSentence(body).execute();
                int failed = failure(resp);
                if (failed != 0) return failed;
                // Guarded update: a sentence re-saved during the request stays dirty for the next run.
                db.savedSentenceDao().markSyncedIfUnchanged(s.id, s.createdAt);
            }
            if (sentences.size() < PAGE) break;
        }
        for (int page = 0; page < MAX_PAGES; page++) {
            List<WordNoteEntity> notes = db.wordNoteDao().getDirtySync(PAGE);
            if (notes.isEmpty()) break;
            for (WordNoteEntity n : notes) {
                Map<String, Object> body = new HashMap<>();
                body.put("id", n.id);
                body.put("word_id", n.wordId);
                body.put("pack_id", n.packId);
                body.put("word_text", n.wordText);
                body.put("content", n.content);
                Response<ApiResponse<Map<String, Object>>> resp = api.upsertNote(body).execute();
                int failed = failure(resp);
                if (failed != 0) return failed;
                db.wordNoteDao().markSyncedIfUnchanged(n.id, n.updatedAt);
            }
            if (notes.size() < PAGE) break;
        }
        int status = flushDeletes(db, PENDING_SENTENCE_DELETES, id -> api.deleteSentence(id).execute());
        if (status != HTTP_OK) return status;
        return flushDeletes(db, PENDING_NOTE_DELETES, id -> api.deleteNote(id).execute());
    }

    private interface DeleteCall {
        Response<ApiResponse<Map<String, Object>>> execute(String id) throws IOException;
    }

    private static int flushDeletes(AppDatabase db, String key, DeleteCall call) throws IOException {
        for (String id : pendingDeletes(db, key)) {
            Response<ApiResponse<Map<String, Object>>> resp = call.execute(id);
            boolean gone = resp.code() == 404;
            if (!gone) {
                int failed = failure(resp);
                if (failed != 0) return failed;
            }
            UserSettingEntity row = db.userSettingDao().getByKeySync(key);
            Set<String> ids = readIds(row == null ? null : row.value);
            if (ids.remove(id)) {
                if (ids.isEmpty()) {
                    db.userSettingDao().upsert(new UserSettingEntity(key, "[]", System.currentTimeMillis()));
                } else {
                    db.userSettingDao().upsert(new UserSettingEntity(key, GSON.toJson(new ArrayList<>(ids)),
                            System.currentTimeMillis()));
                }
            }
        }
        return HTTP_OK;
    }

    // ------------------------------------------------------------------ pull (cloud -> device)

    private static int pull(AppDatabase db, WordFlowApiService api) throws IOException {
        Response<ApiResponse<Map<String, Object>>> sentenceResp = api.listSentences(true).execute();
        int failed = failure(sentenceResp);
        if (failed != 0) return failed;
        mergeSentences(db, items(sentenceResp));

        Response<ApiResponse<Map<String, Object>>> noteResp = api.listNotes(true).execute();
        failed = failure(noteResp);
        if (failed != 0) return failed;
        mergeNotes(db, items(noteResp));
        return HTTP_OK;
    }

    /** Extracts {@code data.items} from a list endpoint, tolerating any missing/odd shape. */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Response<ApiResponse<Map<String, Object>>> resp) {
        ApiResponse<Map<String, Object>> body = resp.body();
        if (body == null || body.data == null) return Collections.emptyList();
        Object raw = body.data.get("items");
        if (!(raw instanceof List)) return Collections.emptyList();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object element : (List<Object>) raw) {
            if (element instanceof Map) out.add((Map<String, Object>) element);
        }
        return out;
    }

    /**
     * Merge cloud sentences. A cloud row wins unless the local copy is still dirty and strictly
     * newer than the cloud row (it is then pushed by the next run). Package-private so the merge
     * rules can be exercised directly, including the "dirty row outlives the run" race window.
     */
    static void mergeSentences(AppDatabase db, List<Map<String, Object>> items) {
        if (items.isEmpty()) return;
        db.runInTransaction(() -> {
            for (Map<String, Object> item : items) {
                if (item == null) continue;
                String id = text(item.get("id"));
                if (id.isEmpty()) continue;
                long deletedAt = number(item.get("deleted_at"));
                long updatedAt = number(item.get("updated_at"));
                SavedSentenceEntity local = db.savedSentenceDao().getByIdSync(id);
                if (deletedAt > 0L) {
                    if (local == null) continue;
                    // A local copy re-saved after the cloud tombstone survives and is pushed again.
                    if (isDirtyAndNewer(local.syncStatus, local.createdAt, deletedAt)) continue;
                    db.savedSentenceDao().deleteById(id);
                    continue;
                }
                if (local != null && isDirtyAndNewer(local.syncStatus, local.createdAt, updatedAt)) continue;

                long createdAt = number(item.get("created_at"));
                if (createdAt <= 0L) createdAt = local == null ? updatedAt : local.createdAt;
                String packId = text(item.get("pack_id"));
                String wordText = text(item.get("word_text"));
                String sentenceEn = text(item.get("sentence_en"));
                String sentenceZh = item.get("sentence_zh") != null
                        ? text(item.get("sentence_zh"))
                        : (local != null && local.sentenceZh != null ? local.sentenceZh : "");
                db.savedSentenceDao().upsert(new SavedSentenceEntity(id, number(item.get("word_id")),
                        packId, wordText, sentenceEn, sentenceZh, createdAt, 1));
            }
        });
    }

    /**
     * Merge cloud notes. Notes are unique per (word_id, pack_id), so the cloud row may collide with
     * a local row that carries a different id; the local row is removed before the cloud row is
     * inserted, otherwise the unique index would reject the write. Package-private for tests.
     */
    static void mergeNotes(AppDatabase db, List<Map<String, Object>> items) {
        if (items.isEmpty()) return;
        db.runInTransaction(() -> {
            for (Map<String, Object> item : items) {
                if (item == null) continue;
                String id = text(item.get("id"));
                long wordId = number(item.get("word_id"));
                String packId = text(item.get("pack_id"));
                if (id.isEmpty() || packId.isEmpty()) continue;
                long deletedAt = number(item.get("deleted_at"));
                long updatedAt = number(item.get("updated_at"));
                WordNoteEntity byId = db.wordNoteDao().getByIdSync(id);
                WordNoteEntity byKey = db.wordNoteDao().getForWordSync(wordId, packId);
                WordNoteEntity primary = byId != null ? byId : byKey;
                WordNoteEntity secondary = byId != null && byKey != null && !byKey.id.equals(byId.id)
                        ? byKey : null;

                if (deletedAt > 0L) {
                    if (primary != null && !isDirtyAndNewer(primary.syncStatus, primary.updatedAt, deletedAt)) {
                        db.wordNoteDao().deleteById(primary.id);
                    }
                    if (secondary != null
                            && !isDirtyAndNewer(secondary.syncStatus, secondary.updatedAt, deletedAt)) {
                        db.wordNoteDao().deleteById(secondary.id);
                    }
                    continue;
                }

                if (primary != null && isDirtyAndNewer(primary.syncStatus, primary.updatedAt, updatedAt)) {
                    continue; // local edit wins; the next push carries it up
                }
                if (secondary != null) {
                    if (isDirtyAndNewer(secondary.syncStatus, secondary.updatedAt, updatedAt)) {
                        continue; // a newer local edit owns this (word, pack) slot
                    }
                    db.wordNoteDao().deleteById(secondary.id);
                }
                if (primary != null && !primary.id.equals(id)) {
                    db.wordNoteDao().deleteById(primary.id);
                }
                String wordText = text(item.get("word_text"));
                if (wordText.isEmpty() && primary != null) wordText = primary.wordText;
                long cloudUpdatedAt = updatedAt > 0L ? updatedAt
                        : primary == null ? System.currentTimeMillis() : primary.updatedAt;
                db.wordNoteDao().upsert(new WordNoteEntity(id, wordId, packId, wordText,
                        text(item.get("content")), cloudUpdatedAt, 1));
            }
        });
    }

    /** A row is protected from the cloud copy only while it is dirty and strictly newer. */
    private static boolean isDirtyAndNewer(int syncStatus, long localStamp, long cloudStamp) {
        return syncStatus == 0 && localStamp > cloudStamp;
    }

    // ------------------------------------------------------------------ run bookkeeping

    private static void record(AppDatabase db, int status) {
        long now = System.currentTimeMillis();
        boolean ok = status == HTTP_OK;
        String value = ok ? STATUS_OK : String.valueOf(status);
        String error = ok ? "" : errorText(status);
        try {
            db.userSettingDao().upsert(new UserSettingEntity(KEY_LAST_RUN_AT, String.valueOf(now), now));
            db.userSettingDao().upsert(new UserSettingEntity(KEY_LAST_STATUS, value, now));
            db.userSettingDao().upsert(new UserSettingEntity(KEY_LAST_ERROR, error, now));
        } catch (RuntimeException ignored) {
            // Status is a UI nicety: never fail a sync because it could not be recorded.
        }
    }

    /**
     * Records a failed sync when the worker gives up before reaching {@link #run}: e.g. the
     * check-in leg already failed offline, so the 句库/笔记 leg never ran and the page would
     * otherwise keep showing a stale "已同步". Only failure codes belong here (599 = unreachable).
     */
    public static void recordFailure(AppDatabase db, int status) {
        record(db, status);
    }

    /** Short human-readable reason, shown under the 句库 / 笔记 title. */
    static String errorText(int status) {
        if (status == STATUS_NETWORK_ERROR) return "网络不可用，稍后重试";
        if (status == 401 || status == 403) return "登录已过期，请重新登录";
        if (status == 408 || status == 429 || status >= 500) return "网络或服务不可用";
        if (status >= 400) return "云端未接受本次同步";
        return "同步未完成";
    }

    private static long number(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        return parseLong(value == null ? null : String.valueOf(value), 0L);
    }

    private static long parseLong(String raw, long fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException malformed) {
            return fallback;
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static int failure(Response<?> resp) {
        if (!resp.isSuccessful()) return resp.code();
        Object body = resp.body();
        if (!(body instanceof ApiResponse) || ((ApiResponse<?>) body).code != 0) return 502;
        return 0;
    }
}

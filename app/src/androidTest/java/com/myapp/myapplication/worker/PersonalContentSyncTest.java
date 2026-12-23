package com.myapp.myapplication.worker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * P16 / P1-1: two-way sync of 句库/笔记 against a recording fake API — upload, delete-tombstone
 * replay and the cloud-to-device pull (insert, overwrite, remote delete, newer-local protection).
 */
@RunWith(AndroidJUnit4.class)
public class PersonalContentSyncTest {

    @SuppressWarnings("unchecked")
    private static final class FakeApi implements InvocationHandler {
        final List<String> calls = new ArrayList<>();
        final List<Map<String, Object>> bodies = new ArrayList<>();
        /** Cloud state served by listSentences / listNotes. */
        final List<Map<String, Object>> sentenceItems = new ArrayList<>();
        final List<Map<String, Object>> noteItems = new ArrayList<>();
        /** Non-zero: every upload/delete fails with this HTTP code. */
        int failCode = 0;
        /** Non-zero: only the list (pull) endpoints fail with this HTTP code. */
        int failListCode = 0;

        WordFlowApiService proxy() {
            return (WordFlowApiService) Proxy.newProxyInstance(
                    WordFlowApiService.class.getClassLoader(),
                    new Class<?>[]{WordFlowApiService.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                if (name.equals("hashCode")) return System.identityHashCode(proxy);
                if (name.equals("equals")) return proxy == args[0];
                return "FakeApi";
            }
            String arg = args == null || args.length == 0 ? ""
                    : args[0] instanceof Map ? String.valueOf(((Map<?, ?>) args[0]).get("id"))
                    : String.valueOf(args[0]);
            calls.add(name + ":" + arg);
            boolean listCall = name.equals("listSentences") || name.equals("listNotes");
            if (listCall && failListCode != 0) {
                return call(Response.error(failListCode, errorBody()));
            }
            if (failCode != 0) return call(Response.error(failCode, errorBody()));
            if (name.equals("deleteSentence") || name.equals("deleteNote")) {
                String id = (String) args[0];
                if (id.startsWith("missing-")) return call(Response.error(404, errorBody()));
                return call(Response.success(ok(null)));
            }
            if (listCall) return call(Response.success(ok(page(name))));
            if (args != null && args.length == 1 && args[0] instanceof Map) {
                bodies.add(new HashMap<>((Map<String, Object>) args[0]));
            }
            return call(Response.success(ok(new HashMap<>())));
        }

        private Map<String, Object> page(String name) {
            List<Map<String, Object>> source = name.equals("listSentences") ? sentenceItems : noteItems;
            Map<String, Object> page = new HashMap<>();
            page.put("items", new ArrayList<>(source));
            page.put("total", source.size());
            page.put("server_time", System.currentTimeMillis());
            return page;
        }

        private static ResponseBody errorBody() {
            return ResponseBody.create("{\"code\":50000}", MediaType.parse("application/json"));
        }
    }

    /** Minimal synchronous Retrofit Call around a canned response. */
    @SuppressWarnings("unchecked")
    private static <T> retrofit2.Call<T> call(final Response<T> response) {
        return (retrofit2.Call<T>) Proxy.newProxyInstance(
                retrofit2.Call.class.getClassLoader(),
                new Class<?>[]{retrofit2.Call.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "execute": return response;
                        case "isExecuted":
                        case "isCanceled": return false;
                        case "clone": return call(response);
                        case "request": return new okhttp3.Request.Builder().url("http://localhost/").build();
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == args[0];
                        case "toString": return "StubCall";
                        default: return null;
                    }
                });
    }

    private static <T> ApiResponse<T> ok(T data) {
        ApiResponse<T> response = new ApiResponse<>();
        response.code = 0;
        response.message = "ok";
        response.data = data;
        return response;
    }

    /** One cloud sentence exactly as GET /api/v1/sentences?include_deleted=true returns it. */
    private static Map<String, Object> sentenceItem(String id, long wordId, String packId,
                                                    String wordText, String sentenceEn,
                                                    String sentenceZh, long createdAt, long updatedAt,
                                                    long deletedAt) {
        Map<String, Object> item = new HashMap<>();
        item.put("id", id);
        item.put("word_id", wordId);
        item.put("pack_id", packId);
        item.put("word_text", wordText);
        item.put("sentence_en", sentenceEn);
        item.put("sentence_zh", sentenceZh);
        item.put("created_at", createdAt);
        item.put("updated_at", updatedAt);
        item.put("deleted_at", deletedAt);
        return item;
    }

    /** One cloud note exactly as GET /api/v1/notes?include_deleted=true returns it. */
    private static Map<String, Object> noteItem(String id, long wordId, String packId, String wordText,
                                               String content, long updatedAt, long deletedAt) {
        Map<String, Object> item = new HashMap<>();
        item.put("id", id);
        item.put("word_id", wordId);
        item.put("pack_id", packId);
        item.put("word_text", wordText);
        item.put("content", content);
        item.put("updated_at", updatedAt);
        item.put("deleted_at", deletedAt);
        return item;
    }

    private AppDatabase memoryDb() {
        WordFlowApp app = ApplicationProvider.getApplicationContext();
        return Room.inMemoryDatabaseBuilder(app, AppDatabase.class).build();
    }

    @Test
    public void pushesDirtyRowsAndReplaysDeletesOnlyOnce() throws Exception {
        AppDatabase db = memoryDb();
        try {
            db.savedSentenceDao().upsert(new SavedSentenceEntity(
                    "s-1", 5L, "CET4", "address", "We must address the issue.",
                    "我们必须处理这个问题。", 1_700_000_000_000L, 0));
            db.wordNoteDao().upsert(new WordNoteEntity(
                    "n-1", 5L, "CET4", "address", "注意双写 d", 1_700_000_001_000L, 0));
            // Already gone on the server: a 404 tombstone replay still clears the local queue.
            PersonalContentSync.queueSentenceDelete(db, "missing-s-9");
            PersonalContentSync.queueNoteDelete(db, "n-9");

            FakeApi fake = new FakeApi();
            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));

            assertEquals("upsertSentence:s-1", fake.calls.get(0));
            assertEquals("upsertNote:n-1", fake.calls.get(1));
            assertEquals("deleteSentence:missing-s-9", fake.calls.get(2));
            assertEquals("deleteNote:n-9", fake.calls.get(3));
            // Push first, then one pull per table.
            assertEquals("listSentences:true", fake.calls.get(4));
            assertEquals("listNotes:true", fake.calls.get(5));
            assertEquals(6, fake.calls.size());

            Map<String, Object> sentenceBody = fake.bodies.get(0);
            assertEquals("s-1", sentenceBody.get("id"));
            assertEquals(5L, sentenceBody.get("word_id"));
            assertEquals("CET4", sentenceBody.get("pack_id"));
            assertEquals("address", sentenceBody.get("word_text"));
            assertEquals("We must address the issue.", sentenceBody.get("sentence_en"));
            assertEquals("我们必须处理这个问题。", sentenceBody.get("sentence_zh"));
            assertEquals(1_700_000_000_000L, sentenceBody.get("created_at"));
            Map<String, Object> noteBody = fake.bodies.get(1);
            assertEquals("n-1", noteBody.get("id"));
            assertEquals("注意双写 d", noteBody.get("content"));

            assertTrue("Sentence should be marked synced", db.savedSentenceDao().getDirtySync(10).isEmpty());
            assertTrue("Note should be marked synced", db.wordNoteDao().getDirtySync(10).isEmpty());
            assertTrue(PersonalContentSync.pendingDeletes(db, PersonalContentSync.PENDING_SENTENCE_DELETES).isEmpty());
            assertTrue(PersonalContentSync.pendingDeletes(db, PersonalContentSync.PENDING_NOTE_DELETES).isEmpty());

            // Nothing dirty left: a second sync only re-reads the cloud, it never re-uploads.
            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));
            assertEquals(8, fake.calls.size());
            assertEquals("listSentences:true", fake.calls.get(6));
            assertEquals("listNotes:true", fake.calls.get(7));

            PersonalContentSync.SyncStatus status = PersonalContentSync.lastSyncStatus(db);
            assertTrue(status.lastRunOk());
            assertEquals(0, status.pendingTotal());
            assertTrue(status.lastRunAt > 0L);
        } finally {
            db.close();
        }
    }

    @Test
    public void keepsRowsDirtyAndQueuedWhenServerFails() throws Exception {
        AppDatabase db = memoryDb();
        try {
            db.savedSentenceDao().upsert(new SavedSentenceEntity(
                    "s-2", 6L, "CET4", "bank", "She works at a bank.", "她在银行工作。",
                    1_700_000_002_000L, 0));
            PersonalContentSync.queueNoteDelete(db, "n-fail");

            FakeApi fake = new FakeApi();
            fake.failCode = 500;
            assertEquals(500, PersonalContentSync.run(db, fake.proxy()));
            assertEquals(1, db.savedSentenceDao().getDirtySync(10).size());
            assertEquals(0, db.savedSentenceDao().getDirtySync(10).get(0).syncStatus);
            assertFalse(PersonalContentSync.pendingDeletes(db, PersonalContentSync.PENDING_NOTE_DELETES).isEmpty());

            // A failed run must not be recorded as a success, and the local row must survive.
            PersonalContentSync.SyncStatus failed = PersonalContentSync.lastSyncStatus(db);
            assertEquals("500", failed.lastStatus);
            assertFalse(failed.lastRunOk());
            assertTrue(failed.lastRunFailed());
            assertFalse("Failure should carry a short reason", failed.lastError.isEmpty());
            assertTrue("Failed run still reports the backlog", failed.pendingTotal() >= 2);
            assertNotNull(db.savedSentenceDao().getByIdSync("s-2"));

            // Server recovers: same rows are retried and then drained, status flips back to ok.
            fake.failCode = 0;
            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));
            assertTrue(db.savedSentenceDao().getDirtySync(10).isEmpty());
            assertTrue(PersonalContentSync.pendingDeletes(db, PersonalContentSync.PENDING_NOTE_DELETES).isEmpty());
            PersonalContentSync.SyncStatus ok = PersonalContentSync.lastSyncStatus(db);
            assertTrue(ok.lastRunOk());
            assertEquals("", ok.lastError);
            assertEquals(0, ok.pendingTotal());

            // The pull leg failing is a failure too (and keeps the records intact).
            fake.failListCode = 503;
            assertEquals(503, PersonalContentSync.run(db, fake.proxy()));
            PersonalContentSync.SyncStatus pullFailed = PersonalContentSync.lastSyncStatus(db);
            assertEquals("503", pullFailed.lastStatus);
            assertEquals("网络或服务不可用", pullFailed.lastError);
            assertNotNull(db.savedSentenceDao().getByIdSync("s-2"));

            fake.failListCode = 0;
            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));
            assertTrue(PersonalContentSync.lastSyncStatus(db).lastRunOk());
        } finally {
            db.close();
        }
    }

    @Test
    public void pullsCloudRowsMarkedSyncedAndNeverEchoesThemBack() throws Exception {
        AppDatabase db = memoryDb();
        try {
            FakeApi fake = new FakeApi();
            Map<String, Object> cloudSentence = sentenceItem("cloud-s1", 7L, "CET4", "address",
                    "We must address the issue.", "我们必须处理这个问题。",
                    1_700_000_000_000L, 1_700_000_100_000L, 0L);
            // Gson maps JSON numbers to Double when the body becomes Map<String, Object>.
            cloudSentence.put("word_id", 7.0d);
            cloudSentence.put("created_at", 1_700_000_000_000.0d);
            cloudSentence.put("updated_at", 1_700_000_100_000.0d);
            cloudSentence.put("deleted_at", 0.0d);
            fake.sentenceItems.add(cloudSentence);
            fake.noteItems.add(noteItem("cloud-n1", 8L, "CET4", "address", "云端笔记",
                    1_700_000_200_000L, 0L));

            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));

            // Nothing was dirty locally: the run is pull-only (Gson hands back Double numbers).
            assertEquals(2, fake.calls.size());
            assertEquals("listSentences:true", fake.calls.get(0));
            assertEquals("listNotes:true", fake.calls.get(1));
            assertTrue(fake.bodies.isEmpty());

            List<SavedSentenceEntity> sentences = db.savedSentenceDao().listAllSync();
            assertEquals(1, sentences.size());
            SavedSentenceEntity sentence = sentences.get(0);
            assertEquals("cloud-s1", sentence.id);
            assertEquals(7L, sentence.wordId);
            assertEquals("CET4", sentence.packId);
            assertEquals("address", sentence.wordText);
            assertEquals("We must address the issue.", sentence.sentenceEn);
            assertEquals("我们必须处理这个问题。", sentence.sentenceZh);
            assertEquals(1_700_000_000_000L, sentence.createdAt);
            assertEquals(1, sentence.syncStatus);

            List<WordNoteEntity> notes = db.wordNoteDao().listAllSync();
            assertEquals(1, notes.size());
            WordNoteEntity note = notes.get(0);
            assertEquals("cloud-n1", note.id);
            assertEquals(8L, note.wordId);
            assertEquals("云端笔记", note.content);
            assertEquals(1_700_000_200_000L, note.updatedAt);
            assertEquals(1, note.syncStatus);

            // Second run with the very same cloud data: still nothing to upload, no duplicates.
            FakeApi second = new FakeApi();
            second.sentenceItems.addAll(fake.sentenceItems);
            second.noteItems.addAll(fake.noteItems);
            assertEquals(200, PersonalContentSync.run(db, second.proxy()));
            for (String call : second.calls) {
                assertTrue("Pull must not re-upload: " + call, call.startsWith("list"));
            }
            assertEquals(1, db.savedSentenceDao().listAllSync().size());
            assertEquals(1, db.wordNoteDao().listAllSync().size());
        } finally {
            db.close();
        }
    }

    @Test
    public void appliesCloudDeleteAndCloudEditToSyncedLocalRows() throws Exception {
        AppDatabase db = memoryDb();
        try {
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-gone", 1L, "CET4", "bank",
                    "She works at a bank.", "她在银行工作。", 1_700_000_000_000L, 1));
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-edit", 2L, "CET4", "address",
                    "old english", "旧中文", 1_700_000_000_000L, 1));
            db.wordNoteDao().upsert(new WordNoteEntity("n-gone", 11L, "CET4", "bank",
                    "要被删掉的笔记", 1_700_000_000_000L, 1));
            db.wordNoteDao().upsert(new WordNoteEntity("n-edit", 12L, "CET4", "address",
                    "旧笔记", 1_700_000_000_000L, 1));

            FakeApi fake = new FakeApi();
            // Deleted from the Web portal, and edited there afterwards.
            fake.sentenceItems.add(sentenceItem("s-gone", 1L, "CET4", "bank",
                    "She works at a bank.", "她在银行工作。", 1_700_000_000_000L,
                    1_700_000_500_000L, 1_700_000_500_000L));
            fake.sentenceItems.add(sentenceItem("s-edit", 2L, "CET4", "address",
                    "We must address the issue.", "我们必须处理这个问题。", 1_700_000_000_000L,
                    1_700_000_600_000L, 0L));
            fake.noteItems.add(noteItem("n-gone", 11L, "CET4", "bank", "要被删掉的笔记",
                    1_700_000_500_000L, 1_700_000_500_000L));
            fake.noteItems.add(noteItem("n-edit", 12L, "CET4", "address", "云端改好的笔记",
                    1_700_000_600_000L, 0L));

            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));

            assertNull("Cloud tombstone removes the local sentence",
                    db.savedSentenceDao().getByIdSync("s-gone"));
            assertNull("Cloud tombstone removes the local note", db.wordNoteDao().getByIdSync("n-gone"));

            SavedSentenceEntity edited = db.savedSentenceDao().getByIdSync("s-edit");
            assertNotNull(edited);
            assertEquals("We must address the issue.", edited.sentenceEn);
            assertEquals("我们必须处理这个问题。", edited.sentenceZh);
            assertEquals(1, edited.syncStatus);

            WordNoteEntity editedNote = db.wordNoteDao().getByIdSync("n-edit");
            assertNotNull(editedNote);
            assertEquals("云端改好的笔记", editedNote.content);
            assertEquals(1_700_000_600_000L, editedNote.updatedAt);
            assertEquals(1, editedNote.syncStatus);

            // Already-synced rows are never re-uploaded while pulling.
            assertTrue("Synced rows must not be pushed again", fake.bodies.isEmpty());
            assertEquals("listSentences:true", fake.calls.get(0));
            assertEquals("listNotes:true", fake.calls.get(1));
            assertEquals(0, PersonalContentSync.lastSyncStatus(db).pendingTotal());
        } finally {
            db.close();
        }
    }

    @Test
    public void mergeKeepsNewerDirtyRowsAndHonoursTombstones() {
        AppDatabase db = memoryDb();
        try {
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-dirty", 1L, "CET4", "bank",
                    "local draft", "本地草稿", 9_000L, 0));
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-clean", 2L, "CET4", "address",
                    "old", "旧", 1_000L, 1));
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-resaved", 3L, "CET4", "compromise",
                    "saved again", "重新收藏", 9_000L, 0));
            db.savedSentenceDao().upsert(new SavedSentenceEntity("s-tomb", 4L, "CET4", "concern",
                    "to be tombstoned", "待删", 1_000L, 1));
            db.wordNoteDao().upsert(new WordNoteEntity("n-dirty", 11L, "CET4", "bank",
                    "本地新笔记", 9_000L, 0));

            PersonalContentSync.mergeSentences(db, Arrays.asList(
                    sentenceItem("s-dirty", 1L, "CET4", "bank", "cloud stale", "云端旧稿",
                            9_000L, 4_000L, 0L),
                    sentenceItem("s-clean", 2L, "CET4", "address", "cloud fresh", "云端新稿",
                            1_000L, 4_000L, 0L),
                    sentenceItem("s-resaved", 3L, "CET4", "compromise", "saved again", "重新收藏",
                            9_000L, 4_000L, 5_000L),
                    sentenceItem("s-tomb", 4L, "CET4", "concern", "to be tombstoned", "待删",
                            1_000L, 5_000L, 5_000L)));
            PersonalContentSync.mergeNotes(db, Arrays.asList(
                    noteItem("n-dirty", 11L, "CET4", "bank", "云端旧笔记", 4_000L, 0L)));

            // Dirty and newer: cloud must not overwrite, the row keeps waiting for its push.
            SavedSentenceEntity dirty = db.savedSentenceDao().getByIdSync("s-dirty");
            assertNotNull(dirty);
            assertEquals("local draft", dirty.sentenceEn);
            assertEquals(0, dirty.syncStatus);
            // Synced and older: cloud wins and the row stays synced (no echo upload).
            SavedSentenceEntity clean = db.savedSentenceDao().getByIdSync("s-clean");
            assertNotNull(clean);
            assertEquals("cloud fresh", clean.sentenceEn);
            assertEquals(1, clean.syncStatus);
            // Re-saved locally after the cloud tombstone: survives, still dirty.
            SavedSentenceEntity resaved = db.savedSentenceDao().getByIdSync("s-resaved");
            assertNotNull(resaved);
            assertEquals(0, resaved.syncStatus);
            // Older synced copy with a cloud tombstone: gone.
            assertNull(db.savedSentenceDao().getByIdSync("s-tomb"));

            WordNoteEntity dirtyNote = db.wordNoteDao().getByIdSync("n-dirty");
            assertNotNull(dirtyNote);
            assertEquals("本地新笔记", dirtyNote.content);
            assertEquals(0, dirtyNote.syncStatus);
        } finally {
            db.close();
        }
    }

    @Test
    public void pulledNoteReplacesLocalRowWithADifferentIdForTheSameWord() throws Exception {
        AppDatabase db = memoryDb();
        try {
            // Same (word_id, pack_id) slot, but the local row carries a different id than the cloud
            // row: the cloud row must win without tripping the unique index.
            db.wordNoteDao().upsert(new WordNoteEntity("local-id", 21L, "CET4", "address",
                    "本机旧笔记", 1_000L, 1));

            FakeApi fake = new FakeApi();
            fake.noteItems.add(noteItem("cloud-id", 21L, "CET4", "address", "云端新笔记", 4_000L, 0L));

            assertEquals(200, PersonalContentSync.run(db, fake.proxy()));

            List<WordNoteEntity> notes = db.wordNoteDao().listAllSync();
            assertEquals(1, notes.size());
            assertEquals("cloud-id", notes.get(0).id);
            assertEquals("云端新笔记", notes.get(0).content);
            assertEquals(1, notes.get(0).syncStatus);
            assertNull(db.wordNoteDao().getByIdSync("local-id"));
        } finally {
            db.close();
        }
    }
}

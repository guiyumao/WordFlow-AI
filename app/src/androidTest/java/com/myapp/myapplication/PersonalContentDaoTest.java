package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.UUID;

/**
 * 句库 / 笔记两张 v15 本地表的读写、覆盖更新与删除闭环。
 */
@RunWith(AndroidJUnit4.class)
public class PersonalContentDaoTest {

    private static final String PACK = "KAOYAN_1";
    private AppDatabase database;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        database = Room.databaseBuilder(context, AppDatabase.class,
                "personal-content-test-" + UUID.randomUUID()).build();
    }

    @After
    public void tearDown() {
        database.close();
    }

    @Test
    public void sentenceSaveListAndDeleteRoundTrip() {
        SavedSentenceEntity sentence = new SavedSentenceEntity(
                UUID.randomUUID().toString(), 1L, PACK, "address",
                "We must address the issue.", "我们必须处理这个问题。",
                System.currentTimeMillis(), 0);
        database.savedSentenceDao().upsert(sentence);

        List<SavedSentenceEntity> all = database.savedSentenceDao().listAllSync();
        assertEquals(1, all.size());
        List<SavedSentenceEntity> forWord = database.savedSentenceDao().listForWord(1L, PACK);
        assertEquals(1, forWord.size());
        assertEquals("address", forWord.get(0).wordText);

        database.savedSentenceDao().deleteById(sentence.id);
        assertTrue(database.savedSentenceDao().listAllSync().isEmpty());
    }

    @Test
    public void noteOverwritesContentForSameWordAndDeletes() {
        String noteId = UUID.randomUUID().toString();
        WordNoteEntity first = new WordNoteEntity(noteId, 1L, PACK, "compromise",
                "初次记录", System.currentTimeMillis(), 0);
        database.wordNoteDao().upsert(first);

        // 详情页保存时复用既有主键，覆盖更新内容。
        WordNoteEntity updated = new WordNoteEntity(noteId, 1L, PACK, "compromise",
                "易混：危及；损害", System.currentTimeMillis(), 0);
        database.wordNoteDao().upsert(updated);

        List<WordNoteEntity> notes = database.wordNoteDao().listAllSync();
        assertEquals(1, notes.size());
        assertEquals("易混：危及；损害", notes.get(0).content);

        database.wordNoteDao().deleteById(noteId);
        assertTrue(database.wordNoteDao().listAllSync().isEmpty());
    }
}

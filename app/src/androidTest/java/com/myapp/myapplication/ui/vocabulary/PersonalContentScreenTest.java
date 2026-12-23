package com.myapp.myapplication.ui.vocabulary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

/**
 * 句库 / 笔记浏览页：有数据时列表上方展示条数与操作提示，空态不展示该行。
 */
@RunWith(AndroidJUnit4.class)
public class PersonalContentScreenTest {

    private static View byTag(View root, String tag) {
        if (root == null) return null;
        if (tag.equals(root.getTag())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = byTag(group.getChildAt(i), tag);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView waitForCount(View root, ActivityScenario<?> scenario) {
        TextView[] holder = new TextView[1];
        for (int i = 0; i < 60 && holder[0] == null; i++) {
            SystemClock.sleep(100);
            scenario.onActivity(a -> {
                View v = byTag(a.getWindow().getDecorView(), "personal_count");
                if (v instanceof TextView && v.getVisibility() == View.VISIBLE) {
                    holder[0] = (TextView) v;
                }
            });
        }
        return holder[0];
    }

    @Test
    public void sentenceListShowsCountAndHintAndEmptyStateHidesIt() {
        WordFlowApp app = (WordFlowApp) ApplicationProvider.getApplicationContext();
        int before = app.getDatabase().savedSentenceDao().listAllSync().size();
        String id = "screen-sentence-" + UUID.randomUUID();
        app.getDatabase().savedSentenceDao().upsert(new SavedSentenceEntity(
                id, 990001L, "QA_SCREEN", "address",
                "We must address the issue.", "我们必须处理这个问题。",
                System.currentTimeMillis(), 0));
        try (ActivityScenario<PersonalContentActivity> scenario = ActivityScenario.launch(
                PersonalContentActivity.intentFor(app, PersonalContentActivity.TYPE_SENTENCE))) {
            TextView count = waitForCount(null, scenario);
            assertNotNull("Sentence list should show the count hint row", count);
            assertEquals("共 " + (before + 1) + " 句 · 点「朗读例句」听发音，长按卡片可删除",
                    count.getText().toString());
            scenario.onActivity(a -> {
                View root = a.getWindow().getDecorView();
                View status = byTag(root, "personal_sync_status");
                assertNotNull("P1-1: the sync status row must always be present", status);
                assertEquals("P1-1: the sync status row is never hidden", View.VISIBLE, status.getVisibility());
                View syncNow = byTag(root, "personal_sync_now");
                assertNotNull("P1-1: the manual sync action must always be present", syncNow);
            });
        } finally {
            app.getDatabase().savedSentenceDao().deleteById(id);
        }

        // 清空后重新进入：计数提示行必须隐藏，只留空态文案。
        int remaining = app.getDatabase().savedSentenceDao().listAllSync().size();
        if (remaining == 0) {
            try (ActivityScenario<PersonalContentActivity> scenario = ActivityScenario.launch(
                    PersonalContentActivity.intentFor(app, PersonalContentActivity.TYPE_SENTENCE))) {
                SystemClock.sleep(600);
                scenario.onActivity(a -> {
                    View root = a.getWindow().getDecorView();
                    View count = byTag(root, "personal_count");
                    assertNotNull(count);
                    assertEquals("Empty state should hide the count row", View.GONE, count.getVisibility());
                    View status = byTag(root, "personal_sync_status");
                    assertNotNull("P1-1: the sync status row is visible in the empty state too", status);
                    assertEquals(View.VISIBLE, status.getVisibility());
                });
            }
        }
    }

    @Test
    public void noteListShowsCountAndDeleteHint() {
        WordFlowApp app = (WordFlowApp) ApplicationProvider.getApplicationContext();
        int before = app.getDatabase().wordNoteDao().listAllSync().size();
        long now = System.currentTimeMillis();
        String id1 = "screen-note-a-" + UUID.randomUUID();
        String id2 = "screen-note-b-" + UUID.randomUUID();
        app.getDatabase().wordNoteDao().upsert(new WordNoteEntity(
                id1, 990002L, "QA_SCREEN", "compromise", "易混：危及；损害", now, 0));
        app.getDatabase().wordNoteDao().upsert(new WordNoteEntity(
                id2, 990003L, "QA_SCREEN", "address", "注意双写 d", now + 1000, 0));
        try (ActivityScenario<PersonalContentActivity> scenario = ActivityScenario.launch(
                PersonalContentActivity.intentFor(app, PersonalContentActivity.TYPE_NOTE))) {
            TextView count = waitForCount(null, scenario);
            assertNotNull("Note list should show the count hint row", count);
            assertEquals("共 " + (before + 2) + " 条 · 长按卡片可删除",
                    count.getText().toString());
        } finally {
            app.getDatabase().wordNoteDao().deleteById(id1);
            app.getDatabase().wordNoteDao().deleteById(id2);
        }
    }
}
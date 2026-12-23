package com.myapp.myapplication.ui.vocabulary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.data.local.entity.StudySessionEntity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * 随身听页面回归：空队列时所有控件置灰不可点；有队列时首卡渲染、释义切换、自动连读开关，
 * 以及离开页面时把停留时长写入 study_session（module LISTEN）。
 */
@RunWith(AndroidJUnit4.class)
public class AudioStudyScreenTest {

    private static final String[] CONTROLS = {
            "audio_speak_word", "audio_meaning_action", "audio_speak_example",
            "audio_prev", "audio_next", "audio_auto"
    };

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

    @Test
    public void emptyQueueHidesDeadControlsAndOffersPreviewExit() {
        Intent intent = AudioStudyActivity.intentFor(ApplicationProvider.getApplicationContext(),
                "NO_SUCH_PACK_QA", AudioStudyActivity.MODE_REVIEW);
        try (ActivityScenario<AudioStudyActivity> scenario = ActivityScenario.launch(intent)) {
            boolean[] ready = new boolean[1];
            for (int i = 0; i < 60 && !ready[0]; i++) {
                SystemClock.sleep(100);
                scenario.onActivity(a -> {
                    View empty = byTag(a.getWindow().getDecorView(), "audio_empty");
                    ready[0] = empty != null && empty.getVisibility() == View.VISIBLE;
                });
            }
            assertTrue("Empty-state hint should appear for an unknown pack", ready[0]);
            scenario.onActivity(a -> {
                View root = a.getWindow().getDecorView();
                TextView empty = (TextView) byTag(root, "audio_empty");
                assertNotNull(empty);
                assertTrue(empty.getText().toString().contains("回顾"));
                assertEquals("0 / 0",
                        ((TextView) byTag(root, "audio_progress")).getText().toString());
                assertEquals("", ((TextView) byTag(root, "audio_word")).getText().toString());
                assertEquals("Dead action row must be hidden on an empty queue",
                        View.GONE, byTag(root, "audio_actions").getVisibility());
                assertEquals("Dead navigation row must be hidden on an empty queue",
                        View.GONE, byTag(root, "audio_nav").getVisibility());
                View progressBar = byTag(root, "audio_progress_bar");
                assertNotNull("Queue progress bar should exist", progressBar);
                assertEquals("Queue progress bar must be hidden on an empty queue",
                        View.GONE, progressBar.getVisibility());
                for (String tag : CONTROLS) {
                    assertNotNull(tag + " should exist", byTag(root, tag));
                    assertFalse(tag + " must be disabled on an empty queue",
                            byTag(root, tag).isEnabled());
                }
                TextView action = (TextView) byTag(root, "audio_empty_action");
                assertNotNull("Empty state needs a way out", action);
                assertEquals(View.VISIBLE, action.getVisibility());
                assertTrue(action.isEnabled());
                assertEquals("去预习听一组 ›", action.getText().toString());
                action.performClick();
            });

            // Review empty → the CTA switches to preview. The unknown pack is empty in both
            // modes, so the title flips and the CTA turns into "back to the word list".
            boolean[] switched = new boolean[1];
            for (int i = 0; i < 60 && !switched[0]; i++) {
                SystemClock.sleep(100);
                scenario.onActivity(a -> {
                    TextView title = (TextView) byTag(a.getWindow().getDecorView(), "audio_title");
                    switched[0] = title != null
                            && "随身听 · 预习".equals(title.getText().toString());
                });
            }
            assertTrue("CTA should switch the empty review screen to preview", switched[0]);
            boolean[] finishing = new boolean[1];
            scenario.onActivity(a -> {
                View root = a.getWindow().getDecorView();
                TextView empty = (TextView) byTag(root, "audio_empty");
                assertTrue("Empty copy should now describe the preview queue",
                        empty.getText().toString().contains("预习"));
                TextView action = (TextView) byTag(root, "audio_empty_action");
                assertEquals(View.VISIBLE, action.getVisibility());
                assertEquals("返回词库换一本词书 ›", action.getText().toString());
                action.performClick();
                finishing[0] = a.isFinishing();
            });
            assertTrue("Preview-empty CTA should close the player", finishing[0]);
        }
    }

    @Test
    public void previewPlaysFirstCardTogglesControlsAndRecordsListenTime() throws Exception {
        WordFlowApp app = (WordFlowApp) ApplicationProvider.getApplicationContext();
        long launchAt = System.currentTimeMillis();
        Intent intent = AudioStudyActivity.intentFor(app, "KAOYAN_1",
                AudioStudyActivity.MODE_PREVIEW);
        try (ActivityScenario<AudioStudyActivity> scenario = ActivityScenario.launch(intent)) {
            boolean[] loaded = new boolean[1];
            for (int i = 0; i < 80 && !loaded[0]; i++) {
                SystemClock.sleep(100);
                scenario.onActivity(a -> {
                    TextView word = (TextView) byTag(a.getWindow().getDecorView(), "audio_word");
                    loaded[0] = word != null && word.getText().length() > 0;
                });
            }
            assumeTrue("Bundled preview queue is empty on this device; skipping render checks",
                    loaded[0]);
            scenario.onActivity(a -> {
                View root = a.getWindow().getDecorView();
                TextView progress = (TextView) byTag(root, "audio_progress");
                assertTrue("progress should read 1 / N but was " + progress.getText(),
                        progress.getText().toString().matches("1 / \\d+"));
                ProgressBar progressBar = (ProgressBar) byTag(root, "audio_progress_bar");
                assertNotNull("Queue progress bar should exist", progressBar);
                assertEquals("Queue progress bar is visible while listening",
                        View.VISIBLE, progressBar.getVisibility());
                assertTrue("Queue progress bar spans the whole queue",
                        progressBar.getMax() >= 2);
                assertEquals("First card fills the first step of the bar",
                        1, progressBar.getProgress());

                TextView meaning = (TextView) byTag(root, "audio_meaning");
                assertEquals("Meaning starts hidden for listening practice",
                        View.GONE, meaning.getVisibility());
                TextView meaningAction = (TextView) byTag(root, "audio_meaning_action");
                assertTrue(meaningAction.isEnabled());
                meaningAction.performClick();
                assertEquals(View.VISIBLE, meaning.getVisibility());
                assertEquals("隐藏释义", meaningAction.getText().toString());
                meaningAction.performClick();
                assertEquals(View.GONE, meaning.getVisibility());
                assertEquals("显示释义", meaningAction.getText().toString());

                TextView auto = (TextView) byTag(root, "audio_auto");
                assertNotNull(auto);
                assertTrue(auto.isEnabled());
                assertEquals("自动连读 · 开", auto.getText().toString());
                auto.performClick();
                assertEquals("自动连读 · 关", auto.getText().toString());
                auto.performClick();
                assertEquals("自动连读 · 开", auto.getText().toString());
            });
            // Let the first card be heard for more than a second before leaving the screen.
            SystemClock.sleep(1200);
        }

        // Leaving the screen pauses the player, which flushes the listening session.
        List<StudySessionEntity> rows = null;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (System.nanoTime() < deadline) {
            FutureTask<List<StudySessionEntity>> task = new FutureTask<>(() ->
                    app.getDatabase().studySessionDao().recentByModuleSync("LISTEN"));
            app.getAppExecutors().diskIO().execute(task);
            List<StudySessionEntity> result = task.get(4, TimeUnit.SECONDS);
            if (result != null && !result.isEmpty()
                    && result.get(0).startedAt >= launchAt - 1000
                    && result.get(0).durationSec >= 1) {
                rows = result;
                break;
            }
            SystemClock.sleep(150);
        }
        assertNotNull("Leaving the player should record a LISTEN study session", rows);
        StudySessionEntity latest = rows.get(0);
        assertEquals("LISTEN", latest.moduleType);
        assertTrue("Duration should cover the stay", latest.durationSec >= 1);
        assertTrue("Heard cards should be counted", latest.itemsCount >= 1);
        assertTrue(latest.startedAt >= launchAt - 1000);
        assertTrue(latest.endedAt >= latest.startedAt);
    }
}
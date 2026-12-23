package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.os.UserManager;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemeType;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.ui.ai.AIDialogueActivity;
import com.myapp.myapplication.ui.ai.AIReadingActivity;
import com.myapp.myapplication.ui.ai.AISpeakingActivity;
import com.myapp.myapplication.ui.ai.AIStoryActivity;
import com.myapp.myapplication.ui.ai.AIWritingActivity;
import com.myapp.myapplication.ui.ai.OcrActivity;
import com.myapp.myapplication.ui.checkin.CheckInCalendarActivity;
import com.myapp.myapplication.ui.exam.ExamExplanationActivity;
import com.myapp.myapplication.ui.exam.ExamPaperDetailActivity;
import com.myapp.myapplication.ui.exam.ExamSessionActivity;
import com.myapp.myapplication.ui.exam.WrongQuestionActivity;
import com.myapp.myapplication.ui.profile.StatisticsActivity;
import com.myapp.myapplication.ui.settings.ThemeSettingsActivity;
import com.myapp.myapplication.ui.vocabulary.WordDetailActivity;
import com.myapp.myapplication.ui.vocabulary.WordStudyActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

@RunWith(Parameterized.class)
public class ThemePageMatrixTest {
    private final Instrumentation device = InstrumentationRegistry.getInstrumentation();
    private final WordFlowApp app = (WordFlowApp) device.getTargetContext().getApplicationContext();
    private final ThemeType theme;

    @Parameterized.Parameters(name = "{0}")
    public static ThemeType[] themes() {
        return ThemeType.values();
    }

    public ThemePageMatrixTest(ThemeType theme) {
        this.theme = theme;
    }

    @Before
    public void configureIsolatedUser() throws Exception {
        // Launching a sample exam writes a draft. This suite needs a disposable Android user.
        assumeTrue("Run explicitly with -e themeMatrix true in a disposable Android user",
                "true".equals(InstrumentationRegistry.getArguments().getString("themeMatrix")));
        assumeFalse(app.getSystemService(UserManager.class).isSystemUser());
        app.getSharedPreferences("home_" +
                com.myapp.myapplication.core.session.AccountScope.activeDatabaseName(app), 0)
                .edit().putBoolean("motion",false).putBoolean("guided",true).putBoolean("focusLayout",true).apply();
        AppDatabase db = app.getDatabase();
        FutureTask<Void> addDueWord = new FutureTask<>(() -> {
            // Application startup queues its own seeding before this task.
            long now = System.currentTimeMillis();
            db.userWordProgressDao().upsert(new UserWordProgressEntity(
                    "theme-test-review", 1, "CET4", true, false, 2,
                    UserWordProgressEntity.STATE_REVIEW, 5, 1, 1, 0, now - 86_400_000, now - 1, 0, now));
            return null;
        });
        app.getAppExecutors().diskIO().execute(addDueWord);
        addDueWord.get(15, TimeUnit.SECONDS);
        device.runOnMainSync(() -> {
            ThemePreferences prefs = ThemeManager.preferences(app);
            prefs.setTheme(theme);
            prefs.setFollowSystem(false);
            prefs.setDynamicBackground(false);
            ThemeManager.install(app);
        });
    }

    @Test
    public void pagesInflateWithSelectedPalette() throws IOException {
        try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class)) {
            awaitView(main, R.id.checkDate, view -> ((TextView) view).length() > 0);
            capture(main, "immersive", R.id.focusCheck);
            selectTab(main, R.id.vocabularyFragment);
            awaitView(main, R.id.filters, View::isShown);
            main.onActivity(a -> a.findViewById(R.id.filters).performClick());
            device.waitForIdleSync();
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.dailyEntry))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
                    .perform(androidx.test.espresso.action.ViewActions.click());
            awaitView(main, R.id.tv_home_greeting, View::isShown);
            capture(main, "home", R.id.tv_home_greeting);
            selectTab(main, R.id.vocabularyFragment);
            awaitView(main, R.id.rv_words, ThemePageMatrixTest::hasListItems);
            capture(main, "vocabulary", R.id.et_word_search);
            main.onActivity(a -> ((TextView) a.findViewById(R.id.et_word_search)).setText("address"));
            awaitView(main, R.id.rv_words, view -> ((RecyclerView) view).getAdapter() != null
                    && ((RecyclerView) view).getAdapter().getItemCount() == 1);
            capture(main, "vocabulary-search", R.id.et_word_search);
            main.onActivity(a -> a.findViewById(R.id.chip_mode_wordbook).performClick());
            awaitView(main, R.id.rv_words, ThemePageMatrixTest::hasListItems);
            capture(main, "wordbook", R.id.chip_mode_wordbook);

            selectTab(main, R.id.examFragment);
            capture(main, "exam-home", R.id.btn_mode_random);
            awaitView(main, R.id.rv_exam_papers, ThemePageMatrixTest::hasListItems);
            capture(main, "exam-list", R.id.rv_exam_papers);

            selectTab(main, R.id.aiLearningFragment);
            capture(main, "ai-workbench", R.id.card_ai_story);
            selectTab(main, R.id.profileFragment);
            capture(main, "profile", R.id.tv_profile_streak);
            main.onActivity(a -> a.findViewById(R.id.openServer).performClick());
            device.waitForIdleSync();
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.et_server_url))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
                    .check(androidx.test.espresso.assertion.ViewAssertions.matches(androidx.test.espresso.matcher.ViewMatchers.isDisplayed()));
            capture(main, "settings", R.id.openServer);
        }

        exercise(WordDetailActivity.newIntent(app, 1, "CET4"), "word-detail", R.id.tv_word, true);
        exercise(WordStudyActivity.newIntent(app, "KAOYAN_1", false), "word-study", R.id.body, true);
        exercise(WordStudyActivity.newIntent(app, "CET4", true), "word-review", R.id.tv_card_word, true);
        exercise(ExamPaperDetailActivity.newIntent(app, "sample-ky1-2025"),
                "exam-paper-detail", R.id.tv_paper_title, true);
        exercise(ExamSessionActivity.newIntent(app, "sample-ky1-2025", "FULL_EXAM", "", "KAOYAN_1", false),
                "exam-session", R.id.tv_question_stem, true);
        exercise(ExamExplanationActivity.newIntent(app, "q-ky-1", "Choose the best answer.",
                        "[\"A. review\",\"B. recall\"]", "Good practice supports recall.",
                        "B", "PRACTICE_KEY", "A"),
                "exam-explanation", android.R.id.content, false);
        exercise(WrongQuestionActivity.class, "wrong-questions");
        exercise(AIStoryActivity.class, "ai-story");
        exercise(AIDialogueActivity.class, "ai-dialogue");
        exercise(AISpeakingActivity.class, "ai-speaking");
        exercise(OcrActivity.class, "ai-ocr");
        exercise(AIWritingActivity.class, "ai-writing");
        exercise(AIReadingActivity.class, "ai-reading");
        exercise(StatisticsActivity.class, "statistics");
        try (ActivityScenario<CheckInCalendarActivity> calendar = ActivityScenario.launch(CheckInCalendarActivity.class)) {
            capture(calendar, "checkin", android.R.id.content);
            awaitView(calendar, R.id.layout_achievements, v -> ((ViewGroup) v).getChildCount() > 0);
            capture(calendar, "achievements", R.id.layout_achievements);
        }
        exercise(ThemeSettingsActivity.class, "theme-selection");
    }

    private void selectTab(ActivityScenario<MainActivity> main, int id) {
        main.onActivity(a -> ((BottomNavigationView) a.findViewById(R.id.bottom_nav)).setSelectedItemId(id));
    }

    private static boolean hasListItems(View view) {
        RecyclerView.Adapter<?> adapter = ((RecyclerView) view).getAdapter();
        return adapter != null && adapter.getItemCount() > 0;
    }

    private void exercise(Class<? extends Activity> activity, String page) throws IOException {
        exercise(new Intent(app, activity), page, android.R.id.content, false);
    }

    private void exercise(Intent intent, String page, int marker, boolean requireText) throws IOException {
        try (ActivityScenario<Activity> scenario = ActivityScenario.launch(intent)) {
            if (marker == R.id.body) {
                awaitView(scenario, marker, view -> ((ViewGroup) view).getChildCount() > 0);
            } else if (requireText) {
                awaitView(scenario, marker, view -> ((TextView) view).length() > 0);
            }
            capture(scenario, page, marker);
        }
    }

    private void awaitView(ActivityScenario<?> scenario, int id, Predicate<View> ready) {
        AtomicBoolean result = new AtomicBoolean();
        long timeout = SystemClock.uptimeMillis() + 4000;
        do {
            scenario.onActivity(activity -> {
                View target = activity.findViewById(id);
                result.set(target != null && ready.test(target));
            });
            if (result.get()) return;
            SystemClock.sleep(80);
        } while (SystemClock.uptimeMillis() < timeout);
        throw new AssertionError("View not ready: " + app.getResources().getResourceName(id));
    }

    private void capture(ActivityScenario<?> scenario, String page, int marker) throws IOException {
        awaitView(scenario, marker, v -> v.getWidth() > 0);
        scenario.onActivity(activity -> {
            View target = activity.findViewById(marker);
            target.requestRectangleOnScreen(new Rect(0, 0, target.getWidth(),
                    Math.min(100, target.getHeight())), true);
            ViewGroup content = activity.findViewById(android.R.id.content);
            assertTrue(page, content.getChildAt(0).getBackground() instanceof ColorDrawable);
            ColorDrawable background = (ColorDrawable) content.getChildAt(0).getBackground();
            assertEquals(page, ThemeManager.palette(app, theme).bg, background.getColor());
        });
        device.waitForIdleSync();
        SystemClock.sleep(180);
        awaitView(scenario, marker, target -> target.isShown() && target.getGlobalVisibleRect(new Rect()));
        Bitmap screenshot = device.getUiAutomation().takeScreenshot();
        assertNotNull(page, screenshot);
        Bitmap preview = Bitmap.createScaledBitmap(screenshot, screenshot.getWidth() / 2,
                screenshot.getHeight() / 2, true);
        File directory = new File(app.getCacheDir(), "theme-page-matrix");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File image = new File(directory, theme.id + "__" + page + ".jpg");
        try (FileOutputStream stream = new FileOutputStream(image)) {
            assertTrue(preview.compress(Bitmap.CompressFormat.JPEG, 85, stream));
        } finally {
            preview.recycle();
            screenshot.recycle();
        }
        Log.i("WordFlowThemeMatrix", theme.id + "," + page + ",PASS");
    }
}

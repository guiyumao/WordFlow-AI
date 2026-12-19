package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemeType;
import com.myapp.myapplication.ui.settings.ThemeSettingsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Regression coverage for restoring appearance defaults across Activity recreation. */
@RunWith(AndroidJUnit4.class)
public class ThemeSettingsRestoreDefaultTest {

    private Context context;
    private ThemePreferences prefs;
    private AppearanceSnapshot original;

    @Before
    public void saveOriginalPreferences() {
        context = ApplicationProvider.getApplicationContext();
        prefs = new ThemePreferences(context);
        original = new AppearanceSnapshot(prefs);
    }

    @After
    public void restoreOriginalPreferences() {
        original.restore(prefs);
        ThemeManager.install(context);
    }

    @Test
    public void restoreDefaultPersistsEveryAppearanceValueAndRebuildsDefaultControls() {
        prefs.setTheme(ThemeType.PAPER);
        prefs.setFollowSystem(true);
        prefs.setDynamicBackground(false);
        prefs.setAnimations(false);
        prefs.setHaptics(false);
        prefs.setReduceMotion(true);
        prefs.setGlassStrength(61);
        prefs.setCardAlpha(78);
        prefs.setFontScale(114);
        prefs.setLineSpacing(145);
        prefs.setReminder(!original.reminderEnabled, (original.reminderHour + 1) % 24,
                (original.reminderMinute + 7) % 60);

        boolean expectedReminder = prefs.reminderEnabled();
        int expectedHour = prefs.reminderHour();
        int expectedMinute = prefs.reminderMinute();

        try (ActivityScenario<ThemeSettingsActivity> scenario =
                     ActivityScenario.launch(ThemeSettingsActivity.class)) {
            scenario.onActivity(ThemeManager::restoreDefault);
            scenario.recreate();

            ThemePreferences reloaded = new ThemePreferences(context);
            assertEquals(ThemeType.TECH, reloaded.theme());
            assertFalse(reloaded.followSystem());
            assertTrue(reloaded.dynamicBackground());
            assertTrue(reloaded.animations());
            assertTrue(reloaded.haptics());
            assertFalse(reloaded.reduceMotion());
            assertEquals(ThemePreferences.DEFAULT_GLASS, reloaded.glassStrength());
            assertEquals(ThemePreferences.DEFAULT_CARD_ALPHA, reloaded.cardAlpha());
            assertEquals(ThemePreferences.DEFAULT_FONT_SCALE, reloaded.fontScale());
            assertEquals(ThemePreferences.DEFAULT_LINE_SPACING, reloaded.lineSpacing());
            assertEquals(expectedReminder, reloaded.reminderEnabled());
            assertEquals(expectedHour, reloaded.reminderHour());
            assertEquals(expectedMinute, reloaded.reminderMinute());

            scenario.onActivity(activity -> {
                assertFalse(((SwitchMaterial) activity.findViewById(
                        R.id.switch_follow_system)).isChecked());
                assertTrue(((SwitchMaterial) activity.findViewById(
                        R.id.switch_dynamic_bg)).isChecked());
                assertTrue(((SwitchMaterial) activity.findViewById(
                        R.id.switch_animations)).isChecked());
                assertTrue(((SwitchMaterial) activity.findViewById(
                        R.id.switch_haptics)).isChecked());
                assertFalse(((SwitchMaterial) activity.findViewById(
                        R.id.switch_reduce_motion)).isChecked());

                assertSeekBarValue(activity, R.id.seek_glass, R.id.tv_glass_value,
                        ThemePreferences.DEFAULT_GLASS, "");
                assertSeekBarValue(activity, R.id.seek_alpha, R.id.tv_alpha_value,
                        ThemePreferences.DEFAULT_CARD_ALPHA, "");
                assertSeekBarValue(activity, R.id.seek_font, R.id.tv_font_value,
                        ThemePreferences.DEFAULT_FONT_SCALE, "%");
                assertSeekBarValue(activity, R.id.seek_line, R.id.tv_line_value,
                        ThemePreferences.DEFAULT_LINE_SPACING, "%");
            });
        }
    }

    @Test
    public void selectThemeWhileFollowingSystemDoesNotRestoreFollowSwitch() {
        prefs.setFollowSystem(true);

        try (ActivityScenario<ThemeSettingsActivity> scenario =
                     ActivityScenario.launch(ThemeSettingsActivity.class)) {
            scenario.onActivity(activity -> {
                SwitchMaterial followSwitch = activity.findViewById(R.id.switch_follow_system);
                assertTrue(followSwitch.isChecked());
                boolean night = (activity.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                assertEquals(night ? ThemeType.TECH : ThemeType.LIGHT,
                        ThemeManager.currentType(activity));

                ViewGroup themeList = activity.findViewById(R.id.layout_theme_list);
                boolean sakuraClicked = false;
                for (int i = 0; i < themeList.getChildCount(); i++) {
                    TextView name = themeList.getChildAt(i).findViewById(R.id.tv_theme_name);
                    if (activity.getString(ThemeType.SAKURA.titleRes)
                            .contentEquals(name.getText())) {
                        sakuraClicked = themeList.getChildAt(i).performClick();
                        break;
                    }
                }
                assertTrue("SAKURA theme card must be clickable", sakuraClicked);
                assertTrue(activity.findViewById(R.id.btn_apply_theme).performClick());
            });
            scenario.recreate();

            ThemePreferences reloaded = new ThemePreferences(context);
            assertEquals(ThemeType.SAKURA, reloaded.theme());
            assertFalse(reloaded.followSystem());
            scenario.onActivity(activity -> {
                SwitchMaterial followSwitch = activity.findViewById(R.id.switch_follow_system);
                assertFalse(followSwitch.isChecked());
                assertEquals(ThemeType.SAKURA, ThemeManager.currentType(activity));
            });
        }
    }

    private static void assertSeekBarValue(ThemeSettingsActivity activity, int seekBarId,
                                           int labelId, int expected, String suffix) {
        assertEquals(expected, ((SeekBar) activity.findViewById(seekBarId)).getProgress());
        assertEquals(expected + suffix,
                ((TextView) activity.findViewById(labelId)).getText().toString());
    }

    /** Complete preference snapshot so the test never resets or clears unrelated user data. */
    private static final class AppearanceSnapshot {
        private final ThemeType theme;
        private final boolean followSystem;
        private final boolean dynamicBackground;
        private final boolean animations;
        private final boolean haptics;
        private final boolean reduceMotion;
        private final int glassStrength;
        private final int cardAlpha;
        private final int fontScale;
        private final int lineSpacing;
        private final boolean reminderEnabled;
        private final int reminderHour;
        private final int reminderMinute;

        private AppearanceSnapshot(ThemePreferences prefs) {
            theme = prefs.theme();
            followSystem = prefs.followSystem();
            dynamicBackground = prefs.dynamicBackground();
            animations = prefs.animations();
            haptics = prefs.haptics();
            reduceMotion = prefs.reduceMotion();
            glassStrength = prefs.glassStrength();
            cardAlpha = prefs.cardAlpha();
            fontScale = prefs.fontScale();
            lineSpacing = prefs.lineSpacing();
            reminderEnabled = prefs.reminderEnabled();
            reminderHour = prefs.reminderHour();
            reminderMinute = prefs.reminderMinute();
        }

        private void restore(ThemePreferences prefs) {
            prefs.setTheme(theme);
            prefs.setFollowSystem(followSystem);
            prefs.setDynamicBackground(dynamicBackground);
            prefs.setAnimations(animations);
            prefs.setHaptics(haptics);
            prefs.setReduceMotion(reduceMotion);
            prefs.setGlassStrength(glassStrength);
            prefs.setCardAlpha(cardAlpha);
            prefs.setFontScale(fontScale);
            prefs.setLineSpacing(lineSpacing);
            prefs.setReminder(reminderEnabled, reminderHour, reminderMinute);
        }
    }
}

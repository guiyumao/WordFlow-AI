package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Color;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePalette;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemeType;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Verifies that every declared theme really resolves a full token set, that backgrounds differ,
 * that text keeps readable contrast, and that the selection is persisted.
 */
@RunWith(AndroidJUnit4.class)
public class ThemeEngineTest {

    @After
    public void restoreDefaults() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemePreferences prefs = new ThemePreferences(context);
        prefs.setTheme(ThemeType.TECH);
        prefs.setFollowSystem(false);
        prefs.setGlassStrength(ThemePreferences.DEFAULT_GLASS);
        prefs.setCardAlpha(ThemePreferences.DEFAULT_CARD_ALPHA);
        prefs.setFontScale(ThemePreferences.DEFAULT_FONT_SCALE);
        prefs.setLineSpacing(ThemePreferences.DEFAULT_LINE_SPACING);
    }

    @Test
    public void eightThemesResolveDistinctPalettes() {
        Context context = ApplicationProvider.getApplicationContext();
        assertEquals(8, ThemeType.values().length);
        Set<Integer> backgrounds = new HashSet<>();
        Set<Integer> primaries = new HashSet<>();
        for (ThemeType type : ThemeType.values()) {
            ThemePalette palette = ThemeManager.palette(context, type);
            Context themed = new ContextThemeWrapper(context, type.styleRes);
            assertEquals(palette.accent, ThemeManager.color(themed, R.attr.wfAccent));
            assertEquals(palette.textPrimary, ThemeManager.color(themed, R.attr.wfTextPrimary));
            assertEquals(palette.textSecondary, ThemeManager.color(themed, R.attr.wfTextSecondary));
            backgrounds.add(palette.bg);
            primaries.add(palette.primary);
            assertNotEquals("background token missing for " + type.id, 0, palette.bg);
            assertNotEquals("card token missing for " + type.id, 0, palette.card);
            assertNotEquals("text token missing for " + type.id, 0, palette.textPrimary);
            assertNotEquals("accent missing for " + type.id, 0, palette.accent);
            double ratio = contrast(palette.textPrimary, palette.bg);
            assertTrue("low text contrast on " + type.id + ": " + ratio, ratio >= 4.5);
            assertTrue("secondary text unreadable on " + type.id + ": "
                    + contrast(palette.textSecondary, palette.bg),
                    contrast(palette.textSecondary, palette.bg) >= 2.6);
        }
        assertEquals(8, backgrounds.size());
        assertEquals(8, primaries.size());
    }

    @Test
    public void themeSelectionIsPersisted() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemePreferences prefs = new ThemePreferences(context);
        prefs.setTheme(ThemeType.PAPER);
        assertEquals(ThemeType.PAPER, new ThemePreferences(context).theme());

        prefs.setGlassStrength(42);
        prefs.setCardAlpha(64);
        prefs.setFontScale(118);
        prefs.setLineSpacing(150);
        prefs.setHaptics(false);
        prefs.setDynamicBackground(false);
        ThemePreferences reloaded = new ThemePreferences(context);
        assertEquals(42, reloaded.glassStrength());
        assertEquals(64, reloaded.cardAlpha());
        assertEquals(118, reloaded.fontScale());
        assertEquals(150, reloaded.lineSpacing());
        assertTrue(!reloaded.haptics());
        assertTrue(!reloaded.dynamicBackground());
    }

    @Test
    public void oldThemeModesMigrateOnceAndKeepModernChoices() {
        for (String mode : new String[]{"light", "dark", "system", "invalid", null}) {
            Context app = ApplicationProvider.getApplicationContext();
            String file = "theme-migration-test-" + UUID.randomUUID();
            Context isolated = new ContextWrapper(app) {
                @Override
                public Context getApplicationContext() {
                    return this;
                }

                @Override
                public SharedPreferences getSharedPreferences(String ignored, int access) {
                    return app.getSharedPreferences(file, access);
                }
            };
            try {
                ThemePreferences prefs = new ThemePreferences(isolated);
                assertTrue(prefs.needsLegacyThemeMigration());
                assertEquals(mode != null && !"invalid".equals(mode), prefs.migrateLegacyTheme(mode));
                ThemePreferences reloaded = new ThemePreferences(isolated);
                assertEquals("light".equals(mode) ? ThemeType.LIGHT :
                        "dark".equals(mode) ? ThemeType.TECH : ThemeType.FOREST, reloaded.theme());
                assertEquals("system".equals(mode), reloaded.followSystem());
                assertFalse(reloaded.needsLegacyThemeMigration());
                assertFalse(reloaded.migrateLegacyTheme("light"));

                app.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit();
                prefs.setTheme(ThemeType.FOREST);
                assertFalse("an old Room value must never replace an active theme",
                        prefs.migrateLegacyTheme("light"));
                assertEquals(ThemeType.FOREST, reloaded.theme());

                app.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit();
                prefs.setFollowSystem(true);
                assertFalse("an explicit system choice also takes precedence",
                        prefs.migrateLegacyTheme("light"));
                assertTrue(reloaded.followSystem());
            } finally {
                app.deleteSharedPreferences(file);
            }
        }
    }

    private double contrast(int foreground, int background) {
        double l1 = luminance(foreground);
        double l2 = luminance(background);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private double luminance(int color) {
        double r = channel(Color.red(color));
        double g = channel(Color.green(color));
        double b = channel(Color.blue(color));
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}

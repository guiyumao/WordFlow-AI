package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemeType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Verifies that startup installs a night-mode policy matching the persisted preference. */
@RunWith(AndroidJUnit4.class)
public class ThemeNightModeInstallTest {

    private ThemePreferences prefs;
    private ThemeType originalTheme;
    private boolean originalFollowSystem;
    private int originalNightMode;

    @Before
    public void saveOriginalState() {
        Context context = ApplicationProvider.getApplicationContext();
        prefs = new ThemePreferences(context);
        originalTheme = prefs.theme();
        originalFollowSystem = prefs.followSystem();
        originalNightMode = AppCompatDelegate.getDefaultNightMode();
    }

    @After
    public void restoreOriginalState() {
        prefs.setTheme(originalTheme);
        prefs.setFollowSystem(originalFollowSystem);
        AppCompatDelegate.setDefaultNightMode(originalNightMode);
    }

    @Test
    public void installWithFollowSystemRestoresFollowSystemNightMode() {
        prefs.setFollowSystem(true);
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);

        ThemeManager.install(ApplicationProvider.getApplicationContext());

        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.getDefaultNightMode());
    }

    @Test
    public void installWithoutFollowSystemUsesStoredThemeDarkness() {
        Context context = ApplicationProvider.getApplicationContext();
        prefs.setFollowSystem(false);

        prefs.setTheme(ThemeType.TECH);
        ThemeManager.install(context);
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES,
                AppCompatDelegate.getDefaultNightMode());

        prefs.setTheme(ThemeType.PAPER);
        ThemeManager.install(context);
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.getDefaultNightMode());
    }
}

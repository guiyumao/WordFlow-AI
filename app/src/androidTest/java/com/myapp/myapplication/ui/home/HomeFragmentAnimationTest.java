package com.myapp.myapplication.ui.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/** Lifecycle regression for an unfinished home flame pulse during bottom-navigation changes. */
@RunWith(AndroidJUnit4.class)
public class HomeFragmentAnimationTest {

    private float previousAnimatorScale;

    /**
     * The pulse assertion needs a running animator. Other suites in this project deliberately
     * turn animation scales off, so the scale is pinned for this test and restored afterwards
     * instead of depending on whatever the device was left in.
     */
    @Before
    public void ensureAnimationsEnabled() {
        previousAnimatorScale = Settings.Global.getFloat(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shell("settings put global animator_duration_scale 1");
    }

    @After
    public void restoreAnimatorScale() {
        shell("settings put global animator_duration_scale " + previousAnimatorScale);
    }

    private static void shell(String command) {
        ParcelFileDescriptor descriptor = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(command);
        try (ParcelFileDescriptor ignored = descriptor;
             FileInputStream input = new FileInputStream(descriptor.getFileDescriptor())) {
            byte[] buffer = new byte[256];
            while (input.read(buffer) != -1) {
                // Drain so the shell command completes before the assertion runs.
            }
        } catch (IOException error) {
            throw new IllegalStateException("shell command failed: " + command, error);
        }
    }

    @Test
    public void destroyingHomeDuringPulseDoesNotCrashOrStartReturnAnimation() {
        AtomicReference<HomeFragment> homeRef = new AtomicReference<>();
        AtomicReference<View> flameRef = new AtomicReference<>();
        float[] scaleAfterDestroy = new float[2];

        // A fresh install (connected tests reinstall the app) opens IntroActivity on top of
        // MainActivity, which stops it and saves its FragmentManager state so navigation
        // transactions are not executed. Passing a nav target marks the intent as a deep link,
        // which keeps MainActivity in the foreground like any normal return visit.
        Intent launch = new Intent(ApplicationProvider.getApplicationContext(), MainActivity.class)
                .putExtra(MainActivity.EXTRA_NAV_TARGET, R.id.homeFragment);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> {
                assertFalse("MainActivity must be resumed for navigation to run",
                        activity.getSupportFragmentManager().isStateSaved());
                NavHostFragment navHost = (NavHostFragment) activity.getSupportFragmentManager()
                        .findFragmentById(R.id.nav_host_fragment);
                assertNotNull(navHost);
                Fragment current = navHost.getChildFragmentManager()
                        .getPrimaryNavigationFragment();
                assertTrue(current instanceof HomeFragment);
                HomeFragment home = (HomeFragment) current;
                View flame = home.requireView().findViewById(R.id.flame_badge);
                assertTrue(flame.isAttachedToWindow());
                homeRef.set(home);
                flameRef.set(flame);
                home.startFlamePulse(flame);
            });

            // Let the 1400 ms grow animation reach a non-default scale, but not its end action.
            SystemClock.sleep(500);
            scenario.onActivity(activity -> {
                HomeFragment home = homeRef.get();
                View flame = flameRef.get();
                assertTrue("The pulse must be in flight before tab switch",
                        flame.getScaleX() > 1f && flame.getScaleY() > 1f);
                FragmentManager manager = home.getParentFragmentManager();
                // Drive the real bottom-navigation tab switch (NavigationUI pops/saves the
                // home destination) instead of pushing profile on top with a bare navigate.
                BottomNavigationView bottomNav = activity.findViewById(R.id.bottom_nav);
                assertNotNull(bottomNav);
                bottomNav.setSelectedItemId(R.id.profileFragment);
                manager.executePendingTransactions();
                assertEquals("Bottom-navigation tab switch should land on profile",
                        R.id.profileFragment,
                        NavHostFragment.findNavController(home).getCurrentDestination().getId());
            });

            // FragmentContainerView defers removing the outgoing fragment's view to its
            // effects pass, so view destruction lands a frame or two after the tab switch.
            long deadline = System.nanoTime() + 2_000_000_000L;
            boolean[] destroyed = new boolean[1];
            while (System.nanoTime() < deadline) {
                SystemClock.sleep(50);
                scenario.onActivity(activity -> destroyed[0] = homeRef.get().getView() == null);
                if (destroyed[0]) break;
            }

            scenario.onActivity(activity -> {
                View flame = flameRef.get();
                assertTrue("Home view should be destroyed after leaving the tab", destroyed[0]);
                assertNull(homeRef.get().getView());
                assertFalse("Flame badge must be detached once home view is destroyed",
                        flame.isAttachedToWindow());
                scaleAfterDestroy[0] = flame.getScaleX();
                scaleAfterDestroy[1] = flame.getScaleY();
            });

            // Advance beyond the original end action. A second shrink animation would change scale.
            SystemClock.sleep(1600);
            scenario.onActivity(activity -> {
                View flame = flameRef.get();
                assertFalse(flame.isAttachedToWindow());
                assertEquals(scaleAfterDestroy[0], flame.getScaleX(), 0.0001f);
                assertEquals(scaleAfterDestroy[1], flame.getScaleY(), 0.0001f);
            });
        }
    }
}

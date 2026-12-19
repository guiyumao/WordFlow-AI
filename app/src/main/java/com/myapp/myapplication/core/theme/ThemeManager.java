package com.myapp.myapplication.core.theme;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Toast;

import androidx.annotation.AttrRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.WindowCompat;

import com.google.android.material.color.MaterialColors;
import com.myapp.myapplication.R;

/**
 * Central theme engine: resolution, persistence, night-mode alignment and runtime look
 * adjustments (glass strength, card opacity, motion switches).
 *
 * Activities call {@link #apply(Activity)} before {@code super.onCreate} so the very first
 * frame already uses the stored theme; the stored palette also drives custom-drawn views.
 */
public final class ThemeManager {

    private ThemeManager() {
    }

    public static ThemePreferences preferences(Context context) {
        return new ThemePreferences(context);
    }

    /** Effective theme after applying the optional "follow system" rule. */
    public static ThemeType currentType(Context context) {
        ThemePreferences prefs = preferences(context);
        ThemeType stored = prefs.theme();
        if (!prefs.followSystem()) return stored;
        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return night ? ThemeType.TECH : ThemeType.LIGHT;
    }

    /** Must be called before {@code super.onCreate}. */
    public static void apply(Activity activity) {
        ThemeType type = currentType(activity);
        activity.setTheme(type.styleRes);
        APPLIED.put(activity, type.id);
    }

    /** Theme id each live activity was inflated with; used to repaint on return to foreground. */
    private static final java.util.WeakHashMap<Activity, String> APPLIED =
            new java.util.WeakHashMap<>();

    /** Applies chrome and recreates the activity if the stored theme changed while it was paused. */
    public static void syncThemeIfNeeded(Activity activity) {
        String recorded = APPLIED.get(activity);
        String current = currentType(activity).id;
        if (recorded != null && !recorded.equals(current)) {
            APPLIED.put(activity, current);
            activity.recreate();
        }
    }

    /**
     * Called from {@code Application.onCreate} to align AppCompat night mode with the stored
     * theme before the first Activity is created (prevents a light/dark component mismatch).
     */
    public static void install(Context context) {
        ThemePreferences prefs = preferences(context);
        if (prefs.followSystem()) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
            return;
        }
        AppCompatDelegate.setDefaultNightMode(prefs.theme().dark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    public static void selectTheme(Activity activity, ThemeType type) {
        ThemePreferences prefs = preferences(activity);
        prefs.setTheme(type);
        prefs.setFollowSystem(false);
        AppCompatDelegate.setDefaultNightMode(
                type.dark ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        activity.recreate();
    }

    /** @return true when the effective theme changed and the activity was recreated. */
    public static boolean setFollowSystem(Activity activity, boolean follow) {
        ThemePreferences prefs = preferences(activity);
        boolean changed = prefs.followSystem() != follow;
        prefs.setFollowSystem(follow);
        AppCompatDelegate.setDefaultNightMode(follow
                ? AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                : (currentType(activity).dark ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO));
        if (changed) activity.recreate();
        return changed;
    }

    public static void restoreDefault(Activity activity) {
        ThemePreferences prefs = preferences(activity);
        if (!prefs.resetAppearance()) {
            Toast.makeText(activity, R.string.theme_restore_default_failed,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        activity.recreate();
    }

    public static ThemePalette palette(Context context) {
        return palette(context, currentType(context));
    }

    public static ThemePalette palette(Context context, ThemeType type) {
        Context wrapper = new androidx.appcompat.view.ContextThemeWrapper(
                context.getApplicationContext(), type.styleRes);
        TypedArray a = wrapper.getTheme().obtainStyledAttributes(R.styleable.WordFlowPalette);
        try {
            return new ThemePalette(type,
                    a.getColor(R.styleable.WordFlowPalette_wfBg, 0xFF080F21),
                    a.getColor(R.styleable.WordFlowPalette_wfSurface, 0xFF101C35),
                    a.getColor(R.styleable.WordFlowPalette_wfCard, 0xFF162544),
                    a.getColor(R.styleable.WordFlowPalette_wfSurfaceGlass, 0xCC162544),
                    a.getColor(R.styleable.WordFlowPalette_wfStroke, 0x33FFFFFF),
                    a.getColor(R.styleable.WordFlowPalette_wfPrimary, 0xFF397BFF),
                    a.getColor(R.styleable.WordFlowPalette_wfPrimaryEnd, 0xFF22D3EE),
                    a.getColor(R.styleable.WordFlowPalette_wfOnPrimary, 0xFFFFFFFF),
                    a.getColor(R.styleable.WordFlowPalette_wfAccent, 0xFF22D3EE),
                    a.getColor(R.styleable.WordFlowPalette_wfAccentSoft, 0x2622D3EE),
                    a.getColor(R.styleable.WordFlowPalette_wfTextPrimary, 0xFFF1F5FF),
                    a.getColor(R.styleable.WordFlowPalette_wfTextSecondary, 0xFFA0AFC9),
                    a.getColor(R.styleable.WordFlowPalette_wfTextHint, 0xFF6C7C9A),
                    a.getColor(R.styleable.WordFlowPalette_wfSuccess, 0xFF34D399),
                    a.getColor(R.styleable.WordFlowPalette_wfWarning, 0xFFFBBF24),
                    a.getColor(R.styleable.WordFlowPalette_wfError, 0xFFF87171),
                    a.getColor(R.styleable.WordFlowPalette_wfNavBg, 0xE6101C35),
                    a.getColor(R.styleable.WordFlowPalette_wfDivider, 0x1FA0C4FF),
                    a.getColor(R.styleable.WordFlowPalette_wfBubbleAi, 0x1F2B3D63),
                    a.getColor(R.styleable.WordFlowPalette_wfBubbleUser, 0x33397BFF),
                    a.getColor(R.styleable.WordFlowPalette_wfChartBar, 0xFF397BFF),
                    a.getColor(R.styleable.WordFlowPalette_wfChartTrack, 0x1F397BFF));
        } finally {
            a.recycle();
        }
    }

    /** Motion is allowed only when animations are on and reduced-motion is off. */
    public static boolean motionEnabled(Context context) {
        ThemePreferences prefs = preferences(context);
        return prefs.animations() && !prefs.reduceMotion();
    }

    public static boolean backgroundMotionEnabled(Context context) {
        ThemePreferences prefs = preferences(context);
        return prefs.dynamicBackground() && motionEnabled(context);
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** Resolves one design-token attribute for Java-drawn content (spans, dialogs, charts). */
    public static int color(Context context, @AttrRes int attrRes) {
        return MaterialColors.getColor(context, attrRes, Color.WHITE);
    }

    /**
     * Frosted card surface used by programmatic UI (check-in card, calendar cells, achievements,
     * theme previews). Opacity follows the user's card-alpha setting so the preference is real.
     */
    public static GradientDrawable glassCard(Context context, float radiusDp) {
        ThemePalette palette = palette(context);
        int alpha = Math.round(255f * preferences(context).cardAlpha() / 100f);
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(palette.card, alpha), withAlpha(palette.surface, alpha)});
        drawable.setCornerRadius(dp(context, radiusDp));
        drawable.setStroke(dp(context, 1), palette.stroke);
        return drawable;
    }

    public static GradientDrawable pill(Context context, int fillColor, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, 999));
        drawable.setColor(fillColor);
        if (strokeColor != Color.TRANSPARENT) {
            drawable.setStroke(dp(context, 1), strokeColor);
        }
        return drawable;
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /**
     * Applies user glass strength / opacity to every view tagged {@code wf_glass} and aligns
     * system bar icon tint. Safe to call multiple times.
     */
    public static void applyChrome(Activity activity) {
        Window window = activity.getWindow();
        View decor = window.getDecorView();
        ThemeType type = currentType(activity);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            var controller = WindowCompat.getInsetsController(window, decor);
            controller.setAppearanceLightStatusBars(!type.dark);
            controller.setAppearanceLightNavigationBars(!type.dark);
        }
        applyGlass(decor.getRootView(), activity);
    }

    private static void applyGlass(View view, Context context) {
        if (view == null) return;
        Object tag = view.getTag();
        if ("wf_glass".equals(tag)) {
            var background = view.getBackground();
            if (background != null) {
                int strength = preferences(context).glassStrength();
                background.mutate().setAlpha(Math.round(90 + strength * 1.65f));
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyGlass(group.getChildAt(i), context);
            }
        }
    }
}

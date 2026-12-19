package com.myapp.myapplication.core.theme;

import android.content.Context;

import androidx.annotation.ColorInt;

/**
 * Resolved color tokens for the active theme. Custom drawn views (background, charts,
 * calendar cells, previews) read this instead of hardcoding palette values.
 */
public final class ThemePalette {

    @ColorInt public final int bg;
    @ColorInt public final int surface;
    @ColorInt public final int card;
    @ColorInt public final int glass;
    @ColorInt public final int stroke;
    @ColorInt public final int primary;
    @ColorInt public final int primaryEnd;
    @ColorInt public final int onPrimary;
    @ColorInt public final int accent;
    @ColorInt public final int accentSoft;
    @ColorInt public final int textPrimary;
    @ColorInt public final int textSecondary;
    @ColorInt public final int textHint;
    @ColorInt public final int success;
    @ColorInt public final int warning;
    @ColorInt public final int error;
    @ColorInt public final int navBg;
    @ColorInt public final int divider;
    @ColorInt public final int bubbleAi;
    @ColorInt public final int bubbleUser;
    @ColorInt public final int chartBar;
    @ColorInt public final int chartTrack;
    public final ThemeType type;

    ThemePalette(ThemeType type, int bg, int surface, int card, int glass, int stroke,
                 int primary, int primaryEnd, int onPrimary, int accent, int accentSoft,
                 int textPrimary, int textSecondary, int textHint, int success, int warning,
                 int error, int navBg, int divider, int bubbleAi, int bubbleUser,
                 int chartBar, int chartTrack) {
        this.type = type;
        this.bg = bg;
        this.surface = surface;
        this.card = card;
        this.glass = glass;
        this.stroke = stroke;
        this.primary = primary;
        this.primaryEnd = primaryEnd;
        this.onPrimary = onPrimary;
        this.accent = accent;
        this.accentSoft = accentSoft;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.textHint = textHint;
        this.success = success;
        this.warning = warning;
        this.error = error;
        this.navBg = navBg;
        this.divider = divider;
        this.bubbleAi = bubbleAi;
        this.bubbleUser = bubbleUser;
        this.chartBar = chartBar;
        this.chartTrack = chartTrack;
    }

    public static ThemePalette of(Context context) {
        return ThemeManager.palette(context);
    }
}

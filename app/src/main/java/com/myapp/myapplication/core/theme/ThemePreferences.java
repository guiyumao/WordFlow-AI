package com.myapp.myapplication.core.theme;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.function.BooleanSupplier;

/**
 * Persisted appearance preferences (SharedPreferences keeps startup synchronous so the
 * correct theme can be applied before the first frame, avoiding a flash of the default skin).
 */
public final class ThemePreferences {

    private static final String FILE = "wordflow_appearance";

    private static final String KEY_THEME_ID = "theme_id";
    private static final String KEY_FOLLOW_SYSTEM = "follow_system";
    private static final String KEY_LEGACY_THEME_CHECKED = "legacy_theme_checked";
    private static final String KEY_DYNAMIC_BG = "dynamic_background";
    private static final String KEY_ANIMATIONS = "animations";
    private static final String KEY_HAPTICS = "haptics";
    private static final String KEY_REDUCE_MOTION = "reduce_motion";
    private static final String KEY_GLASS_STRENGTH = "glass_strength";
    private static final String KEY_CARD_ALPHA = "card_alpha";
    private static final String KEY_FONT_SCALE = "font_scale";
    private static final String KEY_LINE_SPACING = "line_spacing";
    private static final String KEY_REMINDER_ENABLED = "checkin_reminder_enabled";
    private static final String KEY_REMINDER_HOUR = "checkin_reminder_hour";
    private static final String KEY_REMINDER_MINUTE = "checkin_reminder_minute";

    public static final int DEFAULT_GLASS = 70;
    public static final int DEFAULT_CARD_ALPHA = 88;
    public static final int DEFAULT_FONT_SCALE = 100;
    public static final int DEFAULT_LINE_SPACING = 118;

    private final SharedPreferences prefs;

    public ThemePreferences(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public ThemeType theme() {
        return ThemeType.fromId(prefs.getString(KEY_THEME_ID, ThemeType.FOREST.id));
    }

    public void setTheme(ThemeType type) {
        prefs.edit().putString(KEY_THEME_ID, type.id).apply();
    }

    public boolean followSystem() {
        return prefs.getBoolean(KEY_FOLLOW_SYSTEM, false);
    }

    public void setFollowSystem(boolean value) {
        prefs.edit().putBoolean(KEY_FOLLOW_SYSTEM, value).apply();
    }

    public boolean needsLegacyThemeMigration() {
        return !prefs.contains(KEY_THEME_ID) && !prefs.contains(KEY_FOLLOW_SYSTEM)
                && !prefs.getBoolean(KEY_LEGACY_THEME_CHECKED, false);
    }

    /** Called on the main thread after the old Room setting is read. */
    public boolean migrateLegacyTheme(String mode) {
        // The user may have chosen a new theme while the Room lookup was running.
        if (!needsLegacyThemeMigration()) return false;
        SharedPreferences.Editor editor = prefs.edit().putBoolean(KEY_LEGACY_THEME_CHECKED, true);
        if ("light".equals(mode)) {
            editor.putString(KEY_THEME_ID, ThemeType.LIGHT.id);
        } else if ("dark".equals(mode)) {
            editor.putString(KEY_THEME_ID, ThemeType.TECH.id);
        } else if ("system".equals(mode)) {
            editor.putBoolean(KEY_FOLLOW_SYSTEM, true);
        } else {
            editor.apply();
            return false;
        }
        editor.apply();
        return true;
    }

    public boolean dynamicBackground() {
        return prefs.getBoolean(KEY_DYNAMIC_BG, theme() != ThemeType.FOREST);
    }

    public void setDynamicBackground(boolean value) {
        prefs.edit().putBoolean(KEY_DYNAMIC_BG, value).apply();
    }

    public boolean animations() {
        return prefs.getBoolean(KEY_ANIMATIONS, true);
    }

    public void setAnimations(boolean value) {
        prefs.edit().putBoolean(KEY_ANIMATIONS, value).apply();
    }

    public boolean haptics() {
        return prefs.getBoolean(KEY_HAPTICS, true);
    }

    public void setHaptics(boolean value) {
        prefs.edit().putBoolean(KEY_HAPTICS, value).apply();
    }

    /** System "remove animations" accessibility switch, honoured by every custom animation. */
    public boolean reduceMotion() {
        return prefs.getBoolean(KEY_REDUCE_MOTION, false);
    }

    public void setReduceMotion(boolean value) {
        prefs.edit().putBoolean(KEY_REDUCE_MOTION, value).apply();
    }

    /** 0..100, higher values produce a stronger frosted surface. */
    public int glassStrength() {
        return clamp(prefs.getInt(KEY_GLASS_STRENGTH, DEFAULT_GLASS), 0, 100);
    }

    public void setGlassStrength(int value) {
        prefs.edit().putInt(KEY_GLASS_STRENGTH, clamp(value, 0, 100)).apply();
    }

    /** 0..100 opacity of card surfaces over the themed background. */
    public int cardAlpha() {
        return clamp(prefs.getInt(KEY_CARD_ALPHA, DEFAULT_CARD_ALPHA), 0, 100);
    }

    public void setCardAlpha(int value) {
        prefs.edit().putInt(KEY_CARD_ALPHA, clamp(value, 0, 100)).apply();
    }

    /** Percent, 85..135. */
    public int fontScale() {
        return clamp(prefs.getInt(KEY_FONT_SCALE, DEFAULT_FONT_SCALE), 85, 135);
    }

    public void setFontScale(int value) {
        prefs.edit().putInt(KEY_FONT_SCALE, clamp(value, 85, 135)).apply();
    }

    /** Percent, 100..180 applied to long-form reading passages. */
    public int lineSpacing() {
        return clamp(prefs.getInt(KEY_LINE_SPACING, DEFAULT_LINE_SPACING), 100, 180);
    }

    public void setLineSpacing(int value) {
        prefs.edit().putInt(KEY_LINE_SPACING, clamp(value, 100, 180)).apply();
    }

    /**
     * Atomically restores only appearance settings, preserving reminders and any future
     * non-appearance entries in this preference file.
     *
     * @return true when every default was synchronously persisted to disk
     */
    public boolean resetAppearance() {
        return prefs.edit()
                .putString(KEY_THEME_ID, ThemeType.TECH.id)
                .putBoolean(KEY_FOLLOW_SYSTEM, false)
                .putBoolean(KEY_DYNAMIC_BG, true)
                .putBoolean(KEY_ANIMATIONS, true)
                .putBoolean(KEY_HAPTICS, true)
                .putBoolean(KEY_REDUCE_MOTION, false)
                .putInt(KEY_GLASS_STRENGTH, DEFAULT_GLASS)
                .putInt(KEY_CARD_ALPHA, DEFAULT_CARD_ALPHA)
                .putInt(KEY_FONT_SCALE, DEFAULT_FONT_SCALE)
                .putInt(KEY_LINE_SPACING, DEFAULT_LINE_SPACING)
                .commit();
    }

    public boolean reminderEnabled() {
        return prefs.getBoolean(KEY_REMINDER_ENABLED, false);
    }

    public int reminderHour() {
        return clamp(prefs.getInt(KEY_REMINDER_HOUR, 20), 0, 23);
    }

    public int reminderMinute() {
        return clamp(prefs.getInt(KEY_REMINDER_MINUTE, 0), 0, 59);
    }

    public void setReminder(boolean enabled, int hour, int minute) {
        prefs.edit()
                .putBoolean(KEY_REMINDER_ENABLED, enabled)
                .putInt(KEY_REMINDER_HOUR, clamp(hour, 0, 23))
                .putInt(KEY_REMINDER_MINUTE, clamp(minute, 0, 59))
                .apply();
    }

    public JsonObject exportBackup() {
        JsonObject result = new JsonObject();
        result.addProperty(KEY_THEME_ID, theme().id);
        result.addProperty(KEY_FOLLOW_SYSTEM, followSystem());
        result.addProperty(KEY_DYNAMIC_BG, dynamicBackground());
        result.addProperty(KEY_ANIMATIONS, animations());
        result.addProperty(KEY_HAPTICS, haptics());
        result.addProperty(KEY_REDUCE_MOTION, reduceMotion());
        result.addProperty(KEY_GLASS_STRENGTH, glassStrength());
        result.addProperty(KEY_CARD_ALPHA, cardAlpha());
        result.addProperty(KEY_FONT_SCALE, fontScale());
        result.addProperty(KEY_LINE_SPACING, lineSpacing());
        result.addProperty(KEY_REMINDER_ENABLED, reminderEnabled());
        result.addProperty(KEY_REMINDER_HOUR, reminderHour());
        result.addProperty(KEY_REMINDER_MINUTE, reminderMinute());
        return result;
    }

    /** Validates the full section before returning an operation that persists it. */
    public BooleanSupplier prepareRestore(JsonObject backup) {
        JsonElement themeId = backup.get(KEY_THEME_ID);
        if (themeId == null || !themeId.isJsonPrimitive() || !themeId.getAsJsonPrimitive().isString()) {
            throw invalidBackup(KEY_THEME_ID);
        }
        ThemeType type = ThemeType.fromId(themeId.getAsString());
        if (!type.id.equals(themeId.getAsString())) throw invalidBackup(KEY_THEME_ID);
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_THEME_ID, type.id);
        for (String key : new String[]{KEY_FOLLOW_SYSTEM, KEY_DYNAMIC_BG, KEY_ANIMATIONS,
                KEY_HAPTICS, KEY_REDUCE_MOTION, KEY_REMINDER_ENABLED}) {
            JsonElement value = backup.get(key);
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                throw invalidBackup(key);
            }
            editor.putBoolean(key, value.getAsBoolean());
        }
        editor.putInt(KEY_GLASS_STRENGTH, backupInt(backup, KEY_GLASS_STRENGTH, 0, 100));
        editor.putInt(KEY_CARD_ALPHA, backupInt(backup, KEY_CARD_ALPHA, 0, 100));
        editor.putInt(KEY_FONT_SCALE, backupInt(backup, KEY_FONT_SCALE, 85, 135));
        editor.putInt(KEY_LINE_SPACING, backupInt(backup, KEY_LINE_SPACING, 100, 180));
        editor.putInt(KEY_REMINDER_HOUR, backupInt(backup, KEY_REMINDER_HOUR, 0, 23));
        editor.putInt(KEY_REMINDER_MINUTE, backupInt(backup, KEY_REMINDER_MINUTE, 0, 59));
        return editor::commit;
    }

    private static int backupInt(JsonObject backup, String key, int min, int max) {
        JsonElement value = backup.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw invalidBackup(key);
        }
        try {
            int number = value.getAsBigDecimal().intValueExact();
            if (number >= min && number <= max) return number;
        } catch (ArithmeticException | NumberFormatException invalidNumber) {
            throw invalidBackup(key);
        }
        throw invalidBackup(key);
    }

    private static IllegalArgumentException invalidBackup(String key) {
        return new IllegalArgumentException("备份内的偏好设置无效：" + key);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

package com.myapp.myapplication.data.repository;

import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;

/**
 * Per-account switch for the generated scene motion. Stored in {@code user_settings} rather
 * than appearance preferences so the choice follows the account like other study settings,
 * and so no backup schema change is required.
 */
public final class SceneMotionStore {
    public static final String KEY = "scene.motion.v1";
    private SceneMotionStore() {}

    public static boolean enabledSync(AppDatabase db) {
        var record = db.userSettingDao().getByKeySync(KEY);
        return record == null || !"0".equals(record.value);
    }

    public static void set(AppDatabase db, boolean enabled) {
        db.userSettingDao().upsert(new UserSettingEntity(KEY, enabled ? "1" : "0",
                System.currentTimeMillis()));
    }
}

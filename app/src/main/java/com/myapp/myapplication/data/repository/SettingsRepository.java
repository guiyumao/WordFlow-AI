package com.myapp.myapplication.data.repository;

import androidx.lifecycle.LiveData;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.data.local.dao.UserSettingDao;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;

import java.util.function.Consumer;

/**
 * Repository managing local user preferences and theme/server configuration.
 */
public class SettingsRepository {

    public static final String KEY_THEME_MODE = "theme_mode";
    public static final String KEY_SERVER_URL = "server_url";
    public static final String KEY_CLIENT_TOKEN = "client_token";

    // LAN test default for the Android emulator (10.0.2.2 reaches the host loopback).
    // The local host already has an unrelated service on 8001, so WordFlow runs on 8002 here;
    // real phones use the same port on the detected LAN IPv4 address.
    public static final String DEFAULT_SERVER_URL = "http://10.0.2.2:8002/";

    private final UserSettingDao userSettingDao;
    private final AppExecutors executors;

    public SettingsRepository(UserSettingDao userSettingDao, AppExecutors executors) {
        this.userSettingDao = userSettingDao;
        this.executors = executors;
    }

    public LiveData<UserSettingEntity> observeSetting(String key) {
        return userSettingDao.observeByKey(key);
    }

    public void saveSetting(String key, String value) {
        executors.diskIO().execute(() ->
                userSettingDao.upsert(new UserSettingEntity(key, value, System.currentTimeMillis()))
        );
    }

    public void saveConnection(String url, String token, Runnable onSaved) {
        executors.diskIO().execute(() -> {
            long now = System.currentTimeMillis();
            userSettingDao.upsertAll(
                    new UserSettingEntity(KEY_SERVER_URL, url, now),
                    new UserSettingEntity(KEY_CLIENT_TOKEN, token, now));
            com.myapp.myapplication.core.network.RetrofitClient.updateConnectionCache(url, token);
            executors.mainThread().execute(onSaved);
        });
    }

    public void loadLegacyTheme(Consumer<String> callback) {
        executors.diskIO().execute(() -> {
            UserSettingEntity entity = userSettingDao.getByKeySync(KEY_THEME_MODE);
            executors.mainThread().execute(() -> callback.accept(entity == null ? null : entity.value));
        });
    }
}

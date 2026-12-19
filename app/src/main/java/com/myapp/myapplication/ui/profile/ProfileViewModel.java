package com.myapp.myapplication.ui.profile;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.concurrency.SingleLiveEvent;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.repository.SettingsRepository;
import com.myapp.myapplication.worker.SyncWorker;

public class ProfileViewModel extends AndroidViewModel {

    private final SettingsRepository settingsRepository;
    private final SingleLiveEvent<Boolean> saveSuccessEvent = new SingleLiveEvent<>();

    public ProfileViewModel(@NonNull Application application) {
        super(application);
        this.settingsRepository = ((WordFlowApp) application).getSettingsRepository();
    }

    public LiveData<UserSettingEntity> observeServerUrl() {
        return settingsRepository.observeSetting(SettingsRepository.KEY_SERVER_URL);
    }

    public LiveData<Boolean> getSaveSuccessEvent() {
        return saveSuccessEvent;
    }

    public LiveData<UserSettingEntity> observeClientToken() {
        return settingsRepository.observeSetting(SettingsRepository.KEY_CLIENT_TOKEN);
    }

    public boolean saveConnection(String url, String token) {
        String sanitized = url == null || url.trim().isEmpty()
                ? SettingsRepository.DEFAULT_SERVER_URL
                : url.trim();
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(sanitized);
        if (parsed == null || !parsed.username().isEmpty() || !parsed.password().isEmpty()
                || parsed.query() != null || parsed.fragment() != null
                || !token.matches("[ -~]*")) {
            return false;
        }
        settingsRepository.saveConnection(sanitized, token.trim(), () -> {
            SyncWorker.schedule(getApplication());
            saveSuccessEvent.setValue(true);
        });
        return true;
    }
}

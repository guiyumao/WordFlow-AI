package com.myapp.myapplication.core.session;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;

import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.remote.api.AuthApi;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import com.myapp.myapplication.data.repository.SettingsRepository;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * V1.3 account facade: register / login / logout / refresh-driven session, plus the local
 * database switch that enforces per-account isolation.
 */
public final class AccountSession {

    public interface ResultCallback<T> {
        void onSuccess(T data);

        void onError(String message);
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AccountSession() {
    }

    public static boolean isLoggedIn(Context context) {
        return AccountStore.get(context).hasSession();
    }

    public static String username(Context context) {
        return AccountStore.get(context).username();
    }

    private static AuthApi api(Context context) {
        WordFlowApp app = (WordFlowApp) context.getApplicationContext();
        return RetrofitClient.createAuthService(app.getDatabase().userSettingDao());
    }

    private static AuthDtos.DeviceInfo device(Context context) {
        String model = Build.MANUFACTURER + " " + Build.MODEL;
        return new AuthDtos.DeviceInfo(AccountStore.get(context).deviceId(), model.trim(), "1.3.0");
    }

    public static void register(Context context, String username, String password,
                                ResultCallback<AuthDtos.AuthData> callback) {
        AuthApi api = api(context);
        Call<AuthDtos.Envelope<AuthDtos.AuthData>> call =
                api.register(new AuthDtos.RegisterRequest(username, password, device(context)));
        enqueue(context, call, callback, true);
    }

    public static void login(Context context, String username, String password,
                             ResultCallback<AuthDtos.AuthData> callback) {
        AuthApi api = api(context);
        Call<AuthDtos.Envelope<AuthDtos.AuthData>> call =
                api.login(new AuthDtos.LoginRequest(username, password, device(context)));
        enqueue(context, call, callback, true);
    }

    /** Refresh is attempted silently; returns whether a valid session is still available. */
    public static void refresh(Context context, ResultCallback<Boolean> callback) {
        AccountStore store = AccountStore.get(context);
        if (!store.hasSession()) {
            MAIN.post(() -> callback.onSuccess(false));
            return;
        }
        String epoch = store.epoch();
        String previous = store.refreshToken();
        if (!store.bound(currentServer(context), epoch)) {
            callback.onSuccess(false);
            return;
        }
        AuthApi api = api(context);
        Call<AuthDtos.Envelope<AuthDtos.AuthData>> call =
                api.refresh(new AuthDtos.RefreshRequest(previous, device(context)));
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AuthDtos.Envelope<AuthDtos.AuthData>> call,
                                   Response<AuthDtos.Envelope<AuthDtos.AuthData>> response) {
                AuthDtos.AuthData data = response.body() == null ? null : response.body().data;
                if (!response.isSuccessful() || data == null || data.accessToken == null) {
                    MAIN.post(() -> callback.onSuccess(false));
                    return;
                }
                boolean ok = store.updateTokens(epoch, previous, data.accessToken, data.refreshToken);
                MAIN.post(() -> callback.onSuccess(ok));
            }

            @Override
            public void onFailure(Call<AuthDtos.Envelope<AuthDtos.AuthData>> call, Throwable t) {
                // Network failure does NOT invalidate the local session.
                MAIN.post(() -> callback.onError("网络不可用：" + t.getMessage()));
            }
        });
    }

    public static void logout(Context context, ResultCallback<Boolean> callback) {
        AccountStore store = AccountStore.get(context);
        AuthDtos.LogoutRequest request = new AuthDtos.LogoutRequest();
        request.refreshToken = store.refreshToken();
        String epoch = store.epoch();
        if (!store.bound(currentServer(context), epoch)) {
            finishLogout(context, callback);
            return;
        }
        AuthApi api = RetrofitClient.createService(((WordFlowApp) context.getApplicationContext())
                .getDatabase().userSettingDao(), AuthApi.class);
        Call<AuthDtos.Envelope<Object>> call = api.logout(request);
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AuthDtos.Envelope<Object>> call,
                                   Response<AuthDtos.Envelope<Object>> response) {
                if (epoch.equals(store.epoch())) finishLogout(context, callback);
            }

            @Override
            public void onFailure(Call<AuthDtos.Envelope<Object>> call, Throwable t) {
                // Even if the server is unreachable, local data must stop being shown.
                if (epoch.equals(store.epoch())) finishLogout(context, callback);
            }
        });
    }

    private static void finishLogout(Context context, ResultCallback<Boolean> callback) {
        AccountStore.get(context).clear();
        switchDatabase(context, "");
        MAIN.post(() -> callback.onSuccess(true));
    }

    public static void switchDatabase(Context context, String userId) {
        // Stop every queued worker for the previous account before the Room file changes.
        androidx.work.WorkManager.getInstance(context).cancelUniqueWork("wordflow-manual-sync");
        androidx.work.WorkManager.getInstance(context).cancelUniqueWork("wordflow-periodic-sync");
        WordFlowApp app = (WordFlowApp) context.getApplicationContext();
        app.rebuildForAccount(userId);
    }

    private static void enqueue(Context context, Call<AuthDtos.Envelope<AuthDtos.AuthData>> call,
                                ResultCallback<AuthDtos.AuthData> callback, boolean switchDb) {
        Context appContext = context.getApplicationContext();
        String endpoint = currentServer(context);
        String before = AccountStore.get(context).epoch();
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AuthDtos.Envelope<AuthDtos.AuthData>> c,
                                   Response<AuthDtos.Envelope<AuthDtos.AuthData>> response) {
                AuthDtos.AuthData data = response.body() == null ? null : response.body().data;
                if (!response.isSuccessful() || data == null || data.accessToken == null
                        || data.user == null) {
                    String message = response.body() != null && response.body().message != null
                            ? response.body().message : "请求失败（HTTP " + response.code() + "）";
                    MAIN.post(() -> callback.onError(message));
                    return;
                }
                if (data.user.id == null || data.user.id.trim().isEmpty()
                        || data.refreshToken == null || data.refreshToken.isEmpty()
                        || !endpoint.equals(currentServer(appContext))
                        || !before.equals(AccountStore.get(appContext).epoch())) {
                    callback.onError("连接或会话已变化，请重新登录");
                    return;
                }
                String identity = AccountScope.identity(data.instanceId, endpoint, data.user.id);
                AccountStore.get(appContext).save(data.accessToken, data.refreshToken,
                        data.user.id, data.user.username,
                        AccountScope.databaseNameFor(identity), endpoint);
                if (switchDb) {
                    switchDatabase(appContext, identity);
                    com.myapp.myapplication.worker.SyncWorker.schedule(appContext);
                }
                MAIN.post(() -> callback.onSuccess(data));
            }

            @Override
            public void onFailure(Call<AuthDtos.Envelope<AuthDtos.AuthData>> c, Throwable t) {
                MAIN.post(() -> callback.onError("无法连接服务器：" + t.getMessage()));
            }
        });
    }

    /** Blocks briefly to keep the UI honest about whether the configured server is reachable. */
    public static void pingServer(Context context, ResultCallback<String> callback) {
        AuthApi api = api(context);
        IO.execute(() -> {
            try {
                Response<AuthDtos.Envelope<AuthDtos.HealthData>> response = api.ready().execute();
                AuthDtos.HealthData data = response.body() == null ? null : response.body().data;
                if (response.isSuccessful() && data != null) {
                    // /health/ready 在数据库探测失败时仍返回 HTTP 200，只有 status 变成 not_ready，
                    // 所以前缀必须跟着 status 走，否则会出现“服务正常 · not_ready”的自相矛盾文案。
                    boolean healthy = "ready".equals(data.status);
                    MAIN.post(() -> callback.onSuccess(
                            (healthy ? "服务正常" : "服务异常") + " · " + data.status
                                    + " · 数据库 " + data.database
                                    + " · v" + data.appVersion));
                } else {
                    MAIN.post(() -> callback.onError("服务器返回 HTTP " + response.code()));
                }
            } catch (Exception e) {
                MAIN.post(() -> callback.onError("连接失败：" + e.getMessage()));
            }
        });
    }

    public static String currentServer(Context context) {
        WordFlowApp app = (WordFlowApp) context.getApplicationContext();
        return RetrofitClient.resolveBaseUrl(app.getDatabase().userSettingDao());
    }
}

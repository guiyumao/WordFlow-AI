package com.myapp.myapplication.core.network;

import android.content.Context;

import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.core.session.ConnectionPrefs;
import com.myapp.myapplication.data.local.dao.UserSettingDao;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.remote.api.AuthApi;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import com.myapp.myapplication.data.repository.SettingsRepository;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Authenticator;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Route;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Provides Retrofit instances configured with the user's backend URL and AI-safe timeouts.
 *
 * <p>V1.3 additions: every request carries the current account's Bearer token (when logged in),
 * and a 401 triggers a single refresh-token exchange before the request is retried. Tokens are
 * never logged; only the request line and status are.</p>
 */
public final class RetrofitClient {

    private static final Object REFRESH_LOCK = new Object();
    private static volatile String cachedBaseUrl;
    private static volatile String cachedClientToken;

    private RetrofitClient() {
    }

    /**
     * Room forbids main-thread queries, so UI code reads the cached value only. The cache is
     * filled by {@link #warm(UserSettingDao)} on a background thread (app start + after save).
     */
    public static String resolveBaseUrl(UserSettingDao settingDao) {
        String url = cachedBaseUrl;
        if (url == null && !isMainThread()) {
            warm(settingDao);
            url = cachedBaseUrl;
        }
        if (url == null) url = SettingsRepository.DEFAULT_SERVER_URL;
        return url.endsWith("/") ? url : url + "/";
    }

    public static String cachedBaseUrl() {
        String url = cachedBaseUrl;
        if (url == null) url = SettingsRepository.DEFAULT_SERVER_URL;
        return url.endsWith("/") ? url : url + "/";
    }

    /** Loads the persisted server URL / client token; must be called off the main thread. */
    public static void warm(UserSettingDao settingDao) {
        String url = SettingsRepository.DEFAULT_SERVER_URL;
        String token = "";
        // Device-level setting first: a Room database is per account, so a URL saved before login
        // would be lost the moment the account database is opened.
        android.content.Context context;
        try {
            context = AppContextHolder.context();
        } catch (IllegalStateException ignored) {
            context = null;
        }
        if (context != null) {
            String saved = ConnectionPrefs.serverUrl(context, "");
            if (!saved.isEmpty()) {
                url = saved;
                token = ConnectionPrefs.clientToken(context);
            }
        }
        if (context != null && !ConnectionPrefs.serverUrl(context, "").isEmpty()) {
            cachedBaseUrl = url.endsWith("/") ? url : url + "/";
            cachedClientToken = token;
            return;
        }
        for (UserSettingEntity setting : settingDao.getConnectionSettings()) {
            if (SettingsRepository.KEY_SERVER_URL.equals(setting.key)
                    && !setting.value.trim().isEmpty()) {
                url = setting.value.trim();
            } else if (SettingsRepository.KEY_CLIENT_TOKEN.equals(setting.key)) {
                token = setting.value;
            }
        }
        cachedBaseUrl = url.endsWith("/") ? url : url + "/";
        cachedClientToken = token;
    }

    public static void updateConnectionCache(String url, String token) {
        if (url != null && !url.trim().isEmpty()) {
            String normalized = url.trim();
            cachedBaseUrl = normalized.endsWith("/") ? normalized : normalized + "/";
        }
        if (token != null) cachedClientToken = token;
        try {
            ConnectionPrefs.save(AppContextHolder.context(), url, token);
        } catch (IllegalStateException ignored) {
            // Application context is installed in WordFlowApp.onCreate; before that there is no
            // place to persist, and the in-memory cache above is still correct.
        }
    }

    private static boolean isMainThread() {
        return android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
    }

    public static <T> T createService(UserSettingDao settingDao, Class<T> serviceClass) {
        String baseUrl = resolveBaseUrl(settingDao);
        String clientToken = cachedClientToken == null ? "" : cachedClientToken;
        AccountStore store = AccountStore.get(AppContextHolder.context());

        String storedEpoch = store.epoch();
        if (storedEpoch.isEmpty() && store.hasSession()) {
            // Legacy session without endpoint/epoch: adopt it before capturing the epoch,
            // otherwise the guard below rejects every call without ever hitting the network.
            store.adoptLegacy(baseUrl);
            storedEpoch = store.epoch();
        }
        final String epoch = storedEpoch;
        HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
        logging.setLevel(HttpLoggingInterceptor.Level.BASIC);

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false)
                .addInterceptor(chain -> {
                    Request request = chain.request();
                    String access;
                    synchronized (store) {
                        if (!epoch.equals(store.epoch()) || (store.hasSession() && !store.bound(baseUrl, epoch)))
                            throw new IOException("服务器或会话已变化，请重新登录");
                        access = store.accessToken();
                    }
                    if (!access.isEmpty()) {
                        request = request.newBuilder().header("Authorization", "Bearer " + access).build();
                    }
                    if (!clientToken.isEmpty()) {
                        request = request.newBuilder().header("X-Client-Token", clientToken).build();
                    }
                    return chain.proceed(request);
                })
                .authenticator(new TokenRefreshAuthenticator(baseUrl, store, epoch))
                .addInterceptor(logging)
                .build();

        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(serviceClass);
    }

    /** Bare service used for login/register/refresh; it must not recurse into the authenticator. */
    public static AuthApi createAuthService(UserSettingDao settingDao) {
        String baseUrl = resolveBaseUrl(settingDao);
        OkHttpClient bare = new OkHttpClient.Builder().followRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(bare)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AuthApi.class);
    }

    /**
     * Handles a 401 once: exchange the stored refresh token for a new pair, then retry.
     * A failed refresh clears the local session instead of looping.
     */
    private static final class TokenRefreshAuthenticator implements Authenticator {

        private final String baseUrl;
        private final AccountStore store;
        private final String epoch;

        TokenRefreshAuthenticator(String baseUrl, AccountStore store, String epoch) {
            this.epoch = epoch;
            this.baseUrl = baseUrl;
            this.store = store;
        }

        @Override
        public Request authenticate(Route route, Response response) throws IOException {
            if (response.request().header("Authorization") == null
                    || response.request().header("X-WF-Retry") != null) {
                return null;
            }
            synchronized (REFRESH_LOCK) {
                String current;
                String refresh;
                synchronized (store) {
                    if (!store.bound(baseUrl, epoch)) return null;
                    current = store.accessToken();
                    refresh = store.refreshToken();
                }
                String used = response.request().header("Authorization").replace("Bearer ", "");
                if (!current.isEmpty() && !current.equals(used)) {
                    // Another thread already refreshed while this request was in flight.
                    return response.request().newBuilder()
                            .header("Authorization", "Bearer " + current)
                            .header("X-WF-Retry", "1")
                            .build();
                }

                if (refresh.isEmpty()) return null;
                AuthApi api = bareAuthApi(baseUrl);
                try {
                    retrofit2.Response<AuthDtos.Envelope<AuthDtos.AuthData>> refreshed =
                            api.refresh(new AuthDtos.RefreshRequest(refresh,
                                    new AuthDtos.DeviceInfo(store.deviceId(), android.os.Build.MODEL,
                                            "1.3.0"))).execute();
                    AuthDtos.AuthData data = refreshed.body() == null ? null : refreshed.body().data;
                    if (!refreshed.isSuccessful() || data == null || data.accessToken == null) {
                        // Keep offline data accessible during an outage.
                        return null;
                    }
                    if (!store.updateTokens(epoch, refresh, data.accessToken, data.refreshToken)) return null;
                    return response.request().newBuilder()
                            .header("Authorization", "Bearer " + data.accessToken)
                            .header("X-WF-Retry", "1")
                            .build();
                } catch (Exception e) {
                    return null;
                }
            }
        }
    }

    private static AuthApi bareAuthApi(String baseUrl) {
        OkHttpClient bare = new OkHttpClient.Builder().followRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(bare)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AuthApi.class);
    }

    /** Holds the application context for token access without threading it through every call. */
    public static final class AppContextHolder {
        private static Context context;

        private AppContextHolder() {
        }

        public static void install(Context applicationContext) {
            context = applicationContext;
        }

        static Context context() {
            if (context == null) {
                throw new IllegalStateException("AppContextHolder.install() must run in Application.onCreate");
            }
            return context;
        }
    }
}

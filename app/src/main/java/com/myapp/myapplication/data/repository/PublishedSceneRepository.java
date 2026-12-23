package com.myapp.myapplication.data.repository;

import android.content.Context;
import android.content.SharedPreferences;

import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.ai.PublishedSceneStore;
import com.myapp.myapplication.core.ai.PublishedSceneSync;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.SceneDtos;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Response;

/**
 * Reads scenes released from the web content console (GET /api/v1/scenes) for the Android learner.
 *
 * <p>P10 hardening:</p>
 * <ul>
 *   <li>cache is bound to one scope "{server}|{userId}": another account or another server
 *       instance never sees the previous learner's released scenes (logout clears the snapshot);</li>
 *   <li>all pages are fetched before anything is replaced, so a failure half way through keeps the
 *       last complete list instead of storing a truncated one;</li>
 *   <li>an empty list from the server is a successful answer ("nothing published"), never confused
 *       with a failed request (which keeps the cache and reports a note);</li>
 *   <li>one request at a time: callers arriving during a refresh share its result (debounce);
 *       automatic refreshes obey a throttle and exponential backoff after failures.</li>
 * </ul>
 */
public final class PublishedSceneRepository {

    /** Immutable view of the repository handed to the academy UI. */
    public static final class State {
        public final List<MemoryLesson> lessons;
        /** This state came from a fresh network answer (false when served from cache). */
        public final boolean fromServer;
        public final boolean loggedIn;
        /** A request is currently running. */
        public final boolean syncing;
        /** The last network attempt failed or was rejected; cache is still being shown. */
        public final boolean failed;
        /** Short user-facing note; empty when nominal. */
        public final String note;
        /** Epoch ms of the last successful sync of the current scope (0 when never). */
        public final long syncedAt;
        public final int failures;

        State(List<MemoryLesson> lessons, boolean fromServer, boolean loggedIn, boolean syncing,
              boolean failed, String note, long syncedAt, int failures) {
            this.lessons = lessons == null ? new ArrayList<>() : lessons;
            this.fromServer = fromServer;
            this.loggedIn = loggedIn;
            this.syncing = syncing;
            this.failed = failed;
            this.note = note == null ? "" : note;
            this.syncedAt = syncedAt;
            this.failures = failures;
        }
    }

    public interface Callback {
        void onState(State state);
    }

    private static final String PREFS = "wf_published_scenes";
    private static final String KEY_SCOPE = "scope";
    private static final String KEY_LESSONS = "lessons";
    private static final String KEY_SYNCED_AT = "synced_at";
    private static final int PAGE_LIMIT = PublishedSceneSync.PAGE_SIZE;

    private final Context context;
    private final AppDatabase database;
    private final AppExecutors executors;
    private final Object lock = new Object();
    private final List<Callback> waiters = new ArrayList<>();

    private boolean inFlight;
    private volatile List<MemoryLesson> current = new ArrayList<>();
    private volatile long syncedAt;
    private volatile long lastAttemptAt;
    private volatile int failures;
    private volatile String lastNote = "";
    private volatile boolean lastFailed;

    public PublishedSceneRepository(Context context, AppDatabase database, AppExecutors executors) {
        this.context = context.getApplicationContext();
        this.database = database;
        this.executors = executors;
    }

    /** Identity of the data this repository may show: server instance + signed-in account. */
    private String scope() {
        if (!AccountSession.isLoggedIn(context)) return "";
        String user = AccountStore.get(context).userId();
        if (user == null || user.isEmpty()) return "";
        return RetrofitClient.cachedBaseUrl() + "|" + user;
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private List<MemoryLesson> readCache(String scope) {
        if (scope.isEmpty()) return new ArrayList<>();
        SharedPreferences prefs = prefs();
        if (!scope.equals(prefs.getString(KEY_SCOPE, ""))) return new ArrayList<>();
        return PublishedSceneStore.parse(prefs.getString(KEY_LESSONS, ""));
    }

    /**
     * Drops the previous account's snapshot immediately, then loads this scope's cache from disk so
     * MemoryActivity can merge it without blocking. Called on app start and after every account
     * switch / logout.
     */
    public void warm() {
        synchronized (lock) {
            current = new ArrayList<>();
            syncedAt = 0;
            lastAttemptAt = 0;
            failures = 0;
            lastNote = "";
            lastFailed = false;
        }
        PublishedSceneStore.remember(null);
        final String scope = scope();
        // 未登录（含退出登录后的瞬间）：上一账号留在设备上的线上场景缓存一并清掉。
        if (scope.isEmpty()) {
            prefs().edit().clear().apply();
            return;
        }
        executors.diskIO().execute(() -> {
            List<MemoryLesson> cached = readCache(scope);
            long at = prefs().getLong(KEY_SYNCED_AT, 0);
            executors.mainThread().execute(() -> {
                synchronized (lock) {
                    if (!scope.equals(scope())) return;
                    // A fresher answer (even an empty published list) already landed: keep it.
                    if (syncedAt > 0 || !current.isEmpty()) return;
                    current = cached;
                    syncedAt = at;
                    if (!cached.isEmpty()) PublishedSceneStore.remember(cached);
                }
            });
        });
    }

    /** Delivers the current in-memory state (cache first) without touching the network. */
    public void deliverCached(Callback callback) {
        final State snapshot = state(false, inFlight, false);
        executors.mainThread().execute(() -> callback.onState(snapshot));
    }

    /**
     * Refreshes from the server unless the same request is already running.
     *
     * @param force true for an explicit learner action (pull to refresh / retry button): skips the
     *              throttle and backoff window; false for automatic triggers.
     * @param callback always invoked (shared with the in-flight request when one exists).
     */
    public void refresh(boolean force, Callback callback) {
        final long now = System.currentTimeMillis();
        boolean start = false;
        State immediate = null;
        synchronized (lock) {
            if (inFlight) {
                waiters.add(callback);
                return;
            }
            if (!force && !PublishedSceneSync.mayAutoRefresh(now, lastAttemptAt, syncedAt, failures)) {
                immediate = state(false, false, false);
            } else {
                inFlight = true;
                lastAttemptAt = now;
                waiters.add(callback);
                start = true;
            }
        }
        if (immediate != null) {
            final State cacheOnly = immediate;
            executors.mainThread().execute(() -> callback.onState(cacheOnly));
            return;
        }
        if (start) executors.networkIO().execute(this::runRefresh);
    }

    private void runRefresh() {
        final boolean loggedIn = AccountSession.isLoggedIn(context);
        final String scopeAtStart = scope();
        List<MemoryLesson> fetched = null;
        boolean fromServer = false;
        String note = "";
        boolean failed = false;
        long successAt = 0;
        if (loggedIn) {
            try {
                WordFlowApiService api = RetrofitClient.createService(database.userSettingDao(),
                        WordFlowApiService.class);
                List<SceneDtos.Item> all = new ArrayList<>();
                int offset = 0, pages = 0, total = -1;
                while (true) {
                    Response<ApiResponse<SceneDtos.Page>> resp = api.publishedScenes(PAGE_LIMIT, offset).execute();
                    ApiResponse<SceneDtos.Page> body = resp.body();
                    if (!resp.isSuccessful() || body == null || body.code != 0 || body.data == null) {
                        failed = true;
                        int code = resp.code();
                        if (code == 401) {
                            note = "登录已失效，请重新登录后同步线上场景";
                        } else if (code > 0) {
                            note = "服务器未返回线上场景（HTTP " + code + "），已显示上次同步的内容";
                        } else {
                            note = "服务器响应异常，已显示上次同步的内容";
                        }
                        break;
                    }
                    SceneDtos.Page page = body.data;
                    List<SceneDtos.Item> items = page.items == null ? new ArrayList<>() : page.items;
                    total = page.total;
                    all.addAll(items);
                    pages++;
                    offset += items.size();
                    if (items.isEmpty() || !PublishedSceneSync.hasMore(all.size(), total, pages)) break;
                }
                if (!failed) {
                    // Nothing is replaced before every page arrived: a half-downloaded list must
                    // never overwrite the last complete one.
                    fetched = PublishedSceneStore.fromItems(all);
                    fromServer = true;
                    successAt = System.currentTimeMillis();
                    if (total > all.size()) {
                        note = "线上场景未全部同步（" + all.size() + "/" + total + "），已显示取得的 " + fetched.size() + " 条";
                    }
                }
            } catch (Exception error) {
                failed = true;
                note = "暂时连不上服务器，已显示上次同步的线上场景";
            }
        }
        List<Callback> notify;
        State result;
        final boolean sameScope = scopeAtStart.equals(scope());
        boolean commit = fromServer && loggedIn && sameScope;
        synchronized (lock) {
            if (commit) {
                current = fetched;
                syncedAt = successAt;
                failures = 0;
                lastFailed = false;
                lastNote = note;
            } else if (!sameScope) {
                // The account or server changed mid-flight: this answer belongs to nobody now.
            } else if (failed && loggedIn) {
                failures = Math.min(failures + 1, 10);
                lastFailed = true;
                lastNote = note;
            } else if (!loggedIn) {
                // Session ended while the request was running: never show anything for it.
                current = new ArrayList<>();
                syncedAt = 0;
                failures = 0;
                lastFailed = false;
                lastNote = "";
            }
            inFlight = false;
            notify = new ArrayList<>(waiters);
            waiters.clear();
            result = state(fromServer && commit, false, failed && loggedIn && sameScope);
        }
        if (commit) {
            prefs().edit()
                    .putString(KEY_SCOPE, scopeAtStart)
                    .putString(KEY_LESSONS, PublishedSceneStore.serialize(fetched))
                    .putLong(KEY_SYNCED_AT, successAt)
                    .apply();
            PublishedSceneStore.remember(fetched);
        }
        final State snapshot = result;
        for (Callback callback : notify) {
            executors.mainThread().execute(() -> callback.onState(snapshot));
        }
    }

    private State state(boolean fromServer, boolean syncing, boolean failed) {
        return new State(new ArrayList<>(current), fromServer, AccountSession.isLoggedIn(context), syncing,
                failed, lastNote, syncedAt, failures);
    }
}
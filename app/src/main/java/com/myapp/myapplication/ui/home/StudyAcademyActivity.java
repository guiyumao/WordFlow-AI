package com.myapp.myapplication.ui.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.gson.Gson;
import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.repository.PublishedSceneRepository;
import com.myapp.myapplication.databinding.ActivityStudyAcademyBinding;
import com.myapp.myapplication.databinding.ItemStudySceneBinding;
import com.myapp.myapplication.ui.ai.MemoryActivity;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 学堂：线上发布场景（内容管理端）+ 内置精选。
 *
 * <p>P10: cache-first rendering, pull-to-refresh, refresh when returning to the foreground after
 * the cached copy went stale, automatic catch-up sync when connectivity returns after a failure,
 * a visible last-sync time / failure note / retry button, and every published card opens exactly
 * its own (sceneId, version) content.</p>
 */
public final class StudyAcademyActivity extends AppCompatActivity {
    private static final String EXTRA_PACK = "study_pack";
    private static final String EXTRA_SEARCH = "study_search_on_open";
    private static final String SEARCH_PREFS = "study_search_history";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_HISTORY = 8;
    private final List<String> searchHistory = new ArrayList<>();
    private android.content.SharedPreferences searchPrefs;
    private final ExecutorService imageLoader = Executors.newSingleThreadExecutor();
    private final HashMap<String, Bitmap> images = new HashMap<>();
    private final java.util.HashSet<String> loadingPhotos = new java.util.HashSet<>();
    private final Gson gson = new Gson();
    private ActivityStudyAcademyBinding binding;
    private String pack;
    private PublishedSceneRepository sceneRepository;
    private PublishedSceneRepository.State online;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean resumedOnce;

    public static Intent open(Context context, String pack, boolean search) {
        return new Intent(context, StudyAcademyActivity.class).putExtra(EXTRA_PACK, pack)
                .putExtra(EXTRA_SEARCH, search);
    }

    @Override protected void onCreate(Bundle state) {
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        pack = getIntent().getStringExtra(EXTRA_PACK);
        binding = ActivityStudyAcademyBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        binding.academyBack.setOnClickListener(v -> finish());
        binding.academyVocab.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_NAV_TARGET, R.id.vocabularyFragment)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        binding.academyAll.setOnClickListener(v -> startActivity(MemoryActivity.openLibrary(this, pack)));
        binding.academyHistory.setOnClickListener(v -> startActivity(MemoryActivity.openHistory(this, pack)));
        binding.academyOnlineRetry.setOnClickListener(v -> refreshOnline(true));
        binding.academyScroll.setListener(new PullRefreshScrollView.Listener() {
            @Override public void onPull(float progress, boolean armed) {
                if (online == null || !online.loggedIn) return;
                binding.academyRefreshHint.setVisibility(View.VISIBLE);
                binding.academyRefreshHint.setText(armed ? "松开立即刷新" : "下拉刷新线上场景");
            }

            @Override public void onRelease(boolean trigger) {
                if (trigger && online != null && online.loggedIn) refreshOnline(true);
                else if (online == null || !online.loggedIn || !online.syncing) {
                    binding.academyRefreshHint.setVisibility(View.GONE);
                }
            }
        });
        binding.academyQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { render(text.toString()); }
        });
        searchPrefs = getSharedPreferences(SEARCH_PREFS, MODE_PRIVATE);
        loadHistory();
        renderHistory();
        binding.academyHistoryClear.setOnClickListener(v -> clearHistory());
        binding.academyQuery.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            recordSearch(binding.academyQuery.getText().toString());
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        render(binding.academyQuery.getText().toString());
        sceneRepository = ((WordFlowApp) getApplication()).getPublishedSceneRepository();
        // Cache first: whatever was synced before shows immediately, then the network answer lands.
        sceneRepository.deliverCached(this::applyState);
        refreshOnline(false);
        if (state == null && getIntent().getBooleanExtra(EXTRA_SEARCH, false)) {
            binding.academyQuery.requestFocus();
            binding.academyQuery.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    getSystemService(InputMethodManager.class)
                            .showSoftInput(binding.academyQuery, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        } else if (state == null) {
            binding.academyBack.requestFocus();
        }
    }

    /** @param force true for pull-to-refresh / retry / network-regained (skips throttle + backoff). */
    private void refreshOnline(boolean force) {
        if (sceneRepository == null) return;
        if (force && online != null && online.loggedIn) {
            binding.academyRefreshHint.setVisibility(View.VISIBLE);
            binding.academyRefreshHint.setText("正在同步线上场景…");
        }
        sceneRepository.refresh(force, this::applyState);
    }

    private void applyState(PublishedSceneRepository.State state) {
        if (isDestroyed() || isFinishing() || state == null) return;
        online = state;
        if (state.syncing) {
            binding.academyRefreshHint.setVisibility(state.loggedIn ? View.VISIBLE : View.GONE);
            binding.academyRefreshHint.setText("正在同步线上场景…");
        } else {
            binding.academyRefreshHint.setVisibility(View.GONE);
        }
        render(binding.academyQuery.getText().toString());
    }

    /** Scenes released from the admin console; matched with the same keywords as the built-in list. */
    private List<MemoryLesson> filterOnline(String query) {
        List<MemoryLesson> all = online == null ? new ArrayList<>() : online.lessons;
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        List<MemoryLesson> visible = new ArrayList<>();
        for (MemoryLesson lesson : all) {
            if (normalized.isEmpty() || onlineHaystack(lesson).contains(normalized)) visible.add(lesson);
        }
        return visible;
    }

    private static String onlineHaystack(MemoryLesson lesson) {
        return (safe(lesson.scene) + " " + safe(lesson.phrase) + " " + safe(lesson.meaning) + " "
                + safe(lesson.target) + " " + safe(lesson.first) + " " + safe(lesson.firstZh))
                .toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String clock(long epochMs) {
        if (epochMs <= 0) return "";
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(epochMs));
    }

    private String onlineStatus(PublishedSceneRepository.State state, List<MemoryLesson> visible, String query) {
        if (state == null || !state.loggedIn) return "";
        List<MemoryLesson> all = state.lessons;
        if (state.syncing && all.isEmpty()) return "正在同步管理端发布的场景…";
        String synced = state.syncedAt > 0 ? "上次同步 " + clock(state.syncedAt) : "";
        if (state.failed) {
            String tail = all.isEmpty() ? synced : "（" + all.size() + " 条" + (synced.isEmpty() ? "" : " · " + synced) + "）";
            return state.note + tail;
        }
        if (all.isEmpty()) {
            return synced.isEmpty() ? "管理端暂未发布场景" : "管理端暂未发布场景 · " + synced;
        }
        if (visible.isEmpty() && query != null && !query.trim().isEmpty()) {
            return "线上场景里没有匹配「" + query.trim() + "」 · 共 " + all.size() + " 条";
        }
        String base = "已发布 " + all.size() + " 条 · 来自内容管理端";
        if (state.syncing) return base + " · 正在同步…";
        return synced.isEmpty() ? base : base + " · " + synced;
    }

    private void renderOnline(PublishedSceneRepository.State state, List<MemoryLesson> visible, String query) {
        boolean show = state != null && state.loggedIn;
        binding.academyOnlineTitle.setVisibility(show ? View.VISIBLE : View.GONE);
        binding.academyOnlineBar.setVisibility(show ? View.VISIBLE : View.GONE);
        String status = onlineStatus(state, visible, query);
        binding.academyOnlineStatus.setText(status);
        binding.academyOnlineRetry.setVisibility(show && state.failed && !state.syncing ? View.VISIBLE : View.GONE);
        binding.academyOnlineCards.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        for (MemoryLesson lesson : visible) {
            var row = ItemStudySceneBinding.inflate(getLayoutInflater(), binding.academyOnlineCards, false);
            row.scenePhoto.setVisibility(View.GONE);
            row.sceneName.setText(safe(lesson.scene));
            row.scenePhrase.setText(lesson.phrase + " · " + safe(lesson.meaning));
            row.sceneDescription.setText(safe(lesson.first));
            row.sceneCredit.setText("线上 v" + lesson.version);
            row.getRoot().setOnClickListener(v -> {
                recordSearch(query);
                startActivity(MemoryActivity.openLesson(this, gson.toJson(lesson), pack));
            });
            row.sceneCredit.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("线上发布场景")
                    .setMessage("场景：" + safe(lesson.scene) + "\n固定搭配：" + lesson.phrase
                            + "\n中文释义：" + safe(lesson.meaning)
                            + "\n版本：v" + lesson.version + "（场景编号 " + lesson.sceneId + "）"
                            + "\n\n由内容管理端审核发布，登录后自动同步；离线时使用上次同步的版本。"
                            + "卡片按场景编号与版本打开，内容不会与其他场景串用。")
                    .setNegativeButton("关闭", null).show());
            binding.academyOnlineCards.addView(row.getRoot());
        }
    }

    private void render(String query) {
        var scenes = StudySceneCatalog.search(query);
        List<MemoryLesson> onlineVisible = filterOnline(query);
        binding.academyHistoryPanel.setVisibility(
                (query == null || query.trim().isEmpty()) && !searchHistory.isEmpty()
                        ? View.VISIBLE : View.GONE);
        binding.academyCards.removeAllViews();
        binding.academyOnlineCards.removeAllViews();
        renderOnline(online, onlineVisible, query);
        binding.academyEmpty.setVisibility(scenes.isEmpty() && onlineVisible.isEmpty() ? View.VISIBLE : View.GONE);
        for (StudySceneCatalog.Scene scene : scenes) {
            var row = ItemStudySceneBinding.inflate(getLayoutInflater(), binding.academyCards, false);
            row.sceneName.setText(scene.label());
            row.scenePhrase.setText(scene.phrase());
            row.sceneDescription.setText(scene.description());
            row.getRoot().setOnClickListener(v -> {
                recordSearch(query);
                startActivity(MemoryActivity.open(this, scene.phrase(), pack));
            });
            row.sceneCredit.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("配图来源")
                    .setMessage(scene.credit() + "\n" + scene.license() + "\n缩略图已为卡片裁切")
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("打开原图", (dialog, which) -> {
                        var source = new Intent(Intent.ACTION_VIEW, Uri.parse(scene.sourceUrl()));
                        try { startActivity(source); }
                        catch (android.content.ActivityNotFoundException ignored) {
                            new AlertDialog.Builder(this).setMessage(scene.sourceUrl()).setPositiveButton("关闭", null).show();
                        }
                    }).show());
            binding.academyCards.addView(row.getRoot());
            row.scenePhoto.setTag(scene.photo());
            Bitmap bitmap = images.get(scene.photo());
            if (bitmap == null && loadingPhotos.add(scene.photo())) {
                imageLoader.execute(() -> {
                    var options = new BitmapFactory.Options();
                    options.inSampleSize = 2;
                    Bitmap result = null;
                    try (var stream = getAssets().open("scene_photos/" + scene.photo())) {
                        result = BitmapFactory.decodeStream(stream, null, options);
                    } catch (IOException ignored) { /* The scene stays usable without the thumbnail. */ }
                    Bitmap loaded = result;
                    runOnUiThread(() -> {
                        if (isDestroyed() || isFinishing()) return;
                        loadingPhotos.remove(scene.photo());
                        if (loaded == null) return;
                        images.put(scene.photo(), loaded);
                        for (int i = 0; i < binding.academyCards.getChildCount(); i++) {
                            android.widget.ImageView view = binding.academyCards.getChildAt(i)
                                    .findViewById(R.id.scene_photo);
                            if (scene.photo().equals(view.getTag())) view.setImageBitmap(loaded);
                        }
                    });
                });
            } else {
                row.scenePhoto.setImageBitmap(bitmap);
            }
        }
    }

    /* ---------- 搜索记录：本地保存最近 8 条，清空后不再展示 ---------- */
    private void loadHistory() {
        searchHistory.clear();
        try {
            String json = searchPrefs.getString(KEY_HISTORY, "[]");
            String[] items = gson.fromJson(json, String[].class);
            if (items != null) {
                for (String item : items) {
                    String term = item == null ? "" : item.trim();
                    if (!term.isEmpty() && !searchHistory.contains(term)) {
                        searchHistory.add(term);
                        if (searchHistory.size() >= MAX_HISTORY) break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // 损坏的历史记录直接忽略，不影响搜索
        }
    }

    private void recordSearch(String raw) {
        if (searchPrefs == null) return;
        String term = raw == null ? "" : raw.trim();
        if (term.isEmpty()) return;
        searchHistory.remove(term);
        searchHistory.add(0, term);
        while (searchHistory.size() > MAX_HISTORY) {
            searchHistory.remove(searchHistory.size() - 1);
        }
        searchPrefs.edit().putString(KEY_HISTORY, gson.toJson(searchHistory)).apply();
        renderHistory();
    }

    private void clearHistory() {
        searchHistory.clear();
        if (searchPrefs != null) searchPrefs.edit().remove(KEY_HISTORY).apply();
        renderHistory();
    }

    private void renderHistory() {
        if (binding == null) return;
        binding.academyHistoryChips.removeAllViews();
        int accent = ThemeManager.color(this, R.attr.wfAccent);
        for (String term : searchHistory) {
            android.widget.TextView chip = new android.widget.TextView(this);
            chip.setText(term);
            chip.setTextSize(13);
            chip.setTextColor(accent);
            chip.setSingleLine(true);
            chip.setBackgroundResource(R.drawable.bg_chip_wf);
            chip.setPadding(ThemeManager.dp(this, 12), ThemeManager.dp(this, 6),
                    ThemeManager.dp(this, 12), ThemeManager.dp(this, 6));
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ThemeManager.dp(this, 8);
            chip.setOnClickListener(v -> {
                binding.academyQuery.setText(term);
                binding.academyQuery.setSelection(term.length());
                recordSearch(term);
            });
            binding.academyHistoryChips.addView(chip, lp);
        }
        String current = binding.academyQuery.getText() == null
                ? "" : binding.academyQuery.getText().toString().trim();
        binding.academyHistoryPanel.setVisibility(
                !searchHistory.isEmpty() && current.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override protected void onStart() {
        super.onStart();
        // Network regained after a failure: catch up automatically (skips throttle/backoff).
        try {
            connectivityManager = getSystemService(ConnectivityManager.class);
            if (connectivityManager != null) {
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing() || online == null) return;
                            if (online.loggedIn && (online.failed || online.syncedAt == 0)) refreshOnline(true);
                        });
                    }
                };
                connectivityManager.registerDefaultNetworkCallback(networkCallback);
            }
        } catch (RuntimeException ignored) {
            connectivityManager = null; // Missing permission on an unusual ROM: manual refresh still works.
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (!resumedOnce) {
            resumedOnce = true; // onCreate already started the first refresh
            return;
        }
        if (sceneRepository == null || online == null || !online.loggedIn) return;
        // Coming back to the foreground: refresh only when the cached copy went stale.
        if (com.myapp.myapplication.core.ai.PublishedSceneSync.staleOnResume(
                System.currentTimeMillis(), online.syncedAt)) {
            refreshOnline(false);
        }
    }

    @Override protected void onStop() {
        if (connectivityManager != null && networkCallback != null) {
            try { connectivityManager.unregisterNetworkCallback(networkCallback); }
            catch (RuntimeException ignored) { /* already unregistered */ }
        }
        connectivityManager = null;
        networkCallback = null;
        super.onStop();
    }

    @Override protected void onDestroy() {
        imageLoader.shutdownNow();
        images.clear();
        super.onDestroy();
    }
}
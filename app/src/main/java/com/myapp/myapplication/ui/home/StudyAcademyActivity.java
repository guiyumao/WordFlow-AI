package com.myapp.myapplication.ui.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.databinding.ActivityStudyAcademyBinding;
import com.myapp.myapplication.databinding.ItemStudySceneBinding;
import com.myapp.myapplication.ui.ai.MemoryActivity;

import java.io.IOException;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class StudyAcademyActivity extends AppCompatActivity {
    private static final String EXTRA_PACK = "study_pack";
    private static final String EXTRA_SEARCH = "study_search_on_open";
    private final ExecutorService imageLoader = Executors.newSingleThreadExecutor();
    private final HashMap<String, Bitmap> images = new HashMap<>();
    private final java.util.HashSet<String> loadingPhotos = new java.util.HashSet<>();
    private ActivityStudyAcademyBinding binding;
    private String pack;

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
        binding.academyQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { render(text.toString()); }
        });
        binding.academyQuery.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        render(binding.academyQuery.getText().toString());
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

    private void render(String query) {
        var scenes = StudySceneCatalog.search(query);
        binding.academyCards.removeAllViews();
        binding.academyEmpty.setVisibility(scenes.isEmpty() ? View.VISIBLE : View.GONE);
        for (StudySceneCatalog.Scene scene : scenes) {
            var row = ItemStudySceneBinding.inflate(getLayoutInflater(), binding.academyCards, false);
            row.sceneName.setText(scene.label());
            row.scenePhrase.setText(scene.phrase());
            row.sceneDescription.setText(scene.description());
            row.getRoot().setOnClickListener(v -> startActivity(MemoryActivity.open(this, scene.phrase(), pack)));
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

    @Override protected void onDestroy() {
        imageLoader.shutdownNow();
        images.clear();
        super.onDestroy();
    }
}

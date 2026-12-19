package com.myapp.myapplication.ui.settings;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.R;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePalette;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.core.theme.ThemePreviewView;
import com.myapp.myapplication.core.theme.ThemeType;
import com.myapp.myapplication.databinding.ActivityThemeSettingsBinding;
import com.myapp.myapplication.databinding.ItemThemeCardBinding;

/**
 * Theme picker with live layout previews and per-user appearance tuning. Applying a theme
 * persists it, aligns night mode and recreates the activity so every page repaints at once
 * (ViewModels and saved state are retained by the recreate).
 */
public class ThemeSettingsActivity extends AppCompatActivity {

    private ActivityThemeSettingsBinding binding;
    private ThemePreferences prefs;
    private ThemeType appliedTheme;
    private ThemeType pendingTheme;
    private int previewMode = ThemePreviewView.MODE_HOME;
    private boolean bindingSwitches = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        binding = ActivityThemeSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        disablePreferenceViewStateSaving();

        prefs = ThemeManager.preferences(this);
        appliedTheme = ThemeManager.currentType(this);
        pendingTheme = appliedTheme;

        binding.btnBack.setOnClickListener(v -> finish());
        setupPreviewChips();
        binding.themePreview.setMode(previewMode);
        binding.themePreview.setTheme(pendingTheme);
        renderThemeList();
        updatePreviewLabels();
        setupSwitches();
        setupSeekBars();

        binding.btnApplyTheme.setOnClickListener(v -> {
            if (pendingTheme == appliedTheme && !prefs.followSystem()) {
                Toast.makeText(this, "已在使用该主题", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, R.string.theme_applied, Toast.LENGTH_SHORT).show();
            ThemeManager.selectTheme(this, pendingTheme);
        });
        binding.btnRestoreDefault.setOnClickListener(v ->
                ThemeManager.restoreDefault(this));
    }

    private void disablePreferenceViewStateSaving() {
        View[] preferenceViews = {
                binding.switchFollowSystem, binding.switchDynamicBg, binding.switchAnimations,
                binding.switchHaptics, binding.switchReduceMotion, binding.seekGlass,
                binding.seekAlpha, binding.seekFont, binding.seekLine
        };
        for (View view : preferenceViews) {
            // SharedPreferences is the sole source of truth after a theme-driven recreation.
            view.setSaveEnabled(false);
            view.setSaveFromParentEnabled(false);
        }
    }

    private void setupPreviewChips() {
        TextView[] chips = {binding.chipHome, binding.chipVocab, binding.chipExam, binding.chipAi};
        int[] modes = {ThemePreviewView.MODE_HOME, ThemePreviewView.MODE_VOCAB,
                ThemePreviewView.MODE_EXAM, ThemePreviewView.MODE_AI};
        for (int i = 0; i < chips.length; i++) {
            final int index = i;
            chips[i].setOnClickListener(v -> {
                previewMode = modes[index];
                binding.themePreview.setMode(previewMode);
                updateChipStyles();
            });
        }
        updateChipStyles();
    }

    private void updateChipStyles() {
        TextView[] chips = {binding.chipHome, binding.chipVocab, binding.chipExam, binding.chipAi};
        ThemePalette palette = ThemeManager.palette(this);
        for (int i = 0; i < chips.length; i++) {
            boolean selected = previewMode == i;
            chips[i].setBackground(selected
                    ? ThemeManager.pill(this, palette.accent, android.graphics.Color.TRANSPARENT)
                    : getDrawable(R.drawable.bg_chip_wf));
            chips[i].setTextColor(selected ? palette.onPrimary : palette.textPrimary);
        }
    }

    private void renderThemeList() {
        binding.layoutThemeList.removeAllViews();
        ThemePalette activePalette = ThemeManager.palette(this);
        for (ThemeType type : ThemeType.values()) {
            ItemThemeCardBinding card = ItemThemeCardBinding.inflate(
                    getLayoutInflater(), binding.layoutThemeList, false);
            ThemePalette palette = ThemeManager.palette(this, type);
            card.tvThemeName.setText(type.titleRes);
            card.tvThemeDesc.setText(type.descriptionRes);
            GradientDrawable swatch = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{palette.bg, palette.card, palette.primary});
            swatch.setCornerRadius(ThemeManager.dp(this, 10));
            swatch.setStroke(ThemeManager.dp(this, 1), palette.stroke);
            card.previewSwatch.setBackground(swatch);

            boolean isApplied = type == appliedTheme;
            boolean isPending = type == pendingTheme && !isApplied;
            if (isApplied) {
                card.tvThemeBadge.setText(R.string.theme_current);
                card.tvThemeBadge.setVisibility(android.view.View.VISIBLE);
            } else if (isPending) {
                card.tvThemeBadge.setText("预览中");
                card.tvThemeBadge.setVisibility(android.view.View.VISIBLE);
            } else {
                card.tvThemeBadge.setVisibility(android.view.View.GONE);
            }
            card.getRoot().setOnClickListener(v -> {
                pendingTheme = type;
                binding.themePreview.setTheme(type);
                updatePreviewLabels();
                renderThemeList();
                binding.btnApplyTheme.setEnabled(true);
            });
            binding.layoutThemeList.addView(card.getRoot());
        }
        binding.btnApplyTheme.setTextColor(activePalette.onPrimary);
    }

    private void updatePreviewLabels() {
        binding.tvPreviewTheme.setText(pendingTheme.titleRes);
        binding.tvPreviewDesc.setText(pendingTheme.descriptionRes);
        binding.btnApplyTheme.setText(pendingTheme == appliedTheme
                ? "正在使用此主题" : getString(R.string.theme_apply));
    }

    private void setupSwitches() {
        bindingSwitches = true;
        binding.switchFollowSystem.setChecked(prefs.followSystem());
        binding.switchDynamicBg.setChecked(prefs.dynamicBackground());
        binding.switchAnimations.setChecked(prefs.animations());
        binding.switchHaptics.setChecked(prefs.haptics());
        binding.switchReduceMotion.setChecked(prefs.reduceMotion());
        bindingSwitches = false;

        binding.switchFollowSystem.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitches) return;
            ThemeManager.setFollowSystem(this, checked);
        });
        binding.switchDynamicBg.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitches) return;
            prefs.setDynamicBackground(checked);
            recreate();
        });
        binding.switchAnimations.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitches) return;
            prefs.setAnimations(checked);
        });
        binding.switchHaptics.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitches) return;
            prefs.setHaptics(checked);
        });
        binding.switchReduceMotion.setOnCheckedChangeListener((button, checked) -> {
            if (bindingSwitches) return;
            prefs.setReduceMotion(checked);
            recreate();
        });
    }

    private void setupSeekBars() {
        binding.seekGlass.setProgress(prefs.glassStrength());
        binding.seekAlpha.setProgress(prefs.cardAlpha());
        binding.seekFont.setProgress(prefs.fontScale());
        binding.seekLine.setProgress(prefs.lineSpacing());
        binding.tvGlassValue.setText(String.valueOf(prefs.glassStrength()));
        binding.tvAlphaValue.setText(String.valueOf(prefs.cardAlpha()));
        binding.tvFontValue.setText(prefs.fontScale() + "%");
        binding.tvLineValue.setText(prefs.lineSpacing() + "%");

        bindSeekBar(binding.seekGlass, binding.tvGlassValue, value -> {
            prefs.setGlassStrength(value);
            recreate();
        });
        bindSeekBar(binding.seekAlpha, binding.tvAlphaValue, value -> {
            prefs.setCardAlpha(value);
            recreate();
        });
        bindSeekBar(binding.seekFont, binding.tvFontValue, value -> prefs.setFontScale(value));
        bindSeekBar(binding.seekLine, binding.tvLineValue, value -> prefs.setLineSpacing(value));
    }

    private interface ValueSaver {
        void save(int value);
    }

    private void bindSeekBar(SeekBar seekBar, TextView label, ValueSaver saver) {
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (seekBar == binding.seekFont) {
                    label.setText(progress + "%");
                } else if (seekBar == binding.seekLine) {
                    label.setText(progress + "%");
                } else {
                    label.setText(String.valueOf(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                saver.save(bar.getProgress());
            }
        });
    }
}

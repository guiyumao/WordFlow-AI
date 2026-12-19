package com.myapp.myapplication.core.theme;

import androidx.annotation.StringRes;

import com.myapp.myapplication.R;

/**
 * The eight first-class appearance themes. Each theme maps to one {@code Theme.WordFlowAI.*}
 * style that overrides the {@code wf*} design tokens.
 */
public enum ThemeType {

    TECH("tech", R.string.theme_tech, R.string.theme_tech_desc, R.style.Theme_WordFlowAI_Tech, true),
    LIGHT("light", R.string.theme_light, R.string.theme_light_desc, R.style.Theme_WordFlowAI_Light, false),
    FOREST("forest", R.string.theme_forest, R.string.theme_forest_desc, R.style.Theme_WordFlowAI_Forest, false),
    SAKURA("sakura", R.string.theme_sakura, R.string.theme_sakura_desc, R.style.Theme_WordFlowAI_Sakura, false),
    MONO("mono", R.string.theme_mono, R.string.theme_mono_desc, R.style.Theme_WordFlowAI_Mono, false),
    INK("ink", R.string.theme_ink, R.string.theme_ink_desc, R.style.Theme_WordFlowAI_Ink, true),
    PAPER("paper", R.string.theme_paper, R.string.theme_paper_desc, R.style.Theme_WordFlowAI_Paper, false),
    DREAM("dream", R.string.theme_dream, R.string.theme_dream_desc, R.style.Theme_WordFlowAI_Dream, true);

    public final String id;
    @StringRes
    public final int titleRes;
    @StringRes
    public final int descriptionRes;
    public final int styleRes;
    public final boolean dark;

    ThemeType(String id, int titleRes, int descriptionRes, int styleRes, boolean dark) {
        this.id = id;
        this.titleRes = titleRes;
        this.descriptionRes = descriptionRes;
        this.styleRes = styleRes;
        this.dark = dark;
    }

    public static ThemeType fromId(String value) {
        if (value != null) {
            for (ThemeType type : values()) {
                if (type.id.equals(value)) return type;
            }
        }
        return TECH;
    }

    public ThemeType next() {
        ThemeType[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}

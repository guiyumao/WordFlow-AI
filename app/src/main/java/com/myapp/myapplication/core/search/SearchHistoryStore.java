package com.myapp.myapplication.core.search;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.List;

/**
 * 搜索记录：本地保存最近 8 条，去重且最近在前。
 * 首页下拉搜索与学堂搜索共用同一份记录。
 */
public final class SearchHistoryStore {
    private static final String PREFS = "study_search_history";
    private static final String KEY = "history";
    public static final int MAX = 8;
    private static final Gson GSON = new Gson();

    private SearchHistoryStore() {
    }

    public static List<String> load(Context context) {
        List<String> result = new ArrayList<>();
        try {
            String json = prefs(context).getString(KEY, "[]");
            String[] items = GSON.fromJson(json, String[].class);
            if (items == null) return result;
            for (String item : items) {
                String term = item == null ? "" : item.trim();
                if (!term.isEmpty() && !result.contains(term)) {
                    result.add(term);
                    if (result.size() >= MAX) break;
                }
            }
        } catch (RuntimeException ignored) {
            // 记录损坏时忽略，不影响搜索
        }
        return result;
    }

    public static void record(Context context, String raw) {
        String term = raw == null ? "" : raw.trim();
        if (term.isEmpty()) return;
        List<String> list = load(context);
        list.remove(term);
        list.add(0, term);
        while (list.size() > MAX) list.remove(list.size() - 1);
        prefs(context).edit().putString(KEY, GSON.toJson(list)).apply();
    }

    public static void clear(Context context) {
        prefs(context).edit().remove(KEY).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

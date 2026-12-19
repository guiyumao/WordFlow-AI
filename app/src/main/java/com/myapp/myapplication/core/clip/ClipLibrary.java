package com.myapp.myapplication.core.clip;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Parsed {@code assets/clips/clips.json}; a clip that fails validation is rejected loudly. */
public final class ClipLibrary {

    public int version;
    public Film film;
    public List<Clip> clips = new ArrayList<>();

    public static final class Film {
        public String title;
        public int year;
        public String author;
        public String license;
        public String source;
        public String note;

        public String attribution() {
            StringBuilder text = new StringBuilder();
            if (title != null) text.append(title);
            if (year > 0) text.append(" (").append(year).append(')');
            if (author != null) text.append(" · ").append(author);
            if (license != null) text.append(" · ").append(license);
            return text.toString();
        }
    }

    public static ClipLibrary parse(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("片段库为空");
        }
        ClipLibrary library;
        try {
            library = new Gson().fromJson(json, ClipLibrary.class);
        } catch (JsonSyntaxException error) {
            throw new IllegalArgumentException("片段库不是合法 JSON", error);
        }
        if (library == null || library.clips == null || library.clips.isEmpty()) {
            throw new IllegalArgumentException("片段库没有片段");
        }
        library.validate();
        return library;
    }

    private void validate() {
        if (version != 1) throw new IllegalArgumentException("片段库版本不支持: " + version);
        if (film == null || film.title == null) throw new IllegalArgumentException("片段库缺少影片信息");
        Set<String> ids = new HashSet<>();
        Set<String> assets = new HashSet<>();
        for (Clip clip : clips) {
            if (!clip.valid()) {
                throw new IllegalArgumentException("片段数据不完整或时间轴越界: " + clip.id);
            }
            if (!ids.add(clip.id)) throw new IllegalArgumentException("片段 id 重复: " + clip.id);
            if (!assets.add(clip.asset)) throw new IllegalArgumentException("片段文件重复: " + clip.asset);
        }
    }

    public int size() {
        return clips.size();
    }

    public Clip byId(String id) {
        for (Clip clip : clips) if (clip.id.equals(id)) return clip;
        return null;
    }

    public int indexOf(String id) {
        for (int i = 0; i < clips.size(); i++) if (clips.get(i).id.equals(id)) return i;
        return -1;
    }
}

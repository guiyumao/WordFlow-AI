package com.myapp.myapplication.data.remote.dto;

import java.util.List;

/**
 * Published scene snapshots from GET /api/v1/scenes.
 *
 * <p>The server only returns the release that is currently live; working drafts and older
 * releases stay behind the editorial endpoints and never reach a learner's device.</p>
 */
public final class SceneDtos {
    private SceneDtos() {}

    public static final class Page {
        public List<Item> items;
        public int total;
    }

    public static final class Item {
        public int id;
        public int version;
        /** Release time in epoch milliseconds (server field published_at); 0 on older servers. */
        @com.google.gson.annotations.SerializedName("published_at") public long publishedAt;
        public Content content;
    }

    public static final class Content {
        public String target;
        public String phrase;
        public String meaning;
        public String scene;
        public String first;
        public String firstZh;
        public String second;
        public String secondZh;
        public String tip;
    }
}
package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

/** Metadata of one scene illustration served by the backend. */
public class SceneImageDtos {

    public static class Meta {
        public String key;
        // The server speaks snake_case; Gson matches field names literally unless told otherwise,
        // so every multi-word field needs an explicit name or it silently arrives as null
        // (which used to hide the 语义待复核 label and the attribution source on the card).
        @SerializedName("asset_id")
        public String assetId;       // word + sense + variant, identical on phone and server
        public String word;
        public int sense;
        public int slot;
        public String provider;      // search | generate
        @SerializedName("provider_name")
        public String providerName;  // wikipedia | wikimedia | openverse | pollinations | images-api
        public String license;
        public String author;
        @SerializedName("source_url")
        public String sourceUrl;
        public String attribution;
        public int width;
        public int height;
        public boolean cached;
        @SerializedName("audit_status")
        public String auditStatus;   // APPROVED | REVIEW_REQUIRED
        @SerializedName("audit_score")
        public float auditScore;
        @SerializedName("audit_reasons")
        public String[] auditReasons;
        @SerializedName("audit_source")
        public String auditSource;
        public String url;           // relative path of the picture bytes
    }

    private SceneImageDtos() {
    }
}

package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "vocabulary_pack",
        indices = {@Index(value = {"code"}, unique = true)}
)
public class VocabularyPackEntity {

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    public String code;

    @NonNull
    public String name;

    public String description;

    @ColumnInfo(name = "total_words")
    public int totalWords;

    public int version;

    /** BUILTIN / IMPORTED / USER_CUSTOM — drives the "source" label on the pack card. */
    @ColumnInfo(name = "pack_origin")
    public String packOrigin;

    public String source;

    @ColumnInfo(name = "source_url")
    public String sourceUrl;

    public String license;

    @ColumnInfo(name = "data_version")
    public String dataVersion;

    @ColumnInfo(name = "imported_at", defaultValue = "0")
    public long importedAt;

    @ColumnInfo(name = "verification_status")
    public String verificationStatus;

    public VocabularyPackEntity(@NonNull String id, @NonNull String code, @NonNull String name,
                                String description, int totalWords, int version) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.description = description;
        this.totalWords = totalWords;
        this.version = version;
    }
}

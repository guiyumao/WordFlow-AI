package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Shared canonical English word entry across all exam systems.
 */
@Entity(
        tableName = "word",
        indices = {@Index(value = {"word"}, unique = true)}
)
public class WordEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    public String word;

    @ColumnInfo(name = "us_phonetic")
    public String usPhonetic;

    @ColumnInfo(name = "uk_phonetic")
    public String ukPhonetic;

    @ColumnInfo(name = "us_audio_url")
    public String usAudioUrl;

    @ColumnInfo(name = "uk_audio_url")
    public String ukAudioUrl;

    @ColumnInfo(name = "root_affix")
    public String rootAffix;

    @ColumnInfo(name = "cefr_level")
    public String cefrLevel;

    @ColumnInfo(name = "frequency_rank")
    public int frequencyRank;

    /**
     * Resource provenance. A word can be reached from several packs and imports, so this
     * records the import that first created the row; per-pack provenance lives on
     * {@link VocabularyPackEntity}. Null means "legacy, not verified" and must be displayed as
     * such rather than being back-filled with an invented licence.
     */
    public String source;

    @ColumnInfo(name = "source_url")
    public String sourceUrl;

    public String license;

    @ColumnInfo(name = "data_version")
    public String dataVersion;

    @ColumnInfo(name = "imported_at", defaultValue = "0")
    public long importedAt;

    /** VERIFIED / UNVERIFIED / LEGACY_UNVERIFIED. */
    @ColumnInfo(name = "verification_status")
    public String verificationStatus;

    @ColumnInfo(name = "external_id")
    public String externalId;

    public WordEntity(@NonNull String word, String usPhonetic, String ukPhonetic,
                      String rootAffix, String cefrLevel, int frequencyRank) {
        this.word = word;
        this.usPhonetic = usPhonetic;
        this.ukPhonetic = ukPhonetic;
        this.rootAffix = rootAffix;
        this.cefrLevel = cefrLevel;
        this.frequencyRank = frequencyRank;
    }
}

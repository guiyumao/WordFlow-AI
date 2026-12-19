package com.myapp.myapplication.data.local.pojo;

import androidx.room.ColumnInfo;

/**
 * Flat projection for displaying words in search/pack/wordbook lists.
 */
public class WordListItem {

    @ColumnInfo(name = "word_id")
    public long wordId;

    public String word;

    @ColumnInfo(name = "us_phonetic")
    public String usPhonetic;

    @ColumnInfo(name = "cefr_level")
    public String cefrLevel;

    @ColumnInfo(name = "primary_pos")
    public String primaryPos;

    @ColumnInfo(name = "primary_meaning_zh")
    public String primaryMeaningZh;

    @ColumnInfo(name = "pack_id")
    public String packId;

    @ColumnInfo(name = "is_in_wordbook")
    public boolean isInWordbook;

    @ColumnInfo(name = "is_favorite")
    public boolean isFavorite;

    @ColumnInfo(name = "mastery_level")
    public int masteryLevel;
}

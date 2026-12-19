package com.myapp.myapplication.data.local.pojo;

import androidx.room.Embedded;
import androidx.room.Relation;

import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;

import java.util.List;

/**
 * Full word entry with all its senses and examples.
 */
public class WordDetailPojo {

    @Embedded
    public WordEntity word;

    @Relation(
            parentColumn = "id",
            entityColumn = "word_id"
    )
    public List<WordSenseEntity> senses;

    @Relation(
            parentColumn = "id",
            entityColumn = "word_id"
    )
    public List<WordExampleEntity> examples;
}

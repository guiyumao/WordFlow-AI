package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionItemEntity;

import java.util.List;

@Dao
public interface WordCollectionDao {

    @Query("SELECT * FROM word_collection ORDER BY created_at DESC")
    LiveData<List<WordCollectionEntity>> observeAllCollections();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertCollection(WordCollectionEntity collection);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void addWordToCollection(WordCollectionItemEntity item);

    @Query("DELETE FROM word_collection_item WHERE collection_id = :collectionId AND word_id = :wordId")
    void removeWordFromCollection(long collectionId, long wordId);

    @Query("SELECT collection_id FROM word_collection_item WHERE word_id = :wordId")
    LiveData<List<Long>> observeCollectionIdsForWord(long wordId);
}

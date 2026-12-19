package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.PackWordEntity;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;

import java.util.List;

@Dao
public interface VocabularyPackDao {

    @Query("SELECT * FROM vocabulary_pack ORDER BY id ASC")
    LiveData<List<VocabularyPackEntity>> observeAllPacks();

    @Query("SELECT COUNT(*) FROM vocabulary_pack")
    int countPacksSync();

    @Query("SELECT EXISTS(SELECT 1 FROM vocabulary_pack WHERE id = :packId)")
    boolean hasPack(String packId);

    @Query("UPDATE vocabulary_pack SET total_words = (SELECT COUNT(*) FROM pack_word WHERE pack_id = :packId) WHERE id = :packId")
    void refreshPackSize(String packId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertPacks(List<VocabularyPackEntity> packs);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertPackWords(List<PackWordEntity> packWords);

    @Query("SELECT COUNT(*) FROM pack_word WHERE pack_id = :packId AND word_id = :wordId")
    int countLinkSync(String packId, long wordId);

    @Query("SELECT COUNT(*) FROM pack_word WHERE pack_id = :packId")
    int countWordsInPackSync(String packId);
}

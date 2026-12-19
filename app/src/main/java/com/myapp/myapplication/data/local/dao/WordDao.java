package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.data.local.pojo.WordListItem;

import java.util.List;

@Dao
public interface WordDao {
    class MemoryRow {
        public long id,last;
        public String word;
        public int reps,lapses,misses;
        public double stability;
    }
    @Query("WITH errors AS (SELECT word_id AS wid, COUNT(*) AS n FROM user_word_progress u "+
           "JOIN review_log r ON r.progress_id=u.id WHERE u.pack_id=:pack AND r.rating=1 AND r.voided_at=0 GROUP BY word_id "+
           "UNION ALL SELECT CAST(substr(resource_ref,length(:pack)+2) AS INTEGER),count(*) FROM study_event "+
           "WHERE event_type IN ('LEARN_ATTEMPT','LEARN_DRILL') AND voided=0 AND instr(resource_ref,:pack||'|')=1 "+
           "AND (instr(resource_ref,'|WRONG|')>0 OR instr(resource_ref,'|HELP|')>0) GROUP BY 1), "+
           "totals AS (SELECT wid,sum(n) AS errors FROM errors GROUP BY wid) "+
           "SELECT w.id,w.word,ifnull(p.reps,0) AS reps,ifnull(p.lapses,0) AS lapses,ifnull(p.last_review_at,0) AS last,"+
           "ifnull(p.stability,0) AS stability,max(ifnull(t.errors,0),ifnull(p.lapses,0)) + "+
           "CASE WHEN s.setting_key IS NULL THEN 0 ELSE 1 END AS misses FROM word w "+
           "LEFT JOIN user_word_progress p ON p.word_id=w.id AND p.pack_id=:pack "+
           "LEFT JOIN totals t ON t.wid=w.id LEFT JOIN user_settings s ON s.setting_key='dictation.miss.'||:pack||'.'||w.word "+
           "WHERE p.reps>0 OR p.lapses>0 OR t.errors>0 OR s.setting_key IS NOT NULL ORDER BY misses DESC,last DESC,w.id")
    List<MemoryRow> memoryRows(String pack);

    class Choice {
        public long id;
        public String pos;
        public String meaning;
    }

    @Query("SELECT w.id, s.pos, s.meaning_zh AS meaning FROM pack_word p "+
           "JOIN word w ON w.id=p.word_id JOIN word_sense s ON s.word_id=w.id "+
           "WHERE p.pack_id=:pack AND s.sense_order=1 AND length(trim(s.meaning_zh))>0 "+
           "AND s.meaning_zh NOT LIKE '%待补充释义%' ORDER BY random() LIMIT 240")
    List<Choice> choicePool(String pack);

    class DrillWord {
        public long id;
        public String word;
        public String meaning;
    }

    @Query("SELECT w.id AS id, w.word, (SELECT s.meaning_zh FROM word_sense s WHERE s.word_id=w.id "+
           "AND trim(s.meaning_zh)!='' AND s.meaning_zh NOT LIKE '%待补充释义%' ORDER BY s.sense_order,s.id LIMIT 1) AS meaning "+
           "FROM pack_word p JOIN word w ON w.id=p.word_id WHERE p.pack_id=:pack AND length(w.word)>1 "+
           "AND meaning IS NOT NULL AND (:scope=0 OR (:scope=1 AND EXISTS (SELECT 1 FROM user_word_progress u "+
           "WHERE u.word_id=w.id AND u.pack_id=p.pack_id AND u.is_favorite=1)) OR (:scope=2 AND EXISTS "+
           "(SELECT 1 FROM user_settings t WHERE t.setting_key='dictation.miss.'||p.pack_id||'.'||w.word))) "+
           "ORDER BY random() LIMIT :size")
    List<DrillWord> drillWords(String pack,int scope,int size);


    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertWord(WordEntity word);

    @Query("SELECT id FROM word WHERE word = :wordText LIMIT 1")
    Long findWordIdByText(String wordText);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insertSense(WordSenseEntity sense);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertExamples(List<WordExampleEntity> examples);

    @Transaction
    @Query("SELECT * FROM word WHERE id = :wordId LIMIT 1")
    LiveData<WordDetailPojo> observeWordDetail(long wordId);

    @Transaction
    @Query("SELECT * FROM word WHERE id = :wordId LIMIT 1")
    WordDetailPojo getWordDetailSync(long wordId);

    @Query("WITH candidates AS (SELECT w.id AS word_id, pw.pack_id, " +
            "CASE WHEN :mode = 'learned' THEN -uwp.last_review_at " +
            "WHEN :mode = 'due' THEN uwp.due_at WHEN :mode = 'weak' THEN -uwp.lapses ELSE 0 END AS priority " +
            "FROM word w " +
            "INNER JOIN (SELECT pack_id, word_id FROM pack_word " +
            "UNION SELECT pack_id, word_id FROM user_word_progress WHERE is_in_wordbook = 1 OR is_favorite = 1 OR fsrs_state > 0) pw ON pw.word_id = w.id " +
            "LEFT JOIN user_word_progress uwp ON uwp.word_id = w.id AND uwp.pack_id = pw.pack_id " +
            "WHERE (:packId = '' OR pw.pack_id = :packId) " +
            "AND (:query = '' OR w.word LIKE :query || '%' OR EXISTS (SELECT 1 FROM word_sense ws2 WHERE ws2.word_id = w.id AND (ws2.meaning_zh LIKE '%' || :query || '%' OR ws2.collocations_json LIKE '%' || :query || '%')) " +
            "OR w.root_affix LIKE '%' || :query || '%') " +
            "AND (:pos = '' OR EXISTS (SELECT 1 FROM word_sense ws3 WHERE ws3.word_id = w.id AND ws3.pos LIKE :pos || '%')) " +
            "AND (:cefr = '' OR w.cefr_level = :cefr) " +
            "AND (:onlyWordbook = 0 OR COALESCE(uwp.is_in_wordbook, 0) = 1) " +
            "AND (:onlyFavorite = 0 OR COALESCE(uwp.is_favorite, 0) = 1) " +
            "AND (:mode != 'learned' OR uwp.fsrs_state IN (1,2,3)) " +
            "AND (:mode != 'due' OR (uwp.fsrs_state IN (1,2,3) AND uwp.due_at <= :now)) " +
            "AND (:mode != 'weak' OR (uwp.lapses > 0 AND uwp.fsrs_state IN (1,2,3))) " +
            "), best AS (SELECT word_id, MIN(priority) AS priority FROM candidates GROUP BY word_id), " +
            "chosen AS (SELECT c.word_id, MIN(c.pack_id) AS pack_id, c.priority FROM candidates c " +
            "JOIN best ON c.word_id = best.word_id AND c.priority = best.priority GROUP BY c.word_id, c.priority) " +
            "SELECT w.id AS word_id, w.word AS word, w.us_phonetic AS us_phonetic, w.cefr_level AS cefr_level, " +
            "(SELECT ws.pos FROM word_sense ws WHERE ws.word_id = w.id ORDER BY ws.sense_order LIMIT 1) AS primary_pos, " +
            "(SELECT ws.meaning_zh FROM word_sense ws WHERE ws.word_id = w.id ORDER BY ws.sense_order LIMIT 1) AS primary_meaning_zh, " +
            "chosen.pack_id AS pack_id, COALESCE(uwp.is_in_wordbook,0) AS is_in_wordbook, " +
            "COALESCE(uwp.is_favorite,0) AS is_favorite, COALESCE(uwp.mastery_level,0) AS mastery_level " +
            "FROM chosen JOIN word w ON w.id = chosen.word_id LEFT JOIN user_word_progress uwp " +
            "ON uwp.word_id = w.id AND uwp.pack_id = chosen.pack_id " +
            "ORDER BY CASE WHEN :query!='' AND w.word=:query THEN 0 ELSE 1 END, " +
            "CASE WHEN :mode = 'daily' THEN CASE " +
            "WHEN uwp.fsrs_state IN (1,2,3) AND uwp.due_at <= :now THEN 0 " +
            "WHEN uwp.lapses > 0 THEN 1 WHEN uwp.is_in_wordbook = 1 THEN 2 " +
            "WHEN COALESCE(uwp.fsrs_state,0) = 0 THEN 3 ELSE 4 END END, " +
            "CASE WHEN :mode = 'daily' THEN ((w.id * 48271 + :day * 7919) % 104729) END, " +
            "chosen.priority, " +
            "CASE WHEN w.frequency_rank=0 AND w.source='ECDICT' THEN 2147483647 ELSE w.frequency_rank END ASC, w.word ASC " +
            "LIMIT :limit OFFSET :offset")
    LiveData<List<WordListItem>> searchWords(
            String packId,
            String query,
            String pos,
            String cefr,
            int onlyWordbook,
            int onlyFavorite,
            int limit,
            int offset, String mode, long now, long day
    );
}

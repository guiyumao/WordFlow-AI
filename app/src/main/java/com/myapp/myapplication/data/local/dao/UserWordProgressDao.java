package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;

import java.util.List;

@Dao
public interface UserWordProgressDao {
    class PackTotals {
        public String packId;
        public String name;
        public int total;
        public int mastered;
        /** 已在词书中留下学习进度（含新词学习/复习/重学）的词条数。 */
        public int learned;
    }

    class DailyQueueCounts {
        public int remainingNew;
        public int remainingDue;
        public int ratedToday;
        public int goalDone;
        /** 今日已评的新词 / 复习数（各自按计划上限夹紧），供 DailyGoal 计算真实分母。 */
        public int newDone;
        public int reviewDone;
    }


    @Query("SELECT * FROM user_word_progress WHERE word_id = :wordId AND pack_id = :packId LIMIT 1")
    LiveData<UserWordProgressEntity> observeProgress(long wordId, String packId);

    @Query("SELECT * FROM user_word_progress WHERE word_id = :wordId AND pack_id = :packId LIMIT 1")
    UserWordProgressEntity getProgressSync(long wordId, String packId);

    @Upsert
    void upsert(UserWordProgressEntity progress);

    @Query("SELECT COUNT(*) FROM user_word_progress WHERE is_in_wordbook = 1")
    LiveData<Integer> observeWordbookCount();

    @Query("SELECT * FROM user_word_progress WHERE pack_id = :packId AND fsrs_state IN (1, 3) AND due_at <= :nowMs ORDER BY due_at, id")
    List<UserWordProgressEntity> getDueShortStepsSync(String packId, long nowMs);

    @Query("SELECT * FROM user_word_progress WHERE pack_id = :packId AND fsrs_state = 2 AND due_at <= :nowMs ORDER BY due_at, id LIMIT :limit")
    List<UserWordProgressEntity> getDueProgressSync(String packId, long nowMs, int limit);

    String ALL_NEW_CANDIDATES = "SELECT word_id, 1 AS priority, 0 AS importance, 0 AS position " +
            "FROM user_word_progress WHERE pack_id = :packId AND fsrs_state = 0 AND is_in_wordbook = 1 " +
            "UNION ALL SELECT pw.word_id, 0, pw.importance, pw.id FROM pack_word pw " +
            "LEFT JOIN user_word_progress uwp ON uwp.word_id = pw.word_id AND uwp.pack_id = pw.pack_id " +
            "WHERE pw.pack_id = :packId AND (uwp.id IS NULL OR (uwp.fsrs_state = 0 AND uwp.is_in_wordbook = 0))";

    // Only multiple choice requires a defined translation. Manual flashcards also accept bare headwords.
    String NEW_CANDIDATES = "SELECT * FROM (" + ALL_NEW_CANDIDATES + ") candidates " +
            "WHERE EXISTS (SELECT 1 FROM word_sense ws WHERE ws.word_id=candidates.word_id AND trim(ws.meaning_zh)!='' AND ws.meaning_zh NOT LIKE '%待补充释义%')";

    String TODAY_RATED = "SELECT COUNT(DISTINCT r.progress_id) FROM review_log r " +
            "JOIN user_word_progress p ON p.id = r.progress_id WHERE p.pack_id = :packId " +
            "AND r.reviewed_at >= :startOfDay AND r.voided_at = 0 AND r.state_before = ";
    String DUE_FOR_PACK = "SELECT COUNT(*) FROM user_word_progress WHERE pack_id = :packId AND due_at <= :now AND ";

    String QUEUE_SQL = "SELECT min((" + "SELECT COUNT(*) FROM (" + NEW_CANDIDATES + ")), " +
            "max(0, :newLimit - (" + TODAY_RATED + "0))) AS remainingNew, " +
            "(" + DUE_FOR_PACK + "fsrs_state IN (1,3)) + " +
            "min((" + DUE_FOR_PACK + "fsrs_state = 2), " +
            "max(0, :reviewLimit - (" + TODAY_RATED + "2))) AS remainingDue, " +
            "min(:newLimit, (" + TODAY_RATED + "0)) + min(:reviewLimit, (" + TODAY_RATED + "2)) AS goalDone, " +
            "min(:newLimit, (" + TODAY_RATED + "0)) AS newDone, " +
            "min(:reviewLimit, (" + TODAY_RATED + "2)) AS reviewDone, " +
            "(SELECT COUNT(*) FROM review_log WHERE voided_at = 0 AND reviewed_at >= :startOfDay) AS ratedToday";
    @Query(QUEUE_SQL)
    DailyQueueCounts queueNow(String packId,int newLimit,int reviewLimit,long now,long startOfDay);
    @Query(QUEUE_SQL)
    LiveData<DailyQueueCounts> observeQueueCounts(String packId, int newLimit, int reviewLimit,
                                                 long now, long startOfDay);

    @Query("SELECT word_id FROM (" + NEW_CANDIDATES + ") ORDER BY priority DESC, importance DESC, position, word_id LIMIT :limit")
    List<Long> getNewWordIdsForPackSync(String packId, int limit);

    @Query("SELECT word_id FROM (" + ALL_NEW_CANDIDATES + ") ORDER BY priority DESC, importance DESC, position, word_id LIMIT :limit")
    List<Long> getFlashcardIdsForPackSync(String packId, int limit);

    /** Cards of any state that are due right now — the real backlog, not the capped queue. */
    @Query("SELECT COUNT(*) FROM user_word_progress WHERE pack_id = :packId " +
            "AND fsrs_state IN (1, 2, 3) AND due_at <= :nowMs")
    int countDueSync(String packId, long nowMs);

    /** How many never-studied words the pack can still offer. Zero means "do not plan new words". */
    @Query("SELECT COUNT(*) FROM (" + NEW_CANDIDATES + ")")
    int countNewCandidatesSync(String packId);

    /** Words the learner has forgotten at least once and has not graduated from. */
    @Query("SELECT COUNT(*) FROM user_word_progress WHERE pack_id = :packId " +
            "AND lapses >= 1 AND fsrs_state != 2")
    int countWeakWordsSync(String packId);

    @Query("SELECT COUNT(*) FROM user_word_progress WHERE reps > 0")
    int countLearnedSync();

    @Query("SELECT COALESCE(SUM(lapses), 0) FROM user_word_progress")
    int sumLapsesSync();

    @Query("SELECT COUNT(*) FROM user_word_progress WHERE mastery_level >= 4 OR (fsrs_state = 2 AND stability >= 7.0)")
    LiveData<Integer> observeMasteredCount();

    @Query("SELECT pack.id AS packId, pack.name AS name, COUNT(pw.word_id) AS total, " +
            "SUM(CASE WHEN progress.mastery_level >= 4 THEN 1 ELSE 0 END) AS mastered, " +
            "COUNT(progress.id) AS learned " +
            "FROM vocabulary_pack pack LEFT JOIN pack_word pw ON pw.pack_id = pack.id " +
            "LEFT JOIN user_word_progress progress ON progress.pack_id = pw.pack_id AND progress.word_id = pw.word_id " +
            "GROUP BY pack.id ORDER BY pack.id")
    LiveData<List<PackTotals>> observePackTotals();

    /** 累计学习：已有复习记录（reps > 0）的词条数，跨词书统计。 */
    @Query("SELECT COUNT(*) FROM user_word_progress WHERE reps > 0")
    LiveData<Integer> observeLearnedCount();

    @Query("SELECT * FROM user_word_progress WHERE sync_status = 1 ORDER BY updated_at, id LIMIT :limit")
    List<UserWordProgressEntity> getDirtyProgressSync(int limit);

    @Query("UPDATE user_word_progress SET sync_status = 0 WHERE id = :id AND updated_at = :updatedAt AND reps = :reps")
    void markSyncedIfUnchanged(String id, long updatedAt, int reps);
}

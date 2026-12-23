package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.ReviewLogEntity;

import java.util.List;

@Dao
public interface ReviewLogDao {
    class ReviewDay {
        public String date;
        public int ratings;
        public int passed;
    }


    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insert(ReviewLogEntity log);

    @Query("SELECT COUNT(DISTINCT log.progress_id) FROM review_log log JOIN user_word_progress progress " +
            "ON progress.id = log.progress_id WHERE progress.pack_id = :packId " +
            "AND log.state_before = :state AND log.voided_at = 0 AND log.reviewed_at >= :startOfDayMs")
    int countRatedCardsSince(String packId, int state, long startOfDayMs);

    @Query("SELECT word.word || '  ·  ' || progress.pack_id || '  ·  ' || " +
            "CASE log.rating WHEN 1 THEN '生疏' WHEN 2 THEN '困难' WHEN 3 THEN '掌握' ELSE '简单' END || " +
            "'  ·  ' || strftime('%m-%d %H:%M', log.reviewed_at / 1000, 'unixepoch', 'localtime') " +
            "FROM review_log log JOIN user_word_progress progress ON progress.id = log.progress_id " +
            "JOIN word ON word.id = progress.word_id WHERE log.voided_at = 0 ORDER BY log.reviewed_at DESC LIMIT 30")
    LiveData<List<String>> observeRecentHistory();

    @Query("SELECT word.word FROM review_log log JOIN user_word_progress progress ON progress.id = log.progress_id " +
            "JOIN word ON word.id = progress.word_id WHERE log.state_before = 0 AND log.voided_at = 0 AND log.reviewed_at >= :startOfDayMs " +
            "GROUP BY word.id ORDER BY MAX(log.reviewed_at) DESC LIMIT :limit")
    LiveData<List<String>> observeWordsStartedSince(long startOfDayMs, int limit);

    @Query("SELECT date(reviewed_at / 1000, 'unixepoch', 'localtime') AS date, " +
            "COUNT(*) AS ratings, SUM(CASE WHEN rating >= 3 THEN 1 ELSE 0 END) AS passed " +
            "FROM review_log WHERE voided_at = 0 AND reviewed_at >= :startOfDayMs GROUP BY date ORDER BY date")
    LiveData<List<ReviewDay>> observeDailyTotals(long startOfDayMs);

    @Query("SELECT COUNT(DISTINCT progress_id) FROM review_log WHERE voided_at = 0 AND reviewed_at >= :startOfDayMs")
    LiveData<Integer> observeTodayReviewedCount(long startOfDayMs);

    @Query("SELECT COUNT(*) FROM review_log WHERE voided_at = 0 AND rating >= 3 AND reviewed_at >= :sinceMs")
    int countPassedSinceSync(long sinceMs);

    @Query("SELECT COUNT(*) FROM review_log WHERE voided_at = 0 AND reviewed_at >= :sinceMs")
    int countTotalSinceSync(long sinceMs);

    @Query("SELECT * FROM review_log WHERE sync_status = 1 ORDER BY reviewed_at ASC LIMIT :limit")
    List<ReviewLogEntity> getDirtyLogsSync(int limit);

    @Query("UPDATE review_log SET sync_status = 0 WHERE id = :id AND voided_at = :voidedAt")
    void markSyncedIfUnchanged(String id, long voidedAt);

    @Query("UPDATE review_log SET sync_status = 1, voided_at = :at WHERE id = :id AND voided_at = 0")
    int voidRating(String id, long at);
}

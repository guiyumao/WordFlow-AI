package com.myapp.myapplication.data.local.dao;

import androidx.room.Dao;
import androidx.room.Query;

import java.util.List;

/**
 * Read-only aggregations over the existing learning tables. Check-in statistics and calendar
 * details are always derived from these real records instead of being duplicated per day.
 */
@Dao
public interface StudyStatsDao {

    class DayStat {
        public int newWords;
        public int reviews;
        public int ratingEvents;
        public int exams;
        public int aiSessions;
        public int durationSec;

        public int activityTotal() {
            return ratingEvents + exams + aiSessions;
        }
    }

    class DayActivity {
        public String date;
        public int count;
    }

    @Query("SELECT " +
            "(SELECT COUNT(DISTINCT r.progress_id) FROM review_log r " +
            " JOIN user_word_progress p ON p.id = r.progress_id " +
            " WHERE r.voided_at = 0 AND r.state_before = 0 " +
            " AND r.reviewed_at >= :startMs AND r.reviewed_at < :endMs) AS newWords, " +
            "(SELECT COUNT(*) FROM (SELECT 1 FROM review_log WHERE voided_at = 0 AND state_before = 2 " +
            " AND reviewed_at >= :startMs AND reviewed_at < :endMs " +
            " GROUP BY progress_id, date(reviewed_at / 1000, 'unixepoch', 'localtime'))) AS reviews, " +
            "(SELECT COUNT(*) FROM review_log WHERE voided_at = 0 " +
            " AND reviewed_at >= :startMs AND reviewed_at < :endMs) AS ratingEvents, " +
            "(SELECT COUNT(*) FROM exam_attempt WHERE status = 'SUBMITTED' " +
            " AND submitted_at >= :startMs AND submitted_at < :endMs) AS exams, " +
            "(SELECT COUNT(*) FROM ai_practice_record " +
            " WHERE created_at >= :startMs AND created_at < :endMs) AS aiSessions, " +
            "(SELECT COALESCE(SUM(duration_sec), 0) FROM study_session " +
            " WHERE started_at >= :startMs AND started_at < :endMs) AS durationSec")
    DayStat getDayStat(long startMs, long endMs);

    @Query("SELECT COUNT(*) FROM user_word_progress " +
            "WHERE mastery_level >= 4 OR (fsrs_state = 2 AND stability >= 7.0)")
    int countMasteredSync();

    @Query("SELECT COUNT(*) FROM review_log WHERE voided_at = 0 AND state_before = 0")
    int countLearnedNewWordsSync();

    @Query("SELECT COUNT(*) FROM exam_attempt WHERE status = 'SUBMITTED'")
    int countSubmittedExamsSync();

    @Query("SELECT COUNT(*) FROM ai_practice_record")
    int countAiSessionsSync();

    /** Combined real activity per calendar day, used for the calendar heat levels. */
    @Query("SELECT d AS date, SUM(n) AS count FROM (" +
            "SELECT date(reviewed_at / 1000, 'unixepoch', 'localtime') AS d, COUNT(*) AS n " +
            " FROM review_log WHERE voided_at = 0 AND reviewed_at >= :startMs AND reviewed_at < :endMs GROUP BY d " +
            "UNION ALL SELECT date(submitted_at / 1000, 'unixepoch', 'localtime'), COUNT(*) " +
            " FROM exam_attempt WHERE status = 'SUBMITTED' AND submitted_at >= :startMs AND submitted_at < :endMs GROUP BY 1 " +
            "UNION ALL SELECT date(created_at / 1000, 'unixepoch', 'localtime'), COUNT(*) " +
            " FROM ai_practice_record WHERE created_at >= :startMs AND created_at < :endMs GROUP BY 1 " +
            ") GROUP BY d ORDER BY d")
    List<DayActivity> getActivityBetween(long startMs, long endMs);
}

package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.ColumnInfo;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.StudyEventEntity;

import java.util.List;

@Dao
public interface StudyEventDao {

    /** IGNORE makes the idempotency key authoritative: a replay is a no-op, not an error. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(StudyEventEntity event);

    @Query("SELECT COUNT(*) FROM study_event WHERE idempotency_key = :key")
    int countByKey(String key);

    @Query("SELECT COUNT(*) FROM study_event WHERE event_type = :type AND is_formal = 1 " +
            "AND voided = 0 AND occurred_at >= :since")
    int countSince(String type, long since);

    @Query("SELECT COUNT(*) FROM study_event WHERE is_formal = 1 AND voided = 0 " +
            "AND occurred_at >= :since AND occurred_at < :until")
    int countBetween(long since, long until);

    @Query("SELECT COUNT(*) FROM study_event WHERE is_formal = 1 AND voided = 0 " +
            "AND event_type IN (:types) AND occurred_at >= :since")
    int countSinceTypes(List<String> types, long since);

    @Query("SELECT COALESCE(SUM(duration_sec), 0) FROM study_event WHERE is_formal = 1 " +
            "AND voided = 0 AND occurred_at >= :since")
    int sumDurationSince(long since);

    @Query("SELECT COALESCE(SUM(duration_sec), 0) FROM study_event WHERE is_formal = 1 " +
            "AND voided = 0 AND occurred_at >= :since AND occurred_at < :until")
    int sumDurationBetween(long since, long until);

    @Query("UPDATE study_event SET voided = 1 WHERE idempotency_key = :key AND voided = 0")
    int voidByKey(String key);

    @Query("SELECT * FROM study_event WHERE is_formal = 1 AND voided = 0 " +
            "ORDER BY occurred_at DESC LIMIT :limit")
    LiveData<List<StudyEventEntity>> observeRecent(int limit);

    @Query("SELECT event_type AS event_type, COUNT(*) AS event_count FROM study_event " +
            "WHERE is_formal = 1 AND voided = 0 AND occurred_at >= :since GROUP BY event_type")
    List<TypeCount> countByTypeSince(long since);

    @Query("SELECT COUNT(*) FROM study_event")
    int countSync();

    @Query("SELECT COUNT(*) FROM study_event WHERE is_formal = 1 AND voided = 0")
    int countFormalSync();

    @Query("SELECT COALESCE(MAX(occurred_at), 0) FROM study_event WHERE is_formal = 1")
    long lastFormalEventAtSync();

    @Query("SELECT * FROM study_event ORDER BY occurred_at ASC")
    List<StudyEventEntity> getAllSync();

    @Query("SELECT COUNT(*) FROM study_event WHERE event_type IN ('LEARN_ATTEMPT','LEARN_DRILL') AND voided=0 " +
            "AND instr(resource_ref,:prefix)=1 AND (instr(resource_ref,'|WRONG|')>0 OR instr(resource_ref,'|HELP|')>0)")
    int learnErrors(String prefix);

    @Query("SELECT DISTINCT w.id FROM word w JOIN study_event e ON instr(e.resource_ref,:pack || '|' || w.id || '|')=1 " +
            "WHERE e.event_type='LEARN_PARKED' AND e.voided=0 AND NOT EXISTS " +
            "(SELECT 1 FROM user_word_progress p WHERE p.word_id=w.id AND p.pack_id=:pack AND p.fsrs_state>0) ORDER BY w.id")
    List<Long> parkedWords(String pack);

    @Query("SELECT * FROM study_event WHERE event_type='LEARN_DRILL' AND voided=0 " +
            "AND instr(resource_ref,:prefix)=1 ORDER BY occurred_at,rowid")
    List<StudyEventEntity> senseHistory(String prefix);

    class TypeCount {
        @ColumnInfo(name = "event_type")
        public String eventType;

        @ColumnInfo(name = "event_count")
        public int count;
    }
}

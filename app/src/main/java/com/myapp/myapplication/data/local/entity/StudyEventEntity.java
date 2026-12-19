package com.myapp.myapplication.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Append-only learning event log used as the single statistics vocabulary for the app.
 *
 * <p>Every counter shown to the user must be derivable from here so that word study, review,
 * exam practice, AI practice and speech practice cannot drift apart. {@code idempotencyKey}
 * makes duplicate submissions (double taps, retried writes, backup re-imports) collapse into
 * one row, and {@code voided} lets an undone rating roll statistics back without deleting
 * history.</p>
 */
@Entity(
        tableName = "study_event",
        indices = {
                @Index(value = {"idempotency_key"}, unique = true),
                @Index(value = {"occurred_at"}),
                @Index(value = {"event_type"})
        }
)
public class StudyEventEntity {

    public static final String TYPE_WORD_FIRST_LEARN = "WORD_FIRST_LEARN";
    public static final String TYPE_WORD_REVIEW = "WORD_REVIEW";
    public static final String TYPE_RATING_UNDONE = "RATING_UNDONE";
    public static final String TYPE_EXAM_ATTEMPT = "EXAM_ATTEMPT";
    public static final String TYPE_PRACTICE = "PRACTICE";
    public static final String TYPE_WRONG_RETRY = "WRONG_RETRY";
    public static final String TYPE_CONTEXT_ANALYSIS = "CONTEXT_ANALYSIS";
    public static final String TYPE_WRITING_REVIEW = "WRITING_REVIEW";
    public static final String TYPE_TRANSLATION_REVIEW = "TRANSLATION_REVIEW";
    public static final String TYPE_SPEAKING = "SPEAKING";
    public static final String TYPE_LISTENING = "LISTENING";
    public static final String TYPE_TASK_DONE = "TASK_DONE";
    public static final String TYPE_GOAL_CHANGED = "GOAL_CHANGED";
    /** One AI scenario dialogue turn pair (a user utterance plus the coach's reply). */
    public static final String TYPE_AI_DIALOGUE = "AI_DIALOGUE";

    public static final String ORIGIN_LOCAL = "LOCAL";
    public static final String ORIGIN_IMPORTED = "IMPORTED";
    public static final String ORIGIN_PREVIEW = "PREVIEW";

    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    @ColumnInfo(name = "event_type")
    public String eventType;

    /** Module code: VOCABULARY / EXAM / AI / SPEAKING / PLAN. */
    @NonNull
    public String module;

    @ColumnInfo(name = "task_id")
    public String taskId;

    @ColumnInfo(name = "resource_ref")
    public String resourceRef;

    /** Primary key of the originating row (review_log.id, exam_attempt.id, …). */
    @ColumnInfo(name = "source_record_id")
    public String sourceRecordId;

    @ColumnInfo(name = "duration_sec", defaultValue = "0")
    public int durationSec;

    @ColumnInfo(name = "occurred_at")
    public long occurredAt;

    @NonNull
    @ColumnInfo(name = "idempotency_key")
    public String idempotencyKey;

    @ColumnInfo(defaultValue = "0")
    public int voided;

    @NonNull
    public String origin;

    /** 0 for preview/mock output that must never enter formal statistics. */
    @ColumnInfo(name = "is_formal", defaultValue = "1")
    public int isFormal;

    public StudyEventEntity(@NonNull String id, @NonNull String eventType, @NonNull String module,
                            String taskId, String resourceRef, String sourceRecordId, int durationSec,
                            long occurredAt, @NonNull String idempotencyKey, int voided,
                            @NonNull String origin, int isFormal) {
        this.id = id;
        this.eventType = eventType;
        this.module = module;
        this.taskId = taskId;
        this.resourceRef = resourceRef;
        this.sourceRecordId = sourceRecordId;
        this.durationSec = durationSec;
        this.occurredAt = occurredAt;
        this.idempotencyKey = idempotencyKey;
        this.voided = voided;
        this.origin = origin;
        this.isFormal = isFormal;
    }
}

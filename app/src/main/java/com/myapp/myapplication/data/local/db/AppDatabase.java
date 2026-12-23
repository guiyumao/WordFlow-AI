package com.myapp.myapplication.data.local.db;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.myapp.myapplication.data.local.dao.AIStoryDao;
import com.myapp.myapplication.data.local.dao.AIPracticeRecordDao;
import com.myapp.myapplication.data.local.dao.AchievementDao;
import com.myapp.myapplication.data.local.dao.CheckInDao;
import com.myapp.myapplication.data.local.dao.LearningGoalDao;
import com.myapp.myapplication.data.local.dao.StudyEventDao;
import com.myapp.myapplication.data.local.dao.StudyPlanDao;
import com.myapp.myapplication.data.local.dao.StudyTaskDao;
import com.myapp.myapplication.data.local.dao.StudyStatsDao;
import com.myapp.myapplication.data.local.dao.ExamDao;
import com.myapp.myapplication.data.local.dao.LearningPlanDao;
import com.myapp.myapplication.data.local.dao.ReviewLogDao;
import com.myapp.myapplication.data.local.dao.SavedSentenceDao;
import com.myapp.myapplication.data.local.dao.StudySessionDao;
import com.myapp.myapplication.data.local.dao.UserSettingDao;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao;
import com.myapp.myapplication.data.local.dao.VocabularyPackDao;
import com.myapp.myapplication.data.local.dao.WordCollectionDao;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.dao.WordNoteDao;
import com.myapp.myapplication.data.local.entity.AIStoryEntity;
import com.myapp.myapplication.data.local.entity.AIPracticeRecordEntity;
import com.myapp.myapplication.data.local.entity.AchievementEntity;
import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;
import com.myapp.myapplication.data.local.entity.DailyStudyPlanEntity;
import com.myapp.myapplication.data.local.entity.LearningGoalRevisionEntity;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;
import com.myapp.myapplication.data.local.entity.StudyTaskEntity;
import com.myapp.myapplication.data.local.entity.UserAchievementEntity;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.PackWordEntity;
import com.myapp.myapplication.data.local.entity.ReviewLogEntity;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.StudySessionEntity;
import com.myapp.myapplication.data.local.entity.UserSettingEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionItemEntity;
import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;
import com.myapp.myapplication.data.local.entity.WrongQuestionEntity;

/**
 * Central Room database for offline-first personal learning data.
 */
@Database(
        entities = {
                UserSettingEntity.class,
                VocabularyPackEntity.class,
                WordEntity.class,
                WordSenseEntity.class,
                WordExampleEntity.class,
                PackWordEntity.class,
                UserWordProgressEntity.class,
                WordCollectionEntity.class,
                WordCollectionItemEntity.class,
                ReviewLogEntity.class,
                LearningPlanEntity.class,
                StudySessionEntity.class,
                AIStoryEntity.class,
                ExamPaperEntity.class,
                ExamAttemptEntity.class,
                WrongQuestionEntity.class,
                AIPracticeRecordEntity.class,
                CheckInRecordEntity.class,
                AchievementEntity.class,
                UserAchievementEntity.class,
                LearningGoalRevisionEntity.class,
                DailyStudyPlanEntity.class,
                StudyTaskEntity.class,
                StudyEventEntity.class,
                SavedSentenceEntity.class,
                WordNoteEntity.class
        },
        version = 15,
        exportSchema = true
)
public abstract class AppDatabase extends RoomDatabase {

    private static volatile AppDatabase instance;

    public abstract UserSettingDao userSettingDao();

    public abstract VocabularyPackDao vocabularyPackDao();

    public abstract WordDao wordDao();

    public abstract UserWordProgressDao userWordProgressDao();

    public abstract WordCollectionDao wordCollectionDao();

    public abstract ReviewLogDao reviewLogDao();

    public abstract LearningPlanDao learningPlanDao();

    public abstract StudySessionDao studySessionDao();

    public abstract AIStoryDao aiStoryDao();
    public abstract AIPracticeRecordDao aiPracticeRecordDao();

    public abstract ExamDao examDao();

    public abstract CheckInDao checkInDao();

    public abstract AchievementDao achievementDao();

    public abstract StudyStatsDao studyStatsDao();

    public abstract LearningGoalDao learningGoalDao();

    public abstract StudyPlanDao studyPlanDao();

    public abstract StudyTaskDao studyTaskDao();
    public abstract StudyEventDao studyEventDao();
    public abstract SavedSentenceDao savedSentenceDao();
    public abstract WordNoteDao wordNoteDao();

    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `vocabulary_pack` (`id` TEXT NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `total_words` INTEGER NOT NULL, `version` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_vocabulary_pack_code` ON `vocabulary_pack` (`code`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word` TEXT NOT NULL COLLATE NOCASE, `us_phonetic` TEXT, `uk_phonetic` TEXT, `us_audio_url` TEXT, `uk_audio_url` TEXT, `root_affix` TEXT, `cefr_level` TEXT, `frequency_rank` INTEGER NOT NULL)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_word_word` ON `word` (`word`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word_sense` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word_id` INTEGER NOT NULL, `pos` TEXT NOT NULL, `meaning_zh` TEXT NOT NULL, `meaning_en` TEXT, `synonyms_json` TEXT, `antonyms_json` TEXT, `collocations_json` TEXT, `sense_order` INTEGER NOT NULL, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_sense_word_id` ON `word_sense` (`word_id`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word_example` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word_id` INTEGER NOT NULL, `sense_id` INTEGER, `sentence_en` TEXT NOT NULL, `sentence_zh` TEXT NOT NULL, `source_tag` TEXT, `audio_url` TEXT, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`sense_id`) REFERENCES `word_sense`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_example_word_id` ON `word_example` (`word_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_example_sense_id` ON `word_example` (`sense_id`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `pack_word` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pack_id` TEXT NOT NULL, `word_id` INTEGER NOT NULL, `importance` INTEGER NOT NULL, `exam_notes` TEXT, `unit_no` INTEGER NOT NULL, FOREIGN KEY(`pack_id`) REFERENCES `vocabulary_pack`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pack_word_pack_id_word_id` ON `pack_word` (`pack_id`, `word_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pack_word_word_id` ON `pack_word` (`word_id`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `user_word_progress` (`id` TEXT NOT NULL, `word_id` INTEGER NOT NULL, `pack_id` TEXT NOT NULL, `is_in_wordbook` INTEGER NOT NULL, `is_favorite` INTEGER NOT NULL, `mastery_level` INTEGER NOT NULL, `fsrs_state` INTEGER NOT NULL, `difficulty` REAL NOT NULL, `stability` REAL NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `last_review_at` INTEGER NOT NULL, `due_at` INTEGER NOT NULL, `sync_status` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`pack_id`) REFERENCES `vocabulary_pack`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_word_progress_word_id_pack_id` ON `user_word_progress` (`word_id`, `pack_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_word_progress_pack_id_due_at` ON `user_word_progress` (`pack_id`, `due_at`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word_collection` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `created_at` INTEGER NOT NULL)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_word_collection_name` ON `word_collection` (`name`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word_collection_item` (`collection_id` INTEGER NOT NULL, `word_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`collection_id`, `word_id`), FOREIGN KEY(`collection_id`) REFERENCES `word_collection`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_collection_item_word_id` ON `word_collection_item` (`word_id`)");
        }
    };

    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `review_log` (`id` TEXT NOT NULL, `progress_id` TEXT NOT NULL, `rating` INTEGER NOT NULL, `state_before` INTEGER NOT NULL, `stability_before` REAL NOT NULL, `difficulty_before` REAL NOT NULL, `elapsed_days` REAL NOT NULL, `scheduled_days` REAL NOT NULL, `review_duration_ms` INTEGER NOT NULL, `reviewed_at` INTEGER NOT NULL, `sync_status` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`progress_id`) REFERENCES `user_word_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_log_progress_id` ON `review_log` (`progress_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_log_reviewed_at` ON `review_log` (`reviewed_at`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `learning_plan` (`id` INTEGER NOT NULL, `active_pack_id` TEXT NOT NULL, `daily_new_limit` INTEGER NOT NULL, `daily_review_limit` INTEGER NOT NULL, `target_exam_date` TEXT, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))");

            db.execSQL("CREATE TABLE IF NOT EXISTS `study_session` (`id` TEXT NOT NULL, `module_type` TEXT NOT NULL, `duration_sec` INTEGER NOT NULL, `items_count` INTEGER NOT NULL, `started_at` INTEGER NOT NULL, `ended_at` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_session_started_at` ON `study_session` (`started_at`)");
        }
    };

    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `ai_story` (`id` TEXT NOT NULL, `pack_id` TEXT, `title` TEXT, `theme` TEXT, `cefr_level` TEXT, `target_words_json` TEXT, `content_en` TEXT, `sentences_json` TEXT, `quiz_json` TEXT, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))");
        }
    };

    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `exam_paper` (`id` TEXT NOT NULL, `system_id` TEXT NOT NULL, `year` INTEGER NOT NULL, `month` INTEGER NOT NULL, `paper_no` INTEGER NOT NULL, `title` TEXT NOT NULL, `source_type` TEXT NOT NULL, `duration_min` INTEGER NOT NULL, `total_score` REAL NOT NULL, `payload_json` TEXT NOT NULL, `is_completed` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_paper_system_id_year` ON `exam_paper` (`system_id`, `year`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `exam_attempt` (`id` TEXT NOT NULL, `paper_id` TEXT, `mode` TEXT NOT NULL, `status` TEXT NOT NULL, `objective_score` REAL NOT NULL, `subjective_ai_est_score` REAL NOT NULL, `elapsed_sec` INTEGER NOT NULL, `remaining_sec` INTEGER NOT NULL, `answers_json` TEXT, `started_at` INTEGER NOT NULL, `submitted_at` INTEGER NOT NULL, `sync_status` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_attempt_paper_id` ON `exam_attempt` (`paper_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_attempt_status` ON `exam_attempt` (`status`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `wrong_question` (`question_id` TEXT NOT NULL, `paper_id` TEXT, `system_id` TEXT NOT NULL, `paper_year` INTEGER NOT NULL, `question_type` TEXT NOT NULL, `stem` TEXT NOT NULL, `passage` TEXT, `options_json` TEXT, `correct_answer` TEXT, `answer_status` TEXT, `wrong_count` INTEGER NOT NULL, `last_user_answer` TEXT, `ai_diagnosis` TEXT, `is_bookmarked` INTEGER NOT NULL, `is_resolved` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`question_id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_wrong_question_system_id` ON `wrong_question` (`system_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_wrong_question_wrong_count` ON `wrong_question` (`wrong_count`)");
        }
    };

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    String name = com.myapp.myapplication.core.session.AccountScope
                            .activeDatabaseName(context);
                    instance = builder(context, name).build();
                }
            }
        }
        return instance;
    }

    /** Publish the new scope immediately. Drain old seed/write tasks on the same serial
     * disk queue before closing their Room handle, including during rapid login/logout. */
    public static synchronized AppDatabase switchToAccount(Context context, String userId,
                                                            java.util.concurrent.Executor diskQueue) {
        String name = com.myapp.myapplication.core.session.AccountScope.databaseNameFor(userId);
        AppDatabase previous = instance;
        AppDatabase next = builder(context, name).build();
        com.myapp.myapplication.core.session.AccountScope.setActiveDatabaseName(context, name);
        instance = next;
        if (previous != null) diskQueue.execute(previous::close);
        return next;
    }

    public static synchronized void closeInstance() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    /** Separate guest handle for a transactional backup while an account is active. */
    public static AppDatabase openGuestForClaim(Context context) {
        return builder(context, com.myapp.myapplication.core.session.AccountScope.GUEST_DB).build();
    }

    static RoomDatabase.Builder<AppDatabase> builder(Context context, String databaseName) {
        return Room.databaseBuilder(context.getApplicationContext(), AppDatabase.class, databaseName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                        MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                        MIGRATION_13_14, MIGRATION_14_15);
    }

    /**
     * v14 adds the dynamic study plan engine and resource provenance.
     *
     * <p>Purely additive: no existing row is rewritten. Legacy words and packs are stamped
     * {@code LEGACY_UNVERIFIED} rather than being given an invented licence, so the UI can say
     * "source unknown" honestly. The old single-row {@code learning_plan} table is kept
     * untouched — it still drives the review queue limits — and is mirrored into
     * {@code learning_goal_revision} only when the user next edits their goal.</p>
     */
    public static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `learning_goal_revision` (" +
                    "`id` TEXT NOT NULL, " +
                    "`revision_no` INTEGER NOT NULL, " +
                    "`exam_system` TEXT NOT NULL, " +
                    "`exam_date` TEXT, " +
                    "`daily_minutes` INTEGER NOT NULL DEFAULT 30, " +
                    "`daily_new_target` INTEGER NOT NULL DEFAULT 20, " +
                    "`daily_review_target` INTEGER NOT NULL DEFAULT 100, " +
                    "`learner_level` TEXT, " +
                    "`weak_skills` TEXT, " +
                    "`ai_recommend_enabled` INTEGER NOT NULL DEFAULT 1, " +
                    "`effective_from` INTEGER NOT NULL, " +
                    "`effective_until` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, " +
                    "`is_active` INTEGER NOT NULL DEFAULT 1, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS " +
                    "`index_learning_goal_revision_revision_no` " +
                    "ON `learning_goal_revision` (`revision_no`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_goal_revision_is_active` " +
                    "ON `learning_goal_revision` (`is_active`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `daily_study_plan` (" +
                    "`id` TEXT NOT NULL, " +
                    "`plan_date` TEXT NOT NULL, " +
                    "`goal_revision_id` TEXT, " +
                    "`generated_at` INTEGER NOT NULL, " +
                    "`available_minutes` INTEGER NOT NULL DEFAULT 30, " +
                    "`status` TEXT NOT NULL, " +
                    "`adjust_reason` TEXT, " +
                    "`plan_version` INTEGER NOT NULL DEFAULT 1, " +
                    "`due_backlog` INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_study_plan_plan_date` " +
                    "ON `daily_study_plan` (`plan_date`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `study_task` (" +
                    "`id` TEXT NOT NULL, " +
                    "`plan_id` TEXT NOT NULL, " +
                    "`task_type` TEXT NOT NULL, " +
                    "`source_ref` TEXT, " +
                    "`reason` TEXT NOT NULL, " +
                    "`priority` INTEGER NOT NULL DEFAULT 50, " +
                    "`est_minutes` INTEGER NOT NULL DEFAULT 5, " +
                    "`target_count` INTEGER NOT NULL DEFAULT 0, " +
                    "`done_count` INTEGER NOT NULL DEFAULT 0, " +
                    "`status` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, " +
                    "`completed_at` INTEGER NOT NULL DEFAULT 0, " +
                    "`sort_order` INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_task_plan_id` " +
                    "ON `study_task` (`plan_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_task_task_type` " +
                    "ON `study_task` (`task_type`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_task_status` " +
                    "ON `study_task` (`status`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `study_event` (" +
                    "`id` TEXT NOT NULL, " +
                    "`event_type` TEXT NOT NULL, " +
                    "`module` TEXT NOT NULL, " +
                    "`task_id` TEXT, " +
                    "`resource_ref` TEXT, " +
                    "`source_record_id` TEXT, " +
                    "`duration_sec` INTEGER NOT NULL DEFAULT 0, " +
                    "`occurred_at` INTEGER NOT NULL, " +
                    "`idempotency_key` TEXT NOT NULL, " +
                    "`voided` INTEGER NOT NULL DEFAULT 0, " +
                    "`origin` TEXT NOT NULL, " +
                    "`is_formal` INTEGER NOT NULL DEFAULT 1, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_study_event_idempotency_key` " +
                    "ON `study_event` (`idempotency_key`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_event_occurred_at` " +
                    "ON `study_event` (`occurred_at`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_event_event_type` " +
                    "ON `study_event` (`event_type`)");

            db.execSQL("ALTER TABLE `word` ADD COLUMN `source` TEXT");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `source_url` TEXT");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `license` TEXT");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `data_version` TEXT");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `imported_at` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `verification_status` TEXT");
            db.execSQL("ALTER TABLE `word` ADD COLUMN `external_id` TEXT");
            db.execSQL("UPDATE `word` SET `verification_status` = 'LEGACY_UNVERIFIED' " +
                    "WHERE `verification_status` IS NULL");

            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `pack_origin` TEXT");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `source` TEXT");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `source_url` TEXT");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `license` TEXT");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `data_version` TEXT");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `imported_at` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `vocabulary_pack` ADD COLUMN `verification_status` TEXT");
            db.execSQL("UPDATE `vocabulary_pack` SET `pack_origin` = 'BUILTIN', " +
                    "`verification_status` = 'LEGACY_UNVERIFIED' " +
                    "WHERE `pack_origin` IS NULL");
        }
    };

    /**
     * v15 adds the user-owned sentence book and per-word notes. Purely additive: both tables
     * start empty and never rewrite a review, progress or plan row.
     */
    public static final Migration MIGRATION_14_15 = new Migration(14, 15) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `saved_sentence` (" +
                    "`id` TEXT NOT NULL, " +
                    "`word_id` INTEGER NOT NULL, " +
                    "`pack_id` TEXT NOT NULL, " +
                    "`word_text` TEXT NOT NULL, " +
                    "`sentence_en` TEXT NOT NULL, " +
                    "`sentence_zh` TEXT, " +
                    "`created_at` INTEGER NOT NULL, " +
                    "`sync_status` INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_sentence_word_id_pack_id` " +
                    "ON `saved_sentence` (`word_id`, `pack_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_sentence_created_at` " +
                    "ON `saved_sentence` (`created_at`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `word_note` (" +
                    "`id` TEXT NOT NULL, " +
                    "`word_id` INTEGER NOT NULL, " +
                    "`pack_id` TEXT NOT NULL, " +
                    "`word_text` TEXT NOT NULL, " +
                    "`content` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, " +
                    "`sync_status` INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY(`id`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_word_note_word_id_pack_id` " +
                    "ON `word_note` (`word_id`, `pack_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_note_updated_at` " +
                    "ON `word_note` (`updated_at`)");
        }
    };

    /**
     * v13 adds per-review scheduling-algorithm traceability. Existing rows are stamped with
     * {@code legacy.wordflow.v0} instead of being deleted or silently rewritten, so an old
     * review can never be mistaken for one produced by the standardised FSRS-4.5 core.
     */
    public static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE review_log ADD COLUMN algorithm_version TEXT");
            db.execSQL("UPDATE review_log SET algorithm_version = 'legacy.wordflow.v0' " +
                    "WHERE algorithm_version IS NULL");
        }
    };

    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE exam_attempt ADD COLUMN questions_json TEXT");
            db.execSQL("ALTER TABLE exam_attempt ADD COLUMN question_index INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE wrong_question SET answer_status = 'PRACTICE_KEY' " +
                    "WHERE (paper_id = 'sample-ky1-2025' AND question_id IN ('q-ky-1', 'q-ky-2')) " +
                    "OR (paper_id = 'sample-cet4-2025' AND question_id = 'q-cet4-1')");
        }
    };

    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE ai_practice_record (id TEXT NOT NULL PRIMARY KEY, " +
                    "module TEXT NOT NULL, title TEXT NOT NULL, source_text TEXT NOT NULL, " +
                    "result TEXT NOT NULL, created_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX index_ai_practice_record_module_created_at " +
                    "ON ai_practice_record (module, created_at)");
        }
    };

    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE exam_attempt ADD COLUMN section_times_json TEXT");
        }
    };

    public static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE review_log ADD COLUMN voided_at INTEGER NOT NULL DEFAULT 0");
        }
    };

    public static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE wrong_question ADD COLUMN sync_status INTEGER NOT NULL DEFAULT 1");
        }
    };

    public static final Migration MIGRATION_11_12 = new Migration(11, 12) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("UPDATE vocabulary_pack SET total_words = " +
                    "(SELECT COUNT(*) FROM pack_word WHERE pack_id = vocabulary_pack.id)");
        }
    };

    public static final Migration MIGRATION_10_11 = new Migration(10, 11) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `check_in_record` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`check_in_date` TEXT NOT NULL, `checked_at` INTEGER NOT NULL, " +
                    "`time_zone_id` TEXT NOT NULL, `created_at` INTEGER NOT NULL)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_check_in_record_check_in_date` " +
                    "ON `check_in_record` (`check_in_date`)");

            db.execSQL("CREATE TABLE IF NOT EXISTS `achievement` (" +
                    "`code` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                    "`icon` TEXT NOT NULL, `target_value` INTEGER NOT NULL, " +
                    "`achievement_type` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`code`))");

            db.execSQL("CREATE TABLE IF NOT EXISTS `user_achievement` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`achievement_code` TEXT NOT NULL, `unlocked` INTEGER NOT NULL, " +
                    "`unlocked_at` INTEGER NOT NULL, `progress` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`achievement_code`) REFERENCES `achievement`(`code`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_achievement_achievement_code` " +
                    "ON `user_achievement` (`achievement_code`)");

            String[][] seeds = new String[][]{
                    {"FIRST_CHECKIN", "初次打卡", "完成人生第一次学习签到", "streak", "1", "STREAK", "10"},
                    {"STREAK_3", "三日不辍", "连续签到 3 天", "streak", "3", "STREAK", "20"},
                    {"STREAK_7", "七日成习", "连续签到 7 天", "streak", "7", "STREAK", "30"},
                    {"STREAK_15", "半月坚持", "连续签到 15 天", "streak", "15", "STREAK", "40"},
                    {"STREAK_30", "一月不怠", "连续签到 30 天", "streak", "30", "STREAK", "50"},
                    {"STREAK_100", "百日之约", "连续签到 100 天", "streak", "100", "STREAK", "60"},
                    {"MASTER_100", "词汇破百", "累计掌握 100 个单词", "words", "100", "WORDS", "70"},
                    {"MASTER_500", "词汇五百", "累计掌握 500 个单词", "words", "500", "WORDS", "80"},
                    {"MASTER_1000", "词汇千计", "累计掌握 1000 个单词", "words", "1000", "WORDS", "90"},
                    {"EXAM_1", "首战告捷", "完成第一套真题", "exam", "1", "EXAM", "100"},
                    {"EXAM_10", "十卷磨砺", "完成 10 套真题", "exam", "10", "EXAM", "110"},
                    {"EXAM_50", "五十卷成", "完成 50 套真题", "exam", "50", "EXAM", "120"},
                    {"AI_50", "AI 共学", "完成 50 次 AI 学习", "ai", "50", "AI", "130"}
            };
            for (String[] seed : seeds) {
                db.execSQL("INSERT OR IGNORE INTO `achievement` " +
                                "(`code`,`title`,`description`,`icon`,`target_value`,`achievement_type`,`sort_order`) " +
                                "VALUES (?,?,?,?,?,?,?)",
                        new Object[]{seed[0], seed[1], seed[2], seed[3],
                                Integer.parseInt(seed[4]), seed[5], Integer.parseInt(seed[6])});
            }
        }
    };
}

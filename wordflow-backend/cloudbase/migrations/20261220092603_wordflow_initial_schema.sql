CREATE TABLE alembic_version (
    version_num VARCHAR(32) NOT NULL, 
    CONSTRAINT alembic_version_pkc PRIMARY KEY (version_num)
);

-- Running upgrade  -> 0001

CREATE TABLE ai_conversation (
    id VARCHAR(64) NOT NULL, 
    scenario VARCHAR(64) NOT NULL, 
    role_name VARCHAR(64) NOT NULL, 
    cefr_level VARCHAR(8) NOT NULL, 
    target_words_json TEXT NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id)
);

CREATE TABLE ai_response_cache (
    cache_key VARCHAR(128) NOT NULL, 
    task_type VARCHAR(64) NOT NULL, 
    response_json TEXT NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (cache_key)
);

CREATE INDEX ix_ai_response_cache_task_type ON ai_response_cache (task_type);

CREATE TABLE ai_story (
    id VARCHAR(64) NOT NULL, 
    pack_id VARCHAR(32) NOT NULL, 
    theme VARCHAR(128) NOT NULL, 
    cefr_level VARCHAR(8) NOT NULL, 
    target_words_json TEXT NOT NULL, 
    content_en TEXT NOT NULL, 
    sentences_json TEXT NOT NULL, 
    quiz_json TEXT NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id)
);

CREATE TABLE exam_attempt (
    id VARCHAR(64) NOT NULL, 
    paper_id VARCHAR(64) NOT NULL, 
    mode VARCHAR(32) NOT NULL, 
    objective_score FLOAT NOT NULL, 
    subjective_est_score FLOAT NOT NULL, 
    elapsed_sec INTEGER NOT NULL, 
    answers_json TEXT NOT NULL, 
    submitted_at INTEGER NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_exam_attempt_paper_id ON exam_attempt (paper_id);

CREATE TABLE exam_paper (
    id VARCHAR(64) NOT NULL, 
    system_id VARCHAR(32) NOT NULL, 
    year INTEGER NOT NULL, 
    month INTEGER NOT NULL, 
    paper_no INTEGER NOT NULL, 
    title VARCHAR(256) NOT NULL, 
    source_type VARCHAR(32) NOT NULL, 
    duration_min INTEGER NOT NULL, 
    total_score FLOAT NOT NULL, 
    payload_json TEXT NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_exam_paper_system_id ON exam_paper (system_id);

CREATE INDEX ix_exam_paper_year ON exam_paper (year);

CREATE TABLE review_log (
    id VARCHAR(64) NOT NULL, 
    progress_id VARCHAR(64) NOT NULL, 
    rating INTEGER NOT NULL, 
    state_before INTEGER NOT NULL, 
    stability_before FLOAT NOT NULL, 
    difficulty_before FLOAT NOT NULL, 
    elapsed_days FLOAT NOT NULL, 
    scheduled_days FLOAT NOT NULL, 
    review_duration_ms INTEGER NOT NULL, 
    reviewed_at INTEGER NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_review_log_progress_id ON review_log (progress_id);

CREATE INDEX ix_review_log_reviewed_at ON review_log (reviewed_at);

CREATE TABLE token_usage_log (
    id SERIAL NOT NULL, 
    task_type VARCHAR(64) NOT NULL, 
    model_name VARCHAR(64) NOT NULL, 
    prompt_tokens INTEGER NOT NULL, 
    completion_tokens INTEGER NOT NULL, 
    is_fallback BOOLEAN NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_token_usage_log_task_type ON token_usage_log (task_type);

CREATE TABLE user_word_progress (
    id VARCHAR(64) NOT NULL, 
    word_id INTEGER NOT NULL, 
    word_text VARCHAR(128) NOT NULL, 
    pack_id VARCHAR(32) NOT NULL, 
    is_in_wordbook BOOLEAN NOT NULL, 
    is_favorite BOOLEAN NOT NULL, 
    mastery_level INTEGER NOT NULL, 
    fsrs_state INTEGER NOT NULL, 
    difficulty FLOAT NOT NULL, 
    stability FLOAT NOT NULL, 
    reps INTEGER NOT NULL, 
    lapses INTEGER NOT NULL, 
    last_review_at INTEGER NOT NULL, 
    due_at INTEGER NOT NULL, 
    updated_at INTEGER NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_user_word_progress_pack_id ON user_word_progress (pack_id);

CREATE INDEX ix_user_word_progress_word_id ON user_word_progress (word_id);

CREATE TABLE wrong_question (
    question_id VARCHAR(64) NOT NULL, 
    system_id VARCHAR(32) NOT NULL, 
    paper_year INTEGER NOT NULL, 
    question_type VARCHAR(32) NOT NULL, 
    wrong_count INTEGER NOT NULL, 
    last_user_answer TEXT NOT NULL, 
    ai_diagnosis TEXT NOT NULL, 
    is_resolved BOOLEAN NOT NULL, 
    updated_at INTEGER NOT NULL, 
    PRIMARY KEY (question_id)
);

CREATE INDEX ix_wrong_question_system_id ON wrong_question (system_id);

CREATE TABLE ai_conversation_message (
    id VARCHAR(64) NOT NULL, 
    conversation_id VARCHAR(64) NOT NULL, 
    sender VARCHAR(16) NOT NULL, 
    content TEXT NOT NULL, 
    correction_json TEXT NOT NULL, 
    better_expression TEXT NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id), 
    FOREIGN KEY(conversation_id) REFERENCES ai_conversation (id) ON DELETE CASCADE
);

CREATE INDEX ix_ai_conversation_message_conversation_id ON ai_conversation_message (conversation_id);

INSERT INTO alembic_version (version_num) VALUES ('0001');

-- Running upgrade 0001 -> 0002

ALTER TABLE user_word_progress ALTER COLUMN last_review_at TYPE BIGINT;

ALTER TABLE user_word_progress ALTER COLUMN due_at TYPE BIGINT;

ALTER TABLE user_word_progress ALTER COLUMN updated_at TYPE BIGINT;

ALTER TABLE review_log ALTER COLUMN reviewed_at TYPE BIGINT;

ALTER TABLE exam_attempt ALTER COLUMN submitted_at TYPE BIGINT;

ALTER TABLE wrong_question ALTER COLUMN updated_at TYPE BIGINT;

UPDATE alembic_version SET version_num='0002' WHERE alembic_version.version_num = '0001';

-- Running upgrade 0002 -> 0003

ALTER TABLE review_log ADD COLUMN voided_at BIGINT DEFAULT '0' NOT NULL;

UPDATE alembic_version SET version_num='0003' WHERE alembic_version.version_num = '0002';

-- Running upgrade 0003 -> 0004

CREATE TABLE users (
    id VARCHAR(36) NOT NULL, 
    username VARCHAR(64) NOT NULL, 
    email VARCHAR(128), 
    password_hash TEXT NOT NULL, 
    status VARCHAR(16) DEFAULT 'active' NOT NULL, 
    is_admin BOOLEAN DEFAULT false NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    deleted_at TIMESTAMP WITHOUT TIME ZONE, 
    PRIMARY KEY (id), 
    CONSTRAINT uq_users_username UNIQUE (username), 
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE INDEX ix_users_username ON users (username);

CREATE INDEX ix_users_email ON users (email);

CREATE TABLE user_profiles (
    user_id VARCHAR(36) NOT NULL, 
    nickname VARCHAR(64) DEFAULT '' NOT NULL, 
    avatar VARCHAR(256) DEFAULT '' NOT NULL, 
    english_level VARCHAR(16) DEFAULT 'B2' NOT NULL, 
    current_goal VARCHAR(128) DEFAULT '' NOT NULL, 
    target_exam VARCHAR(32) DEFAULT 'CET4' NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (user_id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE user_settings (
    user_id VARCHAR(36) NOT NULL, 
    daily_new_word_goal INTEGER DEFAULT '20' NOT NULL, 
    daily_review_goal INTEGER DEFAULT '60' NOT NULL, 
    daily_study_minutes INTEGER DEFAULT '45' NOT NULL, 
    reminder_enabled BOOLEAN DEFAULT false NOT NULL, 
    reminder_time VARCHAR(8) DEFAULT '20:00' NOT NULL, 
    time_zone VARCHAR(64) DEFAULT 'Asia/Shanghai' NOT NULL, 
    preferred_language VARCHAR(8) DEFAULT 'zh' NOT NULL, 
    preferred_theme VARCHAR(32) DEFAULT 'DEEP_BLUE' NOT NULL, 
    version INTEGER DEFAULT '1' NOT NULL, 
    updated_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (user_id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE user_devices (
    id VARCHAR(36) NOT NULL, 
    user_id VARCHAR(36) NOT NULL, 
    device_id VARCHAR(64) NOT NULL, 
    device_name VARCHAR(128) DEFAULT '' NOT NULL, 
    platform VARCHAR(32) DEFAULT 'android' NOT NULL, 
    app_version VARCHAR(32) DEFAULT '' NOT NULL, 
    first_seen_at BIGINT DEFAULT '0' NOT NULL, 
    last_seen_at BIGINT DEFAULT '0' NOT NULL, 
    status VARCHAR(16) DEFAULT 'active' NOT NULL, 
    PRIMARY KEY (id), 
    CONSTRAINT uq_user_device UNIQUE (user_id, device_id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_user_devices_user_id ON user_devices (user_id);

CREATE TABLE auth_sessions (
    id VARCHAR(36) NOT NULL, 
    user_id VARCHAR(36) NOT NULL, 
    device_id VARCHAR(64) NOT NULL, 
    refresh_token_hash VARCHAR(64) DEFAULT '' NOT NULL, 
    expires_at BIGINT DEFAULT '0' NOT NULL, 
    revoked_at BIGINT DEFAULT '0' NOT NULL, 
    last_used_at BIGINT DEFAULT '0' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_auth_sessions_user_id ON auth_sessions (user_id);

CREATE INDEX ix_auth_sessions_device_id ON auth_sessions (device_id);

CREATE INDEX ix_auth_sessions_refresh_token_hash ON auth_sessions (refresh_token_hash);

CREATE TABLE login_logs (
    id SERIAL NOT NULL, 
    user_id VARCHAR(36), 
    device_id VARCHAR(64) DEFAULT '' NOT NULL, 
    action VARCHAR(24) NOT NULL, 
    detail VARCHAR(256) DEFAULT '' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_login_logs_user_id ON login_logs (user_id);

CREATE INDEX ix_login_logs_action ON login_logs (action);

CREATE TABLE checkin_records (
    user_id VARCHAR(36) NOT NULL, 
    checkin_date VARCHAR(10) NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    source_device VARCHAR(64) DEFAULT '' NOT NULL, 
    PRIMARY KEY (user_id, checkin_date), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE sync_operations (
    operation_id VARCHAR(64) NOT NULL, 
    user_id VARCHAR(36) NOT NULL, 
    device_id VARCHAR(64) DEFAULT '' NOT NULL, 
    result_json TEXT DEFAULT '{}' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (operation_id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_sync_operations_user_id ON sync_operations (user_id);

CREATE TABLE sync_changes (
    seq BIGSERIAL NOT NULL, 
    user_id VARCHAR(36) NOT NULL, 
    entity_type VARCHAR(32) NOT NULL, 
    entity_id VARCHAR(80) NOT NULL, 
    operation VARCHAR(16) DEFAULT 'upsert' NOT NULL, 
    version INTEGER DEFAULT '1' NOT NULL, 
    payload_json TEXT DEFAULT '{}' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (seq)
);

CREATE INDEX ix_sync_changes_user_id ON sync_changes (user_id);

CREATE INDEX ix_sync_changes_entity_type ON sync_changes (entity_type);

ALTER TABLE user_word_progress ADD COLUMN user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL;

CREATE INDEX ix_user_word_progress_user_id ON user_word_progress (user_id);

ALTER TABLE review_log ADD COLUMN user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL;

CREATE INDEX ix_review_log_user_id ON review_log (user_id);

ALTER TABLE exam_attempt ADD COLUMN user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL;

CREATE INDEX ix_exam_attempt_user_id ON exam_attempt (user_id);

ALTER TABLE ai_story ADD COLUMN user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL;

CREATE INDEX ix_ai_story_user_id ON ai_story (user_id);

ALTER TABLE ai_conversation ADD COLUMN user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL;

CREATE INDEX ix_ai_conversation_user_id ON ai_conversation (user_id);

ALTER TABLE exam_paper ADD COLUMN owner_user_id VARCHAR(36);

CREATE INDEX ix_exam_paper_owner_user_id ON exam_paper (owner_user_id);

CREATE TABLE user_wrong_question (
    user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL, 
    question_id VARCHAR(64) NOT NULL, 
    system_id VARCHAR(32) NOT NULL, 
    paper_year INTEGER DEFAULT '0' NOT NULL, 
    question_type VARCHAR(32) NOT NULL, 
    wrong_count INTEGER DEFAULT '1' NOT NULL, 
    last_user_answer TEXT DEFAULT '' NOT NULL, 
    ai_diagnosis TEXT DEFAULT '' NOT NULL, 
    is_resolved BOOLEAN DEFAULT false NOT NULL, 
    updated_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (user_id, question_id)
);

CREATE INDEX ix_user_wrong_question_system_id ON user_wrong_question (system_id);

INSERT INTO user_wrong_question (user_id, question_id, system_id, paper_year, question_type, wrong_count, last_user_answer, ai_diagnosis, is_resolved, updated_at) SELECT 'legacy', question_id, system_id, paper_year, question_type, wrong_count, last_user_answer, ai_diagnosis, is_resolved, updated_at FROM wrong_question;

DROP TABLE wrong_question;

DELETE FROM user_word_progress WHERE id IN ( SELECT id FROM (SELECT id, ROW_NUMBER() OVER ( PARTITION BY user_id, word_id, pack_id ORDER BY updated_at DESC, id DESC) AS rn FROM user_word_progress) ranked WHERE ranked.rn > 1);

CREATE UNIQUE INDEX uq_user_word_progress ON user_word_progress (user_id, word_id, pack_id);

UPDATE alembic_version SET version_num='0004' WHERE alembic_version.version_num = '0003';

-- Running upgrade 0004 -> 0005

CREATE TABLE mastery_evidence (
    id VARCHAR(64) NOT NULL, 
    user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL, 
    word_id INTEGER NOT NULL, 
    word_text VARCHAR(128) DEFAULT '' NOT NULL, 
    dimension VARCHAR(16) NOT NULL, 
    outcome BOOLEAN DEFAULT false NOT NULL, 
    hint_used BOOLEAN DEFAULT false NOT NULL, 
    answered_text VARCHAR(256) DEFAULT '' NOT NULL, 
    detail TEXT DEFAULT '{}' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_mastery_evidence_user_id ON mastery_evidence (user_id);

CREATE INDEX ix_mastery_evidence_word_id ON mastery_evidence (word_id);

CREATE INDEX ix_mastery_evidence_word_text ON mastery_evidence (word_text);

CREATE INDEX ix_mastery_evidence_dimension ON mastery_evidence (dimension);

CREATE TABLE scene_challenge (
    id VARCHAR(64) NOT NULL, 
    user_id VARCHAR(36) DEFAULT 'legacy' NOT NULL, 
    scenario VARCHAR(32) NOT NULL, 
    role_name VARCHAR(64) DEFAULT '' NOT NULL, 
    place VARCHAR(64) DEFAULT '' NOT NULL, 
    cefr_level VARCHAR(8) DEFAULT 'B1' NOT NULL, 
    target_words_json TEXT DEFAULT '[]' NOT NULL, 
    tasks_json TEXT DEFAULT '[]' NOT NULL, 
    status VARCHAR(16) DEFAULT 'active' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    finished_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (id)
);

CREATE INDEX ix_scene_challenge_user_id ON scene_challenge (user_id);

CREATE TABLE scene_challenge_turn (
    id VARCHAR(64) NOT NULL, 
    challenge_id VARCHAR(64) NOT NULL, 
    sender VARCHAR(8) DEFAULT 'USER' NOT NULL, 
    text TEXT DEFAULT '' NOT NULL, 
    evaluation_json TEXT DEFAULT '{}' NOT NULL, 
    created_at BIGINT DEFAULT '0' NOT NULL, 
    PRIMARY KEY (id), 
    FOREIGN KEY(challenge_id) REFERENCES scene_challenge (id) ON DELETE CASCADE
);

CREATE INDEX ix_scene_challenge_turn_challenge_id ON scene_challenge_turn (challenge_id);

UPDATE alembic_version SET version_num='0005' WHERE alembic_version.version_num = '0004';

-- Running upgrade 0005 -> 0006

ALTER TABLE mastery_evidence ADD COLUMN attempt_id VARCHAR(64) DEFAULT '' NOT NULL;

ALTER TABLE mastery_evidence ADD COLUMN answered_at BIGINT DEFAULT '0' NOT NULL;

CREATE UNIQUE INDEX uq_mastery_attempt ON mastery_evidence (user_id, attempt_id) WHERE attempt_id <> '';

UPDATE alembic_version SET version_num='0006' WHERE alembic_version.version_num = '0005';

-- Running upgrade 0006 -> 0007

ALTER TABLE users ADD COLUMN role VARCHAR(20) DEFAULT 'student' NOT NULL CONSTRAINT ck_users_role CHECK (role IN ('student','content_editor','reviewer','admin'));

UPDATE users SET role='admin' WHERE users.is_admin IS true;

CREATE TABLE account_role_audit (
    id SERIAL NOT NULL, 
    actor_id VARCHAR(36), 
    subject_id VARCHAR(36) NOT NULL, 
    previous_role VARCHAR(20) NOT NULL, 
    new_role VARCHAR(20) NOT NULL, 
    source VARCHAR(20) NOT NULL, 
    reason VARCHAR(200) NOT NULL, 
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL, 
    PRIMARY KEY (id)
);

UPDATE alembic_version SET version_num='0007' WHERE alembic_version.version_num = '0006';

-- Running upgrade 0007 -> 0008

CREATE TABLE editorial_scenes (
    id SERIAL NOT NULL, 
    phrase_key VARCHAR(160) NOT NULL, 
    content JSON NOT NULL, 
    search_text TEXT NOT NULL, 
    status VARCHAR(16) NOT NULL, 
    revision INTEGER NOT NULL, 
    author_id VARCHAR(36) NOT NULL, 
    submitter_id VARCHAR(36), 
    reason TEXT NOT NULL, 
    published_version INTEGER NOT NULL, 
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL, 
    PRIMARY KEY (id), 
    UNIQUE (phrase_key), 
    FOREIGN KEY(author_id) REFERENCES users (id), 
    FOREIGN KEY(submitter_id) REFERENCES users (id)
);

CREATE TABLE editorial_releases (
    scene_id INTEGER NOT NULL, 
    version INTEGER NOT NULL, 
    content JSON NOT NULL, 
    search_text TEXT NOT NULL, 
    publisher_id VARCHAR(36) NOT NULL, 
    published_at TIMESTAMP WITH TIME ZONE NOT NULL, 
    restored_from INTEGER, 
    PRIMARY KEY (scene_id, version), 
    FOREIGN KEY(scene_id) REFERENCES editorial_scenes (id), 
    FOREIGN KEY(publisher_id) REFERENCES users (id)
);

CREATE TABLE editorial_scene_audit (
    id SERIAL NOT NULL, 
    scene_id INTEGER NOT NULL, 
    action VARCHAR(16) NOT NULL, 
    actor_id VARCHAR(36) NOT NULL, 
    from_status VARCHAR(16), 
    to_status VARCHAR(16) NOT NULL, 
    from_version INTEGER NOT NULL, 
    to_version INTEGER NOT NULL, 
    revision INTEGER NOT NULL, 
    reason TEXT NOT NULL, 
    created_at TIMESTAMP WITH TIME ZONE NOT NULL, 
    PRIMARY KEY (id), 
    FOREIGN KEY(scene_id) REFERENCES editorial_scenes (id), 
    FOREIGN KEY(actor_id) REFERENCES users (id)
);

CREATE INDEX ix_editorial_scene_audit_scene_id ON editorial_scene_audit (scene_id);

UPDATE alembic_version SET version_num='0008' WHERE alembic_version.version_num = '0007';

-- Running upgrade 0008 -> 0009

CREATE TABLE scene_practice_events (
    user_id VARCHAR(36) NOT NULL, 
    id VARCHAR(36) NOT NULL, 
    scene_key VARCHAR(128) NOT NULL, 
    target VARCHAR(128) NOT NULL, 
    phrase VARCHAR(160) NOT NULL, 
    first_independent BOOLEAN NOT NULL, 
    second_independent BOOLEAN NOT NULL, 
    completed_at BIGINT NOT NULL, 
    platform VARCHAR(32) NOT NULL, 
    PRIMARY KEY (user_id, id), 
    FOREIGN KEY(user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_scene_practice_user_time ON scene_practice_events (user_id, completed_at, id);

UPDATE alembic_version SET version_num='0009' WHERE alembic_version.version_num = '0008';

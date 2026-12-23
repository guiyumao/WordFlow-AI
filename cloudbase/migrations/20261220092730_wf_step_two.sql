ALTER TABLE user_word_progress ALTER COLUMN last_review_at TYPE BIGINT;
ALTER TABLE user_word_progress ALTER COLUMN due_at TYPE BIGINT;
ALTER TABLE user_word_progress ALTER COLUMN updated_at TYPE BIGINT;
ALTER TABLE review_log ALTER COLUMN reviewed_at TYPE BIGINT;
ALTER TABLE exam_attempt ALTER COLUMN submitted_at TYPE BIGINT;
ALTER TABLE wrong_question ALTER COLUMN updated_at TYPE BIGINT;
UPDATE alembic_version SET version_num='0002' WHERE alembic_version.version_num = '0001';

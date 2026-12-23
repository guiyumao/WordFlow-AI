INSERT INTO user_wrong_question (user_id, question_id, system_id, paper_year, question_type, wrong_count, last_user_answer, ai_diagnosis, is_resolved, updated_at) SELECT 'legacy', question_id, system_id, paper_year, question_type, wrong_count, last_user_answer, ai_diagnosis, is_resolved, updated_at FROM wrong_question;
DROP TABLE wrong_question;
DELETE FROM user_word_progress WHERE id IN ( SELECT id FROM (SELECT id, ROW_NUMBER() OVER ( PARTITION BY user_id, word_id, pack_id ORDER BY updated_at DESC, id DESC) AS rn FROM user_word_progress) ranked WHERE ranked.rn > 1);
CREATE UNIQUE INDEX uq_user_word_progress ON user_word_progress (user_id, word_id, pack_id);
UPDATE alembic_version SET version_num='0004' WHERE alembic_version.version_num = '0003';

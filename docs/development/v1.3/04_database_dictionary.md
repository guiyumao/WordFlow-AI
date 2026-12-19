# 04 数据字典（V1.3 新增/改造）

| 表 | 关键字段 | 约束/说明 |
|---|---|---|
| users | id, username, email, password_hash, status, created_at, updated_at, deleted_at | uq_users_username；密码 scrypt 哈希 |
| user_profiles | user_id(PK/FK), nickname, avatar, english_level, current_goal, target_exam | 1:1 users |
| user_settings | user_id(PK/FK), daily_new_word_goal, daily_review_goal, daily_study_minutes, reminder_enabled, reminder_time, time_zone, preferred_theme, version | 版本号用于冲突检测 |
| user_devices | id, user_id, device_id, device_name, platform, app_version, first_seen_at, last_seen_at, status | unique(user_id, device_id) |
| auth_sessions | id, user_id, device_id, refresh_token_hash, expires_at, revoked_at, last_used_at, created_at | refresh 仅存 sha256；轮换即撤销旧值 |
| login_logs | id, user_id, event, ip_hash, created_at | 不存精确位置 |
| checkin_records | user_id, checkin_date, created_at | PK(user_id, checkin_date) |
| user_word_progress | id, user_id, word_id, pack_id, status, stability, difficulty, next_review_at, version | unique(user_id, word_id, pack_id) |
| review_log | id, user_id, word_id, rating, reviewed_at, device_id, algorithm_version | 追加式复习事件 |
| exam_attempt | id, user_id, paper_id, status, score, started_at, submitted_at, version | 交卷幂等 |
| exam_paper | id, title, owner_user_id, source_type | owner_user_id NULL = 公共卷 |
| user_wrong_question | user_id, question_id, wrong_count, last_wrong_at | PK(user_id, question_id) |
| sync_operations | operation_id(PK), user_id, entity_type, entity_id, op_type, payload, base_version, created_at | 幂等键 |
| sync_changes | seq(BIGSERIAL), user_id, entity_type, entity_id, op_type, payload, created_at | 增量拉取游标 |
| ai_story / ai_conversation / ai_conversation_message | 均含 user_id、model、source_type、created_at | 私有内容按 user 隔离 |
| ai_response_cache | cache_key(含 user 维度), feature, content, created_at | 禁止跨用户复用私有会话 |
| token_usage_log | id, user_id, feature, model, input_tokens, output_tokens, latency_ms, created_at | 成本统计 |

所有私有表带 `user_id` 外键；未列出的历史表沿用原结构。

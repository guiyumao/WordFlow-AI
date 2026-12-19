# 03 PostgreSQL 部署（Windows 便携集群）

## 实际部署
- 版本：PostgreSQL 17.7（EDB binaries，解压至 `C:\Users\wdx\wordflow-infra\pgsql`）。
- 数据目录：`C:\Users\wdx\wordflow-infra\pgdata`；日志 `pgdata\log\postgres.log`。
- 端口：5432，`listen_addresses=localhost`；`pg_hba.conf` 仅 loopback + scram-sha-256。
- 库：wordflow_dev / wordflow_test / wordflow_prod。
- 角色：wordflow_admin（initdb 超级用户）、wordflow_dev_user / wordflow_test_user / wordflow_prod_user、wordflow_backup；已 `REVOKE PUBLIC CONNECT`。
- 口令：随机 28 位，存 `C:\Users\wdx\wordflow-infra\pg.env.ps1`（不提交 Git）。

## 操作要点（实测坑）
- `pg_ctl -w start` 直接前台调用会挂住；用 `Start-Process pg_ctl ... -w start` 拉起。
- 直接管道调用 `psql` 会触发 PowerShell Out of memory；改用 `Start-Process psql -f sql文件 -RedirectStandardOutput`。
- 健康判断：`pg_isready` 返回 accepting connections。

## 备份角色的最小授权（2026-12-12 实测补录）
`pg_dump -Fc` 即便只读也需要 `LOCK TABLE … IN ACCESS SHARE MODE`，光有 CONNECT 不够，会报 `permission denied for table alembic_version`。以 admin 执行一次即可：

```sql
GRANT CONNECT ON DATABASE wordflow_test TO wordflow_backup;
GRANT USAGE ON SCHEMA public TO wordflow_backup;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO wordflow_backup;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO wordflow_backup;
```

校验：`select * from role_table_grants where grantee='wordflow_backup'` 应为 SELECT。此后备份 60,854 B 成功（脚本 `deploy/scripts/backup_db.ps1`，隔离恢复见 13 号文档）。

## 认证失败的第一嫌疑
本机 Docker Desktop（`::`）和 WSL relay（`::1`）也在监听 5432。连库报认证失败时先查 `Get-NetTCPConnection -LocalPort 5432 -State Listen` 的 OwningProcess 是否指向 `C:\Users\wdx\wordflow-infra\pgsql\bin\postgres.exe`，避免连到别的 PG。

## 迁移
```
cd wordflow-backend
.\.venv\Scripts\alembic.exe upgrade head
```
实测 wordflow_test 升级成功，`alembic_version=0004`，20 张表：
ai_conversation, ai_conversation_message, ai_response_cache, ai_story, alembic_version, auth_sessions,
checkin_records, exam_attempt, exam_paper, login_logs, review_log, sync_changes, sync_operations,
token_usage_log, user_devices, user_profiles, user_settings, user_word_progress, user_wrong_question, users。

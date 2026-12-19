# 13 备份与恢复

脚本：`deploy/scripts/backup_db.ps1`（`pg_dump -Fc` + sha256 校验）、`restore_db.ps1`（校验 sha256、拒绝覆盖 wordflow_prod / wordflow_test）。
建议：每日备份、保留 7 天日备份 + 周备份；升级前额外备份；备份文件不入 Git、不放公开目录。

## 本轮实测（2026-12-12）

状态：**PASS**（证据 `evidence/backup_restore.json`）

| 步骤 | 命令 | 结果 |
| --- | --- | --- |
| 备份 | `backup_db.ps1 -Database wordflow_test -OutDir backup` | 生成 `wordflow_test_20261212_124058.dump`，60,854 B，sha256 已写入同名 `.sha256` |
| 恢复 | `restore_db.ps1 -Dump ...dump -TargetDb wordflow_restore_check` | 校验 sha256 通过 → createdb → `pg_restore --no-owner --no-privileges` → 打印 `alembic_version = 0004` |
| 比对 | 源库与恢复库分别统计 | 表 20 = 20，索引 52 = 52，约束 30 = 30，序列 3 = 3，19 张业务表行数逐项相同 |

## 两个真实踩到的坑（已修）

1. **备份角色权限不足**：`wordflow_backup` 只有 CONNECT/USAGE，`pg_dump` 报 `permission denied for table alembic_version`（pg_dump 需要 `LOCK TABLE ... IN ACCESS SHARE MODE`）。
   修复：以管理员执行
   `GRANT CONNECT ON DATABASE wordflow_test TO wordflow_backup; GRANT USAGE ON SCHEMA public TO wordflow_backup; GRANT SELECT ON ALL TABLES/SEQUENCES IN SCHEMA public TO wordflow_backup;`
   生产环境同理，备份账号只给 SELECT，不给写权限。
2. **恢复脚本空值崩溃**：脚本用 `(& psql ... -tAc "SELECT 1 FROM pg_database WHERE datname='$TargetDb'").Trim()` 判断目标库是否存在；目标库不存在时 psql 输出为空（PowerShell 得到 `$null`），`.Trim()` 抛 `You cannot call a method on a null-valued expression`，即脚本在最常见的“新库”场景必然失败。已改为 `((& psql ...) | Out-String).Trim()`，复测通过。

## 未覆盖

- `-KeepDays 7` 的滚动清理属时间相关逻辑，本轮只验证单次 dump/restore 可用性。
- 未对恢复库跑 pytest：`tests/conftest.py` 会 TRUNCATE 全表，指向恢复库会销毁刚恢复的数据，故恢复验证采用只读比对。
- 生产库 `wordflow_prod` 的真实备份恢复 NOT TESTED（无生产数据）。

Android 侧保留 JSON 导出/恢复，导出内容不含任何 Token 与密钥。

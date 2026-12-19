# 15 PostgreSQL 测试报告

- 版本：PostgreSQL 17.7；测试库 wordflow_test（独立账号 wordflow_test_user）。
- 执行：
```
$env:WF_TEST_DATABASE_URL="postgresql+psycopg://wordflow_test_user:<PW>@127.0.0.1:5432/wordflow_test"
$env:RUN_PG_TESTS="1"
.\.venv\Scripts\python.exe -m pytest -q --tb=line tests/test_v13_auth_sync.py tests/test_postgres_concurrency.py
```
- 结果：**15 passed**（认证、同步幂等、跨用户拒绝、并发签到、并发 push、游标拉取）。
- SQLite 全量：30 passed, 5 skipped（PG 专用用例跳过）。
- 已知问题与修复：重复运行残留数据 → conftest 在 PG 模式 `pytest_sessionstart` 先 upgrade 再 TRUNCATE；并发首启迁移竞态 → main.py 模块级锁 + head 判断；并发 push 唯一键冲突 → advisory lock。

## 备份与隔离恢复（2026-12-12 实测补录）

状态 **PASS**。`pg_dump -Fc` 备份 wordflow_test（wordflow_backup 只读账号，60,854 B，sha256 存档），`pg_restore --no-owner --no-privileges` 恢复到隔离库 `wordflow_restore_check`，比对结果：表 20、索引 52、约束 30、序列 3 全部一致，19 张业务表行数逐项相同，`alembic_version=0004`。详见 `13_backup_restore_guide.md` 与 `evidence/backup_restore.json`。

未覆盖：PG 独有类型/大事务压力、连接池耗尽、`-KeepDays` 滚动清理（时间相关）、生产库恢复。

## 2026-12-12 设备侧联调后的复测口径

- SQLite 全量在设备联调改动后重跑：**30 passed, 5 skipped（11.1 秒）**，与之前一致。
- **PG 集成用例本轮故意没有重跑**：`tests/conftest.py` 在 PG 模式会 `pytest_sessionstart` 里 TRUNCATE 全表，而当时 `wordflow_test` 里存着 uia1212a/uia1212b 两个真实账号与设备推送的 5 条 progress / 5 条 review / 10 条 sync_changes——跑一次就会把证据销毁。需要重跑 PG 用例时，先另建空库（如 `wordflow_pgtest`）再把 `WF_TEST_DATABASE_URL` 指过去。
- 设备推送写入服务端这件事已经在真机链路上验证过（`POST /api/v1/reviews/submit 200` → PG 计数 5/5/10），比单测更能说明问题。


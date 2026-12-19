# 05 数据库迁移报告

## 已做
- Alembic 0001–0004 在 PostgreSQL wordflow_test 全量执行成功（head=0004，20 表）。
- SQLite → PostgreSQL 的**历史业务数据搬运**：MISSING（本轮未执行；现有后端 SQLite 仅含旧测试数据，无生产价值数据）。
- 主键/外键/唯一约束已在 PG 侧由 Alembic 建立；自增序列由 PG identity 管理。

## 未做与原因
`wordflow` 现有真实学习数据保存在 Android Room（`wordflow_ai.db`），不在后端 SQLite；PG 侧仅承载账号/同步。
因此本轮迁移范围为「结构迁移 + 账号/同步数据实测」，Android 本地历史数据走「本地数据认领」接口（`/auth/legacy-data`、`/auth/claim-legacy`，已实现并测试）。

## 结论
结构迁移 PASS；数据搬运 N/A（无待迁移服务端数据）；Android 侧认领接口 PASS（API 级），设备级认领流程 NOT TESTED。

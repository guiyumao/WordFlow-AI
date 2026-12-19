# 08 同步协议

- `POST /api/v1/sync/push`：批量上报 `operation_id`（幂等键）、entity、payload、base_version；服务端按用户 upsert 并写 `sync_changes`。
- `POST /api/v1/sync/pull`：按 `seq` 游标增量下发；支持分页与中断续传。
- `GET /api/v1/sync/status`：待同步/失败/冲突计数。
- `POST /api/v1/sync/bootstrap`：新设备首次全量。
- 幂等：重复 operation_id 直接短路（实测重复 push 不重复计数）。
- 同用户并发 push：PostgreSQL 下取 `pg_advisory_xact_lock(hashtext('wordflow-sync-<uid>'))` 事务级串行化（实测并发不再 500）。
- 客户端：WorkManager 唯一任务 + 账号作用域守卫（库名不匹配直接 success 不发请求）。

## 设备侧实际走的路径（2026-12-12 实测，与上表的差异必须写清）
- `worker/SyncWorker` 并不调用 `/sync/push`，而是调用 `POST /api/v1/reviews/submit`，只上报四类脏数据：`user_word_progress`、`review_log`、`exam_attempt`、`user_wrong_question`；守卫是 `store.hasSession()` + `AccountScope.activeDatabaseName` 必须等于当前账号库名。
- 实测链路：设备学 3 张卡 → 「立即同步」→ `POST /api/v1/reviews/submit 200` → PG 中 `user_word_progress`/`review_log` 各 +3、`sync_changes` +6；再学 2 张 → 5/5/10。
- 不在同步队列里的数据：`check_in_record`（A 本地 1 条，服务端 `checkin_records` 无 A 的行——已实测确认）。签到目前只是本地记录，不会因为同步而出现在服务端或另一台设备。
- 设备侧没有 pull 入口：同步中心只有「立即同步」（push）。`/sync/pull`、`/sync/bootstrap` 只在服务端探针与文档层验证，UI 未接。
- 因此 G08 只能到 PARTIAL：**推送方向有真机证据，拉取方向没有**。


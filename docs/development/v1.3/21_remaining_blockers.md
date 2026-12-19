# 21 剩余阻塞

1. ~~本机 C: 盘剩余 0 字节~~ **已解除**（2026-12-12 腾出空间，Free ≈ 24.4 GB；文档、截图、备份均已能落盘）。
2. **无第二台真机**：G22 只能 PARTIAL。单台 emulator-5554 上「A/B 切号隔离」「学习→立即同步→PG 可见」本轮已实测 PASS（`evidence/device_account_sync.json`），但「断网补传」「跨设备增量同步」「同账号两设备并发」仍无证据，不能宣称双机验收。
3. 模拟器环境干扰（非代码缺陷）：`com.aurora.player` 随机抢前台、`com.myapp.myapplication` 被 Shell 反复置为 `suspended=true`（弹「WordFlow AI isn't available right now」）、`uiautomator dump` 偶发 `null root node`、`am start -n` 打不开未导出 Activity。标准复位：`am force-stop com.aurora.player` + `cmd package unsuspend --user 0 com.myapp.myapplication` + `am force-stop com.myapp.myapplication` 后重启。
4. **无 LLM API Key**：AI 功能全部 MOCK ONLY（用户未授权付费调用）。
5. **真实词库/真题资源缺失**：G19 MISSING，仍为工程内示例资源。
6. **Docker CLI 不在 PATH**：`docker ps` 报 not recognized，P13 容器部署无法实测（Docker Desktop backend 进程在跑，占用 `::`/`::1:5432`，与本项目只绑 127.0.0.1 的集群不冲突，但连库时极易误连，认证失败即典型征兆）。
7. 端口：8001 被无关 Anaconda python 占用，后端固定用 8002。
8. `pg_ctl -w start` 在该机器上会挂住前台（实际已启动），用 `pg_isready` 复核后再判活。
9. **同步覆盖不全（设计层，非缺陷）**：`SyncWorker` 只推 progress/review/exam/wrong 四类；`check_in_record` 不进同步队列（A 本地 1 条、服务端 `checkin_records` 无 A 行，已实测）；设备侧也没有 pull 入口。要让签到与拉取也走同步，需要扩 SyncWorker 与同步中心 UI，属 V1.4 范围。

已解除的历史阻塞记录（供追溯）：

- G17 备份恢复：2026-12-12 实测 **PASS**（`evidence/backup_restore.json`）。过程中修了两个真实缺陷——备份角色缺表级 SELECT（已 `GRANT ... SELECT`），`restore_db.ps1` 对 `pg_database` 存在性判断取 `$null` 后 `.Trim()` 崩溃（已改 `Out-String`）。

后续顺序：补第二台真机跑跨设备增量与断网补传 → 扩 SyncWorker 支持签到与 pull → 换真实词库/真题 → 申请 LLM Key 后把 G20 从 MOCK ONLY 转 PASS。

已解除：设备侧切号隔离与推送闭环（2026-12-12 实测 PASS，`evidence/device_account_sync.json`，截图 07–12；同轮修掉 D1 地址持久化、D2 `/sync/status` 401、D4 计数不刷新）。

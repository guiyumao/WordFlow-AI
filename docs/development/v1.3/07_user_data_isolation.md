# 07 用户数据隔离

## 服务端
- 所有私有 API 从 JWT 派生 `user_id`，忽略客户端传参；查询条件强制 `user_id = current`。
- 跨用户写入在 `sync_service` 判定 `owned_by_other_user`，整条拒绝（实测 B 抢 A 记录被拒）。
- 唯一约束：checkin(user_id+date)、progress(user_id+word+pack)、wrong(user_id+question)。

## Android 本地
- 方案 A：一账号一 Room 文件（`wordflow_ai_<sha256前6字节>.db`），登录/切号时 `AppDatabase.switchToAccount` + `rebuildForAccount`，并重启 UI。
- 退出登录：`WorkManager.cancelUniqueWork("wordflow-manual-sync"/"wordflow-periodic-sync")` 后切回访客库。
- 访客数据可在首次登录时「复制」到账号库（`adoptGuestDatabase`），原库保留不删。

## 已验证 / 未验证
- 服务端越权：PASS（匿名 401、跨用户 403/404、旧 refresh 401）。
- 设备级「A 退出→B 登录不串数据」：**PASS（2026-12-12 实测，emulator-5554）**。
  - A（uia1212a）库 `wordflow_ai_8e75db122d61.db`：user_word_progress=3、review_log=3、check_in_record=1，word_id 1/2/4。
  - B（uia1212b）库 `wordflow_ai_e3ab42376558.db`：同上四张表全 0，无 A 的任何 word_id。
  - 界面：B 首页「今日评分 0 次 / 连续学习 0 天」，B 同步中心待同步记录全 0、游标 0。
  - 回登 A：首页恢复「今日评分 3 次 / 今日已签到 / 连续学习 1 天」，同步中心 progress=4（推送后再涨到 5）。
  - 数据库统计方式：`adb exec-out run-as … cat databases/<file>` 二进制导出（WAL 一并导出）+ Python sqlite3 只读统计，脚本与结果见 `evidence/device_account_sync.json`。
- 服务端 A/B 隔离：PASS（A 5 条 progress / 5 条 review / 10 条 sync_changes，B 全 0）。
- 未验证：本项目只登录过 2 个账号，未测「同一账号在两台设备同时在线」的会话并发（G08 仍 PARTIAL）。


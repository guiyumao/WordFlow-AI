# 20 最终验收（局域网阶段）

| 门禁 | 状态 | 依据 |
|---|---|---|
| G01 Android 构建 | PASS | assembleDebug BUILD SUCCESSFUL |
| G02 FastAPI 启动 | PASS | 0.0.0.0:8002，health ready |
| G03 PostgreSQL 部署 | PASS | 17.7，127.0.0.1:5432，20 表 |
| G04 数据无损迁移 | N/A | 服务端无历史业务数据；结构迁移 PASS |
| G05 Room 离线 | PASS | Room 仍为本地权威，未删能力 |
| G06 双账号注册登录 | PASS | API 16/16 探针 + 设备真实注册 uia1212a/uia1212b（POST /auth/register 200、PG 两行 users） |
| G07 数据隔离 | PASS | 服务端跨用户写入被拒、B 计数恒 0；设备 A/B 各自 Room 文件（A 3 条 progress / B 0 条），往返切换 A 数据完好（evidence/device_account_sync.json） |
| G08 跨设备同步 | PARTIAL | 设备→PG 推送 PASS（progress/review_log 5/5、sync_changes 10）；pull 方向只有服务端探针；双真机未测 |
| G09 断网恢复同步 | NOT TESTED | 需真机断网演练 |
| G10 同步幂等 | PASS | 重复 operation_id 不重复计数 |
| G11 FSRS 冲突合并 | PARTIAL | 策略已实现；多设备离线冲突未实测 |
| G12 重复签到 | PASS | 并发签到仅 1 条 |
| G13 重复交卷 | PASS（单测） | 交卷幂等逻辑有测试 |
| G14 切号不泄露 | PASS | 设备实测 A→B→A：B 首页 0 评分/0 天、B 同步中心全 0；回登 A 后 3 次评分与 1 次签到原样回显 |
| G15 PG 不对手机开放 | PASS | 仅 127.0.0.1 监听 |
| G16 APK 无密钥 | PASS | 代码审计 |
| G17 备份恢复 | PASS | 2026-12-12 实测：pg_dump -Fc 备份 + 隔离库 wordflow_restore_check 恢复，表/索引/约束/序列/行数全一致，alembic 0004（evidence/backup_restore.json） |
| G18 三环境隔离 | PASS | 三库三账号三密钥 |
| G19 真实词库/真题 | MISSING | 仍为示例资源 |
| G20 AI 功能保留 | MOCK ONLY | 无 LLM Key |
| G21 主题覆盖 | PARTIAL | 代码路径确认 |
| G22 局域网多设备证据 | PARTIAL | 单模拟器 emulator-5554 + 局域网后端；后端探针 16/16 |
| G23 PG 集成与并发 | PASS | 15 passed |
| G24 无严重安全/数据问题 | PASS（本轮范围） | 见 14 |
| G25 云端配置文档 | PASS（文档） | 未部署 |

结论：**局域网后端 PASS；Android 端「账号体系 + 数据隔离 + 单机增量推送」PASS，跨设备/断网演练仍 PARTIAL/NOT TESTED**。不得宣称公网生产已验收，也不得把一台模拟器说成两台真机。

## 本轮设备侧修复（详见 22）

| 编号 | 缺陷 | 状态 |
|---|---|---|
| D1 | server_url 存 Room 导致切号后回落 10.0.2.2 | PASS（ConnectionPrefs） |
| D2 | /sync/status 走未鉴权 bare client 恒 401 | PASS（改走带拦截器 client） |
| D3 | restore_db.ps1 空值崩溃 | PASS（Out-String） |
| D4 | 手动同步后 UI 计数不刷新 | PASS（3 次轮询，7s 内收敛） |
| D5 | 临时诊断日志 | PASS（已删除） |

# 01 追踪表｜V1.4 六批看板

维护规则：每条记录「需求 / 页面与控件 / 实际类与接口 / 数据表 / 验收场景 / 状态 / 证据 / 下一步」。**状态只用** PASS、PARTIAL、FAIL、MISSING、MOCK ONLY、BLOCKED、NOT TESTED、N/A。重启任务时先读本文件 + 00 基线，从未完成项继续；不覆盖历史行，只追加。

最后更新：2026-12-12（批次 1 完成时）

## 1. 批次看板

| 批次 | 目标 | 状态 | 本轮做了什么 | 下一批入口 |
|---|---|---|---|---|
| 1 基线与保护 | 隔离测试库、备份、数据与页面清单、统一主题组件、改造前截图 | **PARTIAL**（4/5 完成，统一主题组件只到"盘点+规则"） | 建 `wordflow_pgtest`；备份 + SHA256；7 张改造前截图；`00_baseline.md`、`ui/page_map.md`、`ui/design_system.md`、本表；SQLite 30 passed / PG 15 passed 双基线 | 见 §6 |
| 2 账号与首页 | 注册/访客→设目标→开始学习→退出切号；账号作用域、会话恢复、设备管理、访客认领 | 未开始 | — | 账号作用域迁移先做，否则拉取会串号 |
| 3 双向同步 | 离线学习签到→联网→第二设备恢复；首次快照/增量拉取/可靠上传/重试/冲突 | 未开始 | — | 依赖批次 2 的稳定用户标识 |
| 4 词汇与考试 | 导入词书→训练→真题→错题提词→复习→跨设备续答 | 未开始 | — | 14 种题型与导入管线 |
| 5 AI 与个性化 | 错题追问→专项→写作修改→报告→次日计划；AI 从 6 项到 12 项 | 未开始 | — | 无 Key，只能 mock + 失败路径 |
| 6 交付与回归 | 重启、换设备、恢复备份、八主题、全量回归、APK 与证据索引 | 未开始 | — | 112 截图矩阵成本需先评估 |

## 2. 能力追踪（按用户可操作路径组织）

| # | 需求 | 页面与控件 | 实际类 / 接口 | 数据表 | 验收场景 | 状态 | 证据 | 下一步 |
|---|---|---|---|---|---|---|---|---|
| A1 | 注册 / 登录 / 退出 / 切号 | `activity_login`、`activity_register`、同步中心 `btnLogout` | `LoginActivity`/`RegisterActivity`/`SyncCenterActivity`；`/auth/register|login|logout|refresh` | `users`、`auth_sessions`、`user_devices` | 退出→登录 B→回登录 A | **PASS** | `v1.3/evidence/device_account_sync.json` | 补"密码显隐/自动填充/防连点/连接测试错误重试" |
| A2 | 访客体验与认领 | 同步中心 `btnClaimLegacy` | `/auth/claim-legacy`、`/auth/legacy-data` | `sync_operations` | 访客学 3 词→注册→认领→不重复 | PARTIAL（接口侧 pytest 覆盖；设备 UI 未逐项走） | `test-results/pg_isolated_20261212.txt`（15 passed 含认领用例） | 设备实测一次认领并留截图 |
| A3 | 目标设置（首次引导） | 无（当前只有"学习目标与提醒"入口） | `SettingsRepository`、`/settings` | `user_settings`、`user_profiles` | 新账号选四级/考研一→配置词书与每日词量→首页体现 | **MISSING** | — | 批次 2 新建引导页（复用主题令牌） |
| A4 | 会话恢复与冷启动 | `MainActivity` 启动 | `AccountStore`（Keystore）、`/auth/me` | `shared_prefs/wordflow_session.xml` | 杀进程重启仍登录；断网可离线学 | PARTIAL（重启恢复已验，断网冷启动未单独验） | `00_baseline.md` §6 截图 1 | 断网冷启动专项用例 |
| A5 | 设备管理与撤销 | 无页面（仅接口） | `/auth/devices`、`/auth/devices/{id}` | `user_devices` | 撤销后该设备刷新失败 | MISSING | — | 我的→账号与数据 增设备列表页 |
| B1 | 首页进度环大卡 | `fragment_home` 现有计划卡 | `HomeFragment` | `user_settings`、`user_word_progress` | 今日完成率/新词/到期/已学/剩余一处显示 | PARTIAL（有 5/120 进度条，无进度环，口径分散） | 截图 `01_home.png` | 统一统计口径 + 进度环组件（U1） |
| B2 | 七天签到条 | `item_checkin_day` 条 | `HomeFragment`、`CheckInCalendarActivity` | 签到表（本地） | 签到后七天条与月历、连续天数一致 | PARTIAL（本地一致；服务端 `checkin_records` 无 A 的行） | `v1.3/08_sync_protocol.md`、`21_remaining_blockers.md` | 签到进同步（批次 3） |
| B3 | 薄弱项推荐 / 每日短句 | 无 | — | — | 推荐给依据并可直达 | MISSING | — | 批次 5 与诊断联动 |
| C1 | 我的四组分区 | `fragment_profile` | `ProfileFragment` | — | 学习档案/账号与数据/个性化/系统 | PARTIAL（已有档案+同步+服务器地址，未四组化） | 截图 `06_profile.png` | 重排 + 服务器字段迁出独立页 |
| D1 | 首次拉取（bootstrap/pull） | 同步中心无"下载"入口 | `/sync/bootstrap`、`/sync/pull`（后端已有） | `sync_changes` | 新设备拿到一致快照+边界游标 | **MISSING**（客户端无实现） | `v1.3/20_final_acceptance.md`（G08 PARTIAL） | 批次 3 建 Room 合并 + 分页 |
| D2 | 增量上传 | `btnSyncNow` | `SyncWorker`→`/reviews/submit`、`/sync/push` | `sync_changes`、`sync_operations` | 学习 3 词→同步→PG +3/+3、游标前进 | **PASS** | `device_account_sync.json`（5/5/10，游标 29） | 增加"待同步队列"持久化（SyncOutbox） |
| D3 | 失败重试与冲突 | 无 | `SyncWorker` 固定策略 | — | 断网/坏响应后指数退避、冲突可追踪 | MISSING | — | 批次 3 |
| D4 | 同步中心状态语义 | `activity_account_sync` 文本行 | `/sync/status` | — | 区分已上传/已下载/失败/冲突；不得只上传就显示双向完成 | PARTIAL（现文案为"服务端已确认的账号数据可拉取"） | 截图 `07_sync_center.png` | 换 WorkInfo+LiveData，状态细分 |
| E1 | 词汇中心与筛选 | `fragment_vocabulary` | `VocabularyFragment` | 词条/词书表 | 体系/词性/难度/搜索/分页 | PARTIAL（筛选齐全，搜索与分页未设备实测） | 截图 `03_vocab.png` | 批次 4 |
| E2 | 14 种训练题型 | 学习页仅翻卡 + 四档评分 | `WordStudyActivity` | 复习记录 | 逐题型可作答、可判定、可重练 | **MISSING**（现有 1 种） | 截图 `02_study.png` | 批次 4，先做 4 种高频（选义/选词/拼写/听音） |
| E3 | 真题与错题联动 | `fragment_exam`、`activity_exam_session`、`activity_wrong_questions` | `/exams/*` | `exam_paper`、`exam_attempt`、`user_wrong_question` | 作答→判分→错题→生词→复习 | PARTIAL（页面齐全，跨端与错题提词未验） | 截图 `04_exam.png` | 批次 4 |
| F1 | AI 六项入口 | `fragment_ai_learning` + 6 个 Activity | `/ai/*` 12 接口 | `ai_conversation*`、`ai_story`、`ai_response_cache` | 六项各自可进入并给出结果 | **MOCK ONLY**（`LLM_API_KEY` 空，`llm_configured=false`） | `v1.3/20_final_acceptance.md` G21 | 保持失败路径与预览标识，不伪造真调用 |
| F2 | AI 扩到 12 项（私教/翻译/语法/诊断/规划等） | 缺 6 项 | — | — | 12 项逐项有交互 | MISSING | — | 批次 5 |
| G1 | 八主题 | `activity_theme_settings` | `ThemeType` 8 值、`ThemeManager` | `ThemePreferences` | 8 主题 × 14 页面 112 组合 | PARTIAL（8 主题代码齐全，仅"深蓝科技"被截图验收） | `ui/design_system.md` §2 | 批次 6 抽样或全量，先定成本 |
| H1 | 备份 / 恢复 | 我的 → 导出备份 / 从备份恢复 | `LearningBackupRepository`、`deploy/scripts/backup_db.ps1|restore_db.ps1` | — | dump→隔离库恢复→逐项比对 | **PASS** | `v1.3/evidence/backup_restore.json`；本轮新增 dump `49A18CC8…B315` | 恢复策略补"恢复后会话撤销" |
| H2 | 局域网脚本与健康检查 | — | `lan_check.ps1`、`lan_e2e.py`、`/health/live|ready` | — | 16 项探针全过 | **PASS** | `v1.3/evidence/lan_e2e.json`（16/16） | 加"状态/停止"脚本合并入口 |
| H3 | 跨设备（第二设备） | — | — | — | 24 用例中所有"设备二"分支 | **BLOCKED**（仅 emulator-5554） | `21_remaining_blockers.md` | 需用户提供第二设备/模拟器 |

## 3. 24 条端到端用例（改造前基线判定）

| 用例 | 判定 | 依据 / 缺口 |
|---|---|---|
| 01 首装注册选目标进首页 | PARTIAL | 注册可用；"选目标"引导页不存在（A3） |
| 02 退出重登恢复 | **PASS** | A→B→A 实测，本地库与 PG 计数一致 |
| 03 同机切号互不可见 + 服务端跨用户拒绝 | **PASS** | A/B 双库统计（3/3/1 vs 全 0）+ 服务端鉴权用例 |
| 04 设备一学 10 词、设备二按 ID 核对 | BLOCKED | 无第二设备 |
| 05 断网学习签到后自动补传 | NOT TESTED | 断网补传未演练（且签到未进同步） |
| 06 双机同时签到仅一条 | BLOCKED | 无第二设备 |
| 07 同词双机离线评分去重/撤销/重放 | BLOCKED | 无第二设备；FSRS 重放未实现 |
| 08 收藏后另一端删除不复活 | BLOCKED | 无第二设备；删除标记未实现 |
| 09 跨设备接管续考 | BLOCKED | 无第二设备 |
| 10 重复交卷只评分一次 | NOT TESTED | 服务端 attempt 幂等有接口，无断网重放实测 |
| 11 错题提词后跨设备复习 | BLOCKED | 无第二设备 |
| 12 A 有未传任务切 B 不上传、回 A 续传 | PARTIAL | 切号隔离 PASS；"未传队列随账号隔离"未造用例 |
| 13 上传响应丢失后重试无重复 | NOT TESTED | 需人为制造丢包/500 |
| 14 分页中断重启无遗漏 | BLOCKED | 客户端分页拉取未实现（D1 MISSING） |
| 15 API 与 PG 重启后数据持久、队列恢复 | PARTIAL | 服务与 PG 多次重启后数据在；队列恢复未验 |
| 16 改密后旧会话按策略处理 | PARTIAL | `/auth/change-password` 有，撤销策略未设备实测 |
| 17 撤销设备后刷新失败 | NOT TESTED | 无设备管理 UI（A5） |
| 18 不同服务器同名账号完全隔离 | NOT TESTED | 只配过一台服务器 |
| 19 八主题切换保留状态 | PARTIAL | 主题可切；"换主题不重建数据"未逐项验 |
| 20 隔离恢复后逐项比对 | **PASS** | `wordflow_restore_check` 20 表逐项比对（v1.3） |
| 21 正式词书导入、训练、更新保留进度 | MISSING | 无授权词库；导入管线仅"导入"按钮 |
| 22 授权真题导入、作答、评分、错题联动 | MISSING | 现有 6 套为"原创模拟/结构示例"，属工程示例 |
| 23 真实 AI 生成并跨设备恢复 | MOCK ONLY | 无 Key（`llm_configured=false`） |
| 24 同步中切主题/切号/杀进程/断网恢复，旧响应不串号 | BLOCKED | 依赖 D1 拉取实现后才有的并发场景 |

## 4. G01–G30 门禁现状（改造前）

| 门禁 | 判定 | 依据 |
|---|---|---|
| G01 构建 | **PASS** | `BUILD SUCCESSFUL`，APK 54,014,158 B |
| G02 原功能回归 | PARTIAL | 五栏/学习/签到/备份已验；`testDebugUnitTest`、`lintDebug`、`connectedDebugAndroidTest` 本轮未跑 |
| G03 测试库隔离 | **PASS** | `wordflow_pgtest`（20 表/0004）PG 用例 15 passed；`wordflow_test` 跑后仍 23 users/29 changes |
| G04 账号会话 | **PASS** | 注册/登录/刷新/退出 + A/B 隔离实测 |
| G05 资料与设备 | PARTIAL | `/auth/profile`、`/auth/devices` 有；设备列表 UI 与撤销未验 |
| G06 访客认领 | PARTIAL | 接口 pytest 覆盖；设备 UI 未走通一次完整认领 |
| G07 账号与服务器隔离 | **PASS** | 服务端按身份归属 + 双库隔离 + 跨用户读写用例 |
| G08 首次拉取 | **MISSING** | 客户端无 `/sync/bootstrap`、`/sync/pull` 实现 |
| G09 增量双向同步 | PARTIAL | 上传 PASS（+3/+3、游标 29）；下载缺失 |
| G10 离线补传 | NOT TESTED | 未断网演练 |
| G11 幂等 | PARTIAL | 服务端 `sync_operations` 去重有用例；客户端重试幂等未造 |
| G12 签到 | PARTIAL | 本地签到与月历一致；不进同步，服务端无 A 的签到行 |
| G13 FSRS | PARTIAL | 本地调度可用；事件重放/去重/撤销未实现 |
| G14 收藏词单 | PARTIAL | 生词本/收藏夹 UI 在，跨端传播删除未验 |
| G15 续考 | NOT TESTED | 未做中断恢复用例 |
| G16 交卷错题 | PARTIAL | 交卷判分链路在；重复交卷与错题提词未验 |
| G17 计划统计 | PARTIAL | 今日任务/统计页在；口径分散（B1） |
| G18 同步中心 | PARTIAL | 状态可见但语义粗糙，仅上传也要显示双向完成 → 现文案已提示"可拉取" |
| G19 正式词库 | **MISSING** | 无授权词表 |
| G20 真题来源 | MISSING | 仅工程示例/AI 模拟 |
| G21 原六项 AI 真实验证 | **MOCK ONLY** | 无 `LLM_API_KEY` |
| G22 私教与扩展能力联动 | MISSING | 12 项中缺 6 项 |
| G23 八主题 | PARTIAL | 8 主题代码齐；仅 1 主题被截图验收 |
| G24 双真机 | **BLOCKED** | 仅 1 台模拟器在线 |
| G25 备份恢复 | **PASS** | dump + 隔离库恢复 + 逐项比对；本轮新 dump 哈希 `49A18CC8…B315` |
| G26 服务重启 | PARTIAL | uvicorn/PG 多次重启后数据在；"重启后队列恢复"未验 |
| G27 泄露与数据丢失风险 | PARTIAL | APK 内无密钥、临时日志已删（D5）；日志/备份/截图未做系统脱敏审计 |
| G28 局域网脚本 | **PASS** | `lan_check.ps1` + `lan_e2e.py` 16/16 |
| G29 四条学习路径 | PARTIAL | 路径存在；"今日计划→周月报告→诊断→次日计划"闭环未验 |
| G30 报告与遗留项 | PARTIAL | 本表 + `00_baseline.md`；26/27 号文档未写 |

## 5. 受保护资产（每批开跑前回查）

见 `00_baseline.md` §8。核心是：`wordflow_test` 的 23 账号 / 29 条变更、设备三库、`docs/development/v1.3/**`、五栏与六个原有入口、Room v14 结构。

## 6. 下一批（批次 2）的第一条可执行任务

1. **账号作用域迁移**（A4 延伸）：把 Room 库名、令牌、同步游标、后台任务从"用户名哈希"切到"服务端稳定 user_id"；旧文件名保留只读迁移，禁止同名账号自动继承。
2. **首次引导页**（A3）：新建 `activity_onboarding`，6 类目标 + 水平/词书/考试日期/每日分钟/新词量/提醒/主题；全部走 `?attr/wf*` 与 `wf_radius_*`，不动五栏。
3. **我的四组分区**（C1）：把服务器地址等调试字段迁到独立"服务器设置"页。
4. **同步中心状态细分**（D4）：WorkInfo/LiveData 替换固定轮询文案，区分"已上传/已下载/失败/冲突"。
5. 每改一项就回填本表状态与证据；改完必跑 SQLite `30 passed, 5 skipped` + PG `wordflow_pgtest` 15 passed，并重装 APK 冒烟。

## 7. 环境坑（照抄上一轮结论，避免重复踩）

- 播放器 `com.aurora.player` 会随机抢前台，`pm disable-user` 无效（`enabled=0` 仍会被拉起）→ 每次长流程前 `am force-stop`。
- 本应用会被 Shell 反复置 `suspended=true` → `cmd package unsuspend --user 0 com.myapp.myapplication`。
- 模拟器访问 `10.0.2.2:8002` 恒 15s 超时，必须用 `192.168.43.57:8002`。
- `SyncCenterActivity` 未导出，`am start -n` 报 SecurityException，必须从「我的 → 账号与数据同步」进。
- `uiautomator dump` 偶发 `null root node` / `could not get idle state` → `adb kill-server && start-server`。
- psql 直接管道会 OutOfMemory → `Start-Process -RedirectStandardOutput`。


## 8. 2026-12-12 批次 2 与签到同步增量

[开发与验收](02_批次2开发与验收.md) · [截图索引](03_模拟器截图.html) · [38 个文件前后哈希](evidence/batch2-changes.json)

| 工作 | 状态 | 证据与下一步 |
|---|---|---|
| A1–A5 | PARTIAL | AccountSwitchTest 实测 A→B→A，设备列表成功，后端撤销后刷新被拒绝。访客快照支持预览。须补旧身份验证、旧库受控迁移及访客认领整链路。 |
| B1–B3 | PARTIAL | 双首页、真实队列、每日词、签到与进度环、额外练习已运行。待补个性化选词和统一完成率。 |
| C1 | PARTIAL | 四组入口已重排。独立服务器页面、笔记句库与 UI 组件 U2–U6 待做。 |
| D1–D4 | PARTIAL | 签到独立游标、回执队列、首拉、增量、上传与重复下载已联调。尚不能以此认定其他实体双向完成。 |
| 批次 4–6 | PARTIAL | 新词专练、十种静态场景、八主题 216 图。其余沿用原看板未完成项，无新增正式资源与真实模型证据。 |

## 9. 分享方案增量 · 2026-12-12
P2、P3、P7 部分完成，详见 [沉浸首页与词汇筛选验收](05_沉浸首页与词汇筛选验收.md)。场景与额外练习、学习记录筛选、词书目标已进入 Debug 构建。设备验收受磁盘空间阻塞。原批次 2–6 未完成项继续保留。

## 10. 2026-12-13 场景记忆

P4/P6 PARTIAL。场景记忆、搭配入口、换场景整句挖空及短语独立复习已实现。[实现与实测](06_场景背词与短语记忆.md)。下一步验证真实 AI 场景质量与多义词辨析。

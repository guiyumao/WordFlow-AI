# 00 基线（V1.4 改造前快照）

采集时间：2026-12-12 18:36（本机时间，UTC+8）
采集方式：全部为本机真实命令输出，未使用估算值；截图取自 emulator-5554 运行中的 debug 包。

## 1. 这份文档的用途

V1.4 六批开发以本文件为「改造前」唯一基准。任何后续结论若要声称"没有退化"，都必须能回指到这里的数字、截图、备份哈希与测试输出。禁止在后续批次里修改本文件的既有数值；新增事实一律另起章节或另建文档，保持基线不可漂移。

## 2. 执行环境

| 项 | 值 |
|---|---|
| 工程根 | `C:\Users\wdx\AndroidStudioProjects\MyApplication2` |
| 版本控制 | **非 Git 仓库**（无 `.git`）。V1.4 提示词里"核对分支与未提交修改"在本机不适用，改为"文件级备份 + 哈希留证" |
| JDK | Java 18.0.2.1（`java -version`） |
| Gradle | wrapper 9.6.0 |
| 构建脚本 | 仓库根 `build.gradle.kts` / `app/build.gradle.kts`（Kotlin DSL 仅用于构建脚本，**应用源码 0 个 .kt**，全部 Java，符合"禁 Kotlin"约束） |
| SDK | compileSdk = release(37)；minSdk = 26；targetSdk = 37；versionCode = 1；versionName = "1.0.0" |
| 已装 platforms | android-36、android-37.0 |
| 设备 | 仅 1 台在线：`emulator-5554`（sdk_gphone64_x86_64，Android 17 / SDK 37，1080×2400）；5556 已不在线 |
| 后端 | uvicorn `0.0.0.0:8002`，`app_env=lan_test`，`app_version=1.3.0`，数据库 `postgresql` |
| PG | 便携版 17.7，PID 34720 = `C:\Users\wdx\wordflow-infra\pgsql\bin\postgres.exe`，仅绑 `127.0.0.1:5432`；同端口另有 Docker(`::`)、WSL relay(`::1`) 监听，认证失败时先查 OwningProcess |
| 数据目录 | `C:\Users\wdx\wordflow-infra\pgdata`（不是 `pgsql\pgdata`） |
| 局域网地址 | `192.168.43.57:8002`（模拟器访问 `10.0.2.2:8002` 恒 15s 超时，必须用局域网 IP） |

## 3. 工程规模（改造前）

| 维度 | 数量 |
|---|---|
| Java 源文件 | 137 |
| 布局 XML | 35（含 396 个 `android:id`） |
| `strings.xml` 条目 | 188 |
| Room 实体 | 24（`@Database version = 14`） |
| 后端 `app/` 下 py 文件 | 29 |
| HTTP 接口（openapi.json 实测 paths/operations） | 46 / 46 |
| PG 表 | 20 |
| Alembic head | 0004 |
| 主题 | 8 个一级主题（`ThemeType` 枚举）+ 9 个 `Theme.WordFlowAI.*` 样式（含 1 个基类别名） |
| 主题令牌 | 布局内 `?attr/wf*` 引用 362 处、`@color/` 引用 2 处、硬编码十六进制 **0 处** |
| Java 侧硬编码颜色 | 17 处，集中在 `DiagnosisActivity`（待统一）与 `ThemeManager`（主题定义，合理） |

## 4. 数据库现状

### 4.1 业务库 `wordflow_test`（受保护，不改不删）

```
users=23  user_word_progress=11  review_log=6  sync_changes=29  checkin_records=5  alembic_version=0004
```

账号清单（按创建时间）：`accb982b277, hash58ef089f, uf78d5441f5, ubb8b4c5d9d, iso_a, iso_b, sync_a, sync_b, checkin_user, claim_user, plain_user, delete_user, racee97b0b92, pg_checkin, pg_progress, pg_a, pg_b, lan_a_4b4cad35, lan_b_4b4cad35, lan_a_89ef71f0, lan_b_89ef71f0, uia1212a, uia1212b`

设备联调关键账号：

| 账号 | user_id | 账号库文件 | PG 侧 |
|---|---|---|---|
| `uia1212a` | `39708e9d-3639-4449-8bf2-42a4e01780b2` | `wordflow_ai_8e75db122d61.db` | progress 5 / review 5 / checkins 0 |
| `uia1212b` | `af78bec2-ee5b-4820-a0ca-d941313f0bf9` | `wordflow_ai_e3ab42376558.db` | 全 0 |

### 4.2 隔离测试库 `wordflow_pgtest`（V1.4 新建，专用跑 PG 用例）

```
CREATE DATABASE wordflow_pgtest OWNER wordflow_test_user
alembic upgrade head -> 0004
public 表数 = 20
```

建它的原因（也解释了旧做法为什么必须停用）：`tests/conftest.py` 在 PG 模式下 `pytest_sessionstart` 会 TRUNCATE 全表。此前 PG 用例与设备证据共用 `wordflow_test`，跑一次测试就把两账号与 29 条 `sync_changes` 清空。现在 PG 用例一律指向 `wordflow_pgtest`，`wordflow_test` 永不被测试触碰。

### 4.3 改造前备份

| 项 | 值 |
|---|---|
| 文件 | `wordflow-backend\backup\wordflow_test_20261212_183636.dump`（64,261 B） |
| 副本 | `docs\development\v1.4\evidence\db\wordflow_test_20261212_183636.dump` + `.sha256` |
| SHA256 | `49A18CC8417DB31ADB8533E0813D5FF968537B365B24506E5930C1E79B9CB315` |
| 生成方式 | `deploy\scripts\backup_db.ps1`，`PGPASSWORD=$env:WF_BACKUP_PW`，pg_dump `-Fc` |
| 保留策略 | 脚本保留最近 7 份；本次仅新增，未触发删除 |
| 恢复验证 | 本轮**未重放恢复**（避免与既有 `wordflow_restore_check` 混淆）；恢复链路的上一次实证见 `docs/development/v1.3/evidence/backup_restore.json` |

## 5. 基线验证结果（改造前，全部通过）

| 检查 | 命令 | 结果 | 日志 |
|---|---|---|---|
| Android 构建 | `gradlew.bat assembleDebug` | `BUILD SUCCESSFUL in 15s`，38 tasks up-to-date | 见 `logs/`（本轮未落文件，命令输出已核对） |
| APK | `app\build\outputs\apk\debug\app-debug.apk` | 54,014,158 B，2026-12-12 13:31:53（含 V1.3 的 D1–D5 修复） | — |
| 装机 | `adb install -r app-debug.apk` | `Success`；`MainActivity` 正常聚焦 | — |
| 后端 SQLite 全量 | `pytest -q --tb=line` | **30 passed, 5 skipped**（12.31s） | `test-results/sqlite_full_20261212.txt` |
| 后端 PG 隔离库 | `WF_TEST_DATABASE_URL=…/wordflow_pgtest` + `RUN_PG_TESTS=1` | **15 passed**（5.33s） | `test-results/pg_isolated_20261212.txt` |
| 证据未被污染 | 同一次 PG 跑完后查 `wordflow_test` | `23 users / 29 sync_changes`，与跑前一致 | 见本节第 3 行命令输出 |

## 6. 改造前截图（7 张）

目录：`docs/development/v1.4/evidence/screenshots/baseline/`

| 文件 | 页面 | 状态要点 |
|---|---|---|
| `01_home.png` | 首页 | 已登录 `uia1212a`，「今日评分 5 次」「今日已签到·连续学习 1 天」，计划 `KAOYAN_1`，进度 5/120 |
| `02_study.png` | 学习页 | 卡片 `ambiguous`，`KAOYAN_1·学习中`，1/1，底部「显示释义」 |
| `03_vocab.png` | 词汇 | 「多体系英语词汇库」，生词本 0，体系/词性/难度三级筛选，`address / compromise / exploit / feasible / subtle / ambiguous` |
| `04_exam.png` | 真题 | 「英语真题训练系统」，错题本 0，6 套卷（CET4/CET6/考研一/考研二 × 原创模拟 + 2 套结构示例） |
| `05_ai.png` | AI 学习 | 6 个入口：语境故事、情景对话、口语练习、拍照识词(OCR)、写作纠错、分级阅读理解 |
| `06_profile.png` | 我的 | 学习档案（签到 1 天）、学习日历/成就/目标提醒(每日 20:00)/主题(深蓝科技)/数据中心、云同步与数据备份（已登录 uia1212a） |
| `07_sync_center.png` | 账号与数据同步 | `服务正常·ready·postgresql·v1.3.0`，`192.168.43.57:8002`，设备 `android-8c58cc95…`，待同步 `progress=5, review_logs=5`，游标 `29.0` |

未采集：登录页。要拍必须先在同步中心退出 `uia1212a`，退到访客态再进登录页；本轮实测退出确认框刚弹出就被系统演示播放器 `com.aurora.player` 抢走前台（该现象见 V1.3 `22_android_crash_fix.md`），强行继续会把设备留在访客态、需要重输口令恢复。登录页基线改在**批次 2 账号链路**里采集，届时本来就要走 退出→登录→注册 全流程，不额外承担风险。

## 7. 与 V1.4 提示词冲突 / 受限的项（如实标注，不假装满足）

| 提示词要求 | 本机现状 | 处理口径 |
|---|---|---|
| 核对 Git 分支与未提交改动 | 非 Git 仓库 | 以文件备份 + SHA256 + 逐屏截图替代；文档中不出现伪造的 commit/branch |
| 两台真机验证跨设备同步 | 仅 emulator-5554 | 第二条设备链路一律 `BLOCKED`，不做"同一台模拟器冒充两台"的结论 |
| 正式词库 / 真题资源 | 无授权素材；现有 6 套为"原创模拟 / 结构示例" | 导入类功能只能验导入管线与格式解析，素材类结论标 `MOCK ONLY` |
| 真实 AI 调用 | `LLM_API_KEY` 为空，`llm_configured=false` | 12 项 AI 能力只验失败路径与本地降级，标 `MOCK ONLY`；不产生费用 |
| Docker 部署链 | `docker` 不在 PATH | 涉及容器的门禁标 `N/A` 或 `BLOCKED`，以 `uvicorn + 便携 PG` 为本机唯一入口 |
| 112 组「八主题×14 页面」截图 | 单设备、截图链路会被演示播放器与 Shell suspend 打断 | 先按批次 1 交付 7 张基线；主题×页面矩阵在批次 6 前单独评估成本，可能降级为抽样并写明抽样规则 |

## 8. 不可破坏清单（后续每批都要回查）

1. 五栏导航与全部原有入口：专注学习、离线学习、学习历史、提醒、备份/恢复。
2. Room 离线能力：断网仍可学习、签到、看历史；`@Database version = 14` 的既有表不得破坏性迁移。
3. `wordflow_test` 内的 23 个账号与 29 条 `sync_changes`（设备联调证据的活样本）。
4. 设备侧三个库：`wordflow_ai.db`（访客）、`wordflow_ai_8e75db122d61.db`（A）、`wordflow_ai_e3ab42376558.db`（B）。
5. 既有证据与验收记录：`docs/development/v1.3/**` 只增不改。
6. 不允许新增会员/广告/支付/商城/付费权益入口。

## 9. 基线结论

改造前工程处于 **可构建、可装机、可跑通学习→同步→切号** 的稳定状态：Android 基线构建通过、SQLite 回归 30/30 通过、PG 用例 15/15 在新隔离库通过、业务库证据零污染、首屏链路 7 张截图留证。V1.4 的所有新增能力都必须在这个状态上做增量，不许以"重写"替代"增量"。

下一步：`01_development_tracker.md`（批次看板与 G01–G30 现状），以及 `ui/theme_component_inventory.md`（主题组件盘点，批次 1 的统一主题组件依据）。

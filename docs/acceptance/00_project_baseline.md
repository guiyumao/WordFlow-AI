# WordFlow AI V1.0 全局验收：P0 工程基线

- 扫描时间：2026-12-08 01:46（UTC+8）
- 项目目录：`C:\Users\wdx\AndroidStudioProjects\MyApplication2`
- 范围：产品需求盘点、Android/FastAPI 实现位置映射、后续验收计划；本阶段不修改业务源码，不重新执行业务测试。
- 结论口径：`PASS` 仅可用于本轮可复现实测通过；代码存在但本轮未执行均为 `NOT TESTED`，实现不完整为 `PARTIAL`，未发现实现为 `MISSING`，模板/预览结果为 `MOCK ONLY`，外部条件不足为 `BLOCKED`。

## 1. 版本与控制基线

| 项目 | 实测/读取结果 | 限制 |
|---|---|---|
| 版本控制 | 项目根目录执行 Git 检查返回 `not a git repository` | 无分支、提交、tag、diff 或脏工作区状态可核验；不得编造版本哈希 |
| Android 应用 | `versionCode=1`，`versionName=1.0.0`，applicationId 对应已安装 debug 包 | 当前设备安装包为 debuggable；不是发布包验收结论 |
| 构建脚本 | `app/build.gradle.kts`、`gradle/libs.versions.toml` | Release 开启 optimization；混淆后行为仍须实测 |
| 后端数据库文件 | `wordflow-backend/wordflow_backend.db`，只读检查到 10 张表 | 未发现 `alembic_version` 表，不能宣称当前数据库处于 Alembic head；启动迁移及升级测试为 `NOT TESTED` |
| Android Room | `AppDatabase.version=11`，`exportSchema=true` | 声明版本不等于当前每台设备物理数据库均已完成升级 |

## 2. 实测工具与运行环境

| 类别 | 结果 |
|---|---|
| 操作系统 | Windows 11 |
| Gradle | 9.6.0；`gradlew.bat --version` 成功 |
| Android Gradle Plugin | 9.5.3 |
| Java | Gradle Launcher JVM Microsoft 17.0.15；系统 `java` 为 18.0.2.1；Gradle daemon toolchain 配置为 Java 25 |
| Android SDK | `C:\Users\wdx\AppData\Local\Android\Sdk`；已安装 platforms：android-36、android-37.0 |
| Android 构建参数 | compileSdk 37、targetSdk 37、minSdk 26、Java source/target 17 |
| Build Tools | 35.0.0、36.0.0 |
| ADB | 37.0.1，通过 SDK 绝对路径调用 |
| 当前设备 | `emulator-5554`，AVD `Medium_Phone`，Android 17 / API 37 |
| 当前安装应用 | versionName 1.0.0、versionCode 1、targetSdk 37、debuggable |
| Python | 后端 `.venv` 为 Python 3.13.14 |
| 后端关键依赖 | FastAPI 0.165.2、Uvicorn 0.56.0、SQLAlchemy 2.1.10、Alembic 1.20.1、Pydantic 2.14.4、pydantic-settings 2.16.4、HTTPX 0.29.0、pytest 9.2.0、PyYAML 6.0.4 |

注意：历史仪器化证据使用 API 36，而当前设备为 API 37；不得把旧设备结果直接扩大为当前设备全量复验。

## 3. 网络与 AI 配置安全布尔值

以下为 2026-12-08 本次只读环境检查结果，不记录任何密钥或令牌值：

| 配置项 | 是否由 `.env` 或环境变量显式配置 |
|---|---|
| 后端 `.env` 文件存在 | 否 |
| `CLIENT_TOKEN_configured` | 否 |
| `LLM_API_KEY_configured` | 否 |
| `LLM_BASE_URL_configured` | 否（代码存在默认地址） |
| `LLM_MODEL_configured` | 否（代码存在默认模型名） |

- 未配置 LLM 时，`get_llm_provider()` 返回空，后端走 preview/fallback；真实 LLM 验收当前为 `BLOCKED`，预览内容不得写成真实 AI 通过。
- 本轮真实 LLM 上游调用数为 **0**，预算消耗为 **0/30**。
- 后续真实调用必须先获得模型、费用和预算授权；不得擅自付费。
- Android 默认服务器地址用于模拟器本机联调，Manifest 允许 cleartext；生产安全门禁不能用开发默认值代替。

## 4. 实际静态扫描规模

统计排除后端 `.venv`、构建产物和缓存；行数为物理行，表示扫描清单规模，不代表逐行人工审阅或覆盖率。

| 范围 | 文件数 | 行数 |
|---|---:|---:|
| Android main Java | 100 | 12,900 |
| Android res XML | 67 | 6,122 |
| AndroidManifest | 1 | 85 |
| Room schema JSON | 10 | 11,399 |
| Android 本地单测 Java | 4 | 248 |
| Android 仪器化测试 Java | 7 | 883 |
| FastAPI app Python | 23 | 1,709 |
| FastAPI tests Python | 5 | 388 |
| Alembic Python | 4 | 246 |
| FastAPI prompt YAML | 7 | 73 |
| **合计** | **228** | **34,053** |

补充盘点：

- res XML 分类：layout 27、drawable 25、values 6、values-night 1、xml 3、menu 1、navigation 1、mipmap-anydpi-v26 2、color 1。
- `app/src/main/assets` 无文件；未发现 `res/raw` 词库/真题资源。
- Room：20 个 Entity、14 个 DAO，迁移 `MIGRATION_1_2` 至 `MIGRATION_10_11`；schema 快照为 1–7、9、10、11，缺 `8.json`。
- Manifest：14 个 Activity（1 个 MainActivity + 13 个二级 Activity）、5 个权限；仅 MainActivity exported。
- Android Retrofit：14 个 API 方法；FastAPI：24 个路由；两端并非一一对应。
- 测试源码：18 个本地单测方法、18 个仪器化 `@Test` 方法；后端 12 个测试函数，参数化后历史记录为 15 个用例。

## 5. Android 模块与入口盘点

### 5.1 导航和页面

- `MainActivity` + `NavHostFragment` + `BottomNavigationView`，`nav_graph.xml` 与 `bottom_nav_menu.xml` 对齐：首页、词库、考试、AI、我的五栏。
- 五个主页面：`HomeFragment`、`VocabularyFragment`、`ExamFragment`、`AILearningFragment`、`ProfileFragment`。
- 13 个二级 Activity：
  - 词汇：`WordDetailActivity`、`WordStudyActivity`；
  - 考试：`ExamSessionActivity`、`ExamExplanationActivity`、`WrongQuestionActivity`；
  - 统计/签到/设置：`StatisticsActivity`、`CheckInCalendarActivity`、`ThemeSettingsActivity`；
  - AI：`AIStoryActivity`、`AIDialogueActivity`、`AISpeakingActivity`、`OcrActivity`、`AIWritingActivity`、`AIReadingActivity`。
- 静态入口扫描均可找到 Activity 启动或导航路径；未据此宣称所有设备、所有按钮可达。动态可达性、返回栈和进程恢复仍为 `NOT TESTED`。

### 5.2 数据与业务层

| 模块 | 主要位置 | 静态结论 |
|---|---|---|
| Room | `data/local/db/AppDatabase.java`、`entity/`、`dao/`、`app/schemas/` | 20 表、迁移链存在；全版本升级和设备物理版本未实测 |
| 词汇 | `VocabularySeedData`、`VocabularyFragment`、`WordDetailActivity`、`VocabularyImport` | 搜索、筛选、详情、生词、收藏、自定义分类、CSV/JSON 导入存在；完整词库和独立导出不足 |
| FSRS | `core/fsrs/FsrsScheduler.java`、`ReviewRepository`、`WordStudyActivity` | w0–w16、四评分、状态迁移、ReviewLog 和撤销代码存在；参考向量/边界/时钟未复验 |
| 考试 | `ExamSeedData`、`ExamRepository`、`ExamFragment`、`ExamSessionActivity` | 整卷/随机/专项/模拟/恢复/评分/错题/解析代码存在；内置仅示例练习，不是完整官方真题库 |
| AI | `AIRepository`、六个 AI Activity、`data/remote/api/WordFlowApiService` | 六模块客户端存在；未配置模型时只能预览，OCR 本身使用真实 ML Kit |
| 首页与签到 | `HomeFragment`、`ReviewRepository`、`CheckInRepository`、`CheckInCalendarActivity` | 本地统计、计划、签到、月历、13 项成就定义存在；口径与边界需实测 |
| 主题 | `core/theme/`、`ThemeSettingsActivity`、`res/values/themes.xml` | 8 套主题 + 跟随系统、字体缩放/行距/减少动态等偏好存在；全页面矩阵未执行 |
| 同步 | `worker/SyncWorker`、`ProfileViewModel` | 本地到后端增量上传；未发现完整服务端下发，双向同步为 `PARTIAL` |
| 备份 | `LearningBackupRepository` | JSON 覆盖 20 张学习表，64 MB 上限；不含新主题/提醒 SharedPreferences，连接令牌另有排除逻辑 |
| 提醒 | `CheckInReminder`、`CheckInReminderWorker` | WorkManager 一次性任务自续期，非精确闹钟；权限、后台限制和时区须实测 |

### 5.3 主题与系统备份风险

- 新路径为 `ThemeManager` / `ThemePreferences`（`wordflow_appearance` SharedPreferences）。旧 `SettingsRepository.KEY_THEME_MODE` 与 `ProfileViewModel.setThemeMode()` 仍保留，但静态调用扫描仅见其定义，未看到当前 UI 调用；属于待清理/确认的重复实现，不能断言运行时一定冲突。
- Android `allowBackup=true`，`backup_rules.xml` 与 `data_extraction_rules.xml` 基本为模板，未明确排除敏感设置。`client_token` 以 Room 用户设置保存；自定义学习 JSON 备份排除它，不代表 Android 系统自动云备份也排除它。须纳入安全测试与发布门禁。
- 本轮最终搜索未复现旧疑虑 `getColor(R.attr...)`；当前相关页面使用 `ThemeManager.color(...)`。仍须设备验证，不把静态修正视为运行时 `PASS`。

## 6. FastAPI 盘点

### 6.1 路由分布

| 文件 | 路由数 | 范围 |
|---|---:|---|
| `api/v1/health.py` | 2 | health、settings |
| `api/v1/ai_story.py` | 3 | 故事生成、按 ID 获取、语境分析 |
| `api/v1/ai_extended.py` | 7 | 对话开始/消息/历史、口语、写作、阅读、OCR |
| `api/v1/exams.py` | 9 | 体系、试卷列表/详情、导入、独立 attempt 创建/答案/提交、错题列表/复习 |
| `api/v1/ai_exam.py` | 1 | 题目 AI 解析 |
| `api/v1/stats_sync.py` | 2 | 增量上传、dashboard |
| **总计** | **24** | 全部由 `api/v1/router.py` 聚合 |

Android 未直接调用的主要后端能力：`/settings`、故事按 ID 获取、考试体系/试卷查询、独立 attempt 创建/保存/提交、后端错题列表/复习。这些应标为“后端存在、无当前 Android 直接客户端路径”，不能误报为端到端功能通过。

### 6.2 AI 提供方与提示词

- `services/ai/provider.py` 使用 OpenAI-compatible `/chat/completions`；无效 JSON 最多修正重试一次，因此一个业务请求可能产生多次上游调用，预算必须按上游调用计数。
- `prompts/` 共 7 份：story、context_analyze、dialogue、speaking_eval、writing_correct、reading_gen、exam_explain。
- Story、Dialogue、Reading、OCR、Writing、Exam Explain 等均有 preview/fallback；无 provider 时最多为 `MOCK ONLY`。
- OCR 的本地 ML Kit Latin Text Recognition 是真实设备能力，和后续 AI 语境分析必须分开验收。
- 口语使用 Android ASR 转写 + 文本反馈；后端未接入音素级发音评估，不得宣称完整发音评分。

## 7. 既有证据与本轮限制

| 证据 | 可引用内容 | 不可扩大解释 |
|---|---|---|
| `docs/wordflow-checkin-theme-delivery.md`（截至本次 P0 所读版本） | 记录当时 assembleDebug/assembleRelease 成功、Java 单测 18/18、仪器化 18/18、26 张设备截图；仪器化环境 API 36 | 不是 2026-12-08 当前源码/API 37 的重新执行；不覆盖 FastAPI、六 AI 模块全联调；文档还记录提醒非精确、部分浅色对比度不足、统计空态和横屏答题拥挤等限制 |
| `.workbuddy/memory/2026-12-07.md` | 历史 FastAPI pytest 15/15 与部分联调记录 | 必须经 QA 本轮复验后才能写当前 `PASS`；不能覆盖真实 LLM、所有路由或当前数据库迁移状态 |
| 本轮环境命令与只读源码/配置扫描 | 工具版本、设备元数据、文件/路由/表/入口/配置布尔值 | 本轮未运行构建、Java/pytest、仪器化、AI 真实调用或性能测试；相关功能均为 `NOT TESTED` 或更保守状态 |

## 8. P0 主要风险清单

1. **完整词库数据不足**：6 个词书包声明仅播种 10 个唯一单词，无 assets/raw 完整词库，CET4/CET6/考研/日常/学术“完整词库”不能通过。
2. **真题数据不足**：仅 2 套 `AI_PRACTICE` 结构示例练习、共 3 题；来源标注诚实，但不满足完整官方真题库。
3. **真实 AI 被配置阻塞**：无 LLM key 时均只能预览；不得把模板结果当真实模型能力。
4. **同步范围有限**：仅上传且周期调度依赖成功保存服务器连接，不是自动启动的完整双向同步。
5. **备份范围不一致**：学习表 JSON 与完整应用状态备份不是同一需求；系统云备份敏感信息排除规则不足。
6. **后端路由无客户端**：24 个后端路由与 14 个 Android API 方法未完全对齐，独立考试/错题后端流程需 API 级验收。
7. **迁移证据缺口**：Android schema 缺 8.json；后端 DB 无 Alembic 版本表；所有升级路径需隔离复验。
8. **安全开发配置未达发布门禁**：cleartext、全开放 CORS、可选客户端认证、明文 Room 令牌与自动备份排除规则需处理。
9. **全页面主题/可访问性未实测**：8 主题 × 18 个主/二级页面、横竖屏、字体缩放、减少动态、对比度需要矩阵证据。
10. **无 Git 基线**：缺陷修复前后只能通过文件清单、哈希、构建产物和证据包建立可追踪性。

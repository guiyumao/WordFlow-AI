# VNext.2 执行矩阵

> 本文件是本轮唯一的"进度事实表"。**开发状态**与**验收状态**分列，两者不允许互相代替。
> 一份代码写完了但没有在设备上跑过，它的验收状态就是 NOT_TESTED，而不是"完成"。

- 生成日期：2026-12-09
- 数据库版本：13 → **14**
- 分支状态：工作区不是 Git 仓库，不存在提交记录；本轮以文件清单 + 编译/测试输出作为可核验凭据（见 §6）
- 机器可用条件：JDK + Gradle 离线缓存可用；Android 模拟器 `Medium_Phone`（API 37）已启动并通过 `sys.boot_completed=1`；**无外网**；**无任何大模型凭证**

---

## 0. 状态图例

开发状态：

| 值 | 含义 |
| --- | --- |
| IMPLEMENTED | 代码完成，且本轮通过编译；有则可运行的验证 |
| PARTIAL | 主要路径可用，但存在明确缺口（缺口写在该行） |
| NOT_IMPLEMENTED | 未开始 |

验收状态：

| 值 | 含义 |
| --- | --- |
| PASS | 本轮实际执行并通过（给出执行方式） |
| FAIL | 实际执行且失败（给出失败原因） |
| MOCK_ONLY | 只有本地假数据/桩，未接触真实外部服务 |
| BLOCKED | 被外部条件阻断（网络、凭证、授权、真机麦克风等） |
| NOT_TESTED | 未执行任何验证 |

---

## 1. 总览

| 编号 | 任务 | 开发状态 | 验收状态 | 说明 |
| --- | --- | --- | --- | --- |
| P0 | 执行矩阵与门禁分层 | IMPLEMENTED | PASS | 本文件 + §2 |
| P1 | 词库来源管理与导入流水线 | PARTIAL | PASS | 导入器/预览/来源字段/清单已完成；5000 词规模 BLOCKED（无授权词表） |
| P2 | 试卷来源枚举与原创练习 | IMPLEMENTED | PASS | 4 套原创卷（各 12 题）+ 标准 JSON 导入 + 来源硬化 + 试卷页导入入口已完成；示例文件由测试真实解析 |
| P3 | 录音、ASR、跟读、AI 对话 | PARTIAL | MOCK_ONLY | 录音状态机/ASR 网关/跟读页完成且在模拟器可跑；AI 对话轮次已本地落库并计入正式学习事件；**真机麦克风与真实识别未验收**（无设备麦克风与模型凭证） |
| P4 | 动态学习任务引擎 | IMPLEMENTED | PASS | 目标版本化、确定性生成、动态调整、任务回写、历史保留；AI 专项任务已接入计划 |
| P5 | 统一学习事件与本地诊断 | IMPLEMENTED | PASS | 事件表 + 阈值集中 + 样本量护栏；18 项 JVM 测试 |
| P6 | AI 配置/能力分层与数据回流 | PARTIAL | BLOCKED | 预览/正式已分离（`isPreview` → 非正式事件、不推进任务）；AI 练习回流任务与诊断；真实模型调用无凭证 |
| P7 | FSRS 保持与上游校验 | PARTIAL | BLOCKED | 本地实现与差分测试保留；上游向量下载无网络 |
| P8 | 跨设备备份与迁移矩阵 | IMPLEMENTED | PASS | 迁移矩阵 v1→v14 全部通过；备份合并/冲突检测/预览、v14 新表纳入备份、同词进度 id 归并已完成并在模拟器验证 |
| P9 | 主题与学习工作台 | PARTIAL | PARTIAL | 新页面已接入主题属性，深色主题实机截图通过；浅色与其余主题未验证 |
| P10 | 12 条端到端闭环 | PARTIAL | PARTIAL | 见 §4.3，其中 #1 #3 #8 #10 #11 已实机或测试验证 |

---

## 2. 为什么这些模块不再"因为外部条件不足"而停工

本轮最重要的一条要求是区分**开发阻断**与**验收阻断**。下表是具体落实：

| 外部条件 | 以前的做法 | 本轮做法 | 结果 |
| --- | --- | --- | --- |
| 无网络（无法下载词表/真题） | 整个资源模块停工 | 先把**导入器、来源字段、预览报告、来源清单**做完，只在"真实 5000 词数据"上标 BLOCKED | 工具链 PASS，数据规模 BLOCKED |
| 无大模型凭证 | AI 页面全停 | 先做 **provider 抽象、结构化校验、AI 结果回写任务**；只在"真实模型调用"上标 BLOCKED | 结构 PASS，调用 BLOCKED |
| 无真机麦克风 | 录音模块全停 | 先做 **录音状态机、ASR 网关、权限与音频生命周期、跟读页**；只在"真人语音验收"上标 BLOCKED | 代码 PASS，语音质量 BLOCKED |
| 无外网校验 FSRS 上游 | 算法不动 | 保留本地 FSRS-4.5 与差分测试；上游向量校验标 BLOCKED | 本地 PASS，上游 BLOCKED |

---

## 3. 本轮实际交付（按模块）

### 3.1 数据库 v14（新增，纯增量）

| 对象 | 作用 | 关键约束 |
| --- | --- | --- |
| `learning_goal_revision` | 每次改目标追加一条，旧版本被 `effective_until` 关闭 | `revision_no` 唯一；不删除历史 |
| `daily_study_plan` | 每日计划，含生成时间、可用时长、调整原因、版本号、到期积压 | `plan_date` 唯一 |
| `study_task` | 计划下的任务，含类型/来源/理由/优先级/目标量/完成量/状态 | 计划删除时只删 PENDING |
| `study_event` | 统一学习事件，诊断的唯一数据源 | `idempotency_key` 唯一 + IGNORE，重复提交不重复计数 |
| `word` 新增 7 列 | `source/source_url/license/data_version/imported_at/verification_status/external_id` | 历史行回填 `LEGACY_UNVERIFIED` |
| `vocabulary_pack` 新增 8 列 | 同上 + `pack_origin` | 历史行回填 `BUILTIN` |

迁移 `MIGRATION_13_14` 不重写任何既有业务数据；`learning_plan` 单行表原样保留（复习队列上限仍读它），只在用户下次改目标时镜像进新表。

### 3.2 任务引擎（P4）

- 输入：`PlanInput` 全部是**可测量**的量（到期积压、今日已复习、可用新词、薄弱词数、错题数、试卷数、近 7 天口语次数、AI 是否配置、今日已学分钟）。
- 生成：`PlanGenerator` 七段确定性流程——到期复习优先 → 新词 → 薄弱词 → 考试专项（≤30 天模考、≤60 天阅读）→ 错题 → 口语提醒（沉默 7 天后）→ 写作（仅当 AI 已配置）。**不含大模型调用**，同样输入得到逐字节相同输出。
- 预算：超出可用时长时按 `priority` 裁剪，并把"为什么砍掉"写进 `adjustReason`；积压过高时新词目标减半并显式说明。
- 回写：`ReviewRepository.saveReview` 在同一事务内推进 `NEW_WORDS`/`DUE_REVIEW`；撤销评分会 `void` 事件并把计数退回。
- 错题回写：把错题标记为"已解决"会推进 `WRONG_QUESTIONS` 任务并写 `WRONG_RETRY` 事件（幂等键 `wrong:<questionId>`，反复切换不重复计数）。

### 3.3 学习诊断（P5）

`DiagnosisEngine` 全部为本地规则，阈值集中在 `Thresholds`：

| 规则 | 阈值 | 不满足时 |
| --- | --- | --- |
| 样本总量 | < 20 条正式事件 | 只输出"学习样本不足，暂无法形成可靠诊断" |
| 遗忘率 | ≥ 25% 且已学 ≥ 20 词 | 不出结论 |
| 复习积压 | > 每日目标的 2 倍 | 不出结论 |
| 计划完成率 | < 40% 且计划 ≥ 3 天 | 不出结论 |
| 错题堆积 | ≥ 5 道 | 不出结论 |
| 口语中断 | 近 7 天 0 次 | — |
| 口语偏少 | 近 7 天 1–4 次 | 只提示"样本偏少"，不评价流利度 |

### 3.4 口语与录音（P3）

- `RecordingController`：`IDLE → PREPARING → RECORDING → PROCESSING → COMPLETED`，另有 `CANCELLED`/`ERROR`；真实 `getMaxAmplitude()` 轮询（100 ms）、60 秒上限、取消/释放时删除文件、支持回放与停止。
- `SpeechRecognizerGateway`：可用性检查、`Locale.US`、partial/final 结果、错误码翻译、`stop/cancel/release`。
- `ShadowingActivity`：单词跟读与句子跟读两条路径，**识别器与录音机互斥**（任一启动会取消另一个），标准/慢速 TTS，文本比对结果附带"这不是发音评分"的免责说明，权限被永久拒绝时引导到设置，`onPause` 取消麦克风、`onDestroy` 释放。
- `TextMatch`：归一化 + 后缀 LCS 对齐，输出覆盖率/漏读/多读；空目标不判 0 分。

### 3.5 资源来源（P1/P2）

| 交付物 | 路径 |
| --- | --- |
| 词库来源清单 | `resources/vocabulary/manifest.json` |
| 试卷来源清单 | `resources/exams/manifest.json` |
| 导入格式说明书 | `resources/exams/import_schema.md` |
| 可实际导入的示例卷 | `resources/exams/examples/user-cet4-sample.json`（被 `ExamPaperImportTest` 真实解析） |
| 词库导入器 | `data/repository/VocabularyImport.java`（JSON/CSV/TSV/TXT，逐行收集拒收原因） |
| 导入预览 | `VocabularyRepository.ImportPreview` + `VocabularyFragment` 预览对话框 |
| 试卷导入器 | `core/exam/ExamPaperImport.java` + `ExamRepository.importPapers` |

**安全硬化（本轮发现的真实漏洞）**：`ExamRepository.validatePaper` 过去会让文件里声明的 `OFFICIAL_PAST_PAPER` 原样通过，等于任何文本文件都能给自己发一张"已验证答案"的通行证。现在文件导入只允许
`USER_IMPORTED / OPEN_LICENSED / ORIGINAL_MOCK`，后端文档解析结果标 `AI_GENERATED`，其余一律降级为
`USER_IMPORTED`；答案状态一律 `PRACTICE_KEY`。

**同时修复**：任务事件类型过去把所有非"新词"任务都记成 `WORD_REVIEW`，三次口语会算成三次单词复习，直接污染诊断。现在按 `StudyTaskType` 显式映射（`SPEAKING → SPEAKING`、`WRONG_QUESTIONS → WRONG_RETRY`、`READING/MOCK_EXAM → EXAM_ATTEMPT` …），并有回归测试盯住"非词汇任务不得伪装成词复习"。

---

## 4. 未完成项（按原因分类）

### 4.1 可以开发但本轮未做（不归因于外部条件）

| 项 | 影响 | 为什么不谎称完成 |
| --- | --- | --- |
| 独立的 `ConversationSession` / `ConversationMessage` 表 | P3 的数据形态 | 当前对话轮次落在 `ai_practice_record`（module=dialogue）并同时写正式学习事件；可查、可统计，但不是规范化的一对多会话表 |
| 逐主题截图矩阵 | P9 验收证据 | 新页面已用主题属性，但未逐主题实机截图 |
| 听力/翻译任务的专属页面 | 闭环粒度 | 「听力训练」跳到试卷 tab、「翻译训练」跳到写作页，都能到达但不是专门页面 |

已从中移除（本轮已实现）：~~AI 情景对话页~~、~~跨设备备份合并与冲突检测~~、~~试卷导入 UI~~。

### 4.2 被外部条件阻断（BLOCKED，不是"做完了"）

| 项 | 阻断条件 | 已做到哪一步 |
| --- | --- | --- |
| 5000 词规模词库 | 无授权词表、无网络下载与核验 | 导入器 + 来源字段 + 清单就绪；当前随包仅 22 个自建示例词条 |
| 真实大模型调用 | 无 API 凭证 | 配置读取、结构化校验、结果回写任务就绪 |
| 真人语音质量验收 | 模拟器无真实麦克风 | 录音/识别/比对代码与权限流程就绪 |
| FSRS 上游向量校验 | 无网络 | 本地实现与差分测试保留 |

### 4.3 端到端闭环逐条状态

| # | 闭环 | 状态 |
| --- | --- | --- |
| 1 | 首页 → 今日任务 → 单词学习 → 任务进度回写 | **PASS**（模拟器实机走通：首页 3 个任务 → 今日计划 → 新词学习 → 评分 1 次 → 返回显示「进行中 1/5」；截图 `evidence/WF-VNEXT2/ui/`） |
| 2 | 复习评分 → 事件 + 任务推进 | 代码通（同事务）；仪器测试覆盖撤销回退 |
| 3 | 撤销评分 → 事件 void + 进度回退 | PASS（`ReviewPersistenceTest`） |
| 4 | 错题标记解决 → 错题任务推进 | PASS（`ExamRepository` → `advanceTask(WRONG_QUESTIONS)`，仪器测试覆盖） |
| 5 | 口语跟读 → 口语事件 + 口语任务推进 | 代码通；真实识别 BLOCKED |
| 6 | 改目标 → 新版本 → 计划重算 | 代码通 |
| 7 | 计划重算 → 已完成任务不被删除 | 代码通（只删 PENDING） |
| 8 | 诊断 → 样本不足时拒绝下结论 | PASS（JVM 测试） |
| 9 | 词库导入 → 预览 → 写入 → 来源字段 | 代码通 |
| 10 | 试卷导入 → 来源校验 → 拒收官方声明 | PASS（21 项 JVM 测试） |
| 11 | 数据库 v1…v13 → v14 | PASS（模拟器 13 条路径全绿） |
| 12 | 主题切换后新页面可读 | 仅深色主题实机截图；浅色与其他 6 套主题未验证 |
| 13 | AI 对话一轮 → 正式事件 + AI 专项任务推进 | PASS（`AiPracticeTypeTest` + `PlanGeneratorTest`）；预览轮次不推进 |
| 14 | 备份文件 → 合并预览 → 合并写入 → 本机数据不丢 | PASS（`BackupMergeTest` 5 项，模拟器） |

---

## 5. 验收证据

全部证据在 `evidence/WF-VNEXT2/`，可复核：

| 证据 | 路径 | 结果 |
| --- | --- | --- |
| 单元测试 XML（12 个类） | `evidence/WF-VNEXT2/unit-tests/` | **95 项，0 失败，0 错误** |
| 仪器测试 XML | `evidence/WF-VNEXT2/android-tests/` | **48 项，0 失败，0 错误**（12 个测试类） |
| 迁移矩阵 | 同上 `RoomUpgradeMatrixTest` | **v1→v14 共 13 条路径全部通过** |
| 构建与测试原始日志 | `evidence/WF-VNEXT2/build/` | 离线构建成功 |
| 汇总 | `evidence/WF-VNEXT2/summary.json` | 状态与缺口清单 |

复核命令：

```bash
./gradlew compileDebugJavaWithJavac --offline --console=plain
./gradlew testDebugUnitTest --offline --console=plain
./gradlew connectedDebugAndroidTest --offline --console=plain
```

执行环境：`Medium_Phone` AVD，API 37，已确认 `sys.boot_completed=1`，1080x2400。

### 5.1 本轮修掉的三个真实缺陷

| 缺陷 | 后果 | 修法 |
| --- | --- | --- |
| `validatePaper` 保留文件自声明的 `OFFICIAL_PAST_PAPER` | 任意 JSON 可获得"已验证答案"身份 | 导入路径只允许 `USER_IMPORTED/OPEN_LICENSED/ORIGINAL_MOCK`，其余降级；答案一律 `PRACTICE_KEY` |
| 任务事件类型统一记为 `WORD_REVIEW` | 三次口语被算成三次单词复习，诊断失真 | 按 `StudyTaskType` 显式映射，并有回归测试禁止"非词汇任务伪装成词复习" |
| 来源枚举收紧后 `STRUCTURAL_DEMO` 失去答案状态 | 内置示例卷提交后一律 0 分 | 允许 `STRUCTURAL_DEMO` 使用 `PRACTICE_KEY`（标签仍是"练习参考答案"），测试同步说明理由 |

---

## 6. 本轮改动文件清单

新增（main）：

```
core/plan/StudyTaskType.java
core/plan/PlanInput.java
core/plan/PlanGenerator.java
core/diagnosis/DiagnosisInput.java
core/diagnosis/DiagnosisEngine.java
core/exam/ExamSourceType.java
core/exam/ExamPaperImport.java
core/audio/RecordingController.java
core/audio/SpeechRecognizerGateway.java
core/speech/TextMatch.java
data/local/entity/LearningGoalRevisionEntity.java
data/local/entity/DailyStudyPlanEntity.java
data/local/entity/StudyTaskEntity.java
data/local/entity/StudyEventEntity.java
data/local/dao/LearningGoalDao.java
data/local/dao/StudyPlanDao.java
data/local/dao/StudyTaskDao.java
data/local/dao/StudyEventDao.java
data/local/db/ExamOriginalPapers.java
data/repository/StudyPlanRepository.java
data/repository/DiagnosisRepository.java
ui/plan/TodayPlanActivity.java
ui/diagnosis/DiagnosisActivity.java
ui/speech/ShadowingActivity.java
```

修改（main）：`AppDatabase.java`、`WordEntity.java`、`VocabularyPackEntity.java`、`ReviewRepository.java`、
`VocabularyRepository.java`、`VocabularyImport.java`、`ExamRepository.java`、`TtsHelper.java`、
`HomeFragment.java`、`HomeViewModel.java`、`VocabularyFragment.java`、`VocabularyViewModel.java`、
`WordDetailActivity.java`、`MainActivity.java`、`AndroidManifest.xml`、`strings.xml`。

新增（test）：`PlanGeneratorTest`、`TextMatchTest`、`DiagnosisEngineTest`、`ExamSourceTypeTest`、
`ExamPaperImportTest`、`StudyTaskEventMappingTest`。

修改（test）：`RoomUpgradeMatrixTest`（v14 + 13 条路径）、`ReviewPersistenceTest`（版本断言 14）。

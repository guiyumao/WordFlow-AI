# WordFlow AI VNext.2 交付报告

- 日期：2026-12-09
- 数据库：13 → 14
- 环境：Windows / Gradle 离线 / 模拟器 `Medium_Phone`（API 37）/ **无外网** / **无模型凭证**
- 配套文件：`01_execution_matrix.md`（执行矩阵）、`02_resource_provenance.md`（来源审计）、`evidence/WF-VNEXT2/`（证据）

---

## A. 结论

本轮按"先做不依赖外部条件的核心业务，再谈验收"的顺序推进，主要交付四件事：

1. **动态学习任务引擎**（P4）——目标可版本化、计划确定性生成、任务可回写、历史不丢。
2. **学习事件与本地诊断**（P5）——事件表成为诊断唯一数据源，阈值集中，样本不足时明确拒绝下结论。
3. **资源来源与导入链路**（P1/P2）——来源字段、导入预览、标准试卷格式、4 套原创练习、以及一个真实安全漏洞的修复。
4. **口语录制与跟读骨架**（P3）——录音状态机、识别网关、跟读页、文本比对，麦克风互斥与生命周期处理完整。

本轮**没有**做：规范化的会话表（`ConversationSession`/`ConversationMessage`）、逐主题截图矩阵、听力/翻译的专属页面。这三项在 `01_execution_matrix.md` §4.1 明确列为"可以开发但本轮未做"，不归因于外部条件。（AI 情景对话页与备份合并原属此类，已在第三轮完成后移出。）

一条重要的自我纠正：上一轮的推进方式偏向算法与迁移，用户可感知的功能推进不足。本轮把顺序倒过来——先让首页的"今日任务"真的能点、能学、能回写，再去补报告。

**验收结果**：单元测试 114 项 / 仪器测试 53 项（9 项按标签跳过）/ 迁移路径 13 条，全部通过；三条端到端闭环在模拟器上手工走通并留有截图（任务回写、诊断护栏、备份合并）。

---

## B. 开发状态与验收状态（分离呈现）

| 编号 | 任务 | 开发状态 | 验收状态 |
| --- | --- | --- | --- |
| P0 | 执行矩阵与门禁分层 | IMPLEMENTED | PASS |
| P1 | 词库来源管理与导入 | PARTIAL | PASS |
| P2 | 试卷来源与原创练习 | IMPLEMENTED | PASS |
| P3 | 录音 / ASR / 跟读 / AI 对话 | PARTIAL | MOCK_ONLY |
| P4 | 动态任务引擎 | IMPLEMENTED | PASS |
| P5 | 学习事件与本地诊断 | IMPLEMENTED | PASS |
| P6 | AI 配置分层与数据回流 | PARTIAL | BLOCKED |
| P7 | FSRS 保持与上游校验 | PARTIAL | BLOCKED |
| P8 | 备份与迁移矩阵 | IMPLEMENTED | PASS |
| P9 | 主题与学习工作台 | PARTIAL | PARTIAL |
| P10 | 端到端闭环（扩展至 14 条） | PARTIAL | PARTIAL |

"PARTIAL + PASS" 的含义是：该模块可验证的部分已经过测试，未完成的部分在 §D 单独列出，不用一个绿色状态盖住缺口。

---

## C. 核心业务功能落地明细

### C.1 任务引擎（P4）

| 能力 | 实现 | 验证 |
| --- | --- | --- |
| 目标版本化 | `learning_goal_revision` 追加式写入，旧版本 `effective_until` 关闭 | 迁移测试 + 代码审查 |
| 确定性生成 | `PlanGenerator` 七段流程，不调用大模型，同输入同输出 | `PlanGeneratorTest` 14 项，含"逐字节稳定"断言 |
| 预算裁剪 | 按 priority 裁剪并在 `adjustReason` 说明原因 | 测试覆盖 30 分钟紧预算场景 |
| 积压降载 | 到期积压 > 2 倍目标时新词减半并写明理由 | 测试覆盖 |
| 任务回写 | 复习在同一事务内推进任务；撤销评分回退并 void 事件 | 仪器测试 `ReviewPersistenceTest` |
| 错题回写 | 标记错题解决 → 推进 `WRONG_QUESTIONS` + 写 `WRONG_RETRY` | 幂等键 `wrong:<questionId>` |
| 重算不毁历史 | 只删 PENDING 任务，已完成/已跳过保留 | 代码 + 页面文案明示 |

实机闭环（截图 `evidence/WF-VNEXT2/ui/`）：
首页显示「今日任务 0/3 已完成 · 剩余约 25 分钟」→ 今日计划页列出 3 个任务（新词学习 0/5、阅读训练 0/1、口语跟读 0/5，各带理由与优先级）→ 点「新词学习」进入学习页 → 评分 1 次 → 返回后该任务变为「进行中 1/5」。

### C.2 学习诊断（P5）

- 阈值集中在 `DiagnosisEngine.Thresholds`，一条规则一行；
- **样本不足优先**：正式事件 < 20 条时只输出"学习样本不足，暂无法形成可靠诊断"，不再给六维能力画像；
- 每条结论带 `sampleSize`，页面显示"基于 N 条记录"；
- 9 条规则（遗忘率、复习积压、计划完成率、错题堆积、口语中断、口语偏少、无模考、学习中段、样本不足），每条都有"不满足阈值就不出结论"的测试。

### C.3 来源与导入（P1/P2）

- 词库：`source/source_url/license/data_version/imported_at/verification_status/external_id` 七字段；历史数据回填 `LEGACY_UNVERIFIED`（"来源不可考"，不是"已验证"）；
- 词库导入：JSON/CSV/TSV/TXT，逐行收集拒收原因，**先预览后写入**，预览显示原始记录/有效/新增/已存在/新增关联/已有关联/文件内重复/缺释义/无效/示例/被跳过；
- 试卷：4 套原创缩编练习（CET-4、CET-6、考研一、考研二，各 12 题），来源 `ORIGINAL_MOCK`，答案 `PRACTICE_KEY`；
- 试卷导入：`resources/exams/import_schema.md` 定义标准 JSON，`ExamPaperImport` 严格校验，`ExamFragment` 已接入口并能展示"哪些被拒、为什么"；
- 来源清单：`resources/vocabulary/manifest.json`、`resources/exams/manifest.json`。

### C.4 口语（P3）

`RecordingController`（状态机 + 真实振幅 + 60 秒上限 + 文件删除/回放）、`SpeechRecognizerGateway`（可用性、`Locale.US`、partial/final、错误翻译）、`ShadowingActivity`（单词/句子两种模式、标准与慢速 TTS、识别器与录音机互斥、权限永久拒绝引导）、`TextMatch`（归一化 + 后缀 LCS，覆盖率/漏读/多读，明确"这不是发音评分"）。

---

## D. 阻断项分类

### D.1 开发阻断（本轮已解除）

| 原阻断说法 | 本轮的处置 |
| --- | --- |
| 没网络 → 词库/试卷做不了 | 做导入器、来源字段、预览报告、来源清单、原创卷；只把"5000 词真实数据"标 BLOCKED |
| 没模型凭证 → AI 相关全停 | 做配置读取、结构化校验、结果回写任务链路；只把"真实模型调用"标 BLOCKED |
| 没真机 → 录音做不了 | 做录音状态机、ASR 网关、权限与生命周期、跟读页；只把"真人语音质量验收"标 BLOCKED |

### D.2 验收阻断（仍然存在，且不应被"完成"掩盖）

| 项 | 缺什么 | 现在的状态 |
| --- | --- | --- |
| 5000 词规模词库 | 有授权的外部词表 + 联网核验 | 随包 22 个自建示例词条 |
| 真实大模型调用 | API 凭证 | 只有结构层 |
| 真人语音识别质量 | 真机麦克风 + 真人录音 | 模拟器可跑通流程，无质量结论 |
| FSRS 上游向量校验 | 网络 | 仅本地实现与差分测试 |

---

## E. 风险与债务

1. **本轮修掉的三个缺陷说明"安全收紧"和"功能可用"很容易互相踩**：
   - 文件导入可自称官方卷 → 已封堵；
   - 所有任务事件都记成单词复习 → 已按类型映射，并有回归测试；
   - 来源枚举收紧后内置示例卷得 0 分 → 允许 `STRUCTURAL_DEMO` 用练习答案，测试里写明理由。
2. **`learning_plan` 单行表与新目标表并存**：复习队列上限仍读旧表，靠写入时镜像保持一致。这是过渡期设计，长期应统一，否则两处可能漂移。
3. **备份合并已可用，但不是 CRDT**：冲突判定基于"行级时间戳 + 主键"，没有时间戳的表（如 `vocabulary_pack`）一旦两端不同就一律报冲突并保留本机。这是刻意的保守，不是完整的多端同步。
4. **主题覆盖未验证**：新页面只在一个深色主题下截图，浅色主题与其他主题的对比度未实测。
5. **`StudyPlanRepository` 被 `ExamRepository`、`AIRepository` 直接注入**：依赖 DAO 无状态，功能正确但不是长久之计。

---

## E2. 第三轮追加（备份合并 + AI 数据回流）

### 备份：从"恢复即清库"改成"合并优先"

| 能力 | 实现位置 | 说明 |
| --- | --- | --- |
| 合并预览 | `LearningBackupRepository.previewMerge` + `BackupMergePlanner` | 只算不写，界面先展示"新增/更新/本机较新/冲突/本机独有"，用户确认后才落库 |
| 冲突判定 | `core/backup/BackupMergePlanner` | 按行主键 + 时间戳比较：远端更新→UPDATE，本机更新→KEEP_LOCAL，无时间戳且值不同→CONFLICT 保留本机 |
| 同词进度归并 | `reconcileProgressIds` | `user_word_progress` 按 (word_id, pack_id) 唯一而两台设备主键不同；先按自然键把对方的进度并入本机行，并把对方 `review_log.progress_id` 重指向本机行 |
| 拒绝 REPLACE | `writeInsert` 用 `CONFLICT_ABORT` | SQLite 的 REPLACE 会先删除任何唯一索引冲突的行——正是合并要避免的数据丢失 |
| 覆盖备份 | 表清单补 `learning_goal_revision` / `daily_study_plan` / `study_task` / `study_event`，`format_version` 升到 2 | v1 备份仍可读，缺表按可选处理 |

设备实测：导出 59.47 kB → 用同一文件走「从备份恢复」→ 弹出「新增 0 · 更新 0 · 本机较新 0 · 冲突 0 · 本机独有 0」→「合并导入」返回同值回执。同源文件判定为零变更，没有伪装成"恢复成功"。

### AI：从"页面能聊"到"练了算数"

| 问题 | 修法 |
| --- | --- |
| AI 练习不产生学习事件，诊断与任务完全看不见 | `AiPracticeType` 统一映射：speaking→`SPEAKING`、writing→`WRITING_REVIEW`、reading→`PRACTICE`、dialogue→`AI_DIALOGUE`、translation→`TRANSLATION_REVIEW`；unknown 模块被忽略而不是猜 |
| 预览响应与真实练习同等对待 | 后端 `isPreview` 决定事件是否正式（`ORIGIN_PREVIEW` / `isFormal=0`），预览不推进任务 |
| 对话轮次零本地留痕 | 每轮写入 `ai_practice_record`(module=dialogue)，后端地址变化或离线后仍可回看 |
| 计划里没有 AI 任务可推进 | `PlanInput.aiDialoguesLast7Days` + 生成器新阶段：AI 已配置且近 7 天无对话 → 「AI 专项 · 聊 3 轮即可」 |
| AI 专项任务点开写作页，永远完不成 | `TodayPlanActivity` 把 `AI_DRILL` 路由到 `AIDialogueActivity` |

---

## F. 下一步建议（按价值排序）

1. **逐主题截图矩阵**（P9）：8 套主题 × 首页/今日任务/学习/诊断 4 页，纯验证工作量，能一次性关掉 P9。
2. **规范化会话表**：把 dialogue 轮次从 `ai_practice_record` 搬到 `ConversationSession`/`ConversationMessage`，支持按会话回看与继续。
3. **导入器单元测试补齐**：`VocabularyImport` 的 CSV 引号、BOM、超大文件边界目前只有手工验证。
4. **`learning_plan` 与新目标表收敛**：一次迁移把队列上限搬到 `learning_goal_revision`，删掉镜像逻辑。
5. **备份合并扩展到无时间戳表**：为 `vocabulary_pack` 之类引入版本号，让"两端都改过"能自动合并而不是一律保留本机。

---

## 复核命令

```bash
./gradlew compileDebugJavaWithJavac --offline --console=plain
./gradlew testDebugUnitTest --offline --console=plain          # 114 项
./gradlew connectedDebugAndroidTest --offline --console=plain   # 53 项（9 跳过），13 条迁移路径
```

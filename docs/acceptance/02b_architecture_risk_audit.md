# WordFlow AI V1.0 全局验收：架构与风险审计

> 文档性质：**静态架构审计，不是测试执行报告**。  
> 审计基线：2026-12-08；项目目录：`C:\Users\wdx\AndroidStudioProjects\MyApplication2`。  
> 输入：`00_project_baseline.md`、`01_requirement_traceability.md`、`02_test_plan.md`，并复核 Android、FastAPI、Room、Alembic、备份与主题实际源码。  
> 边界：本阶段未修改业务源码，未操作设备，未调用真实 LLM，未读取或输出任何秘密值；构建、单测、仪器化、网络、升级和恢复结果均须由 QA 以本轮证据另行判定。

## 0. 结论摘要

当前不能据静态代码给出发布 `PASS`。最高优先级问题为：

1. **FSRS-4.5 数值兼容性存在静态公式偏差**：首评难度使用线性公式，后续难度均值回归的目标值也未按 `D0(4)` 定义计算；现有精确期望值来自被测实现本身，不能作为官方向量。
2. **`client_token` 的自定义 JSON 排除不等于系统云备份排除**：令牌位于 Room `user_settings`，而 Manifest 允许备份，两个备份规则文件均未排除该数据库。
3. **FastAPI 对无 `alembic_version` 数据库的接管规则不完备**：已是最新物理结构但无版本表时，仍可能先 `stamp 0001`，再重复执行 `0003` 添加已存在列。
4. **学习统计不是统一事件模型**：Story/Dialogue/OCR 未完整进入 AI 统计，学习时长只有 VOCAB 来源，新词首次评分又在部分总活动数和目标完成率中被重复相加。
5. **同步只有上传且永久失败不可见**：确认 ID 和条件清 dirty 的结构较好，但不是双向同步；周期任务只在保存连接后调度，手动 Toast 只表示入队。

另外，完整词库仅有 10 个唯一词、真题只有 2 套 `AI_PRACTICE` 示例共 3 题，真实 LLM 因未配置而 `BLOCKED`，均属于独立发布门禁，不得被架构代码存在性掩盖。

### 0.1 状态口径

| 状态 | 本文含义 |
|---|---|
| `FAIL` | 静态实现已能证明与明确需求或指定公式不符；不代表已执行设备测试 |
| `PARTIAL` | 有部分实现，但范围、事务、口径、安全或调度不完整 |
| `MISSING` | 未发现所需实现路径 |
| `MOCK ONLY` | 当前只能得到 preview/fallback，不是实际模型能力 |
| `BLOCKED` | 因配置、授权或外部条件不足无法执行 |
| `NOT TESTED` | 代码结构可审计，但本轮未运行，不能推断运行结果 |
| `PASS` | 只允许 QA 在本轮可复现证据齐全后填写；本文不据此给运行项盖章 |

### 0.2 风险优先级总表

| ID | 级别 | 模块 | 静态状态 | 风险 | 最小修复与验证索引 |
|---|---|---|---|---|---|
| AR-01 | P0 | FSRS | `FAIL` | 首评难度及均值回归与 FSRS-4.5 参考公式不一致；独立向量缺失 | §3.1、§3.2 |
| AR-02 | P0 | 系统备份/安全 | `PARTIAL` | Room 中的 `client_token` 可能进入 Android 自动云备份 | §6.3 |
| AR-03 | P0 | Alembic | `PARTIAL` | 无版本表但已为 head 的数据库可能被错误回盖为 `0001` 后重复迁移 | §7.2 |
| AR-04 | P0 | 内容/真实 AI | `MISSING` / `BLOCKED` | 10 词、3 道示例题不能作为完整词库/官方真题；无真实模型配置 | §10 |
| AR-05 | P1 | AI/首页/成就统计 | `FAIL` | Story/Dialogue/OCR 漏计，时长漏模块，新词与评分重复累加 | §4 |
| AR-06 | P1 | 学习持久化 | `PARTIAL` | 最后评分与 `study_session` 非同一原子事务，进程中断可留下半状态 | §3.3 |
| AR-07 | P1 | 同步 | `PARTIAL` | 永久 4xx 无可查询错误状态；周期调度依赖保存连接 | §5.2、§5.3 |
| AR-08 | P1 | 双向同步 | `MISSING` | 无服务端下发、游标、拉取和跨端冲突解决 | §5.4 |
| AR-09 | P1 | 自定义备份 | `PARTIAL` | SharedPreferences 未备份；旧备份缺三表时可与目标现状混合 | §6.1、§6.2 |
| AR-10 | P1 | Room 迁移证据 | `PARTIAL` | 缺 `8.json`，未形成所有支持版本到 v11 的逐版本数据保留证据 | §7.1 |
| AR-11 | P1 | 前后端能力映射 | `PARTIAL` | 24 个后端路由中 10 个无 Retrofit 方法；health 方法也无实际 UI 调用 | §8 |
| AR-12 | P1 | 时钟/日界 | `PARTIAL` | 墙钟直接驱动 FSRS、时长和统计；负 elapsed 被静默归零 | §3.4 |
| AR-13 | P2 | dashboard | `PARTIAL` | 空数据可返回“整体记忆曲线与真题表现稳健” | §5.5 |
| AR-14 | P2 | AI 来源标签 | `PARTIAL` | 考试点词把 preview 语境也标成“AI 原文语境解析” | §8.3 |
| AR-15 | P2 | 页面状态恢复 | `PARTIAL` | 日历月份、主题 pending preview 等未显式保存；OCR 仅保存照片文件名 | §9.2 |
| AR-16 | P2 | 八主题/可访问性 | `NOT TESTED` | 14 Activity 有统一入口不代表 Fragment、Dialog、自定义 View 全部运行正常 | §9.3 |
| AR-17 | P2 | 新旧主题路径 | `PARTIAL` | Room `theme_mode` 与 `wordflow_appearance` 双路径仍并存 | §9.1 |
| AR-18 | P3 | OCR 批量入库 | `PARTIAL` | 多词循环写入未见统一事务，中途失败可能部分提交 | §4.4 |
| AR-19 | P3 | 无 Git 可追踪性 | `PARTIAL` | 并发修复不能依赖 commit/diff，只能以文件哈希和最终报告建立基线 | §1.2、§10.2 |

> P0：数据、安全、核心算法或真实性发布阻断；P1：主要需求/一致性不完整；P2：明显体验、可恢复性或误导风险；P3：局部健壮性和维护性问题。优先级不等于已实测严重度，仍需 QA 复现影响范围。

## 1. 审计范围与证据限制

### 1.1 实际复核范围

- Android：Room v11、20 Entity、14 DAO、14 Activity；Repository/ViewModel/DAO、WorkManager、Retrofit/DTO、Manifest 与 backup rules、主题和页面状态。
- FastAPI：24 个路由、同步 upsert、dashboard、启动 lifespan、Alembic `0001`–`0003`。
- 测试源码：`FsrsSchedulerTest`、Room 迁移及持久化测试的存在性和断言范围；**未执行这些测试**。
- 后端基线数据库仅以只读方式检查物理结构：10 张业务表，无 `alembic_version`，`review_log` 无 `voided_at`；未启动服务、未修改数据库。

### 1.2 并发源码快照

主题工程师在审计期间修复了三处 `getColor(R.attr...)`。最终复核确认：

- `AIDialogueActivity`：`tvSender.setTextColor(themeColor(...))`；
- `AIReadingActivity`：`tvFb.setTextColor(themeColor(...))`；
- `AIStoryActivity`：`tvFeedback.setTextColor(themeColor(...))`；
- 三者的 `themeColor(attr)` 均委托 `ThemeManager.color(this, attr)`；`app/src/main/java` 最终搜索无 `getColor(...R.attr...)`。

因此本文将其记录为“**审计期间已修复，运行回归 `NOT TESTED`**”，不保留过时的现存 `FAIL`。最终只读 SHA-256 快照为：

```text
0A6C1F41CCB08E462EC018514D0893D1A649A7424C3E56A8BC9256D0F42518F0  core/theme/ThemeManager.java
2BDAFBAFD5E4905A6C732F6CA696CD2918E60F0E65CFCA6E880FB449BE70C43A  ui/ai/AIDialogueActivity.java
2B8D0A13250231F55A5DBDD4ABCCAEDCEBB527A5CBA0B56A80EF45B65BB07EB5  ui/ai/AIReadingActivity.java
F791129401DC0F5C230F54BBC8E70FC832E7A31D8479136869DC14D821E372D2  ui/ai/AIStoryActivity.java
```

路径均相对 `app/src/main/java/com/myapp/myapplication/`。其他并发修改仍须由最终证据包的完整文件清单确认。

## 2. 架构与关键调用流

### 2.1 当前分层

```mermaid
flowchart LR
    UI[Activity / Fragment / Dialog / Custom View] --> VM[ViewModel]
    UI --> REPO[Repositories]
    VM --> REPO
    REPO --> DAO[Room DAO / 20 tables]
    REPO --> API[Retrofit 14 methods]
    WM[SyncWorker] --> DAO
    WM --> API
    PREFS[ThemePreferences<br/>wordflow_appearance] --> THEME[ThemeManager]
    THEME --> UI
    API --> FAST[FastAPI 24 routes]
    FAST --> DB[(SQLAlchemy DB)]
    FAST --> AI[Preview fallback or authorized LLM]
    MIG[Room migrations 1→11] --> DAO
    ALE[Alembic 0001→0003] --> DB
    BAK[LearningBackupRepository<br/>JSON 20-table allowlist] --> DAO
```

架构上采用本地优先：词汇学习、考试、签到和统计主要落 Room；AI、试卷导入、dashboard 和增量上传经 Retrofit 到 FastAPI。该分层本身合理，但“本地事件”“上传副本”“服务端独立数据”尚未形成统一同步与统计模型。

### 2.2 学习评分调用流

```mermaid
sequenceDiagram
    participant U as WordStudyViewModel
    participant R as ReviewRepository
    participant F as FsrsScheduler
    participant D as Room
    participant W as SyncWorker
    U->>R: submitReview(preview, rating, durationMs)
    R->>D: runInTransaction
    R->>D: 读取最新 progress，校验 reps/lastReviewAt
    R->>F: schedule(card, rating, System.currentTimeMillis())
    F-->>R: state/D/S/elapsed/scheduledDays/due
    R->>D: upsert progress + insert ReviewLog（同一事务）
    D-->>U: ReviewReceipt
    U->>R: 最后一张后 recordStudySession("VOCAB", ...)
    R->>D: 另一次异步 insert study_session
    Note over U,D: 两次写入之间退出可产生“有评分、无会话”
    W->>D: 读取 dirty progress/log
    W->>D: 仅对响应确认 ID 条件 markSynced
```

### 2.3 同步与恢复边界

```mermaid
sequenceDiagram
    participant P as ProfileFragment/ViewModel
    participant Q as WorkManager
    participant S as SyncWorker
    participant A as FastAPI /reviews/submit
    participant L as LearningBackupRepository
    P->>Q: saveConnection 成功后 schedule（15 min periodic）
    P->>Q: 手动同步 enqueueUniqueWork(KEEP)
    Q->>S: doWork
    S->>A: 单批四类 dirty 数据，最多 8 批
    A->>A: 主键 upsert + 最后 commit
    A-->>S: synced_*_ids（已接收/无需更新）
    S->>S: 按发送快照条件清 dirty
    Note over S,A: 没有服务端→Android 拉取流程
    L->>L: JSON 导出仅 user_settings.theme_mode
    Note over L: Android Auto Backup 是另一条路径，不受 JSON 过滤约束
```

## 3. FSRS、学习事务、撤销与时钟

### 3.1 算法实证：不能宣称 FSRS-4.5 数值兼容

证据文件：`core/fsrs/FsrsScheduler.java`、`app/src/test/.../FsrsSchedulerTest.java`。

已存在结构：w0–w16、`REQUEST_RETENTION=0.90`、`DECAY=-0.5`、`FACTOR=19/81`、四评分、New/Learning/Review/Relearning、Review 的 R/forgetS/recallS/interval/due 计算。它们说明不是单纯固定间隔表，但不足以证明指定版本兼容。

静态发现两处关键公式差异：

```java
// 当前 New 首评难度
double initD = clampDifficulty(W[4] - (rating.value - 3) * W[5]);

// 当前后续难度均值回归
double next = d - W[6] * (rating.value - 3);
double meanReverted = W[7] * W[4] + (1.0 - W[7]) * next;
```

FSRS-4.5 参考定义的首评难度为非线性指数形式 `D0(G)=w4-exp(w5*(G-1))+1`，均值回归目标应为 `D0(4)`，而非直接以 `w4` 代替。故 REQ-FSRS-001 的静态状态为 `FAIL`，不是仅靠补一条测试就能证明现实现正确。

短步长为本地产品策略：New 的 Again/Hard 分别 1/5 分钟；Learning/Relearning 的 Again/Hard 为 1/10 分钟，Good/Easy 毕业，Easy 对稳定性乘 `1.5`。这些规则可单独验收，但不得混入“官方 FSRS 数值一致”的断言。

现有 `firstHardSchedulesFiveMinutesAndUsesFsrs45Difficulty()` 断言：

```java
assertEquals(7.7418, result.nextDifficulty, 1e-9);
```

该值恰好是当前线性公式 `w4+w5` 的结果，没有独立参考实现、版本/commit、原始向量文件或哈希，属于**自产期望**。其余测试多为状态、大小关系、due 方向和实际 elapsed 断言，也不能证明全公式吻合。

其他输入风险：

- `Rating.fromInt()` 对非法值回退为 `GOOD`，可能把损坏输入升级为成功评分；应拒绝非法值或返回显式错误。
- `elapsedDays` 对负值 `Math.max(0.0, ...)`，设备时间回拨被隐藏；至少需要可观测的时钟异常策略。

**最小修复**：固定参考算法版本，按参考定义修正首评难度和均值回归；非法 rating 显式拒绝；把本地短步长封装为明确的产品策略层，保留纯 FSRS 数值函数可独立差分。

### 3.2 必须补齐的独立参考向量

向量必须来自固定版本的独立 FSRS-4.5 参考实现或经审核的官方测试数据，保存来源 URL/包名、版本或 commit、生成日期、原始文件及 SHA-256；**禁止由 Java 被测实现生成期望**。

| 向量组 | 最少覆盖 | 逐字段断言 |
|---|---|---|
| New 首评 | Again/Hard/Good/Easy | D、S、state、reps/lapses；短步长另列产品期望 |
| Review 四评分 | 固定 D/S，多组 elapsed，含逾期 | R、D′、forgetS/recallS、interval、due |
| 数值边界 | D=1/10、S=0.1/极大值、elapsed=0/超大值 | 有限数、clamp、interval 上界策略、无溢出 |
| 时钟异常 | lastReviewAt>now | 明确拒绝/告警/归零策略，不静默伪造正常学习 |
| 长序列 | New→Learning→Review→Again→Relearning | 每一步状态、D/S、reps/lapses、日志输入前态 |
| 自定义策略 | 各短步长、Easy=1.5、最小 1 天 | 与产品规则一致，但不标官方向量 |

测试需预先定义浮点容差、毫秒到天的精度和 interval 取整规则；向量输入与输出均入证据包。

### 3.3 事务、撤销与幂等

正向结构：

- `ReviewRepository.submitReview()` 在 Room `runInTransaction` 中重新读取卡片，以 `reps` 和 `lastReviewAt` 拒绝过期预览；进度与 ReviewLog 在同一事务写入。
- `WordStudyViewModel.savingLive` 阻挡快速重复评分，Repository 再做数据层防护。
- `undoReview()` 校验当前进度仍是该 receipt 的下一状态，事务内恢复进度、`voidRating` 并删除对应 VOCAB session。

未闭合边界：

1. 最后一张评分提交后，`recordStudySession()` 是另一次异步写库，不与最终评分同事务。进程在两次写入之间退出会产生有评分无会话，影响时长和日历。
2. `lastReview` 仅在 ViewModel 内存；进程死亡后不能恢复撤销上下文。配置重建与进程恢复必须分别测试。
3. 撤销依赖 `current.reps == before.reps+1` 和 `lastReviewAt`；这是局部乐观校验，不等于任意重复撤销、后续新评分、同步确认后撤销都已实测。
4. 日额度、短步长队列、复习上限和首页统计采用不同查询口径，需要用同一组事件验证“完成—撤销—再评分”。

**最小修复**：用持久化学习会话/outbox 将会话开始、累计 items、最终完成与评分写入纳入一致事务边界；撤销操作持久化必要 receipt 元数据或明确仅当前进程可撤销并在 UI 说明。重复操作返回相同业务结果，不新增日志或 session。

**所需测试**：P3-03/04/07 与 P12-03，注入最后评分提交后、session 写入前的进程终止；双线程提交、快速连点、重复撤销、同步后撤销及旧请求重放，逐表断言。

### 3.4 时钟与日界

`System.currentTimeMillis()` 直接用于 FSRS、评分时长、session 时长、撤销时间和成就刷新；未注入 `Clock`。墙钟适合保存可同步的绝对时间，不适合直接测耗时。

**最小修复**：注入时间提供器；绝对时间使用 UTC epoch milliseconds，日界使用显式 ZoneId 并记录当时区；页面耗时使用 monotonic clock。时间回拨、时区/DST 变化采用书面产品规则并记录异常，不通过 clamp 掩盖。

**所需测试**：23:59→00:00、跨月/年、DST、时区变化、设备时间前/后调、0/负/超大 elapsed；同时检查 due、日额度、首页、日历、成就和同步版本顺序。

## 4. AI、首页、日历与成就统计一致性

### 4.1 写入矩阵与静态结论

证据：`AIRepository`、`StudyStatsDao`、`CheckInRepository`。

| 模块 | 业务结果本地写入 | `ai_practice_record` | `study_session` | 当前能否被 AI_50/日 AI 数计入 |
|---|---|---|---|---|
| Story | `storyDao.insert(ai_story)` | 否 | 否 | 否 |
| Dialogue | 后端 conversation/message；无本地练习事件表 | 否 | 否 | 否 |
| Speaking | API 成功回调 | 是，`savePractice` | 否 | 是，次数是；时长否 |
| Writing | API 成功回调 | 是 | 否 | 是，次数是；时长否 |
| Reading | 生成/导入路径 | 是 | 否 | 是，次数是；时长否 |
| OCR 语境分析 | API 调用；候选词另行入库 | 否 | 否 | 否 |

`StudyStatsDao.getDayStat()` 和 `countAiSessionsSync()` 只查 `ai_practice_record`。`CheckInRepository.refreshAchievementsSync()` 的 AI 进度使用该总数，所以 Story/Dialogue/OCR 不推进 AI_50。`study_session` 当前只发现 VOCAB 来源，首页/日历时长不能代表全部学习活动。

另有确定的重复口径：

```java
// reviews 已包含 state_before=NEW 的有效评分
public int activityTotal() {
    return newWords + reviews + exams + aiSessions;
}
```

`newWords` 是这些有效评分中 `state_before=0` 的 distinct 子集，因此加总会重复解释同一事件。`CheckInRepository.loadDayDetail()` 的目标完成率也使用 `newWords + reviews`，与首页的 `ratedToday` 口径不一致。日历 `UNION ALL` 同时累计 review_log、exam_attempt、ai_practice_record 和 study_session；若它表示“事件热度”可以成立，但不能改名成“会话数”或与其他总数直接比较。

### 4.2 最小修复：统一事件语义，而非堆叠 SQL

1. 先定义不可歧义的指标：`rating_events`、`distinct_new_words`、`completed_sessions`、`ai_practice_events`、`duration_seconds`；禁止把 distinct 新词数再加到 rating 事件总数。
2. 用统一本地学习事件/outbox 作为统计事实源，或由同一 Repository 事务写业务结果、practice event 和 session。Story/Dialogue/OCR 是否计一次须有书面规则，preview 是否计数也必须明确。
3. Dialogue 若要求离线统计和成就，必须增加本地事件持久化，不能依赖仅在后端的 conversation。
4. 采用稳定业务 ID/幂等键；当前 `savePractice()` 每次随机 UUID，重放或未来恢复补写容易重复计数。
5. 首页、日详情、月历、成就复用同一统计服务/DAO 定义；保留“事件数”和“会话数”的不同名称，不强行得到相同数字。
6. 历史数据只经审计后的幂等 backfill 补齐，不能在每次启动重复插入。

### 4.3 只读一致性查询建议

以下是 QA 在**脱敏隔离 Room 副本**上执行的建议，不是本阶段已执行结果。`:start_ms`/`:end_ms` 为半开区间。

A. 当日各 AI 事实表与当前统计源对比：

```sql
SELECT 'ai_story' AS source, COUNT(*) AS n
FROM ai_story WHERE created_at >= :start_ms AND created_at < :end_ms
UNION ALL
SELECT 'ai_practice_record', COUNT(*)
FROM ai_practice_record WHERE created_at >= :start_ms AND created_at < :end_ms
UNION ALL
SELECT 'practice_' || module, COUNT(*)
FROM ai_practice_record WHERE created_at >= :start_ms AND created_at < :end_ms
GROUP BY module;
```

> 第三条与第二条会按模块展开，使用时应分行解读；Dialogue 当前没有可对等查询的本地事件表，这本身就是证据缺口，不能写成 0 次真实对话。

B. 验证新词是否重复进入活动总量：

```sql
SELECT
  COUNT(*) AS valid_rating_events,
  COUNT(DISTINCT CASE WHEN state_before = 0 THEN progress_id END) AS distinct_new_words,
  COUNT(*) + COUNT(DISTINCT CASE WHEN state_before = 0 THEN progress_id END)
    AS current_double_counting_formula
FROM review_log
WHERE voided_at = 0 AND reviewed_at >= :start_ms AND reviewed_at < :end_ms;
```

C. 时长来源完整性：

```sql
SELECT module_type, COUNT(*) AS sessions, SUM(duration_sec) AS duration_sec
FROM study_session
WHERE started_at >= :start_ms AND started_at < :end_ms
GROUP BY module_type;
```

D. AI_50 当前进度与事实源对比：

```sql
SELECT ua.achievement_code, ua.progress, ua.unlocked,
       (SELECT COUNT(*) FROM ai_practice_record) AS practice_record_total,
       (SELECT COUNT(*) FROM ai_story) AS story_total_excluded_from_progress
FROM user_achievement ua
WHERE ua.achievement_code = 'AI_50';
```

E. 同日多次业务完成/重放的幂等检查：

```sql
SELECT module, title, created_at, COUNT(*) AS n
FROM ai_practice_record
GROUP BY module, title, created_at
HAVING COUNT(*) > 1;
```

该查询只是线索，相同时间相同标题不必然等于重复；最终应以稳定业务 ID/幂等键查重。

### 4.4 相关局部事务风险

`AIRepository` 的 OCR 多词入库循环未见包裹统一 Room 事务。中途异常可能留下部分 word/progress 写入。最小修复是将一次“确认入库”作为事务边界，并用 `(word, pack)` 与稳定请求 ID 保证重试幂等；测试第 N 个词写入失败后的全回滚及重试。

## 5. 同步、确认语义与错误处理

### 5.1 已存在的保护结构

证据：`SyncWorker`、`SyncDtos`、`wordflow-backend/app/api/v1/stats_sync.py`。

- 每批读取 100 progress、200 review logs、40 submitted attempts、60 wrong questions，最多 8 批；仍有工作则 retry。
- Android 仅对响应 `synced*Ids` 中的记录清 dirty，且分别校验 `updatedAt/reps`、`voidedAt`、`submittedAt`、`updatedAt`，避免覆盖发送后产生的新本地修改。
- 408/429/5xx 与异常 retry，其他 HTTP 4xx failure。
- 后端按主键 upsert；ReviewLog 只允许更大的 `voided_at` 更新，旧未撤销请求不会复活已撤销日志；整批最后 `commit()`。

这些是良好结构，但本轮未注入网络故障或双端重放，运行状态仍为 `NOT TESTED`。

### 5.2 “synced”的真实语义

后端即使因版本较旧而没有更新 progress，也把 ID 加入 `synced_progress_ids`。因此该字段表示“**服务端已接收，或现有版本无需更新**”，不表示“本次所有字段刚刚覆盖成功”，也不表示“双端所有相关表已一致”。Android 清 dirty 表示该快照不再需要上传，不是全量同步完成。

建议将 DTO/文档命名或注释明确为 `accepted_*_ids`，保留幂等语义；若产品需要“已应用”确认，响应应分别返回 applied/ignored/conflict 及原因。

### 5.3 错误可见性与调度时机

- 永久 4xx 返回 `Result.failure()` 后，没有形成持久同步错误、最后失败时间、HTTP 原因或用户可重试状态。
- 手动同步 Toast 为“已加入后台增量同步队列”，这是正确边界；但页面没有后续完成/失败状态，不能让用户理解成同步成功。
- 周期调度只在 `ProfileViewModel.saveConnection()` 成功保存后调用；`WordFlowApp.onCreate()` 未调度。全新安装、升级或进程重建后的自动同步依赖此前是否保存过连接。
- `health()` 虽在 Retrofit 定义，未发现实际 UI/Repository 调用；保存连接不等于连通性验证。

**最小修复**：在 Application 启动或连接状态观察中幂等注册周期任务；增加同步状态表/可观察状态（dirty 数、last success、last error、retryable），永久错误可见且可复制脱敏诊断；保存连接后显式执行 health 并把“已保存”“可连接”“同步完成”分开。

**所需测试**：P9-01/02/04，覆盖全新安装未保存、保存后、应用/设备重启、WorkManager 已存在、400/401/403/408/422/429/500、响应中断、超过 8 批、发送期间本地再次修改。

### 5.4 双向同步边界为 `MISSING`

当前只有 Android→FastAPI 增量上传，无服务端下发、拉取游标、 tombstone 同步、第二设备合并或跨端冲突解决。不得将“offline-first incremental sync”扩写为“完整双向同步”。

若 V1 范围只需备份式上传，应把 UI/需求明确改为“增量上传”；若必须双向，至少设计：服务端变更游标、分页拉取、每实体版本/删除标记、客户端事务应用、冲突规则和第二设备回归。

### 5.5 后端事务与 dashboard

`stats_sync.py` 一批最后 commit，异常依赖请求结束关闭 Session；需要 QA 证明部分 SQL 失败后整批回滚、客户端重试不产生半状态，不能只凭代码猜回滚结果。

dashboard 在 `weak_points` 为空时固定追加“整体记忆曲线与真题表现稳健”，空库也满足该分支。最小修复是按 `total_reviews`、`attempts_count` 等数据充分性返回“暂无足够数据”，只有达到阈值才给趋势判断；测试空库、仅 Story、少量低评分和充分数据。

## 6. 自定义备份、系统备份与令牌

### 6.1 20 表 JSON 恢复：结构存在，运行未验

`LearningBackupRepository.TABLES` 覆盖 20 表，导出在事务中读取，恢复在事务中按顺序删除/插入，精确校验列集合并将恢复数据重新标 dirty，读写均有 64 MB 限制。`user_settings` 只允许 `theme_mode`，因此自定义 JSON 不导出 `client_token`，恢复保留目标设备连接令牌。

这些只能证明防护结构存在，20 表行数据、外键、异常回滚和恢复后同步仍为 `NOT TESTED`。

`achievement`、`user_achievement`、`check_in_record` 是可选旧备份表；缺失时恢复不会删除目标设备对应表现有数据，可能形成“旧备份 17 表 + 目标现状 3 表”的混合状态。最小修复是定义明确兼容策略：

- 全量快照语义：缺失可选表也按空表恢复并重新播种/重算；或
- 合并语义：显式说明保留目标三表，并保证成就与恢复后学习事实重新计算。

不能无提示地混合。测试旧备份恢复到已有签到/成就的新设备，以及中途失败后的 20 表前后哈希。

### 6.2 SharedPreferences 边界

新 `wordflow_appearance` 不在 JSON 中，所以八主题、跟随系统、动画、减少动态、玻璃/卡片参数、字体、行距和提醒不属于当前自定义备份。Room 旧 `theme_mode` 不能替代这些偏好。

最小修复有两种产品选择：扩展版本化备份格式纳入非敏感偏好，或把 UI 明确命名为“学习数据备份”并列出不含项。若称“完整应用状态备份”，当前为 `PARTIAL`。

### 6.3 系统自动云备份的令牌风险（P0）

证据链：

```text
RetrofitClient → userSettingDao.getConnectionSettings()
              → user_settings.client_token
              → X-Client-Token

Manifest → allowBackup=true
         → fullBackupContent=@xml/backup_rules
         → dataExtractionRules=@xml/data_extraction_rules

两个 rules 文件 → 未排除 wordflow_ai.db
```

自定义 JSON 过滤 `client_token` 不会约束 Android Auto Backup。静态结论是敏感信息排除 `PARTIAL`，实际云端内容/设备迁移为 `NOT TESTED`，不得在真实令牌上测试或导出。

**短期最小发布修复**：在云备份规则中排除包含令牌的 Room 数据库，明确这会缩小系统学习数据云备份范围；同时检查 device-transfer 是否按产品要求采用相同边界。  
**长期方案**：将令牌迁到受平台保护且可单独排除的存储，学习数据库再按产品需求备份；增加迁移和撤销令牌策略。生产环境还需收敛 `usesCleartextTraffic=true`、全开放 CORS 和可选认证，开发默认值不能作为安全通过证据。

`HttpLoggingInterceptor.Level.BASIC` 静态上不输出请求 Header/Body，这是降低日志泄露的结构，但不证明所有日志、截图和系统备份路径安全。QA 使用专用测试 token 做 P9-07/P11-03，证据只保留是否发现的布尔值和脱敏位置。

## 7. Room 与 Alembic 迁移

### 7.1 Room v11

事实：

- 20 Entity，`MIGRATION_1_2` 至 `MIGRATION_10_11` 全部注册，未发现 destructive fallback。
- `7→8` 增加 `section_times_json`，`8→9` 增加 `voided_at`，`9→10` 增加 wrong_question.sync_status，`10→11` 增加签到/成就三表。
- schema 快照为 1–7、9、10、11，**缺 `8.json`**。
- 测试源码包含手工 v1→11 和 MigrationTestHelper v10→11，但未形成所有支持版本的逐版本证据，且本轮未执行。

缺 `8.json` 不等于 `7→8` 代码必错，但使标准 v8 fixture 创建与 schema 验证证据不完整。最小修复是从可信历史构建恢复 v8 schema，或创建有明确来源说明的 v8 fixture；**禁止把当前 v11 反向伪装成 v8**。

隔离升级矩阵至少覆盖 v1→11、v7→8→9、v8→9→10→11、v9→10→11、v10→11，以及每一步单独升级。每一步断言核心行数、代表字段、索引/外键、撤销与 dirty 状态，升级后执行一次评分/撤销/同步。禁止以清空数据库或 destructive migration 作为修复。

### 7.2 FastAPI 无版本表接管

当前 `main.py` 在 revision 为 None 时：

1. 空库直接 upgrade head；
2. 有旧业务表时与最新 metadata 比较，只允许额外缺 `review_log.voided_at`；
3. 通过后 `stamp 0001`，再 upgrade head。

当前基线数据库只读形态为“0001 + 缺 voided_at”；因 `0002` 在 SQLite 为 no-op，这份特定数据库理论上可被接管并执行 `0003`，但**未实际启动升级，状态 `NOT TESTED`**。

通用风险是：如果数据库物理结构已是 head 但仍无版本表，`compare_metadata` 可能无 unexpected，代码仍 `stamp 0001`，随后 `0003` 再添加已有 `voided_at`，导致启动失败。

**最小修复**：按已知 revision 的物理 schema 指纹分别识别并 stamp `0001`/`0002`/`0003(head)`；完全匹配 head 时直接 stamp head；未知结构立即中止并保留副本。不要把“无版本表”等价为“0001”。所有操作只在隔离副本验证，禁止 drop/recreate 用户数据。

**所需测试**：空 SQLite、0001 形态、0002 形态、head 无版本、已有正确版本、未知多余/缺列、重复启动；PostgreSQL 另验 `0002` 毫秒列。每个场景记录前后表结构、版本、行数、抽样哈希和日志。

## 8. FastAPI 24 路由 ↔ Android Retrofit 14 方法

### 8.1 完整映射摘要

下表“有客户端”仅指方法声明和静态调用链，不是联调 `PASS`。统一前缀为 `/api/v1`。

| # | FastAPI 路由 | Android Retrofit 方法 | 静态覆盖 |
|---:|---|---|---|
| 1 | `GET /health` | `health()` | 有声明；未发现实际 UI/Repository 调用 |
| 2 | `GET /settings` | 无 | 后端独立能力 |
| 3 | `POST /ai/stories` | `generateStory()` | AIStory 页面链路存在；当前无模型为 preview |
| 4 | `GET /ai/stories/{story_id}` | 无 | Android 最近故事读本地 Room |
| 5 | `POST /ai/context` | `analyzeContext()` | 考试/阅读语境链路存在 |
| 6 | `POST /ai/conversations` | `startDialogue()` | 对话开始 |
| 7 | `POST /ai/conversations/{id}/messages` | `sendDialogueMessage()` | 多轮消息 |
| 8 | `GET /ai/conversations/{id}` | `getDialogue()` | 历史加载 |
| 9 | `POST /ai/speaking/analyze` | `analyzeSpeaking()` | ASR 转写后的文本分析，不是音素评分 |
| 10 | `POST /ai/writing/correct` | `correctWriting()` | 写作批改 |
| 11 | `POST /ai/reading/generate` | `generateReading()` | 阅读生成 |
| 12 | `POST /ai/ocr/analyze` | `analyzeOcr()` | OCR 后续语境；本地 ML Kit 是独立能力 |
| 13 | `GET /exams/systems` | 无 | Android 使用本地考试数据 |
| 14 | `GET /exams/papers` | 无 | Android 使用本地考试数据 |
| 15 | `GET /exams/papers/{paper_id}` | 无 | Android 使用本地 paper JSON |
| 16 | `POST /exams/papers/import` | `importExamPaper()` | 文件预览/导入 |
| 17 | `POST /exams/attempts` | 无 | Android attempt 在本地创建 |
| 18 | `POST /exams/attempts/{attempt_id}/answers` | 无 | Android 答案在本地保存 |
| 19 | `POST /exams/attempts/{attempt_id}/submit` | 无 | Android 本地评分；已提交结果经 sync 上传 |
| 20 | `GET /exams/wrong-questions` | 无 | Android 错题读本地 Room |
| 21 | `POST /exams/wrong-questions/review` | 无 | Android 本地重练/掌握；结果经 sync 上传 |
| 22 | `POST /ai/exam/explain` | `explainExamQuestion()` | 题目解析；当前无模型为 preview |
| 23 | `POST /reviews/submit` | `syncReviews()` | 四类 dirty 数据上传 |
| 24 | `GET /statistics/dashboard` | `getDashboardStats()` | 统计页可调用；本地 fallback 需一致 |

结论：14 个 Android 方法均能对应后端路由；24 个后端路由中 **10 个无 Retrofit 方法**：#2、#4、#13、#14、#15、#17、#18、#19、#20、#21。该差距不必然都是缺陷——本地优先设计可以有意不调用——但必须标为“后端存在、Android 无端到端路径”，不能用后端存在替代客户端验收。

### 8.2 页面 → Retrofit → API → UI 的主要断点

| 页面/能力 | 当前路径 | 断点与验收边界 |
|---|---|---|
| Profile 保存连接 | Room settings → 保存成功事件 → 调度 SyncWorker | 未调用 health，不能显示为“连接测试通过” |
| AI 六模块 | Activity → AIRepository → 对应 Retrofit → FastAPI → 本地记录/UI | preview/真实需按 `is_preview` 分流；统计写入不统一 |
| Story 恢复 | 本地 ai_story → UI | 未使用后端 story GET；离线恢复与跨设备恢复是不同需求 |
| 考试作答 | ExamSession → ExamRepository → 本地 attempt/wrong | 独立后端 attempt 三路由不在该链路；后端测试不能证明 Android 作答 |
| 错题 | 本地 Room → UI → 本地更新 → SyncWorker 上传 | 无后端错题列表拉取；第二设备不自动一致 |
| 统计 | StatisticsActivity → dashboard 或本地 fallback | 两端数据源不同，空数据诊断和本地口径都需对照 |
| 解析/语境 | API preview 或 LLM → UI | 无 provider 为 `MOCK ONLY`，真实能力 `BLOCKED` |

### 8.3 preview 标签断点

`ExamRepository.lookupWordInPassage()` 调用 `/ai/context` 后固定拼接“【AI 原文语境解析】”，未把响应 `is_preview` 反映到该标签。最小修复是 preview 显示“示例预览/非真实模型生成”，真实响应才显示 AI 标签，并保留失败降级；对 Story、Dialogue、Speaking、Writing、Reading、OCR、Exam Explain 做同一契约测试。

## 9. 八主题、组件资源与状态恢复

### 9.1 当前主题结构

- 14 个 Activity 均调用 `ThemeManager.apply(this)`；Application 安装 night mode；`syncThemeIfNeeded` 处理回前台主题变化。
- `ThemeManager.currentType()` 处理跟随系统，`palette()`/`color()` 解析 design token，`applyChrome()`/`glassCard()` 处理系统栏和玻璃样式。
- 自定义 View 包括 `ThemeBackgroundView`、`ThemePreviewView`、`ParticleBurstView`、`WeeklyReviewChart`。
- Dialog/动态 UI 包括 AlertDialog、BottomSheetDialog、PracticeHistoryDialog、日历日详情、计划编辑、答题卡、故事测验和阅读复盘等。
- 新路径为 `wordflow_appearance`；Room 旧 `theme_mode` 及旧 Profile 方法仍保留，需确认一次性迁移/清理，避免未来调用互相覆盖。

三处 Java 颜色解析问题已在审计期间修复；工程师报告的构建结果属于其执行证据，本审计不重复记为自己的测试。设备回归仍须覆盖动态创建的气泡和反馈 View，而非只截静态首屏。

### 9.2 状态恢复风险

| 页面 | 静态证据 | 风险与最小修复 |
|---|---|---|
| CheckInCalendarActivity | `displayedMonth=YearMonth.now()`，未见 saved state | 旋转后回当前月；用 SavedStateHandle/onSaveInstanceState 保存 YearMonth，并验证日详情返回 |
| ThemeSettingsActivity | `pendingTheme`、`previewMode` 每次初始化 | 未应用选择在重建后丢失；保存 pending/preview，区分“预览”与“已应用” |
| OcrActivity | saved state 仅保存拍照文件名 | 候选词、编辑文本、选择状态依赖 View 默认恢复或重做；显式保存可序列化状态，验证进程死亡与 URI 权限 |
| WordStudyActivity | ViewModel 保留部分状态，撤销 receipt 非持久 | 配置重建与杀进程分别验证，不把 ViewModel 当进程恢复方案 |
| Story/Reading | 字号/行距主要应用于长文页面 | 不宣称全局字体/行距自动生效；明确偏好作用域并逐页检查截断 |

### 9.3 可自动化的 8×18 覆盖策略

八主题：Tech、Light、Forest、Sakura、Mono、Ink、Paper、Dream。  
18 页面：Home、Vocabulary、Exam、AILearning、Profile 五 Fragment；WordDetail、WordStudy、ExamSession、ExamExplanation、WrongQuestion、Statistics、CheckInCalendar、ThemeSettings、AIStory、AIDialogue、AISpeaking、OCR、AIWriting、AIReading 十三 Activity。

建议建立**状态驱动、语义驱动**的矩阵，而非 144 组手工坐标点击：

1. **导航**：ActivityScenario 启动二级页；主 Fragment 通过 Navigation destination/底部菜单稳定 ID 到达。每页设置测试数据前置条件，避免空页面截图冒充核心内容。
2. **主题切换**：测试 helper 只负责写入 `ThemePreferences` 并 recreate；断言持久偏好、effective ThemeType 和关键 token 解析，不只比较整图。
3. **UI 定位**：Espresso 使用 View ID、文本/contentDescription、语义和 ViewHierarchy；RecyclerView 使用 item matcher。禁止以绝对屏幕坐标作为唯一定位方式。
4. **资源断言**：对每页检查背景、卡片、主/次文本、按钮、选中、成功、错误、导航/系统栏；对 `wf*` attr 做 TypedArray 解析及关键前景/背景对比度检查。
5. **自定义 View**：对四类 View 使用固定尺寸和固定测试数据截图/像素抽样；动画视图冻结测试时钟，减少动态开启时断言粒子/背景动画停止。
6. **Dialog**：通过稳定按钮 ID/语义打开；逐个覆盖计划编辑、日详情、成就、答题卡、故事测验、阅读复盘、PracticeHistory、导入/备份/连接弹窗，断言窗口内容、颜色和返回恢复。
7. **截图证据**：每主题×页面至少首屏/核心状态一张，命名含 theme/page/orientation/state；动态气泡和反馈必须在实际出现后补图。
8. **恢复子矩阵**：关键学习、考试、AI 输入、主题设置、日历执行 `recreate()` 和进程恢复；进程恢复用持久状态/DB 断言，不能只断言 Activity 仍存在。
9. **可访问性扩展**：对关键页面再跑字体 85/100/135%、系统大字体、行距上下限、横竖屏、小屏/平板、键盘、TalkBack 顺序和触控目标；不把 8×18 扩展成不可维护的全笛卡尔积，可按风险分层。
10. **抗脆性**：截图只作视觉证据，功能结果以 destination、View 状态、Room 行、Intent extra 和 API fake 响应断言；测试网络使用 fake/preview，不产生真实 LLM 费用。

本轮该矩阵为 `NOT TESTED`；静态 14 个 `ThemeManager.apply` 调用不能替代它。

## 10. 发布门禁与交接顺序

### 10.1 不得误标 `PASS` 的边界

- 有公式、w0–w16 和四评分 ≠ FSRS-4.5 数值通过；必须有独立向量。
- 有 Room 事务和 `savingLive` ≠ 杀进程/并发/会话原子性通过。
- 有 `ai_practice_record` 数字 ≠ 六 AI 模块统计完整；不同指标也不要求机械相等，但语义必须一致。
- 有 `synced*Ids` ≠ 全量同步成功；上传成功 ≠ 双向同步；入队 ≠ 完成。
- 自定义 JSON 不含 token ≠ Android 系统云备份不含 token。
- 注册了迁移 ≠ 每个物理旧库已升级；当前特定 DB 可理论接管 ≠ 任意无版本库安全。
- 后端路由存在 ≠ Android 页面到 UI 端到端通过；Retrofit 方法存在 ≠ 实际被调用。
- 14 Activity 调用主题入口 ≠ 18 页面、Dialog、自定义 View、字体/横屏/进程恢复通过。
- preview/fallback 只能 `MOCK ONLY`；无真实 provider 时真实 AI 为 `BLOCKED`。
- 历史 18/18、15/15、构建成功或本轮他人报告 ≠ 本架构审计已执行；QA 必须归档本轮原始报告。
- 10 个唯一词和 3 道示例题不得以“完整词库/官方真题库”发布；结构示例可以按其实际来源验收。

### 10.2 建议 QA/修复顺序

1. **先冻结证据基线**：生成最终源码清单/SHA-256、APK 哈希，记录并发修复，不用 Git 假信息。
2. **P0 安全与数据保护**：处理云备份令牌边界；在隔离副本验证 Alembic 各无版本形态；禁止 destructive migration。
3. **P0 核心算法**：修正 FSRS 公式并引入独立参考向量，随后再做四评分、长序列、事务/撤销和时钟测试。
4. **P1 一致性**：统一学习事件与统计口径，补最后 session 原子性、同步错误状态与调度；按范围决定“上传”或真正双向同步。
5. **P1 数据/契约**：补 Room v8 证据与升级矩阵；逐条执行 24 路由 API 测试和 14 个客户端方法的真实联调，明确 10 条无客户端路由的范围。
6. **P2 页面回归**：完成三处颜色修复的定向回归，再执行 8×18、Dialog、自定义 View、状态恢复与可访问性矩阵。
7. **最终发布判定**：真实词库/真题/AI 另行满足真实性与授权门禁；所有 P0/P1 未决项不得被 `NOT TESTED` 或历史结果覆盖。

---

**审计结论**：当前实现具备本地优先、事务评分、条件同步确认、20 表白名单备份和集中主题解析等可复用结构，但核心算法版本兼容、统计事实源、敏感备份边界、无版本数据库接管及端到端证据尚未闭合。建议发布结论保持阻断，待上述最小修复与 QA 本轮证据完成后再复核。

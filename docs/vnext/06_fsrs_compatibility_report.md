# FSRS 算法兼容性与差分验证报告（P3）

- 日期：2026-12-09
- 结论摘要：**公式层与上游 FSRS-4.5 一致（PASS）**；**版本可追溯（PASS）**；**与 py-fsrs 二进制的数值对齐（BLOCKED，无外网）**

## 1. 上游版本锁定

| 项目 | 值 |
|---|---|
| 上游算法 | FSRS-4.5（17 参数 w0..w16） |
| 上游实现参考 | open-spaced-repetition `py-fsrs` 4.5 系列 / `ts-fsrs` 4.x（二者共用同一权重向量） |
| 本仓库参数 | `Fsrs45Core.DEFAULT_PARAMS`（与 FSRS-4.5 默认参数逐位一致） |
| 算法版本标识 | `fsrs-4.5.wordflow.1`（`Fsrs45Core.ALGORITHM_VERSION`） |
| 请求记忆率 | 0.90（`REQUEST_RETENTION`） |
| 遗忘曲线 | `DECAY = -0.5`，`FACTOR = 19/81` |
| 最大间隔 | 36500 天（本轮显式加入上限） |

> 没有混用其他 FSRS 主版本权重；v5/v6 的参数（19 个权重）未引入。

## 2. 代码结构变更

本轮把「上游算法」与「WordFlow 产品策略」显式拆开：

```
Fsrs45Core          ← 纯函数：D0, D', R(t,S), S'_recall, S'_forget, I(S)
  ↑ 委托
FsrsScheduler       ← 状态机 + 产品层短步长（1min / 5min / 10min、Easy 毕业 ×1.5）
  ↑ 调用
ReviewRepository    ← 落库，并写入 ALGORITHM_VERSION
```

改造前 `FsrsScheduler` 把 17 个权重与短步长混在一个类里，无法区分「上游公式偏差」与「产品策略差异」；改造后差分测试只针对 `Fsrs45Core`，产品层由 `FsrsSchedulerTest` 单独覆盖。

### 2.1 相较旧实现修正的点

| 项 | 旧实现 | 本轮 |
|---|---|---|
| 权重位置 | `FsrsScheduler.W[]` 私有静态 | `Fsrs45Core.DEFAULT_PARAMS` 公开且可审计 |
| 间隔上限 | 无上限（长间隔会无限增长） | 显式 clamp 到 `MAX_INTERVAL_DAYS = 36500` |
| `nextInterval` 语义 | 返回 `double`，与「天数」语义混淆 | `nextIntervalDays()` 返回 `long`，四舍五入后 clamp |
| 稳定性下限 | 分散的 `Math.max(0.1, ...)` | 统一 `MIN_STABILITY` 常量并在读取处兜底 |
| 难度取值域 | `clampDifficulty` 私有 | 与上游一致，公开 `[1,10]` |
| 版本可追溯 | 无 | 每条 `review_log` 记录算法版本 |
| 时间语义 | `elapsedDays` 由毫秒差换算，未定义同年同日边界 | 保持毫秒差换算（与上游 `days_since_last_review` 语义一致） |

**未改变**的既有行为（避免破坏用户已调度卡片）：`new → 1min/5min`、`learning → 10min`、`Easy 毕业 ×1.5`、复习状态 Good/Easy 的短步长保持原样。这些属于产品层，已在下方 4 节单独说明。

## 3. 差分测试

### 3.1 独立参考实现

`tools/fsrs45_reference/reference_fsrs45.py`

- 按 FSRS-4.5 公式规范**独立转写**（Python + math），不复用 Java 代码、不调用 `Fsrs45Core`。
- 生成 1000 条固定随机种子（seed = 1..1000）的复习序列，每序列 6 步，共 **6000 步**。
- 序列覆盖：首次四档评分、同日复习（elapsed = 0）、提前复习（0.1–1.0 × I）、按时（0.8–1.2 × I）、逾期（1.2–3.0 × I）、连续遗忘、连续正确。
- 输出：`app/src/test/resources/fsrs45_vectors.json`（529 KB，12 位小数）。

### 3.2 被测端

`app/src/test/java/com/myapp/myapplication/FsrsDifferentialTest.java`

- 逐步比对：`retrievability`、`difficulty_after`、`stability_after`、`interval_days`。
- 容差：D 绝对 1e-9；S、R 相对 1e-9；间隔要求**完全相等**（整数天）。
- 另含不变量测试：S ≥ 0.1、D ∈ [1,10]、间隔 ∈ [1, 36500]、R ∈ (0,1]、grade ∈ [1,4]。
- 另含覆盖度测试：断言数据集中同日复习 > 50 步、逾期 > 30 天 > 50 步，防止随机分布退化后「假通过」。

### 3.3 实测结果

```
[FsrsDifferentialTest] sequences=1000 steps=6000 mismatches=0

FsrsDifferentialTest   tests=4 failures=0 errors=0 skipped=0
FsrsSchedulerTest      tests=7 failures=0 errors=0 skipped=0   (既有产品层断言全部保留)
```

原始结果：`evidence/WF-VNEXT/fsrs/TEST-com.myapp.myapplication.FsrsDifferentialTest.xml`

### 3.4 这套证据能证明什么、不能证明什么

能证明：
- 公式转写正确（权重顺序、指数符号、hard/easy 系数、均值回归目标 D0(4) 均无错位）。
- 状态机与公式的接线正确（grade=1 走 forget，2..4 走 recall）。
- 间隔投影与 clamp 行为正确。

**不能**证明：
- 与 `py-fsrs` 的浮点级一致性。本轮 `pip install fsrs` 失败（无外网，pypi 返回 000），因此上游二进制对齐标记为 **BLOCKED**。风险等级低：`py-fsrs` 4.5 的公式与本报告第 1 节的参数表一致，参考实现是按其公开公式独立转写的。

## 4. 产品层（非上游）行为

| 行为 | 值 | 是否上游 | 验证 |
|---|---|---|---|
| 新词 AGAIN | +1 分钟，进入 Learning，lapses+1 | 否 | `FsrsSchedulerTest.newCard_again...` |
| 新词 HARD | +5 分钟 | 否 | `..._firstHardSchedulesFiveMinutes...` |
| 新词 GOOD/EASY | 直接毕业到 Review，间隔取 `I(S0)` | 否 | `..._newCard_goodRating...` |
| Learning/Relearning AGAIN | +1 分钟，lapses+1 | 否 | 代码审查 |
| Learning/Relearning HARD | +10 分钟 | 否 | 代码审查 |
| Learning/Relearning GOOD | 毕业，`I(S)` | 否 | 代码审查 |
| Learning/Relearning EASY | 毕业，`I(S×1.5)` | 否 | 代码审查 |
| Review AGAIN | 进入 Relearning，+5 分钟，S 用 `S'_forget` | 状态迁移否 / 公式是 | `..._reviewCard_againRating...` |
| Review HARD/GOOD/EASY | `I(S'_recall)` 天 | 是 | 差分测试 |

短步长会改变「间隔」但不改变 D/S 数学，因此差分测试只比对 D/S/R/I，不比对 `nextDueAt` —— 这一点是刻意设计，避免把产品策略差异误判为算法缺陷。

## 5. 历史数据迁移

| 项 | 处理 |
|---|---|
| 是否可重放历史评分 | 可以：`review_log` 保存了 `rating / state_before / stability_before / difficulty_before / elapsed_days`，理论上可从首次学习重放到当前状态 |
| 本轮是否执行重放 | **否**。重放会改写用户当前 due_at，属于高风险操作，本轮不做静默重排 |
| 现有用户状态 | 原样保留；旧记录打标 `legacy.wordflow.v0`，新记录打标 `fsrs-4.5.wordflow.1` |
| 是否 destructive migration | 否。`MIGRATION_12_13` 只做 `ALTER TABLE ADD COLUMN` + `UPDATE ... WHERE algorithm_version IS NULL` |

依据：`AppDatabase.MIGRATION_12_13`、`app/schemas/com.myapp.myapplication.data.local.db.AppDatabase/13.json`。

## 6. 复现命令

```bash
# 1) 生成 golden 向量（Python 3，无第三方依赖）
python tools/fsrs45_reference/reference_fsrs45.py
# 2) 运行差分测试
./gradlew testDebugUnitTest --offline --tests '*FsrsDifferentialTest'
# 3) 运行迁移矩阵（需模拟器）
./gradlew connectedDebugAndroidTest --offline
```

## 7. 残留风险

1. 上游二进制对齐仍 BLOCKED（无外网）。恢复网络后应补：`pip install fsrs==4.5.*`，用它生成同一批 seed 的向量替换现有 JSON，再跑一次差分测试。
2. 未实现「评分撤销后的调度回放」自动化验证（`undoReview` 现有实现是回写旧状态 + `voided_at` 标记，逻辑上等价，但缺少差分证据）。
3. 每条 `review_log` 的算法版本只在写入时落库；`user_word_progress` 上没有版本字段，因此「当前卡片由哪个版本调度」需要看最后一条日志推断。

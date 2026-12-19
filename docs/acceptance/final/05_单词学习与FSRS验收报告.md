# 05 单词学习与 FSRS 复习验收报告

## 1. 实现事实（静态可复核）

- `core/fsrs/Fsrs45Core.java`：FSRS-4.5 公式 + 项目标定的 17 维权重（w0..w16），无 Android 依赖，可在 JVM 上做差分测试。
- `core/fsrs/FsrsScheduler.java`：`Rating{Again=1, Hard=2, Good=3, Easy=4}`，输出 `nextState / nextDifficulty / nextStability / nextReps / nextLapses / elapsedDays / scheduledDays / nextDueAt`，并带 `EASY_GRADUATION_MULTIPLIER=1.5`。
- 版本：`ALGORITHM_VERSION` 写入每条 `review_log`，Room v14；`FsrsDifferentialTest`（4 项）用 1000 条序列 / 6000 步与独立参考实现比对，零差异；`FsrsSchedulerTest`（9 项）覆盖四档评分、遗忘后重学、重复点击防护等。
- 队列：首页 Learn/Review 计数、词库筛选、统计页均由 Room 查询驱动，非静态假数据。

## 2. 重要口径（必须如实告知）

1. 这是 **WordFlow 标定的 FSRS 变体**，不是上游默认参数的数值替身。源码注释写明："weights are NOT the upstream default vector"。
2. 与 `py-fsrs` 上游二进制的逐位对齐**仍未完成**（历史记录里一直是 BLOCKED）。本轮也没有做。
3. 长序列、跨时区、跨天边界只做了单元级覆盖，没有真机跨天实测。

## 3. 逐项判定（18 项，全部 BLOCKED）

| 项 | 状态 | 缺什么 |
|---|---|---|
| 新词学习 / 复习 / 词书切换 | BLOCKED | 设备 |
| 单词详情（音标、英/美发音、中英释义、例句、搭配） | BLOCKED | 设备；数据字段齐全 |
| 收藏 / 生词本 / 熟词 / 曾遗忘 / 已掌握 | BLOCKED | 设备；DAO 存在 |
| 今日待学 / 待复习 / 每日计划 | BLOCKED | 设备；`learning_plan` + 计数查询存在 |
| Again/Hard/Good/Easy 落库与下次复习日期 | BLOCKED | 设备；公式与写库路径存在 |
| 难度/稳定性更新 | BLOCKED | 同上 |
| 遗忘后重新学习 | BLOCKED | 同上 |
| 重复点击防护 | BLOCKED | 代码有防抖，未实测 |
| 跨天 / 时区 / 日期边界 | BLOCKED | 有 `DayKeys`/`DayKeysTest`（4 项），未真机 |
| 单词与短语独立进度 | PARTIAL→BLOCKED | 短语有独立 FSRS 卡（`repo.keepPhrase`），未实测 |
| 数据库持久化 / 重启一致 | BLOCKED | 需冷启动对比 |
| 首页数量 = 词库数量 = 实际队列 = 统计 | BLOCKED | 需四页对照 |

> 矩阵中 M6 全部记为 BLOCKED，不因"有测试"就记为 PASS——测试验证的是调度数学，不是"用户点下去真的进了队列"。

## 4. 可复跑证据

```
./gradlew.bat :app:testDebugUnitTest --offline
```
结果文件：`evidence/tests/TEST-com.myapp.myapplication.FsrsSchedulerTest.xml`（9 项）、`...FsrsDifferentialTest.xml`（4 项），本轮全绿。

## 5. 建议

- 设备可用后，第一优先跑"学 6 个新词 → 四档评分 → 查 nextDueAt → 冷启动复查"这一条闭环，它是第 14 条验收标准（学习进度与统计一致）的唯一证明方式。
- 若要宣称"标准 FSRS"，必须先完成 py-fsrs 对齐；否则继续用"WordFlow FSRS 变体"的表述。
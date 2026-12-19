# 架构变更说明（WF-VNEXT 本轮）

- 日期：2026-12-09
- 原则：**不引入新框架、不改动既有导航与业务分层**，只做「把混在一起的东西拆开」和「把缺失的可追溯字段补上」。

---

## 1. FSRS 分层：公式 / 产品策略解耦

### 变更前

`core/fsrs/FsrsScheduler.java` 一个类里同时包含：

- FSRS 遗忘曲线与稳定度公式；
- 难度更新、均值回归、阻尼；
- 产品自定义短步长（1 / 5 / 10 分钟）；
- 「Easy 后立即毕业」这类产品策略；
- 间隔四舍五入与上限。

后果：算法偏差与产品选择无法区分，做差分测试时任何一个数值不一致都无从归因。

### 变更后

```
        ┌──────────────────────────────────────────┐
        │  Fsrs45Core (纯函数, 无 Android 依赖)      │
        │  17 个权重 · 遗忘曲线 · 难度更新 · 稳定度   │
        │  增长/衰减 · 间隔投影 · MAX_INTERVAL_DAYS  │
        └───────────────┬──────────────────────────┘
                        │ 被调用（只算数学，不读库不读 SharedPreferences）
        ┌───────────────▼──────────────────────────┐
        │  FsrsScheduler (调度器, 保留原有公开 API)   │
        │  状态机：New/Learning/Review/Relearning    │
        │  产品策略：SHORT_STEP_* · EASY_GRADUATE_*  │
        │  算法版本常量：ALGORITHM_VERSION           │
        └───────────────┬──────────────────────────┘
                        │
        ┌───────────────▼──────────────────────────┐
        │  ReviewRepository → review_log (v13)      │
        │  写入 algorithm_version 可追溯             │
        └──────────────────────────────────────────┘
```

关键点：

- `FsrsScheduler` 的**公开方法签名未变**，调用方（`ReviewRepository`、ViewModel、测试）无需改动，避免回归面扩散。
- 产品短步长被命名为显式常量，并在报告中单独标注「非上游值」，因此差分测试只对公式层要求严格相等。
- 新增 `MAX_INTERVAL_DAYS = 36500`；原实现无上限，极端参数下可能算出超长时间间隔。

---

## 2. 数据模型：review_log 增加算法版本（Room v12 → v13）

### 变更

```sql
ALTER TABLE review_log ADD COLUMN algorithm_version TEXT
```

- 历史行回填 `legacy.wordflow.v0`（迁移内 UPDATE，不改动任何既有字段）。
- 新行写入 `fsrs-4.5.wordflow.1`。
- **非 destructive**：无 DROP、无重建表、无默认清空。

### 为什么必须做

1. 用户升级后，旧日志与新日志的间隔语义不同；没有版本字段就无法解释「这条为什么 10 分钟、那条为什么 3 天」。
2. 后续若切换到上游 py-fsrs 的完整参数集，需要能按版本区分哪些日志可参与重放（P3.4 历史数据迁移的前置条件）。
3. 评分撤销（`voided_at`）与算法版本组合，才能重建任一时刻的记忆状态。

### 迁移路径

`MIGRATION_12_13` 加入 `AppDatabase` 的迁移链，`RoomUpgradeMatrixTest` 的参数化范围从 `1..11` 扩到 `1..12`，共 **12 条路径**全部通过（`evidence/WF-VNEXT/android/instrumented-full-suite.xml`）。

---

## 3. 主题对比度：从「人工挑色」变为「可复算的流水线」

### 变更前

八套主题的语义 token 靠手写 hex，缺少对比度校验；已知清新浅色、樱花粉暖两组强调文字仅 2.43:1 / 2.53:1。

### 变更后

```
theme_palettes.xml  ──►  tools/theme_contrast/audit.py
   (真实 token)            │ 解析 XML，按角色配对
                           │ WCAG 相对亮度公式
                           ├─► 报告：docs/acceptance/evidence/WF-VNEXT/ui/theme-token-contrast.csv
                           └─► --fix：只在 HSL 明度轴上求解，保色相/饱和度
                                 │
                                 ▼
                         回写 theme_palettes.xml（37 个 token）
                                 │
                                 ▼
                    ThemeContrastTest（JVM，解析真实 XML 守卫）
```

设计约束（有意为之）：

- **不改色相**：改色只动明度，保证八套主题的视觉识别度不被抹平。
- **填充按钮不反色**：`on_primary` 恒为白字，改为压暗 `primary` 底色而不是把文字翻黑——否则全 App 的主按钮观感会变。
- **阈值分级**：正文 4.5:1；渐变末端与装饰性元素按 3:1。

---

## 4. 测试基础设施变更

| 变更 | 原因 |
|---|---|
| 新增 `FsrsDifferentialTest` + 6000 步 golden 向量 | 用**独立转写**的 Python 参考实现产生期望值，避免「自己算自己」 |
| 新增 `ThemeContrastTest` | 让对比度问题在 CI 阶段暴露，而不是靠人眼看截图 |
| `HomeFragmentAnimationTest` 内固定 `animator_duration_scale` | 原测试隐式依赖设备动画缩放为 0，换设备即假失败；固定并还原，不加 `@Ignore` |
| `ReviewPersistenceTest` 迁移链补 `MIGRATION_12_13` | 版本升级后必须同步 |
| `RoomUpgradeMatrixTest` fixture 修正 | v12 已自带正确 `total_words`，旧 fixture 强塞 500 会覆盖 |

---

## 5. 未变更（有意保持）

- 导航图与 Fragment 结构：无改动。
- 八套主题数量与命名：无删减。
- 后端 API 契约、路由数量（24 条）：无改动。
- Gradle / 依赖版本：**未升级任何依赖**，避免「大范围升级 + 业务重构」同时进行。
- 权限清单：无新增权限。

---

## 6. 遗留架构债（明确记录，未在本轮处理）

| 债务 | 影响 | 建议 |
|---|---|---|
| `user_settings` 里 `client_token` 与学习设置同表 | 系统备份只能整库排除（学习数据也失去系统备份能力），只能依赖 JSON 导出 | 迁移到 EncryptedSharedPreferences 或独立库，之后可放开数据库系统备份 |
| 预置资源以 Java 代码硬编码（`VocabularySeedData` / `ExamSeedData`） | 每加一个词都要改代码、重新编译，无法增量导入 | 改为 assets 下 JSON + 导入工具，与 P1.3 导入流程统一 |
| 试卷来源枚举缺 `USER_IMPORTED` / `OPEN_LICENSED` / `AI_GENERATED` | 无法正确标注来源，P2.1 无法验收 | 先补枚举与 DB 列，再谈内容 |
| 无统一学习事件表 | 单词/考试/AI/口语各自的完成状态无法聚合，P6 联动无数据基础 | 复用现有记录派生视图，避免新建重复统计系统 |

# 性能与工程质量报告（P9）

- 日期：2026-12-09
- 设备：`Medium_Phone` AVD，**API 37**，Debug 构建（`assembleDebug`，`optimization.enable = false`）
- 说明：Debug 包的耗时不能代表 Release 性能；本轮没有 Release 构建的设备侧测量。

## 1. Lint 结果与分类治理

| 指标 | 本轮开始 | 本轮结束 |
|---|---:|---:|
| Error | 0 | **0** |
| Warning | 367 | **360** |
| 安全类（`*Permission*` / `Exported*` / `HardcodedDebugMode` / `TrustAllX509`…） | 0 | **0** |

按风险分类（360 条）：

| 类别 | 规则 | 条数 | 风险判断 |
|---|---|---:|---|
| 国际化/可维护 | `HardcodedText` | 196 | 布局里写死中文。功能无风险；但会让多语言与文案统一无法做。修复成本高（196 处），需批量迁移到 `strings.xml` |
| 国际化/可维护 | `SetTextI18n` | 64 | 代码里拼接字符串。同上 |
| 资源卫生 | `UnusedResources` | 35 | 可能是真死资源，也可能是动态引用（`getIdentifier`）。**不能批量删**，需逐项确认 |
| 性能 | `Overdraw` | 16 | 背景重叠绘制。视觉层问题，影响帧率 |
| 可访问性/UX | `Autofill` | 12 | 缺 `autofillHints` |
| 表单 UX | `TextFields` | 8 | 缺 `inputType` / `imeOptions` |
| 兼容性 | `ObsoleteSdkInt` | 7 | `minSdk 26` 下的死分支；**安全可清理**，本轮未做（纯清理，无功能收益） |
| 依赖 | `NewerVersionAvailable` / `GradleDependency` | 6 | **BLOCKED**：离线无依赖源 |
| 风格一致性 | `ButtonStyle` | 5 | 按钮样式未统一到主题 |
| 性能 | `NotifyDataSetChanged` | 3 | `RecyclerView` 全量刷新 |
| 性能/兼容 | `InflateParams` / `DrawAllocation` / `UseCompatLoadingForDrawables` / `DisableBaselineAlignment` / `UselessParent` / `ViewConstructor` / `UseSwitchCompatOrMaterialCode` / `SwitchIntDef` | 8 | 逐项小问题 |

### 本轮实际修复

| 规则 | 修复内容 | 验证 |
|---|---|---|
| `DefaultLocale` | `AIRepository` 用 `toLowerCase()` 归一化英文单词 → 改为 `Locale.ROOT`。原实现会让土耳其语环境下 `I` 变成 `ı`，导致同一单词被存成两个词条 | Lint 复跑：该规则 0 条 |
| `SmallSp` | 6 处 `10sp` 文本提升到 `11sp`（签到日历、日历单元格、我的页脚注、主题卡片）。10sp 低于可访问性下限 | Lint 复跑：该规则 0 条；首页截图复核无裁切（`evidence/WF-VNEXT/ui/home-tech-final.png`） |

**没有做**：全局关闭 Lint、降低检查等级、批量 `@SuppressLint`、修改 baseline、批量删除资源。这几项本轮一条都没用。

## 2. 启动与运行实测

| 指标 | 值 | 方法 |
|---|---|---|
| 冷启动（Home 可见） | **1456 ms** | `adb shell am start -W -n .../.MainActivity`，Debug 包，`TotalTime` |
| 首页 inflate + 主题应用 | 未单独埋点 | — |
| 词库加载（10 词） | 无意义 | 数据量过小 |
| 词库搜索 / 分页（真实规模） | **未测** | 无 ≥4500 词数据集 |
| FSRS 到期查询 | 未单独埋点 | 依赖 `index_user_word_progress_pack_id_due_at` 索引，索引存在 |
| 试卷加载 | 未单独埋点 | 数据量 3 题，无意义 |
| 主题切换 | 未单独埋点 | — |

1456 ms 对 Debug 包属于正常范围，但没有 Release 对照，**不能**据此判断「性能达标」。G14 判 PARTIAL。

## 3. 静态风险排查（代码层）

| 检查项 | 结果 |
|---|---|
| 主线程数据库操作 | 未发现新增；本次改动的写库路径走 `AppExecutors.diskIO()` |
| 主线程网络请求 | 未发现新增 |
| 音频资源未释放 | 无音频功能，不适用 |
| Activity/Fragment 泄漏 | `HomeFragmentAnimationTest` 覆盖了「脉冲动画进行中销毁 Fragment」的生命周期回归，本轮通过 |
| 页面销毁后更新 UI | 同上，测试断言销毁后不再启动回落动画 |
| 重复后台任务 | `CheckInReminderWorker` 已用唯一 `WorkRequest` 命名，本轮未改 |

## 4. 后端稳定性

`pytest` 20 项全通过（`evidence/WF-VNEXT/backend/pytest.txt`），覆盖：

- 健康检查与启动
- `AI Provider` mock 路径与 `is_preview` 契约
- 试卷接口
- 同步与统计
- Alembic SQLite 启动接管（新库初始化 / 旧库升级 / 无版本表接管 / 已知 head / 未知结构拒绝）

**未测**：PostgreSQL（项目只声明 SQLite，未引入 PG 依赖，不做假声明）。

## 5. 结论

| 验收项 | 结论 |
|---|---|
| Lint 无阻塞错误 | PASS（0 error） |
| Lint 分类治理 | PASS（本文分类 + 2 类实际修复） |
| 无安全类 Lint 警告 | PASS |
| 性能达标（G14） | PARTIAL（只有 Debug 冷启动一个数字） |
| 后端稳定性 | PASS（SQLite） |

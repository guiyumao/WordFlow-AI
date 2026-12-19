# WordFlow AI V1.0 全局功能验收 · 最终报告

- 报告日期：2026-12-10，时区 Asia/Shanghai。
- 验收对象：当前工作区源码与设备实测结果，非设计目标或计划。
- 范围基线：[工程基线](00_project_baseline.md)；需求清单：[需求追踪矩阵](01_requirement_traceability.md)；执行方法：[测试计划](02_test_plan.md)；风险来源：[架构风险审计](02b_architecture_risk_audit.md)；缺陷回归：[优先缺陷回归](16_regression_report.md)。
- 证据根目录：`docs/acceptance/evidence/WF-20261208-global/`（首轮全量）、`WF-20261210-current/`（当前源码复核）、`WF-VNEXT/`（主题色值复核）。

## 一、总体结论

> **部分通过，需要继续完善。**

当前工程在**构建、自动化测试、数据库迁移、主题渲染、本地持久化**方面已有可复现的真实证据，且首轮发现的高危缺陷（成就不落库、主题恢复默认失效、冷启动跟随系统失效、AI 页面属性色崩溃、首页动画销毁后 NPE、FSRS 数值自证、Alembic 无版本表重复迁移、Lint 34 错误、令牌进入系统备份）均已修复并回归。

但以下发布门禁**未满足**，因此**不能宣布完整通过**：

1. **真实 AI 调用未发生**：`LLM_API_KEY` 未配置，真实模型调用 0/30，全部 AI 结果为 preview/mock。
2. **真实学习内容资源缺失**：10 个唯一单词、2 套 AI 结构示例练习共 3 道题、0 套官方真题。
3. **E2E-01..12 全闭环未执行完毕**：仅有模块级与片段级设备用例。
4. **音素级口语评分、完整双向同步为 MISSING**。
5. **性能矩阵、可访问性交互、生产安全门禁未完成**。
6. **FSRS 是 WordFlow 变体**，不是上游默认 FSRS-4.5 数值兼容实现，不得按"完整兼容"对外宣称。

本报告不计算"全项目通过率"作为单一乐观数字；按用户约定，MOCK ONLY / BLOCKED / MISSING 不计入真实通过。

## 二、关键门禁判定

| 门禁 | 判定 | 依据 |
| --- | --- | --- |
| Debug / Release / R8 构建 | PASS | Gradle 全任务 BUILD SUCCESSFUL，Release unsigned APK 有哈希 |
| Java 单元测试 | PASS | 116/116，fail 0 / error 0 / skip 0 |
| 设备仪器化测试 | PASS（当前源码范围） | 53/53 OK，含迁移矩阵与动画生命周期 |
| FastAPI 测试 | PASS | pytest 20/20 |
| 后端路由契约 | PASS（契约层） | 24/24 返回 200；AI 路由 `is_preview=true` |
| Room 迁移与数据保留 | PASS（v1→v14 隔离矩阵） | v12→v14、v13→v14 等设备日志；无删库 |
| 八主题静态页面覆盖 | PARTIAL | 8×25=200 截图；试卷详情页当时无入口，8 格 MISSING_VIEW |
| 主题令牌对比度 | PARTIAL | 最新 104/104 令牌对 PASS，源码强调色已更新；改色后未单独重跑全主题截图 |
| 真实 AI | FAIL（门禁未满足） | 0/30 真实调用，无密钥，无真实模型异常预算测试 |
| 真实词库与官方真题 | FAIL（门禁未满足） | 10 词 / 2 套示例 / 3 题 / 0 官方 |
| E2E 全闭环 | FAIL（门禁未满足） | 12 条中 0 条完成全路径 |
| 性能与可访问性交互 | NOT TESTED | 无启动耗时、帧率、内存、TalkBack、横竖屏实测 |
| 生产安全 | PARTIAL | 令牌已排除备份、Lint 0 error；cleartext/CORS/认证未验 |

## 三、P0–P14 功能验收总表

| 阶段 | 范围 | 结论 | 关键事实 |
| --- | --- | --- | --- |
| P0 | 工程基线与需求追踪 | PARTIAL | 基线、97 条追踪、测试计划、风险审计已建立；追踪矩阵状态列仍为旧基线，已安排同步 |
| P1 | 启动、五栏导航、全局交互 | PARTIAL | 页面可达与返回栈有片段级设备用例；14 Activity 的配置变更/进程死亡全矩阵未跑 |
| P2 | 词库、搜索、生词、分类、导入导出 | PARTIAL | 词包切换/搜索/详情/生词有实现；10 词不足以验证完整词库；独立词汇导出 MISSING |
| P3 | FSRS 真实性、四评分、边界、撤销 | PARTIAL | 独立向量核对通过，四评分与非法评分拒绝测试通过；上游数值兼容不成立 |
| P4 | 真题、导入、答题、专项、模考、错题、解析 | PARTIAL | 试卷详情页与逐题练习设备实测通过；仅示例卷，无官方真题；部分专项路径未测 |
| P5 | AI Provider 与真实调用 | MOCK ONLY | 24 路由契约可跑；真实调用 0/30；provider 失败码在 FastAPI 单测覆盖 |
| P6 | 故事/对话/口语/OCR/写作/阅读 | MOCK ONLY | 六模块均有 UI 与后端 preview；音素级评分 MISSING；真机 TTS/ASR 链路未验 |
| P7 | 签到、计划、成就、提醒 | PARTIAL | 成就落库、签到日历、WorkManager 提醒已实现并回归；统计口径跨模块历史目标仍待核对 |
| P8 | 八主题与全页面覆盖、状态恢复 | PARTIAL | 八主题 25 页 200 截图；恢复默认/跟随系统/旧主题迁移实测；弹窗通知横屏 TalkBack 未覆盖 |
| P9 | Room、离线、同步、备份恢复 | PARTIAL | v1–v14 迁移矩阵、JSON 备份恢复、旧主题迁移实测；双向同步 MISSING |
| P10 | FastAPI 全路由与联调 | PARTIAL | 24/24 契约 200；Android 仅使用其中 14 个 Retrofit 方法，其余无端到端联调 |
| P11 | E2E-01..12 业务闭环 | FAIL | 无一条完成全路径，见第七节 |
| P12 | 安全、性能、稳定性 | PARTIAL | Lint 0 error、令牌排除备份；性能矩阵与生产安全未验 |
| P13 | 构建与自动化测试 | PASS | 构建、116 单测、53 仪器测试、20 pytest、Lint 0 error 全部可复现 |
| P14 | 缺陷登记、修复、回归 | PARTIAL | 首轮高危缺陷已修复回归；本轮结论与剩余项见 [剩余任务](18_remaining_tasks.md) |

## 四、分层验收证据

### 4.1 Android 构建与测试

执行命令：

```
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestJavaWithJavac
```

结果 `BUILD SUCCESSFUL`。当前源码复核数据：

| 指标 | 结果 | 证据 |
| --- | --- | --- |
| Java 单测 | 116/116，fail 0 / error 0 / skip 0 | `app/build/test-results/testDebugUnitTest/TEST-*.xml`（14 个 XML 汇总 116） |
| 仪器化测试 | OK (53 tests)，Time 9.543s | [instrumentation-all-final.txt](evidence/WF-20261210-current/android/instrumentation-all-final.txt) |
| Lint | 0 errors / 403 warnings | 首轮 34 errors 已修复，见 [回归报告](16_regression_report.md) |
| Debug APK SHA-256 | `1079678bb5af3ed738f5178bfcbdbb7835f63c97cfb247af1cae36f9ee094435` | 当前构建 |
| Release unsigned SHA-256 | `ba4f8b3df4864e4bdac6b7994d3e59ae8aad6affd5c9c02b268d81c299d5f2a6` | 当前构建 |
| androidTest APK SHA-256 | `12c139b4576983ef3a0fd329b78028320db39b0c8831ec73a890f7bf7651a733` | 当前构建 |

53 项仪器测试含 `RoomUpgradeMatrixTest` 的 `v12 to v14`、`v13 to v14` 升级路径，以及 `HomeFragmentAnimationTest`（首页脉冲动画中销毁 Fragment 不崩溃、不二次动画）。

### 4.2 FastAPI

- pytest：**20 passed, 29 warnings in 4.55s**。
- 24 路由隔离契约冒烟：24/24 返回 200、code 0；`/ai/stories`、`/ai/context`、`/ai/conversations`、`/ai/conversations/{id}/messages`、`/ai/speaking/analyze`、`/ai/writing/correct`、`/ai/reading/generate`、`/ai/ocr/analyze`、`/ai/exam/explain` 均带 `is_preview=true`。证据：[contract-24-regression.json](evidence/WF-20261208-global/backend/contract-24-regression.json)。
- Alembic 无版本表接管：空库、0001 无版本、head 无版本、未知结构四种场景通过；head 结构无差异时 stamp head，仅缺 `voided_at` 时 stamp 0002 后升级，未知结构拒绝接管。
- provider 超时、非法 JSON、非法 schema 的稳定错误码由 FastAPI 单测覆盖，但**未对真实模型发起调用**。

### 4.3 AI 真实性

结论：**MOCK ONLY**。

- `LLM_API_KEY` 未配置，真实调用预算使用 **0/30**，不购买加量包、不发起未经授权付费调用。
- 所有 AI 响应在后端与 Android DTO 上均带结构化 `is_preview`，UI 明示预览状态；`/ai/context` 与 `/ai/exam/explain` 的预览契约已回归。
- 配置模拟模型后请求不会命中预览缓存；该行为只证明缓存隔离，不证明真实模型可用。
- 因此 AI 故事、对话、口语、OCR、写作、阅读六模块的"生成质量、真实异常、真实预算"均不可标 PASS。

### 4.4 FSRS

结论：**PARTIAL，WordFlow 变体**。

- 独立 Python 向量核对首评与复习各四评分，Hard 首评难度参考值 `6.508547223894037`，旧断言 `7.7418` 来自实现自身，已废弃。
- 当前核心公式：指数首评难度 `w4 - expm1(w5*(grade-1))`，后续难度以 `D0(4)` 为均值回归目标；学习/重学短步长保留为产品策略。
- `Rating.fromInt()` 对非法评分（0、5）抛异常，不再静默降为 GOOD。
- 上游 FSRS-4.5 定义为线性首评难度与 `w4` 均值回归，FSRS-5 另有难度阻尼与同日稳定性更新。当前实现**不是**上游默认参数的 drop-in 兼容，长期序列差分与上游数值兼容仍是开放门禁。证据：[独立向量](evidence/WF-20261208-global/data/fsrs45-independent-vectors.json)。

### 4.5 真题与词库真实性

结论：**FAIL（资源门禁未满足）**。审计结果：[room-content-audit-after-cleanup.json](evidence/WF-20261208-global/data/room-content-audit-after-cleanup.json)。

| 资源 | 实际数量 | 说明 |
| --- | --- | --- |
| 唯一单词 | 10 | 6 个词包声明，22 条 pack_word 关联；无 assets/raw 完整词库 |
| 词包 | 6 | ACADEMIC/CET4/CET6/DAILY/KAOYAN_1/KAOYAN_2 |
| 练习卷 | 2 | 均为 `AI_PRACTICE` 结构示例，共 3 题，答案状态 `PRACTICE_KEY` |
| 官方真题 | 0 | 无已核实授权的官方真题 |
| 学习事件样本 | 0 | 审计库中 valid rating events 为 0，统计口径无法用真实事件验证 |

示例卷已在 UI 明确标注来源与练习参考答案状态，不存在冒充官方真题的行为；但"真实、完整、来源可核验的真题库"这一需求本身未满足。

### 4.6 数据库、迁移与备份

- Room 当前版本 v14；API 37 模拟器以生产 `AppDatabase` 迁移注册，独立打开历史版本临时库逐级升级，v1–v14 路径通过，数据保留、外键与最终结构一致。
- v11→v12 依据 `pack_word` 修正 `total_words` 冗余字段，词包数量从 500 修正为 1（示例库），关联未被删除。
- `AchievementDao` 由 `@Upsert` 改为按 `achievement_code` 更新、未命中再插入，修复自增主键与唯一索引冲突导致的静默失败；已解锁成就不回收，`unlockedAt` 保留。
- 手动 JSON 备份/恢复实测：主题、跟随系统、动画、触感、减少动效、透明度、字号、行距、签到提醒均可恢复；连接地址与令牌不导出；错误偏好与损坏表在写入前拒绝；Room 与 SharedPreferences 分步写入并有失败提示。
- 系统自动备份规则（Android 12+ 云备份与设备迁移）排除含令牌的 Room 数据库及 WAL/SHM。**运行时实际备份内容验证仍待做**。
- Room v8 早期导出快照在当前 schema 目录缺失，属于证据缺口。

### 4.7 主题与视觉

- 八套主题：深蓝科技、清新浅色、森林绿意、樱花粉暖、极简灰白、护眼墨绿、暖色纸质、梦幻紫渐变。
- 覆盖矩阵：8 主题 × 25 个页面/状态 = 200 张截图。详见第八节。
- 已修复：真题列表绘制时误用整套 styleable 索引导致的 `Resources.NotFoundException`；恢复默认失败；冷启动跟随系统失效；follow=true 下应用具体主题被旧 View state 回写；AI 页面 `getColor(R.attr...)` 崩溃；首页动画销毁后 NPE。
- 对比度：早期证据显示清新浅色与樱花粉暖强调色在卡片上约 2.43:1、2.53:1。最新 [theme-token-contrast.csv](evidence/WF-VNEXT/ui/theme-token-contrast.csv) 显示 104/104 令牌对 PASS，源码 `t_light_accent=#047D93`、`t_sakura_accent=#9647DE` 已落盘。**但改色后未单独重跑全主题截图回归**，因此该项为 PARTIAL 而非 PASS。
- 动态背景、玻璃质感、动画开关、振动开关、减少动态效果、字号/行距均已实现并有偏好持久化；页面不可见暂停动画已有防护。

### 4.8 E2E、安全与性能

- E2E：12 条业务闭环均无完整路径证据，详见第七节。
- 安全：Lint 0 errors；CAMERA 声明为可选硬件；令牌不进入备份与 JSON 导出；未发现硬编码密钥。**生产环境 cleartext、CORS、认证与密钥管理未验**。
- 性能：无启动耗时、内存峰值、帧率、耗电实测；仅有动画生命周期与 R8 构建证据。

## 五、真实数据审计结论

审计不是抽样推断，而是对隔离审计库的直接查询：

- 词库：**不完整**。10 个唯一词无法支撑"六大体系完整词库"的产品承诺。
- 真题：**无官方资源**。仅 2 套结构示例、3 道题，来源标记诚实。
- AI：**0 次真实调用**，所有内容 preview/mock。
- 学习统计：审计库无有效评分事件，首页/统计数字在当前数据集下均为 0；统计实现已排除已撤销评分与 story 事件，但跨模块历史目标口径仍需真实事件验证。
- 结论：产品当前是**功能骨架 + 真实本地链路**，不是"已填充真实内容的学习产品"。

## 六、缺陷统计与状态

首轮高危缺陷共 9 类，全部修复并回归：

| 缺陷 | 状态 | 回归证据 |
| --- | --- | --- |
| 成就状态不落库 | CLOSED | 签到弹层与成就列表一致 |
| 日期详情弹窗双层背景/按钮样式 | CLOSED | 透明 window + 单层圆角卡 |
| 恢复默认只重置部分偏好 | CLOSED | 仪器化回归 + 冷启动复核 |
| 冷启动跟随系统失效 | CLOSED | ThemeNightModeInstallTest |
| follow=true 应用主题被回写 | CLOSED | 真实点击卡片与应用按钮测试 |
| AI 页面属性色崩溃 | CLOSED | 对话/故事/阅读反馈分支回归 |
| 首页动画销毁后 NPE | CLOSED | HomeFragmentAnimationTest，53/53 |
| FSRS 数值自证与非法评分 | CLOSED（变体保留） | 独立向量 + 非法评分拒绝测试 |
| Alembic 无版本表重复迁移 | CLOSED | 四场景 pytest |
| Lint 34 errors | CLOSED | 0 errors / 403 warnings |
| 系统备份含令牌 | CLOSED（静态规则） | 规则文件 + JSON 导出验证 |
| 主题强调色对比度不足 | PARTIAL | 104/104 令牌 PASS，改色后截图回归待做 |

开放缺陷与缺口见 [剩余任务](18_remaining_tasks.md)，本轮没有把任何未验证项标为完成。

## 七、E2E-01..12 状态

| 编号 | 闭环目标 | 状态 | 差距 |
| --- | --- | --- | --- |
| E2E-01 | 全新安装 → 冷启动 → 五栏 → 二级页面 → 离线 | PARTIAL | 页面可达与返回栈有片段用例；18 页面全遍历与飞行模式重走未跑 |
| E2E-02 | 词汇导入 → 搜索筛选 → 详情 → 生词分类 → 重启 → 导出回导 | PARTIAL | 导入/搜索/详情/生词有实现；10 词数据不足；独立导出 MISSING |
| E2E-03 | 计划 → 新卡 → 四评分 → 日志 → 撤销 → 杀进程 → 到期 | PARTIAL | FSRS 与撤销有单测；全链路含杀进程恢复未跑 |
| E2E-04 | 学习/考试/AI 数据 → 首页统计 → 签到 → 成就 → 提醒 | PARTIAL | 签到成就日历与提醒已实测；统计数字无真实事件数据，通知点击链路未闭环 |
| E2E-05 | 整卷/随机/专项 → 作答 → 中断恢复 → 交卷 → 错题 → 解析 | PARTIAL | 试卷详情与逐题练习设备实测；随机/专项与解析全链路未跑 |
| E2E-06 | JSON/PDF/DOCX 导入 → 确认 → 新卷作答 → 损坏/超大 | PARTIAL | FastAPI 文档预览与答案状态单测通过；Android 端全链路未跑 |
| E2E-07 | 故事 preview → 真实 → 高亮/翻译/TTS/测验 → 恢复 | MOCK ONLY | 无真实调用，TTS 真机链路未验 |
| E2E-08 | 对话多轮/历史/目标词 → ASR/TTS → 口语 → 权限拒绝 | MOCK ONLY | 音素级评分 MISSING，ASR 真机链路未验 |
| E2E-09 | OCR 拍照/相册 → 候选词入库 → 写作 → 阅读点词 | MOCK ONLY | 本地 OCR 与 AI 分离有契约；真机相机与权限链路未验 |
| E2E-10 | 八主题逐页 → 跟随系统/重启 → 字体行距 → TalkBack/横竖屏 | PARTIAL | 静态 8×25 截图完成；TalkBack/横屏/大字/弹窗/通知未覆盖 |
| E2E-11 | 离线 dirty → 同步 → 错误重放 → 导出 → 恢复 → 第二设备 | FAIL | 只有上传，无完整双向同步与冲突恢复 |
| E2E-12 | 旧库升级 → Release 安装 → 安全 smoke → 回归 → 报告 | PARTIAL | 迁移矩阵与 Release 构建完成；安全 smoke 与 Release 关键回归未跑 |

完成计数：**0/12 完整通过**；PARTIAL 8 条，MOCK ONLY 3 条，FAIL 1 条。

## 八、八主题 × 页面适配矩阵

来源：[theme-page-matrix.csv](evidence/WF-20261208-global/android/theme-page-matrix.csv) 与 [200 张截图](evidence/WF-20261208-global/android/theme-page-screenshots.zip)。

| 页面 / 主题 | 科技 | 浅色 | 森林 | 樱花 | 极简 | 墨绿 | 纸质 | 梦幻 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 首页 | P | P | P | P | P | P | P | P |
| 词库主页 | P | P | P | P | P | P | P | P |
| 词汇搜索 | P | P | P | P | P | P | P | P |
| 词条详情 | P | P | P | P | P | P | P | P |
| 单词学习 | P | P | P | P | P | P | P | P |
| 复习 | P | P | P | P | P | P | P | P |
| 生词本 | P | P | P | P | P | P | P | P |
| 考试主页 | P | P | P | P | P | P | P | P |
| 试卷列表 | P | P | P | P | P | P | P | P |
| 试卷详情 | M | M | M | M | M | M | M | M |
| 答题 | P | P | P | P | P | P | P | P |
| 真题解析 | P | P | P | P | P | P | P | P |
| 错题本 | P | P | P | P | P | P | P | P |
| AI 工作台 | P | P | P | P | P | P | P | P |
| AI 故事 | P | P | P | P | P | P | P | P |
| AI 对话 | P | P | P | P | P | P | P | P |
| AI 口语 | P | P | P | P | P | P | P | P |
| AI OCR | P | P | P | P | P | P | P | P |
| AI 写作 | P | P | P | P | P | P | P | P |
| AI 阅读 | P | P | P | P | P | P | P | P |
| 统计 | P | P | P | P | P | P | P | P |
| 签到 | P | P | P | P | P | P | P | P |
| 成就 | P | P | P | P | P | P | P | P |
| 我的 | P | P | P | P | P | P | P | P |
| 设置 | P | P | P | P | P | P | P | P |
| 主题选择 | P | P | P | P | P | P | P | P |

P=PASS（该主题下界面已布局、关键控件可见、根背景取自对应主题）；M=MISSING_VIEW。

说明：矩阵执行时独立试卷详情页尚无入口，故 8 格标为 MISSING_VIEW；该页面后来已新增并做 API 37 设备实测（详情、模考、练习、暂存续答、交卷历史），但**未按八主题重跑**。测试为竖屏、默认字号、关闭系统动画；弹窗、通知、放大字号、横屏、TalkBack 未纳入。

## 九、质量评分（100 分制）

评分权重为本报告显式设定，非外部标准；目的是暴露短板而非产出乐观数字。

| 维度 | 权重 | 得分 | 扣分理由 |
| --- | --- | --- | --- |
| 功能完整性与真实性 | 30 | 14 | 真实 AI、官方真题、完整词库、音素口语、双向同步缺失 |
| 测试与证据质量 | 20 | 15 | 单测/仪器/pytest/契约扎实；E2E 全闭环与性能缺失 |
| 数据持久化与迁移 | 15 | 12 | v1–v14 矩阵与备份恢复通过；双向同步 MISSING |
| UI / 主题 / 可访问性 | 10 | 7 | 八主题静态覆盖完成；TalkBack/横屏/大字/改色后回归未做 |
| 安全与合规 | 10 | 5 | 令牌防护与 Lint 通过；生产 cleartext/CORS/认证未验 |
| 性能与稳定性 | 10 | 5 | 动画生命周期与 R8 完成；无性能实测 |
| 文档与可追溯 | 5 | 4 | 基线/追踪/审计/回归齐备；追踪矩阵状态待同步 |
| **合计** | **100** | **62** | **部分通过，需要继续完善** |

评分不是发布许可。按发布门禁，任一关键项（真实 AI、真实内容资源、E2E 全闭环、可访问性、生产安全）未满足，均不得宣布完整通过。

## 十、本轮修改清单（源码与文档）

**源码修复**（已完成并回归）：

- `core/fsrs/Fsrs45Core.java`（新增）、`core/fsrs/FsrsScheduler.java`：核心公式拆分、指数首评难度、均值回归目标、非法评分拒绝。
- `data/local/dao/AchievementDao.java`、`data/repository/CheckInRepository.java`：成就按 code 落库，已解锁不回收。
- `ui/checkin/CheckInCalendarActivity.java`、`res/layout/dialog_day_detail.xml`：弹窗背景与按钮样式、月切换与未来日期。
- `core/theme/ThemePreferences.java`、`ThemeManager.java`、`ui/settings/ThemeSettingsActivity.java`：恢复默认、冷启动跟随系统、禁用 View state 回写。
- `ui/ai/AIDialogueActivity.java`、`AIReadingActivity.java`、`AIStoryActivity.java`：属性色解析改为 `themeColor`。
- `ui/home/HomeFragment.java`：动画生命周期防护与 `onDestroyView` 取消。
- `wordflow-backend/app/main.py`：Alembic 无版本表精确接管。
- `wordflow-backend/app/api/v1/ai_exam.py`、`app/services/ai/story_service.py`：结构化 `is_preview`。
- Android DTO `AiDtos.java`、`ExamDtos.java` 与 `ExamExplanationActivity.java`、`OcrActivity.java`：预览状态展示。
- `res/values/attrs.xml`：正式 `WfPalette` styleable。
- 多个布局：`android:tint` → `app:tint`。
- `AndroidManifest.xml`：CAMERA 可选硬件声明。
- `res/xml/backup_rules.xml`、`data_extraction_rules.xml`：排除含令牌数据库。
- `res/values/theme_palettes.xml`：强调色对比度调整。

**自动化测试**：

- `ThemeSettingsRestoreDefaultTest.java`、`ThemeNightModeInstallTest.java`、`HomeFragmentAnimationTest.java`。
- `FsrsSchedulerTest.java` 与 `app/src/test/resources/fsrs45_vectors.json`。
- `wordflow-backend/tests/test_database_takeover.py`。

**验收文档**：

- `00_project_baseline.md`、`01_requirement_traceability.md`、`02_test_plan.md`、`02b_architecture_risk_audit.md`。
- `16_regression_report.md`、本报告 `17_final_acceptance_report.md`、`18_remaining_tasks.md`。
- 证据目录 `WF-20261208-global/`、`WF-20261210-current/`、`WF-VNEXT/`。

## 十一、下一步

按 [剩余任务](18_remaining_tasks.md) 的 P0 → P1 顺序推进。**发布前最低条件**：真实 AI 调用与预算记录、真实词库与官方真题资源、E2E-01..12 全闭环、可访问性与性能矩阵、生产安全门禁全部通过，且 FSRS 变体在对外文案中被准确标识。在此之前，对外结论只能是"部分通过，需要继续完善"。

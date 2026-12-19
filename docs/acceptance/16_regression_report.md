# WordFlow AI 全局验收 · 优先缺陷回归

验收日期为 2026-12-08，时区为 Asia/Shanghai。范围基线见 [需求追踪矩阵](01_requirement_traceability.md)，原始问题见 [架构风险审计](02b_architecture_risk_audit.md)。总体结论为**部分通过，需要继续完善**。

## 验收结论

| 检查 | 本轮证据 | 状态 |
| --- | --- | --- |
| Alembic 启动接管 | 临时 SQLite 分别复测无版本表的旧结构、无版本表的 head 和带额外列的未知结构。前两项连续启动两次，均到达 0003，保留已有数据。未知结构拒绝接管 | PASS，范围为 SQLite |
| FSRS 参考难度 | 首评和复习各四个评分的独立向量通过，包括 Hard 的 6.508547223894037；WordFlow 保留现有学习和重学短步长 | PARTIAL，上游兼容门禁单独核对 |
| Android Lint | 原有 34 个错误涉及主题资源类型、图标 tint 与相机硬件声明。使用正式 styleable、AppCompat tint 与可选硬件声明修复，保留原检查等级 | PASS，错误门禁 |
| API 预览来源 | 24 个业务路由做隔离契约冒烟；语境分析和真题解析均有布尔 `is_preview`。模拟配置模型后请求不会命中预览缓存，Android 对预览释义和错题笔记采用相应展示与写入规则 | 契约 PASS，模型 MOCK ONLY |
| Room 词包数量 | v11 → v12 依据 `pack_word` 修正持久化数量，保留关联。首次播种和后续导入按关联数维护 | PASS，范围为结构与迁移 |
| 日历和后台诊断 | 首评、到期复习、评分次数与学习时长分别聚合，已撤销评分排除。数据不足时提示样本不足 | PARTIAL，需继续核对跨模块历史目标与 AI 事件 |
| 系统备份中的访问令牌 | 旧版备份规则及 Android 12+ 云备份、设备迁移规则均排除含令牌的 Room 数据库与旁路文件。应用内 JSON 导出仍为学习数据手动备份路径 | PARTIAL，系统备份运行时验证待做 |

## FSRS 版本与向量

验收向量来自独立 Python 公式。它规定指数首评难度和以 Easy 首评难度为目标的均值回归。上游 FSRS‑4.5 定义线性首评与 (w_4) 均值回归，上游 FSRS‑5 还定义了难度阻尼和同日稳定性更新。当前实现因此明确标识为 **WordFlow FSRS 变体**。当前证据覆盖 WordFlow 难度向量、跨天复习和 Android 调度持久化。标准上游版本数值兼容及完整长序列差分仍属于开放门禁。[FSRS‑4.5](https://open-spaced-repetition.github.io/ts-fsrs/guide/model/fsrs-4dot5) · [FSRS‑5](https://open-spaced-repetition.github.io/ts-fsrs/guide/model/fsrs-5) · [独立向量](evidence/WF-20261208-global/data/fsrs45-independent-vectors.json)

## Android 与后端证据

- Android Wrapper 任务为 `assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest --no-daemon --offline`，构建成功，用时 42 秒。Java 单测 19/19 通过，Lint 为 0 个错误、374 个警告。Medium_Phone（API 37）通过 ADB 安装应用与测试 APK，AndroidJUnitRunner 实测 25/25 通过。首次同批构建漏打包 12.json，回归过程中修正了 test assets 合并与 Room Javac 的顺序。[Gradle 日志](evidence/WF-20261208-global/android/gradle-regression.txt) · [Lint](evidence/WF-20261208-global/android/lint/lint-results-regression.txt) · [首轮失败](evidence/WF-20261208-global/android/instrumentation-schema-asset-failure.txt) · [设备回归](evidence/WF-20261208-global/android/instrumentation-regression.txt)
- FastAPI 使用 pytest 临时 SQLite，20 项通过。全路由冒烟单独使用另一临时 SQLite。真实模型配置检查显示未配置，实际付费或真实模型调用次数为 0。[pytest XML](evidence/WF-20261208-global/backend/pytest-regression.xml) · [24 路由回归](evidence/WF-20261208-global/backend/contract-24-regression.json)

## 发布门禁

### 2026-12-09 Room 逐版本升级补测

API 37 模拟器使用生产 `AppDatabase` 的迁移注册，独立打开 v1–v11 各版本的临时 SQLite 文件并升至 v12。11 条路径全部通过。每条路径检查 Room 启动时的最终表结构、数据库版本和外键，并按旧版本已有字段核对设置、词包关联、学习进度、复习撤销状态、在途考试答案与分段计时、AI 历史、签到与成就。词包冗余数量从 500 修复为 1，实际关联保留。v8 初始结构通过 v7 导出和生产 `MIGRATION_7_8` 重建，移除测试文件中残留的 v7 标识。实际发布的 v8 数据库及其原始 schema 仍待核对。

本次 Android 构建成功，仪器测试 36/36，JVM 单测 19/19，Lint 0 个错误、365 个警告。[Gradle 日志](evidence/WF-20261208-global/android/gradle-room-matrix.txt) · [逐版本设备日志](evidence/WF-20261208-global/android/instrumentation-room-matrix.txt) · [Lint 日志](evidence/WF-20261208-global/android/lint/lint-results-room-matrix.txt)

### 2026-12-09 手动备份与恢复补测

Android JSON 备份保存主题、跟随系统、动画、触感、减少动效、透明度、字号、行距及签到提醒。测试验证连接地址和令牌不会被导出，恢复后继续使用目标设备的连接设置。无偏好段的旧备份仍可恢复学习记录。错误偏好及格式不正确的可选表在写入前被拒绝，错误数据行触发 Room 回滚。Room 数据与 SharedPreferences 分步写入，偏好写入失败时会告知用户学习数据已恢复。

API 37 模拟器在独立用户中从「我的」打开系统文件选择器，导出深蓝科技主题备份，切换到森林绿意，重新选择备份并确认恢复。应用回到深蓝科技，强制停止后冷启动仍保留这一设置。Android 构建成功，仪器测试 36/36，JVM 单测 19/19，Lint 0 个错误、365 个警告。[Gradle 日志](evidence/WF-20261208-global/android/gradle-backup.txt) · [仪器测试](evidence/WF-20261208-global/android/instrumentation-backup.txt) · [系统文件选择器回归](evidence/WF-20261208-global/android/backup-ui-restore.txt)

### 2026-12-09 旧主题迁移补测

主题统一由 `ThemeManager` 应用。旧 Room `theme_mode` 在缺少新主题选择时读取一次。旧浅色映射为清新浅色，旧深色映射为深蓝科技，旧跟随系统保留该行为。回归覆盖了无效值、缺值、重复启动读取和现代主题优先。启动读取在后台执行，旧版本首次升级的首帧未做逐帧检查。

API 37 模拟器在独立用户中从 v1 导出结构构建数据库，仅预置 `theme_mode=light`。首次打开应用后，「我的」显示清新浅色。改选森林绿意并强制停止，再冷启动仍显示森林绿意。Android 构建成功，仪器测试 37/37、JVM 单测 19/19，Lint 0 个错误、365 个警告。[Gradle 日志](evidence/WF-20261208-global/android/gradle-legacy-theme.txt) · [仪器测试](evidence/WF-20261208-global/android/instrumentation-legacy-theme.txt) · [设备启动回归](evidence/WF-20261208-global/android/legacy-theme-ui.txt)

### 2026-12-09 八套主题页面矩阵

首轮真题列表在绘制真实试卷行时抛出 `Resources.NotFoundException`。单个主题属性查询误用了整套 styleable 的索引。改为由 Material 根据属性解析颜色，并使用每套主题的强调色、主要文字色、次要文字色验证解析结果。[崩溃日志](evidence/WF-20261208-global/android/instrumentation-theme-matrix-first-crash.txt)

API 37 模拟器的独立用户中，25 个现有页面或状态各运行八套主题，共保存 200 张截图。自动测试保证目标界面已布局且关键控件可见，校验实际根背景取自对应主题。人工抽看首页、词条详情、真题列表及答题、AI 工作台和主题选择。测试使用竖屏和默认字号，为加快静态截图在运行中关闭了模拟器系统动画。原规划的独立试卷详情页无入口，矩阵中对应 8 项标为缺失。弹窗、通知、放大字号、横屏和 TalkBack 仍待单独验证。[覆盖矩阵](evidence/WF-20261208-global/android/theme-page-matrix.csv) · [200 张截图](evidence/WF-20261208-global/android/theme-page-screenshots.zip) · [首页与答题预览](evidence/WF-20261208-global/android/theme-preview-home.jpg) · [设备日志](evidence/WF-20261208-global/android/instrumentation-theme-matrix.txt)

截图抽查与色值核对确认，清新浅色和樱花粉暖的部分强调文本在卡片上偏淡。强调色与卡片底色分别约为 2.43∶1、2.53∶1。该问题仍在可访问性门禁内。[色值核算](evidence/WF-20261208-global/android/theme-token-contrast.csv)

Android 构建成功，JVM 单测 19/19，Lint 0 个错误、365 个警告。常规仪器回归在系统动画关闭时有 1 项失败，首页脉冲未进入动画中状态。恢复原动画设置后，常规仪器回归 37/37 通过。[Gradle 日志](evidence/WF-20261208-global/android/gradle-theme-matrix.txt) · [动画关闭时的日志](evidence/WF-20261208-global/android/instrumentation-theme-regression-animations-disabled.txt) · [恢复动画后的日志](evidence/WF-20261208-global/android/instrumentation-theme-full-regression.txt)

### 试卷详情与逐题练习

新增独立详情页。试卷列表点击后先显示来源、时长、总分、各模块题数与分值、该卷最近作答。页面提供限时全真模考与不限时逐题练习。详情可继续指定暂存记录。练习可在题内查看已核实答案或明确标记的练习参考答案，交卷后保存成绩。

API 37 模拟器的隔离用户从考研一示例卷进入详情，验证空历史、整卷与模块倒计时、练习参考答案、第 2 题暂存与续答、练习交卷后历史更新，以及模考草稿仍可继续。该用例采用示例卷，实际听力音频、其他考试体系和来源类型仍需实测。新增 Room 仪器用例验证练习按 ID 恢复、按原答案评分，练习提交与模考完成标记彼此独立。Android 构建成功，仪器回归 38/38，JVM 单测 19/19，Lint 0 个错误、367 个警告。[页面操作日志](evidence/WF-20261208-global/android/exam-paper-ui.txt) · [仪器回归](evidence/WF-20261208-global/android/instrumentation-exam-paper-regression.txt) · [Gradle 日志](evidence/WF-20261208-global/android/gradle-exam-paper-detail.txt)

### 其他开放门禁

预置资源仍是 **10 个不同单词、22 条词包关联、2 套结构示例练习共 3 道题、0 套已核实授权的官方真题**。现存测试覆盖若干独立模块与流程片段。真实 AI、真机语音链路、全页面八主题适配、跨设备冲突恢复和 12 条完整业务闭环仍需补证据。早期 Room v8 的导出快照在当前 schema 目录缺失。没有据此计算全项目通过率或综合评分。[数据审计基线](evidence/WF-20261208-global/data/room-content-audit-after-cleanup.json)

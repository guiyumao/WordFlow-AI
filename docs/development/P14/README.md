# P14 学习分析、记忆曲线、报告与成就 — 开发与交付说明

日期：2026-12-21 · 工程：`C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9`

## 1. 实际完成范围

| 模块 | 状态 | 证据 |
|---|---|---|
| FastAPI P14 服务：事件采集/去重/撤销/审计、统一统计、缓存、对账、报告、挑战、成就、管理员聚合、FSRS 变体模拟 | 已完成并测试 | `app/services/p14/store.py`、`fsrs.py`、`app/api/v1/p14.py`、`tests/test_p14.py` 8 passed |
| Web 学习端 `P14.vue` | 已完成并接入 `Learner.vue` 的“学习分析”页签 | 范围筛选账号隔离持久化、摘要/指标卡、日历、热力图下钻薄弱词练习、场景/考试阅读分项、到期预测、FSRS 模拟、报告生成/CSV/PDF/分享、挑战/成就、偏好设置 |
| Web 管理端 `P14Admin.vue` | 已完成并挂到 `Admin.vue` | 仅 admin/reviewer 可读取；展示活跃/留存/事件量/内容使用/错误率/同步失败/AI 预算；k≥5 小样本抑制 |
| 性能基准 | 已完成 | `wordflow-backend/tools/p14_benchmark.py`、`docs/development/P14/performance.json` |
| Android 原生 P14 页面 | **未实现（BLOCKED）** | 无 Android P14 代码；事件可由后端/Web 接入，但 Android 端未实测 |

## 2. 存储与口径

- **不修改既有业务库 DDL**：数据保存在 `p14_data/events.sqlite`（`events`、`audit`、`challenge_completions` 表）及同目录 JSON 报告/偏好/分享/FSRS/缓存文件；首次使用自动创建。升级前备份 `p14_data/` 目录，回滚覆盖目录或移除该目录即可（会丢失 P14 本地统计，不影响既有学习数据）。
- 事件：`event_id` 主键去重；支持离线迟到事件按事件自身 IANA 时区归入原 `local_date`；`occurred_at` 超前接收时间 5 分钟以上会 clamp 并标记 `clock_skew_clamped`；撤销写入 undo 记录并保留 audit，不物理删除。
- 口径：10 次有效作答中 6 次独立正确 + 2 次提示后正确 + 2 次错误 → `first_independent_accuracy=0.6`、`hinted_accuracy=0.2`、`overall_accuracy=0.8`；有效时长 = 汇总秒数/60；首次独立正确率与预测可提取性分开展示；无数据显示空状态而非 0 分；缓存键包含用户/时区/范围/筛选/`as_of`/数据版本/实例 ID。
- FSRS：项目未发现官方 FSRS 调度器，采用固定参数 `p14-fsrs-variant-1`（新卡稳定度 0.4/0.8/1.2/2.5，early/late 调整，遗忘 ×0.35 且 12h 到期），仅用于可解释模拟/预测，**不等同官方 FSRS-5/6**；支持再次/困难/良好/容易与撤销。
- 报告：`daily/weekly/monthly/custom`；叙述为确定性规则 `p14_rules_mock`（`ai_used=false`），real 模式也规则回退并给未授权警告；CSV UTF-8 BOM + 公式注入前缀 `'`；PDF（fitz `china-s`）支持分页与柱状图；支持重算、删除、主动分享链接（不含账号信息）与撤销。
- 管理端：仅 `admin/reviewer`；用户数 <5 的内容分组/错误率被抑制；不返回账号标识。
- 隐私：不记录真实用户材料、密码、Token、密钥；浏览器验收使用隔离 QA 账号与自编事件。

## 3. P14 需求验收

| 编号 | 状态 | 实测 |
|---|---|---|
| P14-01 时间范围/时区/筛选/空状态 | PASS | 后端测试 + 浏览器：7d/今日筛选、账号隔离 localStorage、空账号空状态；无数据不填假值 |
| P14-02 核心指标口径 | PASS | 10 事件可手算断言 + 浏览器热力图练习仅 +1 有效作答；首次独立 2/3 等值 API/Web 对照 |
| P14-03 事件去重/离线/跨端 | PASS | 同 `event_id` 重复上传不重复计数；撤销后统计变化；浏览器下钻事件跨端 API 可见，刷新不新增事件 |
| P14-04 跨日/时区/跨月/闰日/时钟偏差 | PASS | `test_p14_02_14_day_dataset_and_p14_04_time_boundaries` 通过（迟交保持原 local_date、重复撤销幂等、未来时间 clamp、非法时区/类型 422） |
| P14-05 FSRS 模拟与撤销 | PASS | 单测锁定新卡/提前/按时/迟延/遗忘/撤销/账号隔离；Web 点击 Again 与撤销成功；声明非官方 |
| P14-06 热力图与薄弱词训练 | PASS | 浏览器点击热力格进入薄弱词、选择重练、记录事件并更新指标；刷新不重复计数 |
| P14-07 挑战/成就/偏好 | PASS | 挑战今日只解锁一次、跨端不重复；成就按未撤销事件重算、撤销移除；偏好保存并刷新保持 |
| P14-08 报告与导出 | PASS | 浏览器生成报告、查看、下载 CSV 与 PDF、主动分享、重算/删除按钮；单测检查 PDF 多页与 CSV 公式注入 |
| P14-09 分享与隔离 | PASS | 单测分享令牌隔离、撤销；浏览器生成分享链接 |
| P14-10 性能 | PASS（有边界） | 见下表：10k 事件中位 176.47ms；100k 事件中位 2989.68ms，reconcile 一致；未做更大规模或生产并发压测 |
| P14-11 缓存清理/对账/账号隔离 | PASS | 单测通过；浏览器验证学生/另一账号本地筛选隔离 |
| P14-管理端 | PASS | 学生访问 `/p14/admin/analytics` 返回 403；reviewer 页面正常；小样本抑制且未泄露用户名 |

## 4. 性能基准（隔离一次性 SQLite，Python 3.12.3，Windows 11，20 逻辑核）

| 事件数 | 插入（含批处理） | 30 天查询中位数 | reconcile | reconcile 一致 | 两次命中缓存概览 |
|---|---|---|---|---|---|
| 10,000 | 0.066s | 176.47ms | 248.57ms | 是 | 18.71ms |
| 100,000 | 2.235s | 2989.68ms | 3256.16ms | 是 | 102.2ms |

结论：10k 事件可交互；100k 单次约 3s，需依赖缓存或后续预聚合优化；未声称更大规模性能。

## 5. 测试与限制

- P14 定向测试 8 passed；FastAPI 全量 238 passed / 13 skipped；Web 单测 5 passed、`npm run build` 成功；浏览器端到端 14/14（含 P14 全部页面）。
- **Android 原生 P14 未实现**；Android 端 P14 验收 NOT TESTED。Android Lint、Instrumentation 未运行。
- PostgreSQL 隔离测试未运行（全量中 13 skipped 含未配置 PG 条件用例）。
- 真实付费模型未调用；不将真实用户材料写入测试证据。

## 6. 交付物

- `web/src/P14.vue`、`web/src/P14Admin.vue`
- `web/tests/p13p14-real-backend.mjs`
- `docs/acceptance/P14/screenshots/`（6 张 Web/管理端截图）
- `docs/development/P14/performance.json`
- 合并验收报告：`docs/acceptance/P13/report.html`
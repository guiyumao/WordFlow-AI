# P13 考试训练、阅读、写作与口语 — 开发与交付说明

日期：2026-12-21 · 工程：`C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9`

## 1. 本轮实际完成范围

| 模块 | 状态 | 证据 |
|---|---|---|
| FastAPI P13 服务（文件型 `p13_data`，不改业务库 DDL） | 已完成并测试 | `app/services/p13/store.py`、`app/api/v1/p13.py`、`tests/test_p13.py` 8 passed；全量 pytest 238 passed / 13 skipped |
| Web 学习端 `P13.vue` | 已完成并构建、浏览器实测 | 考试/阅读/错题/写作/口语/AI 候选 6 个页签；已接入 `Learner.vue` |
| Web 管理端 `P13Admin.vue` | 已完成并构建、浏览器实测 | 三格式导入→预览→修正→确认、公共原创卷创建、审核、发布、下架、编辑新版、diff、回滚；仅 staff 渲染，后端强制鉴权 |
| 导入样例 JSON/PDF/DOCX（原创自编） | 已生成 | `docs/acceptance/P13/import-samples/`，另含损坏样例 |
| Android 原生 P13 页面与流程 | **未实现（BLOCKED）** | 本轮无 Android P13/P14 代码；不把历史 P11/P12 APK 当作 P13 完成证据 |

### 关键业务规则（已实现）

- 来源分区：`ORIGINAL_MOCK`（自编原创/模拟）、`VERIFIED_OFFICIAL` 类真题需显式授权依据才允许公共发布；`USER_PRIVATE` 私有导入默认仅创建者可见；AI 候选题只写入候选区，`published=false`、`public_answer_modified=false`、`paid_call=false`。
- 缺答案题（`unverified` 且答案为空）在评分中为 `pending_review`，不判错、不进错题本；主观题为 `subjective_ungraded`；解析/证据有独立状态，未核实标 `pending_review`/`none`。
- 评分口径固定：`p13-score-v1`，`half_up_2dp`；多选按正确项占比给部分分、错选该题 0 分；填空按空计分；短答接受列表；结果保存整卷快照与版本。
- 作答：限时/不限时、标记、跳题、自动/手动保存、交卷确认、超时提交、设备接管冲突码、重复交卷幂等、断线同步 `sync_attempts`、随机顺序持久化、作答固定 `paper_version`。
- 版本：编辑生成新草稿版本，审核发布后新开卷用新版；旧答卷使用快照原题、原答案、原评分；支持下架、版本 diff、回滚并发布。
- 阅读：原文段落点词离线词典查询、收藏、加入复习标记、原文引文批注（须存在于当前版本）、旧版标注保留于旧版本不静默迁移、题目证据位置与干扰项说明、限时/不限时阅读交卷记录用时。
- 错题本：首次答案、最近答案、正确答案、题型/考试/年份/知识点、错因标签、连续答对（≥2 自动归档）、归档/恢复、再次出错重置并恢复待复习、重练、关联阅读/词汇；错题重练不计入 FSRS 正式评分。
- 写作：审题提示、草稿修订与历史版本、字数统计、提交原稿永久保留、按句批注、五维练习反馈（内容/结构/词汇/语法/任务完成度）、单条建议采纳/撤销/重新生成、历史比较；AI 反馈显式标“非官方考试分数”；真实付费模型未授权时拒绝并保留原稿。
- 口语：文字模式/情景对话、文本转写评价（明确不报告发音/音素分，`pronunciation_score=null`）、权限拒绝回退文字训练并记录 `permission_denied=true`；本地 MediaRecorder 录音仅本地，服务端只存元数据且 `server_audio_bytes=0`，可删除；未接入真实声学评估服务，因此**不报告任何发音/音素分数**。

## 2. 题库来源与权限清单

| 内容 | 来源类型 | 授权状态 | 可见性 | 说明 |
|---|---|---|---|---|
| 历史项目词书/考试体系 | 项目既有 | 沿用原状 | 按原规则 | 系统支持 `KAOYAN_1`、`KAOYAN_2`、`CET4`、`CET6`、`GENERAL`；本轮未导入任何未授权真题 |
| “P13 原创模拟卷（管理端）” | `ORIGINAL_MOCK` | `SELF_AUTHORED` | 公共（经审核发布） | 管理端页面自编 2 题，非真题 |
| JSON/PDF/DOCX 导入样卷 | `USER_PRIVATE` | `UNVERIFIED` + 人工确认练习答案 `practice_key` | 仅导入者私有 | 应用 `tools/p13_sample_files.py` 生成的自编内容 |
| “P13 可手算基准卷” | 私有自编测试数据 | 人工核对 | 仅学生 QA 私有 | 评分基准，不入公共题库 |
| AI 候选题 | AI mock 生成 | 待审核 | 仅候选区 | 本轮为本地 mock，无付费调用 |

权限：所有私有卷/草稿/提交/口语会话/录音元数据由服务端按登录用户或 staff 角色判断；越权访问返回 404/403（实测私有试卷 404、写作提交 404、口语会话 404，草稿接口只读写当前用户自己的草稿）。公共卷发布需 `content_editor` 提交、`reviewer`/`admin` 审核发布；未授权真实真题不进入公共题库。

## 3. 数据库变更与恢复

- 本轮**未修改**业务数据库 DDL、未新增 Alembic 迁移。
- P13 数据位于 `wordflow-backend/p13_data/` 下 JSON 文件（试卷/版本/导入/作答/错题/阅读/写作/口语），P14 位于 `p14_data/` 独立 SQLite/JSON，均与既有业务库解耦。
- 升级：部署新代码即可；运行前备份整个 `p13_data/` 与 `p14_data/` 目录（文件拷贝即可）。
- 回滚：停止服务 → 用备份目录覆盖 `p13_data/`、`p14_data/` → 回退代码；旧数据不会影响既有用户表。
- 隔离验证：pytest 使用 `tmp_path/p13_data`、`tmp_path/p14_data` 隔离；浏览器验收使用独立 `_p13_qa.db` + `_p13_qa_data` + `_p14_qa_data`，未触碰真实用户库与云端库。

## 4. 评分基准（可手算）

数据集 8 题，满分 24（自动可评分 14.005，含 1 道缺答案待审核 3 分、1 道主观 5 分、1 道 1.005 分舍入题）。结果见 `docs/acceptance/P13/scoring-hand-check.json`，并与 `test_p13.py` 的 9 题固定集互相独立。

| 场景 | 预期 | 实测 | 说明 |
|---|---|---|---|
| 全对 | 14.01 | 14.01 | 2+2+3+4+2+1.005=14.005 → half_up 14.01；pending=1，subjective_ungraded=1 |
| 全错 | 0 | 0 | 有答案题全错；缺答案题不判错 |
| 部分得分 | 9.51 | 9.51 | 多选全对 3 + 填空部分 1.5 + 短答 2 + 单选 2 + 舍入 1.01；partial=1，wrong=1 |
| 漏答 | 2 | 2 | 仅答 h1 得 2 分；unanswered=7 |
| 独立测试集（`test_p13_02`） | 7.33 | 7.33 | 2 + 0 + 1.5 + 1.5 + 2 + 0 + 0 + 0 + 0.33；修正缺答案后全对 19.0，全错 0 |

## 5. 端到端验收结果（P13）

真实浏览器脚本：`web/tests/p13p14-real-backend.mjs`，隔离后端 `127.0.0.1:8020` + `vite preview :4173`，Playwright Chrome headless，全部成功：14/14。详见 `docs/acceptance/P13/e2e-browser-results.json`。

| 编号 | 状态 | 实测内容 |
|---|---|---|
| P13-01 | PASS | JSON/PDF/DOCX 管理端真实上传预览→修正 JSON→保存私有；重复 DOCX 被 409 拒绝并提示；损坏 PDF 报错且不落半套题 |
| P13-02 | PASS | 全对/全错/漏答/部分/缺答案/舍入手算对照，Web 结果页、API 与写盘一致；重复交卷幂等 |
| P13-03 | BLOCKED | **Android 原生开卷/强制停止进程/Android 查看成绩未实现**；Web 仅验证了整卷作答、刷新后“继续/接管作答”、交卷与成绩页，不能替代 Android 强制停止验收 |
| P13-04 | BLOCKED | Web 验证了刷新恢复、交卷确认、重复交卷只留一份成绩；后端测试覆盖接管冲突、断线同步重放、超时与重试；**Android 离线进程中断/跨天/切账号完整链路未实测** |
| P13-05 | PASS | `test_p13_05` 验证作答期间编辑发布新版后旧答卷保留原题/原评分、新开卷读取新版；Web 管理端提供编辑新版/diff/回滚/下架，未单独做浏览器版本切换脚本 |
| P13-06 | PASS | 浏览器完成点词查询、收藏、加入复习、原文批注，错因标签、归档、恢复、重练连对=1、再次出错恢复待复习/错 2 次；后端跨设备读取通过 |
| P13-07 | PASS | 浏览器完成草稿刷新恢复、首次提交、建议采纳/撤销、再次提交、历史版本比较；mock 反馈明确非官方分数；后端真实模型拒绝时保留原稿 |
| P13-08 | PASS | 浏览器以 CDP 拒绝麦克风验证文字回退与 `权限拒绝=true`；文本评价明确不报告声学分；无限制麦克风上下文完成本地录音→停止仅登记元数据 `server_audio_bytes=0`→删除元数据 |
| P13-09 | PASS | 其他学生访问私有试卷 404、写作提交 404、口语会话 404；草稿接口只返回本人数据；学生调用管理接口被拒 |

## 6. 测试日志摘要

- FastAPI 全量：`238 passed, 13 skipped, 104 warnings, 4 subtests passed in 65.60s`（`pytest-full.log`）。13 skipped 为既有条件跳过（含未配置 PostgreSQL 的用例），本轮**未执行 PostgreSQL 隔离测试**，标 NOT TESTED。
- P13/P14 定向：`16 passed`（`test_p13.py` 8 + `test_p14.py` 8）。
- Web 单元测试：`npm test` 5 passed；构建 `vue-tsc --noEmit && vite build` 成功。
- 浏览器端到端：14/14 PASS（`browser-e2e.log`）。
- Android：`:app:testDebugUnitTest --offline` BUILD SUCCESSFUL（UP-TO-DATE，仅既有 P11/P12 测试，无 P13 新测试）；`:app:assembleDebug --offline` BUILD SUCCESSFUL。**Android Lint、Instrumentation、模拟器/真机 P13 流程均 NOT TESTED**。
- APK：`outputs/WordFlow-AI-app-debug-20261221.apk`（72,836,747 bytes），SHA256 `3B77E4AC82FF0A8C6176F31A46EC2F9FEF3006F3150663CFB3975FC2D18EE9A3`。**注意：该 APK 是现有 Android 工程构建，未包含原生 P13/P14 页面。**

## 7. 已知限制 / 未完成

1. Android 原生 P13/P14 功能、Instrumentation、模拟器/真机验收、Android 截图未完成（C 盘空间紧且本轮优先完成双端共享后端与 Web 全链路）；P13-03、P13-04 因此不能标 PASS。
2. 真实声学评估、真实付费 LLM 未接入、未调用；AI/口语均为本地 mock/规则，已明示不冒充官方分数或声学分。
3. PostgreSQL 隔离测试、Android Lint 未运行。
4. P14 FSRS 为项目自定 `p14-fsrs-variant-1`，不是官方 FSRS-5/6 权重。

## 8. 复现命令

```powershell
cd wordflow-backend
.\.venv\Scripts\python.exe -m pytest tests\test_p13.py tests\test_p14.py -q
.\.venv\Scripts\python.exe -m pytest tests -q
.\.venv\Scripts\python.exe tools\p13_sample_files.py
# 隔离浏览器验收（先启动隔离后端 8020 与 preview 4173，并在 http 后创建临时 QA 账号）
# 1) $env:DATABASE_URL='sqlite:///./_p13_qa.db'; $env:P13_DATA_DIR='./_p13_qa_data'; $env:P14_DATA_DIR='./_p14_qa_data'; 启动 uvicorn --port 8020
# 2) WF_QA_PASSWORD=... python tools/p13_qa_seed.py http://127.0.0.1:8020/api/v1 _p13_qa.db _p13_qa_accounts.json
# 3) web 目录：WORDFLOW_BACKEND=http://127.0.0.1:8020 npm run preview -- --host 127.0.0.1 --port 4173
cd web
npm test; npm run build; node tests/p13p14-real-backend.mjs
```
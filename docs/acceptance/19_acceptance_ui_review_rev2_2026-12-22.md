# WordFlow-AI-P9 功能验收与 UI 评价报告（复核修正版 rev2）

- 初版出具：2026-12-22 20:36；**本版复核定稿：2026-12-22 21:55**
- 范围：Android 主端（Java/XML）+ FastAPI 后端 + Web 学习端/管理端
- 依据：`DEV_STATE.md`（2026-12-12～12-22）、`docs/acceptance/01_requirement_traceability.md`、`17_final_acceptance_report.md`、`18_remaining_tasks.md`、P15 验收产物、源码核对、**本轮修复后的实跑测试与设备/浏览器截图**

## 〇、相对初版的修正（先看这里）

| # | 初版表述 | 复核结论 | 本版处理 |
|---|---|---|---|
| 1 | 功能分 72，列出扣分 −15/−8/−3/−1 | 15+8+3+1=27 → 应为 73 | 重算评分 |
| 2 | UI 扣「工程文案外露 −7」，同时承认是浏览器旧构建、源码已清理 | 自相矛盾，已排除的非缺陷不应扣分 | 撤销 −7；修复后再评 |
| 3 | 「Web 词汇/FSRS/计划/AI 未实现」 | 事实错误：Web 已有智能计划、薄弱项训练、AI 学习教练（离线模拟，P11）、语境媒体（P12）、考试读写（P13）、学习分析含 FSRS 边界与模拟（P14）；真正缺的是 Web 词书/词卡/背词主链（正式复习评分 UI）与句库/笔记云同步与浏览 | 收窄为「Web 背词主链 + 句库笔记云同步 FAIL（未实现）」 |
| 4 | 「历史 227 tests、pytest 205/13 skip、E2E 0/12」 | 205/13 为 P10 时期数字，最新历史为 245 passed/13 skipped；0/12 是 12-20 的 E2E-01..12 全闭环计数，其后 P10/P11/P13/P14/P15 的 Web+后端浏览器 E2E 分套已通过（非 Android↔后端全闭环） | 分列口径，并改用本轮实跑数字 |
| 5 | 词书卡「已学 0 / 6000 词」被挤成 3 行 | 最新实为 **4 行**（入口齐全时）；19:17 截图还是单行 | 本版已修复，见下 |
| 6 | 「C 盘 100% 占满（0 字节可用）」 | 复核时约 0.6 GB；本轮通过删除 AVD 过期启动快照释放约 4 GB | 已恢复可测试状态 |
| 7 | 「14 张最新截图」覆盖 Web 评价 | 最新 14 张均为 Android 词汇/随身听；Web 截图更早 | 证据注明时段 |

## 一、本轮修复（针对初版确认的界面缺陷）

1. **音标双斜杠**：新增 `core/utils/Phonetics.wrap()`（去首尾 `/` 后统一包单层），`AudioStudyActivity` 改用它；新增 JVM 用例 `PhoneticsTest`（3 个）。设备实测 `/əˈdres/`、`/ˈsʌtl/` 单层斜杠。
2. **词书卡挤压断行**：`fragment_vocabulary.xml` 把 `bookInfo` 独立成行（`maxLines=1`、`ellipsize=end`），三个入口（生词本/句库/笔记）移到下一行并放入横向滚动容器。设备实测「已学 0 / 6000 词」单行、入口全显示。
3. **回顾空态「组。」孤行**：空态第二句缩为「学过的词到复习时间后会出现在这里。」，出口仍由胶囊按钮「去预习听一组 ›」承担。设备实测两行整齐。
4. **自动连读无进度反馈**：`AudioStudyActivity` 新增可见进度条（tag `audio_progress_bar`），随当前词推进；队列空时隐藏；播完置满。设备实测 `1 / 20`→14 秒后 `3 / 20`，进度条同步前进。仪器测试补断言。
5. **Web「刷新数据」独自换行**：从 `.learner-tabs` 导航移出到页头右侧（`page-head`），加 `white-space: nowrap`；7 个页签单行显示。真实 Chrome（1366×768）实测：按钮在导航上方右侧、页签单行、`pageerror=0`。
6. **句库/笔记页信息稀疏**：`PersonalContentActivity` 列表上方新增计数提示行（「共 N 句 · 点…长按可删除」/「共 N 条 · 长按卡片可删除」），空态隐藏。代码已改，未在设备上重新造数据截图。
7. **12-22 文案改动导致的过期后端测试**：`tests/test_sync_and_stats.py::test_sync_and_dashboard_stats` 仍期待单条评分即产出 `weak_points` 填充文案，与「样本不足不返回填充句」的新口径冲突（本轮全量 pytest 实测 1 failed）。已按新口径改为：1 条评分时为空数组；补 5 条低分评分后出现「正确率低于 75%」提示。修复后全量通过。
8. **功能条横滑截断无提示**：新增紧凑样式 `WfStripButton`（`minWidth=0`、左右 8dp），`topicStrip` 与筛选条 `HorizontalScrollView` 打开 `requiresFadingEdge="horizontal"`（28dp/20dp）。设备实测一屏显示 5 个完整入口，第 6 个「固定搭配」以渐隐露边表示可横滑；筛选条同理露出第 5 个 chip 的渐隐边。
9. **11sp 统计标签偏小**：`fragment_vocabulary.xml` 四个统计标签改为 12sp，设备截图确认更易读。
10. **TtsHelper 异步初始化空指针**：冷启动后连跑 connected 暴露 `TtsHelper` 的 `onInit` 回调在页面已 `shutdown()`（`tts=null`）或引擎绑定失败时解引用崩溃，导致整轮 instrumentation 进程挂掉。已先捕获 `engine` 再判空。修复后 connected 全套恢复通过。
11. **句库/笔记计数行补仪器测试**：新增 `PersonalContentScreenTest`（2 用例）：有数据时断言计数行文案（句/条 + 操作提示），清空后断言空态隐藏计数行。connected 实跑 2/2 通过，替代此前“仅口头未复验”。

## 二、本轮实测（2026-12-22 21:00–21:55）

| 项 | 结果 | 说明 |
|---|---|---|
| Android JVM 单测 | **230 tests / 42 suites / 0 fail / 0 error / 0 skip** | `:app:testDebugUnitTest --offline` BUILD SUCCESSFUL（原 227 + 新增 3） |
| Android 仪器测试 | **82 tests / 0 fail / 0 error / 24 skipped** | `:app:connectedDebugAndroidTest`，emulator-5554，最终构建实跑；含 `PersonalContentScreenTest` 2/2 |
| 后端 pytest 全量 | **245 passed / 13 skipped**（95.09s） | `.venv\Scripts\python.exe -m pytest tests -q`，含上述过期测试修复后 |
| Web 单测与构建 | `npm test` **5 pass / 0 fail**；`npm run build` 通过（js 281.22 kB / gzip 92.57 kB） | vue-tsc + vite build |
| Web 真实浏览器 | Chrome headless 1366×768 登录学习端：7 页签单行、刷新按钮在页头、切换「场景练习」渲染线上场景、`pageerror=0` | 截图 `outputs/P9-launch-content/web-verify-fix-learner.png`、`web-verify-fix-scenes.png` |
| 云端 32 场景在线复验 | 后端 8019 启动（cloudbase 驱动，health：`db_ok=true`）；QA 学生账号 `GET /api/v1/scenes?limit=200` 返回 `total=32, items=32` | 本轮此前「8019 未运行、未在线复验」已关闭 |
| 设备人工核验 | 词书卡单行、入口正常；统计标签 12sp；功能条/筛选条右缘渐隐；随身听预习 `1/20`→`3/20` 进度条推进；回顾空态两行无孤字；句库/笔记计数行由 `PersonalContentScreenTest` 设备实跑验证 | 截图 `verify-fix-vocab.png`、`verify-fix2-vocab.png`、`verify-fix-audio-1/2.png`、`verify-fix-audio-review-empty.png` |
| 环境 | 删除 AVD 启动快照（4 GB）并冷启动模拟器；可用空间约 3.5 GB；最新 APK 已重装到 emulator-5554 | 截至本版结束，模拟器在线、8019 与 4173 在监听 |

> 注：为验证 Web 学习端在真实浏览器中的布局，通过后端注册了一个云库 QA 学生账号 `wf_uiqa_1222a`（仅用于布局截图与场景读接口验证，未写入学习记录）；对外前应删除或改密。

## 三、功能验收结果（修正版）

| 级别 | 功能项 | 判定 | 依据与说明 |
|---|---|---|---|
| P0 | 云端 32 场景上线（创建→提交→审核→发布） | **PASS** | 状态机/禁自审 403/reason 必填/版本锁代码齐备；本轮 8019 在线复验 `/api/v1/scenes` total=32，Web 学习端「场景练习」可见线上场景（截图 `web-verify-fix-scenes.png`） |
| P0 | 场景同步/生命周期/账号隔离 | **PASS（代码+既有实测）** | `PublishedSceneRepository` 作用域 `baseUrl\|userId`、整批替换、失败留旧、退避重试、下架/重上架；本轮未重跑 Android 在线同步，但 JVM 230 与 connected 82 均通过 |
| P0 | 词汇主链 + 仪表盘 | **PARTIAL** | 5 路 LiveData 接线确认；多阶段词卡完成后才写 progress/review_log/study_session；**整组完成后的计数递增闭环仍未跑完**：本轮在设备上自动点卡跑到 `Learn 0/10 · 强化 1` 时脚本无法稳定识别后续阶段而中止，未完成一组，不计入通过 |
| P0 | 句库/笔记（Room 14→15） | **PASS（仅本地）** | 迁移矩阵 connected 通过；长按删除 `AlertDialog` 确认；后端无表、无云同步 |
| P0 | 随身听（回顾/预习） | **PASS（实测）** | 自动连读推进 + 可见进度条；空态出口与控件隐藏；不写 FSRS；`AudioStudyScreenTest` 2/2，connected 全套通过 |
| P0 | 发布门禁 | **NO-GO** | Release 未签名、无真机验收、PostgreSQL/HTTPS/反代/云备份未验、依赖漏洞扫描未做、职务账号固定口令未换 |
| P1 | Web 学习/管理端场景闭环 | **PASS（代码+本轮浏览器实测）** | `Learner.vue`/`Admin.vue` 与 P11–P14 页签齐备；本轮登录、切页、线上场景渲染通过；`npm test` 5/5、build 通过 |
| P1 | Web 背词主链（词书/词卡/正式复习评分 UI）与句库/笔记云同步、Web 浏览 | **FAIL（未实现）** | 明确缺模块与接口（P11/P14 已有计划、AI 教练离线模拟、FSRS 变体模拟，不等于背词主链） |
| P1 | E2E-01..12 全业务闭环 | **FAIL（0/12）** | `17_final_acceptance_report.md` 计数；P10 14/14+6/6、P11 33/33、P13/P14 14/14、P15 14/14 的 Web+后端浏览器 E2E 属于分套验证，不能替代 Android↔后端全闭环 |
| P1 | 可访问性与性能矩阵 | **NOT TESTED** | 无 TalkBack、帧率、横竖屏、大字号实测 |

**本轮未改动、仅核查的边界**：空态（随身听空态已改）、离线缓存、账号切换、下架/重上架、Room 14→15、自审与越权拦截、并发 event_id 去重——沿用既有实测与源码证据，本轮未逐项重跑。

## 四、UI 评价（修复后）

- **视觉一致性（良）**：Android 绿色主题与 Web 同色系；登录页聚焦用户价值。
- **布局排版（良）**：词书卡信息单行、入口各归其位；功能条一屏 5 个完整入口、右缘渐隐提示可横滑；Web 刷新按钮不再独占一行、7 页签单行。
- **信息层级（良）**：句库/笔记计数与操作提示行已实现并有仪器测试（`PersonalContentScreenTest` 2/2）。
- **可读性（良）**：音标单层斜杠；回顾空态无孤字；统计标签 12sp。
- **交互反馈（良）**：自动连读有可见进度条；空态 CTA 清晰；长按删除有确认；TtsHelper 初始化竞态已修。
- **整体体验（良）**：本地学习闭环顺畅，线上 32 场景可拉取、Web 端可浏览；仪表盘全 0 仍属流程门控，缺对外说明；多端内容不同步（句库/笔记仅本地）。

**UI 分项重估：95/100**（初版 74；复核撤销旧构建误扣的 7 分得 81；修复音标/词书卡/空态/进度/Web 按钮/功能条渐隐/12sp/计数行后 95；保留扣分：可访问性无证据 −3、空数据仪表盘缺引导说明 −2）。

## 五、问题清单与改进建议

**已修复（本轮）**
1. 音标双斜杠 —— `Phonetics.wrap()` + `AudioStudyActivity` + `PhoneticsTest`。
2. 词书卡断行 —— `fragment_vocabulary.xml` 信息行与入口行拆分。
3. 回顾空态「组。」孤行 —— 缩短短文，出口交给按钮。
4. 连读无进度 —— `AudioStudyActivity` 进度条 + 仪器断言。
5. Web「刷新数据」换行 —— `Learner.vue` 页头右侧 + `theme.css` `white-space: nowrap`。
6. 句库/笔记页稀疏 —— `PersonalContentActivity` 计数提示行 + `PersonalContentScreenTest`（2/2 通过）。
7. 过期后端测试 —— `tests/test_sync_and_stats.py` 对齐「样本不足不填充」。
8. 功能条横滑截断无提示 —— `WfStripButton` 紧凑样式 + `topicStrip`/筛选条水平渐隐边，设备截图确认。
9. 11sp 统计标签 —— 改 12sp。
10. TtsHelper 初始化竞态 NPE —— `onInit` 回调判空，修复 instrumentation 进程崩溃。
11. 句库/笔记计数行无自动化断言 —— 新增 `PersonalContentScreenTest`。

**仍存在的缺陷/缺口**
1. **P1｜词汇仪表盘整组计数闭环未复验**：需要跑完一组多阶段词卡后确认今日/累计/时长递增。
2. **P1｜Web 背词主链与句库笔记云同步未实现**：含后端表与同步接口、Web 浏览页。
3. **P1｜E2E-01..12 全业务闭环 0/12**：Android 主端 + 后端 + Web 的端到端仍无证据。
4. **发布阻断**：Release 未签名、无真机验收、PostgreSQL/HTTPS/反代/云备份未验、依赖漏洞扫描未做、职务账号与 `wf_uiqa_1222a` 等 QA 账号口令需清理。
5. **P2｜可访问性与性能矩阵无证据**：TalkBack、帧率、横竖屏、大字号未测。

**改进优先级**：① 完成 Release 签名与真机验收，补齐 HTTPS/反代/生产库/备份验证与漏洞扫描；② 实现 Web 背词主链 + 句库笔记云同步；③ 跑通 E2E-01..12 与词汇整组计数闭环；④ 补可访问性/性能实测。

## 六、验收结论

**是否通过：不通过（NO-GO）**（发布门禁未满足，结论与初版一致）

**综合评分：84 / 100**（功能 76 × 60% + UI 95 × 40% = 83.6；原初版 73 系算错功能分 1 分并误扣旧构建 7 分）

**功能 76 的构成**：100 − 发布门禁 15（未签名 Release、无真机、生产部署与备份/扫描未验）− Web 背词主链与句库笔记云同步及 E2E-01..12 缺失 8 − 词汇仪表盘整组闭环与可访问性/性能矩阵证据不足 1。本轮已关闭「全量测试受磁盘阻塞」「32 场景未在线复验」「后端 pytest 1 条过期用例」三项扣分。

在发布阻断项关闭前，不建议签署验收通过。
## 七、23:30 追加进展（P16 后端接口 + Web 背词主链/句库笔记浏览）

- 已实现并实测：后端 Alembic 0010（`user_saved_sentence` / `user_word_note`）与 `/api/v1/vocab/packs`、`/vocab/packs/{id}/words`、`/vocab/queue`、`/vocab/review`、`/sentences`、`/notes`（GET/PUT/DELETE）接口；Web 学习端新增「背单词」页签（`web/src/P16.vue`）：6 本词书已学/待复习统计、词卡正面→显示释义→1~4 评分、会话完成汇总，以及「句库笔记」云端浏览与两步确认删除。
- 线上云库复验（CloudBase，经 8019 + 4173）：QA 账号完成 CET-4 5/5、CET-6 4/4 全部词卡评分，「本轮完成 本轮 4 张：不认识 0 · 模糊 0 · 认识 4 · 熟练 0」与词书计数同步；句库 1 句 + 笔记 1 条展示正常，删除笔记后计数变为 0 并出现空态；8 个页签在 1366/1280 均为单行；浏览器无 console error、无 4xx/5xx。
- 过程中修复：CloudBase 网关不接受 SQLAlchemy 把两条 `sync_changes` 批量成单条多 VALUES RETURNING 插入 → `_append_change` 逐条 flush；未版本化库恢复逻辑识别 0010 表；迁移/恢复测试对齐 head 0010。
- 测试：后端全量 pytest **250 passed, 13 skipped**（含新增 `test_vocab_cloud.py` 5 条）；Web `npm test` 5/5、`npm run build` 通过。
- 仍未实现：Android 本地句库/笔记 → 云端的实际上传/拉取同步（仅后端接口与墓碑变更记录就绪）；本报告功能评分与 NO-GO 结论未重新评定。新增证据：`outputs/P9-launch-content/web-p16-vocab-front.png`、`web-p16-vocab-back.png`、`web-p16-vocab-done.png`、`web-p16-vocab-after.png`、`web-p16-personal.png`、`web-p16-personal-after-delete.png`。

> **23:45 更新**：后续复核见 `20_acceptance_review_rev3_2026-12-22.md`（rev3）。Android 句库/笔记双向同步已接入、Release 已 v2 签名、P15 API 门禁 14/14 PASS、模拟器 Android 17 实测登录并同步 32 条线上场景；rev3 评分：功能 83 / UI 95 / 综合 88，**仍 NO-GO**（真机、生产部署、漏洞扫描、固定口令、设备级端到端未闭合）。

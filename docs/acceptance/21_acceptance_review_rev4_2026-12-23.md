# WordFlow-AI-P9 功能验收与 UI 评价报告（rev4 · 收尾复验）

- **时间**：2026-12-22 23:55 – 2026-12-23 00:15（在 rev3 `20_acceptance_review_rev3_2026-12-22.md` 基础上复跑与实测更新）
- **验收范围**：Android 主端（Java/XML，模拟器 emulator-5554 / Android 17 / API 37，**无真机**）+ FastAPI 后端（本机 8019，CloudBase dev PostgreSQL，Alembic head 0010）+ Web 学习端（4173 · `web/dist`）+ P0 发布门禁
- **结论先行**：**不通过（NO-GO），综合 89 / 100**（功能 85 × 60% + UI 95 × 40% = 89.0）。本轮闭合了「Android 句库/笔记 ↔ 云 ↔ Web」设备级双向闭环、Web 新增/编辑、词汇仪表盘整组计数闭环、Release 签名包启动冒烟、测试账号/固定口令清理；仍阻断发布的是：**无真机验收、生产 HTTPS/反代/生产 PostgreSQL/真实云备份恢复未演练、依赖漏洞（pip-audit pillow 无修复版本、npm audit vite critical/vue high 未升级）与 Android 依赖扫描/许可证裁定未闭环、E2E-01..12 仅 3 项部分覆盖**。
- **环境口径**：全部 Android 设备证据来自 **AVD 模拟器**（Medium_Phone，Android 17），非真机。`adb devices` 仅 `emulator-5554`，无物理设备接入。

---

## 一、rev3 → rev4 增量（23:35–00:15，均有实跑证据）

| # | 事项 | 判定 | 证据 / 说明 |
|---|---|---|---|
| 1 | **Android 句库/笔记双向云同步收尾**：`PersonalContentSync.run` 先推后拉、墓碑生效、防回环；`WordFlowApiService` 增 `GET sentences/notes?include_deleted=true`；`PersonalContentActivity` 增状态行（tag `personal_sync_status`）与「立即同步/立即重试」（tag `personal_sync_now`），保留计数行与空态 | **PASS（模拟器）** | 仪器测试 `PersonalContentSyncTest` **6/6**、`PersonalContentScreenTest` **2/2**（最终代码改动后定向复跑 **8 tests / 0 fail / 0 err**，`app/build/outputs/androidTest-results/connected/debug/TEST-*.xml`）；设备端 E2E 见 #2 |
| 2 | **设备级 Android ↔ 云 ↔ Web 闭环（模拟器 emulator-5554）**：新账号 A 收藏 address 例句 + 记笔记 → 立即同步 → 后端 `GET /sentences total 1`、`/notes total 1`、`/sync/pull` changes 含 `saved_sentence↑`、`word_note↑` → Chrome(4173) 登录后 P16 句库/笔记可见（`android_web_roundtrip.mjs` 4/4 PASS，pageErrors=0）→ Web 新增句子、Web 两步确认删除 Android 笔记 → Android 再同步：笔记页出现空态（墓碑生效）、句库页出现 Web 新增句（共 2 句）→ Android 长按删除 address 句并同步 → 后端 active sentences=1（仅 Web 句）、notes=0，include_deleted 见墓碑 → 切换账号 B：A 数据不串（「句库 0 句 / 笔记 0 条」，空态） | **PASS（模拟器 + dev 云库 + Web 4173）** | 截图 `p9-android-04..15-*.png`、`p9-roundtrip-01/02-*.png`、`outputs/P16/e2e/android-web-roundtrip.json`；同一轮实测还覆盖：Web 新增/编辑表单冒烟 11 项（`outputs/P16/p16-web-form-smoke.mjs`，0 FAIL） |
| 3 | **缺陷 A/B/C 修复并在设备复验**（见第三节） | **PASS（模拟器）** | 断网后点同步 → 状态行「上次同步失败，点击重试：网络不可用，稍后重试」+ 按钮「立即重试」（`p9-android-32`）；恢复网络并云端新增一条 → 点重试 3.2s 内变「已同步 刚刚」、列表自动刷新为「共 2 句」（`p9-android-33`）；停留在页面内同步后列表自动出现新句（`p9-android-30/31`） |
| 4 | **词汇仪表盘整组计数闭环（P1-2）**：账号 B 在 LearnActivity 完成一整组 10 词多阶段词卡（首次见面选择释义 → 语境回忆 → 语项辨析 → 搭配补全 → 拼写强化），本组报告「本组完成 10 词 / 作答 47 次 / 强化 1 次」，仪表盘由 **0/0/0/0** 变为 **今日学习&复习 10、累计学习 10、今日时长 11、累计时长 11（分钟）**，已学 0→10/6000 | **PASS（模拟器）** | 截图 `p9-android-21-vocab-before.png`、`p9-android-27-group-report.png`、`p9-android-28-after-group-vocab.png`；Room 实库证据 `outputs/P16/db-evidence/p1-2-learn-db-evidence.txt`：该账号库 `user_word_progress` 10 行、`review_log` 10 行（9×rating=3、1×rating=2，`algorithm_version=fsrs-4.5.wordflow.1`）、`study_session` 1 行（`VOCAB`, duration_sec=636, items_count=10）；同步后 `user_word_progress`/`review_log` 脏标记 `sync_status=1` 全部清零（10/10 为 0） |
| 5 | **Release 签名包实测（重大发现并修复）**：rev3 的「已签名」APK 在模拟器冷启动 **crash**（`java.lang.IllegalAccessError: Class kotlin.text.g extended by class p20 is inaccessible`，`androidx.startup.InitializationProvider` → Room/WorkManager），根因是 AGP 9 `optimization { enable=true; packageScope=kotlin.**/androidx.** }`；改为 `optimization { enable=false }` 重新签名构建后，安装→冷启动 `Status: ok`（TotalTime 1284ms）→ 引导页「跳过」→ 首页 → 词汇 → 我的 均正常，crash 缓冲为空，进程存活 | **PASS（模拟器启动冒烟）**；`shrunk` 旧包另存为 `WordFlow-AI-release-signed-shrunk-CRASH.apk` 作反例 | `outputs/P9-launch-content/WordFlow-AI-release-signed.apk`（70,562,974 B，SHA-256 `4fd68fc9…c555`）；`apksigner verify`：**Verifies / v2=true**（v1/v3=false，minSdk 26 兼容），证书 `CN=WordFlow AI, OU=Release, O=WordFlow`，证书 SHA-256 `7f386fbd…625a`（与 rev3 同密钥）；设备内 `base.apk` SHA-256 与产物一致；截图 `p9-android-40-release-launch.png`、`41-release-home.png`、`42-release-vocab.png`、`43-release-profile.png`。**已知局限**：Release 不声明 `ACCESS_LOCAL_NETWORK`（debug 专属），未在 Release 包里实测登录 10.0.2.2 本机后端；且关闭 R8 后包体 70.6MB，需后续用 keep 规则恢复优化并复测 |
| 6 | **清理**：轮换 4 个固定口令职务账号（`wf_editor_1222`/`wf_reviewer_1222`/`wf_demo_1222`/`wf_admin_demo` → 随机 28 位口令并吊销会话，不回显）；清除本机 CloudBase dev 库内全部 11 个 P9/P16/E2E 测试账号（`p9e2e_2xxu9mam`、`p9e2eb_8yncxhar`、`p16web_sl28ylwb`、`p16web_*`/`p16probe_*`、`wf_uiqa_1222a`、`wf_e2e_1222b`、`e2e_web_*` 等，19 张按 user_id 关联表 + users 行）；删除 `%TEMP%\p9e2e-*.json/.txt` 与后端临时脚本 | **PASS** | 清理后复核 `users` 匹配 `p9e2e% / e2e_web% / wf_e2e% / p16% / wf_uiqa%` = **0 行**；本报告与仓库均不含可用明文口令；keystore 口令仅存于仓库外 `~/.wordflow-keys/keystore.properties` |
| 7 | **依赖与许可证扫描（门禁 4 部分完成）** | **PARTIAL** | `pip-audit 2.10.1`（`outputs/P16/pip-audit.json`）：**1 漏洞** `pillow 13.0.0`（CVE-2026-137940 / GHSA-rr9w-vmjp-9cg9，fix_versions=[]）；`npm audit --registry=https://registry.npmjs.org`（`outputs/P16/npm-audit.json`）：**3 漏洞 = 1 critical（vite 7.2.2 → 修复 7.3.8）+ 2 high（vue / @vue/server-renderer → vue 3.5.48）**；`tools/p15_dep_audit.py`（`docs/development/P15/dependency-audit.json`）：python_installed=49、web_installed=47、**license_findings=5**（certifi MPL-2.0；colorama unknown；pymupdf AGPL/Artifex 双许可；pymupdf4llm、pymupdf_layout unknown）、python_unpinned=14、vulnerability_scan=NOT_TESTED；**Android(Gradle) 依赖漏洞扫描：未做**（离线环境无可用扫描插件/缓存） |
| 8 | **生产配置核验** | **PASS（配置逻辑）** | 用 `.venv` 实际加载 Settings（未改 `.env`）：合法生产配置 `prod_valid_issues=[]`；占位 `JWT_SECRET=changeme` / 缺 `CLIENT_TOKEN` / `CORS_ALLOWED_ORIGINS=*` 分别被 `production_config_issues` 识别；以 `APP_ENV=production JWT_SECRET=changeme CLIENT_TOKEN=short CORS_ALLOWED_ORIGINS=* …` 启动被 `RuntimeError: 生产环境安全配置不完整，拒绝启动` 拦截；随机强配置 `TestClient` 启动成功，`/health` 200 healthy，无 `X-Client-Token` 调 `/vocab/packs` 返回 401（临时 sqlite 文件已删）。8019 运行实例健康检查返回 `status=healthy, db_ok=true, app_env=development, driver=cloudbase` |

---

## 二、功能验收结果（rev4）

| 级别 | 功能项 | rev3 | rev4 判定 | 依据 |
|---|---|---|---|---|
| P0 | 云端 32 场景上线 | PASS | **PASS** | 沿用 rev3；后端 `p15_e2e` 14/14 仍 PASS（隔离生产模式） |
| P0 | 场景同步 / 生命周期 / 账号隔离 | PASS | **PASS** | 沿用 rev3；本轮补充 PersonalContentSync 私有数据账号隔离（A/B 切号实测 + pytest 第 8 条 `test_pull_and_personal_content_are_user_isolated`） |
| P0 | 词汇主链 + 仪表盘整组计数闭环 | PARTIAL | **PASS（模拟器）** | 见第一节 #4：10 词整组全阶段完成，仪表盘 4 项计数由 0 递增，Room 三表与云同步脏标记一致 |
| P0 | 句库/笔记（Room v15 本地 + 云同步） | PARTIAL（云同步） | **PASS（模拟器 + dev 云库）** | 见 #1/#2；Room 保持 v15 未升版（新增 DAO 查询均为 `@Query`，无 schema 变化，`RoomUpgradeMatrixTest` 14/14 在全量 connected 中通过） |
| P0 | 随身听（回顾/预习） | PASS | **PASS** | 沿用 rev3 |
| P0 | **发布门禁（Release 构建/签名/部署/安全）** | 部分关闭 | **部分关闭，仍 NO-GO** | 已关闭：Release 签名（v2）+ **安装启动冒烟**（模拟器）、生产配置弱值拒启/强值放行、P15 API 门禁 14/14、固定口令与测试账号清理。未关闭：**真机 0 台**、HTTPS/反代未配置实测、生产 PostgreSQL 实跑/真实云备份 + 隔离库恢复未在真实云库演练（仅隔离 SQLite 演练）、依赖漏洞未修复（pillow 无 fix、vite critical、vue high）、Android 依赖扫描未做、许可证 5 项未裁定 |
| P1 | Web 背词主链 / 句库笔记浏览、删除、**新增与编辑** | PASS（无新增编辑） | **PASS（桌面 Chrome headless）** | P16.vue 新增/编辑表单 + `role=alert` 错误区，空校验拦截（word_text/sentence_en/content）、`parseWordId` 修 number 输入 `.trim()` TypeError、新记录 `web-sentence-*`/`web-note-*`；表单冒烟 11/11 PASS；Web npm test 5/5（仅覆盖 `admin-gate.test.mjs`，**不覆盖 P16.vue**，如实注明）、`npm run build` 成功（`index-COAwl7YY.js` 300.48kB / gzip 98.20kB，`index-C11CeE0G.css` 42.97kB） |
| P1 | 后端词汇/句库/笔记云接口 + 数据迁移 | PASS | **PASS** | 后端 pytest 全量 **253 passed, 13 skipped, 0 failed**（64.23s）；`test_vocab_cloud.py` 8/8（本轮新增 3 条：pull 含句库/笔记与墓碑、PUT 幂等、用户隔离）；Alembic head 0010，CloudBase dev 已升级并过 schema gate；本轮未改后端业务代码（`store/sync_service/vocab/sync` 原实现已满足） |
| P1 | Web 学习/管理端场景闭环 | PASS | **PASS** | 沿用 rev3 |
| P1 | 端到端全业务闭环 E2E-01..12 | FAIL | **PARTIAL（0 项完整 PASS；3 项部分；9 项 NOT TESTED）** | 见第四节矩阵；个人内容 Android↔云↔Web 全链路已闭合，但 E2E 编号项因 Android 原生子流程/真实模型未全部实跑，不记 PASS |
| P1 | 可访问性与性能矩阵 | NOT TESTED | **PARTIAL（仅 Web 桌面 headless 基线）** | `outputs/P16/e2e/a11y-perf-notes.md`：1366/1280 宽 8 页签单行无横向溢出、首页 16 个可见交互控件缺可访问名 0、登录页 Tab 焦点可见（`solid 3px rgb(38,89,165)`）、12 组主题色对比度全部 AA；性能仅本机 headless 墙钟（登录→可交互 2578ms、切背单词页签 328ms 等），**非真机**；Android 端 TalkBack/朗读顺序/大字号/横竖屏/帧率/启动耗时无设备实测 → 仍缺 |
| P1 | 设计/UI 一致性 | 95 | **95** | 见第三节 |

---

## 三、缺陷清单与复验（本轮发现 4 项，全部修复并复验）

| 编号 | 级别 | 现象与根因 | 修复 | 复验 |
|---|---|---|---|---|
| 缺陷 A | P2 | 手动同步成功后状态行变「已同步 刚刚」，但停留在页面的列表仍是旧数据（需退出重进） | `PersonalContentActivity`：同步提交后 1.5s/4s/8s 三次 `refreshSyncStatus()+loadContent()`，`onResume` 也重载；`render` 用内容指纹避免重复刷新闪烁 | `p9-android-31`：留在句库页点同步，页面内自动出现「共 1 句」与新例句（约 10s 内，含 uiautomator dump 耗时）；`p9-android-33`：恢复重试后 3.2s 内「共 2 句」 |
| 缺陷 B | P1 | LAN/模拟器 partialConnectivity（系统判定未 VALIDATED）下点「立即同步」，WorkManager 因 `NetworkType.CONNECTED` 约束直接 Cancelling，任务永不执行且无失败反馈 | 三处手动入口（`PersonalContentActivity`、`SyncCenterActivity:203`、`ProfileFragment:217`）去掉手动任务的网络约束，改 `BackoffPolicy.LINEAR, 10s`；周期任务约束保留 | logcat 实证：断网点击后 `Starting work … SyncWorker` 立即执行并 `HTTP FAILED: ConnectException → RETRY`；`p9-android-32` 显示失败状态 |
| 缺陷 C | P1 | 断网时 `SyncWorker.doWork` 先跑 `CheckinSync`，失败即 `return Result.retry()`，`PersonalContentSync.run` 从未执行 → `lastStatus` 仍为旧 `ok`，页面停在「已同步 刚刚」 | `PersonalContentSync.recordFailure(db, status)` 公开转发；`SyncWorker` 在 CheckinSync 异常/可重试状态码、sendBatch 异常/可重试状态码四处补记（599 或原状态码）后再 retry；`sendBatch==0` 不算失败 | 断网点同步/重试 → `p9-android-32`「上次同步失败，点击重试：网络不可用，稍后重试」+「立即重试」；恢复网络点重试 → 3.2s 内 `p9-android-33`「已同步 刚刚」并拉到断网期间云端新增句 |
| 缺陷 D | **P0（发布阻断）** | rev3 已签名的 Release APK（R8 `optimization.enable=true`, `packageScope=kotlin.**,androidx.**`）冷启动即崩：`IllegalAccessError: Class kotlin.text.g extended by class p20 is inaccessible`（ExceptionInInitializer → WorkManagerInitializer → Room） | `app/build.gradle.kts` release `optimization { enable = false }`（备份 `outputs/backup-20261222/app-build.gradle.kts.pre-optfix.bak`），以同一 release 密钥重签 | 模拟器安装新包、冷启动 `Status: ok / TotalTime 1284ms`，首页/词汇/我的正常、crash 缓冲空；`apksigner verify` v2 通过；`p9-android-40..43`。**遗留**：优化关闭导致包体 70.6MB（+3.2MB），后续需补 R8 keep 规则并在设备回归后再开启 |

> 说明：rev3 把「Release 已签名」记为 PASS；rev4 按「签名包必须可安装启动」口径复验，发现并修复了 D，因此仍判签名+启动冒烟 PASS，但记录这次崩溃作为对 rev3 结论的纠正。

---

## 四、E2E-01..12 覆盖矩阵（如实记账）

| 编号 | 内容 | 状态 | 本轮实跑范围 / 缺口 |
|---|---|---|---|
| E2E-01 | 全新隔离安装→冷启动→五栏→二级页面→飞行模式本地页 | **PARTIAL** | 本轮：Release 新装→引导→首页→词汇→我的；debug 新装后 5 栏可达（`p9-android-*`）。缺口：18 页面全量 + 返回栈逐项 + 飞行模式逐页 |
| E2E-02 | 导入词汇→搜索/筛选/分页→多义详情→收藏/生词→重启→导出回导 | **NOT TESTED**（分套：收藏/生词/句库/笔记与计数分页经 rev2/rev3 + 本轮 P1-1 部分覆盖） | 未按完整剧本在单次运行里逐断言 |
| E2E-03 | 学习计划→新卡→四评分→ReviewLog→撤销→杀进程恢复→到期复习 | **PARTIAL**（分套） | 本轮：Learn 整组 10 词写入 progress/review_log/study_session 并核对仪表盘；`ReviewLog` 撤销/杀进程恢复未逐项实跑 |
| E2E-04 | 学习/考试/AI 数据→首页/统计→签到/月历→成就/提醒 | **PARTIAL**（分套） | 本轮：学习后仪表盘 4 指标递增 + 同步脏标记清零；签到/成就/通知未按剧本实跑 |
| E2E-05 | 整卷/随机/专项→作答/答题卡→中断恢复→交卷→错题重练→解析 | **NOT TESTED** | 无本轮设备实跑 |
| E2E-06 | JSON/PDF/DOCX 导入→编辑→新卷作答→损坏/超大文件 | **NOT TESTED** | 同上 |
| E2E-07 | 故事 preview→真实→高亮/翻译/语法/TTS→重启恢复 | **NOT TESTED** | 未配置真实模型/预算限制；仅后端/Web 分套既往证据 |
| E2E-08 | 对话多轮→ASR/TTS→口语反馈→权限拒绝 | **NOT TESTED** | 无设备端 ASR/对话实跑 |
| E2E-09 | OCR→编辑/候选词→写作批改→阅读→点词 | **NOT TESTED** | 同上 |
| E2E-10 | 8 主题×18 页矩阵→字体/行距/TalkBack/横竖屏 | **NOT TESTED**（Web 布局/对比度单列见第二节） | 模拟器仅单主题主流程；多主题矩阵为历史证据非本轮 |
| E2E-11 | 离线 dirty→恢复同步→注入错误/重放→导出→清库→导入恢复→第二设备 | **PARTIAL** | 本轮实跑：离线失败可见→恢复重试成功→拉取新增→墓碑删除→账号 B 隔离→脏标记清零；Web E2E 脚本对「注入错误/导出/清库导入/第二设备」标 PARTIAL/NOT TESTED。**导出→清库→导入恢复**仍无本轮设备实测 |
| E2E-12 | 旧库升级→Release 构建/安装→安全 smoke→关键回归→报告 | **PARTIAL** | 本轮：Release 签名+安装+启动冒烟（模拟器）、`RoomUpgradeMatrixTest` 14/14（全量 connected 快照）、弱生产配置拒启。缺口：**真机**、HTTPS/反代、生产 PG/真实备份恢复、安全专项（root/抓包/存储加密） |

Web 子集自动脚本（`outputs/P16/e2e/run_web_e2e.mjs` → `web-e2e-results.json`）：exit 0，**11 PARTIAL、1 NOT TESTED、0 FAIL**；18 张截图 `outputs/P9-launch-content/p9-e2e-web-*.png`。

---

## 五、测试结果总表（最终代码快照）

| 套件 | 结果 | 说明 |
|---|---|---|
| 后端 `pytest tests -q` | **253 passed, 13 skipped, 0 failed**（64.23s） | 临时 sqlite `DATABASE_URL` 隔离库，未连受保护 `wordflow_test`；`test_vocab_cloud.py` 8/8 |
| `p15_e2e.py`（生产模式门禁 API E2E + 备份恢复/迁移演练） | **14/14 PASS**，exit 0 | 隔离生产模式 sqlite + mock AI；日志 `outputs/P16/p15-e2e-rerun.log`，结果写入 `docs/acceptance/P15/` |
| Web `npm test` | **5 pass / 0 fail** | 只覆盖 `admin-gate.test.mjs`，不含 P16.vue |
| Web `npm run build` | 成功 | `dist` 已更新，由 4173 提供 |
| Web 浏览器 E2E `run_web_e2e.mjs` | exit 0：11 PARTIAL / 1 NOT TESTED / 0 FAIL | Chrome headless 1366×768 经 4173→8019 |
| Web P16 表单冒烟 | 11/11 PASS | 新增/编辑/空校验/刷新计数/删除 |
| Android JVM `:app:testDebugUnitTest --rerun` | **230 tests / 42 suites / 0 fail / 0 err / 0 skip** | 最终改动后（00:04:40 时间戳）重跑 |
| Android connected 全量 | **88 tests / 0 fail / 0 err / 26 skipped** | 全量快照（修复前，含 `RoomUpgradeMatrixTest 14/14`、`PersonalContentSyncTest 6/6`、`PersonalContentScreenTest 2/2`）；26 skip 为既有 Assume 条件 |
| Android connected 定向（最终代码） | **8 tests / 0 fail / 0 err / 0 skip** | `PersonalContentSyncTest`(6)+`PersonalContentScreenTest`(2)，`app/build/outputs/androidTest-results/connected/debug/TEST-Medium_Phone(AVD) - 17.xml` |
| Android 构建 | debug `BUILD SUCCESSFUL`；release `BUILD SUCCESSFUL 40s` | release 用 `-x lintVital*`（离线缺 lint 依赖缓存）；APK 70,562,974 B，v2 签名 |
| 模拟器设备实测 | 全部 PASS（明细见第一、三节） | emulator-5554 / Android 17 / API 37，**非真机** |
| 真机 | **无真机，未验** | `adb devices` 仅 emulator-5554 |

---

## 六、UI 评价（rev4）

- 基准沿 rev2/rev3：**UI 95 / 100**（扣分项未变：可访问性无设备/读屏证据 −3；空数据仪表盘缺引导说明 −2）。
- 本轮新增/修改界面复核（模拟器截图）：
  - 句库/笔记页：计数行 + 状态行 + 文字操作（「已同步 刚刚」/「上次同步失败，点击重试：网络不可用，稍后重试」/「立即同步」/「立即重试」）+ 卡片三行层级（词、例句、译文、朗读按钮）清晰，颜色为次级文字/主题强调色，与既有设计一致；失败提示为纯文字低干扰，无遮挡卡片（`p9-android-31/32/33`）。
  - 词汇仪表盘：2×2 统计卡（10/10/11/11）与「已学 10 / 6000 词」进度一致，无溢出（`p9-android-28`）。
  - 词卡多阶段（选择释义/语境回忆/义项辨析/搭配补全/拼写/报告）布局与字重层级保持原有风格，无截断（`p9-android-22..27`）。
  - Release 包启动页/首页/词汇/我的渲染与 debug 一致（`p9-android-40..43`）。
- 界面侧待观察（不计缺陷）：同步状态行与操作链接均为 12–13sp 纯文字，可发现性一般（用户需知道点文字）；`p9-android-14-after-switch-*.png` 文件名截断为账号前 10 字符属脚本命名，非产品问题。
- Web P16 新增表单：输入框、select、错误条（role=alert）、保存/取消按钮与既有 P16 卡片风格一致（11 项冒烟含空值错误可见、保存后列表与计数刷新）。

---

## 七、发布门禁清单（最终）

| 门禁 | 状态 | 证据 / 缺口 |
|---|---|---|
| ① Release 签名 | **PASS** | v2 签名、证书 SHA-256 `7f386fbd…625a`；keystore 在仓库外、口令仅环境变量/本地 properties；Gradle 四变量全缺省未签名、部分缺失即报缺失变量名；明文检索仓库 0 命中 |
| ①b Release 安装冒烟 | **PASS（仅模拟器）** | 修复 R8 崩溃后安装成功、冷启动 1284ms、首页/词汇/我的正常；未在真机安装 |
| ② 真机验收 | **未做（无真机）** | `adb devices` 仅 emulator-5554 |
| ③ 生产配置核验 | **PASS（配置逻辑）** | 弱配置拒启、强配置健康、令牌必需 401；HTTPS/反向代理未配置实测 |
| ③b PostgreSQL 实跑 / 迁移 / 云备份与隔离库恢复 | **PARTIAL** | dev CloudBase PostgreSQL 经网关使用、Alembic head 0010、迁移/备份恢复在隔离 SQLite 演练 14/14；本机无 5432/psql/pg_dump，真实云库备份恢复未演练 |
| ④ 依赖漏洞与许可证 | **FAIL（未闭环）** | pip-audit：pillow 1 漏洞且无修复版本；npm audit：vite critical + vue high 存在修复版本但未升级；Android 依赖未扫；许可证 5 项未裁定；Python 14 项未锁版本 |
| ⑤ 固定口令与 QA 数据清理 | **PASS** | 4 个职务账号口令已随机轮换并吊销会话；11 个测试账号及关联 19 表数据已清除，复核 0 残留；临时凭据文件已删 |

---

## 八、评分

- **功能：85 / 100** = 100 − 门禁残余 9（真机 −3；HTTPS/反代/真实生产 PG/云备份 −3；依赖漏洞与许可证未闭环且 Android 未扫 −3）− E2E 全闭环 4（0/12 完整 PASS，3 项部分）− 可访问性/性能矩阵 2（仅 Web 桌面 headless 基线，Android 端缺）。
  - 已闭合 rev3 扣分项：Android↔云↔Web 设备级闭环、Web 句库/笔记新增编辑、仪表盘整组计数闭环、固定口令与 QA 数据清理、Release 启动冒烟（并纠正 rev3 误判的签名包可用性）。
- **UI：95 / 100**（以上轮 95 为基准，扣分项不变）。
- **综合：85 × 60% + 95 × 40% = 51.0 + 38.0 = 89.0 → 89 / 100**。
- **结论：NO-GO（不通过）**。当前状态可视为「功能与设备级闭环基本就绪、发布工程门禁未闭合」。

### 转为 GO 的最小条件
1. 至少 1 台物理 Android 真机完成安装/冷启动/登录/句库笔记同步/整组词卡/Release 冒烟并留证；
2. 生产部署完成 HTTPS + 反向代理 + 生产 PostgreSQL，并在真实云库做一次备份→隔离库恢复演练留证；
3. 处理依赖扫描结果（升级 vite ≥7.3.8、vue ≥3.5.48；pillow 跟踪 CVE-2026-137940 无修复版本的缓解/替换方案；补 Android 依赖扫描；完成 5 项许可证与 14 项未锁版本裁定）；
4. 按 `02_test_plan.md` 补齐 E2E-01..12 中缺口较大的 05/06/07/08/09/10，并在 Android 端做可访问性（TalkBack/大字号/朗读顺序）与性能（启动耗时/帧率/横竖屏）基线；
5. 为 Release 补 R8 keep 规则并在设备回归后重新开启 optimization（消除 70.6MB 包体与本次崩溃同类风险）。

---

## 九、证据索引

- 本报告 `docs/acceptance/21_acceptance_review_rev4_2026-12-23.md`；前置 rev2/rev3：`19_acceptance_ui_review_rev2_2026-12-22.md`、`20_acceptance_review_rev3_2026-12-22.md`。
- Android 模拟器端到端：`outputs/P9-launch-content/p9-android-04-vocab.png`、`05-worddetail.png`、`07-sentence-note-saved.png`、`08-sentence-page-before-sync.png`、`09-sentence-page-after-sync.png`、`10-after-pull-sentences.png`、`11-after-pull-notes.png`、`12-after-delete-sentence.png`、`13-after-delete-sync.png`、`14-after-switch-p9e2eb_8yn.png`、`15-sentence-after-switch.png`；Web 侧 `p9-roundtrip-01-web-sees-android.png`、`p9-roundtrip-02-web-created-and-deleted-note.png`；脚本结果 `outputs/P16/e2e/android-web-roundtrip.json`。
- 缺陷 A/B/C 复验：`p9-android-30-refresh-before.png`、`31-refresh-after-sync.png`、`32-sync-failed-offline.png`、`33-sync-recovered.png`。
- 仪表盘闭环：`p9-android-21-vocab-before.png`、`22-learn-start.png`、`23-learn-stage.png`、`24-learn-context.png`、`25-learn-spell.png`、`26-learn-collocation.png`、`27-group-report.png`、`28-after-group-vocab.png`；Room 实库导出 `outputs/P16/db-evidence/p1-2-learn-db-evidence.txt` 与 `wordflow_ai_a3608e3d….db`。
- Release：`outputs/P9-launch-content/WordFlow-AI-release-signed.apk`（新，70,562,974 B，v2）、`WordFlow-AI-release-signed-shrunk-CRASH.apk`（旧反例）；截图 `p9-android-40-release-launch.png`、`41-release-home.png`、`42-release-vocab.png`、`43-release-profile.png`。
- Web E2E/可访问性/性能：`outputs/P16/e2e/run-web-e2e.log`、`web-e2e-results.json`、`a11y-perf-notes.md`、`p9-e2e-web-*.png`（18 张）；`outputs/P16/p16-web-form-smoke.mjs`。
- 依赖/许可证：`outputs/P16/pip-audit.json`、`outputs/P16/npm-audit.json`、`docs/development/P15/dependency-audit.json`。
- 后端门禁：`outputs/P16/p15-e2e-rerun.log`、`docs/acceptance/P15/e2e-api-results.json`。
- 构建与测试原始结果：`app/build/test-results/testDebugUnitTest/`、`app/build/outputs/androidTest-results/connected/debug/`。
- 备份（改动前源码）：`outputs/backup-20261222/engineer-p1-1/`、`engineer-fix2/`、`engineer-fix3/`、`engineer-fix4/`、`app-build.gradle.kts.bak`、`app-build.gradle.kts.pre-optfix.bak`、`test_vocab_cloud.py.bak`、`P16.vue.bak`。

## 十、禁止事项自查

- 未输出 `.env`/密钥/令牌/口令/用户隐私；报告不含可用明文口令；临时账号凭据文件已删除。
- 未连接受保护库 `wordflow_test`（pytest 使用临时目录 sqlite `DATABASE_URL`）。
- 未使用 Maven；未新增 Alembic 迁移（本轮后端无 schema 变化）。
- 未把模拟器结果写成真机；无真机处均标「无真机，未验」。
- 未把「代码已写」当验收：每项 PASS 均有本轮命令输出、API 查询、Room 实库导出或截图之一以上。

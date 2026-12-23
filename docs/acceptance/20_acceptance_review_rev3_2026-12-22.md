# WordFlow-AI-P9 功能验收与 UI 评价报告（rev3）

- **时间**：2026-12-22 23:45（在 rev2 `19_acceptance_ui_review_rev2_2026-12-22.md` 基础上复核更新）
- **验收范围**：Android 主端（Java/XML）+ FastAPI 后端 + Web 学习端/管理端
- **结论先行**：**仍为不通过（NO-GO），综合 88 / 100（功能 83 × 60% + UI 95 × 40% = 87.8）**，较 rev2（84）提升 4 分。发布门禁已关闭「Release 签名」一项，但真机、生产部署、漏洞扫描、固定口令与设备级端到端仍未闭合。

## 一、rev2 以来的增量进展（23:00–23:45）

| # | 进展 | 判定 | 证据 |
|---|---|---|---|
| 1 | **后端 P16**：Alembic 0010（`user_saved_sentence` / `user_word_note`）+ `/api/v1/vocab/packs`、`/vocab/packs/{id}/words`、`/vocab/queue`、`/vocab/review`、`/sentences`、`/notes`（GET/PUT/DELETE，墓碑软删、`include_deleted=true`） | **PASS** | 后端 pytest **250 passed, 13 skipped**（含 `test_vocab_cloud.py` 5 条）；本轮以 `wf_e2e_1222b` 对 8019 实测 PUT/GET `/sentences`、`/notes` 各 1 条成功并原样读回 |
| 2 | **Web P16**：`web/src/P16.vue` 并入 `Learner.vue` 第 2 页签（子页签「背单词 / 句库笔记」）：6 词书概览、词卡评分、本轮完成汇总、句库笔记浏览与两步确认删除 | **PASS** | Web `npm test` 5/5、`npm run build` 通过；Chrome headless 经 4173 走通 CET-4 5/5、CET-6 4/4 与删除流程（`web-p16-vocab-front/back/done/after.png`、`web-p16-personal.png`、`web-p16-personal-after-delete.png`）；8 页签 1366/1280 单行 |
| 3 | **Android 句库/笔记云同步**：`worker/PersonalContentSync.java` 扩为**双向**（推送本地新增 → `GET ?include_deleted=true` 拉取合并 → 墓碑/待删队列 flush → 避免回环），并已接入 `SyncWorker`（第 100 行 `PersonalContentSync.run(db, api)`） | **PARTIAL** | 仪器测试 `PersonalContentSyncTest` 在本轮早前修订上 **2/2 PASS**（修了 FakeApi 对 Map 参数记录问题）；但 23:06–23:07 该测试与实现又被并发改动，**改动后未复跑**；设备级真实端到端（Android 新增 → 立即同步 → 云端/Web 可见）**未闭合** |
| 4 | **Release 签名** | **PASS（签名项关闭）** | `app/build/outputs/apk/release/app-release.apk`（67,378,066 B，23:21:53）经 `apksigner verify -v`：**v2 方案通过**（v1/v3 false，minSdk≥24 兼容）；证书 `CN=WordFlow AI, OU=Release, O=WordFlow`；`app/build.gradle.kts` 仅从环境变量 `WF_RELEASE_STORE_FILE / WF_RELEASE_KEY_ALIAS` 读取，密钥不入库 |
| 5 | **P15 API 门禁复验** | **PASS 14/14** | `docs/acceptance/P15/e2e-api-results.json`（23:19:44，隔离生产模式 SQLite + 假密钥 + mock AI）：弱配置拒启、生产 docs/openapi 隐藏与安全头、令牌轮换/重放撤销、A/B 隔离、4 线程同 `event_id` 仅入 1 次、越权 403、自审 40316 等 |
| 6 | **Android 17（API 37）本地网络保护适配** | **已修复（仅 debug）** | 模拟器为 API 37，app targetSdk=37，未声明时 app→`10.0.2.2:8019` 连接 15s 超时（`appops get … ACCESS_LOCAL_NETWORK` = `ignore`）。`app/src/debug/AndroidManifest.xml` 声明 `ACCESS_LOCAL_NETWORK`（注释注明 Release 不声明）并 `pm grant` 后，模拟器「测试服务器连接」显示「服务正常 · ready · 数据库 postgresql · v1.3.0」 |
| 7 | **模拟器实测（emulator-5554，Android 17）** | **有证据** | 新账号 `wf_e2e_1222b` 在模拟器走通「我的 → 账号与数据同步 → 登录」成功（`p16e2e-36-loggedin.png`）；登录后学堂页显示「线上发布场景 · 已发布 32 条 · 来自内容管理端 · 上次同步 15:26」及多张「线上 v1」卡片（`p16e2e-38-personal-created.png`），证实已发布场景云端同步在 Android 17 真机镜像上生效；SyncCenter 显示当前账号、服务器 ready、设备 ID 与服务端记录；此前账号会话下实测音标单层斜杠 `美 /ˈæpl/`、词汇详情「☆ 收藏到句库 → ✓ 已收藏到句库」、「✎ 记笔记 → ✎ 编辑笔记（已记）」（`p16e2e-22-word2.png`、`p16e2e-23-saved.png`、`p16e2e-24-note-dialog.png`、`p16e2e-26-note-saved.png`） |

## 二、功能验收结果（rev3）

| 级别 | 功能项 | rev2 | rev3 判定 | 依据与说明 |
|---|---|---|---|---|
| P0 | 云端 32 场景上线（创建→提交→审核→发布） | PASS | **PASS** | 后端状态机/禁自审/reason 必填/乐观锁代码齐备；模拟器登录新账号后实测拉到 32 条已发布场景（`p16e2e-38-personal-created.png`） |
| P0 | 场景同步/生命周期/账号隔离 | PASS | **PASS** | 缓存作用域 `baseUrl\|userId`、退出清盘、整批替换、失败留旧缓存、退避重试；P15-02 A/B 隔离与乱序/重复幂等复验 PASS |
| P0 | 词汇主链 + 仪表盘 | PARTIAL | **PARTIAL** | 5 路 LiveData 接线与多阶段词卡代码存在；整组词卡后仪表盘计数递增仍无完整复验（自动化点卡中途无法稳定识别阶段） |
| P0 | 句库/笔记（Room 14→15） | PASS（仅本地） | **PASS（本地）+ PARTIAL（云同步）** | Room 迁移、长按删除确认、`PersonalContentScreenTest` 通过；云端双向同步代码 + 接入已就绪、上版仪器测试 2/2 PASS，但并发改动后未复跑、设备级真实端到端未闭合 |
| P0 | 随身听（回顾/预习） | PASS | **PASS** | 自动连读推进至 20/20、进度条、空态 CTA、不写 FSRS；`AudioStudyScreenTest` 通过 |
| P0 | 发布门禁（Release 构建/签名/部署/安全） | NO-GO | **部分关闭，仍 NO-GO** | 已关闭：Release 签名（v2）、P15 API 门禁 14/14、debug 构建 API 37 本地网络保护适配。未关闭：真机验收 0、PostgreSQL 生产库 + HTTPS/反代 + 云备份验证、依赖漏洞扫描与许可证裁定、职务账号/QA 固定口令清理 |
| P1 | Web 学习/管理端场景闭环 | PASS | **PASS** | 文档 + 代码 + 浏览器实测 |
| P1 | Web 背词主链 / 句库笔记云浏览与管理 | FAIL | **PASS** | P16 落地并经 Chrome headless 实测（见上表 #2）；新增编辑表单仅 Android 端提供，Web 为浏览/删除 |
| P1 | 后端词汇/句库/笔记云接口 + 数据迁移 | 未评 | **PASS** | 250 passed / 13 skipped；CloudBase 已迁至 head 0010；本轮 8019 实测读写通过 |
| P1 | 端到端全业务闭环（E2E-01..12；Android↔云↔Web） | FAIL / NOT TESTED | **FAIL（部分覆盖）** | Android 设备级个人内容「新增→立即同步→云端→Web 可见→删除→拉回」未闭合；E2E-01..12 仍 0/12（Web/后端分套 E2E 与 P15 API 14/14 属分套证据，不替代 Android 全闭环） |
| P1 | 可访问性与性能矩阵 | NOT TESTED | **NOT TESTED** | 无 TalkBack、帧率、横竖屏、大字号实测 |

## 三、UI 评价（rev3）

- 沿用 rev2 修订：**UI 95 / 100**（扣分项未变：可访问性无证据 −3、空数据仪表盘缺引导说明 −2）。
- 新入 UI 无新增确认缺陷：Web 端 P16 并入后 8 个页签在 1366/1280 单行、无换行截断；模拟器 Android 17 端首页/学堂/词卡/句库笔记弹窗排版与主题一致（见 `p16e2e-36`、`p16e2e-38`、`p16e2e-22/23/24/26`）。
- 待观察（不计缺陷）：Android 端词汇详情「记笔记」弹窗键盘弹起后按钮上移属正常避让；SyncCenter 页文案中账号 ID 展示为全文本串（信息完整但可读性一般，非缺陷）。

## 四、本轮测试与实测数据汇总（如实标注时间与快照）

| 项目 | 结果 | 时间 | 备注 |
|---|---|---|---|
| Android JVM `:app:testDebugUnitTest` | 230 tests / 42 suites / 0 fail | 22:1x | 并发 Agent 后续改动（23:06+）后未复跑 |
| Android connected 全量 | 82 tests / 0 fail / 24 skipped | 21:5x | 同上，属快照数字 |
| `PersonalContentSyncTest`（instrumented，FakeApi） | 2/2 PASS | 23:0x | 修订后通过；23:06/07 文件被并发改动后未再跑 |
| 后端 `pytest tests` | 250 passed / 13 skipped | 22:5x | 含 P16 `test_vocab_cloud.py` 5 条 |
| Web `npm test` / `npm run build` | 5/5；build 通过 | 22:1x | 8 页签单行验证在内 |
| P15 生产模式 API 门禁 E2E | 14/14 PASS | 23:19:44 | 隔离 SQLite + mock AI 环境 |
| 模拟器 Android 17 设备实测 | 登录成功 / 32 场景云同步 / 音标单斜杠 / 收藏与记笔记状态切换 / SyncCenter 账号与服务器就绪 | 22:51–23:31 | 见 `p16e2e-*` 系列截图 |
| 8019 实测个人内容 API（wf_e2e_1222b） | PUT/GET `/sentences`、`/notes` 各 1 条成功 | 23:5x | 云端已存在 `cloud-e2e-1`（I packed an apple for lunch. / 我带了一个苹果当午餐。）与 `cloud-note-1`（cloud note 1222），供后续 Android 拉取核验 |

**本轮踩坑与环境事实（供后续复验）**
- 模拟器（AVD Medium_Phone，Android 17/API 37）启动须带 `-no-snapstorage -no-snapshot-load -no-snapshot-save -no-boot-anim`，但每次仍写 `snapshots/default_boot/ram.img` 4.3 GB；C 盘清空回收站后从 0 恢复到约 18.8 GB，运行后又降至约 1.7 GB，需持续监控。
- `adb reverse tcp:8019 tcp:8019` 在本模拟器不通；用 `10.0.2.2:8019` + debug 版 `ACCESS_LOCAL_NETWORK` + `pm grant`。
- 旧 QA 账号 `wf_uiqa_1222a` 登录返回 `40104 用户名或密码不正确`（疑被并发清理）；本轮新注册 `wf_e2e_1222b`（设备 `android-406d6c6a-…`、`probe-e2e`、`probe-seed`），对外前需连同历史 QA 账号一并清理。
- 多 Agent 并发改同一仓库/同一模拟器（卸载重装、运行 connected 测试会清数据），复验前应确认无并行构建/测试。

## 五、仍未关闭项与优先级

1. **发布门禁残余（功能扣 10）**：真机验收（至少 1 台主力机型）；PostgreSQL 生产库 + HTTPS/反代 + 云备份/灾备演练验证；依赖与许可证漏洞扫描；职务账号固定口令更换 + QA 账号（`wf_e2e_1222b` 等）清理。
2. **端到端全闭环（功能扣 6）**：在 WorkBuddy 双向同步版上复跑 `PersonalContentSyncTest`；模拟器/真机实测「Android 词汇详情收藏句库 + 记笔记 → 立即同步 → 云端 GET/Web P16 可见 → Web 删除 → Android 同步后消失」；随后逐条补 E2E-01..12。
3. **其他（功能扣 1）**：词汇仪表盘整组词卡后计数递增闭环；可访问性（TalkBack、大字号）与性能（帧率、横竖屏）矩阵。
4. **环境**：重跑 Android JVM/connected 全量与后端 pytest 全量（并发改动后最新快照）；关闭前置的实测数据若变化须回填本报告。

## 六、验收结论与签署条件

**是否通过：不通过（NO-GO）**（发布门禁未满足）

**综合评分：88 / 100**（功能 83 × 60% + UI 95 × 40% = 87.8）

**功能 83 的构成**：100 − 发布门禁残余 10（真机 0、生产库/HTTPS/反代/备份未验、漏洞扫描未做、固定口令与 QA 账号未清理）− 端到端全闭环 6（Android↔云↔Web 设备级端到端未闭合、E2E-01..12 0/12、双向同步改动后未复跑）− 其他 1（仪表盘整组闭环 PARTIAL、可访问性/性能矩阵未测）。已关闭 rev2 的「Web 背词主链与句库笔记云同步缺失」与「Release 未签名」两项扣分。

**转为通过（PASS）的条件（全部满足即可复评）**：
1. 真机验收通过并留证；
2. 生产部署（PostgreSQL、HTTPS/反向代理、云备份/恢复演练）完成并留证；
3. 依赖漏洞扫描与许可证裁定完成，职务账号固定口令更换、QA 测试账号清理；
4. 设备级「Android 个人内容 ↔ 云 ↔ Web」端到端实测闭环 + 双向同步版仪器测试复跑通过 + 全量测试最新快照复跑通过 + 仪表盘整组计数闭环补齐 + 可访问性/性能矩阵至少完成基线实测。

## 七、证据清单（均在 `outputs/P9-launch-content/` 与 `docs/acceptance/`）

- 报告：`docs/acceptance/19_acceptance_ui_review_rev2_2026-12-22.md`（rev2）、本文件（rev3）、`docs/acceptance/P15/e2e-api-results.json`（14/14 PASS）。
- Android 模拟器（Android 17）：`p16e2e-36-loggedin.png`（wf_e2e_1222b 登录后首页）、`p16e2e-38-personal-created.png`（已发布 32 条·来自内容管理端）、`p16e2e-22-word2.png`（`美 /ˈæpl/`）、`p16e2e-23-saved.png`（✓ 已收藏到句库）、`p16e2e-24-note-dialog.png`、`p16e2e-26-note-saved.png`（✎ 编辑笔记（已记））、`verify-fix-vocab.png`、`verify-fix-strip.png`、`verify-fix-audio-1.png`、`verify-fix-audio-2.png`、`verify-fix-audio-review-empty.png`。
- Web（Chrome headless 1366×768）：`web-p16-vocab-front.png`、`web-p16-vocab-back.png`、`web-p16-vocab-done.png`、`web-p16-vocab-after.png`、`web-p16-personal.png`、`web-p16-personal-after-delete.png`、`web-verify-fix-learner.png`、`web-verify-fix-scenes.png`。
- 构建产物：`app/build/outputs/apk/debug/app-debug.apk`（debug，含本地网络 debug 权限；23:19:25）、`app/build/outputs/apk/release/app-release.apk`（v2 签名；23:21:53）。
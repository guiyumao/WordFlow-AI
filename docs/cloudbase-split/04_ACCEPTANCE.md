# 验收报告：Web 纯管理端 + CloudBase PG 全库迁移

| 项 | 内容 |
|---|---|
| 文档 | `docs/cloudbase-split/04_ACCEPTANCE.md` |
| 依据 | `01_PRD.md` §6 验收矩阵、`02_ARCH.md`、`03_TASKS.md` |
| 执行时间 | 2026-12-20（本机 Windows，UTC+8）；浏览器走查 18:30–18:50 |
| 结论 | **验收矩阵 44 项全部 PASS**（W/A/D/S/M/N 六族）+ Android 模拟器端到端补证 PASS + 管理端 UI 级发布链（v1→v2→回滚 v3）PASS + **Android 学习端接入已发布场景（模拟器实测 v1→v2→回滚 v3→离线缓存）PASS**；剩余未做项见 §4（真机 Android、多浏览器、旧 token 真机） |
| 证据目录 | `docs/cloudbase-split/evidence/`（含 `screenshots/`）、`docs/cloudbase-split/reports/` |

判定口径：**PASS** = 有可复核证据且符合 PRD 断言；**部分** = 主链路通过但证据形式或覆盖范围不足；**未做** = 本轮未执行。

---

## 1. 概览

| 维度 | 结果 |
|---|---|
| 后端离线测试 | 204 passed / 13 skipped / 4 subtests（含新增边界、可见性、门禁负向用例） |
| 云端门控测试 | 12 passed（真实 CloudBase：云门控 5 + 并发 3 + 会话/练习边界 3 + 草稿可见性 1） |
| 云端 API 验收矩阵 | 44/44 PASS（RBAC + 内容工作流 + 幂等/冲突） |
| 数据迁移与校验 | 迁移报告 PASS；每次夹具清理后按源快照复跑 verify **PASS**（最近 `verify-20261220T132253Z641334`，含 Android 接入线上场景夹具清理与序列重对齐） |
| Android | JVM **218 tests / 0 fail**（原 211 + 新增 `PublishedSceneStoreTest` 7）；`assembleDebug` 成功（74,430,320 B）；模拟器端到端 PASS（`evidence/T05-android-e2e.md`）；**学习端接入 `/api/v1/scenes`** 后模拟器实测 PASS（`evidence/T05-w05-android-scenes.md`） |
| Web | 单测 4 passed；浏览器冒烟 PASS；构建产物无学习端 |
| Web 浏览器走查 | 内置 Chromium 4 角色矩阵 + 9 张截图（`evidence/screenshots/01-*.png`…`09-*.png`），W-01…W-04、W-07、W-08 逐条实测 |
| W-05 UI 发布链 | 同一浏览器内 5 张截图（`w05-01-draft-filled` … `w05-05-rollback-v3`）+ `evidence/T05-w05-publish-chain.md`：v1 建草稿→提交→审核→发布，改版 v2→审核→发布，回滚 v3；学习者端 `/scenes` 读到 `version=3` 且内容为 v1 原文；**Android 学习端**实测同一链（`evidence/T05-w05-android-scenes.md`，10 张 `w05-android-*.png`）：学堂显示发布版 v1→完成两阶段练习（独立答对 2/2，云端 `scene_practice_events` 落 1 行、App 云端记录可见）→ v2 后卡片/练习页为 v2 文案→回滚后回到 v1 文案→断网显示缓存与提示 |
| Android 模拟器 E2E | 11 张设备截图（`evidence/screenshots/android-*.png`）+ `evidence/T05-android-e2e.md`，云端落库逐表核对 |
| Android 学习端线上场景 | 10 张设备截图（`evidence/screenshots/w05-android-*.png`）+ `evidence/T05-w05-android-scenes.md`；本轮修复"学习端不读 `/scenes`"与"同短语内置内容抢占发布版"两个缺陷 |
| 性能 | 各端点均值 105–743 ms，P95 ≤ 824 ms |
| 密钥扫描 | 0 真实命中（仅 1 处文档占位符） |
| 回退演练 | SQLite 启动 + 注册/登录通过，随后恢复云模式 |

---

## 2. 验收矩阵逐项

### 2.1 Web 管理端（W）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| W-01 入口与路由 | P0 | **PASS** | 浏览器实测：`/` 未登录→登录页、登录后→`/admin`、`/admin` 硬刷新仍为管理界面、`popstate` 后地址与内容一致（`evidence/T05-web-walkthrough.md` §2、截图 `01`、`02`）；自动化 `web/tests/browser-smoke.mjs` 同步覆盖 |
| W-02 角色准入 | P0 | **PASS** | 4 角色浏览器登录矩阵（admin/editor/reviewer→`/admin`，student→403 页）：`T05-web-walkthrough.md` §1 + 截图 `02`–`06`；登录页无注册入口；`web/tests/admin-gate.test.mjs`（4 角色×路径 + 非法角色）与云端 5 身份断言一致 |
| W-03 移除 Web 学习端 | P0 | **PASS** | `/learn` 实测被改写为 `/admin`，无学习界面；`web/src` 无 `Learner.vue`；`npm run build` 产物仅 `index-BvOkQvf7.js`(81,850 B)+`index-CnVb4lJU.css`(11,406 B)，无 Learner chunk；走查网络只有 `/api/v1/*` |
| W-04 会话与退出 | P0 | **PASS** | ①过期 access+有效 refresh 续期：`tests/test_session_boundaries.py`（SQLite+CloudBase 两端）；②服务端撤销会话后刷新→登录页 +「登录状态已失效，请重新登录。」（截图 `07`）；③退出后 `back()` 不显示管理内容；④硬刷新保持登录（本轮修复内存态会话，见 §3） |
| W-05 管理端核心能力 | P0 | **PASS（API 44 项 + UI 全链）** | ①API 级：`evidence/T05-cloud-matrix.json` 44/44——建草稿→提交→自审 403→退回需原因 422→通过→发布→revision 409→改版→发布 v2→回滚→版本/审计列表。②UI 级（本轮补齐，`evidence/T05-w05-publish-chain.md`）：editor 建九字段草稿（#1/rev1）→提交（rev2）→reviewer 审核通过（rev3）→发布（rev4、线上版本 v1、发布记录 v1，截图 `w05-03`）→editor 改中文释义+提示、保存（rev5 草稿、旧版本仍在线）→提交（rev6）→admin 审核通过（rev7）→发布（rev8、线上版本 v2、记录 v2、`w05-04`）→回滚选 v1+填原因（rev9、线上版本 v3、记录 v3、审计 `rollback` 带原因，`w05-05`）；每一步审计链在页面上可见（`create/edit/submit/approve/publish/rollback`）。③学习者端可见性：student 账号 `GET /api/v1/scenes` → `total=1`、`version=3`、`content.meaning="赶上截止时间"`（回滚已生效）；④**Android App 学习端**（本轮修复接入，`evidence/T05-w05-android-scenes.md`）：学堂「线上发布场景」区显示发布版卡片（v1），点击进入练习（两阶段独立答对 2/2）并上行 `scene_practice_events`（`platform=android`），v2 发布后卡片/练习页显示 v2 文案，回滚后回到 v1 文案，断网时显示缓存并提示 |
| W-06 云后端下管理端可用 | P0 | **PASS** | 上述 44 项全部在 `data_backend=cloudbase` 的 8019 服务上执行；浏览器走查同样打 8019 |
| W-07 文案去学习化 | P1 | **PASS** | 目检 + 截图：登录页/拒绝页/404 页/顶部账号区文案清单见 `T05-web-walkthrough.md` §5，无"学习手账""开始一小课""注册学习账号"等表述；`title` 统一「WordFlow AI · 内容管理」 |
| W-08 `/login` 兼容 | P2 | **PASS** | 已登录访问 `/login` 被改写为 `/admin`（浏览器实测）；未登录访问 `/admin` 落到同一登录界面（同次走查） |

### 2.2 API 契约与 Android（A）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| A-01 契约冻结 | P0 | **PASS** | 后端 193 passed；`app/api/v1` 仅 `health.py`（+`data_backend`/`driver`）与 `auth.py`（diagnostics 增两字段）有改动，其余路由文件零改动；响应仍为 `{code,message,data}` |
| A-02 Android 不受影响 | P0 | **PASS** | `:app:testDebugUnitTest` **218 tests / 0 fail**（含新增 `PublishedSceneStoreTest` 7 条）；`assembleDebug` 成功（74,430,320 B）；模拟器实测 APK 覆盖安装后原登录态与本地数据可用（`evidence/T05-android-e2e.md` §1） |
| A-03 切库后关键链路 | P0 | **PASS** | 云端已验：注册、登录、`/auth/me`、设备上报、`/sync/push`、`/sync/pull`、/checkins 幂等、读取已发布场景、重复名 409；本轮补：**场景练习提交**（幂等重放、内容冲突 40991、平台归一为 other：`tests/test_session_boundaries.py::test_scene_practice_roundtrip`）、**登出后旧 access 立即 401/40102**（同文件 `test_logout_revokes_existing_access`）；**Android App 真实调用 `/api/v1/scenes`**：学堂线上区显示发布版、练习完成上行 `scene_practice_events`（`platform=android`），见 `evidence/T05-w05-android-scenes.md` |
| A-04 本地开发路径保留 | P0 | **PASS** | 回退演练：`DATABASE_URL=sqlite` 启动，`/health` → `data_backend=sqlite, db_ok=true`，注册+登录 200；pytest 默认即 SQLite 全绿 |
| A-05 会话一致性 | P1 | **PASS** | 同一套用例在 SQLite 与 CloudBase 各跑一遍：过期 access→401/40102、refresh 轮换后新 access 可用、重放旧 refresh→401/40106 且整族会话被撤销（`tests/test_session_boundaries.py`，两端各 3 条全绿） |

### 2.3 数据迁移（D）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| D-01 全库结构 | P0 | **PASS** | `reports/migration-20261220T095439Z856734.md`：27 业务表 + `alembic_version`，结构 diff 为空，索引/唯一/外键/检查约束齐备（PostGIS 3 张平台表白名单排除并写入报告） |
| D-02 全量数据 | P0 | **PASS** | 同报告：逐表 COUNT 源=目标（合计 27 行）、逐表内容哈希一致、6 个序列对齐 |
| D-03 经网关接入 | P0 | **PASS** | 仅改环境变量即切库；`/health/ready` → `database=postgresql, data_backend=cloudbase`；签到幂等、并发 publish 恰 1 个 200、并发重名恰 1 个 200、revision 冲突 409 均由云端用例覆盖 |
| D-04 可重复执行 | P0 | **PASS** | `apply` 重复运行结论 "already-at-head / 0 变更"（见报告 steps）；多次 `verify` 结果一致 |
| D-05 可恢复/可回退 | P0 | **PASS** | `evidence/T05-fallback-drill.txt` 完整演练；迁移前备份 `backup/20261220T092256Z202232/wordflow_backend.db` 可读、计数与源一致 |
| D-06 启动 schema 一致性 | P0 | **PASS** | 正常启动 ×N 幂等（`expected=27 / actual=27 / diff=[]`）；负向用例 `tests/test_schema_gate_negative.py`（7 条）：缺列、多列、类型漂移、未知业务表、版本落后（0004≠0009）均拒绝启动并给中文原因，平台表白名单不参与比对 |
| D-07 凭据仅环境变量 | P0 | **PASS** | 密钥扫描 0 真实命中；`.env` 被 `.gitignore` 覆盖；报告/日志只含 envId 与 request_id |
| D-08 部署运维说明 | P1 | **PASS** | `docs/cloudbase-split/05_HANDOVER.md` |
| D-09 AI 外发边界 | P1 | **PASS** | 验收前后 `token_usage_log` 均 = 1，无新增付费记录 |
| D-10 后端类型可观测 | P2 | **PASS** | `/health`、`/health/ready` 返回 `data_backend`/`driver`；`/admin/diagnostics` admin 可读，含 `data_backend`、`driver`，不含连接串 |

### 2.4 安全（S）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| S-01 管理接口鉴权 | P0 | **PASS** | 5 身份 × `/admin/users`、`/admin/scenes`、`/admin/diagnostics` + 角色改动接口，状态码逐一断言（`T05-cloud-matrix.json`）；anon 401、student 403、admin 200 |
| S-02 发布/草稿边界 | P0 | **PASS** | `tests/test_editorial_visibility.py`（SQLite+CloudBase 两端）：草稿态下学习者搜索 total=0、详情 404、`/admin/scenes` 403；提交后仍不可见；reviewer 通过+发布后 total=1、详情 version=1 |
| S-03 最小权限 | P0 | **PASS** | 云端 anon/authenticated 对所有业务表 SELECT/INSERT = false（64 行断言）；`web/dist`、`app/` 无网关地址或 Key；浏览器只调 `/api/v1/*` |
| S-04 迁移敏感数据 | P1 | **PASS** | 报告只含计数与内容哈希，无 `password_hash`/`refresh_token_hash` 原值；备份在 `.gitignore` 内 |
| S-05 旧会话策略 | P1 | **PASS（结论性）** | `JWT_SECRET` 未变更，`auth_sessions`（4 行）、`login_logs`、`user_devices` 原样迁移 → 旧 token 继续有效，无需全端重登（未逐设备实测） |

### 2.5 迁移工具（M）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| M-01 一键工具 | P0 | **PASS** | `tools/cloudbase_migrate.py` 5 子命令；默认 dry-run，`--apply` 才写；`verify` 独立只读可跑 |
| M-02 迁移报告 | P0 | **PASS** | `reports/migration-20261220T095439Z856734.{json,md}`：时间、envId、alembic 版本、逐表行数、结构 diff、序列、结论、耗时 |
| M-03 证据可复跑 | P0 | **PASS** | 交付前复跑 `verify --sqlite-src <备份>` → PASS（`verify-20261220T101751Z032946`）；文档落盘后再复跑（`verify-20261220T102922Z288163`）；W-05 UI 走查夹具清理后复跑 PASS（`verify-20261220T114205Z604426`）；Android 学习端接入实测夹具清理后复跑 PASS（`verify-20261220T132253Z641334`），历次首跑若仅序列 drift、重对齐后即 PASS |
| M-04 零副作用 | P0 | **PASS** | 迁移/校验只读源库（打开方式为只读副本）；云端无多余业务表；无付费调用 |
| M-05 工具可测 | P1 | **PASS** | `tests/test_cloudbase_migrate.py`、`test_cloudbase_adapter.py`、`test_cloudbase_schema_fingerprint.py` 离线全绿 |

### 2.6 质量属性（N）

| 编号 | 优先级 | 结论 | 证据 |
|---|---|---|---|
| N-01 性能 | P1 | **PASS** | `evidence/T05-perf.json`：5 次采样均值/P95 均远低于目标 |
| N-02 往返约束 | P1 | **PASS** | `evidence/T05-query-count.json`：单请求 1–6 条 SQL（=往返） |
| N-03 可维护性 | P1 | **PASS** | 切换只经 `DATABASE_URL`；`cloudbase` 分支仅出现在 `app/database/session.py`、`app/main.py`、`app/core/config.py` 与适配层，业务模块 0 处；Alembic 仍是唯一结构事实来源 |
| N-04 可测试性 | P1 | **PASS** | 默认 `pytest -q` 无凭据全绿；云用例 `RUN_CLOUDBASE_TESTS=1` 门控，使用 `qa_*` 夹具并自清理 |
| N-05 可运维性 | P1 | **PASS** | `05_HANDOVER.md` §5 检查清单、失败处置表 |
| N-06 可观测 | P2 | **PASS** | `evidence/T05-observability-drill.txt`：故障注入代理把网关改成 502 后，`/health/ready` 正确降级（code 50300，不误报 500），写请求 500 且响应头 `X-Request-Id` 与日志中 `request crashed` / `Unhandled backend error` 同一 id，traceback 直指 `GatewayError`。本轮补齐 request_id 中间件 |

---

## 3. 关键缺陷与修复（本轮验收发现）

| 现象 | 根因 | 修复 | 复验 |
|---|---|---|---|
| 云模式启动 500 / 网关报语法错 | `schema_gate` 用 SQLAlchemy 反射，PG 方言发出 `ANY (ARRAY[$1,…])` 数组绑定，网关不支持 | 改为单条无绑定 `information_schema.columns` 查询 + 类型归一化（`_type_key`/`_normalize_type`），并排除 PostGIS 平台表 | 启动成功，`expected=27/actual=27/diff=[]` |
| 结果列错位（把 `action` 当 int 解析） | 网关 JSON 行对象键按字母排序，SQLAlchemy 按列位绑类型处理器 | `dbapi.Cursor` 解析 SELECT/RETURNING 列序并重排 description/行元组 | 迁移校验 27 表内容哈希一致 |
| 零行查询报 `NoSuchColumnError` / 500 | 零行时 description 只有 1 个占位列，ORM 无法按列数映射 | 零行时按 SQL 解析出正确列数与列名（无法命名的列用 `_col<i>` 占位） | 注册/登录/场景列表恢复正常 |
| 读 JSON 列 500（`json.loads(dict)`） | 网关把 JSON 列直接解码为对象，SQLAlchemy JSON 处理器仍按字符串解析 | 方言新增 `CloudBaseJSON.result_processor`，dict/list 直接返回 | 内容工作流（版本/审计/发布）全通 |
| `verify` 报序列未对齐 | 任何"插入后删除"都会让 `last_value` 前进 | 用 `align_sequences(apply=True)` 或 `setval(seq, max+1, false)` 重对齐 | 复跑 PASS |
| **Web 一刷新就退出登录**（W-04 ④/W-01 ③ 实测失败） | access/refresh 只存在 `api.ts` 的模块内存变量里，硬刷新全部丢失 | `sessionStorage` 存 `{access_token, refresh_token, user}`，新增 `restore()` 首屏恢复 + `guard()` 重新校验；失效时 `clear(true)` 回登录页并提示 | 硬刷新 `/admin` 保持登录；撤销会话后回登录页（`T05-web-walkthrough.md` §6） |
| **云端多一列不会被拒绝启动** | `compare_fingerprints` 只比对"期望列是否齐全"，多余列被静默忽略 | 补"存在多余列"分支 + 7 条负向单测 | `test_schema_gate_negative.py` 7 passed |
| **「服务正常 · not_ready」自相矛盾文案** | `/health/ready` 在 DB 探测失败时仍回 HTTP 200、只改 `data.status`；Android `pingServer` 前缀写死「服务正常」 | 前缀跟随 `status`（`ready`→服务正常，否则服务异常） | 重建 APK 实测正常态「服务正常 · ready」（`T05-android-e2e.md` §3） |
| **Android 学习端看不到管理端发布的场景** | App 只读内置 `StudySceneCatalog`（6 个）+ `raw/*.json` 场景库，从未请求 `/api/v1/scenes`；「学习者端可见性」此前只有 curl/测试级证据 | 新增 `SceneDtos`、`WordFlowApiService.publishedScenes`、`PublishedSceneStore`（校验/归一/缓存）、`PublishedSceneRepository`（登录态拉取、按服务器 URL 缓存、失败回退）；学堂新增「线上发布场景」区（卡片、状态行、搜索、离线提示）；`PublishedSceneStoreTest` 7 条 | 模拟器实测 v1/v2/回滚 v3/离线缓存全通过（`T05-w05-android-scenes.md`） |
| **点已发布卡片却打开内置旧场景** | 内置 `learn_phrases.json` 已有同短语 `meet the deadline`，`MemoryActivity` 合并场景库时内置优先，按短语命中内置条目（详见 `w05-android-00-before-fix-bundled-collision.png`） | 合并顺序改为已发布场景置首（`PublishedSceneStore.snapshot()` 先于 `LearnContent.library` 等） | 重装后点卡片显示发布版「项目周会 / We must meet the deadline…」；单测 `publishedCardWinsOverABundledSceneWithTheSamePhrase` 锁定 |

---

## 4. 未完成清单（诚实口径）

1. **Android 真机端到端**：模拟器（`Medium_Phone`，x86_64）已跑通「安装→指向云后端→登录→设备上报→签到→同步→词汇证据上行→设备会话撤销→退出」全链路（`evidence/T05-android-e2e.md`），以及「学堂同步并展示已发布场景→练习上行→改版 v2→回滚 v3→断网缓存兜底」（`evidence/T05-w05-android-scenes.md`）；真机的后台保活、TTS、通知差异仍未覆盖。附带限制：本机 `10.0.2.2:8019` 不可达，须用 `adb reverse tcp:8019 tcp:8019` + `127.0.0.1:8019`。
2. **浏览器矩阵单一**：只走了内置 Chromium 桌面视口（774×690），未覆盖 Firefox/Safari/移动端（W-05 的 UI 发布链同样只在该视口完成）。
3. **S-05 旧 token 逐设备实测**：`JWT_SECRET` 未变、`auth_sessions` 原样迁移，结论成立但未在真机上验证旧 token 仍可访问（模拟器上登录态跨重启存活已验）。
4. **序列严格对齐需人工维护**：任何"写入后删除"的流量都会让 `last_value` 前进，交付后跑 `verify` 前需先重对齐（见 `05_HANDOVER.md` §4.3）。
5. **Android 线上场景的同步时机/覆盖规则（本轮新增实现，如实记录局限）**：仅进入学堂页时拉取一次（无下拉刷新/定时同步）；未登录不显示；已发布版本会覆盖内置库里同短语条目；线上场景无自带配图（走场景匹配/联网取图）；练习事件里 `target` 记为整条短语是 App 存量约定（Web/API 级为单词），未改。详见 `evidence/T05-w05-android-scenes.md` §5。

以上不影响"后端已切云 + 数据与源快照一致 + 管理端可用 + 学习端可见发布内容"的核心结论；按 PRD Exit Criteria 记为待补/已知项。

---

## P10（2026-12-20）· 线上场景同步与生命周期 / 账号隔离 / Web 学习端与管理端 / 云数据治理

### 1. 本轮交付与验收结论

- 详见 `docs/acceptance/P10/00_验收总报告.md`、`01_24项E2E验收报告.md`、`02_缺陷修复报告.md`、`03_测试报告.md`、`04_数据一致性验证报告.md`、`05_截图与证据索引.md`、可视化 `docs/acceptance/P10/验收报告.html`；开发文档 `docs/development/P10/01…08`。
- **已完成并实测**：Android 学堂下拉刷新/回前台 5 分钟陈旧刷新/网络恢复补同步/15s 节流 + 2s→60s 指数退避/in-flight 合并/200×50 分页整批替换/失败保留旧缓存/空列表与失败区分/冷启动离线/重试；缓存作用域 `baseUrl|userId` + 退出登录清空磁盘缓存；按 `lesson_json` 身份打开发布场景；后端 `unpublish`（reason 必填 422 42211）/ `relist` 与权限 403 40311、offline 编辑 409；Web `/learn`（签到、概览、场景搜索、两阶段练习 UUID 幂等、学习记录分页+/sync/pull 合并、同步状态）；Web `/admin` 下架/重新上架（原因必填 + 后果确认文案）；`-PwordflowP10QA=true` 隔离包；`Start-P10.cmd`/`Stop-P10.cmd`；`outputs/P10/`（APK×2、web-dist、SHA256SUMS、README）。
- **未完成（如实）**：22 项同步矩阵完成 3（场景练习记录、每日签到、连续签到）/ 部分 4（用户资料、场景掌握、学习统计、偏好设置）/ 未实现 15；Web 词汇/FSRS/计划/收藏/生词本/错词/AI 记录/日历/时长/真题/错题本/成就未做；管理端分类/难度/标签/封面/配图/批量导入导出/预览/版本 diff/数据面板未做；AI 新需求未做（DeepSeek 配置保留、未付费调用）；E2E-11 被 `editorial_scenes.phrase_key` 唯一约束阻塞（未迁移）；E2E-06 因管理端无配图阻塞；E2E-12/13/15/17/18/19/20/23 NOT TESTED；Firefox/WebKit、Android Instrumentation、`npm ci` 干净安装、真机未测；已知外观缺陷 U1：`MemoryActivity` 线上来源卡片头部仍显示「本地原创」。
- **24 项 E2E 汇总**：PASS 11（01 接口级、04、07、08、09、10、14、16、21、22、24）· FAIL 0 · BLOCKED 2（06、11）· NOT TESTED 11（02、03、05、12、13、15、17、18、19、20、23）。

### 2. 测试数据（2026-12-20，本机）

| 端 | 结果 |
|---|---|
| Android JVM 单测 | 227 tests / 41 classes / 0 fail / 0 error / 0 skipped |
| Android Lint | exit 0，0 errors / 634 warnings |
| Android 包 | `outputs/P10/WordFlow-AI-P10-debug.apk` 73,024,059 B（`com.myapp.myapplication` 1.7.2/23，SHA256 `94ee8d0f…c23b7c4`）；`WordFlow-AI-P10-isolated.apk` 72,836,759 B（`com.myapp.myapplication.p10qa`，SHA256 `5c56b65e…0776c44`） |
| 后端 pytest | 205 passed / 13 skipped |
| Web | `npm test` 5 pass；`npm run build` 成功（index 709 B / css 12,753 B / js 100,993 B） |
| 浏览器真实后端（系统 Chrome 159） | `web/tests/p10-real-backend.mjs` 14/14 PASS（`docs/acceptance/P10/web-real-results.json`）；`p10-real-admin.mjs` 6/6 PASS（`web-real-admin-results.json`）；五宽度 360/390/768/1280/1920 无溢出 |
| 模拟器（隔离包，AVD Medium_Phone API 37，云 8019） | v1→v2→回滚 v3→下架→上架→停后失败态/缓存/重试→冷启动离线→恢复→A/B/A 隔离恢复→回前台节流，PASS（`evidence/screenshots/p10-android-*.png` 16 张） |

### 3. 云数据治理与本轮口径变化

- 两轮 QA run（`p10e2a` Android、`p10e2b` Web 复跑）清理：`_p10_e2e_http.py cleanup` + `_p10_qa_accounts.py cleanup <run>` 均 `0 residue`（含超时孤儿账号）；`_p10_realign.py` → `misaligned: 0`；最终 `verify-20261220T155254Z955389` **PASS errors=[]**，行数与源快照一致（users 3 / login_logs 6 / auth_sessions 4 / user_devices 3 / user_profiles 3 / user_settings 3 / scene_practice_events 1 / 其余 0）；历史 `qa1430_k7m2` 按基线保留；`_qa_web_accounts.json` 为 `{}`。
- 本轮无 schema 迁移（Alembic head 仍 `0009`）；迁移/回滚沿用 `tools/cloudbase_migrate.py` 与 alembic，说明见 `docs/development/P10/07_数据库迁移与回滚说明.md`。
- 上文第 4 节「未完成清单」第 5 条（Android 线上场景仅进入时拉一次）已由 P10 关闭；浏览器矩阵仍仅 Chromium 引擎（plus：系统 Chrome 159），Firefox/WebKit 仍待补。
- 启停：工程根 `Start-P10.cmd` / `Stop-P10.cmd`（只停本项目 8019/4173 进程）已实测；交付时 8019 ready（cloudbase 驱动）、4173 HTTP 200。

---

## P11 验收补充（2026-12-21）

### 1. 交付与结论

- 详见 `docs/acceptance/P11/00_验收总报告.md`、`01_九条E2E验收报告.md`、`02_缺陷修复报告.md`、`03_测试报告.md`、`04_数据一致性验证报告.md`、`05_截图与证据索引.md`、可视化 `docs/acceptance/P11/验收报告.html`；开发文档 `docs/development/P11/01…07`；交付包 `outputs/P11/`（`README.md`、`web-dist/`、`SHA256SUMS.txt`、结果 JSON；本轮 Android 源码未改、无新 APK）。
- **已完成并实测**：学习画像（7 维度 27 指标，空数据「数据不足」，`memory_probability=null` 不冒充）；每日计划（优先级/去重/上限/预算上限顺延/空计划原因/指纹幂等）；全部调整动作（完成幂等、改预算保留已完成、更换、暂不推荐、延期、减少任务、休息日、恢复默认）；薄弱项 7 类错因 + 5 题型专项训练（隐藏答案、不改 FSRS）；AI 教练（默认 mock、replay 夹具；白名单脱敏；13 项校验；空值/坏 JSON/缺词/超时/上游异常降级本地规则建议且不写缓存与正式记录；缓存幂等；限流 20/300s；取消；历史；账号隔离）；统计 7/30 天 5 指标（分子分母/来源/去重/数据不足）；Web `P11.vue` 四子页接入 `Learner.vue`「智能计划」tab。
- **九条必验链**：**8 PASS（P11-01/02/03/05/06/07/08/09）· 1 BLOCKED（P11-04）· 0 FAIL**；共 108 项检查 107 项通过。P11-04 的 API/同步通道 9/9 通过（含 `/sync/pull` 拉到 `p11_plan`/`p11_drill`、专项练习不改 FSRS），阻塞原因为 Android 仍为 P10 构建无 P11 界面，且 AVD 启动因宿主 C 盘仅约 0.83 GB 可用失败（`docs/acceptance/P11/emulator-blocked.log`）。
- **未完成（如实）**：Android P11 原生界面；模拟器实测、Instrumentation、真机；AI `real` 付费模型（未授权）；Firefox/WebKit；性能压测；记忆概率（按设计不提供）。

### 2. 测试数据

| 端 | 结果 |
|---|---|
| Android JVM 回归 | 41 classes / 227 tests / 0 fail / 0 skip（BUILD SUCCESSFUL；本轮 Android 未改） |
| Android 模拟器 | BLOCKED：`FATAL | Your device does not have enough disk space to run avd: Medium_Phone`（C 盘可用 869,179,392 B，退出码 1） |
| 后端 pytest | P11 单测 11 passed（`tests/test_p11.py`）；全量 215 passed / 13 skipped |
| Web | `npm test` 5 pass；`npm run build` 成功（`index-DMugVuwq.js` 131.96 kB / `index-DkSu4KK3.css` 14.26 kB）；`outputs/P11/web-dist/` |
| 浏览器真实后端（系统 Chrome 159） | `web/tests/p11-real-backend.mjs` **33/33 PASS**（`docs/acceptance/P11/web-p11-results.json`）；360/768/1280/1920 宽度无横向溢出；截图 13 张 |
| 云端 HTTP 实测（隔离 `qa_p11a_*`，经 8019 → 云库） | `_p11_e2e_http.py` **8 PASS / 0 FAIL / 1 BLOCKED**（`docs/acceptance/P11/p11-live-results.json`） |

### 3. 云数据治理（P11）

- `_p10_qa_accounts.py cleanup p11a` → `clean: run p11a removed, 0 residue`（清理 43 个 `qa_p11a_*` 账号及关联行，含 `sync_changes.p11_%` 384 行）；另删除 `ai_response_cache` 中 `task_type LIKE 'p11_%'` 8 行；复查 qa 账号 0、p11 sync_changes 0、p11 cache 0。
- `_p10_realign.py` → `misaligned: 0`。
- 对旧基线 `cloudbase_migrate.py verify --sqlite-src backup/20261220T092256Z202232/wordflow_backend.db` 为 **FAIL，但差异仅来自 2026-12-21 公网 CloudRun 部署后运维独立创建并审计的首个管理员账号 `wf_admin_***`**（`users 3→4`、`account_role_audit 0→1`、`login_logs 6→8`、`auth_sessions 4→5`、`user_devices/user_profiles/user_settings 3→4`、`token_usage_log/ai_response_cache 1→2`），**不属于 P11 QA 数据、未改动该账号**；报告 `reports/verify-20261220T165909Z840845.md/.json`；核对记录 `docs/acceptance/P11/cloud-cleanup-check.json`。
- 本轮无 schema 迁移（Alembic head 仍 `0009`）；P11 数据存于既有 `sync_changes`（`entity_type` 前缀 `p11_`）与 `ai_response_cache`（`task_type` 前缀 `p11_`）；回滚说明见 `docs/development/P11/07_数据库变更与回滚说明.md`。

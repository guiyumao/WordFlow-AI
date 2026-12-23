# 交付与运维说明：CloudBase PostgreSQL 后端

| 项 | 内容 |
|---|---|
| 文档 | `docs/cloudbase-split/05_HANDOVER.md` |
| 适用版本 | 后端 `app_version=1.3.0`，Alembic head `0009` |
| 目标环境 | CloudBase `envId=large-thrush-d8gil8soie2e28e0e`（SHARED PostgreSQL，无 TCP，只有 HTTP 网关） |
| 密钥 | 只存在本机 `wordflow-backend/.env` 的 `CLOUDBASE_API_KEY`，本文不记录任何密钥值 |

---

## 1. 两种启动方式

前置：`cd wordflow-backend`，使用仓库内虚拟环境 `.venv`。

### 1.1 云模式（当前默认）

`.env` 关键行（只列变量名与含义）：

```
DATABASE_URL=postgresql+cloudbase://<envId>
CLOUDBASE_API_KEY=<972 字符 JWT，服务端专用，勿入前端/日志/文档>
PORT=8019
JWT_SECRET=<64 字符>
```

启动：

```powershell
cd wordflow-backend
.\.venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8019
```

自检（真实前缀是 `/api/v1/...`）：

```powershell
(Invoke-WebRequest http://127.0.0.1:8019/api/v1/health).Content
(Invoke-WebRequest http://127.0.0.1:8019/api/v1/health/ready).Content
```

期望：`{"code":0,...,"data_backend":"cloudbase","driver":"cloudbase","db_ok":true}`；
`ready` 额外给出 `"database":"postgresql"`。

启动期还会跑 schema gate：读 `alembic_version`（必须 = 0009）、比对 27 张业务表列指纹（排除 PostGIS 平台表）、多余表告警。任一不符则拒绝启动并打印中文原因。

### 1.2 SQLite 模式（本地开发 / 回退）

把 `DATABASE_URL` 改成 `sqlite:///./wordflow_backend.db` 后按上面同样命令启动；
`/api/v1/health` 应返回 `data_backend=sqlite, driver=pysqlite`，Alembic 在 SQLite 上仍可升级到 head。

切换前先确认没有进程在写目标库（停掉 8019 端口的旧进程：`Get-NetTCPConnection -LocalPort 8019`）。

---

## 2. 网关语义（已实测，务必遵守）

| 事实 | 影响 |
|---|---|
| 端点 `POST https://<envId>.api.tcloudbasegateway.com/v1/rdb/exec-pgsql`，一次只能一条语句，没有跨语句事务 | 适配层把 `commit/rollback` 做成空操作；批量操作要能重入 |
| payload 必须带 `"role": "cloudbase_postgres"` | 不带 role 会降级到 `cloudbase_read_only_user_*`，对业务表无权限（42501） |
| 返回的 JSON 行对象键**按字母序**排列 | 适配层按 `SELECT/RETURNING` 列序重排 `description` 与行元组 |
| JSON/JSONB 列返回的是已解码对象 | 方言 `CloudBaseJSON.result_processor` 直接返回 dict/list |
| 零行 SELECT 不返回列元数据 | 适配层从 SQL 文本解析列数与列名（不可命名的列用 `_col<i>`） |
| 不存在 `information_schema.indexes` | 查索引请用 `pg_indexes` |
| 平台对象 `spatial_ref_sys`、`geography_columns`、`geometry_columns` 常驻 | schema gate 与报告都按白名单排除 |

---

## 3. 回退到 SQLite（已演练）

1. 备份 `.env`；把 `DATABASE_URL` 改为 `sqlite:///./wordflow_backend.db`；
2. 杀掉 8019 监听进程，重新启动；
3. 验 `/api/v1/health` → `data_backend=sqlite, db_ok=true`（演练记录：`evidence/T05-fallback-drill.txt`）；
4. 恢复 `.env` → 重启 → `/api/v1/health/ready` → `database=postgresql, data_backend=cloudbase`。

注意：迁移是**只读源库**的，SQLite 里的数据没有被删除，回退后仍是迁移时刻的完整数据；但迁移之后在云端新产生的业务行不会自动回流到 SQLite。

---

## 4. 复跑迁移与校验

### 4.1 命令

```powershell
cd wordflow-backend
.\.venv\Scripts\python.exe tools\cloudbase_migrate.py backup          # 备份 SQLite（含 WAL checkpoint + integrity_check）
.\.venv\Scripts\python.exe tools\cloudbase_migrate.py preflight       # 只读预检
.\.venv\Scripts\python.exe tools\cloudbase_migrate.py apply --apply   # 显式写云端
.\.venv\Scripts\python.exe tools\cloudbase_migrate.py verify --sqlite-src ..\docs\cloudbase-split\backup\<ts>\wordflow_backend.db
.\.venv\Scripts\python.exe tools\cloudbase_migrate.py rollback --drop-schema --confirm   # 危险：清空业务表后重放
```

不带 `--apply` 一律 dry-run；报告落 `docs/cloudbase-split/reports/`（JSON + MD，只含 envId、计数、哈希）。

### 4.2 判读

- `status=PASS` 且 `errors=[]` 才算通过；
- `row_counts`/`source_row_counts` 逐表相等、`content_hashes_*` 逐表相同；
- `permissions.violations=[]`（anon/authenticated 无 SELECT/INSERT）；
- `invariants` 两项 `violations=0`；
- 未传 `--sqlite-src` 时会跳过行数/哈希比对（只校验结构与序列），**交付验收请务必带源快照**。

### 4.3 序列漂移（重要）

校验口径要求 `last_value = max(id)+1 且 is_called=false`。任何"插入后删除"的流量（包括跑验收脚本、删测试账号）都会让序列前进从而报"序列未对齐"。处理：

```powershell
# 逐序列重对齐（示例，table/col/seq 需对应）
.\.venv\Scripts\python.exe -c "from sqlalchemy import text; from app.database.session import engine; \
conn=engine.begin(); c=conn.__enter__(); mx=c.execute(text('select coalesce(max(id),0) from login_logs')).scalar(); \
c.execute(text('select setval(:s,:v,false)'),{'s':'login_logs_id_seq','v':int(mx)+1})"
```

或用工具层 `tools.cloudbase_common.align_sequences(engine, apply=True, tables=...)`（注意：需要 `import app.main` 以注册全部模型，否则 editorial 三张表不在 metadata 里）。

最省事的做法是 `wordflow-backend/_qa_w05_cleanup.py`：删除 W-05 夹具（`editorial_releases`/`editorial_scene_audit`/`editorial_scenes` 里 id=1 或 `phrase_key='meet the deadline'` 的行），再遍历 `information_schema.columns` 中所有 `nextval(...)` 默认值的列统一 `setval(max+1,false)`，最后打印 `misaligned: N` 自检（本机实测 0，`login_logs` 回到 6 行基线）。删除 `qa_web_*` 账号要在重对齐之前做，否则账号登录日志删除后序列又要再对齐一次。
删测试账号用 `_qa_web_walk.py delete`（或 `orphans` 复查）；它现在按 `information_schema.columns` 中**所有带 `user_id` 列的表**逐表清理，不再依赖白名单——本轮补上了原先漏掉的 `scene_practice_events`、`mastery_evidence` 等表（此前 `delete` 后这些表仍有行挂到已删账号上）。

---

## 5. 迁移前 / 后检查清单

| 阶段 | 检查 |
|---|---|
| 迁移前 | ① `backup` 成功且 integrity_check=ok；② 8019 服务已停（避免边迁边写）；③ `.env` 有 `CLOUDBASE_API_KEY`；④ `preflight` PASS |
| 迁移中 | ① 每批 DDL 后查 `alembic_version`；② 建表后立即 REVOKE + ENABLE RLS（工具已内置）；③ 失败先看报告 `errors`，不要盲目重跑 |
| 迁移后 | ① `verify --sqlite-src` PASS；② `/api/v1/health/ready` 显示 cloudbase；③ 登录 + 管理端列表可用；④ 序列对齐 |
| 切流后 | ① 观察 `login_logs`/`sync_operations` 是否增长；② 连续 2 次 `verify` 结果一致；③ 备份目录可读 |

---

## 6. 失败处置表

| 现象 | 判定 | 处置 |
|---|---|---|
| `42501 permission denied` | 请求没带 `role` 或用了只读角色 | 检查 `dbapi._ADMIN_ROLE`，payload 必须带 `"role":"cloudbase_postgres"` |
| `22P02 malformed array literal` / `ANY (ARRAY[...])` | 网关不支持数组绑定参数 | 改写为逐值查询或 `string_to_array`，避免 `= any($1)` |
| `NoSuchColumnError` / 500 于空结果查询 | 零行列数推导失败 | 检查该 SQL 是否可被 `result_column_order` 解析（`SELECT *` 无法解析列名） |
| `TypeError: the JSON object must be str...` | JSON 列返回对象 | 确认方言 `CloudBaseJSON` 生效（`driver=cloudbase`） |
| `verify` 报"序列未对齐" | 插入删除导致 drift | 见 §4.3 重对齐后复跑 |
| 启动即失败、日志提示 schema/版本不符 | 云端结构与模型或 Alembic 不一致 | 先 `verify` 定位差异，再决定 `apply` 还是 `rollback --drop-schema --confirm` |
| 网关 5xx / 超时 | 网关侧抖动 | 只读语句已内置 2 次指数退避重试；写语句**不重试**，需人工确认后再执行 |
| MCP `applyMigration` 失败 | 名称含数字/未 confirm | `migrationName` 只能小写字母 + 下划线；必须 `confirm=true`，再轮询任务状态 |

---

## 7. 测试怎么跑

```powershell
cd wordflow-backend
.\.venv\Scripts\python.exe -m pytest -q                       # 离线：204 passed / 13 skipped（云用例自动 skip）
$env:RUN_CLOUDBASE_TESTS="1"
$env:CLOUDBASE_TEST_DATABASE_URL="postgresql+cloudbase://<envId>"
.\.venv\Scripts\python.exe -m pytest tests\test_cloudbase_cloud.py tests\test_cloudbase_concurrency.py tests\test_session_boundaries.py tests\test_editorial_visibility.py -q
Remove-Item Env:\RUN_CLOUDBASE_TESTS, Env:\CLOUDBASE_TEST_DATABASE_URL
```

- `tests/conftest.py` 对云目标有护栏：`data_backend_name()=="cloudbase"` 时**绝不 TRUNCATE**；
- 云用例使用 `qa_*` 夹具账号，teardown 删除自己创建的行（`test_session_boundaries` / `test_editorial_visibility` 同样如此）；跑完云用例后仍建议 `_qa_realign*.py` 重对齐序列再 `verify`。

### 7.1 前端（管理端）怎么起

```powershell
cd web
npm test                       # node --test，4 passed
npm run build                  # 产物 dist/，无 Learner chunk
$env:WORDFLOW_BACKEND="http://127.0.0.1:8019"
npm run preview -- --port 4173 # 也可以用 node node_modules/vite/bin/vite.js preview ...
```

`vite.config.ts` 把 `/api/v1` 代理到 `WORDFLOW_BACKEND`；浏览器访问 `http://127.0.0.1:4173/`。
会话保存在 `sessionStorage`（键 `wordflow.web.session`），关标签页即失效；同一标签页内刷新/前进后退保持登录。

### 7.2 Android 模拟器怎么连本机云后端

```powershell
$adb = "C:\Users\wdx\AppData\Local\Android\Sdk\platform-tools\adb.exe"
& $adb devices                                   # emulator-5554
& $adb install -r app\build\outputs\apk\debug\app-debug.apk
& $adb reverse tcp:8019 tcp:8019                 # 关键：设备 localhost → 宿主机 8019
& $adb shell am start -n com.myapp.myapplication/.MainActivity
```

App 内「我的 → 服务器设置」填 `http://127.0.0.1:8019/` 后保存，再到「账号与数据同步」看「服务正常 · ready」。

- **本机实测 `http://10.0.2.2:8019/` 不通**（`failed to connect ... after 15000ms`），即使宿主机已在 `127.0.0.1:8019` 监听；换 `adb reverse` 即通。换机器/重启模拟器后 reverse 需重做。
- 端到端结果与截图见 `evidence/T05-android-e2e.md`。
- **启动模拟器前先看 C 盘剩余空间**：emulator 自检 `hasSufficientDiskSpace` 要求约 ≥ 2 GB，本轮曾因只剩 1.75 GB 拒绝起机；清理 `%TEMP%\AndroidEmulator`、pytest 缓存等到 ~4.5 GB，并删 AVD 目录里的 `multiinstance.lock` 后起机正常（`emulator-5554`，1080×2400）。
- **学习端线上场景**：进「学堂」时 App 会调 `GET /api/v1/scenes?limit=200`，把管理端已发布场景放进顶部「线上发布场景」区；缓存写 SharedPreferences `wf_published_scenes`（按服务器 URL 隔离），断网时回退缓存并显示「暂时连不上服务器，已显示上次同步的线上场景（N 条）」。点卡片进入的练习页**以已发布版本为准**（同短语的内置条目被覆盖，见 `04_ACCEPTANCE.md` §3 缺陷表）。实测流程与截图见 `evidence/T05-w05-android-scenes.md`。
- 模拟器实测常用命令（PowerShell）：`adb shell input tap x y` 用设备像素（截图为 900×2000 时乘 1.2）；`adb shell input text` 里空格写 `%s`；`adb shell input keyevent 111` 收起键盘；看 App 本地库用 `adb shell run-as com.myapp.myapplication`（库名随账号 hash 变化）。

---

## 8. 会话与账号策略（S-05 / Q-03）

- `JWT_SECRET` 未变更，`auth_sessions`（4 行）、`login_logs`（6 行）、`user_devices`（3 行）原样迁移；
- 因此迁移**不要求**所有端重新登录：旧 access/refresh token 继续有效，直到其 TTL 到期或主动登出；
- 如需强制全端重登：轮换 `JWT_SECRET` 并清空 `auth_sessions`（会立刻使全部旧 token 失效）。

---

## 9. 决策记录与遗留

| 编号 | 事项 | 结论 |
|---|---|---|
| Q-02 | 网关是否只读 | **可写**：payload 带 `role=cloudbase_postgres` 即可 DDL/DML（上一版笔记的"只读"结论已更正） |
| Q-03 | 会话策略 | 沿用 `JWT_SECRET` + `auth_sessions`，不强制重登 |
| Q-07 | 迁移窗口 | 迁移期间停 8019，迁移后恢复 |
| Q-09 | 环境级 `ALTER DEFAULT PRIVILEGES` | **未启用**；新建对象需按清单逐个 REVOKE + ENABLE RLS（迁移工具已内置该步） |
| Q-10 | `sync_service` progress 插入改 `ON CONFLICT DO NOTHING` | **未改**；云模式并发重复 push 由 `operation_id` 幂等 + 409 兜底，已在云端用例中验证收敛 |
| Q-12 | 是否向 Web/anon 开放 GRANT+RLS | **未开放**：anon/authenticated 对所有业务表 0 权限，后端一律以服务端管理员角色访问 |

遗留（非阻塞，与 `04_ACCEPTANCE.md` §4 对应）：

1. Android 真机未跑端到端（模拟器 `Medium_Phone` 已跑通安装→登录→设备上报→签到→同步→设备撤销→退出，见 `evidence/T05-android-e2e.md`；并已实测学习端接入管理端发布场景 v1→v2→回滚 v3→离线缓存，见 `evidence/T05-w05-android-scenes.md`；真机后台保活/TTS/通知差异未覆盖）；
2. W-05 发布链已在 UI 中逐击走完（v1 建稿→提交→审核→发布、v2 改版→发布、回滚 v3，`evidence/T05-w05-publish-chain.md`），并在 Android 模拟器上复验「发布→学习端可见→练习上行」；剩单浏览器/单视口限制；
3. 浏览器只覆盖 Chromium 桌面视口；
4. S-05 旧 token 未在真机上验证（模拟器上登录态跨进程重启存活已验）；
5. 序列严格对齐需要人工维护（任何写入后如有删除，请重对齐再 `verify`）；
6. Android 线上场景只在进入学堂页时同步一次（无下拉刷新/后台轮询，改版后需退出重进）；未登录（访客）不显示；已发布版本会覆盖内置同短语条目；线上场景无自带配图；练习事件 `target` 记为整条短语属 App 存量约定。

---

## 10. 可观测性与前端会话（本轮新增，排查时先看这里）

### 10.1 每个请求都有 request_id

- 中间件为每个请求生成 12 位十六进制 id，写入 `request.state.request_id`；
- 成功响应带 `X-Request-Id` 头；5xx 也会带（异常处理器显式回填）；
- 日志格式：`request method=GET path=/api/v1/... status=200 duration_ms=12.3 request_id=...`，
  失败时另有 `request crashed ...` 与 `Unhandled backend error method=... path=... request_id=...`；
- 注意：项目未调用 `logging.basicConfig`，root logger 默认 WARNING，**常规 200 的 INFO 行默认不打印**；
  需要访问日志时在部署侧配置日志级别，代码已经发出。

排查顺序：客户端 `X-Request-Id` → 在同一次启动的日志里 grep 该 id → 看 traceback 根因（通常是
`app.database.cloudbase.dbapi.GatewayError`，其 message 里带网关 HTTP 状态）。

### 10.2 启动门禁现在也会拒绝"多出来的列"

`compare_fingerprints` 除了检查缺列/类型不一致/未知业务表，还会报 `<table>.<column> 存在多余列`。
负向用例见 `tests/test_schema_gate_negative.py`（7 条）。这意味着：**在云端手工加列而不同步改模型，
下次启动会直接被拒绝**，先改模型和迁移，再执行。

### 10.3 前端会话存在 sessionStorage

- 键：`wordflow.web.session`，值 `{access_token, refresh_token, user}`；
- 首屏 `restore()` 先恢复身份避免登录页闪烁，随后 `guard()` 调 `/auth/me` 复核；
- access 过期→自动 `/auth/refresh`；refresh 失效→清除并显示「会话已到期，请重新登录。」；
- 关闭标签页即丢失（同一标签页刷新/前进后退保持）；
- 若要"强制所有人重新登录"：轮换 `JWT_SECRET` + 清空 `auth_sessions`（见 §8）。

### 10.4 `/health/ready` 的 200 不代表数据库可用

- DB 探测失败时它仍回 **HTTP 200**，只把 `code` 改 50300、`data.status` 改 `not_ready`；
  负载均衡若只看状态码不会摘流量，需要看 `data.status`（这是当前设计，非本轮改动）。
- CloudBase 网关抖动时会出现偶发 `not_ready`：本轮宿主侧连打 12 次命中 1 次，同一时刻 SQLAlchemy 探针抛 `GatewayError: ConnectTimeout`。
- Android 同步页曾因此显示「服务正常 · not_ready」自相矛盾文案；已修（前缀跟随 `status`，`ready`→服务正常，否则服务异常），证据见 `evidence/T05-android-e2e.md` §3。

---

## 11. 事实速查

| 项 | 值 |
|---|---|
| 云端表 | 27 张业务表 + `alembic_version` + 3 张 PostGIS 平台表 |
| Alembic | 0009（head） |
| 业务数据 | users 3、login_logs 6、auth_sessions 4、user_devices 3、user_profiles 3、user_settings 3、scene_challenge 1、scene_challenge_turn 1、scene_practice_events 1、ai_response_cache 1、token_usage_log 1，其余 0 |
| 迁移报告 | `reports/migration-20261220T095439Z856734.md` |
| 基准备份 | `backup/20261220T092256Z202232/wordflow_backend.db` |
| 最近一次校验 | `reports/verify-20261220T132253Z641334.md`（PASS，带源快照比对；跑前完成 Android 学习端实测的夹具清理：editorial 三表、4 个 `qa_web_*` 账号及其关联行，并重对齐 6 条序列 `misaligned:0`） |
| Android 包 | `app/build/outputs/apk/debug/app-debug.apk` 74,430,320 B（v1.7.2，含学习端线上场景同步；默认服务器 `http://10.0.2.2:8019/`，模拟器需 `adb reverse`）；单测 218 tests / 0 fail |
| 健康检查 | `/api/v1/health`、`/api/v1/health/live`、`/api/v1/health/ready` |

---

## P10 交接补充（2026-12-20）

1. **交付位置**：`outputs/P10/`（`README.md`、`SHA256SUMS.txt`、`WordFlow-AI-P10-debug.apk`、`WordFlow-AI-P10-isolated.apk`、`web-dist/`）；文档 `docs/development/P10/`（8 篇）与 `docs/acceptance/P10/`（总报告、24 项 E2E、缺陷、测试、数据一致性、截图索引、`验收报告.html` + `screenshots/`）。
2. **启停**：`Start-P10.cmd` 启动 8019（uvicorn 云模式）与 4173（vite preview，`WORDFLOW_BACKEND=http://127.0.0.1:8019`），等 `/health/ready` 后打开 `http://127.0.0.1:4173/login`；`Stop-P10.cmd` 仅停止命令行含本项目根/`uvicorn app.main:app`/`wordflow-backend` 的 8019/4173 监听进程。
3. **Android 验收要点**：隔离包 `com.myapp.myapplication.p10qa`；模拟器需 `adb reverse tcp:8019 tcp:8019` 且 App 服务器地址为 `http://127.0.0.1:8019/`。线上场景缓存 `shared_prefs/wf_published_scenes.xml`（作用域 `baseUrl|userId`，退出登录即清空）；本地库按账号 `wordflow_ai_<md5(userId)>.db`。
4. **本轮临时脚本**（`wordflow-backend/`，不含凭证）：`_p10_qa_accounts.py`（`create <run>` / `cleanup <run>` / `status`，状态文件 `_p10_qa_state.json`）、`_p10_e2e_http.py`（`publish/v2/rollback/unpublish/relist/show/state/approve_publish/guards/probe/cleanup`，`RUN` 由 `WF_RUN` 指定，调用带重试）、`_p10_realign.py`；浏览器脚本 `web/tests/p10-real-backend.mjs`、`p10-real-admin.mjs`（环境变量 `WF_ADMIN/WF_STUDENT_A/WF_STUDENT_B/WF_QA_PASSWORD`，需系统 Chrome；Playwright 自带浏览器未安装）。后续可收敛为 `tools/qa_run.py`，顺序必须是「先清 editorial 夹具 → 再清账号 → realign → verify」。
5. **数据治理**：清理后 `verify-20261220T155254Z955389` PASS errors=[]；历史 `qa1430_k7m2` 保留；任何「写后删」都会使序列前进，`verify` 前先跑 `_p10_realign.py`。
6. **遗留问题/下一步优先**：① 迁移解除 `editorial_scenes.phrase_key` 唯一约束（E2E-11）；② Web 词汇学习最小闭环（E2E-02/03/05/18）与 22 项矩阵剩余 15 项；③ 修复 U1（`MemoryActivity` 线上来源卡片头部「本地原创」文案）；④ 补 E2E-12/13/15/19/20/23 实测、Android Instrumentation、Firefox/WebKit 浏览器、真机；⑤ 管理端配图/分类/数据面板与 AI 跨端需求。
7. **事实速查更新**：云端 27 张业务表 + alembic 0009 不变；Android 单测 227；后端 205 passed / 13 skipped；APK 见 `outputs/P10/SHA256SUMS.txt`；当前服务 8019 ready（cloudbase）、4173 HTTP 200。

---

## P11 交接补充（2026-12-21）

1. **交付位置**：`outputs/P11/`（`README.md`、`web-dist/`、`SHA256SUMS.txt`、`p11-live-results.json`、`web-p11-results.json`、`cloud-cleanup-check.json`；本轮 Android 源码未改，**无新 APK**，Android 沿用 `outputs/P10/` 两包）；文档 `docs/development/P11/`（7 篇：需求实现矩阵、计划计算规则与样例、统计口径表、AI 提示与结构校验规则、可复现测试数据、跨端推荐与薄弱项证据、数据库变更与回滚说明）与 `docs/acceptance/P11/`（总报告、九条 E2E、缺陷修复、测试、数据一致性、截图与证据索引、`验收报告.html` + `screenshots/` 13 张、`emulator-blocked.log`）。
2. **后端接口**：`/api/v1/p11/` 下 `meta`、`profile`、`settings`（GET/PUT）、`plans/generate`、`plans/today`、`plans/{date}`（PATCH 动作：`complete/uncomplete` 走任务接口，计划级 `adjust/replace/exclude/snooze/reduce/rest_day/restore_defaults`）、`plans/{date}/tasks/{task_id}/complete`、`weak-items`、`drills`、`drills/{id}/submit`、`drills/history`、`coach/suggest`、`coach/requests/{id}/cancel`、`coach/history`（GET/DELETE）、`stats?days=7|30`。默认配置 `p11_ai_mode=mock`（不外呼付费模型）、`p11_ai_rate_limit=20`、`p11_ai_rate_window_sec=300`、`p11_ai_timeout_sec=8.0`。
3. **数据存储与回滚**：无 DDL、Alembic head 仍 `0009`；P11 状态全部写入既有 append-only `sync_changes`（`entity_type`：`p11_settings`/`p11_plan`/`p11_drill`/`p11_req`），`/sync/pull` 原样返回给增量客户端（P10 客户端忽略未知类型）；AI 校验通过的通用内容写入既有 `ai_response_cache`（`task_type=p11_*`，全局安全缓存，不含账号信息）。回滚 = 删 `sync_changes` 中 `entity_type LIKE 'p11_%'` 与 `ai_response_cache` 中 `task_type LIKE 'p11_%'` → `_p10_realign.py` → verify，详见 `docs/development/P11/07_数据库变更与回滚说明.md`。
4. **本轮临时脚本与状态**：`wordflow-backend/_p11_e2e_http.py`（云端 9 链实测，环境变量 `WF_RUN=p11a`、`WF_QA_PASSWORD` 仅运行时注入；结果 `docs/acceptance/P11/p11-live-results.json`）、`_p11_qa_accounts.json`（仅用户名/user_id，无口令）；浏览器脚本 `web/tests/p11-real-backend.mjs`（系统 Chrome 159，环境变量 `WF_RUN/WF_QA_PASSWORD`，默认 `WF_BASE=http://127.0.0.1:4173`、`WF_API=http://127.0.0.1:8019/api/v1`；结果 `web-p11-results.json`、账号记录 `web-p11-accounts.json`）；清理顺序同上：`_p10_qa_accounts.py cleanup p11a` → 删 `ai_response_cache` `p11_%` → `_p10_realign.py` → verify。
5. **数据治理**：清理后 `qa_p11a_*`=0、`sync_changes.p11_%`=0、`ai_response_cache.p11_%`=0、realign `misaligned: 0`；对旧基线 verify 为 FAIL，差异全部来自 2026-12-21 公网部署新增的 CloudRun 首个管理员账号 `wf_admin_***` 及审计/登录记录（非 P11，未改动），记录见 `cloud-cleanup-check.json` 与 `04_数据一致性验证报告.md`。P11 相关数据已 0 残留。
6. **遗留问题/下一步优先**：① Android P11 原生界面（计划/薄弱项/AI 教练/统计），消费 `/p11/*` 与 `/sync/pull` 的 `p11_*` 行，补齐 P11-04 UI 闭环；② 释放宿主磁盘（当前 C 盘仅约 0.83 GB，AVD 启动被拒），再补模拟器/Instrumentation/真机实测；③ 如需真实模型，另行授权后实现 `real` 模式（当前返回 `real_mode_requires_authorization` 并降级，默认 mock 不付费）；④ Firefox/WebKit 浏览器回归；⑤ 如需对云库做新的对账基线，应纳入 CloudRun 管理员账号/审计后再生成快照，切勿恢复旧快照或清空库。
7. **事实速查更新**：云端 27 张业务表 + alembic 0009 不变；后端 pytest 215 passed / 13 skipped（P11 11 passed）；Android JVM 227 tests / 0 fail（未改 Android）；Web 构建 `index-DMugVuwq.js` / `index-DkSu4KK3.css`；服务 8019 ready（cloudbase）、4173 HTTP 200（读取最新 `web/dist`）；云端 users 4（基线 3 + CloudRun 管理员 1）。

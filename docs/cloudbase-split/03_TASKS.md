# 任务分解：Web 纯管理端 + CloudBase PG 全库迁移

| 项 | 内容 |
|---|---|
| 文档 | `docs/cloudbase-split/03_TASKS.md` |
| 作者 | 高见远（架构师）；依据 `01_PRD.md`、`02_ARCH.md`、`spike/NOTES.md` |
| 版本 / 日期 | v1.0 / 2026-12-20 |
| 硬约束 | 5 个任务（上限）；每个任务 ≥3 个文件；按功能模块分组；T01 为基础设施；依赖尽量扁平 |

## 实施批次（每批可独立验证）

| 批次 | 任务 | 可并行 | 批次出口（Go/No-Go） |
|---|---|---|---|
| **B0 前置** | 凭据到位 | — | `wordflow-backend/.env` 已有 `CLOUDBASE_API_KEY`（不入文档/对话）；`python -c "…"` 能 `SELECT 1` 通过网关 |
| **B1 并行** | T01 后端适配层 ∥ T04 Web 拆分 | 是（互不依赖） | T01：`pytest -q tests/test_cloudbase_adapter.py` 全绿 + SQLite 基线不降；T04：`npm test && npm run build` 通过 + 产物无 `Learner`/`baseline` |
| **B2** | T02 迁移工具（离线） | — | `pytest -q tests/test_cloudbase_migrate.py` 全绿；`--help` 列出 5 个子命令；不带 `--apply` 不写云端 |
| **B3** | T03 停服务 → 实跑迁移 + 报告 | — | `reports/migration-*.{json,md}` 结论 PASS；`verify` 复跑一致；`verify --invariants`/权限断言全 PASS |
| **B4** | T05 端到端验收/回归/回退演练/交付 | — | PRD §6 的 P0 项逐条有证据；密钥扫描 0 命中；`app/` 0 变更；交付说明含启动/回退/复跑/遗留 |

依赖图：

```mermaid
graph TD
  B0["B0 凭据: CLOUDBASE_API_KEY"] --> T01
  T01["T01 后端 CloudBase 数据访问层"] --> T02["T02 迁移/校验工具"]
  T02 --> T03["T03 实跑迁移 + 报告"]
  T01 --> T05["T05 端到端验收/回归/交付"]
  T03 --> T05
  T04["T04 Web 纯管理端拆分 + 前端测试"] --> T05
```

---

## T01 后端 CloudBase 数据访问层（方言/DBAPI/配置/启动校验/观测）

| 项 | 内容 |
|---|---|
| 归属 | **Engineer** |
| 依赖 | 无（B0 凭据只影响联调，不影响编码与离线测试） |
| 优先级 | P0 |
| 目标 | 仅靠环境变量把数据后端切到 CloudBase PG，业务代码 0 改动；默认 SQLite 路径行为不变 |

**涉及文件（精确路径）**

| 动作 | 路径 | 要点（对照 `02_ARCH.md` 章节） |
|---|---|---|
| 新增 | `wordflow-backend/app/database/cloudbase/__init__.py` | 注册方言入口：`registry.register("postgresql.cloudbase", "app.database.cloudbase.dialect", "CloudBaseDialect")`（import 时调用） |
| 新增 | `wordflow-backend/app/database/cloudbase/dbapi.py` | `Connection/Cursor`、`%(name)s→$n`、`%%→%`、`UPDATE/DELETE` 追加 `RETURNING 1 AS __wf_affected`、`description/rowcount`、错误码→异常、只读重试/写不重试、`X-Request-Id`、日志不记参数（§2.2） |
| 新增 | `wordflow-backend/app/database/cloudbase/dialect.py` | `CloudBaseDialect(PGDialect)`：`name="postgresql"`、`driver="cloudbase"`、`colspecs` 回铸（Boolean/Integer/BigInteger/Float/DateTime/Date）、`_json_deserializer` 容错、`render_bind_cast=True`、`create_connect_args`（envId 来自 URL host，key 来自 settings）、`UTC` 归一（§2.2） |
| 新增 | `wordflow-backend/app/database/schema_gate.py` | `SchemaFingerprint.expected/actual/compare` + `run_startup_gate(engine, config)`（版本→指纹→多余表→可选索引摘要；共 3–4 次往返）（§2.5） |
| 改 | `wordflow-backend/app/database/session.py` | 识别 `postgresql+cloudbase`：`pool_pre_ping=False`、缺 key 立即 `RuntimeError`；新增 `data_backend_name()`（`sqlite`/`postgresql`/`cloudbase`）；SQLite 分支与 PRAGMA 不动（§2.3） |
| 改 | `wordflow-backend/app/core/config.py` | 新增 `cloudbase_api_key: str = Field(default="", repr=False)`、`cloudbase_gateway_url`、`cloudbase_timeout_sec=10`、`cloudbase_read_retries=2`、`cloudbase_auto_migrate=True`（§2.3） |
| 改 | `wordflow-backend/app/main.py` | lifespan 里按 `data_backend == "cloudbase"` 走 `run_startup_gate`，其余保持原逻辑（不动未版本化恢复分支）（§2.5） |
| 改 | `wordflow-backend/app/api/v1/health.py` | `/health`、`/health/ready` 的 `data` 增 `data_backend`、`driver`；`database` 仍 `dialect.name`（§2.3） |
| 改 | `wordflow-backend/app/api/v1/auth.py` | 仅 `diagnostics` 增加 `data_backend`/`driver` 字段（**不改鉴权逻辑**） |
| 改 | `wordflow-backend/requirements.txt`、`wordflow-backend/.env.example` | 注释说明"云模式无需 psycopg、依赖 httpx"；`.env.example` 追加 `DATABASE_URL=postgresql+cloudbase://<envId>` 与 `CLOUDBASE_*` 变量**名**（不含真值） |
| 新增 | `wordflow-backend/tests/test_cloudbase_adapter.py` | 假网关（内存 transport）离线用例：占位符重写、`%%`、`RETURNING 1` rowcount（命中/未命中）、`RETURNING id`、文本→int/bool/float/datetime/JSON 回铸、`+08`→UTC、错误码→`IntegrityError/OperationalError`、只读重试次数、写不重试、超时→`OperationalError`、缺 key 报错 |
| 新增 | `wordflow-backend/tests/test_cloudbase_schema_fingerprint.py` | `format_type` 口径归一（`character varying(64)`/`bigint`/`timestamp without time zone`/`timestamp with time zone`/`boolean`/`json`/`double precision`/`text`/`integer`）与 diff 检测 |
| 新增 | `wordflow-backend/tests/test_health_backend_fields.py` | 默认 SQLite 下 `data_backend=="sqlite"`、`database=="sqlite"`、`db_ok=true`（A-04） |
| 改 | `wordflow-backend/tests/conftest.py` | 云模式护栏：`engine.dialect.driver == "cloudbase"` 时**禁止** `TRUNCATE`（§5 测试隔离） |

**验收命令 / 证据**

```powershell
cd wordflow-backend
.venv\Scripts\python.exe -m pytest tests\test_cloudbase_adapter.py tests\test_cloudbase_schema_fingerprint.py tests\test_health_backend_fields.py -q
.venv\Scripts\python.exe -m pytest -q                      # SQLite 基线：146 passed / 5 skipped 不下降
# 云模式冒烟（B0 之后）
$env:DATABASE_URL="postgresql+cloudbase://large-thrush-d8gil8soie2e28e0e"; $env:CLOUDBASE_API_KEY=(读 .env)
.venv\Scripts\python.exe -c "from app.database.session import engine; from sqlalchemy import text; print(engine.connect().execute(text('select 1')).scalar())"
# 未迁移前应明确拒绝启动（alembic_version 不存在）：可读中文错误 + 未修改任何云端数据
```
证据：命令输出摘要 → `docs/cloudbase-split/evidence/T01-*.txt`（目录已 gitignore）。

**完工判定**：方言 `name=="postgresql"`、`sync_service` 走 `pg_insert` 分支；`reserve()` 的 `rowcount` 在假网关上正确；`select pg_catalog.version()` 能跑通真实网关；缺 key/缺 schema 都能 fail fast 且信息可读。

---

## T02 迁移/校验工具（离线可测）

| 项 | 内容 |
|---|---|
| 归属 | **Engineer** |
| 依赖 | T01 |
| 优先级 | P0 |
| 目标 | 一条命令 `preflight → schema → 安全加固 → 数据 → 序列 → verify → 报告`，**默认 dry-run**，可重复、可校验、可回退 |

**涉及文件**

| 动作 | 路径 | 要点 |
|---|---|---|
| 新增 | `wordflow-backend/tools/cloudbase_migrate.py` | 子命令 `backup / preflight / apply / verify / rollback`；`--apply` 显式写云端、`--confirm` 才 `--drop-schema`、`--sqlite-src`、`--replace-rows`、`--reset-schema`、`--hardening-defaults`（可选，待拍板）（§3.1） |
| 新增 | `wordflow-backend/tools/cloudbase_backup.py` | 拷 `.db/-wal/-shm` → `docs/cloudbase-split/backup/<utc>/`；副本 `wal_checkpoint(TRUNCATE)` + `integrity_check` + 逐表计数 + 源文件 `sha256`/`mtime`；**从不写源库**（§3.3） |
| 新增 | `wordflow-backend/tools/cloudbase_verify.py` | 行数（云端 1 条 `UNION ALL`）、Python 侧规范化全量内容哈希、结构指纹、索引/约束清单、序列断言、invariants（`published_version>0 ⇒ release`、非 student 无审计）、`has_table_privilege('anon'/'authenticated')` 全 false + `relrowsecurity` 全 true、`alembic_version==head`；输出 JSON+MD，FAIL 退出码非 0（§3.5） |
| 新增 | `wordflow-backend/tools/cloudbase_schema.py` | schema 步骤：`alembic upgrade head`（经适配器）；部分创建→拒绝并提示 `--reset-schema`；建表后**立即**逐表 `REVOKE ALL FROM anon, authenticated`、逐序列 REVOKE、`ENABLE ROW LEVEL SECURITY`（§3.2） |
| 新增 | `wordflow-backend/tools/cloudbase_data.py` | 按 `Base.metadata.sorted_tables` 顺序多行 `INSERT … ON CONFLICT (pk) DO NOTHING`；naive→UTC（`timestamptz` 列）；序列 `setval`；行数/耗时统计（§3.4） |
| 新增 | `wordflow-backend/tests/test_cloudbase_migrate.py` | 离线：SQLite→SQLite 假目标 行数比对、内容哈希（含空串/NULL/布尔/毫秒/JSON 双形态）、序列对齐、diff 检测、重复运行 0 变更、naive→UTC 转换（M-05/R12） |
| 改 | `.gitignore`（仓库根） | 追加 `docs/cloudbase-split/backup/`（`*.db*` 已忽略，仍显式写）；确认 `docs/cloudbase-split/reports/` **不被**忽略 |
| 新增 | `docs/cloudbase-split/reports/.gitkeep` | 报告落点（`migration-<ts>.json/.md`、`verify-<ts>.json/.md`） |

**验收命令 / 证据**

```powershell
cd wordflow-backend
.venv\Scripts\python.exe -m pytest tests\test_cloudbase_migrate.py -q
.venv\Scripts\python.exe tools\cloudbase_migrate.py --help              # 5 个子命令
.venv\Scripts\python.exe tools\cloudbase_migrate.py preflight           # 只读，云端行数不变
.venv\Scripts\python.exe tools\cloudbase_migrate.py verify              # 只读，可独立复跑
```
证据：`docs/cloudbase-split/evidence/T02-*.txt`（`--help`、preflight 输出、假目标单测摘要）。

**完工判定**：不带 `--apply` 云端零写入（前后行数快照一致）；报告模板无敏感字段；`verify` 单独可跑。

---

## T03 实跑迁移 + 校验报告（停服务窗口）

| 项 | 内容 |
|---|---|
| 归属 | **Engineer**（执行） + **QA**（复核报告与阻断项） |
| 依赖 | T02；B0 凭据到位；**停掉 8019 服务**（Q-07） |
| 优先级 | P0 |
| 目标 | 27 表 + `alembic_version=0009` 结构与 24 行业务数据落云；产出 PASS 报告与可复跑校验证据 |

**涉及文件 / 产物**

| 动作 | 路径 | 要点 |
|---|---|---|
| 生成 | `docs/cloudbase-split/reports/migration-<utc>.json` + `.md` | 逐表源/目标行数、结构 diff、序列对齐值、权限断言、耗时、PASS/FAIL（§3.5，**仅 env id，无密钥**） |
| 生成 | `docs/cloudbase-split/reports/verify-<utc>.json` + `.md` | 独立复跑结果（再跑一次，两次一致） |
| 生成 | `docs/cloudbase-split/evidence/T03-*.txt` | `backup` 输出（integrity_check/计数/源 sha256）、`apply --apply` 输出摘要、`verify` 两次输出 |
| 改 | `wordflow-backend/.env`（**本机，不提交**） | 增加 `DATABASE_URL=postgresql+cloudbase://<envId>` 与 `CLOUDBASE_API_KEY`（由用户/主理人写入） |
| 可选 | `wordflow-backend/tools/cloudbase_migrate.py` | 若 `apply` 暴露语句形状问题 → 局部修正（或启用 §3.2 备选：`alembic --sql` 单份 DDL 走 `applyMigration`） |

**验收命令 / 证据**

```powershell
# 0) 停 8019 服务（Start-P9.cmd 窗口结束）
.venv\Scripts\python.exe tools\cloudbase_migrate.py backup
.venv\Scripts\python.exe tools\cloudbase_migrate.py preflight
.venv\Scripts\python.exe tools\cloudbase_migrate.py apply --apply
.venv\Scripts\python.exe tools\cloudbase_migrate.py verify      # 第 1 次
.venv\Scripts\python.exe tools\cloudbase_migrate.py verify      # 第 2 次：0 变更
.venv\Scripts\python.exe tools\cloudbase_migrate.py apply --apply   # 再跑一次：报告应显示无变更（D-04）
```
并做一次 `role=anon` 负向读（MCP）：`managePgDatabase(action="execute", role="anon", confirm=true, sql="select count(*) from public.users")` → 必须权限拒绝（§4.2）。
证据：`verify` 的 `alembic_version`、`public` 表清单（27+1）、逐表行数、权限断言、序列值。

**完工判定**（对应 D-01/D-02/D-04/D-05）：27 表 + `alembic_version=0009`；行数源=目标；全量内容哈希一致；序列对齐；重复运行 0 变更；备份可读且计数一致；校验报告落盘。

---

## T04 Web 纯管理端拆分 + 前端测试更新

| 项 | 内容 |
|---|---|
| 归属 | **Engineer** |
| 依赖 | 无（B1 与 T01 并行） |
| 优先级 | P0 |
| 目标 | Web 只服务内容管理与账号治理；产物不含学习端；4 角色入口/拒绝页/`/learn` 行为符合 Q-01/Q-08 |

**涉及文件（精确，见 `02_ARCH.md` §1.1 清单）**

| 动作 | 路径 |
|---|---|
| 改 | `web/src/App.vue`、`web/src/api.ts`、`web/src/types.ts`、`web/index.html`、`web/package.json`、`web/README.md` |
| 新增 | `web/src/admin-gate.mjs`、`web/tests/admin-gate.test.mjs` |
| 删 | `web/src/Learner.vue`、`web/src/PracticeHistory.vue`、`web/src/SceneVignette.vue`、`web/src/learning-layout.css`、`web/src/scene-first.css`、`web/src/study-home.css`、`web/src/study-buddy.mjs`、`web/src/home-picks.mjs`、`web/src/scene-utils.mjs`、`web/src/checkins.ts`、`web/src/practice-sync.ts` |
| 删 | `web/public/baseline/`（含 `photos/`）、`web/tools/prepare-baseline.py`、`web/tools/prepare.mjs`、`web/tools/p1_browser_smoke.py`、`web/tools/p2_study_home_smoke.py` |
| 删 | `web/tests/home-picks.test.mjs`、`web/tests/scene.test.mjs`、`web/tests/study-buddy.test.mjs` |
| 改（重写） | `web/tests/browser-smoke.mjs`、`web/tools/p0_browser_smoke.py`（改为 4 角色纯管理端 E2E） |
| 可选（P2） | `web/src/theme.css`（仅删学习端样式段）、`wordflow-backend/local_p9.py`（未知 SPA 路径 catch-all 回 `index.html`） |

**验收命令 / 证据**

```powershell
cd web
npm test                                   # admin-gate 单测：4 角色 × 5 路径 + 非法角色
npm run build                              # vue-tsc --noEmit && vite build
Get-ChildItem dist\assets | Select-Object Name                 # 无 Learner chunk
Select-String -Path dist\**\* -Pattern "baseline|/learn" -SimpleMatch   # 0 命中（除重定向常量文本）
node tests\browser-smoke.mjs               # 合成响应：登录页/拒绝页/管理端/重定向/登出/无 pageerror
# 真实后端（SQLite 先跑，T05 再在云模式跑一遍）
.venv\Scripts\python.exe tools\p0_browser_smoke.py
```
证据：`docs/cloudbase-split/evidence/T04-*.txt` + 截图（`docs/**/ui/` 已 gitignore / 或放 `evidence/`）。

**完工判定**：W-01/W-02/W-03/W-04/W-07/W-08 可逐项勾选；`/learn` 重定向到管理端入口；登录页无"注册"字样；`student` 只看到拒绝页+退出。

---

## T05 端到端验收 / 回归 / 回退演练 / 交付

| 项 | 内容 |
|---|---|
| 归属 | **QA**（主）+ **Engineer**（协助、修缺陷） |
| 依赖 | T01、T03、T04 |
| 优先级 | P0 |
| 目标 | PRD §6 验收矩阵逐项有证据；两种后端结果一致；回退演练成功；交付说明可从零跟随 |

**涉及文件 / 产物**

| 动作 | 路径 | 要点 |
|---|---|---|
| 新增 | `wordflow-backend/tests/test_cloudbase_cloud.py` | `RUN_CLOUDBASE_TESTS=1` 才跑（否则 skip，`pytest -q` 保持全绿）：`/health`+`/ready` 的 `data_backend=="cloudbase"`/`database=="postgresql"`、登录/`me`、管理端读链路、签到幂等、重复用户名 409、`revision` 409（§5） |
| 新增 | `wordflow-backend/tests/test_cloudbase_concurrency.py` | §2.4 的 5 条并发/冲突用例（含 publish 同 revision 恰 1 个 200、progress 并发的收敛断言） |
| 新增 | `docs/cloudbase-split/04_ACCEPTANCE.md` | PRD §6 矩阵逐项 → 证据路径 + PASS/FAIL + 遗留项（W-01…W-08、A-01…A-05、D-01…D-10、S-01…S-05、M-01…M-05、N-01…N-06） |
| 新增 | `docs/cloudbase-split/05_HANDOVER.md`（或并入上文件） | 启动（SQLite/云两种）、回退步骤与演练记录、复跑迁移与校验、会话策略（Q-03：沿用 `JWT_SECRET`+`auth_sessions`）、"失败处置"清单（§2.4 表）、遗留与决策记录（Q-09/Q-10/Q-12） |
| 新增 | `docs/cloudbase-split/evidence/T05-*` | 计时（5 次取均值/p95）、每页面语句数 × 往返、密钥扫描输出、`git status`（`app/` 0 变更）、Android 测试摘要、云端新增行清单（Q-12） |
| 改（如需） | 依验收缺陷回改 T01/T04 的实现文件 | 只改缺陷，不加功能 |

**验收命令 / 证据**

```powershell
cd wordflow-backend
.venv\Scripts\python.exe -m pytest -q                                  # 无凭据：全绿（云用例 skip）
$env:RUN_CLOUDBASE_TESTS="1"; $env:CLOUDBASE_TEST_DATABASE_URL="postgresql+cloudbase://large-thrush-…"
.venv\Scripts\python.exe -m pytest tests\test_cloudbase_cloud.py tests\test_cloudbase_concurrency.py -q
# 管理端 E2E：SQLite 与云模式各跑一遍（W-05 / W-06 对照表）
# 密钥扫描
rg -n "ak-[A-Za-z0-9]{10,}|Bearer\s+[A-Za-z0-9._-]{20,}|CLOUDBASE_API_KEY\s*=\s*\S" --glob '!node_modules' --glob '!.venv' .
rg -n "tcloudbasegateway|CLOUDBASE" web\dist app\        # 0 命中
git status --porcelain app\                              # 0 变更
# 回退演练：改回 DATABASE_URL=sqlite:///./wordflow_backend.db → 起服务 → /health/ready 的 data_backend==sqlite → 跑 A-03 8 步
```
**完工判定**：全部 P0 PASS；迁移报告 PASS 且 `verify` 一致；密钥扫描 0；`app/` 0 变更；交付说明含启动/回退/复跑/遗留。

---

## 分配总表

| 任务 | 归属 | 依赖 | 优先级 | 主要产物 |
|---|---|---|---|---|
| T01 后端适配层 | Engineer | —（联调需 B0） | P0 | `app/database/cloudbase/*`、`schema_gate.py`、配置/健康、3 个离线测试 |
| T02 迁移工具 | Engineer | T01 | P0 | `tools/cloudbase_{migrate,backup,verify,schema,data}.py` + 离线测试 |
| T03 实跑迁移 | Engineer + QA 复核 | T02 + B0 | P0 | `reports/*`、`evidence/T03-*` |
| T04 Web 拆分 | Engineer | — | P0 | `web/src/*`、重写 E2E/单测、构建产物 |
| T05 验收/回归/交付 | QA + Engineer | T01,T03,T04 | P0 | `04_ACCEPTANCE.md`、`05_HANDOVER.md`、`evidence/T05-*`、云测试 2 个文件 |

## 需主理人/用户提前给的（阻塞项）

1. **`CLOUDBASE_API_KEY`**（阻塞 T01 联调、T03、T05）：环境当前 `api_key` 数量为 0。写入 `wordflow-backend/.env`，不要贴进对话/文档。
2. 是否允许**环境级** `ALTER DEFAULT PRIVILEGES`（默认不做；非阻塞）。
3. 是否批准 **P1 修法**：`sync_service` progress 插入改 `ON CONFLICT DO NOTHING`（修云模式并发 500；非阻塞，不批则按"已知限制"记录）。
4. 迁移窗口内**停掉 8019 服务**（T03 前置，Q-07 已同意）。

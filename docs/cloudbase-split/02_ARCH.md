# 架构设计：Web 纯管理端拆分 + CloudBase PostgreSQL 全库迁移

| 项 | 内容 |
|---|---|
| 文档 | `docs/cloudbase-split/02_ARCH.md`（架构设计 + 任务分解的输入） |
| 作者 | 高见远（架构师）；输入：`01_PRD.md`、`spike/NOTES.md`（只读探测笔记） |
| 版本 / 日期 | v1.0 / 2026-12-20 |
| 语言 | 中文 |
| 范围 | **只做设计**。不改源码/配置/云数据；实施见 `03_TASKS.md` |
| 依据事实 | `spike/NOTES.md` C1–C12（云端 17.11 / SHARED / `exec-pgsql` 单语句 / 标量全文本 / TimeZone=PRC / public 默认 ACL 放开 anon / 无 api_key） |

---

## 0. 一页结论（先看这个）

1. **Web 拆分**：删除学习端整棵依赖子树（`Learner` 等 10 个文件 + `public/baseline` 资源与生成脚本），`App.vue` 收敛为"登录 / 管理端 / 拒绝页 / 404"四态；`/` 与 `/learn` 都由前端重定向到管理端入口（Q-01），服务端不返回 403/404；不引入 vue-router（保持零新依赖，沿用 `history.pushState` + `popstate`）。
2. **后端接入**：自研 **SQLAlchemy 方言 + DBAPI（`postgresql+cloudbase://`）**，把每条 SQL 通过 `POST /v1/rdb/exec-pgsql` 发给网关。方言 `name="postgresql"`、`driver="cloudbase"` → 现有 `dialect.name == "postgresql"` 分支、`with_for_update()`、`pg_insert … on_conflict_do_nothing`、Alembic 0002 的 PG 分支**全部自动生效**。离线原型（`spike/dialect_probe.py`）已证：ORM `flush` 的 `RETURNING id`、`UPDATE` 行数（`RETURNING 1` 改写）、文本→`int/bool/float/datetime/json` 回铸、`timestamptz` 归一到 UTC、3 行 `insertmanyvalues` 只花 1 次往返。
3. **唯一不可消除的语义损失**：网关一次只能一条语句（C5，`;` 直接报语法错），因此 **`Session.commit()` 只能是空操作，一个请求内的多条写各自自动提交，没有跨语句事务/回滚**。§2.4 给出逐路径影响清单、缓解与"可验证的并发测试"。**结论：对本项目的数据量与状态机是"可接受并已量化"的**——因为发布状态机靠"版本号单调 + 按 published_version join"自愈，乐观锁靠单条 `UPDATE … WHERE revision=?` 的行数守卫。
4. **迁移**：一份工具 `wordflow-backend/tools/cloudbase_migrate.py`（`backup / preflight / apply / verify / rollback`），**默认 dry-run，必须显式 `--apply`**；SQLite 端用"拷贝 `.db+.db-wal+.db-shm` 后在副本上 checkpoint"来保证 WAL 一致性（源文件只读不改）；PG 结构由 **Alembic 0001–0009 经同一适配器重放**（单一事实来源，N-03），落 `alembic_version='0009'`；数据按 `Base.metadata.sorted_tables` 顺序 `INSERT … ON CONFLICT (pk) DO NOTHING`（幂等、不覆盖验收新增行）；随后序列对齐；校验用 Python 侧规范化全量内容哈希（24 行，做全量而非抽样）。
5. **安全**：`public` 默认 ACL 把新表开放给 `anon`(SELECT)/`authenticated`(ALL)（C3 实测）→ **建表后立即** 对 27 张表+序列 `REVOKE ALL FROM anon, authenticated` 并 `ENABLE ROW LEVEL SECURITY`（无 policy，后端角色 BYPASSRLS 不受影响）；凭据只在 `CLOUDBASE_API_KEY` 环境变量；浏览器/Android/前端产物永不直连网关。
6. **需要用户提供**：环境里目前 **没有 `api_key`**（C11）→ 必须由用户/主理人创建并直接写入 `wordflow-backend/.env`（gitignore 已覆盖），不入文档/对话。

---

## 1. 方案总览与选型

### 1.1 Web 纯管理端拆分

**目标态**：`web/` 构建产物只含管理端。路由（前端自管，无 vue-router）：

| 地址 | 未登录 | `student` | staff（`content_editor`/`reviewer`/`admin`） | 未知角色 |
|---|---|---|---|---|
| `/` | 登录页 | 拒绝页 | `replaceState → /admin` | 可读错误提示，不进管理界面 |
| `/login` | 登录页 | 拒绝页 | `replaceState → /admin`（W-08） | 同上 |
| `/admin` | 登录页 | 拒绝页 | 管理端（`Admin.vue`） | 同上 |
| `/learn` | 登录页 | 拒绝页 | `replaceState → /admin`（Q-01） | 同上 |
| 其它 | 404 页（"没有这个页面"+ 返回管理端入口） | 404 页 | 404 页 | 404 页 |

服务器端：`local_p9.py` 不变更既有路由（`/login`、`/learn`、`/admin` 仍渲染 `index.html`），**不新增 403/404 状态**（Q-01）；
可选（P2）追加一条 catch-all，让未知 SPA 路径刷新也回 `index.html`（这样 W-01 ④/404 页在刷新时也成立）。

**拒绝页（Q-08）**：`403 / 仅限内容管理` + 一句"Web 管理端仅面向内容管理员，学习请使用 Android 应用" + **退出登录**；无任何学习入口、不发起任何管理数据请求。

**登录页（Q-02 / W-07）**：删除 `register` 模式、`没有学习账号？注册` 入口、`创建学习账号` 文案与 `authenticate('register', …)` 调用；
品牌文案改为管理端口径（"WordFlow 内容管理"、"内容编辑 / 审核发布 / 系统管理员使用各自账号登录"）；`index.html` `<title>` 同步。

**文件级改动清单（Web）**

| 动作 | 路径 | 说明 |
|---|---|---|
| 改 | `web/src/App.vue` | 去掉 `Learner` 引入与 `/learn` 分支；`zone` 恒为 `/admin`；新增 `/learn`→管理端入口、`/login` 已登录→`/admin`、未知路径→404 页；`student` 走拒绝页（新文案+退出）；删除注册模式；`denied` 判定改为"已登录且非 staff" |
| 改 | `web/src/api.ts` | `authenticate(mode,…)` → `signin(username,password)`（只走 `/auth/login`）；`store()` 的 4 角色白名单保留（W-02 非法角色提示）；刷新/登出/`checkMe` 语义**不动**（W-04） |
| 新增 | `web/src/admin-gate.mjs` | 纯函数入口决策：`isStaff(role)`、`landingFor(role, path)` → `'login'|'admin'|'denied'|'not-found'`；供 `App.vue` 调用、供 `node --test` 单测（沿用仓库 `scene-utils.mjs`/`home-picks.mjs` 的可测纯模块惯例） |
| 改 | `web/src/types.ts` | 删除仅学习端使用的 `Photo`、`Baseline`、`Scene`、`Stage`；保留 `Role`、`User`、`Content`、`AdminScene`、`State` 与 `fields`/`states`/`roles`（`Admin.vue` 全部引用） |
| 改 | `web/index.html` | `<title>WordFlow AI · 内容管理</title>` |
| 改 | `web/package.json` | 删除 `prepare:baseline`/`predev`/`prebuild`/`pretest` 钩子（不再需要 Android 教材导出）；`test` 脚本不变（仍 `node --test tests/*.test.mjs`，必须留下 ≥1 个测试文件，见下） |
| 删 | `web/src/Learner.vue`、`PracticeHistory.vue`、`SceneVignette.vue` | 学习端页面（W-03） |
| 删 | `web/src/learning-layout.css`、`scene-first.css`、`study-home.css` | 仅 `Learner` 引入的样式 |
| 删 | `web/src/study-buddy.mjs`、`home-picks.mjs`、`scene-utils.mjs`、`checkins.ts`、`practice-sync.ts` | 仅 `Learner`/`PracticeHistory` 引入的模块 |
| 删 | `web/public/baseline/`（含 `photos/`）、`web/tools/prepare-baseline.py`、`web/tools/prepare.mjs` | 学习端静态数据与生成脚本（W-03 ④："首屏无 `/baseline/*` 请求"） |
| 删 | `web/tests/home-picks.test.mjs`、`scene.test.mjs`、`study-buddy.test.mjs` | 随被测模块一并删除（否则 `npm test` 直接失败） |
| 删 | `web/tools/p1_browser_smoke.py`、`p2_study_home_smoke.py` | 学习端浏览器巡检 |
| 改（重写） | `web/tools/p0_browser_smoke.py` → 保留文件名，改为**纯管理端** 4 角色端到端（W-05 的可复跑脚本）：角色落地矩阵、拒绝页、`/learn` 重定向、草稿→提交→通过→发布→改版→回滚、`revision` 409、admin 改角色与"不能改自己"、`/admin/users` 对非 admin 403 |
| 改（重写） | `web/tests/browser-smoke.mjs` | 改用合成响应覆盖：`/` 未登录→登录页；`student` 登录→拒绝页且**无**任何 `/baseline/*`、`/learn` 请求；`admin` 登录→`/admin`；`/learn` 重定向；登出回登录页；390/1280 无横向溢出、无 `pageerror` |
| 新增 | `web/tests/admin-gate.test.mjs` | `admin-gate.mjs` 的纯逻辑单测（4 角色 × 5 路径 + 非法角色 + 大小写/尾斜杠健壮性） |
| 改 | `web/README.md` | 更新为"管理端"口径（入口、4 角色、如何起、`npm test`/`build`、proxy 说明） |
| 可选（P2） | `web/src/theme.css` | 仅删除明确属于学习端的样式段（风险：视觉回归；默认**不动**，只做 W-07 文案） |

> 后端 API 契约**零改动**（A-01）：保留 `/api/v1/scenes`、`/scenes/{id}`、`/scene-practice`、`/statistics/*`、`/auth/register` 等（Android 依赖）。
> `register` 仍恒为 `student`（Q-02 不改）。管理成员只能由 `admin` 在"账号角色"提权；首个 admin 仍走 `tools/bootstrap_first_admin.py`。

### 1.2 后端接入 CloudBase PG：方案对比与结论

| 方案 | 做法 | 结论 |
|---|---|---|
| **A. 自研方言 + DBAPI 走 `exec-pgsql`（选定）** | `postgresql+cloudbase://<env>`；每条 SQL 一次 HTTP；`dialect.name="postgresql"` | ✅ 选定。业务代码 0 改动；方言分支/`with_for_update`/`on_conflict`/`RETURNING`/`rowcount` 全部保持；离线原型已验证（NOTES §2） |
| B. 让后端直连 PG TCP | 需要 `DEDICATED` 实例 | ❌ 环境 `TenantType=SHARED`，无 TCP（PRD B10）。若改用需用户改环境规格/付费 → 列为本期**外**选项（§6 决策标准） |
| C. 改数据访问层用 PostgREST（`/v1/rdb/rest/<table>`） | 手写 filter/select 编译器 | ❌ 重写 27 张表的所有查询（`contains(autoescape)`、count 子查询、`on_conflict`、乐观锁 `UPDATE … WHERE revision` 都表达不了或语义不同）；违反 N-03"适配层收口" |
| D. 把每个多写操作改成 DB 函数（RPC） | PL/pgSQL | ⚠️ 只作为**可选加固**（§2.4.3），不作为主路径：会出现 SQLite(ORM) / PG(函数) 两套状态机实现，测试只覆盖前者 → 双事实来源 |
| E. 改用 `psycopg` + 本地 PG | 本地装 PG | ❌ 违背 PRD N8（数据要在云端）与 G2 |

**形式化：为什么 A 不破坏既有行为**

```
dialect.name      = "postgresql"   →  sync_service 的 pg_insert、Alembic 0002 的 PG 分支、
                                     bootstrap_first_admin 的 LOCK TABLE、health.ready 的 database 字段
dialect.driver    = "cloudbase"    →  只用于"当前数据后端"观测字段（新增，非破坏）
```

**依赖变化（Q-11）**：**不需要新第三方包**。`httpx>=0.27.2` 已在 `requirements.txt`（`httpx.Client` 做 keep-alive 连接池）。
`requirements.txt` 只加一行注释说明"云模式无需 psycopg"（可选）。Python 侧使用标准库 `sqlite3` 读备份副本。

---

## 2. 数据访问层设计（核心）

### 2.1 组件与职责

```mermaid
classDiagram
    class CloudBaseDialect {
      +name = "postgresql"
      +driver = "cloudbase"
      +insert_returning / update_returning / delete_returning = True
      +use_insertmanyvalues = True
      +render_bind_cast = True
      +colspecs: DateTime/Date/Boolean/Integer/BigInteger/Float/JSON
      +_json_deserializer: tolerant loads
      +import_dbapi() module
      +create_connect_args(url) (envId, api_key from settings)
    }
    class ExecPgsqlDBAPI {
      <<module>>
      +apilevel "2.0"
      +paramstyle "pyformat"
      +connect(env_id, api_key, timeout, transport)
      +Error / DatabaseError / IntegrityError / OperationalError / ProgrammingError
    }
    class ExecPgsqlConnection {
      +cursor() Cursor
      +commit() no-op
      +rollback() no-op
      +close()
      -httpx.Client (keep-alive)
    }
    class ExecPgsqlCursor {
      +execute(sql, params)
      +executemany(sql, seq)
      +fetchone/fetchmany/fetchall
      +description / rowcount
      -rewrite_bindparams()  %(name)s to $n, %% to %
      -rewrite_rowcount()    append RETURNING 1 for UPDATE/DELETE
      -coerce_rows()         text to python (by colspecs, not here)
      -map_error()           SQLSTATE to SQLAlchemy exceptions
    }
    class GatewayTransport {
      +post(env_id, api_key, sql, parameters, request_id) -> list[dict]
      +retry_policy(read_only)
    }
    class SchemaFingerprint {
      +expected(metadata) str
      +actual(engine) str
      +compare() list[diff]
    }
    class CloudBaseSchemaGate {
      +verify_or_upgrade(engine) None
    }
    class SessionFactory {
      +engine: sqlite | postgresql | postgresql+cloudbase
      +get_db()
      +data_backend_name() "sqlite"|"postgresql"|"cloudbase"
    }
    CloudBaseDialect --> ExecPgsqlDBAPI : import_dbapi
    ExecPgsqlDBAPI --> ExecPgsqlConnection
    ExecPgsqlConnection --> ExecPgsqlCursor
    ExecPgsqlCursor --> GatewayTransport : one HTTP call per statement
    CloudBaseSchemaGate --> SchemaFingerprint
    SessionFactory --> CloudBaseDialect : create_engine
```

```mermaid
sequenceDiagram
    participant API as FastAPI route
    participant ORM as SQLAlchemy Session
    participant Cur as ExecPgsqlCursor
    participant GW as gateway /v1/rdb/exec-pgsql
    participant PG as PostgreSQL 17.11
    API->>ORM: db.execute(update(Scene).where(id, revision))
    ORM->>Cur: execute(UPDATE ... WHERE id=$1 AND revision=$2)
    Cur->>Cur: %(name)s->$n; UPDATE 无 RETURNING -> 追加 RETURNING 1 AS __wf_affected
    Cur->>GW: POST {sql, parameters:[.], X-Request-Id}
    GW->>PG: 单条语句（隐式事务）
    PG-->>GW: [{"__wf_affected":"1"}] 或 []
    GW-->>Cur: 200 JSON array
    Cur->>Cur: 消费合成列 -> rowcount=1/0, description=None
    Cur-->>ORM: rowcount
    ORM-->>API: result.rowcount != 1 -> 409 版本过期
```

### 2.2 方言与 DBAPI 规格（实施按此逐条对齐）

**`app/database/cloudbase/dialect.py`**

- `class CloudBaseDialect(PGDialect)`：`name="postgresql"`, `driver="cloudbase"`, `supports_statement_cache=True`。
- `classmethod import_dbapi()` 返回 `app.database.cloudbase.dbapi` 模块（带 `paramstyle="pyformat"`）。
- `create_connect_args(url)`：`envId = url.host`（`postgresql+cloudbase://large-thrush-…`），`api_key = settings.cloudbase_api_key`（`Field(repr=False)`），网关地址 `settings.cloudbase_gateway_url or f"https://{envId}.api.tcloudbasegateway.com"`。**url 里不出现任何密钥**。
- `colspecs = {**PGDialect.colspecs, DateTime:…, Date:…, Boolean:…, Integer:…, BigInteger:…, Float:…}`，
  `_json_deserializer = lambda v: json.loads(v) if isinstance(v,(str,bytes)) else v`，`render_bind_cast = True`。
- 结果回铸（C8 决定，全部实测过）：`Boolean` 认 `true/t/1/yes/on`；`Integer/BigInteger` `int()`；`Float` `float()`；
  `DateTime(timezone=True)` → `fromisoformat` 后 **`astimezone(UTC)`**（网关会话 `TimeZone=PRC`，必须归一到 UTC 才与 SQLite 路径输出一致）；`DateTime(timezone=False)` → naive；`JSON` 文本 → `json.loads`（对象原样通过，两种形状都容错）。
- `supports_native_json_deserialization = False`（保持 SQLAlchemy 走 processor，由我们的 deserializer 兜住"文本/对象"两种返回）。

**`app/database/cloudbase/dbapi.py`**

- `apilevel="2.0"`、`threadsafety=2`、`paramstyle="pyformat"`，异常类 `Error/DatabaseError/OperationalError/IntegrityError/ProgrammingError/DataError/InterfaceError/NotSupportedError`。
- `Connection`：持有一个 `httpx.Client`（`http2=False`, keep-alive, `timeout=httpx.Timeout(connect=3, read=settings.cloudbase_timeout_sec, write=settings.cloudbase_timeout_sec, pool=5)`）。`commit()/rollback()` **空操作**（§2.4）。`close()` 关闭 client。
- `Cursor.execute(sql, params)`：
  1. **占位符重写**：扫一遍字符串，`%%`→`%`，`%(name)s`→`$n`（同名参数复用同一序号），出现孤立 `%` 抛 `ProgrammingError`。参数按出现顺序组 `parameters` 数组。
  2. **参数序列化**：`datetime/date`→`isoformat()`（**naive 的 `timestamptz` 参数**由 SQLAlchemy 侧保证不会出现：`editorial_*` 全用 `utcnow()` aware；迁移工具单独处理，§3.4）；`dict/list`→`json.dumps(ensure_ascii=False)`；`bool/int/float/str/None` 原样；其它 → `str()`。
  3. **rowcount 改写**：`^\s*(UPDATE|DELETE)\b` 且不含 `RETURNING` → 末尾追加 ` RETURNING 1 AS __wf_affected`；拿到结果后 `rowcount=len(rows)`、`description=None`、不返回行。不匹配该形状（如 `WITH … UPDATE`）→ 不改写，`rowcount=-1`（现有代码不产生该形状）。
  4. **结果集**：`rows` 为 `list[dict]` → `description=[(key,…)]`（取首行 key 顺序，`[]` 时 `description=None`）、`rowcount=len(rows)`。
  5. `executemany`：逐条循环（正常路径下 SQLAlchemy 的 `use_insertmanyvalues` 已把批量折成单条 `INSERT … SELECT … FROM (VALUES …)`，`executemany` 很少触发）。
- **错误映射**（网关 `{code:"DATABASE_<sqlstate>", message, details}`，HTTP 400/401/403/5xx）：
  `23xxx`(23505/23503/23514/23502)→`IntegrityError`；`42P01/42601/42703/42501`→`ProgrammingError`；`40001/40P01/57014`→`OperationalError`；`401/403` 或 `code=UNAUTHORIZED/ACTION_FORBIDDEN`→`OperationalError`（消息含"网关鉴权失败"，**不含任何密钥**）；5xx/连接异常/超时→`OperationalError`。`exc.orig` 保留 `sqlstate/message/request_id`，`str(exc.orig)` 用可读中文 + 原始 message（满足 N-06，便于区分"网关挂了"与"数据冲突"）。
- **超时与重试（写不可盲重）**：
  - 只读（`SELECT`/`SHOW`/`EXPLAIN` 开头）：连接错误与 5xx 最多重试 2 次（退避 0.1s/0.3s）。
  - 写（`INSERT/UPDATE/DELETE`）：**默认不重试**（超时语义不确定 = 可能已提交）；仅对 `40001/40P01`（PG 已回滚该语句）重试 1 次。
  - 每次调用带 `X-Request-Id`（uuid4），写进日志（N-06）；日志绝不打印 `Authorization`、api key、`parameters` 里的敏感列（`password_hash`/`refresh_token_hash` 只在 VALUES 里，不写日志）。
- **连接池**：`session.py` 对云模式用 `QueuePool(pool_size=settings.db_pool_size, max_overflow=…, pool_pre_ping=False, pool_recycle=…, future=True)`。
  `pool_pre_ping` 必须**关**（云"连接"只是 HTTP client，多一次 `SELECT 1` = 每请求多一次往返）；`pool_recycle` 无实际作用，保留无害。
- 方言初始化 4 次往返（`pg_catalog.version()`/`current_schema()`/`show transaction isolation level`/`show standard_conforming_strings`）——每个 engine 一次，记入 N-02 报告。

### 2.3 配置与开关（单一入口）

| 环境变量 | 默认 | 说明 |
|---|---|---|
| `DATABASE_URL` | `sqlite:///./wordflow_backend.db` | **唯一开关**。云模式写 `postgresql+cloudbase://large-thrush-d8gil8soie2e28e0e`（host 段 = 环境 ID，**不含密钥**） |
| `CLOUDBASE_API_KEY` | `""` | 网关 `api_key` 类型凭据，`Field(default="", repr=False)`；**仅 env/.env**，绝不入源码/日志/报告/前端 |
| `CLOUDBASE_GATEWAY_URL` | 由 envId 推导 | 覆盖网关基址（指向本地假网关做离线测试用） |
| `CLOUDBASE_TIMEOUT_SEC` | `10` | 单语句读超时（Web 端 `AbortSignal` 18s，留余量） |
| `CLOUDBASE_READ_RETRIES` | `2` | 只读重试次数 |
| `CLOUDBASE_AUTO_MIGRATE` | `true` | 云模式启动时若 `alembic_version != head` 是否允许就地 `upgrade`（保持 D-06"落后则升级"语义；置 `false` 则拒绝启动并给出可读中文指引） |

- 选择逻辑（`app/database/session.py`）：`is_sqlite = url.startswith("sqlite")`；`is_cloudbase = url.startswith("postgresql+cloudbase")`；
  `is_cloudbase` 时：`pool_pre_ping=False`，且**缺 `CLOUDBASE_API_KEY` 直接抛** `RuntimeError("云模式需要 CLOUDBASE_API_KEY 环境变量…")`（fail fast，不在请求期 500）。
- **默认路径不受影响**：不设任何新变量 → 与今天完全一致（A-04）。`sqlite` 的两个 PRAGMA 监听器保持。
- 观测（D-10）：`/api/v1/health` 与 `/health/ready` 的 `data` 增加 `data_backend`（`sqlite`|`postgresql`|`cloudbase`）与 `driver`；`database` 字段保持 `dialect.name`（云模式返回 `postgresql`，满足 D-03 ①）；`/admin/diagnostics` 的 `database` 同上、`database_version` 取 `select version()` 首段（云模式 = `PostgreSQL 17.11 on x86_64-pc-linux-gnu`）。**不暴露连接串/密钥**。

### 2.4 事务与原子性：真实语义、影响清单、缓解、边界

**语义（实测推导，不含糊）**
- 一条语句 = 一个 HTTP 请求 = 一个隐式事务，成功即提交；**`cursor.commit()`/`rollback()` 都是空操作**。
- 因此：**请求内"读己所写"成立**（前面的语句已提交，后续 SELECT 能看到），**跨语句回滚不成立**（后面的语句失败，前面的已经落库）。
- 隔离级别 `READ COMMITTED`（C10）；没有跨语句快照，`page()` 的 count 与 items 两个查询之间可能被并发写扰动（总数 ±1，可接受）。
- `with_for_update()`（`auth.update_role`）与 `pg_advisory_xact_lock`（`sync_service`）**退化为无锁**：单条语句结束时锁即释放（`SELECT … FOR UPDATE` 仍合法执行，不报错）。
- 会话状态不可用（C6）：不能用 `SET`/临时表/会话级 advisory lock 把多语句"串"起来，也不要尝试 `BEGIN…COMMIT`（C5 直接语法错）。

**必须先说结论**：这是网关的协议属性（C5），**不可消除**；能做的是"把最危险的路径变成单语句 / 让中间态也是合法态 / 明确记录并让校验能发现"。

**逐路径影响清单（覆盖现有全部多写端点）**

| 端点 / 函数 | 语句序列（每行 = 1 次自动提交） | 中途失败后的状态 | 判定与缓解 |
|---|---|---|---|
| `POST /auth/register` (`auth.py`) | ①`INSERT users` ②`INSERT user_profiles` ③`INSERT user_settings` ④`SELECT user_devices` ⑤`INSERT user_devices` ⑥`INSERT auth_sessions` ⑦`INSERT login_logs` ⑧`UPDATE auth_sessions`(hash) | ①失败=干净 409（唯一索引由 DB 判，`IntegrityError`→409）；②~⑧失败=留下**可登录但无 profile/settings/session** 的账号，客户端得 500，重试注册会 409「用户名已被占用」 | 可接受。影响面：需**改为重试登录**（登录会补 device/session，profile 缺失时 `public_user` 回退 username、`_settings_payload` 返回 `{}`）。写入交付说明的"失败处置"清单 |
| `POST /auth/login` | ①`SELECT users` ②`SELECT profile` ③`SELECT device` ④`INSERT/UPDATE device` ⑤`INSERT session` ⑥`INSERT log` ⑦`UPDATE session` | ⑤后失败=session 行 `refresh_token_hash=""` → 该会话 refresh 会命中"hash 不匹配"分支并撤销 → 客户端重新登录即可 | 可接受（fail-safe） |
| `POST /auth/refresh` | ①`UPDATE session`(清 hash) ②`UPDATE`(新 hash) … ③`INSERT log` | ②失败 → 该 session 被判为重用并撤销 → 重新登录 | 可接受。**并发 refresh 竞争与 SQLite 现状一致**（现无 `FOR UPDATE`），非回归 |
| `POST /auth/logout` / `PATCH /auth/profile` / `DELETE /auth/devices/{id}` | 1–3 条 | 部分撤销 | 可接受；客户端可重试（幂等 200） |
| `POST /auth/change-password` | ①`UPDATE users`(新 hash) ②`UPDATE sessions`(全撤) ③`INSERT log` | ②失败=旧会话未撤销且用户已改密（重试会因"当前密码不正确"失败）→ 需 `logout all devices` 或 admin `revoke-sessions` | 记录为已知窗口；交付说明给出处置（用新密码登录后在"设备"里撤销其它设备） |
| `DELETE /auth/account?purge_data=true` | ①`UPDATE users` ②`UPDATE sessions` ③~⑩`DELETE` 各学习表 ⑪`INSERT log` | 部分清除 → 残留子集 | 记录；退出登录已生效（②），残留仅本账号数据，可重跑 DELETE 即可清理完 |
| `POST /admin/users/{id}/role` | ①`SELECT … FOR UPDATE`（**无锁**）②`UPDATE users` ③`INSERT account_role_audit` | ③失败=角色已变但**缺审计行**；①的无锁使"操作者仍是 admin"与"目标仍在"的复核不是原子的（竞态窗口 = 1 往返） | 记录；`verify --invariants` 增加"role != student 且无对应 `account_role_audit` 行"提示（不自动改） |
| `POST /admin/scenes` (`create`) | ①`INSERT editorial_scenes`(RETURNING id) ②`INSERT audit` | ②失败=有草稿无 create 审计；重试创建撞 `phrase_key` 唯一 → 409「已存在相同搭配的场景」→ 编辑刷新即可看到该草稿 | 可接受（内容不丢、状态合法） |
| `PATCH /admin/scenes/{id}` (`edit`) | ①`UPDATE`(revision+1，条件 id+revision) ②`SELECT`(refresh) ③`UPDATE`(content/status/…) ④`INSERT audit` | 顺序冲突（过期 revision）→ ①`rowcount=0` → **409 正确**（D-03 ⑤）。**真并发窗口**：①与③之间（≈1 往返）另一编辑拿到 new revision 并先写入，可能被③后写覆盖（lost update） | **残留窗口，如实记录**。缓解（不本阶段做）：把①③合并为单条 `UPDATE … SET …, revision=revision+1 WHERE id=? AND revision=?`（改 `scene_workflow.reserve`，属业务代码改造，后置项 P2）。并发测试只断言"无 500、revision 单调、最终内容属于某一次成功写入" |
| `POST /admin/scenes/{id}/{submit\|approve\|reject\|publish\|rollback}` | ①`UPDATE`(revision 守卫) ②`SELECT` ③`UPDATE`(status/published_version/…) ④`INSERT editorial_releases` ⑤`INSERT editorial_scene_audit` | ④失败后 scene 已是 `published` 且 `published_version=1`，但没有 release 行 → 学习者读 `published_detail`（按 `published_version == version` join）**短暂 404**。**自愈**：再编辑→提交→通过→发布时 `published_version` 单调 +1 并成功插入新 release，join 立刻成立 | **可接受（自愈）**。依据：`published_version` 只增不减，重复版本号不可能冲突；`verify --invariants` 检查"published_version>0 必有对应 release"并可列出需修复的场景。审计行可能缺失（不自动补） |
| `POST /sync/push` (`apply_batch`) | 每条 progress：①`SELECT`(get) ②`SELECT`(duplicate) ③`INSERT/UPDATE` ④`INSERT sync_changes`；最后 commit | 中途失败=部分条已入库，重试用 `operation_id` 幂等台账（`sync_operations`）+ `updated_at` 新旧比较 → 收敛；**并发同一 progress id**：`pg_advisory_xact_lock` 失效 → ③`INSERT` 撞 `uq_user_word_progress`/主键 → 未捕获 `IntegrityError` → **500**（`test_concurrent_same_progress_push_keeps_single_row` 断言语义在云模式下失败） | 记录为**已知回归项**；建议修法（P1，⚠ 需主理人点头）：把 progress 插入改为 `ON CONFLICT DO NOTHING RETURNING id`，无返回即记 `duplicate_word`（单语句，原子，SQLite/PG 通吃，约 4 行）。不做也可接受：影响=一次 500，客户端重试收敛 |
| 签到（`checkins`） | 单条 `INSERT … ON CONFLICT (user_id, checkin_date) DO NOTHING RETURNING checkin_date` | — | ✅ 单语句原子，D-03 ④ 通过 |
| `tools/bootstrap_first_admin.py` | ①`LOCK TABLE users …`（无会话 → 锁立即释放）②`SELECT` ③`UPDATE users` ④`INSERT audit` | "只能有一个 admin"不再是原子的 | 记录：该工具是**单机一次性运维动作**，并发执行概率≈0；文档要求"停服务后运行" |

**缓解总览（已纳入设计）**

1. **能单语句的地方就是单语句**：签到 upsert（已有）、乐观锁 `UPDATE … WHERE revision`（已有，`rowcount` 由适配层还原）、`ON CONFLICT DO NOTHING`（迁移工具）。
2. **中间态也是合法态**：`published_version` 单调 + `published_detail` 按版本 join 的自愈特性（上表已论证）；新创建的草稿即使缺审计也可见可编辑。
3. **可发现/可修复**：`verify --invariants` 检查（a）`published_version>0 ⇒ release 存在`；（b）`role != student` 无审计行；（c）`editorial_scenes.revision` 与最新审计 revision 的落差（仅报告）。
4. **可验证的并发/冲突测试**（T05，`tests/test_cloudbase_concurrency.py`，`RUN_CLOUDBASE_TESTS=1` 才跑）：
   - 过期 revision 更新 → `409`（单语句守卫，与 SQLite 结果一致）；
   - 4 线程并发注册同名 → 恰 1 个 200，其余 409；
   - 2 线程并发签到同日 → 都 200，`counts.checkins == 1`；
   - 2 线程并发 publish 同一场景（同 revision）→ 恰 1 个 200，另 1 个 409（①的 `rowcount` 守卫有效）；
   - 3 线程并发 push 同一 progress → **断言收敛**：无 500 或 允许 500 但 `sync/status` 里 `progress` 恰 1 行（依主理人是否批准 §2.4 的 P1 修法二选一，写入报告）。
5. **可选的强加固（不在本期，写下决策标准）**：若用户对发布/角色变更的原子审计有硬要求 → 用 `exec-pgsql` 建 3 个 PL/pgSQL 函数（`wf.publish_scene`、`wf.role_change`、`wf.register_user`），把"多语句"压成一条 `SELECT * FROM wf.…($1,…)`。**代价**：SQLite 仍走 ORM → 两套状态机实现、两套测试。**触发条件**：出现"云端审计/发布不一致"的真实事故，或用户要求"审计必须与业务变更同语句"。届时需主理人批准业务代码改动。

### 2.5 启动时的 Alembic / schema 校验

现状 `app/main.py` 在 lifespan 里：`MigrationContext.get_current_revision()` → 未版本化则按列探测 stamp → 落后则 `command.upgrade(config,"head")`；`compare_metadata` 只在测试里用。**逐表 `inspect()` 的 introspection 在云模式下是灾难**（每张表 4–6 次 HTTP：27 表 ≈ 130 次往返 → 10–30s 启动）。

设计（云模式专用，SQLite/直连 PG 保持原逻辑不动，`test_p0_schema_recovery.py` / `test_database_takeover.py` 不受影响）：

1. 新增 `app/database/schema_gate.py`：`run_startup_gate(engine, config)`，`main.py` 里按 `settings.data_backend == "cloudbase"` 二选一调用。
2. **云模式检查顺序（共 3–4 次往返）**
   - ① `SELECT version_num FROM alembic_version`（1 次）。`!= head` 时：`CLOUDBASE_AUTO_MIGRATE=true` → `command.upgrade(config,"head")`（与 Alembic 0001–0009 同一条代码路径，实际只会在"迁移工具已建好 schema"之后罕见触发）；`false` → 抛 `RuntimeError("云端 schema 版本落后（当前 %s，需要 %s）：请先运行 tools/cloudbase_migrate.py apply")`。
   - ② **结构指纹**（1 次聚合 SQL）：
     ```sql
     SELECT c.relname AS table_name, a.attname AS column_name,
            format_type(a.atttypid, a.atttypmod) AS pg_type, a.attnotnull AS not_null,
            pg_get_expr(d.adbin, d.adrelid) AS col_default
     FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
     JOIN pg_attribute a ON a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped
     LEFT JOIN pg_attrdef d ON d.adrelid=c.oid AND d.adnum=a.attnum
     WHERE n.nspname='public' AND c.relkind IN ('r','p') AND c.relname = ANY($1)
     ORDER BY 1,2
     ```
     与 `SchemaFingerprint.expected(Base.metadata)`（同一 `format_type` 字符串口径：`VARCHAR`→`character varying(n)`、`BIGINT`→`bigint`、`TIMESTAMP`→`timestamp without time zone`、`TIMESTAMPTZ`→`timestamp with time zone`、`BOOLEAN`→`boolean`、`JSON`→`json`、`FLOAT`→`double precision`、`TEXT`→`text`、`INTEGER`→`integer`）对齐后取 `md5`；不一致 → 抛可读中文差异（缺表/多列/少列/类型不符），**拒绝启动**（D-06 ②）。
   - ③ **多余表检测**（1 次）：`SELECT relname FROM pg_class … WHERE nspname='public' AND relkind IN ('r','p') AND relname <> ALL($1::text[])`（白名单含 27 张表 + `alembic_version` + `spatial_ref_sys`；`geography_columns`/`geometry_columns` 是 view 不在范围内）→ 非空则拒绝启动并列出（D-01 ①）。
   - ④ 索引/约束摘要（可选 1 次）：`pg_indexes` + `pg_constraint` 的 `string_agg` 指纹，仅记日志，不阻断（避免因 PG 命名细节误伤启动）。
3. **失败语义**：所有拒绝信息走 `RuntimeError`（与现状一致，uvicorn 直接退出），文案含"下一步该跑什么命令"。
4. `compare_metadata` 保留给 SQLite/直连 PG 的测试；云模式的等价物是 §3.5 的 `verify`（离线可跑）。

### 2.6 性能预算（N-02，写进迁移报告）

| 场景 | 语句数（含鉴权 2 次：`auth_sessions` + `users`） | 网关往返 | 备注 |
|---|---|---|---|
| `GET /admin/scenes`（20 条分页） | 2（count+page）+2 | **4** | `N-01` 目标 ≤5s 首屏 / ≤3s 翻页 |
| 打开详情（`versions` + `audit` 并发 2 请求） | 2×(2+2)=8，两请求并行 | **≈4 串行** | ≤3s 目标 |
| 登录 | 7（见 §2.4 表） | 7 | |
| `GET /health` | 1（`SELECT 1`） | 1 | `pool_pre_ping` 已关 |
| `POST /sync/push` K 条 progress | 1 + 4K + 1 签到 | **1+4K** | **已知放大项**：K=20 ≈ 81 次往返。Android 端一次推送通常 ≤几行；写进报告的"每页面查询数 × 往返"小节并标注为网关固有限制 |
| 建 engine 一次 | 4 | 4 | `PGDialect.initialize` |

**可选优化（P2，不在本期）**：鉴权 `session JOIN user` 压成 1 条（每请求省 1 次）；`sync_service` 每条 progress 把"duplicate 查询"换成 `ON CONFLICT DO NOTHING`（每行省 1 次 + 修掉 §2.4 的并发 500）。

---

## 3. 全量迁移与校验设计

### 3.1 工具与子命令（`wordflow-backend/tools/cloudbase_migrate.py`）

| 子命令 | 位置写云端？ | 作用 |
|---|---|---|
| `backup` | 否 | 停服务后拷 `.db` + `-wal` + `-shm` 到 `docs/cloudbase-split/backup/<utc>/`（**gitignore**），在副本上 `PRAGMA wal_checkpoint(TRUNCATE)` + `integrity_check` + 逐表计数 + 记录源文件 `sha256`/`mtime` |
| `preflight`（默认） | 否（只读） | 校验 env 与 api_key 是否存在（**只打印"已设置/未设置"**）、网关 `SELECT 1`、云端 `public` 对象清单、`alembic_version`、源快照表数与行数、DDL 语句数、待插入行数、逐表 diff 计划 → `reports/preflight-<ts>.json` |
| `apply` | **需 `--apply`** | 顺序执行：schema → 安全加固 → 数据 → 序列对齐 → verify → 报告；任一步失败**立即停**并输出后续重跑指引 |
| `verify` | 否（只读） | 独立复跑：行数、全量内容哈希、结构指纹、约束/索引、序列、invariants、权限与 RLS、`alembic_version` → `reports/verify-<ts>.{json,md}`，FAIL 时 exit != 0（M-03） |
| `rollback` | 视参数 | `--show` 打印"切回 SQLite"的完整步骤（改 `DATABASE_URL` 即可）；`--drop-schema --confirm` 才 `DROP TABLE … CASCADE`（重来用） |
| 开关 | | `--sqlite-src <副本路径>`（默认指向 `backup/<最新>/wordflow_backend.db`）、`--replace-rows`（`DO UPDATE` 而非 `DO NOTHING`）、`--reset-schema`、`--dry-run`（= preflight） |

### 3.2 schema 创建方式（选定 Alembic 重放）

- **选定**：`apply` 在"云端无任何业务表"时，用**同一适配器**跑 `alembic upgrade head`（0001→0009）。理由：N-03"Alembic 是单一事实来源"，不产生第二份手写 DDL；`dialect.name=='postgresql'` → 0002 的 `alter_column` PG 分支、`with_variant(Integer,'sqlite')`→`BIGINT`、`op.execute(...)` 的 `INSERT…SELECT`/`DELETE…ROW_NUMBER()` 均按 PG 语义执行（已逐条读过 0001–0009，无 `batch_alter_table`、无非匿名子查询、无 SQLite 方言 SQL）。
- 规模：27 `create_table` + ~40 `create_index` + 十余 `add_column` + ~6 `op.execute` ≈ **90 条语句 ≈ 90 次往返**（一次性，预计 20–60s，`--apply` 报告记录耗时）。
- 幂等/断点：`alembic_version` 不存在且 `public` 已有业务表 → **拒绝继续**并提示 `--reset-schema`（`DROP TABLE IF EXISTS <27 表> CASCADE` 后再跑）；`alembic_version == head` → 跳过 schema 步骤。
- **CloudBase 迁移历史**：`cloudbase_migrations.control_schema_migrations` 保持不写（那是 `tcb db pg migration`/`managePgDatabase` 的账本）。项目自己的版本账本是 `alembic_version`；在 `docs/cloudbase-split/reports/` 写明"PG 结构来源 = Alembic 0001–0009"，并列出 `tcb db pg migration list` 为空的现状。
- **备选（仅当 Alembic 重放被网关拒绝时启用）**：`alembic upgrade head --sql`（offline 模式，剥掉 `BEGIN/COMMIT`）导出单份 DDL → 以一条 `applyMigration` 交给 CloudBase 迁移历史（平台侧原子执行）。**决策标准**：出现 `DATABASE_42xxx/42601` 且判定为语句形状问题即切换；切换后仍必须写 `alembic_version='0009'`。
- **安全加固（紧跟建表，同一事务意图内逐条）**：
  ```sql
  REVOKE ALL ON TABLE public.<t> FROM anon, authenticated;          -- 27 张，逐表显式
  REVOKE ALL ON SEQUENCE public.<seq> FROM anon, authenticated;     -- serial 序列，逐条
  ALTER TABLE public.<t> ENABLE ROW LEVEL SECURITY;                 -- 无 policy；后端角色 BYPASSRLS
  ```
  可选环境级：`ALTER DEFAULT PRIVILEGES FOR ROLE cloudbase_postgres_postgres_9ixh9o9y IN SCHEMA public REVOKE ALL ON TABLES/SEQUENCES FROM anon, authenticated;`（**需主理人确认**，见 §4.3）。

### 3.3 数据读取（含 WAL）

- **不直接读 `wordflow_backend.db`**（WAL 里有 966KB 未 checkpoint，只拷 `.db` 会丢；直接开原库可能触发 checkpoint 改动源文件，违背 M-04）。
- 流程：停 8019 服务 → `backup`（拷三件套到 `backup/<utc>/`）→ **只打开副本**：`sqlite3.connect(副本)` → `PRAGMA wal_checkpoint(TRUNCATE)` → `PRAGMA integrity_check` → `SELECT count(*)` 逐表。
- 迁移读取用 **SQLAlchemy SQLite engine 读副本**（不是裸 `sqlite3`），这样 DateTime/Boolean/JSON 的类型处理器与写 PG 的一侧**对称**，避免"空字符串/0/1/NULL/JSON 文本"的二次改写（R12）。
- 源文件哈希/`mtime` 前后比对写进报告（M-04）。

### 3.4 数据写入（幂等、类型、时区）

- 表顺序 = `Base.metadata.sorted_tables`（拓扑序：`users` → 其子表 → `editorial_scenes` → `editorial_releases`/`editorial_scene_audit`；`ai_conversation` 先于 `ai_conversation_message`）。
- 每表一条多行语句：`pg_insert(table).values([...]).on_conflict_do_nothing(index_elements=pk)`（全部用适配器编译 → 参数 `%(name)s`→`$n`、`::TYPE` 生成、JSON/Bigint 绑定一致）。24 行 → **11 条语句**（0 行表跳过）。
- **不覆盖已存在行**（默认 `DO NOTHING`）：重复运行 0 变更（D-04）；验收期云端新增行不会被二次运行抹掉（M-04）。需要纠正值时才 `--replace-rows`（`DO UPDATE`）。
- **时区坑（C7 实测 `TimeZone=PRC`）**：`editorial_*` 的 3 个 `timestamptz` 列若写入 naive datetime 会被当 +08 → 差 8 小时。工具在绑定时对 `col.type.timezone and dt.tzinfo is None` → `dt.replace(tzinfo=UTC)`；并单测覆盖（当前这 3 张表 0 行，"空表假 PASS"风险 R12 已规避）。
- **序列对齐**（每表一条，共 5 个自增列；含 0 行表）：
  ```sql
  SELECT setval(pg_get_serial_sequence('public.<t>','<col>'),
                COALESCE((SELECT max(<col>) FROM public.<t>), 0) + 1, false)
  ```
  覆盖 `login_logs.id`、`token_usage_log.id`、`account_role_audit.id`、`sync_changes.seq`、`editorial_scenes.id`、`editorial_scene_audit.id`；`editorial_releases` 是复合主键（无序列）。
- 逐语句重试：写语句**不自动重试**（§2.2）；单条多行 INSERT 是原子的，失败即整条未生效 → 重跑安全（`DO NOTHING`）。

### 3.5 校验（`verify`，可独立复跑）

1. **行数**：源副本 vs 云端，各 1 条 `count(*)`（云端用 `UNION ALL` 单条语句，28 张表 → 1 次往返）。
2. **全量内容哈希**（数据量 24 行 → 做全量，不抽样）：两侧都读成 Python 行，按"规范化序列化"（列名排序；`None`→`null`；`bool`→0/1；数值→十进制字符串；`datetime`→UTC ISO8601（naive 视为 UTC）；JSON 文本→`json.loads` 后 `sort_keys`；字符串原样）→ 逐行 `sha256` 排序后聚合 → 表级哈希；两侧比对。**为什么不用 SQL 侧 `md5(row_to_json(...))`**：SQLite 与 PG 的时间/布尔文本格式不同，必然假 FAIL。
3. **结构**：`SchemaFingerprint`（§2.5 ②）+ 索引/约束清单（`pg_indexes`/`pg_constraint` 逐表排序串比对）+ `alembic_version == head`。
4. **序列**：`last_value`/`is_called` 与 `max(pk)` 一致（0 行表应为 `is_called=false, last_value=1`）。
5. **Invariants**（§2.4 缓解 3）：`published_version>0` 必有对应 release；`role != 'student'` 且无 `account_role_audit` 行（仅告警）。
6. **权限/暴露面**：`has_table_privilege('anon', 'public.<t>', 'SELECT'|'INSERT')` 全 false；`has_table_privilege('authenticated', …)` 全 false；`pg_class.relrowsecurity` 全 true。
7. **报告**：`docs/cloudbase-split/reports/migration-<ts>.json`（机器可读）+ `.md`（人读摘要：时间、源/目标标识（**仅 env id，无密钥**）、alembic 版本、逐表源/目标行数、结构 diff、序列对齐值、权限检查、PASS/FAIL、耗时）。**报告模板禁止字段**：`password_hash`、`refresh_token_hash`、任何 `api_key`/token/连接串（S-04）。日志/证据目录 `docs/cloudbase-split/evidence/`（`.gitignore` 已忽略 `/docs/**/evidence/`）。

### 3.6 备份与回退（D-05）

- 备份 = `backup/<utc>/wordflow_backend.db`（已 checkpoint）+ 原始三件套；放在 `docs/cloudbase-split/backup/`（**需在 `.gitignore` 追加** `docs/cloudbase-split/backup/`，且 `*.db*` 已全局忽略）。
- **回退步骤（写进交付说明，演练一次）**：①停服务 → ②`wordflow-backend/.env` 里把 `DATABASE_URL` 改回 `sqlite:///./wordflow_backend.db`（或删掉云模式行）→ ③起服务 → ④`/health/ready` 的 `data_backend == sqlite` → ⑤跑 A-03 关键链路。**注意**：迁移后云端新增的行**不会**回到 SQLite（不做双写，Q-05）；回退是"回到迁移前快照"。演练时记录被丢弃的云端新增行清单（`verify` 的"额外新增行"报告）。
- **云端清理重来**：`rollback --drop-schema --confirm` + 重新 `apply`。

---

## 4. 安全设计

### 4.1 凭据

- 仅 `CLOUDBASE_API_KEY`（`Field(repr=False)`）＋ `.env`（已在 `.gitignore`，另有 `wordflow-backend/.env.local`）。**代码/文档/报告/前端/dist/APK/日志/命令行参数**一律不出现。
- URL 里只有环境 ID（`postgresql+cloudbase://<envId>`），不含密钥 → 日志打印 URL 也安全。
- 日志脱敏：只记 `sql` 首 120 字符 + 参数个数 + `request_id`；**不记 parameters**；异常消息只放网关 `code/message/requestId`。
- 轮换：控制台/`manageAppAuth(deleteApiKey)` 删旧 + 建新 → 改 `.env` → 重启。文档写步骤，不写值。
- 扫描验收（D-07）：`rg -n "CLOUDBASE_API_KEY\s*=\s*\S{8,}|ak-[A-Za-z0-9]{10,}|Bearer\s+[A-Za-z0-9._-]{20,}" --glob '!node_modules' --glob '!.venv'` 命中 0（对 `web/dist`、`docs/` 单独再过一次）。

### 4.2 网关暴露面（C3/C4 的直接后果）

| 项 | 现状（实测） | 本期处置 |
|---|---|---|
| `public` 默认 ACL | 新表自动 `anon=SELECT`、`authenticated=ALL`、序列 `anon=rwU` | 建表后**立即**逐表 `REVOKE ALL … FROM anon, authenticated`；`verify` 用 `has_table_privilege` 断言 false |
| RLS | 未启用 | 逐表 `ENABLE ROW LEVEL SECURITY`（无 policy）；执行身份有 `BYPASSRLS`（C1）→ 后端不受影响，非 BYPASSRLS 角色零可见行 |
| PostgREST `/v1/rdb/rest/<table>` | 只要 `anon`/`authenticated` 有 GRANT 就能读写 | 上述两条使其无效；`verify` 追加**负向实测**：`managePgDatabase(action="execute", role="anon", confirm=true, sql="select count(*) from public.users")` 必须报权限拒绝（`cloudbase_postgres` 是 `anon` 成员，C1 → 该测试可行） |
| Publishable Key | 可能已存在 | 项目**任何地方不使用**；前端/Android 不含网关地址与任何 Key（S-03 扫描：`rg -n "tcloudbasegateway|CLOUDBASE|api.tcloudbase" web/ app/` 命中 0） |
| 浏览器可直达接口 | — | 只有本机 FastAPI `/api/v1/*`；无任何云端 SQL 接口暴露（S-03 清单） |

### 4.3 需要主理人确认的一项环境级改动

`ALTER DEFAULT PRIVILEGES FOR ROLE cloudbase_postgres_postgres_9ixh9o9y IN SCHEMA public REVOKE ALL ON TABLES/SEQUENCES/FUNCTIONS FROM anon, authenticated;`
- 好处：以后新增表默认也不放开（防止"忘 REVOKE"）。
- 风险：**改的是共享实例上该角色的默认权限**，会影响同一角色在 `public` 里创建的**其它**对象（含平台/其它任务建的）。
- 默认策略：**不做**，改为"建表后逐表 REVOKE 由迁移工具强制 + `verify` 断言"；如主理人同意，再作为 `apply --harden-defaults` 的可选项执行并记入报告。

### 4.4 应用层鉴权边界（不变）

- `/api/v1/admin/*` 仍由 `get_current_user`（JWT + `auth_sessions` 行）+ `require_roles` 判定；`X-Client-Token` 中间件不变（A-01）。换库不放松（S-01 的 5 身份×接口矩阵在 SQLite 与云端各跑一遍）。
- 前端隐藏不算鉴权：`student` 直接调 `/admin/*` 仍 401/403（S-02）。
- 迁移工具：默认只读（`preflight`/`verify`）；`apply` 需 `--apply`；`--drop-schema` 需 `--confirm`；工具本身不监听端口、不提供 HTTP 入口。

---

## 5. 验收与测试策略（映射 PRD 验收矩阵）

| 层 | 用例/脚本 | 覆盖 | 运行条件 |
|---|---|---|---|
| 单元（离线，必跑） | `wordflow-backend/tests/test_cloudbase_adapter.py`：假网关（内存 transport）验证 `%(name)s→$n`、`%%→%`、`RETURNING 1` rowcount、`RETURNING id`、bool/int/float/datetime/JSON 回铸、UTC 归一、错误码→异常映射、只读重试/写不重试、超时 | D-03 机制、N-04 | 无需凭据，默认 `pytest` |
| 单元（离线） | `tests/test_cloudbase_schema_fingerprint.py`：`format_type` 口径归一、缺列/多列/类型不符 diff | D-06、D-01 | 默认 |
| 单元（离线） | `tests/test_cloudbase_migrate.py`：SQLite→SQLite 假目标的行数/内容哈希/序列对齐/diff 检测/幂等（M-05） | M-01/D-04 | 默认 |
| 集成（真实云，显式开关） | `tests/test_cloudbase_cloud.py`（`RUN_CLOUDBASE_TESTS=1` + `CLOUDBASE_TEST_DATABASE_URL=postgresql+cloudbase://<env>`；否则 skip）：`/health`+`/health/ready` 的 `data_backend`、登录/me、管理端读链路、签到幂等、重复用户名 409、`revision` 409 | D-03、W-06、A-05 | 需 `.env` 有 key；**严禁 truncate**（见下） |
| 集成（并发） | `tests/test_cloudbase_concurrency.py`：§2.4 列的 5 条 | D-03 ④⑤、R2 | 同上 |
| 回归（SQLite 基线） | `pytest -q`（146 passed / 5 skipped 不下降）；`WF_TEST_DATABASE_URL` 保持原样 | A-01、A-02、N-04 | 默认 |
| 前端单元 | `npm test`（`tests/admin-gate.test.mjs`） | W-01/W-02 逻辑 | 无后端 |
| 前端构建 | `npm run build`（`vue-tsc --noEmit && vite build`）；产物清单断言无 `Learner`/`baseline` chunk（`ls dist/assets` + `! grep -r baseline dist`） | W-03 | — |
| 浏览器 E2E | `node tests/browser-smoke.mjs`（合成响应）；`python web/tools/p0_browser_smoke.py`（真实后端 + 真实浏览器，SQLite 与云模式各跑一遍） | W-01…W-05、W-06、W-07、W-08 | Playwright/Chromium |
| 迁移工具演练 | `backup` → `preflight` → `apply --apply` → `verify` ×2（第二次 0 变更）→ `verify` 24h 内复跑 → `rollback --show` 演练 | D-01/D-02/D-04/D-05、M-01…M-04 | 需 key；**先停 8019**（Q-07） |
| 安全扫描 | 密钥正则扫描（全仓 + `web/dist` + `docs/`）；`app/` 0 变更（`git status`）；`has_table_privilege` 断言；`role=anon` 负向读 | D-07、S-03、S-04 | — |
| Android 回归 | `:app:testDebugUnitTest`（211）与 `:app:assembleDebug`；`app/` 0 变更；云模式下用等价 HTTP 客户端跑 A-03 的 8 步 | A-02、A-03 | 环境允许时 |
| 性能 | 登录 / 列表 / 详情各 5 次取均值与 p95；每页面语句数 × 往返（§2.6 表）；超标按 Q-10 量化说明 | N-01、N-02 | — |

**测试隔离（重要）**：`tests/conftest.py` 现在在 `WF_TEST_DATABASE_URL` 存在时会 `TRUNCATE … RESTART IDENTITY CASCADE` 全部 `public` 表 —— **对生产云库是灾难**。设计：
- 云模式测试**不走** `WF_TEST_DATABASE_URL`，改用独立的 `RUN_CLOUDBASE_TESTS=1` + `CLOUDBASE_TEST_DATABASE_URL`；
- `pytest_sessionstart` 增加硬护栏：`if engine.dialect.driver == "cloudbase": return`（不 truncate），且新增 env `ALLOW_CLOUDBASE_TRUNCATE` 才允许特例；
- 云测试只用随机后缀账号（`wfqa_<uuid6>`）、并在结束时把"新增行清单"写进 `evidence/`（Q-12：保留，不删）。

---

## 6. 风险清单与回退

| # | 风险 | 概率/影响 | 处置 |
|---|---|---|---|
| R1 | 适配可行性（PRD 最大风险） | **已降级**（离线原型跑通真实 ORM 路径，NOTES §2） | 剩余不确定：真实网关的 `code`/`sqlstate` 细节与 `json` 列返回形状（C8 观测为文本 → 已做容错 deserializer） |
| R2 | 无跨语句事务（§2.4） | 中/中 | 影响清单 + 中间态合法化 + `verify --invariants` + 5 条并发测试；可选 P1 修 progress 竞态；可选 PL/pgSQL 强加固 |
| R3 | 性能：每语句一次往返；`sync push` O(4K) | 中/中 | §2.6 预算表 + 实测上报（N-01/N-02）；`pool_pre_ping` 关闭；批量走 `insertmanyvalues`；P2 优化清单 |
| R4 | 类型/时区（网关全文本、`TimeZone=PRC`） | 已缓解 | `colspecs` 回铸 + UTC 归一 + 迁移工具 naive→UTC；`DateTime` 回读断言（`login_logs.created_at`、`editorial_*.updated_at`） |
| R5 | 序列未对齐 → 首次写入撞键 | 低/高 | `setval` 每表一条 + `verify` 断言 + "迁移后插入一条"用例（D-02 ④） |
| R6 | WAL 未 checkpoint 丢数据 | 低/高 | `backup` 拷三件套 + 副本 checkpoint + integrity_check + 计数；**从不直读源库** |
| R7 | `public` 默认 ACL 把表开放给 `anon`/`authenticated` | **高（实测存在）**/高 | §4.2 逐表 REVOKE + RLS + `verify` 断言 + `role=anon` 负向实测；环境级 `ALTER DEFAULT PRIVILEGES` 待拍板 |
| R8 | 密钥泄露 | 低/高 | 仅 env；`repr=False`；日志不记参数；报告模板禁字段；扫描 0 命中 |
| R9 | 迁移后旧 token 失效 | 低/中 | Q-03 已定：沿用 `JWT_SECRET` + 全量迁 `auth_sessions`（4 行）→ 有效期内会话不失效；文档写明"轮换则全员重登"选项 |
| R10 | Web 清理不彻底（`Learner`/`baseline`/`/learn` 残留、旧测试仍断学习端） | 中/中 | §1.1 清单 + 产物 grep 断言 + `npm test` 重写 |
| R11 | 验收污染（共享实例） | 低/中 | 只动 `public` 下我们 27 张表；云测试不 truncate、随机账号、行数前后快照；`app/`/`docs` 外不动 |
| R12 | 数据量小造成"假 PASS" | 中/中 | 结构指纹 + 约束/索引清单 + 全量内容哈希 + 边界值插入用例（空串/NULL/布尔/毫秒/JSON/空表序列） |
| R13 | 共享实例上其它任务建同名表 | 低/中 | `verify` 的"多余表"检测 + 建表前 `preflight` 要求 `public` 无业务表（否则停）；命名沿用现有 27 个表名，不加前缀（Q-09 判定：命名空间安全，见下） |

**Q-09 结论（命名空间/暴露面）**：`public` 现有仅 PostGIS 对象；无同名冲突 → **不加表前缀、不建独立 schema**（保持"迁移=搬运不改名"，主键/索引/约束名最小惊讶）。暴露面问题不是命名空间而是默认 ACL（R7），已用 REVOKE+RLS 解决。若在 `apply` 前的 `preflight` 发现 `public` 已有任何非白名单表 → 中止并要求人工确认。

**回退**：见 §3.6（切 `DATABASE_URL` 即可；单变量回退，N-03）。

**若需要"真事务"的升级路径（决策标准）**：① 出现 ≥1 次"业务变更已生效但审计/版本缺失"的真实事故，或 ② 用户明确要求审计与业务必须同语句原子，或 ③ `sync push` 的 O(4K) 往返导致验收不达标 → 三条任一成立，则向用户提"把实例改为 `DEDICATED`（可获得 TCP + 真事务，代码用 `psycopg` + `DATABASE_URL=postgresql+psycopg://…`，本设计 §2 可整层替换，其余全部保留）"。这是**唯一**能根除 R2/R3 的方案，本设计已把它隔离在 `app/database/cloudbase/` 一层之内。

---

## 7. 环境变量与交付清单（给工程/交付）

```dotenv
# 云模式（切换只改这两行；不写则默认 SQLite，行为与今天一致）
DATABASE_URL=postgresql+cloudbase://large-thrush-d8gil8soie2e28e0e
CLOUDBASE_API_KEY=<由用户/主理人写入 .env，勿入文档/对话>
# 可选
# CLOUDBASE_GATEWAY_URL=https://large-thrush-d8gil8soie2e28e0e.api.tcloudbasegateway.com
# CLOUDBASE_TIMEOUT_SEC=10
# CLOUDBASE_READ_RETRIES=2
# CLOUDBASE_AUTO_MIGRATE=true
# 测试
# RUN_CLOUDBASE_TESTS=1
# CLOUDBASE_TEST_DATABASE_URL=postgresql+cloudbase://large-thrush-d8gil8soie2e28e0e
```

**需要用户/主理人提供或拍板**
1. **`CLOUDBASE_API_KEY`**：环境里目前**没有** `api_key`（C11 `Total: 0`）。获取方式二选一：控制台 `https://tcb.cloud.tencent.com/dev?envId=large-thrush-d8gil8soie2e28e0e#/env/apikey` 创建；或主理人用 `manageAppAuth(action="createApiKey", keyType="api_key", keyName="wordflow-backend", expireIn=0)` 创建后**直接写入 `wordflow-backend/.env`**（值不经对话/文档）。建议 `expireIn=0`（长期运行）。
2. 是否允许 §4.3 的**环境级** `ALTER DEFAULT PRIVILEGES`（默认不做）。
3. 是否批准 §2.4 的 **P1 修法**（`sync_service` progress 插入改 `ON CONFLICT DO NOTHING`，修掉并发 500）——唯一建议改动的业务代码，约 4 行。
4. 迁移窗口确认：`apply` 前**停掉 8019 服务**（Q-07 已同意停写）。

**不做的事**（沿用裁定）：不做双写（Q-05）；不部署 Web/后台上云（Q-06）；不改 Android（A-02）；不调付费 AI（D-09）；不删验收新增行（Q-12）。

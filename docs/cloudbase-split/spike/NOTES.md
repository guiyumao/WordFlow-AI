# 探测笔记：CloudBase PG 网关事实与适配可行性（R1 预验证）

日期 2026-12-20。全部探测均为**只读**（`queryPgDatabase` SELECT / `tcb api DescribeApiKeyList` / SQLite `mode=ro`），
未写入任何云端 DDL/DML、未改动源码、未触碰 8019 服务、未打印任何凭据。

环境：`large-thrush-d8gil8soie2e28e0e` / 实例 `postgres-9ixh9o9y` / `TenantType=SHARED` / PostgreSQL **17.11**。

---

## 1. 云端事实（已核实）

| # | 事实 | 证据 |
|---|---|---|
| C1 | 执行身份 `cloudbase_postgres_postgres_9ixh9o9y`：`rolsuper=false`、**`rolbypassrls=true`**，是 `anon`/`authenticated`/`service_role` 的成员（`pg_has_role = true`） | `select current_user, rolbypassrls ...` |
| C2 | `public` 里只有 PostGIS 系统对象（`spatial_ref_sys` 8500 行 + 2 个 view），无业务表。另有 `auth`/`storage`/`pgdoc_*`/`cloudbase_migrations` 平台 schema | `action=objects` |
| C3 | **`public` 的默认权限把新表直接开放给浏览器角色**：`pg_default_acl`（role=`cloudbase_postgres_postgres_9ixh9o9y`，objtype `r`）= `{anon=r, authenticated=arwdDxtm, service_role=arwdDxtm, self=arwdDxtm}`；序列 `S` = `anon=rwU`；函数 `f` = `anon=X`。=> 我建完表后，**PostgREST `/v1/rdb/rest/<table>` 用 Publishable Key（anon）就能 SELECT 全表**，`authenticated` 还能写 | `select ... from pg_default_acl` |
| C4 | `anon` 对 `public` 有 USAGE（`has_schema_privilege=true`），对 `spatial_ref_sys` 有 SELECT（默认放行，与 C3 一致） | `has_schema_privilege/has_table_privilege` |
| C5 | **`exec-pgsql` 一次只能一条语句**：`SELECT 1; SELECT 2` → `ERROR: syntax error at or near ";" (SQLSTATE 42601)`。没有多语句/事务块入口；`BEGIN` 也不可能 | `queryPgDatabase(sql="SELECT 1 AS a; SELECT 2 AS b")` |
| C6 | 无服务端会话保证。连续两次调用命中同一 backend 且 `set_config('wordflow.probe',…)` 值可见（连接池复用），但**不能依赖**：无 session 亲和、可能换 pid。=> 临时表 / `SET` / 会话级 advisory lock 一律不可用；`pg_advisory_xact_lock` 只在单条语句内有效（跨请求等于没加锁） | 两次 `pg_backend_pid()` + GUC 探测 |
| C7 | 会话 `TimeZone = PRC(+08)`，`DateStyle=ISO`。`now()` 返回 `...+08`。=> 无时区 `timestamp` 不受影响；`timestamptz` **写入 naive datetime 会被当 +08 解释，差 8 小时**；读出是 `2026-12-20 15:26:52.852436+08` | `select current_setting('TimeZone'), now()` |
| C8 | **`exec-pgsql` 把每个标量都当文本返回**：`count(*)`→`"1"`、`1+1`→`"2"`、`true`→`"true"`、`1.5::float8`→`"1.5"`、`bigint`→`"123456789012"`、`null`→`null`、`jsonb`→`"{\"on\": 2}"`（字符串）。=> 适配层必须按列类型回铸 `int/bool/float/datetime/json` | 混合类型 SELECT 探针 |
| C9 | 需要的并发/锁函数存在：`pg_advisory_xact_lock`、`hashtext`、`pg_advisory_lock`；扩展有 `postgis 3.5.0`、`vector 0.8.2`、`pgdoc 0.116`、`plpgsql`（无 `pgcrypto`） | `pg_proc` / `pg_extension` |
| C10 | `statement_timeout=0`、`lock_timeout=0`、`idle_in_transaction_session_timeout=0`、`max_connections=2048`、`default_transaction_isolation=read committed`、`search_path="$user", public, extensions` | `pg_settings` |
| C11 | **环境里当前没有 `api_key` 类型凭据**（`DescribeApiKeyList KeyType=api_key` → `Total: 0`）。`tcb` CLI 只在 PATH（需登录态换临时凭据），长期运行时必须有 `api_key` | `tcb api tcb DescribeApiKeyList`（值已脱敏，仅看 Total） |
| C12 | 本机 SQLite（`mode=ro` 只读打开，未改动文件）：27 张业务表 + `alembic_version=0009`，业务行合计 **24** 行（users 3、user_profiles 3、user_settings 3、user_devices 3、auth_sessions 4、login_logs 6、ai_response_cache 1、scene_challenge 1、scene_challenge_turn 1、scene_practice_events 1、token_usage_log 1），其余 16 表 0 行 | `sqlite3.connect("file:wordflow_backend.db?mode=ro", uri=True)` |

### 由 C3 直接得出的硬性要求（写进安全设计）

1. 建表之后**必须立刻**对 27 张表 + 其序列执行 `REVOKE ALL … FROM anon, authenticated`（用显式表名，避免动到 PostGIS/平台对象）。
2. 同时 `ALTER TABLE … ENABLE ROW LEVEL SECURITY`（无 policy）：`cloudbase_postgres` 有 BYPASSRLS 不受影响，而任何非 BYPASSRLS 角色（anon/authenticated）即使被误授 GRANT 也读不到行 —— 双层兜底。
3. 可选（环境级）：`ALTER DEFAULT PRIVILEGES FOR ROLE cloudbase_postgres_postgres_9ixh9o9y IN SCHEMA public REVOKE …`，让以后新建的表默认也不放开。属**环境级改动**，需主理人点头（见 02_ARCH §4.3）。
4. `role="anon"` 负向测试可做（C1 说明 `cloudbase_postgres` 是 anon 成员，`managePgDatabase(action="execute", role="anon", confirm=true, sql="select count(*) from public.users")` 必须报权限拒绝）。

---

## 2. R1 预验证：SQLAlchemy 同步 ORM 能否走单语句 HTTP 网关

两个离线脚本（不联网、不连库、不改产品代码），直接用仓库真实模型：

```
cd wordflow-backend
./.venv/Scripts/python.exe ../docs/cloudbase-split/spike/compile_probe.py
./.venv/Scripts/python.exe ../docs/cloudbase-split/spike/dialect_probe.py
```

### `compile_probe.py`（确认 DBAPI 收到的文本与参数）

- psycopg2 方言（`paramstyle='pyformat'`）编译结果形如
  `INSERT INTO login_logs (…) VALUES (%(user_id)s::VARCHAR, …, %(created_at)s::BIGINT) RETURNING login_logs.id`
  → `%(name)s → $n`、`%% → %` 的重写规则可 100% 覆盖现有语句（含 `LIKE '%%' || $1 || '%%' ESCAPE '/'`、`lower(users.username) = $1`、`LIMIT $n OFFSET $n`）。
- `op` 级别为 `datetime`（无 bind processor，需自行 `isoformat`）、`dict/list`（JSON 列已由 SQLAlchemy `json.dumps` 成字符串）。
- `IN (…)` 的 `POSTCOMPILE` 参数在**执行期**展开，DBAPI 拿到的永远是展开后的文本 —— 不影响重写。

### `dialect_probe.py`（`postgresql+cloudbase` 方言 + 自造 DBAPI，跑真实 ORM 路径）

| 机制 | 结论 |
|---|---|
| 方言注册 | `registry.register("postgresql.cloudbase", …)`；`dialect.name == "postgresql"`、`dialect.driver == "cloudbase"` → 现有 `dialect.name == "postgresql"` 分支（`sync_service` 的 `pg_insert`、Alembic 0002 的 `alter_column`、`bootstrap_first_admin` 的 `LOCK TABLE`）**自动走 PostgreSQL 语义** |
| 自增主键 | ORM `flush()` 生成 `INSERT … RETURNING login_logs.id`，DBAPI 回一行即得 `row.id = 1` ✅ |
| `rowcount` | 网关不返回行数；适配层对 `UPDATE/DELETE`（无 `RETURNING`）追加 `RETURNING 1 AS __wf_affected` 并消费结果 → `rowcount=1`（命中）/`0`（revision 过期）→ **`scene_workflow.reserve()` 的乐观锁语义成立** ✅ |
| 类型回铸 | 网关把一切标量给成文本（C8）→ 用 `Dialect.colspecs` 覆盖 `Boolean/Integer/BigInteger/Float/DateTime/Date/JSON`：`"3"→3`、`"false"→False`、`{"phrase":…}` 文本→`dict`、`"2026-12-20 21:05:00+08"→datetime(UTC)` ✅（不改任何模型代码） |
| 时区 | `DateTime(timezone=True)` 读回 `+08`，processor 统一 `astimezone(UTC)` → API 继续输出 UTC 瞬刻（与 SQLite 路径一致） |
| 批量 | SQLAlchemy `insertmanyvalues` 生效：3 行 flush = **1 次** 语句（`INSERT … SELECT … FROM (VALUES …) … RETURNING`）；默认 `use_insertmanyvalues=True` |
| 建连开销 | `PGDialect.initialize()` 每个 engine 一次 4 次往返：`select pg_catalog.version()`、`select current_schema()`、`show transaction isolation level`、`show standard_conforming_strings` |
| `render_bind_cast` | 基类默认不设（`PGDialect` 无该属性，psycopg2 方言才 `True`）；设 `render_bind_cast = True` 后回到显式 `::VARCHAR/::BIGINT/::JSON/::TIMESTAMP WITH TIME ZONE` 绑定转换，PG 类型推断更稳 ✅ |

### 结论

**R1 判定：可行。** 同步 ORM 代码（`db.get/query/flush/execute(update…)/commit`）可以在"一 HTTP 调用 = 一条语句"的网关上跑通，
且不需要改业务代码即可得到：正确的方言分支、`RETURNING` 主键、`UPDATE` 的行数、类型回铸、乐观锁 409。

**但有一条不可绕过的语义损失**：`commit()` 只能是空操作，一个请求内的多条语句各自自动提交，
无跨语句事务/回滚。影响面与缓解见 `02_ARCH.md §2.4`。

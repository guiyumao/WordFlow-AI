# WordFlow-AI-P9 增量 PRD：Web 独立管理端 + CloudBase PostgreSQL 全库迁移

| 项 | 内容 |
|---|---|
| 文档 | 增量需求文档（简单 PRD），`docs/cloudbase-split/01_PRD.md` |
| 作者 | 许清楚（产品经理）；评审：架构师、主理人 |
| 版本 / 日期 | v1.0 / 2026-12-20 |
| 语言 | 中文（与用户要求一致） |
| Project Name | `wordflow_cloudbase_split`（snake_case） |
| 技术栈约束 | 沿用现状，不自选新栈：Web = Vue 3 + Vite + TypeScript（`web/`）；后端 = FastAPI + SQLAlchemy 同步 ORM + Alembic（`wordflow-backend/`）；Android = Java/XML 原生（`app/`，本次不改） |
| 方向依据 | 用户已拍板 3 条：① Android 保持用户端、Web 改为纯管理端；② CloudBase PostgreSQL + 后端适配接入；③ 全库迁移 |
| 文档边界 | **只定义需求与验收**。驱动选型、方言实现、路由实现、目录结构属架构/开发设计，本文字里不是实现规格；文中出现的文件名仅用于佐证现状 |

---

## 1. 背景与现状（经源码核对）

| # | 事实 | 出处 |
|---|---|---|
| B1 | Web 现为**单页双角色**：`identity.role === 'student'` → 默认路由 `/learn`，其余角色 → `/admin`；`/learn` 渲染 `Learner.vue`，`/admin` 渲染 `Admin.vue`；`/login` 共用；`student` 打开 `/admin` 时有一个 403 区块（含"回到学习工作台"按钮） | `web/src/App.vue` |
| B2 | Web 登录页当前带"没有学习账号？注册"入口，调用 `/api/v1/auth/register`；该接口**一律创建 `student`**（`role="student"`） | `web/src/App.vue`、`wordflow-backend/app/api/v1/auth.py` |
| B3 | 本地入口 `local_p9.py`（`Start-P9.cmd` 启动，`127.0.0.1:8019`）把 `/login`、`/learn`、`/admin` 全部指向同一份 `web/dist/index.html`，并静态挂载 `web/dist`；就绪后自动打开 `/login` | `wordflow-backend/local_p9.py`、`Start-P9.cmd` |
| B4 | 管理端现有能力（`Admin.vue` + `/api/v1/admin/*`）：场景列表（搜索/状态筛选/20 条分页）、新建草稿、九字段编辑与保存（`revision` 乐观锁）、提交审核、审核通过 / 退回（原因必填）、发布、回滚历史版本、版本列表与审计列表、账号角色管理（仅 `admin`，不能改自己，原因必填）。前端按钮可见性：`reader = reviewer\|admin`、`writer = content_editor\|admin` | `web/src/Admin.vue`、`app/api/v1/scene_workflow.py`、`app/api/v1/auth.py` |
| B5 | 鉴权链：`get_current_user`（Bearer JWT + `auth_sessions` 校验 撤销/过期/设备）→ `require_roles`；`require_admin`；场景工作流 `staff = content_editor\|reviewer\|admin`、`editors = content_editor\|admin`；`/admin/users*`、`/admin/diagnostics` 需 `admin` | `app/api/deps.py`、`app/api/v1/*` |
| B6 | 数据库：`DATABASE_URL` 默认 `sqlite:///./wordflow_backend.db`；`session.py` 对非 SQLite 已有 PG 连接池参数与 `pool_pre_ping`；Alembic head = **0009**（0001–0009）；SQLAlchemy **同步** ORM | `app/core/config.py`、`app/database/session.py`、`alembic/versions/` |
| B7 | 当前 SQLite 实例快照（只读查询，2026-12-20）：**27 张业务表 + `alembic_version`=0009**；数据量极小：`users` 3、`user_profiles` 3、`user_settings` 3、`user_devices` 3、`auth_sessions` 4、`login_logs` 6、`ai_response_cache` 1、`scene_challenge` 1、`scene_challenge_turn` 1、`scene_practice_events` 1、`token_usage_log` 1，其余 16 张业务表为 0 行（含 `editorial_scenes`/`editorial_releases`/`editorial_scene_audit`/`account_role_audit`）。注：库处于 WAL 模式，`-wal` 约 966 KB 未 checkpoint，**按文件拷贝 `.db` 会丢数据** | 只读统计 + `wordflow_backend.db-wal` |
| B8 | 代码中存在**依赖数据库方言的行为**：`sync_service.py` 按 `dialect.name == "postgresql"` 选择 `pg_insert`/`sqlite_insert` 做 `on_conflict_do_nothing`；`auth.py` 用 `with_for_update()`；`scene_workflow.py` 用 `rowcount != 1` 判乐观锁、`IntegrityError`/`OperationalError` 映射业务错误；`DateTime(timezone=True)` 与 naive `utc_timestamp` 混用；`MILLIS = BigInteger().with_variant(Integer,"sqlite")` 毫秒时间戳 | `app/services/sync_service.py`、`app/api/v1/auth.py`、`app/api/v1/scene_workflow.py`、`app/models/all_models.py` |
| B9 | 本机 venv **未安装任何 PG 驱动**（`psycopg`/`asyncpg` 均无）；`requirements.txt` 未列 PG 驱动；`tests/test_postgres_concurrency.py` 5 条 PG-only 用例当前 skip | `.venv` 探测、`requirements.txt`、`DEV_STATE.md` |
| B10 | CloudBase：环境 `large-thrush-d8gil8soie2e28e0e`（别名 large-thrush，ap-shanghai，PG 模式），实例 `postgres-9ixh9o9y`，`TenantType=SHARED` → **仅支持 SDK / 网关 HTTP API，不能从本机用 PG TCP 直连**；网关提供 PostgREST 表接口与管理员 SQL 接口 `/v1/rdb/exec-pgsql`（需 API Key）；库内目前**只有 PostGIS 系统对象**（`geography_columns`、`geometry_columns`、`spatial_ref_sys`），无业务表 | 主理人核实结论 |
| B11 | Android 通过本地配置端口访问后端（`local.properties` 有 `wordflow.port=8019`，默认 8002），学习数据主要在本机 Room；Android 基线：211 JVM 测试、`assembleDebug` 通过 | `app/build.gradle.kts`、`DEV_STATE.md` 2026-12-20 段 |

**现状归纳为一句**：功能是齐的，问题是"一份单页应用同时服务学习端和管理端"以及"数据落在本机 SQLite"。本次只做这两件事，其余不动。

---

## 2. 目标与非目标

### 2.1 Product Goals（3 个，正交）

| 编号 | 目标 | 可衡量结果 |
|---|---|---|
| G1 | **一端一责**：Web 只服务内容管理与账号治理；学习能力只留在 Android | 学习者在 Web 无法进入任何学习界面；内容编辑/审核发布员/管理员在 Web 完成既有全部管理动作 |
| G2 | **数据驻云且可迁移、可校验、可回退**：全部业务表结构与数据迁入 CloudBase PostgreSQL，后端经 CloudBase 网关读写，迁移与校验可重复执行 | 迁移后每张表行数与内容一致；重复执行结果稳定；校验脚本可独立复跑并产出报告；失败可切回 SQLite |
| G3 | **Android 零回归**：用户端接口契约与既有行为不变；本地 SQLite 开发/测试路径仍可用 | 现有后端测试与 Android JVM 测试基线不下降；Android 关键链路（注册登录、同步、学习统计、场景练习、已发布场景读取）在 CloudBase 后端下通过 |

### 2.2 非目标（Out of Scope，本版不做）

| # | 不做 | 说明 |
|---|---|---|
| N1 | Android 端 UI/功能改造 | 用户端代码与包结构不动；只验证兼容性 |
| N2 | 任何新功能（新 AI 能力、新学习模块、新管理功能） | 增量 PRD 只做形态拆分 + 数据驻云 |
| N3 | 把 Web 前端或 FastAPI 后端部署到公网托管 / CloudBase 静态托管 | 本次只要求**数据库**在 CloudBase；`Start-P9.cmd`/本机 8019 运行方式保持；若需要另立需求（见 Q-06） |
| N4 | 调用付费 AI 做验证 | 迁移、验收、测试全程不触发付费模型调用 |
| N5 | 多租户、多环境（测试/预发/生产）治理、备份策略运营化 | SHARED 实例共享属性相关的隔离/RLS 只做记录与风险提示（Q-09） |
| N6 | 让 Web 用户端与 Android 功能对齐（如补齐 Web 学习能力） | 已拍板移除，不做迁移或保留 |
| N7 | 数据清洗/脱敏/账号合并 | 迁移是"搬运 + 校验"，不改写业务值（密码哈希、会话哈希原样搬迁） |
| N8 | 本地开发机部署 PostgreSQL 替换 SQLite | SQLite 仍是默认开发/测试后端 |

---

## 3. 术语

| 术语 | 含义 |
|---|---|
| 用户端 / Android 端 | `app/` 原生 Android 应用，`student` 使用 |
| 管理端 / Web 端 | `web/` Vue 单页，仅 `content_editor`、`reviewer`、`admin` 使用 |
| 学习者 `student` | 默认角色；只能使用 Android |
| 内容编辑 `content_editor` | 管理端：建/改草稿、提交审核 |
| 审核发布员 `reviewer` | 管理端：审核通过/退回、发布、回滚 |
| 系统管理员 `admin` | 管理端全部能力 + 账号角色管理 + 诊断 |
| CloudBase 网关 | 云端实例的唯一访问通道：PostgREST 风格表接口 + 管理员 SQL 接口（`/v1/rdb/exec-pgsql`） |
| SHARED 实例 | 共享型 PG，仅 HTTP/SDK 访问，无 TCP 直连 |
| 方言/驱动适配 | 让后端现有 SQLAlchemy 数据访问代码能走网关（设计层，本 PRD 不规定做法） |
| 全库迁移 | 27 张业务表 + `alembic_version`：结构 + 数据 + 约束/索引，整体搬迁 |
| 迁移报告 | 机器可读/可读的文件：表清单、源/目标行数、结构 diff、校验结果、耗时、非敏感参数 |
| 校验（verify） | 只读比对：行数、主键集合、唯一键/外键完整性、抽样字段内容、schema 与模型一致 |
| 回退（rollback） | 后端切回 SQLite 且业务可用；以及云端迁移中断后的清理重来 |
| `baseline/` | `web/public/baseline` 下的学习端静态数据（场景 JSON、图片），仅 `Learner.vue` 使用 |

---

## 4. 角色与用户故事

### 4.1 角色 × 端 权限矩阵（目标态）

| 角色 | Android 用户端 | Web 管理端 | 管理端可见模块 | 管理端禁止 |
|---|---|---|---|---|
| `student` | 全部既有学习能力（不变） | **不可用**：登录后显示拒绝页 | 无 | 任何管理界面、任何 `/api/v1/admin/*` |
| `content_editor` | 同普通账号（既有行为） | 可用 | 场景工作台（列表/新建/编辑/提交）、版本与审计（只读） | 审核/发布/回滚、账号角色管理 |
| `reviewer` | 同上 | 可用 | 场景工作台（只读/搜索/详情）、审核通过/退回、发布、回滚、版本与审计 | 新建/编辑内容、账号角色管理 |
| `admin` | 同上 | 可用 | 全部 + 账号角色管理 + 诊断 | 修改自己的角色、审核自己提交/编写的场景（后端既有规则） |
| 未登录访客 | 不适用 | 只看到管理端登录页 | 无 | 任何数据 |

> 说明：管理端**不提供自助注册入口**。新管理成员的产生路径只有一条：已有账号 + `admin` 在"账号角色"里改角色（账号可先由管理员在别处注册获得，或通过既有 `tools/bootstrap_first_admin.py` 初始化；具体见 Q-02）。

### 4.2 用户故事

| 编号 | 角色 | 故事 |
|---|---|---|
| US-01 | Android 学习者 | As a learner，我希望继续用现有 App 注册、登录、同步、学习、做场景练习，**在数据搬到云之后一切照旧**，这样我的学习记录不会因为后端换库而丢失或行为变化 |
| US-02 | Web 管理员 | As an admin，我希望打开 Web 就只看到管理端（登录后直达 `/admin`），不用再区分自己是不是学习者，这样入口更清楚、也不会有学习者数据混在同一个界面 |
| US-03 | Web 内容编辑 | As a content_editor，我希望在管理端新建/编辑场景草稿并提交审核，版本和审计记录都能看到，这样工作流和现在一样 |
| US-04 | Web 审核发布员 | As a reviewer，我希望审核通过、退回（必须写原因）、发布、回滚都还能用，这样内容发布节奏不受拆分影响 |
| US-05 | Web 管理员 | As an admin，我希望能在管理端改他人角色（不能改自己、必须写原因），以便控制谁能进管理端 |
| US-06 | 学习者（被拒绝访问 Web） | As a learner，我在 Web 登录后希望**明确看到"Web 仅面向内容管理，学习请使用 Android 应用"**并可以退出登录，而不是被带到学习工作台或看到管理员才懂的报错 |
| US-07 | 运维/交付者 | As an operator，我希望用一条命令把全部表与数据迁到 CloudBase 并拿到校验报告；失败可以重跑，必要时切回 SQLite，信心里有数 |
| US-08 | 安全/审计 | As a security owner，我希望云端 API Key 只存在环境变量/本机密钥存储中，不进源码、不进前端包、不进日志、不进迁移报告，管理接口的鉴权不因换库而放松 |

### 4.3 学习者访问 Web 的期望行为（明细）

| 场景 | 期望 |
|---|---|
| 未登录访问 `/` 或 `/admin` 或任意管理路径 | 显示管理端登录页（文案不再出现"创建学习账号"） |
| `student` 正确登录 | 停在管理端拒绝页：标题类"403 / 仅限内容管理使用"，一句话说明"学习请在 Android 应用登录"，提供**退出登录**；**不得**出现"回到学习工作台"之类入口，不发起任何管理数据请求 |
| `student` 直接访问 `/learn` | 不渲染任何学习界面；表现为拒绝/不存在（HTTP 状态码表现见 Q-01） |
| `student` 会话过期后刷新 | 回登录页并提示"会话已到期，请重新登录" |
| `student` 用管理接口（直接调 `/api/v1/admin/*`） | 后端仍返回 403（不得依赖前端隐藏） |
| 任何角色在管理端调用用户学习类接口 | 无 UI 入口；后端接口按既有实现保留（Android 依赖），不新增匿名访问 |

---

## 5. 功能需求池

优先级：**P0 必须**（缺一不可交付）/ **P1 应该**（本轮尽量做，缺陷可记录不影响主交付）/ **P2 可选**。
编号前缀：`W` Web 管理端、`A` Android 兼容、`D` 数据库与后端接入、`S` 数据边界与安全、`M` 迁移工具、`N` 非功能。

### 5.1 Web 管理端独立形态（W）

| ID | 级别 | 需求 | 验收标准（可验证） |
|---|---|---|---|
| W-01 | P0 | **入口与路由**：`/admin` 为管理端唯一功能入口；根路径 `/` 直接进入管理端流程（未登录→登录页，已登录管理角色→`/admin`）；无登录时访问任意管理路径显示登录页；直接刷新 `/admin`、浏览器前进/后退均能正确恢复 | ①`GET /` 未登录落到登录页；②登录后地址栏为 `/admin`；③在 `/admin` 刷新不 404 且仍为管理界面；④`popstate`（前进/后退）后页面与地址一致 |
| W-02 | P0 | **角色准入**：仅 `content_editor`/`reviewer`/`admin` 可进入管理端；`student` 登录后被拒绝（拒绝页，含退出按钮）；未知/非法角色给可读提示且不进入；管理端登录页不提供注册入口 | ①4 个角色逐一登录断言落地页（3 个到 `/admin`，1 个到拒绝页）；②登录页无"注册"字样与入口；③非法角色（模拟后端返回）不白屏、有中文提示 |
| W-03 | P0 | **移除 Web 学习端**：不再提供 `/learn` 学习界面与 `Learner` 视图；`web` 产物不再包含"学习端"页面及其专属静态资源（`baseline/` 若仅学习端使用则不随管理端产物发布）；相关前端代码/依赖按开发规范清理（需求层面：不再随 Web 交付） | ①访问 `/learn` 不出现任何学习界面（重定向/拒绝/不存在三者之一，须与 Q-01 决策一致）；②产物清单中无 `Learner` 相关 chunk；③`web` 现有自动化测试按新形态更新并通过；④管理端首屏请求列表里无 `/baseline/*` 请求 |
| W-04 | P0 | **会话与退出**：登录、静默刷新（401 后刷新一次）、刷新失败→回登录页并提示"会话已到期"、退出（清本地凭证 + 调 `/auth/logout`）、退出时服务器未确认的提示；页面重新可见时校验会话有效性——全部保持现状语义 | ①过期 access token + 有效 refresh → 自动续期且操作成功；②refresh 被撤销 → 回登录页 + 明确提示；③退出后浏览器回退不能回到管理内容；④刷新页面仍保持登录 |
| W-05 | P0 | **管理端核心能力不回归**：场景列表（关键词搜索、状态筛选、20/页分页、空态、错误重试）；新建草稿；九字段编辑与保存草稿（`revision` 乐观锁冲突提示，冲突后可重新读取）；提交审核；审核通过；退回（原因必填）；发布；回滚（选历史版本 + 原因必填）；版本列表；审计列表；`admin` 账号角色管理（列表、改角色、不能改自己、原因必填、变更后提示） | 一份可复跑的 4 角色端到端验收脚本/清单（内容编辑建草稿→提交；审核员通过→发布→改版→回滚；退回需原因；admin 改角色成功且不能改自己；并发/过期操作撞 `revision` 给 409 中文提示）逐项 PASS 并留截图或响应记录 |
| W-06 | P0 | **管理端在 CloudBase 数据后端下可用**：W-05 的核心链路（至少：登录、场景列表、读详情+版本+审计、账号列表）在切换数据后端后同样通过 | D-03 切换后用 W-05 清单核心项复测 PASS，证据同 W-05 格式 |
| W-07 | P1 | **管理端界面文案去学习化**：登录页品牌文案、拒绝页、404 页、顶部账号信息的标题/说明不再出现"学习手账""开始一小课""注册学习账号"等面向学习者的表述；页面 `title` 不含误导 | 目检登录页/拒绝页/404 页文案清单（截图 + 文字），无学习者向入口/话术 |
| W-08 | P2 | **管理端入口可预测**：`/login` 保留为登录页地址（兼容旧书签/脚本），访问 `/login` 已登录时自动进入管理端 | ①已登录访问 `/login` 自动跳 `/admin`；②未登录访问 `/admin` 落到同一登录界面 |

### 5.2 Android 用户端零回归（A）

| ID | 级别 | 需求 | 验收标准 |
|---|---|---|---|
| A-01 | P0 | **API 契约冻结**：`/api/v1/*` 的路径、方法、请求/响应字段、错误结构 `{code,message,data}` 与错误码，及 `X-Client-Token` 中间件行为不变；不新增仅管理端可用的破坏性变更 | 后端既有测试全绿（SQLite 基线：146 passed / 5 skipped 不下降）；对 Android 实际使用的接口（`/auth/register`、`/auth/login`、`/auth/refresh`、`/auth/logout`、`/auth/me`、`/auth/devices*`、`/sync/*`、`/statistics/*`、`/scene-practice`、`/scenes`、`/scenes/{id}`、`/checkins` 等）输出一份契约比对清单（改前/改后一致） |
| A-02 | P0 | **Google/Android 本地能力不受影响**：Android 不改代码、不改包结构；本地 Room 数据不迁移、不清空 | Android JVM 测试基线 211 条全绿（或记录环境限制原因）；`assembleDebug` 通过；`git status` 无 `app/` 变更（流程约束） |
| A-03 | P0 | **切库后关键链路可用**：在后端指向 CloudBase PG 时，Android（或等价的模拟客户端）完成 注册→登录→设备上报→同步/统计读取→场景练习提交→读取已发布场景→签到→登出，全部成功且数据可在云端查到 | 一条端到端记录（请求/响应摘要）覆盖上述 8 步，全部 200/业务 `code=0`；云端对应表行数增长可核 |
| A-04 | P0 | **本地开发/测试路径保留**：不配置云凭据时，后端仍默认使用 SQLite，`Start-P9.cmd`/`local_p9.py` 照常可启动；Alembic 在 SQLite 上仍可升级到 0009 或 head | 清空/不设云相关 env 后启动成功；`/api/v1/health` `db_ok=true` 且后端后端类型为 sqlite；pytest 在同一环境全绿（PG-only 用例 skip 可接受） |
| A-05 | P1 | **会话一致性**：SQLite 与 CloudBase 两种后端下，同一账号的 token 签发/校验/撤销逻辑行为一致（撤销后立刻 401、过期按 TTL） | 两种后端各跑同一组会话用例（登录、撤销、过期、刷新）结果一致 |

### 5.3 后端数据库切换到 CloudBase PG（D）

| ID | 级别 | 需求 | 验收标准 |
|---|---|---|---|
| D-01 | P0 | **全库结构迁移**：27 张业务表（含 `users`、`user_profiles`、`user_settings`、`user_devices`、`auth_sessions`、`login_logs`、`checkin_records`、`sync_operations`、`sync_changes`、`user_word_progress`、`review_log`、`mastery_evidence`、`scene_challenge`、`scene_challenge_turn`、`ai_response_cache`、`token_usage_log`、`ai_story`、`ai_conversation`、`ai_conversation_message`、`exam_paper`、`exam_attempt`、`user_wrong_question`、`scene_practice_events`、`account_role_audit`、`editorial_scenes`、`editorial_releases`、`editorial_scene_audit`）与 `alembic_version` 在 CloudBase PG 建成；主键、唯一约束、外键（含 `ON DELETE CASCADE`）、索引、非空、默认值、检查约束（`ck_users_role`）齐备；PG 中不残留多余的业务表 | ①云端表清单 = 27 业务表 + `alembic_version`（PostGIS 系统对象、网关自建对象可白名单排除并写入报告）；②`alembic_version` = head（当前 0009）；③模型元数据与云端实际结构 diff 为空（或差异逐条列明并经架构师确认）；④约束/索引清单逐表比对一致 |
| D-02 | P0 | **全量数据迁移**：所有业务表数据完整迁入，值不改写（含密码哈希、`refresh_token_hash`、JSON 文本、毫秒时间戳、布尔）；自增主键的序列/生成器位置需与当前最大 id 对齐，后续插入不撞键 | ①逐表 `COUNT(*)` 源=目标（基线须为**迁移时刻**重采的值，写入报告；文档快照 B7 仅作参照）；②每表主键集合比对一致（或哈希比对一致）；③抽样/全量字段内容比对一致（至少含 `users` 3 行全部字段、`auth_sessions`、`login_logs`、`scene_practice_events`、`ai_response_cache`）；④迁移后新插入一条记录（如新注册账号/新审计）不发生主键冲突 |
| D-03 | P0 | **后端经 CloudBase 网关接入**：后端能把数据后端切到 CloudBase PG 并完成真实读写（SHARED 实例不能 TCP 直连，须走 SDK/网关 HTTP）。切换只靠**环境变量/配置**（如数据后端选择、网关地址、环境标识、API Key 等，具名由架构师定），不改业务代码，不改默认值；后端需正确识别自身为 PostgreSQL 方言（影响 `sync_service` 的 `on_conflict` 分支、`with_for_update`、`rowcount`、`IntegrityError` 映射等既有行为） | ①仅设置环境变量后启动，`/api/v1/health` 的 `db_ok=true`、`/api/v1/health/ready` 的 `database` 反映真实后端（postgresql 语义）；②不设变量时行为与今天一致（SQLite）；③D-01/D-02 校验之外，跑一遍 S-01 鉴权回归 与 A-03 端到端；④签到幂等（`on_conflict_do_nothing`）与并发重复用户名/并发签到在云端行为正确（参照 `tests/test_postgres_concurrency.py` 的断言语义，可另写云端用例）；⑤乐观锁 `revision` 冲突返回 409 而非静默成功 |
| D-04 | P0 | **迁移可重复执行**：迁移工具重复运行不产生重复行、不误删、不报错卡死；对已是目标状态的库为"0 变更/一致"；中途失败后可重跑至一致 | ①连续运行 2 次：第 2 次报告显示无需变更，逐表行数不变；②人为中断后重跑（如清空目标业务表重来）能到达一致；③`alembic_version` 保持 head |
| D-05 | P0 | **失败可恢复 / 可回退**：迁移前须先备份 SQLite（**必须包含 WAL 内容**：经 SQLite 连接 checkpoint 或一致性导出，不得只拷 `.db` 文件）；云端迁移失败不得留半成品（事务或清理后重来）；任一步失败可通过"把后端切回 SQLite"恢复服务 | ①备份文件存在且可被 SQLite 打开并计数与源一致；②回退演练：指向 SQLite 启动后 A-03 的 Android 关键链路可用；③失败场景（构造校验失败）下云端不残留超出预期的数据、后端仍可回退 |
| D-06 | P0 | **启动时 schema 一致性**：后端启动时保持"版本→结构"校验语义：落后则升级到 head；不可识别/schema 不一致（云端存在未建模的表/列或结构不符）**拒绝启动或明确降级**并输出可读中文错误，不静默带病服务 | ①正常启动：自动到 head，重复启动幂等；②构造不一致（云端多一列/少一列）→ 启动失败或按既定策略处理，日志有可读原因；③`/api/v1/health/ready` 在数据库不可用时返回 503 语义（与现状一致） |
| D-07 | P0 | **凭据只从环境变量/本机密钥存储注入**：CloudBase API Key 等密钥不写入源码、`web/dist`、仓库跟踪文件、测试固件、迁移报告、命令行参数（避免出现在进程列表）、常规日志、错误响应 | ①全仓检索密钥样式/密钥字面值 0 命中（含 `web/dist`、`docs/`）；②后端日志（启动+一次完整请求）0 命中；③`.gitignore` 覆盖承载密钥的本地文件；④交付文档只写变量名与获取方式 |
| D-08 | P1 | **部署/运维说明**：一份可执行的配置说明（变量清单、获取凭据方式、启动命令、健康检查、回退步骤），不泄露密钥 | 文档存在且按文档可从零启动（新人可跟随验证；以验收记录为准） |
| D-09 | P1 | **AI/外发边界**：切库后配置中不应因换库而意外启用付费 AI；缺省不触发付费模型；模型密钥沿用本机既有托管方式（`LLM_WINDOWS_KEY` 等），本次不新增密钥落盘 | 验收全程 `token_usage_log` 不因验收操作新增付费记录（或记录为 0 增量）；配置清单中付费开关默认关闭 |
| D-10 | P2 | **数据后端选择的可观测性**：健康/诊断接口能看出当前数据后端类型与连通性（不暴露连接串与密钥） | `/api/v1/health` 或 `/health/ready` 有后端类型字段；`/admin/diagnostics` 在 admin 下可用且不含密钥 |

### 5.4 数据边界与安全（S）

| ID | 级别 | 需求 | 验收标准 |
|---|---|---|---|
| S-01 | P0 | **管理接口继续受角色鉴权保护，不因换库放松**：`/api/v1/admin/*` 全部需要登录 + 对应角色（`admin` 专属接口不接受其他角色）；未登录 401、无角色 403；乐观锁/状态机规则（不能审自己、退回需原因、回滚需版本）保持 | 对每条 `/admin/*` 与场景转换动作，用 匿名 / `student` / `content_editor` / `reviewer` / `admin` 5 种身份断言状态码与业务码；SQLite 与 CloudBase 两种后端结果一致 |
| S-02 | P0 | **发布/草稿边界不变**：`/api/v1/scenes`、`/api/v1/scenes/{id}` 只返回"当前已发布版本"，需登录；未发布草稿、`editorial_releases` 历史版本、`editorial_scene_audit` 不对非 staff 暴露 | 构造草稿状态场景→学习者/未知身份读取列表/详情无该草稿；`student` 直接访问 `/admin/scenes*` 得 403 |
| S-03 | P0 | **最小权限**：云端凭据按最小必要授权使用，不在前端/Android 出现任何云端写能力；不新增匿名或仅靠前端隐藏的接口；不把云端 SQL 接口暴露给浏览器 | 前端构建产物与 APK 中检索云端地址/Key 0 命中；列出"浏览器可直达的接口"清单，无云端网关/SQL 接口；`web` 的运行时代码只调用 `/api/v1/*` |
| S-04 | P1 | **迁移中的敏感数据**：密码哈希与会话令牌哈希原样迁移（不重算、不输出明文、不在报告/日志中打印）；备份文件不含明文口令且不提交仓库 | 报告中仅出现计数与哈希摘要，不出现 `password_hash`/`refresh_token_hash` 原值；备份路径在 `.gitignore` 内 |
| S-05 | P1 | **迁移后旧会话策略明确**：`auth_sessions`/`login_logs`/`user_devices` 保留；若因 `JWT_SECRET` 变更导致旧 token 失效，须在交付说明中明示"所有端需重新登录" | 交付说明写明策略；验收包含"迁移后Android 旧 token 仍可用 或 明确要求重新登录"的一致结论（决策见 Q-03） |

### 5.5 迁移/校验工具作为交付物（M）

| ID | 级别 | 需求 | 验收标准 |
|---|---|---|---|
| M-01 | P0 | **可复用一键迁移工具**：仓库内提供（`wordflow-backend/tools/` 或同级工具目录）迁移入口，一条命令完成"预检→结构→数据→校验→报告"；默认**不写云端**（需显式 `--apply` 类开关），支持只读校验子命令；不依赖手工 GUI 操作 | ①`--help` 列出子命令；②不带 apply 时云端无写入（行数不变）；③带 apply 后到一致；④只读 verify 命令可单独运行 |
| M-02 | P0 | **迁移报告（文件）**：含 时间、源/目标标识（不含密钥）、`alembic` 版本、逐表源/目标行数与比对结果、结构/约束差异、序列对齐值、校验结论（PASS/FAIL）、失败原因、耗时；机器可读（JSON）+ 人读摘要（MD）之一或两者 | 报告落到 `docs/cloudbase-split/` 指定位置（如 `reports/`），内容可被复核；本例数据量下应给出完整 27 表行数 |
| M-03 | P0 | **校验证据可独立复跑**：校验不是"迁移脚本内部一步"就够，须可独立执行且输出稳定；证据（报告 + 关键命令输出摘要）随交付归档 | 迁移后 24h 内（或交付前）再跑一次 verify，结果与报告一致；证据引用路径写在交付说明 |
| M-04 | P0 | **零副作用**：迁移/校验不调用付费 AI、不写业务表以外的云端对象（除必要的迁移元数据）、不触碰其他环境/并行任务数据、不删除 SQLite 源数据（只读迁移） | 操作前后：源 SQLite 文件未被改写（校验 mtime/哈希或只读打开）；云端表清单无额外业务表；验收操作不产生付费调用记录 |
| M-05 | P1 | **工具自身可测**：迁移映射/校验逻辑有单元测试（可用 SQLite→SQLite 或内存伪目标验证行数比对、序列对齐、差异检测），不依赖真实云端凭据 | 相关测试存在且可离线运行；全量后端测试数不下降 |

### 5.6 非功能需求（N）

| ID | 级别 | 需求 | 验收标准 |
|---|---|---|---|
| N-01 | P1 | **性能（可用性目标）**：管理端典型操作在"本机后端 + 云端 PG（经网关）"下可接受：登录→列表首屏 ≤ 5s；翻页/搜索（20 条）≤ 3s；打开详情（含版本+审计 2 个请求）≤ 3s。指标为**目标**，若网关往返/适配层导致超标，须在迁移报告中量化实测值并说明优化或接受理由 | 记录 5 次实测的均值/p95；超标有说明（不得静默忽略） |
| N-02 | P1 | **性能（网关往返约束）**：架构上应避免"一次页面加载放大为数十次串行 HTTP"。不规定实现，但要给出典型页面（管理端列表/详情、Android 首页统计）的"SQL 查询数 × 网关往返"评估 | 报告中有"每页面查询数与最坏往返估算"小节；`/api/v1/health` 服务端耗时记录 |
| N-03 | P1 | **可维护性**：SQLite ↔ CloudBase 切换为**单一配置入口**；业务代码不散落 `if cloudbase` 分支（适配层收口）；Alembic 迁移脚本仍是一份事实来源（或明确说明 PG 结构的来源与同步方式） | 架构评审确认：切换只改配置；`grep` 业务层无云端分支；后续新增一张表/Migration 的流程写入文档 |
| N-04 | P1 | **可测试性**：默认 `pytest` 不依赖云凭据（离线全绿）；云端相关测试以显式开关单独跑，且不因缺凭据失败；不污染生产/他人数据 | 无凭据环境 `pytest -q` 全绿；带云端开关的用例集列出且可跳过；测试使用隔离账号/表或可清理数据 |
| N-05 | P1 | **可运维性**：提供"迁移前/后"检查清单（备份→预检→迁移→校验→切流→回退演练）；失败可读错误中文、指明下一步 | 清单存在并被验收引用 |
| N-06 | P2 | **可观测**：数据访问错误日志能看到后端类型与操作类型（不含密钥/连接串），便于判断是网关还是数据问题 | 人为制造网关失败，日志有可读上下文 |

---

## 6. 验收矩阵（需求 → 验收方式 → 证据要求）

| 需求组 | 验收方式 | 证据要求（落盘路径建议 `docs/cloudbase-split/evidence/`） |
|---|---|---|
| W-01…W-04、W-07、W-08 | 本机 `Start-P9.cmd` 起服务，浏览器（或自动化脚本）逐场景走查；4 角色登录矩阵 | 截图（登录页/管理端/拒绝页/`/learn` 表现/404）+ 浏览器当前地址列表；角色矩阵表逐项 PASS/FAIL |
| W-05、W-06 | 4 角色端到端清单脚本或手工清单；SQLite 与 CloudBase 各跑一遍 | 操作序列 + 关键响应（状态码/业务码）+ 截图；SQLite 与云端两次结果对照表 |
| A-01、A-02 | 后端 `pytest -q`；Android `:app:testDebugUnitTest`、`:app:assembleDebug`（若环境允许）；接口契约比对清单 | 测试摘要（passed/skipped 数字与基线比）；契约清单（改前/改后一致）；`git diff --stat` 证明 `app/` 未改 |
| A-03、A-04、A-05 | 两种后端各做一次端到端（模拟客户端可）；`D-03` 切换后用 Android 或等价客户端；本地无凭据启动检查 | 端到端记录；`/api/v1/health`、`/health/ready` JSON 输出（脱敏）；云端行数增量截图/查询结果 |
| D-01、D-02、D-04 | 运行迁移工具；运行只读校验；二次运行；查看报告 | `reports/migration-*.json`/`.md`（逐表行数、结构 diff、版本）；验证 SQL 输出摘要（SELECT 结果，不含敏感原值） |
| D-05 | 备份校验 + 回退演练 + 构造失败用例 | 备份文件可读性输出与计数；回退后健康检查与端到端结果；失败用例日志摘要 |
| D-06 | 正常启动 ×2；构造 schema 不一致启动（用隔离测试库/隔离 schema，勿污染目标数据） | 启动日志、`alembic_version` 值、错误信息摘录 |
| D-07、S-03、S-04 | 全仓与产物密钥扫描（正则/字面值）；日志扫描；报告扫描 | 扫描命令 + 结果（0 命中）；`.gitignore` 相关行；产物清单（`web/dist`、APK 不出现在证据中可只给文件列表） |
| S-01、S-02 | 接口鉴权矩阵（5 身份 × 管理接口全集，SQLite 与云端各一次） | 矩阵表：接口 × 身份 → HTTP 状态/业务码 |
| M-01…M-05 | 工具命令行演练、离线单测、只读 verify 复跑 | 命令与输出摘要；测试摘要；迁移前后源 SQLite 哈希/行数对比 |
| N-01、N-02 | 实测计时（多次取均值/p95）；查询数与往返估算 | 计时表；查询数清单与估算说明 |
| N-03、N-04 | 架构评审记录；无凭据 `pytest` | 评审结论（谁、结论要点）；测试摘要 |

**整体通过判定（Exit Criteria，建议）**

1. 全部 **P0** 项 PASS，且无 P0 缺陷遗留；P1 未完成项必须列明原因与影响（不得超过 3 项且均非安全类）。
2. 迁移报告为 PASS，且 verify 复跑结果一致；SQLite 备份与回退演练通过。
3. 密钥扫描 0 命中；`app/` 目录 0 变更。
4. 交付说明含：如何启动（SQLite/CloudBase 两种）、如何回退、如何复跑迁移与校验、遗留问题清单。

---

## 7. 风险与待确认

### 7.1 主要风险（按影响排序）

| # | 风险 | 影响 | 缓解方向（需求层） |
|---|---|---|---|
| R1 | 同步 SQLAlchemy + SHARED 实例不能 TCP 直连：网关是 HTTP 协议，**不是** wire protocol。要么自研 HTTP 驱动/方言，要么改数据访问层；且现有代码依赖方言细节（`sync_service` 按 `dialect.name == "postgresql"` 分支、`with_for_update()`、`rowcount`、`IntegrityError` 映射、自增序列、JSON/Boolean/`MILLIS`） | 这是本次最大不确定项；做不成则 D-03 全盘受阻 | D-03 要求"方言识别正确、事务/行数/冲突语义可验证"；先做**最小连通性验证**（能建表/读写/事务），再决定方案；不达预期要早报主理人重议（如改数据存云端的方式） |
| R2 | 多语句事务与并发语义：一个业务请求可能有多条写（注册、同步、发布状态机），网关 HTTP 调用下能否保证原子 | 数据不一致、状态机半成品 | D-03 验收含并发/冲突用例；必要时架构层收口为"单请求单事务"或补偿设计；对无法原子化的路径明确记录 |
| R3 | 性能：每次查询一次 HTTP 往返，管理端详情页并发 2 个请求、Android 首页统计+同步状态+场景 3 个请求；可能显著变慢 | 可用性下降、超时（前端 18s `AbortSignal.timeout`） | N-01/N-02 要求量化；设超时与错误提示；必要时批处理/缓存（属设计） |
| R4 | 类型与时间语义：`DateTime(timezone=True)`（`editorial_*`）与 naive `utc_timestamp` 混用；SQLite 能容忍的差异在 PG 会显式报错；`MILLIS` 在 PG 为 BIGINT | 迁移时报错或比较逻辑偏移 | D-01/D-02 要求结构 diff 为空、读写往返一致；用 `admin` 场景发布链路与 `login_logs` 时间做抽样比对 |
| R5 | 自增序列未对齐（`users` 是字符串主键无碍；`account_role_audit`、`login_logs`、`token_usage_log`、`sync_changes.seq`、`editorial_scenes.id` 是自增） | 迁移后首次写入撞主键 | D-02 验收含"迁移后新插入成功"与序列对齐值写入报告 |
| R6 | WAL 未 checkpoint：只拷 `.db` 丢数据 | 数据丢失且无人察觉 | D-05 明确备份必须经连接或包含 wal；迁移前先做一致性导出并校验计数 |
| R7 | SHARED 实例是共享资源：表名/schema 命名空间、是否启用 RLS、与其他使用者共存；网关可能暴露 PostgREST 表接口 | 数据边界与越权读取风险 | Q-09 确认命名空间与权限；S-03 要求不暴露网关给浏览器；仅后端持凭据 |
| R8 | 密钥泄露（环境变量被打印、报告误写、Key 落到前端包） | 高 | D-07 扫描验收；报告模板禁止字段；`repr=False`/脱敏 |
| R9 | 迁移后旧 token/JWT 失效或 `auth_sessions` 不一致 | Android 全员掉登录 | Q-03 决策；S-05 要求明确且验证 |
| R10 | Web 端清理不彻底：`Learner`、`baseline/` 或 `/learn` 残留；旧测试仍在断言学习端 | 与"纯管理端"目标不符 | W-03 验收（产物清单 + 测试更新）；`docs`/脚本引用的旧入口一并说明 |
| R11 | 验收污染：本机 SQLite 是演示数据（3 个账号），云端共享实例可能被并行任务使用 | 误伤他人/他任务数据 | M-04 零副作用；测试用隔离账号；云端操作前后行数快照 |
| R12 | 数据量极小带来的"假 PASS"：行数比对通过但语义（约束/默认值/空字符串 vs NULL）没验证到 | 上生产才暴露 | D-01 约束/索引清单逐表比对 + 人为构造边界值插入用例（空串、NULL、布尔、毫秒值、JSON） |

### 7.2 待确认问题（需主理人/用户拍板；括号为产品建议）

| ID | 问题 | 建议 / 影响 |
|---|---|---|
| Q-01 | Web 管理端运行形态：仍仅本机 `127.0.0.1:8019` / 局域网，还是需要独立端口或独立部署？`/learn` 在 HTTP 层希望是 404（服务端不路由）、还是 403、还是前端重定向到 `/admin`（SPA 静态站对任意路径都只能 200）？ | 建议：本轮仅本机/局域网、沿用 8019；`/learn` 前端重定向到管理端入口，不在服务端特殊返回状态（若希望真 403/404 需服务端加规则，工作量小）。需拍板，否则 W-03 验收口径有歧义 |
| Q-02 | 管理账号如何产生：Web 去掉注册入口后，是否确认"管理成员只能由 `admin` 在管理端改角色产生"，并接受新成员账号先以学习者身份在 Android/接口注册、再由管理员提权？是否需要"管理员建号"或"待激活"流程？ | 建议：维持现状改角色机制即可（后端 `register` 恒为 `student`，改角色有审计）；不新增建号接口（属新功能，超范围）。若无初始 admin，沿用 `tools/bootstrap_first_admin.py` |
| Q-03 | 迁移后旧会话是否保留：`JWT_SECRET` 是否沿用本地值（旧 token 继续有效）、还是轮换（所有端需重新登录）？`auth_sessions` 保留原行是否意味着 Android 无需重登？ | 建议：本轮沿用密钥、保留 `auth_sessions` 行，验收"迁移后 Android 免重登"；若安全要求轮换，需同步公告"全员重登"并写入交付说明 |
| Q-04 | 非核心/可重建表是否全迁：`ai_response_cache`（AI 缓存）、`token_usage_log`、`login_logs`、`sync_operations`、`sync_changes` 是否全部迁移？还是允许"空表建结构、缓存类不迁数据"？ | 建议：按"全库迁移"字面全部迁（当前合计 11 行，成本≈0）；若架构师认为缓存类可重建，需明确列出"只建表不迁数据"白名单并经拍板 |
| Q-05 | 旧 SQLite 去留：迁移后是否保留为只读回退副本？保留多久、放哪（仓库外/`docs/cloudbase-split/backup/`且 gitignore）？是否仍允许本地默认 SQLite 继续写入新数据（即本地与云端双写分叉）？ | 建议：保留备份≥交付验收结束，gitignore；云为唯一目标库后，本地默认仍可跑但不再作为权威数据；明确"不做双写" |
| Q-06 | 是否需要把 Web 管理端/后端也托管到 CloudBase 或公网（本次列为非目标）？若需要，是否另开一期？ | 建议：本期不做；`docs/cloudbase-split/` 里记为后续项 |
| Q-07 | 迁移窗口：是否可停写进行（当前数据量几行，秒级）？是否需要"迁移期间后端只读"的操作约定？ | 建议：迁移前停掉本地服务即可，无需复杂双写/增量同步；报告记录迁移时间点 |
| Q-08 | 学习者被拒页的引导去向：仅说明"请使用 Android 应用" + 退出，还是给下载二维码/链接/联系管理员？ | 建议：仅说明 + 退出（无分发渠道信息，避免写死不可用链接） |
| Q-09 | SHARED 实例命名空间：业务表是否需带前缀或放独立 schema 以免与其他使用者/PostGIS 共存冲突？网关 PostgREST 是否默认把 `public` 全部表暴露？是否需要 RLS？ | 建议：先由架构师探测网关可见范围与权限模型；如 PostgREST 默认暴露全部表，则不启用浏览器直连网关，只走后端（S-03） |
| Q-10 | 性能阈值是否接受为"目标值"（允许实测超标时给说明）？还是硬门槛（超标即 FAIL）？ | 建议：P1 目标值 + 必须量化说明，避免因公网网关往返导致无法交付 |
| Q-11 | 后端是否允许为网关适配引入新的第三方依赖/修改 `requirements.txt`？ | 建议：允许，但须在架构评审中登记（属实现决策，PRD 仅提示需要拍板预算） |
| Q-12 | 验收环境：是否允许主理人在本机用现有演示账号做写操作（会在云端产生新行）？是否要求验收后还原到迁移后快照状态？ | 建议：用独立测试账号；验收结束给出"额外新增行清单"并保留（不删真实数据），或经同意后清理 |

---

## 8. 交付物清单（本阶段的期望产出，供后续阶段对齐）

| 序 | 交付物 | 负责角色 | 说明 |
|---|---|---|---|
| 1 | 本 PRD | 产品经理 | 本文件 |
| 2 | 架构方案（数据访问适配、方言/事务、切换配置、Web 剥离方案、回退方案） | 架构师 | 回答 §7.2 与 §7.1 R1–R3 |
| 3 | Web 纯管理端改造（含产物、测试更新） | 开发 | 满足 W-01…W-05、W-07、W-08 |
| 4 | 后端数据后端切换 + 网关接入 | 开发 | 满足 D-01…D-07、D-09、S-01…S-04 |
| 5 | 迁移/校验工具 + 迁移报告 + 证据 | 开发 + 测试 | 满足 M-01…M-05；报告落 `docs/cloudbase-split/reports/` |
| 6 | 验收记录（矩阵逐项、截图、命令输出） | 测试/验收 | 落 `docs/cloudbase-split/evidence/` |
| 7 | 交付说明（启动、回退、复跑、遗留） | 主理人汇总 | 含 Q-03 决定的会话策略说明 |

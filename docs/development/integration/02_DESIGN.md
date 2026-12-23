# 架构设计：WordFlow 跨模块整合（P14 数据桥接 / Web 模块注册表 / Android 装配收敛）

> 阶段：跨模块整合（增量设计）
> 输入：`docs/development/integration/01_PRD.md`（P0-1 ~ P0-8、P1-1 ~ P1-3）
> 基线：后端 `pytest` 253 passed / 13 skipped；Web `npm test` 5/5、`npm run build` 通过；Android `:app:testDebugUnitTest` 230 tests
> 约束：不改既有 API 路径/响应字段/错误码语义；不改 Room schema（v15）；不调用付费 LLM；不碰真实库/生产数据

---

## 1. 方案总览与模块边界

三条互相正交的整合线，彼此不共享代码，可并行开发：

| 线 | 问题 | 方案 | 单一事实来源 |
|---|---|---|---|
| 后端数据桥接 | 背词/签到/场景练习写入主库，但 P14 分析读自己的 `events.sqlite`，出现"做了但统计看不到" | 在 4 个既有写入路径提交成功后，服务端生成等价 P14 事件（`event_id` 确定性、幂等、异常隔离） | 业务主记录（主库）→ `p14/bridge.py` → `p14/store.ingest_events` |
| Web 入口注册表 | 入口清单散落在 4 处（`Learner.vue` / `MeView.vue` / `LegacyToolsView.vue` / `store.ts`） | 纯 JS 注册表 `modules.mjs`（node:test 可直接导入）+ TS 类型门面，4 处从注册表派生 | `web/src/modules.mjs::MODULES` |
| Android 装配 | `onCreate` 与 `rebuildForAccount` 各自 new 11 个仓库 | 抽 `attachDatabase()` + `startSeeding()`，两处各调用一次 | `WordFlowApp` 私有装配方法 |

```mermaid
flowchart LR
  subgraph Web["Web (Vue3 + TS)"]
    WV[WordStudyView<br/>背词评分] -->|POST /api/v1/vocab/review| API
    MV[MeView 签到按钮] -->|POST /api/v1/checkins/today| API
    SV[ScenesView 场景练习] -->|POST /api/v1/scene-practice| API
    P16[P16.vue 句库/笔记] -->|PUT/DELETE /sentences /notes| API
    P14V[P14.vue] -->|GET /api/v1/p14/stats/overview| API
    REG[(modules.mjs 注册表)] --> Learner[Learner.vue NAV]
    REG --> MeV[MeView.vue TOOLS]
    REG --> LTV[LegacyToolsView.vue META/TOOL_SWITCH]
    REG --> ST[store.ts VIEWS/TOOLS]
    POL[(refresh-policy.mjs)] --> ST
    WV -.成功回调.-> ST
    P16 -.emit changed.-> LTV
  end

  subgraph Android["Android (Java + Room v15)"]
    App[WordFlowApp.attachDatabase/startSeeding] --> Repos[11 个 Repository]
    Repos -->|POST /api/v1/sync/push 或 /reviews/submit| API
  end

  subgraph Backend["wordflow-backend (FastAPI)"]
    API --> MAIN[(主库 MySQL/PG/SQLite)]
    API --> BR[p14/bridge.py<br/>失败隔离的写入桥]
    MAIN --> BR
    BR --> ING[p14/store.ingest_events<br/>event_id 主键幂等]
    ING --> EV[(p14_data/events.sqlite)]
    EV --> STATS[stats_overview / challenges / reports]
  end
```

关键设计取舍：

1. **桥接只写"事件"，不改 P14 口径、不改 P14 API**：`/api/v1/p14/events`、`/stats/overview`、`/definitions` 全部保持不变；旧客户端显式上报与自动桥接共用同一个 `events.event_id` 主键做去重。
2. **桥接在业务事务 `commit()` 之后执行**：下游失败不可能回滚主库；桥接函数**永不抛异常**（内部 try/except + 计数字段），主接口响应体与状态码与改造前逐字段一致。
3. **不做"是否新增"的前置判断，统一靠 `event_id` 幂等**：故障恢复后重放同一请求即可补齐缺失事件（P0-3），同时绝不重复计（P0-2）。详见 §2.1.4。
4. **Web 注册表用 `.mjs` 而不是 `.ts`**：`npm test` 是 `node --test tests/*.test.mjs`，仓库既有 `src/admin-gate.mjs` 就是"纯逻辑 `.mjs` + `.vue`/`.ts` 消费"的既有惯例；`.ts` 无法被 `node --test` 直接导入（Node 22.23 不保证类型剥离）。类型安全由 `modules.ts` 门面提供。

---

## 2. 逐项设计

### 2.1 后端：P14 写入桥接

#### 2.1.1 新文件与函数签名

新文件 `wordflow-backend/app/services/p14/bridge.py`（只依赖 `p14.store` / `zoneinfo` / `logging`，**不反向依赖** vocab、sync、api 层，避免循环导入）：

```python
"""P14 write-side bridge: turns committed business records into P14 events.

Contract: every public function is safe to call after the business transaction has
been committed. They never raise — failures are logged (with user/source fields) and
reported as False/int so the caller's response is byte-identical to before.
"""
from __future__ import annotations

BRIDGE_LOG_PREFIX = "p14.bridge"
DEFAULT_TZ = "Asia/Shanghai"
MAX_BATCH = 500                      # 与 p14.store.MAX_BATCH 对齐

def _bridge_user(user_id: str) -> dict            # {"id": uid}，满足 p14.store._actor/_role
def _safe_tz(tz: str | None) -> str              # 非法/空 → DEFAULT_TZ，不抛
def _day_anchor_ms(day: str, tz: str) -> int     # 当日本地 12:00 的 epoch ms
def _emit(user_id: str, events: list[dict], *, source_type: str, source_id: str) -> bool
    # 唯一写入出口：chunk(500) → p14.store.ingest_events(_bridge_user(uid), {"events": chunk})
    # 捕获所有 Exception → logger.warning(带固定字段) → return False；invalid 计数也告警

def record_vocab_review(user_id: str, *, log_id: str, word: str, pack_id: str, rating: int,
                        duration_ms: int, reviewed_at_ms: int, tz: str | None = None,
                        source_type: str = "vocab_review") -> bool

def record_vocab_reviews(user_id: str, items: list[dict], *, tz: str | None = None,
                         source_type: str = "sync_review") -> bool
    # items: [{"log_id","word","pack_id","rating","duration_ms","reviewed_at_ms"}]

def record_checkin(user_id: str, *, day: str, tz: str | None = None,
                   occurred_at_ms: int | None = None, source_type: str = "checkin") -> bool

def record_checkins(user_id: str, days: list[str], *, tz: str | None = None) -> bool

def record_scene_practice(user_id: str, *, practice_id: str, scene_key: str, target: str,
                          phrase: str, first_independent: bool, second_independent: bool,
                          completed_at_ms: int, tz: str | None = None) -> bool
```

`ingest_events` 复用而非绕过：它已经实现了 `_norm_event`（`tz`/`occurred_at`/`local_date`/`clock_skew` 规则）、`_insert_event`（主键幂等）、`data_version` 失效，桥接**不重复实现**这些语义，只负责"业务字段 → 事件字段"的映射。

#### 2.1.2 事件映射表（含 rating / 两阶段 / 批量 / 签到）

| # | 业务写入点 | P14 `type` | `event_id`（幂等键） | `occurred_at` | `tz` | 关键字段 |
|---|---|---|---|---|---|---|
| 1 | `vocab.store.submit_review`（`POST /vocab/review`，Web 背词 / P16 评分） | `vocab_review` | `vocab-review:<log_id>` | `log.reviewed_at`（ms） | `body.tz`（可选，非法则 `Asia/Shanghai`） | `word=log.word_text` 小写、`book_id=pack_id`、`duration_sec=round(duration_ms/1000)`、`outcome= rating>=3 ? "correct" : "wrong"`、`payload={rating,pack_id,log_id,duration_ms}` |
| 2 | `sync_service.apply_batch` 中被接受的 `review_logs`（`POST /reviews/submit`、`POST /sync/push`，Android 同步） | `vocab_review` | **同 #1**：`vocab-review:<log_id>` | `log.reviewed_at` | `Asia/Shanghai`（默认） | `word/pack_id` 取自 `UserWordProgressModel(log.progress_id)`（查不到则空）、`duration_sec=review_duration_ms/1000`、`outcome` 同 #1、`payload.bridge_source="sync_review"` |
| 3 | 签到：`apply_batch` 的 `checkins`（含 `/checkins/today` 内部调用）+ `web_checkins.check_in` 直接调用 | `checkin` | `checkin:<user_id>:<YYYY-MM-DD>` | `/checkins/today`：`now`；`apply_batch`：`_day_anchor_ms(day, tz)` | `/checkins/today`：请求 `tz`（默认 `UTC`）；`apply_batch`：`Asia/Shanghai` | `payload={checkin_date: day}`；两处 `event_id` 相同 → 同一签到日全库最多 1 条 |
| 4 | `scene_practice.save_practice` 新建/幂等重放（`POST /scene-practice`） | `scene_answer` ×2 | `scene-practice:<practice_id>:1` / `:2` | `completed_at`（ms，两阶段同值） | `Asia/Shanghai`（`PracticeInput` 是 `extra="forbid"`，不新增字段） | `phase=1/2`、`independent=first_independent/second_independent`、`outcome= independent ? "correct":"wrong"`、`scenario=scene_key`、`word=""`、`duration_sec=0`、`payload={practice_id,target,phrase,phase}` |

映射要点（都是有意的选择）：

- **`vocab_review` 的 `outcome`**：`rating 3/4 → correct`，`1/2 → wrong`（与 `fsrs.RATINGS` 语义一致），同时把原始 `rating` 放进 `payload`。`vocab_review` 不属于 `p14.store.ANSWER_EVENT_TYPES`，因此**不会**污染 `valid_answers` / `first_independent_accuracy` / `weak_words` / 热力图；它只影响 `vocab_review_events`、`review_words_distinct`、`effective_study_minutes`、每日挑战 `rev-daily` 与 `reviews_20` 成就 —— 正是 PRD 想要的"背词能被分析模块看到"。`independent` 不置位（保持 0）。
- **场景两阶段**：PRD 要求沿用 `scene_phase_accuracy`（`phase=1/2 且 independent=1 且 hinted=0 且 correct`）。所以 `independent` 直接取 `first_independent`/`second_independent`，未独立答对的一阶段写 `outcome="wrong"`、`independent=0`。`word` 留空：`scene_answer` 属于 `ANSWER_EVENT_TYPES`，若把整句 `phrase` 写进 `word`，错答会在 P14 的 `weak_words` 里冒出一堆"句子词条"，污染薄弱词列表。`phrase`/`target` 只进 `payload`。
- **签到**：不做"是否新增"判断，`event_id` 含日期 → 一个签到日恰好 1 条。`apply_batch` 用当日 `12:00` 锚点是为了让 `local_date` 恒等于 `checkin_date`（同步可能滞后数天，不能用"同步时刻"定日期）；若当日 12:00 尚未到，`p14.store._norm_event` 的时钟偏移保护会把它 clamp 到 `received_at`，`local_date` 仍等于当日，不会产生未来日期。
- **`source`**：事件 `source` 列写 `bridge:<source_type>`（`bridge:vocab_review` / `bridge:sync_review` / `bridge:checkin` / `bridge:scene_practice`），与旧客户端上报（`source="client"` 或客户端自带值）可区分，便于排查与后续回填。

#### 2.1.3 调用点、事务/提交顺序

```mermaid
sequenceDiagram
    autonumber
    participant C as Web/Android 客户端
    participant API as FastAPI 路由
    participant SVC as 业务 store/service
    participant DB as 主库 (SQLAlchemy)
    participant BR as p14.bridge
    participant P14 as p14.store
    participant SQ as p14_data/events.sqlite

    C->>API: POST /api/v1/vocab/review
    API->>SVC: submit_review(db, user, body)
    SVC->>DB: upsert UserWordProgress + ReviewLog + SyncChange
    SVC->>DB: db.commit()
    DB-->>SVC: ok (log.id = weblog-...)
    Note over SVC,BR: 事务已提交；桥接失败不可能回滚主库
    SVC->>BR: record_vocab_review(user.id, log_id=..., tz=body.get("tz"))
    BR->>P14: ingest_events({"id": uid}, {"events": [ev]})
    P14->>SQ: INSERT events(event_id PK)
    alt 新事件
        SQ-->>P14: inserted
        P14-->>BR: counts{inserted:1}
    else 已存在（重放/重复）
        SQ-->>P14: PRIMARY KEY 冲突 → duplicate
        P14-->>BR: counts{duplicate:1}
    else 存储不可写 / 任意异常
        SQ-->>P14: sqlite3.Error
        P14-->>BR: raise
        BR->>BR: logger.warning("p14.bridge write_failed user_id=.. source_type=.. source_id=..")
        BR-->>SVC: False（不抛）
    end
    SVC-->>API: {progress, review}（与改造前完全一致）
    API-->>C: 200 {"code":0,"message":"ok","data":{...}}
    C->>C: store.refreshAfterStudy("review") → loadStats/loadSync/loadPacks
```

四个落点（都在**业务 commit 之后**、`return` 之前）：

| 文件 | 改动 |
|---|---|
| `app/services/vocab/store.py` | `submit_review`：`db.commit()` 之后、`return` 之前调 `bridge.record_vocab_review(...)`；`tz` 取 `body.get("tz")`（`body` 是 `dict[str,Any]`，新增可选字段不影响契约）；返回字典逐字段不变 |
| `app/services/sync_service.py` | `apply_batch`：`review_logs` 循环里把**被接受（未进 conflicts、`voided_at == 0`）**的记录收进 `bridge_reviews`；`checkins` 循环里收集 `synced_checkins`；`db.commit()` 之后调 `bridge.record_vocab_reviews(...)` + `bridge.record_checkins(...)`；返回值逐字段不变（`cursor`/`synced_*`/`conflicts` 不变） |
| `app/api/v1/web_checkins.py` | `check_in`：`if` 块（仅在当日无记录时调 `apply_batch`）**之后**补一次 `bridge.record_checkin(user.id, day=key, tz=tz)` → 首次签到由两处发出同一 `event_id`，重复签到只产生 duplicate，**首签失败后重放可补齐** |
| `app/api/v1/scene_practice.py` | `save_practice`：一致性校验通过（即非 409 分支）后，在 `return` 之前调 `bridge.record_scene_practice(...)`；`data` 序列化结果不变；`IntegrityError` 竞态分支如果最终拿到已存在行且一致，同样走一次桥接（幂等） |

为什么 #2 也对"已存在的 review_log"发事件：Android 同步里存在"上次同步成功但桥接失败"的日志，如果只对本次新插入的记录发事件，重放（`existing is not None`）就永远不会补齐（P0-3 的后半句会不成立）。由于 `event_id = vocab-review:<log_id>` 由主库记录 id 决定，重放只是多一次 `duplicate`，计数不变 —— 代价是每批最多 500 次 PK 冲突检查（单条 SQLite 索引查询，量级与 `apply_batch` 自身的逐条 `db.get` 相同）。

#### 2.1.4 幂等与去重规则（PRD 待确认问题 1、2 的结论）

- **Q1（去重字段/是否新增表）**：复用现有 `events.event_id TEXT PRIMARY KEY`，**不新增去重表、不改 schema**。`(user_id, source_type, source_id)` 的语义由命名规则一一映射到 `event_id`，同时写进 `payload`（`log_id`/`practice_id`/`checkin_date`）与 `source` 列，便于审计。因为 `/api/v1/p14/events` 与桥接写的是同一张表同一主键，**同一 `event_id` 在两种路径间互相去重**（测试用例 7 覆盖）。`user_id` 隔离由 `p14.store` 的 `user_id=?` 过滤和 `_actor` 提供，`event_id` 里也含 `user_id` 或用户私有记录 id，跨账号不可能撞键。
- **Q2（`/sync` 批量是否逐条产生事件）**：**对被本次 batch 接受的每条 `review_log` 产生事件，不区分新/旧**（见 §2.1.3 理由）。`progress_items` 不发事件（进度是聚合状态不是学习动作，`apply_batch` 重传会带全量旧 progress，发事件会重复计）。
- **幂等键一览**：`vocab-review:<log_id>`（1、2 共用）/ `checkin:<user_id>:<date>` / `scene-practice:<practice_id>:1|2`。长度均 < 80，远低于 `p14.store` 的 160 上限。

#### 2.1.5 tz 规则

- `_safe_tz()`：`zoneinfo.ZoneInfo` 校验失败时回退 `Asia/Shanghai`，**不抛**（`p14.store._check_tz` 会抛 `42270`，不能让"用户传了个坏 tz"把背词接口变成失败）。
- `vocab_review`：优先用请求体 `tz`，否则 `Asia/Shanghai`（Brief 约定）；`sync` 批量与 `scene-practice` 无可用 tz 字段（`PracticeInput` 禁止额外字段），一律 `Asia/Shanghai`。
- `checkin`：`/checkins/today` 用请求的 `tz`（接口自身用它算 `day`，保证 `local_date == checkin_date`）；`apply_batch` 用 `Asia/Shanghai` + 当日 12:00 锚点。
- `occurred_at` 均为毫秒 epoch（`p14.store._parse_dt_ms` 支持 int ms），不需要传 ISO 字符串。

#### 2.1.6 异常捕获与日志（P0-3 / P1-1）

```python
logger = logging.getLogger("wordflow.p14.bridge")   # 固定 logger 名，caplog 可按名过滤
# 失败：
logger.warning(
    "%s write_failed user_id=%s source_type=%s source_id=%s error_type=%s error=%s",
    BRIDGE_LOG_PREFIX, user_id, source_type, source_id, type(exc).__name__, exc,
    extra={"p14_user_id": user_id, "p14_source_type": source_type, "p14_source_id": source_id},
)
# 部分事件被 ingest_events 判为 invalid（list 模式不会抛）：
logger.warning("%s event_invalid user_id=%s source_type=%s source_id=%s detail=%s", ...)
# 成功：
logger.debug("%s write_ok user_id=%s source_type=%s source_id=%s inserted=%s duplicate=%s", ...)
```

- 固定前缀常量 `BRIDGE_LOG_PREFIX = "p14.bridge"` + 固定字段（`user_id`/`source_type`/`source_id`/`error_type`），既可 grep 也可在 `caplog.records` 上断言 `record.p14_user_id`。
- **不打印敏感信息**：只记内部 `user_id`（UUID）、业务记录 id、错误类型/消息；不记 `Authorization`、邮箱、密码、例句/笔记正文、`word` 内容。
- `_emit` 内部把 `ingest_events` 的整段调用包在 `try/except Exception`（含 `AppBusinessError`、`sqlite3.Error`、`OSError`），因此上层**不需要**再包 try/except；为防御性编码，四个调用点仍可直接调用而不改变返回值。
- 单条坏事件不拖累整批：`ingest_events` 的 list 模式已经把 `_norm_event` 的 `AppBusinessError` 收进 `results[].status="invalid"`；超过 500 条时 `_emit` 分片。

#### 2.1.7 其它两个 PRD 待确认问题

- **Q3（签到 1:1 与撤销联动）**：允许 1:1 —— 一个"签到日"（`CheckinRecordModel` 主键 `(user_id, checkin_date)`）对应恰好 1 条 `checkin` 事件，`event_id` 含日期天然保证。现状**没有**签到撤销/修正接口（`web_checkins.py` 只有 `GET ""`、`POST /today`；`sync_service` 的 checkins 是 `on_conflict_do_nothing`，无删除路径），因此本轮不做"撤销联动"。若后续新增撤销能力，直接复用 P14 既有 `undo` 事件约定（`type="undo"` + `target_event_id`，`POST /p14/events/{id}/revoke` 语义已支持），桥接只需加一个 `record_revoke()`；本文档不在本轮实现。
- **Q4（P16 变更接口与事件总线）**：P16 相关写接口共 5 个 —— `POST /vocab/review`（评分）、`PUT /sentences`、`DELETE /sentences/{id}`、`PUT /notes`、`DELETE /notes/{id}`。Web 端**没有**事件总线，`P16.vue` 是独立组件（只拿 `tz`/`initialSub` 两个 prop，不注入 store）。方案：不改接口、不加全局总线，只在 `P16.vue` 增加一个组件事件 `changed({reason: 'review'|'content'})`，由宿主 `LegacyToolsView.vue` 接收后调用 `store.refreshAfterStudy(...)`（§2.2.4）。

#### 2.1.8 后端类图

```mermaid
classDiagram
    class P14Bridge {
        <<module app/services/p14/bridge.py>>
        +BRIDGE_LOG_PREFIX = "p14.bridge"
        +DEFAULT_TZ = "Asia/Shanghai"
        +record_vocab_review(user_id, log_id, word, pack_id, rating, duration_ms, reviewed_at_ms, tz, source_type) bool
        +record_vocab_reviews(user_id, items, tz, source_type) bool
        +record_checkin(user_id, day, tz, occurred_at_ms, source_type) bool
        +record_checkins(user_id, days, tz) bool
        +record_scene_practice(user_id, practice_id, scene_key, target, phrase, first_independent, second_independent, completed_at_ms, tz) bool
        -_emit(user_id, events, source_type, source_id) bool
        -_safe_tz(tz) str
        -_day_anchor_ms(day, tz) int
        -_bridge_user(user_id) dict
    }
    class P14Store {
        <<module app/services/p14/store.py 未改>>
        +ingest_events(user, body, received_ms) dict
        +stats_overview(user, params) dict
        +data_version(uid) str
        -_norm_event(ev, received_ms) dict
        -_insert_event(conn, user_id, ev, received_ms) dict
        -_agg(rows) dict
    }
    class VocabStore {
        <<module app/services/vocab/store.py>>
        +submit_review(db, user, body) dict
        -_append_change(db, user_id, entity_type, entity_id, payload, operation) None
    }
    class SyncService {
        <<module app/services/sync_service.py>>
        +apply_batch(db, user_id, device_id, batch) dict
        +guard_conflicts(result) None
    }
    class WebCheckinsApi {
        <<module app/api/v1/web_checkins.py>>
        +check_in(tz, user, device, db) dict
    }
    class ScenePracticeApi {
        <<module app/api/v1/scene_practice.py>>
        +save_practice(req, user, device_id, db) dict
    }
    P14Bridge ..> P14Store : ingest_events (merge by event_id)
    VocabStore ..> P14Bridge : record_vocab_review (after commit)
    SyncService ..> P14Bridge : record_vocab_reviews / record_checkins (after commit)
    WebCheckinsApi ..> P14Bridge : record_checkin
    WebCheckinsApi ..> SyncService : apply_batch (first checkin of day)
    ScenePracticeApi ..> P14Bridge : record_scene_practice
```

### 2.2 Web：模块注册表与状态联动

#### 2.2.1 `web/src/modules.mjs`（纯 JS，单一事实来源）

```js
/** One entry per learner-facing surface. `nav` / `tool` / `legacy` blocks are optional:
 *  an entry only appears where it declares a block, so adding/hiding a module is one edit. */
export const MODULES = [
  // ---- 主导航（Learner.vue rail + bottom nav）----
  {key:'home',    enabled:true, icon:'home',     nav:{order:10, label:'首页'}},
  {key:'scenes',  enabled:true, icon:'scenes',   nav:{order:20, label:'场景'}},
  {key:'vocab',   enabled:true, icon:'vocab',    nav:{order:30, label:'背词'}},
  {key:'speaking',enabled:true, icon:'speaking', nav:{order:40, label:'口语'}},
  {key:'me',      enabled:true, icon:'me',       nav:{order:50, label:'我的'}},

  // ---- 工具入口（MeView TOOLS）+ 遗留工具台（LegacyToolsView META / TOOL_SWITCH）----
  {key:'p16-personal', enabled:true, icon:'book',
   tool:{order:10, testid:'tool-personal', title:'句库与笔记',
         desc:'云端收藏的例句与学习笔记（复用 P16 个人内容）'},
   legacy:{order:50, switchOrder:50, switchLabel:'句库笔记',
           title:'句库与笔记', eyebrow:'P16 · PERSONAL CLOUD',
           subtitle:'云端收藏的例句与学习笔记，可直接新增、编辑与删除（复用 P16 个人内容）。'}},
  {key:'records', enabled:true, icon:'list',
   tool:{order:20, testid:'tool-records', title:'学习记录', desc:'场景练习历史与多端同步的单词进度'},
   legacy:{order:60, switchOrder:60, switchLabel:'学习记录',
           title:'学习记录', eyebrow:'RECORDS & SYNC', subtitle:'场景练习历史与多端同步的单词进度。'}},
  {key:'p11', enabled:true, icon:'sparkle',
   tool:{order:30, testid:'tool-p11', title:'智能计划 P11',
         desc:'今日计划、薄弱项训练、AI 学习教练与学习统计'},
   legacy:{order:10, switchOrder:10, switchLabel:'智能计划',
           title:'智能计划 P11', eyebrow:'P11 · SMART PLAN',
           subtitle:'今日计划、薄弱项专项训练、AI 学习教练与学习统计，按真实记忆状态安排每天学什么。'}},
  {key:'p12', ... tool:{order:40, testid:'tool-p12', ...}, legacy:{order:20, switchOrder:20, switchLabel:'语境媒体', ...}},
  {key:'p13', ... tool:{order:50, testid:'tool-p13', ...}, legacy:{order:30, switchOrder:30, switchLabel:'考试读写', ...}},
  {key:'p14', ... tool:{order:60, testid:'tool-p14', ...}, legacy:{order:40, switchOrder:40, switchLabel:'学习分析', ...}},
];

export const DEFAULT_LEGACY_TOOL = 'p11';

export function navItems(mods = MODULES)      // [{view, label, icon, testid:'nav-'+view, bottomTestid:'bottom-nav-'+view}]
export function toolEntries(mods = MODULES)   // [{id, icon, title, desc, testid}]  ← MeView
export function legacyMeta(mods = MODULES)    // Record<id,{title,eyebrow,subtitle,icon}> ← LegacyToolsView
export function toolSwitchItems(mods = MODULES)// [{id, label, icon}]  ← LegacyToolsView
export function legacyToolKeys(mods = MODULES)// string[]（toolSwitch 顺序）← store.ts TOOLS
export function moduleByKey(key, mods = MODULES)
```

- 所有导出函数都接受 `mods` 覆盖参数（默认 `MODULES`），`enabled === false` 的条目在所有 surface 上被过滤 —— 这样"隐藏/新增一项"可以在 `node:test` 里用内存数组断言，而不用改四处文件。
- **顺序、文案、testid 与改造前逐字一致**：`tool.order` 复刻 `MeView` 的 `p16-personal, records, p11, p12, p13, p14`；`legacy.switchOrder` 复刻 `TOOL_SWITCH` 的 `p11, p12, p13, p14, p16-personal, records`；`legacy.title` 复刻 E2E 断言的 h1（智能计划 P11 / 语境媒体 P12 / 考试读写 P13 / 学习分析 P14 / 句库与笔记 / 学习记录）。
- `nav` 的 key 与 `MainView` 的 `home|scenes|vocab|speaking|me` 完全同名，便于补齐 `'legacy'` 后直接构成 `VIEWS`。

`web/src/modules.ts` 只是类型门面（TS 侧唯一入口，`.vue`/`.ts` 都从这里 import）：

```ts
import {MODULES as RAW, navItems as _nav, toolEntries as _tools, legacyMeta as _meta,
        toolSwitchItems as _sw, legacyToolKeys as _keys, DEFAULT_LEGACY_TOOL as _fallback} from './modules.mjs';
import type {LegacyTool} from './store';
export interface ModuleEntry { key: string; enabled?: boolean; icon?: string;
  nav?: {order: number; label: string};
  tool?: {order: number; testid: string; title: string; desc: string};
  legacy?: {order: number; switchOrder: number; switchLabel: string; title: string; eyebrow: string; subtitle: string}; }
export interface NavItem {view: string; label: string; icon: string; testid: string; bottomTestid: string}
export interface ToolEntry {id: LegacyTool; icon: string; title: string; desc: string; testid: string}
export interface LegacyMeta {title: string; eyebrow: string; subtitle: string; icon: string}
export const MODULES = RAW as ModuleEntry[];
export const DEFAULT_LEGACY_TOOL = _fallback as LegacyTool;
export const navItems = _nav as () => NavItem[];
export const toolEntries = _tools as () => ToolEntry[];
export const legacyMeta = _meta as () => Record<LegacyTool, LegacyMeta>;
export const toolSwitchItems = _sw as () => {id: LegacyTool; label: string; icon: string}[];
export const legacyToolKeys = _keys as () => LegacyTool[];
```

> `LegacyTool` 联合类型仍写在 `store.ts`（TS 无法从 JS 数组推导字面量联合）；`modules.test.mjs` 用硬编码期望清单断言 `legacyToolKeys()` 与之一致，防止"注册表加了、类型没加"。

#### 2.2.2 四处消费点改法

| 文件 | 改造前 | 改造后 | 必须保持 |
|---|---|---|---|
| `web/src/Learner.vue` | 文件内 `const NAV: NavItem[]` 手写 5 项 | `const NAV = navItems()`（来自 `modules.ts`）；模板 `v-for="item in NAV"`、`:data-testid="item.testid"`、`:data-testid="item.bottomTestid"` | 渲染顺序、`nav-*` / `bottom-nav-*` testid、label、图标 |
| `web/src/views/MeView.vue` | 文件内 `TOOLS: ToolEntry[]` 手写 6 项 | `const TOOLS = toolEntries()`；模板不变（`:data-testid="tool.testid"`、`@click="store.openLegacy(tool.id)"`） | 6 个 `tool-*` testid、顺序、标题/描述文案、"学习工具、个人内容与学习记录入口；全部已统一到新版视觉系统。" |
| `web/src/views/LegacyToolsView.vue` | 文件内 `META` 对象 + `TOOL_SWITCH` 数组 | `const META = legacyMeta(); const TOOL_SWITCH = toolSwitchItems();`；模板 `data-testid="'legacy-tool-' + tool.id"` 不变；`P16` 挂载改为 `@changed="onP16Changed"` | h1/eyebrow/subtitle 文案、`legacy-tool-*` / `legacy-tool-switch` / `legacy-back` testid；`watchEffect` 里 `META[store.legacyTool].title` 仍可用 |
| `web/src/store.ts` | `const VIEWS: MainView[] = [...]`、`const TOOLS: LegacyTool[] = [...]` 手写 | `const VIEWS: MainView[] = [...navItems().map(i => i.view as MainView), 'legacy'];`；`const TOOLS: LegacyTool[] = legacyToolKeys();`；`initialTool()` 兜底用 `DEFAULT_LEGACY_TOOL`；新增 `refreshAfterStudy(kind)`（见 §2.2.3） | sessionStorage 的 `wf.learn.view` / `wf.learn.tool` 校验与默认值（默认 `p11`）不变 |

#### 2.2.3 `web/src/refresh-policy.mjs` 与 store 的 `refreshAfterStudy`

新增纯逻辑模块（可 `node --test` 直接导入，不依赖 Vue）：

```js
/** Which loaders must re-run after a successful mutation. Order is the call order. */
export const REFRESH_PLAN = {
  'review':      ['loadStats', 'loadSync', 'loadPacks'],   // 背词评分（P0-6）
  'checkin':     ['loadStats', 'loadSync'],                // 签到（P0-6）
  'p16-review':  ['loadStats', 'loadSync', 'loadPacks'],   // P16 内评分
  'p16-content': ['loadSync'],                             // P16 例句/笔记增删改 → 变更流游标
};

/** Runs every loader for `kind`; never throws. Returns {kind, called, failed, skipped}. */
export async function runRefreshPlan(target, kind) { /* Promise.allSettled + 记录 called/failed */ }

/** Gate for mutations: only a successful (ok === true) action refreshes downstream state. */
export async function refreshAfterAction(ok, target, kind) {
  if (!ok) return {kind, called: [], failed: [], skipped: true};
  return runRefreshPlan(target, kind);
}
```

`store.ts` 增量（对 `LearnerStore` 接口新增一个方法）：

```ts
export type RefreshKind = 'review' | 'checkin' | 'p16-review' | 'p16-content';
// interface LearnerStore 增加：
//   refreshAfterStudy(kind: RefreshKind): Promise<{kind: RefreshKind; called: string[]; failed: string[]; skipped?: boolean}>;
// reactive 里实现：
async refreshAfterStudy(kind: RefreshKind) {
  return runRefreshPlan(store, kind);                 // 永远 resolve，内部 allSettled
},
```

调用点（**只在成功分支调用**）：

| 位置 | 改动 |
|---|---|
| `WordStudyView.vue::submitReview` | 删除 `void store.loadPacks(); void store.loadStats();` → `void store.refreshAfterStudy('review');`（多了 `loadSync`，满足"评分成功后刷新同步进度与统计"） |
| `store.checkIn()` | 成功（`store.checkin = await api(...)` 之后、toast 之前/之后）追加 `void store.refreshAfterStudy('checkin');`；`catch` 分支不变（只写 `checkinError`） |
| `LegacyToolsView.vue` | 新增 `function onP16Changed(payload: {reason: 'review' | 'content'}): void { void store.refreshAfterStudy(payload.reason === 'review' ? 'p16-review' : 'p16-content'); }`；`<P16 :tz="store.tz" initial-sub="personal" @changed="onP16Changed" />` |
| `P16.vue` | `const emit = defineEmits<{(event:'changed', payload:{reason:'review'|'content'}): void}>();`；`rate()` 在 `void loadPacks()` 之后 `emit('changed', {reason:'review'})`；`saveSentence/saveNote/removeSentence/removeNote` 成功后 `emit('changed', {reason:'content'})`；组件自身原有 `loadPacks()/loadPersonal()` 保留 |

失败不误刷新（P0-6 后半句）的三重保证：

1. 各 mutation 都在 `try/catch` 内，`catch` 只写 `*Error`/`*Notice`，**不调用** `refreshAfterStudy` —— 若用 `refreshAfterAction(ok, ...)` 包装，`ok=false` 时返回 `skipped:true` 且零调用（单测覆盖）。
2. `runRefreshPlan` 用 `Promise.allSettled`，单个 loader 失败不会中断其它 loader，也不会把 rejection 冒泡到调用方（不会变成 unhandled rejection）。
3. 每个 loader（`loadStats`/`loadSync`/`loadPacks`）自身就是"失败保留旧值、只写 `*Error`"的写法（`loadStats` 只在整个 try 成功后才赋值），因此刷新失败不会清空已有统计/进度。

#### 2.2.4 Web 类图

```mermaid
classDiagram
    class ModulesRegistry {
        <<module web/src/modules.mjs>>
        +MODULES: ModuleEntry[]
        +DEFAULT_LEGACY_TOOL = "p11"
        +navItems(mods) NavItem[]
        +toolEntries(mods) ToolEntry[]
        +legacyMeta(mods) Record~id,LegacyMeta~
        +toolSwitchItems(mods) SwitchItem[]
        +legacyToolKeys(mods) string[]
        +moduleByKey(key, mods) ModuleEntry
    }
    class ModulesFacade {
        <<module web/src/modules.ts>>
        +navItems() NavItem[]
        +toolEntries() ToolEntry[]
        +legacyMeta() Record~LegacyTool,LegacyMeta~
        +toolSwitchItems() SwitchItem[]
        +legacyToolKeys() LegacyTool[]
    }
    class RefreshPolicy {
        <<module web/src/refresh-policy.mjs>>
        +REFRESH_PLAN: Record~RefreshKind,string[]~
        +runRefreshPlan(target, kind) RefreshOutcome
        +refreshAfterAction(ok, target, kind) RefreshOutcome
    }
    class LearnerStore {
        <<module web/src/store.ts>>
        +view: MainView
        +legacyTool: LegacyTool
        +stats: Dashboard
        +sync: SyncStatus
        +progress: ProgressRow[]
        +packs: VocabPack[]
        +loadStats()
        +loadSync()
        +loadPacks()
        +checkIn()
        +refreshAfterStudy(kind) Promise~RefreshOutcome~
    }
    class LearnerVue { +NAV = navItems() }
    class MeViewVue { +TOOLS = toolEntries() }
    class LegacyToolsVue { +META +TOOL_SWITCH +onP16Changed(payload) }
    class WordStudyVue { +submitReview() }
    class P16Vue { +emit("changed", {reason}) }
    ModulesFacade ..> ModulesRegistry : re-export
    LearnerVue ..> ModulesFacade
    MeViewVue ..> ModulesFacade
    LegacyToolsVue ..> ModulesFacade
    LearnerStore ..> ModulesFacade : VIEWS / TOOLS
    LearnerStore ..> RefreshPolicy : refreshAfterStudy
    WordStudyVue ..> LearnerStore : refreshAfterStudy("review")
    LegacyToolsVue ..> LearnerStore : refreshAfterStudy("p16-*")
    P16Vue ..> LegacyToolsVue : changed event
```

### 2.3 Android：`WordFlowApp` 单一装配入口

`WordFlowApp.java` 的两个入口重复了同一段 11 个仓库的 `new`（且重复 `ensureSeeded` / `ensureVocabulary`）。抽两个私有方法，`onCreate` 与 `rebuildForAccount` 只负责"取库 + 顺序外的事项"：

```java
/** Sole repository assembly. Replaces `database` first so cross-account guards (seedDb != database) stay valid. */
private void attachDatabase(AppDatabase db) {
    database = db;
    var settingsDao = db.userSettingDao();
    appExecutors.diskIO().execute(() -> RetrofitClient.warm(settingsDao));
    settingsRepository = new SettingsRepository(db.userSettingDao(), appExecutors);
    vocabularyRepository = new VocabularyRepository(db, appExecutors);
    studyPlanRepository = new StudyPlanRepository(db, appExecutors);
    reviewRepository = new ReviewRepository(db, appExecutors, studyPlanRepository);
    aiRepository = new AIRepository(db, appExecutors, studyPlanRepository);
    examRepository = new ExamRepository(db, appExecutors);
    checkInRepository = new CheckInRepository(db, appExecutors);
    sceneImageRepository = new SceneImageRepository(this, db, appExecutors);
    sceneImageWarmup = new SceneImageWarmup(this, db, appExecutors, sceneImageRepository);
    publishedSceneRepository = new PublishedSceneRepository(this, db, appExecutors);
    publishedSceneRepository.warm();
}

/** Sole seeding entry: same three calls, same order, same diskIO/mainThread semantics. */
private void startSeeding() {
    vocabularyRepository.ensureSeeded();
    ensureVocabulary(database);
    examRepository.ensureSeeded();
}

@Override public void onCreate() {
    super.onCreate();
    RetrofitClient.AppContextHolder.install(this);
    appExecutors = new AppExecutors();
    attachDatabase(AppDatabase.getInstance(this));
    ThemeManager.install(this);
    /* ...ThemePreferences / loadLegacyTheme / registerActivityLifecycleCallbacks 原样保留... */
    startSeeding();
    try { com.myapp.myapplication.worker.CheckInReminder.reschedule(this); } catch (IllegalStateException ignored) { }
}

public void rebuildForAccount(String userId) {
    attachDatabase(AppDatabase.switchToAccount(this, userId, appExecutors.diskIO()));
    startSeeding();
}
```

迁移前后对照（行为等价清单）：

| 检查项 | 迁移前 | 迁移后 |
|---|---|---|
| 仓库 `new` 出现次数 | 2 处 × 11 个 = 22 次 | 1 处 × 11 次 |
| 构造顺序 | settings → vocabulary → studyPlan → review → ai → exam → checkIn → sceneImage → sceneImageWarmup → publishedScene → `publishedSceneRepository.warm()` | 完全相同（同一方法内逐行） |
| `database` 何时对其它线程可见 | `onCreate` 先赋值再建仓库；`rebuildForAccount` 同样是 `database = AppDatabase.switchToAccount(...)` 先赋值 | `attachDatabase` 第一行 `database = db`，之后建仓库全部用局部 `db`（等价；`ensureVocabulary` 仍以 `seedDb != database` 做跨账号截断保护） |
| `RetrofitClient.warm(settingsDao)` | diskIO 线程、在仓库装配时 | 不变（`attachDatabase` 内首段） |
| `ensureSeeded` 顺序与线程 | vocabulary（主线程）→ ensureVocabulary（diskIO 异步）→ exam（主线程） | `startSeeding()` 内完全相同；`ensureVocabulary` 的 `Log.e` + 主线程 Toast 兜底与跨账号判断原样保留 |
| `onCreate` 中 seeding 与 ThemeManager/回调的相对顺序 | Theme 安装、主题迁移、lifecycle 回调 **之后**才 seeding | `attachDatabase` → Theme… → `startSeeding()`，时间序不变 |
| `rebuildForAccount` 中 Theme 相关 | 不处理主题（由调用方重启 UI） | 不变（仍只 attach + seed） |
| 方法签名 | `public void rebuildForAccount(String userId)` / `getDatabase()` 等 getter | 全部不变；无新增 public API |

---

## 3. 文件清单（相对仓库根）

**新建**

| 路径 | 说明 |
|---|---|
| `wordflow-backend/app/services/p14/bridge.py` | P14 写入桥接（唯一写入出口 + 6 个公开函数 + 日志常量） |
| `wordflow-backend/tests/test_module_integration.py` | 跨模块联调测试（P0-1~P0-4 + 幂等/隔离/失败/重放/共享去重） |
| `web/src/modules.mjs` | 模块注册表（纯 JS，node:test 可导入） |
| `web/src/modules.ts` | 注册表类型门面 |
| `web/src/refresh-policy.mjs` | 刷新计划（`REFRESH_PLAN` / `runRefreshPlan` / `refreshAfterAction`） |
| `web/tests/modules.test.mjs` | 注册表一致性 / 顺序 / testid / 增删可见性单测 |
| `web/tests/refresh-policy.test.mjs` | 刷新计划单测（成功才刷新、allSettled 不抛、失败保留旧状态） |

**修改**

| 路径 | 说明 |
|---|---|
| `wordflow-backend/app/services/vocab/store.py` | `submit_review` 提交后桥接 `vocab_review`（可选 `body.tz`） |
| `wordflow-backend/app/services/sync_service.py` | `apply_batch` 提交后批量桥接 accepted `review_logs` 与 `checkins` |
| `wordflow-backend/app/api/v1/web_checkins.py` | `check_in` 桥接 `checkin`（与 apply_batch 同一 `event_id`） |
| `wordflow-backend/app/api/v1/scene_practice.py` | `save_practice` 桥接两阶段 `scene_answer` |
| `wordflow-backend/tests/conftest.py` | 隔离 `P14_DATA_DIR` 到临时目录（不污染工作区，不破坏 `test_p14` 的 monkeypatch） |
| `web/src/Learner.vue` | NAV 从 `navItems()` 派生 |
| `web/src/views/MeView.vue` | TOOLS 从 `toolEntries()` 派生 |
| `web/src/views/LegacyToolsView.vue` | META/TOOL_SWITCH 从注册表派生；接 P16 `changed` → `store.refreshAfterStudy` |
| `web/src/store.ts` | `VIEWS`/`TOOLS` 从注册表派生；新增 `refreshAfterStudy(kind)`；`checkIn` 成功后刷新 |
| `web/src/views/WordStudyView.vue` | `submitReview` 成功后改调 `store.refreshAfterStudy('review')` |
| `web/src/P16.vue` | 新增 `changed` emit（评分 / 例句 / 笔记） |
| `app/src/main/java/com/myapp/myapplication/WordFlowApp.java` | 抽 `attachDatabase()` + `startSeeding()`，两处入口复用 |
| `web/src/P14.vue` | **可选（P1-2）**：空态提示文案补一句"签到"（`data-testid="p14-empty"` 不变） |
| `docs/development/integration/02_DESIGN.md` | 本文档 |

**明确不改**：`p14/store.py`、`p14` 路由、`p14` schema、`p11/store.py`、`schemas/sync_schemas.py`、`PracticeInput`、Room schema、`web/src/types.ts`、任何既有测试文件。

---

## 4. 任务列表（按依赖排序，共 5 个）

### T01 — 后端：P14 桥接模块 + 四处写入路径接线
- **优先级**：P0（P0-1/P0-2/P0-3/P0-4、P1-1）
- **依赖**：无（可立即开始）
- **源文件**：`wordflow-backend/app/services/p14/bridge.py`（新建）、`app/services/vocab/store.py`、`app/services/sync_service.py`、`app/api/v1/web_checkins.py`、`app/api/v1/scene_practice.py`
- **要点**：按 §2.1.1 实现（函数签名、`_emit` 统一出口、500 分片、日志常量与 `extra` 字段）；四个调用点都在 `commit()` 之后、`return` 之前，返回值/状态码一字不改；`vocab_review` 的 `outcome`/`duration_sec`/`word`、`scene_answer` 两阶段、`checkin` 每日一事件、`sync` 批量 accepted 日志。
- **验收点**：① `bridge.py` 中不存在 `raise` 到调用方的路径（`ingest_events` 调用全部包在 `try/except Exception`）；② 四个调用点 diff 只新增语句、不改既有 return 结构；③ `pytest -q` 既有 253 passed / 13 skipped 不回归（新测试在 T02）；④ 桥接失败时主接口仍 200（T02 自动化验证）。

### T02 — 后端：测试隔离 + 跨模块联调测试套件
- **优先级**：P0（P0-1~P0-4、P0-8）
- **依赖**：T01
- **源文件**：`wordflow-backend/tests/conftest.py`（改）、`wordflow-backend/tests/test_module_integration.py`（新建）；并回归核对 `tests/test_p14.py`（**不改**）
- **要点**：
  - `conftest.py` 顶部（在 `app.core.config` 被导入之前）设 `os.environ["P14_DATA_DIR"] = <临时目录>/p14_data`，并在 `pytest_sessionfinish()` 里与现有 `_workspace.cleanup()` 一起清理。`test_p14.py::isolated_store` 的 `monkeypatch.setattr(settings, "p14_data_dir", tmp_path/...)` 优先于 env，互不冲突。
  - 新用例清单见 §5.1（每条一个函数、断言具体计数）。
- **验收点**：① 新增用例全过；② 既有 253 passed / 13 skipped 不变；③ 临时目录之外不产生 `events.sqlite`（用 `tmp_path` + 允许 `settings.p14_data_dir` 指向 tmp 的断言）；④ 不联网、不调 LLM（无 `LLM_API_KEY`，`p14_ai_mode=mock`）。

### T03 — Web：注册表模块 + 刷新策略模块 + 单测
- **优先级**：P0（P0-5 内核、P0-6 内核、P0-8）
- **依赖**：无（可与 T01/T02 并行）
- **源文件**：`web/src/modules.mjs`、`web/src/modules.ts`、`web/src/refresh-policy.mjs`、`web/tests/modules.test.mjs`、`web/tests/refresh-policy.test.mjs`
- **要点**：注册表数据与 6 个导出函数（§2.2.1）；`REFRESH_PLAN` 与 `runRefreshPlan`/`refreshAfterAction`（§2.2.3）。
- **验收点**：① `cd web && npm test` 既有 5 个 + 新增全过；② `modules.test.mjs` 断言 5 个 nav、6 个 tool（testid 与顺序、标题/描述与现文案逐字相同）、6 个 switch（顺序 `p11,p12,p13,p14,p16-personal,records`）、6 个 legacy meta（h1/eyebrow/subtitle 逐字相同）；③ 断言"隐藏一项"（`enabled:false`）与"新增一项"时四处派生结果同步变化且不改动任何 `.vue`；④ `refresh-policy.test.mjs` 断言 `review` → 依次调用 `loadStats/loadSync/loadPacks`、`checkin` → `loadStats/loadSync`、`ok=false` → 零调用（`skipped:true`）、某 loader reject 时其余仍被调用且函数不抛。

### T04 — Web：四处入口改为注册表派生 + 状态联动接入
- **优先级**：P0（P0-5、P0-6；含 P1-2 可选）
- **依赖**：T03
- **源文件**：`web/src/store.ts`、`web/src/Learner.vue`、`web/src/views/MeView.vue`、`web/src/views/LegacyToolsView.vue`、`web/src/views/WordStudyView.vue`、`web/src/P16.vue`、（可选）`web/src/P14.vue`
- **要点**：§2.2.2 表格 + §2.2.3 调用点。**必须保留**所有既有 testid 与 `wf.learn.view`/`wf.learn.tool` 存储键与默认值。
- **验收点**：① 四个文件里不再出现手写的入口数组/对象（`NAV`、`TOOLS`、`META`、`TOOL_SWITCH` 均来自注册表）；② 既有 `nav-*`/`bottom-nav-*`/`tool-*`/`legacy-tool-*`/`legacy-back`/`legacy-tool-switch` testid 与 h1/eyebrow/subtitle 文案不变（可对照 `tests/ui-redesign-p1.e2e.mjs`、`ui-redesign-p2.e2e.mjs` 的断言常量）；③ `npm run build`（`vue-tsc --noEmit && vite build`）通过，无 `any` 泄漏到 `.vue`；④ `npm test` 全过。

### T05 — Android：`WordFlowApp` 装配收敛 + 全量验证
- **优先级**：P0（P0-7）
- **依赖**：无（可与 T01–T04 并行）
- **源文件**：`app/src/main/java/com/myapp/myapplication/WordFlowApp.java`（唯一实现文件）；只读核对 `app/src/androidTest/java/com/myapp/myapplication/AccountSwitchTest.java`；回归 `app/src/test/java/**`（230 tests，不改）
- **说明**：本任务因是"单类纯重构"，实际改动文件只有 1 个，低于"每任务 ≥3 文件"的粒度建议 —— 这是刻意为之：仓库装配逻辑只能有一个实现文件，强行拆成多个仓库工厂反而增加间接层、违背 G2/简单性原则。
- **验收点**：① `grep -c "new VocabularyRepository"` 在 `WordFlowApp.java` 中为 1；② `attachDatabase` + `startSeeding` 各被 `onCreate` 与 `rebuildForAccount` 调用一次；③ `./gradlew :app:compileDebugJavaWithJavac --offline` 成功；④ `./gradlew :app:testDebugUnitTest --offline` 230 tests 全绿；⑤ 公开方法签名/getter 未变。

**并行关系**：`T01 ∥ T03 ∥ T05` 起点可并行；`T01 → T02`、`T03 → T04`。

```mermaid
graph LR
    T01[T01 后端桥接+接线] --> T02[T02 后端测试隔离+联调用例]
    T03[T03 Web 注册表+刷新策略+单测] --> T04[T04 Web 组件接入]
    T05[T05 Android 装配收敛]
    T01 -.无共享文件.-> T03
    T01 -.无共享文件.-> T05
    T03 -.无共享文件.-> T05
```

---

## 5. 测试与验证计划

### 5.1 后端：`tests/test_module_integration.py`（新增，全部 `tmp_path` 隔离）

公共夹具：复用 `tests/auth_helpers.register`（真实注册拿 JWT），`isolated_store` 风格 autouse fixture 把 `settings.p14_data_dir` 指到 `tmp_path`（与 `test_p14.py` 同写法，保证两次运行互不影响）。

| 用例 | 覆盖需求 | 断言要点 |
|---|---|---|
| `test_vocab_review_bridges_one_event_and_p14_stats` | P0-1 | 注册后 `POST /vocab/review`（rating=3, duration_ms=1800）→ 200；响应 `data` 的键集合与 `{"progress","review"}` 完全一致、`review.id` 以 `weblog-` 开头（契约快照）；`GET /p14/stats/overview?range=today&tz=Asia/Shanghai` → `data.empty is False`、`metrics.vocab_review_events.value == 1`、`metrics.review_words_distinct.value == 1`、`metrics.effective_study_minutes.seconds == 1`（1800ms→1s）；`GET /p14/events?type=vocab_review` 总数为 1 且 `event_id == "vocab-review:" + review_id` |
| `test_bridge_rating_and_duration_mapping` | P0-1 | rating=1 → 事件 `outcome=="wrong"` 且 `duration_sec` 裁剪到 0–14400；`by_type` 里 `vocab_review==1` 而 `metrics.valid_answers.value == 0`（评分不进正确率口径） |
| `test_bridge_is_idempotent_for_replayed_request` | P0-2 | ① 直接调用 `bridge.record_vocab_review(...)` 两次同一 `log_id` → 事件数 1（第二次 `_emit` 返回 True 且 `counts.duplicate==1`，可用 `list_events` 总数断言）；② `POST /checkins/today?tz=UTC` 调用 2 次 → `type=checkin` 事件数 == 1；③ `POST /scene-practice` 同一 body 2 次 → `type=scene_answer` 事件数 == 2（两阶段各 1），不是 4；④ `POST /api/v1/reviews/submit` 同一 `review_log` id 2 次 → `type=vocab_review` 事件数加 1（不是 2），且两次响应 `synced_log_ids` 都含该 id（原契约不变） |
| `test_bridge_failure_keeps_business_and_logs_fields` | P0-3、P1-1 | `monkeypatch.setattr(app.services.p14.store, "ingest_events", boom)`（`boom` 抛 `RuntimeError("sqlite read-only")`）；`with caplog.at_level(logging.WARNING, logger="wordflow.p14.bridge")`：`POST /vocab/review` → **200**，`data.review.id` 正常；主库生效（`GET /statistics/dashboard` 的 `vocab.total_reviews == 1`）；`caplog` 至少 1 条记录 `record.name == "wordflow.p14.bridge"`、`record.p14_user_id == uid`、`record.p14_source_type == "vocab_review"`、`record.p14_source_id == review_id`、消息含 `"p14.bridge"` 前缀且不含密码/token；`GET /p14/stats/overview` 仍 `empty is True`（0 事件） |
| `test_bridge_recovers_on_replay_after_failure` | P0-3（重放补齐） | 接上例，撤销 monkeypatch（`monkeypatch.undo()` 后重新绑定原函数）→ 用上例捕获的 `review_id` 调 `bridge.record_vocab_review(...)`（模拟重放）→ 事件 1 条；再调一次仍 1 条 |
| `test_bridge_account_isolation` | P0-4 | A、B 各 `POST /vocab/review` 1 次 → A 的 `overview` `vocab_review_events.value == 1`、`GET /p14/events` 只含 A 的 `event_id`（不含 B 的）；B 同理；A 用 B 的 `event_id` 调 `PATCH /p14/events/{id}` → 404（既有隔离语义） |
| `test_checkin_bridge_single_event_and_shared_dedupe` | P0-1/P0-2/P0-3（Q3） | `POST /checkins/today?tz=Asia/Shanghai` → `type=checkin` 事件 1 条、`event_id == f"checkin:{uid}:{today}"`、`local_date == today`；`POST /api/v1/p14/events` 手动上报同一 `event_id` → `counts.duplicate == 1`、总数仍 1（两种路径共用去重）；再 `POST /checkins/today` → 总数仍 1 |
| `test_scene_practice_two_phase_events_and_metrics` | P0-1 | `POST /scene-practice`（`first_independent=true, second_independent=false`）→ 2 条 `scene_answer`；`overview` 的 `scene_phase_accuracy.phase_1.attempts == 1`、`phase_1.independent_correct == 1`、`phase_2.attempts == 1`、`phase_2.independent_correct == 0`、`scene_performance[0].scenario == scene_key` |
| `test_sync_push_bridges_progress_reviews_and_checkins` | P0-1、Q2 | `POST /api/v1/sync/push` 带 1 条 progress + 1 条 review_log + 1 条 checkin → 事件总数为 2（`vocab_review` 1 + `checkin` 1），**progress 不产生事件**；同 payload 再推一次 → 事件总数不变；`vocab_review` 事件 `word`/`book_id` 来自 progress 的 `word_text`/`pack_id` |
| `test_sync_reviews_submit_alias_same_dedupe_key` | P0-2（Q2 变体） | 同一 `review_log` 先走 `POST /reviews/submit` 再走 `POST /sync/push` → `vocab-review:<log_id>` 只 1 条（跨入口同一幂等键） |
| `test_invalid_tz_falls_back_and_never_fails_review` | P0-3 | `POST /vocab/review` 带 `tz: "Not/AZone"` → 200；事件 `tz == "Asia/Shanghai"`（不出现 42270） |
| `test_p11_still_reads_main_db` | P0-1②（回归护栏） | 评分后 `GET /api/v1/p11/profile`、`GET /api/v1/p11/plans/generate` 均 200（P11 口径不因桥接受影响） |
| `test_p14_events_explicit_upload_still_works` | 兼容性 | 旧客户端 `POST /api/v1/p14/events`（`type="answer"`）仍 200、`counts.inserted == 1`（自动桥接未破坏既有入口） |

`conftest.py` 额外断言（可放 `test_module_integration.py` 内）：`settings.p14_data_dir` 以测试临时目录开头、`Path(settings.p14_data_dir) != Path("p14_data")`。

**手工/CI 命令（工程师在 T02 执行，本设计任务不执行）**

```bash
cd wordflow-backend && python -m pytest -q          # 期望 253+13 新增 passed / 13 skipped
```

### 5.2 Web：单测 + 构建

```bash
cd web && npm test          # 既有 5 条 + modules.test.mjs + refresh-policy.test.mjs
cd web && npm run build     # vue-tsc --noEmit && vite build
```

`modules.test.mjs` 断言：

1. `navItems()` → `[home, scenes, vocab, speaking, me]`，`testid`/`bottomTestid`/`label`/`icon` 与改造前一致。
2. `toolEntries()` → id 顺序 `p16-personal, records, p11, p12, p13, p14`；testid `tool-personal, tool-records, tool-p11, tool-p12, tool-p13, tool-p14`；title/desc 与 `MeView.vue` 现文案逐字相同（含"学习工具…"所在卡片外的 6 条）。
3. `toolSwitchItems()` → id 顺序 `p11, p12, p13, p14, p16-personal, records`；label 为 智能计划/语境媒体/考试读写/学习分析/句库笔记/学习记录。
4. `legacyMeta()` → 6 条 title 为 `智能计划 P11 / 语境媒体 P12 / 考试读写 P13 / 学习分析 P14 / 句库与笔记 / 学习记录`，`eyebrow`/`subtitle` 与现 `META` 逐字相同（与 `tests/ui-redesign-p2.e2e.mjs` 的 `TOOLS[].h1` 对齐）。
5. `legacyToolKeys()` 是 `LegacyTool` 联合的等集（防类型漂移）且首项 == `DEFAULT_LEGACY_TOOL`。
6. 增删测试：`navItems(MODULES.map(m => m.key==='p13' ? {...m, enabled:false} : m))` → 4 项且 `toolEntries`/`toolSwitchItems`/`legacyMeta` 同步少 `p13`；追加一条新 module（同时带 `nav` 与 `tool`/`legacy`）→ 四处均出现（证明"只改一处"）。
7. 无重复 key、每条至少有一个 surface、`testid` 全局唯一（同一 module 不被两处共用同一 testid）。

`refresh-policy.test.mjs` 断言：

1. `runRefreshPlan(fakeStore, 'review')` → `called` 顺序 `['loadStats','loadSync','loadPacks']`，每个被调用 1 次。
2. `runRefreshPlan(fakeStore, 'checkin')` → `['loadStats','loadSync']`，`loadPacks` 未被调用。
3. `refreshAfterAction(false, fakeStore, 'review')` → `{skipped: true, called: []}`，零调用（失败不误刷新）。
4. `fakeStore.loadSync` 抛错/reject → 返回 `failed: ['loadSync']`，`loadStats`/`loadPacks` 仍被调用，函数本身不 reject；`fakeStore.stats` 旧值保持（模拟"失败不破坏已有状态"）。
5. 未知 kind → 返回 `{called: [], failed: []}` 且不抛。

### 5.3 Android

```bash
./gradlew :app:compileDebugJavaWithJavac --offline
./gradlew :app:testDebugUnitTest --offline      # 期望 230 tests 全绿
```

- 只做重构、无新 API、无 Room schema 变更、无 `androidTest` 修改，因此不改动 230 个 JVM 单测的任何断言。
- 静态验收：`WordFlowApp.java` 内 `new XxxRepository(` 每个仓库恰好出现 1 次；`attachDatabase(` 被调用 2 次；`startSeeding(` 被调用 2 次。
- 仪表化（可选、非本轮门槛）：`AccountSwitchTest` 走 `rebuildForAccount` 的账号切换断言保持通过（本设计未改其签名与行为）。

### 5.4 全量门槛（QA 阶段 T04/T05 汇合后）

| 项 | 期望 |
|---|---|
| `pytest -q` | 253 + 新增全通过，13 skipped |
| `npm test` | 5 + 新增全通过 |
| `npm run build` | 无 TS 错误 |
| `:app:testDebugUnitTest --offline` | 230 passed |
| 付费模型调用 | 0（无 `LLM_API_KEY`，`p14_ai_mode=mock`） |
| 真实库/CloudBase | 0 触碰（PG 用例仅在 `WF_TEST_DATABASE_URL` 显式设置时运行，行为不变） |

---

## 6. 风险与回滚

| 风险 | 等级 | 影响 | 缓解 |
|---|---|---|---|
| `conftest.py` 新增 `P14_DATA_DIR` 影响既有测试 | 低 | 若某测试依赖默认 `p14_data` 内容会失败 | 全仓 grep 只有 `test_p14.py` 提到 `p14_data_dir`（且是 monkeypatch 覆盖）；`P14_DATA_DIR` 走 pydantic-settings（无 `env_prefix`），`Settings()` 在 conftest 之后导入 → 生效；首次 `pytest -q` 即可验证 |
| 桥接使评分/签到接口多一次 SQLite 写入 | 低 | 延迟常量级（单条 INSERT + 索引；`_sql()` 每次开连接，同 P14 现有行为） | 单事件 ≤ 1 次写入；批量分片 ≤ 500；失败路径仅为一次日志 |
| `apply_batch` 返回结构意外变化 | 低 | P11/Android 同步契约 | 只新增"提交后调用"，不动 `return {...}`；T02 用例断言 `synced_log_ids`/`cursor`/`conflicts` 键集合不变 |
| `vocab_review` 的 `outcome` 影响 P14 既有指标 | 低 | 正确率/薄弱词虚增 | `vocab_review` ∉ `ANSWER_EVENT_TYPES`；T02 断言 `valid_answers == 0`；`word` 不参与 `weak_words`（只看 `answers`） |
| 场景 `phrase` 写入 `word` 污染弱项词表 | 低 | `weak_words` 出现整句 | 已规避：`scene_answer` 的 `word` 留空，`phrase` 只进 `payload` |
| `sync` 批量对已存在日志重发事件 | 低 | 每批多 N 次主键冲突检查 | 幂等、无重复计数；换来 P0-3 "重放补齐" 能力；若未来批量变大可加"距上次桥接 < X 分钟跳过"的开关（本轮不做） |
| Web 注册表与 `LegacyTool` 联合类型漂移 | 低 | 编译期通过但运行期缺项 | `modules.test.mjs` 用例 5 断言等集；`initialTool()` 走注册表 → `VIEWS.includes` 校验 |
| 注册表重构改到 E2E 断言的文案/顺序 | 中→低 | E2E 失败 | 逐字复刻现有常量，断言写进 `modules.test.mjs`；**不改**任何 `tests/*.e2e.mjs` 与 `nav-*/tool-*/legacy-tool-*` testid |
| `node --test` 无法导入 `.ts` | 已规避 | 测试跑不起来 | 注册表/刷新策略都用 `.mjs`（沿用 `admin-gate.mjs` 惯例），TS 侧走 `modules.ts` 门面 |
| `vue-tsc --noEmit` 对 `.mjs` 推断过宽 | 低 | 类型退化 | `modules.ts` 显式接口 + 类型断言集中一处；`npm run build` 把关 |
| Android 重构顺序漂移导致冷启动偶发问题 | 低 | 首启词书导入/主题迁移 | 迁移对照表 §2.3 逐项核对；`attachDatabase` 先赋值 `database`、`startSeeding` 三调用顺序不变、`ensureVocabulary` 跨账号守卫原样；`compileDebugJavaWithJavac` + 230 单测 |
| `ingest_events` 的 `received_at`/时钟偏移把事件日期挪到今天 | 低 | 历史同步的 `local_date` 偏移 | `apply_batch` 事件用 `log.reviewed_at`/当日 12:00 锚点（不会超前 `received_at+5min`，除"当日 12:00 未到"被 clamp 到今日本身）；`checkin` 用当日锚点；均为设计内行为 |

**回滚策略（每条线独立、零 schema 迁移）**

1. **后端桥接**：删除 4 个调用点新增的 `bridge.*` 语句（或 `git revert` 单文件）即可恢复原行为；`bridge.py` 与 `events.sqlite` 无 schema 变更，已写入的 `bridge:*` 事件无害（P14 只是多几条真实事件），可按 `source LIKE 'bridge:%'` 精确清理。不需要数据库迁移/降级。
2. **Web 注册表**：`modules.mjs`/`refresh-policy.mjs` 是新增文件；`git revert` 四个组件即可回到手写数组。`P16.vue` 的 `changed` 事件是新增可选 emit，即使宿主不监听也不会报错。
3. **Android**：`WordFlowApp` 私有方法抽取是单文件重构，`git revert` 即恢复；无构建脚本/依赖/schema 变化。
4. **整体**：三条线文件互不重叠（后端 `wordflow-backend/**`、Web `web/**`、Android `WordFlowApp.java`），可按线单独发布或回退，不存在跨线强依赖。

---

## 7. 假设与遗留（Anything UNCLEAR）

1. **`POST /api/v1/sync/reviews` 在代码里不存在**：实际同步批量入口是 `POST /api/v1/reviews/submit`（`app/api/v1/stats_sync.py`）与 `POST /api/v1/sync/push`（`app/api/v1/sync.py`），两者共用 `sync_service.apply_batch`。本设计把桥接挂在 `apply_batch`，天然覆盖两处，不新增路由（符合"不改既有接口路径"）。若产品侧确实需要一个 `/sync/reviews` 别名，应另开任务评审，不在本轮。
2. **历史数据不自动回填（P2-3）**：桥接只覆盖"改造上线后"的写入。若要补齐改造前的背词/签到/场景记录，需要一次显式审批的回填脚本（可由 `bridge.record_vocab_reviews` 直接喂主库记录实现，因为幂等键就是主库记录 id）。本轮不做。
3. **P1-2 空态文案**：`P14.vue` 现有 `[data-testid="p14-empty"]` 已经给出"完成一次词汇复习或阅读/考试练习"的引导；P1-2 只需把"签到"补进文案（可选，不新增页面/不改 testid）。若 QA 认为已满足，可跳过该行。
4. **P1-3 联调记录文档**由后续阶段（QA）在 `docs/development/integration/` 产出，本设计不代写。
5. **Web 端无 `tz` 落到 `scene-practice` / `sync`**：`PracticeInput` 是 `extra="forbid"`、`SyncBatchRequest` 无 `tz` 字段，本轮不扩字段（避免改契约），统一按 `Asia/Shanghai` 归属。跨时区用户的 `local_date` 可能与其本地日相差 ≤1 天；如需精确，后续以"新增可选字段 + 版本号"的方式独立评审。
6. **`vocab_review` 的历史日志 `word` 可能为空**：若 `progress` 行已被清理，`review_words_distinct` 少计但 `vocab_review_events` 仍计；属可接受降级，已在 §2.1.2 注明。

---

## 8. 实施后勘误（2026-12-23，以最终代码与 `03_QA_REPORT.md` 为准）

1. **`duration_sec` 取 floor**：`bridge._duration_sec` 用 `duration_ms // 1000` 并裁剪到 `0..14400`（如 1800ms→1s、900ms→0s），比 §2.1.2 的 `round` 更保守，不虚增学习时长。
2. **payload 统一追加 `bridge_source`**：四类桥接事件的 `payload` 均含 `bridge_source`（审计/排查用，P14 内部字段，不影响任何 API 契约）。
3. **同步批量入口**：仓库无 `POST /api/v1/sync/reviews`；桥接挂在 `sync_service.apply_batch`，覆盖 `POST /api/v1/reviews/submit` 与 `POST /api/v1/sync/push`（见 §7.1），未新增路由。
4. **签到事件元数据**：`POST /checkins/today` 首签由 `apply_batch` 先写入事件，`tz` 为 `Asia/Shanghai`、`occurred_at` 为当日 12:00 锚点（未到 12:00 则被 clamp 到 `received_at`），`local_date` 恒等于 `checkin_date`；随后 `bridge.record_checkin(tz=请求 tz)` 同 `event_id` 仅产生 duplicate。§2.1.2 第 3 行以此为准。
5. **`operation_id` 重放补偿（QA L1 已闭合）**：`app/api/v1/sync.py::push` 的 `replayed` 分支返回前调用 `sync_service.rebridge_recorded(db, user_id, recorded_result)`，按记录的 `synced_log_ids`（仅本人、`voided_at==0`）与 `synced_checkin_dates` 幂等补齐桥接事件；返回 `data` 不变（仍 `replayed:true`），异常只记 `p14.bridge rebridge_failed` 日志不外抛。
6. **Android 装配对象计数**：`attachDatabase` 实际 `new` 10 个仓库/协作对象（settings / vocabulary / studyPlan / review / ai / exam / checkIn / sceneImage / sceneImageWarmup / publishedScene），§2.3 所写"11 个"为口径误差。
7. **P14 空态文案**：已按 P1-2 改为"你可以先完成一次背词评分、每日签到或场景练习，再回来查看。"，`data-testid="p14-empty"` 与按钮保留。
8. **`event_id` 全局主键约束**：P14 `events.event_id` 为全局主键，后续新增桥接来源时 `event_id` 必须含全局唯一成分（当前三类均满足）。

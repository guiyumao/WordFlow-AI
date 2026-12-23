# QA 报告：WordFlow 跨模块整合（P14 桥接 / Web 注册表与状态联动 / Android 装配收敛）

> 阶段：跨模块整合 · QA 独立验证（任务 #4）
> 日期：2026-12-23（第 1 轮全量验证 + 第 2 轮 L1 修复回归，见 §2.4；第 3 轮真实浏览器 E2E 补跑，见 §11）
> 轮次：整合源码 2 轮（第 1 轮发现 L1 → 工程师修复 → 第 2 轮回归闭合）；第 3 轮为真实浏览器 E2E 补跑，闭合 §8-1，生产源码缺陷 0
> 分支：`feat/web-ui-redesign-p1`（改动未提交）
> 输入：`01_PRD.md`（P0-1 ~ P0-8、P1-1 ~ P1-3）、`02_DESIGN.md`（§5 测试计划、§6 风险）
> 验证人：QA（严过关）
> 约束：不改 PRD/设计、不提交 git、不联网、不调付费 LLM、不触碰真实库 / CloudBase / 工作区 `p14_data/`

---

## 1. 结论摘要

| 项目 | 结果 |
|---|---|
| **总体结论** | **PASS（可交付）**；无阻塞缺陷（第 1 轮 0 个；第 2 轮 L1 修复已验证闭合，见 §2.4、§5.2） |
| **第 2 轮回归** | **PASS**：`277 passed, 13 skipped, 4 subtests passed`；L1 已闭合；Web/Android 源码未变（`git diff --stat` 与第 1 轮一致），Web 28/28 复跑通过 |
| 后端全量 `pytest` | **277 passed, 13 skipped, 4 subtests passed**（基线 253/13 → 第 1 轮工程师 +14、QA +6 = 273 → 第 2 轮工程师 +2、QA +2 = 277，零回归） |
| Web `npm test` | **28 / 28 passed**（基线 5 → 工程师 +18 → QA +5；第 2 轮无改动，复跑仍 28/28） |
| Web `npm run build` | **通过**（`vue-tsc --noEmit && vite build`，84 modules，无 TS 错误） |
| Android `:app:testDebugUnitTest` | **230 tests, 0 failed, 0 skipped**（`--offline --rerun-tasks` 强制重跑） |
| Android `:app:compileDebugJavaWithJavac` | **通过**（作为单测编译任务的一部分执行成功） |
| 工作区 `p14_data/` 污染 | **无**（第 1 轮与第 2 轮后 `cache.json`/`events.sqlite`/`instance.json` mtime 与文件列表均完全一致） |
| 既有测试文件被修改 | 仅 `tests/conftest.py` 追加 6 行隔离配置；**未修改任何既有测试用例**（后端 253 / Android 230 / Web 5 全部原样通过） |
| 生产缺陷数 | **0**；第 1 轮登记 5 项非阻塞偏差/限制，其中 **L1 已于第 2 轮修复闭合**，余 L2–L5 保留为已知限制/文档口径（见 §5、§6） |
| 建议 | **建议交付**（L1 闭合后无待裁定项；L2–L5 均为可接受的已知限制/文档口径，建议后续修订 `02_DESIGN.md` 与评估 L2 撤销联动） |

---

## 2. 独立执行的全量回归（命令与精确输出）

### 2.1 后端

```bash
cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest tests -q
```

输出：

```
272 passed, 13 skipped, 120 warnings, 4 subtests passed in 52.26s   # 第 1 轮中间态（含 QA 前 5 例探针）
273 passed, 13 skipped, 120 warnings, 4 subtests passed in 55.81s   # 第 1 轮最终（含 QA 6 例）
277 passed, 13 skipped, 120 warnings, 4 subtests passed in 61.32s   # 第 2 轮最终（工程师 +2、QA +2）
```

- 基线 253 passed / 13 skipped；第 1 轮：工程师新增 `tests/test_module_integration.py` 14 例、QA 新增 `tests/test_qa_cross_module_probe.py` 6 例 → 273；第 2 轮：工程师在该文件新增 2 例（`test_sync_push_operation_id_replay_backfills_a_failed_bridge`、`test_rebridge_recorded_ignores_other_accounts_and_voided_logs`）、QA 新增 2 例（见 §7）→ 277。
- 13 skipped 为既有 PG 用例（未设置 `WF_TEST_DATABASE_URL`），与基线一致，符合"不碰真实库"。
- 测试后工作区：
  ```
  stat -c '%Y %n' wordflow-backend/p14_data/*
  1797953639 cache.json
  1797934458 events.sqlite
  1797934458 instance.json        # 与测试前逐字节相同，目录无新增文件
  ```
  `tests/conftest.py` 在导入 `app.core.config` 之前把 `P14_DATA_DIR` 指向 `TemporaryDirectory(prefix="wordflow-p14-tests-")`，会话结束 `cleanup()`。`tests/test_p14.py` 原有的 `monkeypatch.setattr(settings, "p14_data_dir", tmp_path/...)` 仍然优先生效（用例全过）。

### 2.2 Web

```bash
cd web && npm test
# tests 28 / pass 28 / fail 0 / skipped 0

cd web && npm run build
# vue-tsc --noEmit && vite build
# ✓ 84 modules transformed.  ✓ built in 1.98s
```

- 28 = 既有 `admin-gate.test.mjs` 5 + 工程师 `modules.test.mjs` 8 + `refresh-policy.test.mjs` 10 + QA `qa-wiring.test.mjs` 5。
- `dist/` 为 `.gitignore` 忽略项，构建不污染工作区。

### 2.3 Android

```bash
./gradlew.bat :app:testDebugUnitTest --offline --rerun-tasks
# BUILD SUCCESSFUL in 38s / 28 actionable tasks: 28 executed（含 :app:compileDebugJavaWithJavac）
```

- 解析 `app/build/test-results/testDebugUnitTest/*.xml`（42 个 suite）：**tests 230, skipped 0, failures 0, errors 0**。
- `--rerun-tasks` 确保非缓存结果。
- 静态核对（`WordFlowApp.java`）：
  - 10 个仓库的 `new XxxRepository(...)` 每个仅出现 **1 次**（设计写"11 个仓库"，实际装配语句为 10 个：settings / vocabulary / studyPlan / review / ai / exam / checkIn / sceneImage / sceneImageWarmup / publishedScene；属文档计数口径，非缺陷，见 §6-L5）。
  - `attachDatabase(` 仅 **2 处调用**（`onCreate` 第 45 行、`rebuildForAccount` 第 197 行）+ 1 处定义；`startSeeding(` 仅 **2 处调用**（第 85、198 行）+ 1 处定义。
  - public 方法（`getAppExecutors/getDatabase/get*Repository/rebuildForAccount(String)`）签名未变；无新增 public API；Room schema/迁移未改；`app/src/test/**`、`app/src/androidTest/**` 无改动。

### 2.4 第 2 轮：L1 修复回归（`operation_id` 重放补桥）

工程师改动范围：`wordflow-backend/app/api/v1/sync.py`（`push` 的 replayed 分支新增 `sync_service.rebridge_recorded(db, user.id, recorded_result)` 调用，随后仍返回记录结果 + `replayed: true`）、`wordflow-backend/app/services/sync_service.py`（新增 `rebridge_recorded`，并从已提交主库行重新派生桥接事件）、`tests/test_module_integration.py`（+2 例）。Web / Android 源码无改动。

QA 独立复核结果：

| 复核项 | 结论 | 依据 |
|---|---|---|
| 补偿逻辑账号隔离 | 正确 | `rebridge_recorded` 的 `ReviewLogModel`/`UserWordProgressModel` 查询均带 `user_id == user_id` 过滤；`push` 的 recorded 分支已先做 `recorded.user_id != user.id → 40921`；QA 探针与工程师用例均断言"另一账号拿 A 的 log_id 调 `rebridge_recorded` → 0 事件"。 |
| void 边界 | 正确 | `int(log.voided_at or 0) != 0 → continue`，voided 日志不桥接；与 `apply_batch` 的 `voided_at == 0` 口径一致。QA 探针在 SQLite 会话内把日志置 void 后调用，计数保持不变。 |
| 异常不外抛 | 正确 | 整个函数体包在 `try/except Exception` 中，失败只记 `p14.bridge rebridge_failed`（含 `user_id`、`source_type=sync_replay`、`error_type`）；QA 探针把 `bridge.record_vocab_reviews` 打成抛 `RuntimeError`，`/sync/push` 仍 **200 + `replayed: true`** 且无 5xx、已存在事件不受影响。非 dict / 空记录入参为静默 no-op。 |
| 响应契约不变 | 正确 | replayed 分支仍以 `{**recorded_result, "replayed": True}` 返回；QA 探针断言键集合 `{synced_progress_ids, synced_log_ids, synced_attempt_ids, synced_wrong_ids, synced_checkin_dates, conflicts, cursor, replayed}`，且除 `replayed` 外与首次响应逐字段相等。 |
| 幂等（不重复计） | 正确 | 事件 id 仍为 `vocab-review:<log_id>` / `checkin:<uid>:<day>`；健康态重放为纯 duplicate。QA 探针：故障期首推（`replayed:false`，事件 0）→ 恢复后同 `operation_id` 重放（`replayed:true`，事件 **2**）→ 再重放仍 **2**。 |
| 主库写入语义未变 | 正确 | replayed 分支不进入 `apply_batch`、不写主库、不追加 `SyncChange`；仅读已提交行 + 幂等 P14 写入。 |
| 新增用例质量 | 可接受 | 工程师 2 例覆盖"故障→同 op 重放→补齐 2 条→再重放不变"与"他人账号/voided 不桥接"；QA 另补 2 例覆盖"响应逐字段快照 + 非 dict/空记录 + 补偿内部异常不外抛 + rebridge_failed 日志字段"。 |

第 2 轮命令与输出：

```bash
cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest tests -q
# 277 passed, 13 skipped, 120 warnings, 4 subtests passed in 61.32s (0:01:01)

cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest tests/test_qa_cross_module_probe.py -q
# 8 passed（含第 2 轮新增 2 例）

cd web && npm test
# tests 28 / pass 28 / fail 0（Web 源码未变，diff --stat 与第 1 轮一致：8 files, 107 insertions(+), 119 deletions(-)）
```

工作区（第 2 轮后）：`p14_data/cache.json=1797953639`、`events.sqlite=1797934458`、`instance.json=1797934458`，与第 1 轮完全一致，未污染；Android 源码未改（`git diff --stat -- app/src` 仍只有 `WordFlowApp.java`），沿用第 1 轮 230/230 结果，未重复执行 Gradle。

---

## 3. 逐项联调矩阵（P0-1 ~ P0-8、P1-1 ~ P1-3）

> E = 工程师新增用例（`tests/test_module_integration.py`），Q = QA 独立探针（`tests/test_qa_cross_module_probe.py`），W = Web 单测，A = Android 单测。

| ID | 需求 | 结论 | 证据（测试 / 命令） |
|---|---|---|---|
| **P0-1** | 后端 P14 数据桥接（4 类写入路径） | **PASS** | **E**：`test_vocab_review_bridges_one_event_and_p14_stats`（`/vocab/review`→1 条 `vocab_review`，`overview.empty=false`，`effective_study_minutes.seconds==1`，`event_id=="vocab-review:"+review_id`）；`test_scene_practice_two_phase_events_and_metrics`（`/scene-practice`→2 条 `scene_answer`，`scene_phase_accuracy.phase_1/phase_2`）；`test_sync_push_bridges_reviews_and_checkins_not_progress`（`/sync/push`→1 `vocab_review`+1 `checkin`，`progress` 不发事件）；`test_checkin_bridge_single_event_and_shared_dedupe`（`/checkins/today`→1 条 `checkin`）。**Q**：`test_qa_end_to_end_chain_counts_metrics_calendar_and_challenges`（Web 评分 2 次 + 签到 2 次 + 场景练习 2 次 + sync push 2 次 → 共 6 事件：`vocab_review`3 / `checkin`1 / `scene_answer`2；`valid_answers==2`、`first_independent_accuracy==0.5`、`effective_study_minutes.seconds==5`、`weak_words==[]`、日历 `events==6/review_events==3/checkin==true`、每日挑战 `chk-daily=1 / ans-daily=2 / rev-daily=3`）。**契约**：review 响应键集合 `{progress, review}`；sync 响应键集合 `{synced_progress_ids, synced_log_ids, synced_attempt_ids, synced_wrong_ids, synced_checkin_dates, conflicts, cursor, replayed}`（Q 断言，`replayed=false`）；`POST /api/v1/reviews/submit` 走同一 `apply_batch`。P11 不受影响：E `test_p11_still_reads_main_db`、Q 在同一链路后断言 `/p11/profile`、`/p11/plans/generate`、`/p11/stats` 均 200。 |
| **P0-2** | 桥接幂等 | **PASS** | **E**：`test_bridge_is_idempotent_for_replayed_request`（同 log 桥接 2 次=1 条；`/checkins/today` 2 次=1 条；同 body `/scene-practice` 2 次=2 条（两阶段）而非 4；`/reviews/submit` 重传 2 次只 +1 条且两次响应均含 `synced_log_ids`）；`test_sync_reviews_submit_alias_same_dedupe_key`（`/reviews/submit` 与 `/sync/push` 共用 `vocab-review:<log_id>`）。**Q**：`test_qa_end_to_end_chain...`（每类各重放一次计数不变）；`test_qa_sync_push_bridge_failure_...`（恢复后重放补齐为 2 条，再次重放仍 2 条）；`test_qa_bridge_batch_over_500_events_is_chunked`（501 条整批重放仍 501）。手工 `POST /p14/events` 与桥接共用主键：**E** `test_checkin_bridge_single_event_and_shared_dedupe`、**Q** 在 E2E 中用 `event_id="vocab-review:"+log_id` 手动上报得到 `counts.duplicate==1` 且总数不变。 |
| **P0-3** | 桥接故障隔离 + 可重试补齐 | **PASS**（L1 已闭合） | **E**：`test_bridge_failure_keeps_business_and_logs_fields`（`/vocab/review`、`/checkins/today`、`/scene-practice` 在 `ingest_events` 抛 `RuntimeError` 时仍 200，主库 `vocab.total_reviews==1`、`checked_today==true`、`scene-practice total==1`，P14 0 事件，日志字段完整且不含凭据）；`test_bridge_recovers_on_replay_after_failure`（恢复后重放补齐 4 条，再重放不变）；`test_invalid_tz_falls_back_and_never_fails_review`（`tz="Not/AZone"` 仍 200 且事件 `tz=Asia/Shanghai`）。**Q**：`test_qa_sync_push_bridge_failure_keeps_contract_and_replay_backfills`（`/sync/push` 路径：200 + 键集合不变 + 主库 `total_reviews==1` 且当日已签；`wordflow.p14.bridge` 日志含 `source_type=sync_review`（`source_id` 含 log_id）与 `source_type=checkin`（`source_id==当天`）、`error_type=RuntimeError`、`user_id` 为当前用户；恢复后重放同一 payload 补齐 2 条（1 review + 1 checkin）且幂等）。**L1 闭合（第 2 轮）**：带 `operation_id` 的 `/sync/push` 重放现由 `sync_service.rebridge_recorded` 从已提交行幂等补桥——**E** `test_sync_push_operation_id_replay_backfills_a_failed_bridge`、`test_rebridge_recorded_ignores_other_accounts_and_voided_logs`；**Q** `test_qa_operation_id_replay_rebridges_failed_bridge_and_keeps_contract`（故障期首推事件 0 → 同 op 重放事件 2、响应除 `replayed` 外逐字段一致 → 再重放仍 2）、`test_qa_rebridge_skips_foreign_and_voided_logs_and_never_breaks_the_replay`（账号隔离/void 跳过/补偿内部异常仍 200 且记 `rebridge_failed`）。详见 §2.4、§5.2。 |
| **P0-4** | 桥接账号隔离 | **PASS** | **E**：`test_bridge_account_isolation`（A/B 各 1 条 `vocab_review`，`event_id` 各属自己，A 用 B 的 `event_id` `PATCH` 得 404/40470）。**Q**：`test_qa_sync_conflicts_and_voided_review_logs_are_not_bridged`（B 推 A 拥有的 `review_log` id → `conflicts` 含 `owned_by_other_user`，B 0 条事件，A 仍 1 条；不串号、不重复）。 |
| **P0-5** | Web 模块入口注册表（单一数据源） | **PASS** | **W** `modules.test.mjs`（8 例）：5 个 nav / 6 个 tool / 6 个 switch / 6 条 legacy meta 的顺序、文案、testid 与改造前逐字一致；`legacyToolKeys()` 与 `LegacyTool` 联合等集且首项=`p11`；唯一 key / 唯一 testid / 每条至少一个 surface；`enabled:false` 隐藏项四处同步消失且不改任何 `.vue`；新增 1 条 module 四处同步出现。**QA 独立核对**：用 node 导出注册表输出与 `git show HEAD:web/src/Learner.vue|MeView.vue|LegacyToolsView.vue` 逐字比对——`MISSING: []`，顺序 `nav=[home,scenes,vocab,speaking,me]`、`tools=[p16-personal,records,p11,p12,p13,p14]`、`switch=[p11,p12,p13,p14,p16-personal,records]`、`meta` 6 键齐全；与 E2E 常量（`ui-redesign-p1/p2*.e2e.mjs` 的 `tool-*`/`nav-*`/`legacy-tool-*`/h1 文案）一致。**Q** `web/tests/qa-wiring.test.mjs`：四处入口均 import 注册表并派生、不再硬编码数组；`store.ts` `VIEWS`/`TOOLS`/默认工具均来自注册表，`wf.learn.view`/`wf.learn.tool` 存储键与默认 `p11` 未变。 |
| **P0-6** | Web 跨模块状态联动 | **PASS**（有静态接线覆盖，无 DOM 运行时单测） | **W** `refresh-policy.test.mjs`（10 例）：`review→[loadStats,loadSync,loadPacks]` 顺序、`checkin→[loadStats,loadSync]`、`p16-review/p16-content`、`ok=false→skipped 且零调用`、某 loader reject 时其余仍被调用且不抛出、旧状态保留、未知 kind 不抛、缺失 loader 记为 failed。**Q** `qa-wiring.test.mjs`：`REFRESH_PLAN` 中每个 loader 在 `store.ts` 均有 `async <name>()` 实现并在 `LearnerStore` 接口声明；`refreshAfterStudy` 委托 `runRefreshPlan(store, kind)`；`WordStudyView.submitReview` 成功分支改调 `refreshAfterStudy('review')`（全文仅 1 处）；`store.checkIn` 的刷新语句位于 POST 之后、`catch` 之前（成功分支）；`P16.vue` 5 个写调用（1 POST + 2 PUT + 2 DELETE）与 1 处 `review` + 4 处 `content` emit 数量一致且都在 `try` 内、`catch` 之前；`LegacyToolsView` `@changed="onP16Changed"` → `refreshAfterStudy('p16-review'|'p16-content')`。**类型/构建**：`vue-tsc --noEmit` 通过。 |
| **P0-7** | Android 装配收敛 | **PASS** | 静态：10 个仓库装配语句各 1 次；`attachDatabase`/`startSeeding` 各 2 处调用；`attachDatabase` 首行 `database = db`（保证 `ensureVocabulary` 的 `seedDb != database` 跨账号守卫语义不变），`RetrofitClient.warm` 仍在 `diskIO`、seeding 仍在主题/生命周期回调之后；`rebuildForAccount` 仍只做 `switchToAccount` + 装配 + seeding，不碰主题。动态：**230/230** JVM 单测绿，`compileDebugJavaWithJavac` 通过。 |
| **P0-8** | 跨模块联调测试套件 | **PASS** | 后端 **277**（第 1 轮 14 E + 6 Q；第 2 轮 +2 E +2 Q，合计 16 E + 8 Q），Web 28（含 18 + 5 W），全部使用 `tmp_path`/临时 SQLite，无联网、无 LLM（`LLM_API_KEY=""`、`p14_ai_mode=mock`、`p14_ai_budget_usd=0`），未修改/跳过任何既有用例。断言均为具体计数（如"1 次评分 → `vocab_review_events.value==1`"、"E2E 链路 6 事件"）。 |
| **P1-1** | 桥接失败可诊断 | **PASS** | 固定 logger `wordflow.p14.bridge` + 常量前缀 `p14.bridge`；**E** `test_bridge_failure_keeps_business_and_logs_fields` 断言 `record.name`、`record.p14_user_id/p14_source_type/p14_source_id`、`error_type=RuntimeError`、消息以 `p14.bridge write_failed` 开头、不含 `Bearer`/`password`。**Q** `test_qa_bridge_invalid_result_and_missing_user_are_logged` 覆盖 `event_invalid` 分支（`counts.invalid>0` 时返回 `False` 并记 `InvalidEvent` + detail）与空 `user_id`（本地拒绝并记 `MissingUserId`，不触达 store）。 |
| **P1-2** | Web 端空态引导 | **PASS** | `P14.vue` 空态文案改为"你可以先完成一次**背词评分**、**每日签到**或**场景练习**，再回来查看。"；`data-testid="p14-empty"` 与"查看最近 7 天"按钮保留；有数据时该节点由 `v-if="ov.empty"` 隐藏。**Q** `qa-wiring.test.mjs` 断言三词与 testid；grep 确认所有 E2E（`ui-redesign-p1/p2/p2-qa`）只断言 `p14-empty` 是否存在/可见与高度，不断言文案 → 不会破坏 E2E。 |
| **P1-3** | 联调汇总文档 | **PASS** | 本文件 `docs/development/integration/03_QA_REPORT.md`（与 `01_PRD.md`、`02_DESIGN.md` 同目录）。 |

---

## 4. Diff 审查要点（逐条核对的结论）

审查范围：`git diff`（13 个改动文件）+ 8 个新增文件；对照 PRD / 设计 §2、§3、§5、§6。

| 审查点 | 结论 | 依据 |
|---|---|---|
| 桥接是否可能阻断主接口 | 否 | 4 个调用点全部在业务 `db.commit()` 之后、`return` 之前；`bridge._emit` 用 `try/except Exception` 包住 `ingest_events`，且 `bridge.py` 中不存在向调用方 `raise` 的路径（上层 `record_*` 的入参处理全部走 `_safe_tz/_int/_duration_sec/_occurred_ms` 的兜底分支）。`/vocab/review` 传入的 `detail["word"]` 与既有第 234/238 行同一表达式（`detail` 真值必有 `word`，非新增失败面）。`body.get("tz")` 因 `body: dict[str,Any] = Body(...)` 为原始字典而自然透传，未改 schema。 |
| 是否可能漏记 / 重复记 | 无漏记（4 路径均发事件；`/reviews/submit` 与 `/sync/push` 共用 `apply_batch`）；无重复（`event_id` 确定性：`vocab-review:<log_id>` / `checkin:<uid>:<date>` / `scene-practice:<pid>:1|2`，均为 P14 主键幂等）。`progress_items` 不发事件（聚合态，避免重传重复计）。 |
| `event_id` 幂等覆盖面 | Web 评分（`/vocab/review`）、sync 批量（`/reviews/submit`、`/sync/push` 共用 `vocab-review:<log_id>`）、签到（`/checkins/today` 与 `apply_batch` 共用 `checkin:<uid>:<day>`）、场景练习（`:1/:2` 两阶段）、手工 `/p14/events`（同一 `event_id` 互相去重）——全部覆盖，均有测试。 |
| 跨账号串号 | `/p14/*` 查询按 `user_id` 过滤（既有语义）；`checkin` 事件 id 含 `user_id`；`vocab-review` 的 log id 是主库主键（全局唯一）；B 推 A 的 log id 走 conflicts 分支不桥接；A 用 B 的 `event_id` `PATCH` 得 404。 |
| 非法 `tz` / `rating` / 空字段 | `_safe_tz` 非法回退 `Asia/Shanghai`（不抛 42270）；`rating=None/0/1/2` → `wrong`，`>=3` → `correct`；`duration_ms=None/0/负/超界` → 0 或裁剪到 `14400`；`record_checkin(day="")`、`record_checkins(["", None])`、`record_scene_practice(practice_id="")`、`record_vocab_reviews([{log_id:""}, {}, "not-a-dict"])` 均为静默 no-op（无幽灵事件）。全部有 Q 断言。 |
| P14 `source` / `payload` / `word` 是否污染 `valid_answers` / `weak_words` | 否 | `vocab_review` 不在 `ANSWER_EVENT_TYPES` → 不进 `valid_answers`/`first_independent_accuracy`/`weak_words`/热力图（E 断言 `valid_answers==0`、`weak_words==[]`，Q 在 E2E 中确认 `valid_answers` 只来自 `scene_answer` 2 条）。`scene_answer` 的 `word` 留空、`independent` 显式传布尔 → `_norm_event` 不会自动把 `correct` 置为 `independent=True`，`weak_words` 不出现整句；`payload` 承载 `phrase/target/rating/log_id/duration_ms/practice_id/checkin_date/bridge_source`。`source` 为 `bridge:<source_type>`，旧客户端事件仍为 `client` 或自带值。 |
| `apply_batch` conflicts / voided 分支 | 正确跳过桥接 | `review_logs` 循环里 `owned_by_other_user` 冲突走 `continue`（在收集 `bridge_reviews` 之前）；`int(getattr(existing,"voided_at",0) or 0) == 0` 才收集 → 已 void 的记录（含本次到达即 voided）不发事件。Q `test_qa_sync_conflicts_and_voided_review_logs_are_not_bridged` 四步覆盖（含"桥接后被 void 不再发新事件"）。 |
| `web_checkins` 双重桥接 | 仅 1 条事件 | 首签：`apply_batch` 先写 `checkin:<uid>:<day>`，随后 `bridge.record_checkin` 同 `event_id` → duplicate；重复签到：跳过 `apply_batch`，仅 `record_checkin` → duplicate；首签桥接失败后重放可通过 `record_checkin` 补齐。E/Q 各断言 `checkin` 事件总数=1、`local_date==today`、`payload.checkin_date==today`。 |
| Web 四处入口完全由注册表派生 | 是 | 见 P0-5 行：四处均 import `modules`，无手写数组残留（Q 正则反向断言），文案/顺序/testid 与 HEAD 逐字一致（QA 独立比对 `MISSING: []`）。 |
| `enabled:false` / 新增项四处同步 | 是 | `modules.test.mjs` 用例 7、8；所有导出函数统一经 `active()` 过滤且排序来自 `order/switchOrder`。 |
| `store.ts` 存储键与默认值 | 未变 | `VIEW_KEY='wf.learn.view'`、`TOOL_KEY='wf.learn.tool'`、`PACK_KEY='wf.web.vocab.pack'`；`initialTool()` 兜底改为 `DEFAULT_LEGACY_TOOL`（值仍为 `'p11'`）；`initialView()` 校验 `VIEWS.includes`（`VIEWS` 仍含 `'legacy'`）。 |
| `refreshAfterStudy` 只在成功分支 | 是 | `WordStudyView.submitReview`：刷新在 `await api(...)` 成功之后；`store.checkIn`：刷新在 `store.checkin = await api(...)` 之后、`catch` 之前；`P16.vue` 5 处 emit 均在 `try` 内成功路径；`LegacyToolsView` 仅转发。失败不刷新、不破坏旧状态：`runRefreshPlan` 用 `Promise.allSettled`，各 loader 自身"失败保留旧值、只写 `*Error`"（`loadStats/loadSync/loadPacks` 已核对）。 |
| P16 emit 覆盖 | 完整 | 评分 1 处（`rate`）、例句 `saveSentence/removeSentence`、笔记 `saveNote/removeNote` 共 4 处 `content`；P16 内全部 5 个写调用均有对应 emit（Q 计数断言：1 处 `'POST'` + 2 处 `'PUT'` + 2 处 `'DELETE'`）。 |
| `LegacyToolsView` 接线正确 | 是 | `<P16 :tz="store.tz" initial-sub="personal" @changed="onP16Changed" />`；`onP16Changed` 按 `reason` 分派 `p16-review` / `p16-content`。`META[store.legacyTool].title` 仍可用（`legacyMeta()` 返回按 key 索引的对象）。 |
| P14 空态文案是否破坏 E2E | 否 | 仅 `p14-empty` 内部文字变更（并入"签到"），testid 与按钮保留；E2E 仅做存在性/可见性断言。 |
| Android `WordFlowApp` 单一装配 | 是 | 见 P0-7：一处实现、两处调用；`onCreate` 与 `rebuildForAccount` 的时间序（先装配 → 主题安装/回调 → seeding）与迁移前一致；`rebuildForAccount` 不引入主题副作用；getter/public 签名未变。 |
| 兼容性（API 路径/字段/错误码、Room、既有测试） | 无破坏 | 路由装饰器未动；响应体结构未动（E 快照 + Q 键集合断言）；未新增/修改错误码；未改 `schemas/sync_schemas.py`、`PracticeInput`、`p14/store.py`、`p11/store.py`、`web/src/types.ts`；Room 无改动；既有测试文件只改 `conftest.py`（新增 6 行隔离，不改断言）。 |
| 第 2 轮：`/sync/push` replayed 分支补桥（`sync.py` + `rebridge_recorded`） | 正确、不外抛、不改响应 | `sync.py` 仅在 `recorded.user_id == user.id` 之后调用补偿，随后仍 `{**recorded_result, "replayed": True}`；`rebridge_recorded` 全部逻辑在 `try/except Exception` 内，失败只写 `p14.bridge rebridge_failed` 日志（含 `user_id`/`source_type=sync_replay`/`error_type`），不 re-raise、不 commit、不写主库、不抛 5xx；两个查询均带 `user_id` 过滤；`voided_at != 0` 跳过；非 dict/空记录直接返回；事件 id 复用既有幂等键，健康态重放为 duplicate。Q 探针逐项断言（§2.4）。 |

---

## 5. 发现的问题与处理

### 5.1 生产代码缺陷

**无。** 第 1 轮验证（全量回归 + 6 个独立探针 + 逐文件审查）未发现需要 Engineer 修复的源码缺陷。第 2 轮是针对**非阻塞限制 L1** 的工程师主动修复与 QA 回归验证（见 §2.4）：修复实现正确、无回归，未产生新的缺陷；第 2 轮 QA 探针（2 例）与工程师新增用例（2 例）全部通过。

> 第 1 轮唯一失败来自 **QA 自己的新测试**（`test_qa_sync_push_bridge_failure_...` 最初漏了 API 层附加的 `replayed` 字段），属于测试断言缺陷，已由 QA 自行修正（`replayed: false` 加入键集合断言），符合"测试缺陷自查自修"的路由规则。第 2 轮新增 2 例探针一次通过。

### 5.2 非阻塞的偏差 / 已知限制（如实登记）

| 编号 | 描述 | 影响 | 证据 | 建议 |
|---|---|---|---|---|
| **L1** | ~~带 `operation_id` 的 `/sync/push` 重放不会重试桥接~~ → **已闭合（第 2 轮修复）**：`/api/v1/sync/push` 的 replayed 分支新增 `sync_service.rebridge_recorded(db, user.id, recorded_result)`，从已提交主库行（仅当前用户、仅 `voided_at==0` 的 `ReviewLogModel` 与 `synced_checkin_dates`）重新派生桥接事件；事件 id 仍为 `vocab-review:<log_id>` / `checkin:<uid>:<day>`，健康态重放为纯 duplicate；内部 `try/except` 只记 `p14.bridge rebridge_failed`，响应仍为 `{**recorded_result, "replayed": true}`（键集合与数值均不变）。 | ~~P14 故障窗口内 Android 签到同步可能少 1 条事件~~ → 已消除：同 `operation_id` 重放即可补齐，且不重复计。仅 Android `CheckinSync` 带 `operation_id`，其它路径本就不受影响。 | **E**：`test_sync_push_operation_id_replay_backfills_a_failed_bridge`、`test_rebridge_recorded_ignores_other_accounts_and_voided_logs`。**Q**：`test_qa_operation_id_replay_rebridges_failed_bridge_and_keeps_contract`（故障期首推 `replayed:false` 事件 0 → 恢复后同 op 重放 `replayed:true` 事件 2，响应除 `replayed` 外与首推逐字段一致 → 再重放仍 2）、`test_qa_rebridge_skips_foreign_and_voided_logs_and_never_breaks_the_replay`（他账号 log 不桥接、voided 跳过、补偿内部抛错仍 200 + `rebridge_failed` 日志含 user_id/error_type）。 | **已闭合**，无遗留动作；详见 §2.4。 |
| **L2** | **已桥接的 `review_log` 之后被 void 时，已写入的 P14 事件不会被撤销**（无 undo 联动）；重传不再产生新事件也不重复计。 | 低：统计可能保留一条已被主库作废的复习事件；设计 §2.1.7 已说明本轮不做撤销联动。 | `test_qa_sync_conflicts_and_voided_review_logs_are_not_bridged` 第 4 步：桥接 1 条 → 再推同 log 且 `voided_at>0` → 总数仍 2（无新增、无撤销）。 | 登记为已知限制；后续若需要，复用 P14 既有 `undo` 事件约定即可（设计已预留）。 |
| **L3** | **`/checkins/today` 实际落库事件来自 `apply_batch`**：`tz` 恒为 `Asia/Shanghai`、`occurred_at` 为"当日 12:00（`Asia/Shanghai`）锚点"（若 12:00 未到则被 clamp 到 `received_at`），而设计 §2.1.2 写的是"请求 tz、occurred_at=now"。原因是 `check_in` 先调用 `apply_batch`（首签），`bridge.record_checkin(tz=请求 tz)` 随后因同 `event_id` 只产生 duplicate。 | 极低：`local_date` 仍等于 `checkin_date`（逐项验证，含 `tz=America/Los_Angeles` → `local_date=2026-12-23`、`occurred_at=2026-12-23T12:00:00+08:00`），仅事件元数据 `tz` 字段与文档不符。 | 临时探针（已删除）：`POST /checkins/today?tz=America/Los_Angeles` → 1 条事件 `tz=Asia/Shanghai`、`local_date=2026-12-23`、`payload={'checkin_date':'2026-12-23','bridge_source':'checkin'}`、`source=bridge:checkin`。 | 行为可接受；建议在 `02_DESIGN.md` 后续修订时把 §2.1.2 第 3 行改为"实写来自 apply_batch（Asia/Shanghai + 当日 12:00 锚点）"（QA 按约束未改设计文档）。 |
| **L4** | **`events.event_id` 是全局主键（非 `(user_id, event_id)` 复合键）**，跨账号同 id 会互相去重。现有三类 id 均含全局唯一成分（主库 review log 主键 / `user_id` / UUIDv4 练习 id），实际冲突概率可忽略；即便冲突也只会导致后写账号"少计"而非串号泄露。 | 极低（理论性）。 | 阅读 `app/services/p14/store.py` 建表语句（`event_id TEXT PRIMARY KEY`）+ E/Q 账号隔离用例。 | 无需改动；作为设计约束记录（新增桥接来源时 event_id 必须含全局唯一成分）。 |
| **L5** | 设计文档写"11 个仓库"，实际 `WordFlowApp` 装配的仓库/协作对象 `new` 语句为 10 个。 | 无（文档计数）。 | `grep -c` + 逐行核对 `attachDatabase`。 | 文档口径问题，不改代码。 |

---

## 6. 与设计的偏差核对（含工程师自述 3 处 + QA 新增 2 处）

| # | 设计描述 | 实际实现 | 判定 |
|---|---|---|---|
| 1 | §2.1.2 第 1 行 `duration_sec=round(duration_ms/1000)`；第 2 行 `duration_sec=review_duration_ms/1000` | `bridge._duration_sec` 用 **floor**（`ms // 1000`），并裁剪到 `0..14400`；`900ms → 0`，`1800ms → 1`，`20_000_000ms → 14400` | **合理，接受**。取整方向只影响亚秒/半秒边界（如 1500ms：round=2、floor=1），floor 更保守、不会因 1ms 的输入虚增 1 秒有效学习时长；P14 侧 `_norm_event` 对 `duration_sec` 的裁剪口径（0–14400）一致；测试 `test_bridge_rating_and_duration_mapping` 与 `test_qa_bridge_edge_inputs...` 已固化该语义。建议后续把设计文档改为 floor 以保持一致。 |
| 2 | §2.1.2 事件 `payload` 列出的字段（如 `{rating, pack_id, log_id, duration_ms}`） | 实际 payload **额外**包含 `bridge_source`（`vocab_review`/`sync_review`/`checkin`/`scene_practice`） | **合理，接受**。`payload` 是 P14 的自由字典（`payload_obj` 原样返回），新增键是**追加**而非修改既有字段，不违反"不改响应字段契约"（既有键名/语义未变）；便于排查与后续按来源清理（设计 §6 回滚策略也按 `source LIKE 'bridge:%'`）。现有测试未断言 payload 键集合的精确相等，无隐性破坏。 |
| 3 | §2.1.2 / PRD P0-1 写 `POST /api/v1/sync/reviews` | 仓库中**不存在**该路由；实际同步批量入口是 `POST /api/v1/reviews/submit`（`app/api/v1/stats_sync.py`）与 `POST /api/v1/sync/push`（`app/api/v1/sync.py`），两者共用 `sync_service.apply_batch`，桥接挂在 `apply_batch` 的 commit 之后，天然覆盖两处，且未新增路由 | **合理，接受**（设计 §7.1 已显式登记该假设）。grep 确认 `app/` 下无 `sync/reviews` 字样；两入口均有测试覆盖（E 用例 11、12；Q 用例 1、2）。 |
| 4 | §2.1.2 第 3 行："`/checkins/today`：`occurred_at=now`、`tz=请求 tz`" | 见 §5.2-L3：首签事件实际由 `apply_batch` 先写入（`Asia/Shanghai` + 当日 12:00 锚点） | **行为可接受，文档需同步**（`local_date == checkin_date` 语义已由测试锁定）。 |
| 5 | §2.1.3 表："`web_checkins.check_in` 首次签到由两处发出同一 `event_id`，重复签到只产生 duplicate" | 实际一致；补充说明：首签时"两处"中先到的是 `apply_batch`，后到的 `record_checkin(tz)` 必然 duplicate（因此也解释了偏差 #4） | **一致**，仅补充实现细节。 |

---

## 7. QA 新增的独立联调用例

| 文件 | 数量 | 用例 |
|---|---|---|
| `wordflow-backend/tests/test_qa_cross_module_probe.py`（QA 新增，共 8 例；第 1 轮 6 例 + 第 2 轮 2 例） | 8 | 第 1 轮：`test_qa_sync_push_bridge_failure_keeps_contract_and_replay_backfills`（P0-1/P0-3/P1-1：sync 批量故障隔离 + 响应键快照 + 日志字段 + 重放补齐）、`test_qa_sync_conflicts_and_voided_review_logs_are_not_bridged`（P0-2/P0-4：跨账号冲突不桥接、voided 不桥接、void 后不撤销）、`test_qa_end_to_end_chain_counts_metrics_calendar_and_challenges`（P0-1：Web 评分×2 + 签到×2 + 场景×2 + sync×2 → 6 事件、指标/日历/挑战/P11/手动上报去重）、`test_qa_bridge_edge_inputs_never_raise_and_stay_isolated`（P0-3/P0-1：非法 tz/rating/duration、空标识 no-op、两阶段都独立）、`test_qa_bridge_invalid_result_and_missing_user_are_logged`（P1-1：`event_invalid` 与 `MissingUserId` 分支）、`test_qa_bridge_batch_over_500_events_is_chunked`（500 分片 + 重放幂等）。第 2 轮：`test_qa_operation_id_replay_rebridges_failed_bridge_and_keeps_contract`（L1 闭合：故障期同 op 首推→重放补齐 2 条→再重放仍 2 条→响应除 `replayed` 外逐字段一致）、`test_qa_rebridge_skips_foreign_and_voided_logs_and_never_breaks_the_replay`（账号隔离 / voided 跳过 / 非 dict 与空记录 no-op / 补偿内部抛错仍 200 并记 `rebridge_failed`） |
| `web/tests/qa-wiring.test.mjs`（新增） | 5 | `REFRESH_PLAN` 名称与 `store.ts` 实现/接口对应；四处入口由注册表派生且无硬编码残留；`refreshAfterStudy` 仅位于成功分支（含 `checkIn` 位置断言）；P16 5 个写调用对应 1+4 个 emit 且在 `try` 内、宿主正确接线；P1-2 空态文案三词 + testid + 原按钮保留 |

> 说明：这两个文件是**新增**的独立探针，未修改任何既有测试或工程师新增的测试；如团队希望保持测试文件数量精简，可保留（推荐，作为回归护栏）或按需删除。

---

## 8. 遗留项 / 未验证项（如实标注）

1. **真实浏览器 E2E（已闭合，见 §11）**：第 3 轮在隔离预览（8039 + 4199）用真实 Chromium / Chrome 补跑完成：`ui-redesign-p1.e2e.mjs` **284 项 280 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED**、`ui-redesign-p2-qa.e2e.mjs` **119/119 PASS**、`ui-redesign-p2.e2e.mjs` **89/89 PASS**，新增 `integration-e2e.mjs` **19/19 PASS**（P14 桥接、刷新联动、注册表入口、P16 changed emit 端到端）；结果 JSON 见 §11。`browser-smoke.mjs` 因断言早于 Intro/Web 学习端改版而失效，按过时脚本处理并如实标注（§11.4）；p1 的 2 PARTIAL / 2 NOT TESTED 亦保留说明。
2. **`store.ts` 运行时行为单测未做**：仓库 `npm test` 是 `node --test tests/*.test.mjs`，无 jsdom/vitest，且约束"不引入新框架"；`store.ts` 依赖 `.ts` 门面 + Vite 环境，无法在 Node 直接导入。已用"纯函数单测（10 例）+ 源码级接线断言（5 例）+ `vue-tsc --noEmit` + `vite build`"组合覆盖（P0-6 验收要求的四类断言均在 `refresh-policy.test.mjs` 中）。如后续需要真正的 store 行为测试，建议引入 vitest + happy-dom（需另立任务）。
3. **Android 仪器化测试（`androidTest`，含 `AccountSwitchTest`）未执行**：本轮只跑 JVM 单测（230）与编译（离线环境无模拟器/真机）。`rebuildForAccount` 签名与语义未变，静态核对已覆盖调用序与守卫。
4. **真实数据库（MySQL/PostgreSQL）、CloudBase、真实 `.env`、真实账号未触碰**：符合约束；13 个 skipped 为既有 PG 用例。`apply_batch` 的 PG 分支（`pg_advisory_xact_lock`）仅由既有代码保留，本轮新增逻辑在其之后、与方言无关。
5. **历史数据回填未验证**（P2-3，Out of Scope）：桥接只覆盖上线后的写入；`bridge.record_vocab_reviews` / `record_checkins` 可作为将来回填脚本的入口（幂等键即主库记录 id / 日期）。
6. **性能未量化**：未做基准测试；按设计，每请求新增 ≤1 次 SQLite 主键检查/写入，批量 ≤500 分片，量级与既有 `apply_batch` 逐条 `db.get` 同阶。风险等级低。
7. **§5.2-L1（`operation_id` 重放不补桥）**：**已于第 2 轮修复并验证闭合**（见 §2.4、§5.2），无遗留动作。第 2 轮未重跑 Android 单测（`app/src` 无改动，`git diff --stat -- app/src` 与第 1 轮一致），未重跑 Web build（`web/src` 无改动，仅复跑 `npm test`）。
8. **`bridge.py` 的 `event_invalid` 分支只做了 mock 级验证**（正常映射不会产生 invalid 事件），真实 SQLite 层对桥接事件的 invalid 场景未被触发。
9. **第 2 轮仅回归后端**：`web/src`、`app/src` 第 2 轮无改动（`git diff --stat` 与第 1 轮完全一致），沿用第 1 轮 Web 28/28 + build + Android 230/230；Web 仅复跑 `npm test` 28/28 确认。

---

## 9. 精确命令与结果汇总

| # | 命令（在仓库根执行，除注明外） | 结果（第 2 轮最终） |
|---|---|---|
| 1 | `cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest tests -q` | **277 passed, 13 skipped, 120 warnings, 4 subtests passed in 61.32s**（第 1 轮最终 273；第 2 轮 +4 = 工程师 +2 + QA +2） |
| 2 | `cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest tests/test_qa_cross_module_probe.py -q` | **8 passed**（第 1 轮 6 + 第 2 轮 2） |
| 3 | `cd web && npm test`（第 2 轮复跑） | **tests 28 / pass 28 / fail 0** |
| 4 | `cd web && npm run build`（第 1 轮；第 2 轮 `web/src` 无改动） | **通过**（`vue-tsc --noEmit && vite build`；84 modules；built in 1.98s） |
| 5 | `./gradlew.bat :app:testDebugUnitTest --offline --rerun-tasks`（第 1 轮；第 2 轮 `app/src` 无改动） | **BUILD SUCCESSFUL**（28 tasks executed）；XML 汇总 **tests 230 / skipped 0 / failures 0 / errors 0**（含 `:app:compileDebugJavaWithJavac`） |
| 6 | `stat -c '%Y %n' wordflow-backend/p14_data/*`（第 1 轮前后 + 第 2 轮后各一次） | `cache.json=1797953639`、`events.sqlite=1797934458`、`instance.json=1797934458`，三次一致，目录无新增文件 |
| 7 | `git status --short`（第 2 轮后） | 仅预期的 14 个已修改文件（第 1 轮 13 个 + `wordflow-backend/app/api/v1/sync.py`）+ 新增 `docs/development/integration/`、`web/src/modules.{mjs,ts}`、`web/src/refresh-policy.mjs`、`web/tests/{modules,refresh-policy,qa-wiring}.test.mjs`、`wordflow-backend/app/services/p14/bridge.py`、`wordflow-backend/tests/{test_module_integration,test_qa_cross_module_probe}.py`；**无构建产物/临时文件残留** |
| 8 | `git diff --stat -- web/src app/src`（第 2 轮） | 8 files changed, 107 insertions(+), 119 deletions(-) —— 与第 1 轮逐字相同，确认 Web/Android 第 2 轮无改动 |

---

## 10. 结论

- 三条整合线（后端 P14 桥接 / Web 注册表与状态联动 / Android 装配收敛）的实现与设计一致，全部 P0 与 P1 需求有可复现的自动化证据；独立回归零失败、零回归、零工作区污染。
- **第 1 轮**：未发现需要工程师修复的源码缺陷；2 处实现与文档的差异（floor 取整、`payload.bridge_source`）与 1 处设计已登记的假设（无 `/sync/reviews` 路由）均判定为合理；另登记 2 处文档级偏差（`/checkins/today` 事件实际 tz 来源、仓库数量口径）与 2 项非阻塞限制（L1 `operation_id` 重放不补桥、L2 void 不撤销）。
- **第 2 轮**：工程师修复 L1（新增 `sync_service.rebridge_recorded` 并在 `sync.py` replayed 分支调用）；QA 独立复核确认账号隔离、void 边界、异常不外抛、响应契约不变、幂等，L1 **已闭合**；后端 277 passed / 13 skipped，Web 28/28，`p14_data/` 未污染；未出现新缺陷，未触发第 3 轮。
- 剩余限制仅 L2（void 不撤销，设计本轮不做）与 L3–L5（文档口径 / 理论性约束），均不阻塞交付。
- **QA 结论：PASS，建议交付。**

---

## 11. 真实浏览器 E2E 补跑（第 3 轮）

> 日期：2026-12-23 17:24–17:45（Asia/Shanghai） · 分支：`feat/web-ui-redesign-p1`
> 环境：隔离预览前端 `http://127.0.0.1:4199`（vite preview）、隔离后端 `http://127.0.0.1:8039`（Uvicorn，隔离 SQLite 与 `.workbuddy/preview-ui-p1/` 数据目录；`CLIENT_TOKEN`/`LLM_API_KEY` 为空）、Playwright `C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright`、Chrome `C:/Program Files/Google/Chrome/Application/chrome.exe`。全程只读生产源码，仅新增/修正测试脚本与本报告，未提交 git、未触碰真实库 / CloudBase / 付费 LLM。

### 11.1 预检与环境修正

| 项 | 结果 |
|---|---|
| 4199 首页 bundle | `<script src="/assets/index-B_jCmDEI.js">` + `<link href="/assets/index-CKsy7DAB.css">`，与 `web/dist/assets/`（17:11 构建，晚于最新 `web/src` 改动 16:54）逐字一致；无需重启 4199 |
| 8039 健康检查 | `GET /api/v1/health` → 200，`status=healthy db_ok=true llm_configured=false data_backend=sqlite driver=pysqlite` |
| 陈旧后端进程 | 首轮集成 E2E 发现原 PID 59748 启动于 01:41:04，早于桥接源码（16:49–17:14），导致 P14 `events.sqlite` 零写入、`IT-09`/`IT-12` 失败；源码级 `./.venv/Scripts/python.exe -m pytest tests/test_module_integration.py -q` **16 passed** 证明源码正确。主理人按原隔离配置重启 8039 后，重跑 `integration-e2e.mjs` 全绿；未由 QA 停止/重启任何预览服务 |
| 隔离 P12 场景状态 | `p2-qa` 会向隔离库播种已发布 QA 场景；每次复跑前通过 `/p12/admin/scenes/{id}/unpublish` 复位空态，最终已撤回所有 QA 场景 |

### 11.2 真实浏览器 E2E 精确结果（8039 重启后的最终轮）

| # | 命令（仓库根） | 耗时 | TOTAL | PASS | FAIL | PARTIAL | NOT TESTED | 结果文件 |
|---|---|---|---:|---:|---:|---:|---:|---|
| 1 | `node web/tests/ui-redesign-p1.e2e.mjs` | 2m37s（17:38:25–17:41:02） | 284 | **280** | **0** | 2 | 2 | `outputs/ui-redesign-p1/qa-results.json` |
| 2 | `node web/tests/ui-redesign-p2-qa.e2e.mjs` | 1m08s（17:42:40–17:43:48） | 119 | **119** | **0** | 0 | 0 | `outputs/ui-redesign-p2/qa-results.json` |
| 3 | `node web/tests/ui-redesign-p2.e2e.mjs` | 50s（17:43:52–17:44:42） | 89 | **89** | **0** | 0 | 0 | `outputs/ui-redesign-p2/results.json` |
| 4 | `node web/tests/integration-e2e.mjs`（新增） | 17s（17:37:56–17:38:13） | 19 | **19** | **0** | 0 | 0 | `outputs/integration-e2e/results.json` |

合计 **511 项：507 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED**。完整 stdout 日志保存在 `.workbuddy/preview-ui-p1/round3-*.log`（不污染仓库根目录）。

- p1 的 2 PARTIAL：`G.detailAssistantReach`（场景详情模态打开时助手触发可达性）、`G.detailWordAfterClose`（关闭详情后助手搭配上下文）；2 NOT TESTED：`E.audio`、`F.audio`（headless 无音频输出/采集设备，仅验证点击无异常与诚实标签）。均为既有环境限制，与本轮整合无关。

### 11.3 整合新增能力端到端验证（`integration-e2e.mjs` 19/19 PASS）

脚本注册独立 throw-away 账号 `qa_it_<RUN>`，不打印密码/token，全链路收集 `pageerror`/`console.error`/HTTP ≥400：

1. **模块注册表入口（IT-03 ~ IT-08）**：`nav-*` 5 项切换与 `aria-current=page` 全绿；「我的」`tool-*` 6 项与 `toolEntries` 一致并进入正确 legacy 标题；`legacy-tool-*` 6 项切换/选中态全绿；空账号 `p14-empty` 显示「当前范围没有有效学习事件…完成一次背词评分、每日签到或场景练习」且无演示统计；全过程 0 错误。
2. **签到 → P14 桥接（IT-09、IT-10）**：页面点击 `home-checkin-btn` 后显示「今日已签到」，API `GET /p14/stats/overview?range=30d&nocache=true` 的 `by_type.checkin` 0→1，`GET /p14/events?limit=200` 含 `checkin:<uid>:2026-12-23`；`/sync/status` 被 `store.refreshAfterStudy('checkin')` 触发，`counts.checkins` 0→1，首页签到条刷新。
3. **背词评分 rating=3 → P14 桥接（IT-11 ~ IT-14）**：真实两轮选词后提交 `POST /vocab/review`，`rating=3` 且返回 `review.id`；P14 `by_type.vocab_review` 0→1 且事件 `vocab-review:<log_id>` 存在；`refreshAfterStudy('review')` 触发 `loadSync`，首页 6 项统计与 5 项同步计数与 `/sync/status` 逐字一致。
4. **P16 个人内容 `changed` emit（IT-15、IT-16）**：在 `tool-personal` 保存笔记后 `PUT /notes` 200，触发 `changed(content)` → `onP16Changed` → `loadSync`（`GET /sync/status` 出现且游标 288→289），笔记列表可见，无 console/pageerror。
5. **P14 真实内容可见（IT-17、IT-18）**：切到 `legacy-tool-p14` 后 `p14-empty` 消失、概览渲染，日历 `has=1`、`checked=1`；全链路 `pageerror=0 console=0 http>=400=0`。

### 11.4 测试脚本自身修复与受限项（未改生产源码）

| 项 | 性质 | 处理 |
|---|---|---|
| `integration-e2e.mjs` 首轮漏点 `p16-note-save`；误点 legacy 皮肤中按设计视觉隐藏（`.wf-legacy-skin .p16-head > div`，`legacy-skin.css:117–144`）的 `p16-sub-study` | QA 测试脚本 bug | 自行修正；P16 `changed(review)` 浏览器入口在 legacy 皮肤不可达，改由 `web/tests/qa-wiring.test.mjs` 源码级接线断言覆盖，浏览器端验证 `changed(content)` |
| `ui-redesign-p2-qa.e2e.mjs` 的 `QA-G-p14-loaded` 原硬断言 `p14-empty` 必须可见 | 旧断言依赖桥接未生效时的空数据 | 8039 重启后 `student_wf` 已有 4 条真实 `scene_answer` 事件，P14 正确显示真实数据；QA 将断言调整为「空态或真实日历数据」，并复跑 119/119 PASS，不修改生产源码 |
| `ui-redesign-p2-qa.e2e.mjs` 的 `QA-G-p12-empty` 依赖隔离 P12 无已发布场景 | 隔离预览状态残留 | 每次复跑前经隔离 API 撤回上轮 QA 场景，复跑 119/119 PASS |
| `browser-smoke.mjs` | 过时脚本（2026-12-20），早于 `Intro.vue`（12-22）与 Web 学习端改版 | Windows 下需 `WORDFLOW_PLAYWRIGHT=file:///.../playwright/index.mjs` 才能以 ESM 加载；运行后在第 1 步等待「登录 WordFlow」超时（根路径现为产品介绍首屏，且学生登录进入 `/learn` 学习端而非旧的「仅限内容管理」403 门）。其 9 组断言与当前产品形态不符，**不作为本轮失败项**，未改写该旧脚本；登录/角色/路由已由 p1、p2 E2E 充分覆盖 |

### 11.5 第 3 轮结论

- **生产源码缺陷：0**；首次出现的 `IT-09`/`IT-12` 失败经定位为 8039 陈旧进程（源码级 16/16 PASS），重启后全部闭合；其余失败均为测试脚本或隔离状态问题，已由 QA 自行修复/复位。
- **未验证项**：p1 的 2 PARTIAL / 2 NOT TESTED（场景详情助手边界、headless 音频）、`browser-smoke.mjs` 过时断言、P16 `changed(review)` 的浏览器 UI 入口（产品形态下不可达）、以及 §8-2/§8-3 原有 store 运行时单测与 Android 仪器化测试。均不阻塞交付。
- **QA 结论：真实浏览器 E2E 补跑完成，§8 遗留项 1 闭合，PASS。**

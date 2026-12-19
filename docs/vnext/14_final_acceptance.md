# 最终验收报告（WF-VNEXT 本轮）

- 日期：2026-12-09
- 本轮定位：**在无外网、无 LLM 凭证、无真机的环境里，把能真实验证的部分做实，并把不能做的如实标死。**
- 一句话结论：**FSRS 算法标准化与版本追溯、主题对比度治理、Room v13 迁移** 三项从「口头的 PARTIAL」变成了「有可复核证据的 PASS」；词库/题库/AI/语音/学习计划仍是开放缺口，项目**不是完整发布候选**。

---

## 1. 开发总结

### 新增

1. **`Fsrs45Core`**：把 FSRS-4.5 的 17 个权重、遗忘曲线、难度更新、稳定度增长/衰减、间隔投影集中到一个无 Android 依赖的纯函数类。此前这些公式与产品短步长混在 `FsrsScheduler` 一个类里，无法区分「算错了」和「产品策略不同」。
2. **每条复习记录的算法版本**：`review_log.algorithm_version`（Room v13）。历史行回填 `legacy.wordflow.v0`，新行写 `fsrs-4.5.wordflow.1`，因此不会再出现「这条日志是哪个算法算的」说不清的情况。
3. **独立 FSRS 参考实现 + 6000 步 golden 向量**：`tools/fsrs45_reference/reference_fsrs45.py` 按规范独立转写，生成 1000 条固定种子序列。
4. **`FsrsDifferentialTest`**：逐步比对 R / D / S / 间隔，容差 D 1e-9、S/R 相对 1e-9、间隔要求完全相等。
5. **`ThemeContrastTest`**：直接解析真实 `theme_palettes.xml` 的 WCAG 守卫，8 主题 × 13 对。
6. **`tools/theme_contrast/audit.py`**：对比度审计 + 保色相自动求解改色工具。

### 完善

| 项 | 改动 |
|---|---|
| FSRS 间隔上限 | 新增 `MAX_INTERVAL_DAYS = 36500`，原实现无上限 |
| FSRS 数值语义 | `nextInterval` 从「返回 double 天数」改为「返回 long 天数并 clamp」 |
| 产品短步长 | 1min / 5min / 10min / 毕业 ×1.5 显式命名成常量，与上游公式分层 |
| 主题对比度 | 37 个 token 改色（只调 HSL 明度，保色相），41 个不达标组合 → 0 |
| Room | v12 → v13，新增 1 列 + 历史回填，矩阵测试扩到 12 条路径 |
| 发音反馈 | `TtsHelper` 改为返回成功与否 + 检查 `LANG_MISSING_DATA/LANG_NOT_SUPPORTED`；详情页失败时明确提示，不再「点了没反应」 |

### 关闭的旧缺陷

| 缺陷 | 状态 |
|---|---|
| 「FSRS 未与上游标准版本对齐」 | 公式层已对齐并有差分证据；上游二进制对齐仍 BLOCKED |
| 「主题文字对比度不足（2.43:1 / 2.53:1）」 | 已修复，实测最差 4.50:1，且有测试防回归 |
| 「复习记录无法追溯算法版本」 | 已修复（v13） |
| 「Lint 警告未分类」 | 已分类，并修掉 `DefaultLocale`（真 bug）与 `SmallSp`（可访问性） |
| 「仪器测试对环境动画缩放有隐式依赖」 | 已修复：测试内固定并还原 `animator_duration_scale` |
| 「v1 升级测试与 v12 矩阵 fixture 未跟上版本」 | 已修复 |
| 「发音按钮失败时静默无反馈」 | 已修复（设备 `tts_default_synth=null` 属高风险场景） |

### 本轮修掉的 3 个真实测试失败（不是放宽标准）

1. `upgradesVersionOneWithoutLosingSettings`：迁移链缺 `MIGRATION_12_13` → 补齐，期望版本改 13。
2. `opensThroughAppBuilderAndPreservesData[v12 to v13]`：fixture 给 v12 塞了过期 `total_words=500`，而 v12 已自带正确计数 → 仅对 <v12 使用过期值。
3. `destroyingHomeDuringPulseDoesNotCrash...`：设备 `animator_duration_scale=0` 导致脉冲瞬间完成 → 测试内固定为 1 并在结束后还原（不是加 `@Ignore`）。

---

## 2. 功能完成矩阵（P0–P10）

| 阶段 | 结论 | 关键证据 |
|---|---|---|
| P0 审计与基线 | **PASS** | `01_development_matrix.md`；确认非 Git 工作树、无外网、无凭证 |
| P1 真实词库 | **FAIL** | 10 词 / 6 包 / 22 关联；来源字段缺失（`04_vocabulary_data_audit.md`） |
| P2 题库与考试 | **FAIL** | 2 套示例 / 3 题 / 0 音频；来源枚举缺 3 类（`05_exam_resource_audit.md`） |
| P3 FSRS | **PARTIAL（公式+版本 PASS，上游对齐 BLOCKED）** | 1000 序列 / 6000 步 / 0 差异；Room v13（`06_fsrs_compatibility_report.md`） |
| P4 真实 AI | **BLOCKED** | 无凭证，未调用 |
| P5 语音 | **PARTIAL** | TTS 实测绑定成功（`voice/tts-bind-and-voice-data.log`）；录音/ASR 无实现（`08_voice_validation_report.md`） |
| P6 学习计划联动 | **PARTIAL** | `learning_plan` 单行表 + 首页计数卡；缺任务实体/调整原因/历史语义（`09_learning_closed_loop_report.md`） |
| P7 主题与 UI | **PARTIAL** | 8 主题保留、对比度 PASS；TalkBack/字体缩放/矩阵截图未做（`10_ui_accessibility_report.md`） |
| P8 数据安全/恢复 | **PARTIAL** | v13 迁移 PASS；跨设备合并未实现；原始 v8 BLOCKED |
| P9 工程质量 | **PASS（Lint）/ PARTIAL（性能）** | 0 error、360 warning 已分类（`12_performance_report.md`） |
| P10 十二条闭环 | **FAIL** | 见下表 |

---

## 3. 真实资源统计（不是目标值）

| 指标 | 实际 |
|---|---:|
| 不同单词 | **10** |
| 词包 | **6** |
| 词包关联 | **22** |
| 有效义项 | **13** |
| 双语例句 | **13** |
| 完整试卷 | **2**（结构示例） |
| 总题目 | **3** |
| 已核实授权官方真题 | **0** |
| 公开授权练习 | **0** |
| 原创模拟题 | **0** |
| 可用音频 | **0** |

---

## 4. 测试结果

| 项目 | 通过 | 失败 | 跳过 | 阻塞 | 证据 |
|---|---:|---:|---:|---:|---|
| Android JVM 单元测试 | **24** | 0 | 0 | 0 | `evidence/WF-VNEXT/android/TEST-*.xml` |
| 其中 FSRS 差分 | 4（6000 步） | 0 | 0 | 0 | `evidence/WF-VNEXT/fsrs/` |
| 其中主题对比度 | 1（104 对） | 0 | 0 | 0 | `evidence/WF-VNEXT/ui/` |
| Android 仪器测试 | **38** | 0 | 9 | 0 | `evidence/WF-VNEXT/android/instrumented-full-suite.xml` |
| Room 迁移 v1–v12 → v13 | **12** | 0 | 0 | 0 | 同上（12 条参数化用例） |
| Android Lint | 0 error | 0 | — | — | 360 warning（已分类） |
| FastAPI pytest | **20** | 0 | 0 | 0 | `evidence/WF-VNEXT/backend/pytest.txt` |
| API 契约测试 | 包含在 pytest 内 | — | — | — | — |
| UI 主题矩阵（8×25） | — | — | — | **BLOCKED** | 需 disposable Android user；模拟器仅有 owner 用户 |
| 真实 AI 测试 | — | — | — | **BLOCKED** | 无凭证 |
| 真实语音测试 | — | — | — | **BLOCKED** | 无麦克风 |
| 十二条业务闭环 | 见 §5 | — | — | — | — |

> 9 项跳过全部有明确原因（8 项主题矩阵需 `-e themeMatrix true` 且非系统用户；1 项通知测试因 `POST_NOTIFICATIONS` 未授予）。另 1 项通知测试在最后一次运行中因权限已授予而真实通过，**不是**用跳过掩盖失败。

---

## 5. 十二条业务闭环

| 编号 | 场景 | 结论 | 说明 |
|---|---|---|---|
| E2E-01 | 新用户初始化 | PARTIAL | 首启建库 + 种子 + 主题持久化已被 `ThemeSettingsRestoreDefaultTest` 覆盖；「设置目标 → 生成计划 → 首次学习」无端到端用例 |
| E2E-02 | 单词学习 | PARTIAL | `ReviewPersistenceTest` 覆盖学习/评分/持久化；**发音无法验证（0 音频）** |
| E2E-03 | 到期复习 + 撤销 | **PASS** | `undoRestoresPriorCardAndReleasesDailySlotAfterSyncAcknowledgement`：撤销后卡片状态与每日名额都回退 |
| E2E-04 | 词汇资源导入 | PARTIAL | `importsLargeCsvAndFindsEnglishOrChineseAcrossPages` 覆盖导入 + 去重 + 中英检索；缺导入预览 UI 与导入报告 |
| E2E-05 | 完整模考 | PARTIAL | `randomSessionRestoresExactQuestionsAnswersAndTimer` 覆盖答案/计时恢复；**未覆盖进程被系统杀死** |
| E2E-06 | 逐题练习与错题 | PARTIAL | `practiceDraftResumesByIdAndKeepsMockCompletionSeparate` 覆盖练习/模考隔离；错题→专项练习未打通 |
| E2E-07 | AI 语境分析 | **BLOCKED** | 无真实模型 |
| E2E-08 | 写作与翻译 | **MOCK_ONLY** | 有 `ai_practice_record` 落库与 UI，但无真实模型反馈 |
| E2E-09 | 语音与口语 | **BLOCKED** | TTS 侧已实测（引擎绑定 + en-us 语音包）；录音、ASR、跟读评分无实现，无真机麦克风 |
| E2E-10 | 动态学习计划 | **PARTIAL** | 有目标/配额配置与首页「今日新词/待复习」计数；无每日多类型任务、无调整原因、改目标即覆盖历史 |
| E2E-11 | 备份与恢复 | **PASS** | `backupRoundTripIncludesReviewedWordsAndPreservesConnectionSettings`：学习记录往返、连接设置隔离 |
| E2E-12 | 学习诊断与计划优化 | **NOT_IMPLEMENTED** | — |

---

## 6. 文件变更清单

### 新增

```
app/src/main/java/com/myapp/myapplication/core/fsrs/Fsrs45Core.java
app/src/test/java/com/myapp/myapplication/FsrsDifferentialTest.java
app/src/test/resources/fsrs45_vectors.json                  (529 KB)
app/src/test/java/com/myapp/myapplication/ThemeContrastTest.java
app/schemas/com.myapp.myapplication.data.local.db.AppDatabase/13.json
tools/fsrs45_reference/reference_fsrs45.py
tools/theme_contrast/audit.py
docs/vnext/01_development_matrix.md
docs/vnext/02_architecture_changes.md
docs/vnext/03_resource_license_audit.md
docs/vnext/04_vocabulary_data_audit.md
docs/vnext/05_exam_resource_audit.md
docs/vnext/06_fsrs_compatibility_report.md
docs/vnext/07_ai_integration_report.md
docs/vnext/08_voice_validation_report.md
docs/vnext/09_learning_closed_loop_report.md
docs/vnext/10_ui_accessibility_report.md
docs/vnext/11_security_backup_report.md
docs/vnext/12_performance_report.md
docs/vnext/13_release_gate_report.md
docs/vnext/14_final_acceptance.md
evidence/WF-VNEXT/{android,backend,database,fsrs,ui,voice}/*
```

### 修改

```
core/fsrs/FsrsScheduler.java            公式委托 + 版本常量 + 间隔上限
data/local/entity/ReviewLogEntity.java  新增 algorithm_version（旧构造器标 @Ignore）
data/local/db/AppDatabase.java          version 13 + MIGRATION_12_13
data/repository/ReviewRepository.java   写入算法版本
data/repository/AIRepository.java       toLowerCase(Locale.ROOT)
core/utils/TtsHelper.java               返回值 + 语言包检查 + isUnavailable()
ui/vocabulary/WordDetailActivity.java   speakOrExplain() 失败提示
res/values/strings.xml                  tts_unavailable / tts_not_ready
res/values/theme_palettes.xml           37 个 token 改色
res/layout/{activity_checkin_calendar,fragment_profile,item_checkin_day,item_theme_card}.xml  10sp→11sp
androidTest/.../RoomUpgradeMatrixTest.java      v13 + 12 条路径 + fixture 修正
androidTest/.../ReviewPersistenceTest.java      迁移链补 12_13
androidTest/.../HomeFragmentAnimationTest.java  固定/还原动画缩放
```

### 删除

无。

### 数据模型 / 数据库 / API / 权限 / 依赖

| 项 | 变化 |
|---|---|
| 数据模型 | `review_log` 新增可空列 `algorithm_version TEXT` |
| 数据库版本 | Room 12 → **13**（非 destructive） |
| API | 无变化 |
| 权限 | 无变化 |
| 新增依赖 | **无**（差分测试用仓库已有的 Gson；Python 工具零依赖） |

---

## 7. 发布门禁

见 `13_release_gate_report.md`。摘要：**PASS 4 / PARTIAL 5 / FAIL 3 / BLOCKED 2 / NOT_IMPLEMENTED 0**（G01–G14 共 14 项，逐项重算已修正上一版计数笔误）。

未关闭的关键门禁：G03（词库）、G04（题库）、G06（AI）、G07（语音）、G08（计划联动，已降为 PARTIAL）、G12（业务闭环）。

---

## 8. 剩余问题与下一步

### 必须由用户提供的

1. **LLM 凭证**：`wordflow-backend/.env` 按 `.env.example` 填 base_url / model / api_key（只放服务端），才能关闭 G06。
2. **网络**：用于 `pip install fsrs`（关闭 G05 上游对齐）与引入开放授权词库（G03）。
3. **真机**：用于麦克风/ASR/TTS 链路（G07）。
4. **一次性 Android 用户**（或允许我在模拟器上创建 secondary user）：用于重跑 8×25 主题矩阵（G09）。

### 建议的下一步顺序

1. 恢复网络后先做 **G05 收尾**（用 py-fsrs 重新生成向量，替换现有 JSON，跑同一套差分测试）——成本最低、收益最直接。
2. 再做 **P2 来源枚举 + 一套 12–20 题原创模拟卷**（`ORIGINAL_MOCK`），把考试链路从「3 题」变成可验收。
3. 然后 **P1 词库**：先补 `word.source/license/data_version`（Room v14），再接合法数据源。
4. **P6 学习计划**是唯一能让各模块真正联动的东西，但它依赖 P1/P2 的真实数据，不宜先做。
5. 最后补 **E2E 自动化**（尤其进程被杀后的续答、跨设备 JSON 合并）。

### 明确没有做的

- 没有伪造任何词库、试卷、AI 回复、语音识别结果、截图或测试日志。
- 没有把 `MOCK_ONLY` / `BLOCKED` 标成 `PASS`。
- 没有删除失败测试、没有放宽既有断言容差、没有使用 Lint baseline 或全局抑制。

---

## 9. 最终结论

**部分通过，需要继续完善。**

理由：本轮真正关闭了 FSRS 标准化（公式层）、算法版本追溯、主题对比度、Room 迁移四类硬骨头，并留下可复跑的测试与工具；但词库规模、题库内容、真实 AI、真实语音、学习计划联动、业务闭环这六项没有任何一项达到 PASS。项目当前适合作为**受限的算法与体验演示版**，不适合作为「可支撑长期英语学习」的发布候选。

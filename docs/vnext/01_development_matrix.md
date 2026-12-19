# WordFlow AI VNext — 开发与验收矩阵（P0 基线）

- 生成时间：2026-12-09
- 工作目录：`C:/Users/wdx/AndroidStudioProjects/MyApplication2`
- 代码基线：Android `versionCode 1 / versionName 1.0.0`，Room **v13**，后端 Alembic head `0003`
- 环境事实（本轮实测）：
  - 本目录**不是 Git 工作树**（`git status` 返回 `not a git repository`），因此「历史提交 / 历史 APK / 原始 v8 schema」类验收只能 BLOCKED。
  - 外网不可达（`curl https://pypi.org` 返回 000，`raw.githubusercontent.com` 连接失败），无法 `pip install fsrs`、无法下载 ECDICT / 开放词典数据。
  - 无真实 LLM 凭证（`wordflow-backend/.env` 不存在，仅有 `.env.example`）。
  - 模拟器 `Medium_Phone`（API 37）可用；本轮开始时 adb 已卡死（`adb shell` 超时、`Unknown API Level`），已强制重启模拟器后恢复。

> 本矩阵只记录**本轮实际核对过的代码与实测结果**，不沿用历史报告的结论。

## 0. 本轮环境阻塞清单（影响验收口径）

| 编号 | 阻塞 | 证据 | 影响阶段 |
|---|---|---|---|
| B-01 | 无外网 | `curl` 返回 000 | P1 真实词库、P3 上游 py-fsrs 数值对齐、P9 依赖升级 |
| B-02 | 无真实 LLM 凭证 | 仅有 `.env.example` | P4 真实 AI 调用、E2E-07/08/09 |
| B-03 | 无 Git 历史 | `git status` 失败 | P8.5 原始 Room v8 |
| B-04 | 无真机、模拟器无麦克风输入 | 仅 `emulator-5554` | P5 真实语音链路、E2E-09 |
| B-05 | 无官方授权真题 | 仓库内无授权材料 | P2 VERIFIED_OFFICIAL |

## 1. 需求追踪矩阵

| 编号 | 需求 | 本轮实现状态 | 本轮证据 | 结论 |
|---|---|---|---|---|
| P1.1 | 真实词库规模（CET4/6、考研、雅思…） | 预置仍为 10 词 / 6 词包；**未扩充**（无合法数据源） | `04_vocabulary_data_audit.md` | BLOCKED |
| P1.2 | 统一词条数据模型 | 已有 `word / word_sense / word_example / pack_word` 多义项模型（同词不同词性不覆盖） | `13.json` 中 4 张表结构 | PARTIAL（缺词根/词频/来源授权字段落地） |
| P1.3 | 可重复导入工具（JSON/CSV/TXT、去重、事务、回滚） | 已有 `VocabularyImport` + `ExamRepository.importPaper` 路径，未新增 | 代码审查 | PARTIAL |
| P1.4 | 词库管理界面（分页、真实数量、来源） | 词包数量由 `refreshPackSize` 按真实关联更新 | `MIGRATION_11_12` | PARTIAL |
| P2.1 | 试卷来源分类（6 类） | 仅 `OFFICIAL_PAST_PAPER / AI_PRACTICE / USER_IMPORTED` 三种；缺 `ORIGINAL_MOCK`、`OPEN_LICENSED`、`STRUCTURAL_DEMO` | `ExamPaperEntity.java:35`、`ExamRepository.java:476` | PARTIAL |
| P2.3 | 标准试卷 JSON Schema + 导入校验 | 存在 `PaperPayload/SectionPayload/QuestionPayload` DTO 与导入校验 | `ExamDtos.java` | PARTIAL |
| P2.6 | 全真模考（计时、暂存、续答、防重复交卷） | 已有实现，本轮回归通过 | 仪器测试 | PASS（回归） |
| P2.7 | 逐题练习与模考记录独立 | 已有实现，本轮回归通过 | 仪器测试 | PASS（回归） |
| P2.8 | 听力音频链路 | 无任何音频资源（`audio refs: 1` 仅为字段名） | `05_exam_resource_audit.md` | NOT_IMPLEMENTED |
| P3.1 | FSRS 上游版本对齐 | **本轮完成**：公式抽出 `Fsrs45Core`，参数锁定 FSRS-4.5 w0..w16 | `06_fsrs_compatibility_report.md` | PASS（公式层） |
| P3.2 | 算法版本化与可追溯 | **本轮完成**：Room v13 新增 `review_log.algorithm_version`，历史行回填 `legacy.wordflow.v0` | `13.json`、`MIGRATION_12_13` | PASS |
| P3.5 | 独立差分测试（≥1000 序列） | **本轮完成**：1000 序列 / 6000 步，与独立 Python 参考实现零差异 | `FsrsDifferentialTest`、`evidence/WF-VNEXT/fsrs/` | PASS（对独立参考实现） |
| P4 | 真实 AI 调用 | 未调用，无法调用 | 无凭证 | BLOCKED |
| P5 | 真实语音链路 | 仅 `TtsHelper` + `SpeechRecognizer` 封装，模拟器无麦克风 | 代码审查 | BLOCKED |
| P6 | 个性化学习计划/跨模块联动 | 未实现（本轮未触及） | — | NOT_IMPLEMENTED |
| P7.1 | 八套主题保留 | 8 套全部保留（tech/light/forest/sakura/mono/ink/paper/dream），本轮只改色值不改结构 | `theme_palettes.xml` | PASS |
| P7.2 | 对比度可访问性 | **本轮完成**：41 个不达标组合修复为 0，新增离线守卫测试 | `10_ui_accessibility_report.md` | PASS（对比度子项） |
| P7.2 | TalkBack / 焦点顺序 / 字体缩放 | 未验证 | — | NOT_IMPLEMENTED |
| P8.1 | 系统备份静态规则 | 已有 `data_extraction_rules.xml` / `backup_rules.xml`，本轮未做运行时验证 | — | MOCK_ONLY |
| P8.4 | 跨设备 JSON 合并与冲突处理 | 未实现 | — | NOT_IMPLEMENTED |
| P8.5 | 原始 Room v8 | 缺失，且无 Git 可追 | `schemas/` 无 `8.json` | BLOCKED |
| P8.6 | Alembic（SQLite） | 20 项后端测试通过（含接管/重复启动/未知结构拒绝） | `evidence/WF-VNEXT/backend/pytest.txt` | PASS（SQLite） |
| P9.1 | 学习提醒 | 已有 `CheckInReminderWorker` + 仪器测试 | 仪器测试 | PASS（回归） |
| P9.3 | Lint 分类治理 | **本轮完成**：367 警告分类，0 安全类 / 0 阻塞 | `12_performance_report.md` | PASS（分类） |
| P10 | 12 条业务闭环 | 仅 E2E-02/03/05/06/11 有部分仪器/手动证据，其余无 | `14_final_acceptance.md` | PARTIAL |

## 2. 本轮实际改动清单

| 文件 | 类型 | 说明 |
|---|---|---|
| `app/src/main/java/.../core/fsrs/Fsrs45Core.java` | 新增 | FSRS-4.5 公式与参数的唯一来源，纯 JVM 无 Android 依赖 |
| `app/src/main/java/.../core/fsrs/FsrsScheduler.java` | 重写 | 委托上游层；产品层短步长显式命名；暴露 `ALGORITHM_VERSION` |
| `app/src/main/java/.../data/local/entity/ReviewLogEntity.java` | 修改 | 新增 `algorithm_version` 列，保留 `@Ignore` 旧构造器 |
| `app/src/main/java/.../data/local/db/AppDatabase.java` | 修改 | v13 + `MIGRATION_12_13`（新增列 + 历史行回填） |
| `app/src/main/java/.../data/repository/ReviewRepository.java` | 修改 | 每次评分写入算法版本 |
| `app/src/androidTest/.../RoomUpgradeMatrixTest.java` | 修改 | 矩阵扩到 v1–v12 → v13（12 条路径） |
| `app/src/test/java/.../FsrsDifferentialTest.java` | 新增 | 1000 序列差分 + 不变量 + 同日/逾期覆盖 |
| `app/src/test/resources/fsrs45_vectors.json` | 新增 | 独立参考实现生成的 6000 步 golden 向量（529 KB） |
| `app/src/test/java/.../ThemeContrastTest.java` | 新增 | 解析真实 palette XML 的 WCAG 守卫（104 对） |
| `app/src/main/res/values/theme_palettes.xml` | 修改 | 37 个 token 调色，41 个不达标组合归零 |
| `tools/fsrs45_reference/reference_fsrs45.py` | 新增 | 独立 FSRS-4.5 参考实现 + 向量生成器 |
| `tools/theme_contrast/audit.py` | 新增 | 对比度审计/自动修复工具（保持色相） |
| `app/schemas/.../13.json` | 新增 | Room v13 导出 schema |

## 3. 未做（明确不做，避免伪造）

- 没有伪造任何词库、试卷、AI 回复、语音识别结果或测试日志。
- 没有把 `MOCK_ONLY`（后端 mock AI、静态备份规则）标为 PASS。
- 没有删除任何失败测试，也没有放宽既有断言的容差。

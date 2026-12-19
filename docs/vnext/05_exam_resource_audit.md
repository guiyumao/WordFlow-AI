# 考试题库资源审计（P2）

- 日期：2026-12-09
- 来源：`ExamSeedData.java`、`ExamPaperEntity`、`ExamRepository`

## 1. 实测数量

| 指标 | 数量 |
|---|---:|
| 试卷 | **2** |
| 模块（section） | 2（每卷 1 个 READING 模块） |
| 题目 | **3** |
| 已核实授权的官方真题 | **0** |
| 公开授权练习 | **0** |
| 原创模拟题（ORIGINAL_MOCK） | **0** |
| 结构示例（`AI_PRACTICE`） | 2 套 / 3 题 |
| 音频资源 | **0** |
| 主观题（写作/翻译） | **0** |
| 多题型覆盖 | 仅 `SINGLE_CHOICE` |

明细：

| 试卷 ID | 考试体系 | 时长 | 总分 | 题数 | 答案状态 |
|---|---|---:|---:|---:|---|
| `sample-ky1-2025` | KAOYAN_1 | 180 | 100 | 2 | `PRACTICE_KEY` |
| `sample-cet4-2025` | CET4 | 125 | 710 | 1 | `PRACTICE_KEY` |

## 2. 来源标签合规性

- 两套卷标题都显式写「结构示例练习卷（AI 模拟结构）」，`sourceType = AI_PRACTICE`，**没有**冒充官方真题。这一点是合规的。
- 但 `AI_PRACTICE` 与需求定义的 6 类（`VERIFIED_OFFICIAL` / `OPEN_LICENSED` / `USER_IMPORTED` / `ORIGINAL_MOCK` / `AI_GENERATED` / `STRUCTURAL_DEMO`）不一致。语义上现有的两套卷更接近 `STRUCTURAL_DEMO`，而非 AI 生成题（内容是手写的）。
- 已存在把 `PRACTICE_KEY` 答案降级为「未核实」的保护逻辑（`ExamRepository:300`），这部分是对的，本轮未改动。

## 3. 考试体系适配（P2.2）

| 体系 | 结构配置 | 状态 |
|---|---|---|
| CET-4 | 硬编码 1 个 reading 模块 / 125 分钟 / 710 分 | PARTIAL（有，但未版本化） |
| KAOYAN_1 | 硬编码 1 个模块 / 180 分钟 / 100 分 | PARTIAL |
| CET-6 / 考研二 / 高考 / 雅思 / 托福 | 无试卷实例 | NOT_IMPLEMENTED |
| 结构版本化（同一考试不同年份结构差异） | 无版本字段 | NOT_IMPLEMENTED |

## 4. 听力（P2.8）

`audioUrl` 字段存在但**没有任何音频文件**，也没有播放器资源释放、音频焦点、播放次数限制的实现证据。P2.8 判 **NOT_IMPLEMENTED**。

## 5. 本轮回归（已有的考试能力）

以下能力**本轮只做回归，未重写**：

| 能力 | 证据 |
|---|---|
| 独立试卷详情页 | `ThemePageMatrixTest` 覆盖试卷详情页 inflate；`ExamAndBackupTest` 覆盖进入详情与模考 |
| 限时模考 + 暂存 + 续答 | `ExamAndBackupTest`（本轮 47 项仪器测试中通过） |
| 逐题练习与模考记录独立 | `ExamAndBackupTest` |
| 交卷历史 | `ExamAndBackupTest` |
| 评分 | 客观题按 `correctAnswer` 比对；主观题为 `subjective_ai_est_score`，标记为参考估分 |

## 6. 结论

| 验收项 | 结论 |
|---|---|
| 至少一套包含多题型的真实/合法原创完整卷 | FAIL（只有 3 道单选示例） |
| 标准 JSON 试卷可完整导入 | PARTIAL（有 DTO + 校验，缺独立 schema 文件与导入预览 UI） |
| 音频播放链路经测试 | NOT_IMPLEMENTED |
| 计时/暂存/续答/评分正确 | PASS（回归） |
| 模考与练习数据独立 | PASS（回归） |
| 来源与授权状态准确 | PARTIAL（没有冒充官方，但枚举不完整） |
| 错题进入后续学习流程 | PARTIAL（错题可入库并可重练，未联动到学习计划） |

## 7. 下一步建议（按风险排序）

1. 先补 `ORIGINAL_MOCK` / `STRUCTURAL_DEMO` 枚举与 `normalizeAnswerStatus` 的分支，再把现有 2 套卷重标为 `STRUCTURAL_DEMO`（不需改内容，只需改标签与其答案可信度映射）。
2. 手写 1 套 12–20 题的原创模拟卷（`ORIGINAL_MOCK`，答案由作者核实），覆盖「仔细阅读 + 完形 + 翻译」，用于验证多题型评分与答题卡。
3. 听力需要真实音频，建议先用自有录制的示例音频（CC0/自有版权），不要用来源不明的真题音频。

# 试卷导入格式（schema_version = 1）

一个 JSON 文件可以包含一套或多套试卷。解析器见
`app/src/main/java/com/myapp/myapplication/core/exam/ExamPaperImport.java`，
写入逻辑见 `ExamRepository#importPapers`。

## 顶层字段

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `schema_version` | int | 是 | 必须是 `1`。缺失或不匹配直接拒绝整个文件。 |
| `source_type` | string | 是 | 只允许 `USER_IMPORTED`、`OPEN_LICENSED`、`ORIGINAL_MOCK`。 |
| `source` | string | 否 | 内容提供方名称。 |
| `source_url` | string | 否 | 来源链接。 |
| `license` | string | 条件必填 | `OPEN_LICENSED` 必须填写；其他类型缺失时记一条警告。 |
| `data_version` | string | 否 | 内容版本，例如 `2026-12-01`。 |
| `papers` | array | 是 | 至少一套试卷，否则整个文件被拒绝。 |

**`source_type` 为什么被限制得这么死？** 因为 `VERIFIED_OFFICIAL` 是应用里唯一能解锁
`OFFICIAL_VERIFIED` 答案状态的取值。如果允许导入文件自己声明它，任何文本文件都能伪装成
官方答案。导入的答案一律被写成 `PRACTICE_KEY`。

## 试卷字段

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `id` | string | 是 | 全局唯一。**已存在同 id 试卷时本次跳过**，不会覆盖做题记录。 |
| `system_id` | string | 是 | `CET4` / `CET6` / `KAOYAN_1` / `KAOYAN_2`。 |
| `year` `month` `paper_no` | int | 否 | 元信息。 |
| `title` | string | 是 | 建议写明「原创」「缩编」与实际题量。 |
| `duration_min` | int | 否 | 缺失时按 60 分钟处理并记一条警告。 |
| `total_score` | double | 否 | 缺失时按 0 处理（不影响作答）。 |
| `sections` | array | 是 | 至少一个包含有效题目的章节。 |

## 章节字段

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `id` | string | 否 | 缺失时按 `{paperId}-s{n}` 生成。 |
| `section_type` | string | 否 | 默认 `READING`。 |
| `title` | string | 否 | 章节标题。 |
| `section_order` | int | 否 | 默认按出现顺序。 |
| `time_limit_min` | int | 否 | 建议时长。 |
| `passage_text` | string | 否 | 阅读篇章原文。 |
| `questions` | array | 是 | 为空时该章节被跳过并记一条问题。 |

## 题目字段

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `id` | string | 是 | 同一套试卷内唯一，跨试卷也要唯一（错题本按它关联）。 |
| `question_no` | int | 否 | 默认按出现顺序。 |
| `question_type` | string | 否 | 目前只支持 `SINGLE_CHOICE`，其他题型会被跳过。 |
| `stem` | string | 是 | 题干。 |
| `score` | double | 否 | 分值。 |
| `options` | string[4] | 是 | 必须恰好 4 个且非空。没有 `A. ` 前缀时按顺序自动补。 |
| `correct_answer` | string | 是 | `A`/`B`/`C`/`D`（大小写均可，多余字符会被截断）。 |
| `official_analysis` | string | 否 | 解析。 |

## 被拒绝的情况（会写进导入报告，不会静默丢弃）

1. `schema_version` 缺失或不是 1；
2. `source_type` 不在允许列表（含 `VERIFIED_OFFICIAL`、`AI_GENERATED`）；
3. `OPEN_LICENSED` 但没有 `license`；
4. 题目选项不是 4 个、存在空选项；
5. `correct_answer` 不是 A/B/C/D；
6. 文件内试卷 `id` 重复；
7. 数据库中已存在同 `id` 试卷；
8. 试卷没有任何有效题目。

## 示例

见 `resources/exams/examples/user-cet4-sample.json`，该文件会被
`ExamPaperImportExampleTest` 实际解析，确保文档与代码不会脱节。

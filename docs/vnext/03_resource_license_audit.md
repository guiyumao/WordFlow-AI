# 资源授权审计（P1.1 / P2.1 前置）

- 日期：2026-12-09
- 结论：**仓库内不存在任何第三方词库或试卷数据**，因此当前不存在授权风险，但也意味着内容规模无法支撑真实学习。本轮**没有**下载或内嵌任何外部数据（无外网）。

## 1. 现有资源来源

| 资源 | 位置 | 来源 | 授权状态 |
|---|---|---|---|
| 10 个单词、13 条义项、13 条双语例句 | `app/src/main/java/.../db/VocabularySeedData.java` | 项目内手写 | 自有内容（无第三方授权需求） |
| 6 个词包 | 同上 | 项目内手写 | 自有 |
| 22 条词包关联 | 同上 | 项目内手写 | 自有 |
| 2 套结构示例卷、3 道题 | `app/src/main/java/.../db/ExamSeedData.java` | 项目内手写，标记 `AI_PRACTICE` | 自有 |
| 音频 | 无 | — | — |
| 词典音频 URL 字段 | `word.uk_audio_url` / `us_audio_url` | 全部为空字符串 | — |

复核命令：

```bash
grep -c 'insertWordWithDetails(wordDao,' .../VocabularySeedData.java   # 10
grep -c 'new ExamDtos.QuestionPayload()' .../ExamSeedData.java          # 3
```

## 2. 为什么没有扩充词库

| 计划来源 | 阻塞 | 需核实的事项 |
|---|---|---|
| ECDICT | 无法下载（无外网） | 代码为 MIT，但**词条数据由多个上游词典编译而成**，需逐来源确认再分发许可，不能只看仓库 LICENSE |
| Wiktionary (kaikki.org 导出) | 无法下载 | CC BY-SA 4.0：需要署名 + 相同方式共享，会污染整个词库的授权条款 |
| WordNet | 无法下载 | Princeton WordNet License 较宽松，但只有英文释义，无中文释义 |
| 公开词频语料 | 无法下载 | 需确认语料本身许可与其训练/派生条款 |
| 用户自行导入 | 可离线实现 | 已有 `VocabularyImport`，需补导入报告与来源记录 |

**没有**用 AI 生成词条来凑数量：AI 生成的中文释义与音标无法核实，会直接违反「不允许编造」的要求。

## 3. 恢复网络后建议的落地顺序

1. 先只引入可完全核实授权的来源（WordNet + 自建中文释义校对流程），产出 `OPEN_LICENSED` 词包，附 `source` / `license` / `retrieved_at` / `version` 字段。
2. 引入前先把授权信息落到词条表：当前 `word` 表**没有** `source` / `license` / `data_version` 字段，P1.2 要求的「来源信息、授权信息、数据版本」尚未建模。这是一个必须补的 schema 变更（建议 Room v14）。
3. 每个词包记录覆盖度（例如「CET-4 覆盖 3200/4500，缺口 1300」），在 UI 上如实显示，不写「完整收录」。

## 4. 试卷资源

| 项 | 值 |
|---|---|
| 来源类型枚举 | 仅 `OFFICIAL_PAST_PAPER` / `AI_PRACTICE` / `USER_IMPORTED` |
| 需求要求的 6 类 | `VERIFIED_OFFICIAL` / `OPEN_LICENSED` / `USER_IMPORTED` / `ORIGINAL_MOCK` / `AI_GENERATED` / `STRUCTURAL_DEMO` |
| 已核实授权的官方真题 | **0** |
| 公开授权练习 | **0** |
| 原创模拟题 | 0（现有 2 套是结构示例，标记 `AI_PRACTICE`） |

结论：P2.1 来源分类 **PARTIAL**；`ORIGINAL_MOCK` 与 `STRUCTURAL_DEMO` 需要新增枚举值，并同步修改 `ExamRepository.normalizeAnswerStatus()`（当前逻辑把非 `AI_PRACTICE` 的 `PRACTICE_KEY` 答案降级为未核实），属于**会改变答案可信度语义**的改动，本轮未做，避免把示例题的答案错标成已核实。

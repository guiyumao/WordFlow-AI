# 词库数据审计（P1）

- 日期：2026-12-09
- 数据来源：直接统计 `VocabularySeedData.java` 与 Room v13 schema（不引用历史报告）

## 1. 真实数量（实测）

| 指标 | 数量 | 说明 |
|---|---:|---|
| 不同单词（`word` 行） | **10** | address / compromise / exploit / subtle / paradigm / resilient / mitigate / ambiguous / itinerary / feasible |
| 词包（`vocabulary_pack`） | **6** | CET4、CET6、KAOYAN_1、KAOYAN_2、DAILY、ACADEMIC |
| 词包关联（`pack_word`） | **22** | 平均 3.7 个词包/词 |
| 义项（`word_sense`） | **13** | 3 个词有多义项（address / compromise / exploit） |
| 双语例句（`word_example`） | **13** | 中英成对 |
| 音标（英/美） | 10 / 10 | 部分单词英美音标相同 |
| 音频文件 | **0** | 无任何 mp3/wav 资源，`*_audio_url` 全为空 |
| 词根词缀 | 10 | 简单标注（如 `com-(共同)+promise(承诺)`） |
| 同义词/反义词/搭配（JSON） | 13 / 13 / 13 | 每个义项一条 JSON 数组 |

与需求目标（CET-4 约 4500、CET-6 约 5500、雅思约 6000、托福约 8000）相比，覆盖率 **< 0.3%**。

## 2. 数量一致性

| 检查 | 机制 | 结论 |
|---|---|---|
| `vocabulary_pack.total_words` 是否等于真实关联数 | 种子写入后调用 `packDao.refreshPackSize(pack.id)`；`MIGRATION_11_12` 对老库重算 | 一致 |
| 重复导入是否产生重复词 | `word` 表 `UNIQUE INDEX index_word_word`，`insertWord` 冲突返回 -1 后按词形查回 | 一致 |
| 同一单词多义项是否互相覆盖 | 义项独立成行，`word_sense.word_id` + `sense_order` | 不会被覆盖 |
| 跨词包共享同一词条 | `pack_word(pack_id, word_id)` 唯一索引 | 共享 |

仪器测试 `ReviewPersistenceTest.wordbookEntryOutsideThePackIsLearnableAndSeedSharesOneWord` 覆盖了「同一单词被多个词包共享」这一行为，本轮回归通过。

## 3. 字段覆盖缺口（P1.2）

需求列出的字段与当前模型对照：

| 需求字段 | 当前 | 状态 |
|---|---|---|
| 单词原文 / 标准化词形 | `word.word`（COLLATE NOCASE） | 有（未单独存 lemma） |
| 英/美音标 | `uk_phonetic` / `us_phonetic` | 有 |
| 英/美发音资源 | `uk_audio_url` / `us_audio_url` | 字段有，**数据为 0** |
| 词性 / 中文释义 / 英文释义 | `word_sense.pos` / `meaning_zh` / `meaning_en` | 有 |
| 双语例句 | `word_example` | 有 |
| 常见搭配 / 同义 / 反义 | `collocations_json` / `synonyms_json` / `antonyms_json` | 有 |
| 词形变化 / 派生词 | — | **缺** |
| 词根词缀 | `word.root_affix` | 有 |
| 使用频率 / 难度标签 | `frequency_rank` / `cefr_level` | 有 |
| 所属词包 | `pack_word` | 有 |
| **来源信息 / 授权信息 / 数据版本** | — | **缺（P1.2 硬性要求）** |
| 词条级 `data_version` | — | **缺** |

结论：P1.2 **PARTIAL**。补齐来源/授权/版本字段需要 Room v14 与导入工具同步改造，本轮未做（避免在没有真实数据源的情况下先加空字段）。

## 4. 性能相关

- 词库只有 10 行，**无法**做「真实规模（≥4500 词）加载 / 搜索 / 分页」性能验证。`ReviewPersistenceTest.importsLargeCsvAndFindsEnglishOrChineseAcrossPages` 用的是测试内生成的 CSV（约 1200 行），可作为近似压测，但不等价于生产词库规模。
- 因此「P1.6 完成真实规模数据性能测试」判为 **BLOCKED**，不虚报。

## 5. 结论

| 验收项 | 结论 |
|---|---|
| 词库能支撑实际学习 | FAIL（10 词） |
| 每个内置词包有真实来源记录 | FAIL（无来源字段） |
| 词条/词包/关联数量一致 | PASS |
| 重复导入不产生重复记录 | PASS（唯一索引 + 仪器测试） |
| 旧用户进度保留 | PASS（未改动词条 ID 语义；v13 迁移不动 `user_word_progress`） |
| 真实规模性能测试 | BLOCKED |

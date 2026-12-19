# 资源来源审计（VNext.2）

本文件只回答一个问题：**应用里出现的每一个词、每一道题，来源是什么，我们有权说它是什么。**

## 1. 词库

| 事实 | 数值 |
| --- | --- |
| 随包发布词包数 | 6（CET4 / CET6 / 考研一 / 考研二 / 日常 / 学术） |
| 随包发布词条数 | 22 |
| 目标词条数 | 5000 |
| 目标状态 | **BLOCKED** |

**为什么是 22 而不是 5000**：5000 词规模需要一份许可明确的外部词表（音标、词性、多义项、例句齐全），并且需要联网下载与逐项核验授权。当前环境无外网，也没有已授权的离线词表。**编造 5000 条数据比只有 22 条更糟**：用户会以为自己在背四级词表。

已经做完的部分（本轮交付）：

- 来源字段：`source / source_url / license / data_version / imported_at / verification_status / external_id`；
- 数据库迁移把历史词条标记为 `LEGACY_UNVERIFIED`，而不是默认为"可信"；
- 导入器支持 JSON / CSV / TSV / TXT，逐行收集拒收原因（缺词、缺释义、文件内重复、无效记录）；
- 导入前必须先看预览（原始记录 / 有效词条 / 新增 / 已存在 / 新增关联 / 已有关联 / 文件内重复 / 缺释义 / 无效记录 / 示例 / 被跳过）；
- 导入写入的 `verification_status` 为 `USER_PROVIDED`，与内置内容可区分；
- 清单文件：`resources/vocabulary/manifest.json`。

**随包词库的诚实标签**：6 个词包的 `verification_status` 全部为 `SELF_AUTHORED_DEMO`，`license` 为 `PROJECT_INTERNAL_DEMO`。界面文案使用「预置示例」，不使用「官方词表」「四级大纲词汇」。

## 2. 试卷

| 试卷 | 来源类型 | 答案状态 | 题量 |
| --- | --- | --- | --- |
| CET-4 原创综合练习（缩编） | `ORIGINAL_MOCK` | `PRACTICE_KEY` | 12 |
| CET-6 原创综合练习（缩编） | `ORIGINAL_MOCK` | `PRACTICE_KEY` | 12 |
| 考研英语（一）原创综合练习（缩编） | `ORIGINAL_MOCK` | `PRACTICE_KEY` | 12 |
| 考研英语（二）原创综合练习（缩编） | `ORIGINAL_MOCK` | `PRACTICE_KEY` | 12 |
| 结构示例卷 ×2（历史遗留） | `STRUCTURAL_DEMO` | `PRACTICE_KEY` | 2 + 2 |

**没有任何一套试卷标记为 `VERIFIED_OFFICIAL`**，因为本项目没有取得任何真题的复制与分发授权。界面上"已核实答案"分支因此永远不会在使用默认数据时出现——这是正确状态，不是缺陷。

### 2.1 答案状态的三级判定

```
VERIFIED_OFFICIAL  -> 可显示「已核实答案」
OPEN_LICENSED / ORIGINAL_MOCK / USER_IMPORTED / STRUCTURAL_DEMO -> 「练习参考答案」
AI_GENERATED / 其他 -> 「暂无已核实答案」
```

`STRUCTURAL_DEMO` 允许 `PRACTICE_KEY` 是刻意保留的：它的答案由本项目撰写，若一并禁掉，内置示例卷每次提交都会得 0 分——那是把谨慎做成了故障。

### 2.2 导入不可自证官方

`ExamPaperImport` 只接受三种来源类型，`VERIFIED_OFFICIAL` 与 `AI_GENERATED` 在文件里出现即整份拒绝。
另外补了一个真实漏洞：旧 `validatePaper` 会原样保留文件声明的 `OFFICIAL_PAST_PAPER`，等于任何 JSON 都能给自己发"已验证答案"身份。现在文件导入路径上该取值会被降级为 `USER_IMPORTED`，后端文档解析结果标为 `AI_GENERATED`。

## 3. 测试夹具与随包数据的隔离

| 类型 | 位置 | 是否随 APK 发布 |
| --- | --- | --- |
| 随包示例词条 | `VocabularySeedData`（写入数据库） | 是（明确标 `SELF_AUTHORED_DEMO`） |
| 随包原创试卷 | `ExamOriginalPapers`（写入数据库） | 是（明确标 `ORIGINAL_MOCK`） |
| 导入格式示例 | `resources/exams/examples/*.json` | 否（文档用途，被测试解析） |
| 解析/去重夹具 | `app/src/test`、`app/src/androidTest` | 否 |

## 4. 复核方式

```bash
# 词库来源
python -c "import json;print(json.load(open('resources/vocabulary/manifest.json'))['current_shipped_total_words'])"

# 试卷来源（4 套原创卷，各 12 题）
grep -c 'ORIGINAL_MOCK' app/src/main/java/com/myapp/myapplication/data/local/db/ExamOriginalPapers.java

# 导入拒绝官方声明
./gradlew testDebugUnitTest --tests "com.myapp.myapplication.ExamPaperImportTest"
```

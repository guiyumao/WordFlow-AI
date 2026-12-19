# 12 批量建图的实测数字与可配图口径（2026-12-16 02:00）

本文件只写跑出来的数，不写目标值。命令、输入文件、耗时都列在后面，便于复核。

## 1 先分清「8231 词」里有多少词能配图

词库按字母序存放，前几十条全是虚词（the / be / and / of / a），直接按 `--offset 0` 跑批会把预算全花在无法配图的词上。第一轮 40 词就这样废了 27 条。

新增口径 `scope_of(row)`（`tools/scene_build.py`）：

- `content`：至少一个义项的词性是 `n. / vt. / vi. / v. / adj. / adv. / num.` → 可以配图；
- `function`：只有 `art. / prep. / pron. / conj. / aux.`，或命中 `FUNCTION_WORDS` 表（be/have/do/not/…）→ 不配图，走本地插画，不进批跑队列，也不进覆盖率分母。

清单重算结果：

| 口径 | 数量 |
|---|---|
| 词条总数 | 8,231 |
| 可配图词 | 8,080 |
| 纯虚词（不配图） | 151 |
| 义项总数 | 13,537 |
| 可配图义项 | 13,330 |

覆盖率因此有两种读法：全量 100/8,231 = 1.21%，可配图口径 100/8,080 = 1.24%；义项 124/13,330 = 0.93%。

## 2 批次 A：40 词，字母序开头（已废弃的口径）

`prefetch --limit 40 --offset 0 --name prefetch-b1.json`，278.7 s，平均 6,964 ms/词。

| 结果 | 数量 | 说明 |
|---|---|---|
| APPROVED | 0 | 虚词没有可批准的照片 |
| REVIEW_REQUIRED | 13 | 全是同名实体噪声："Fire, you scoundrels"(you)、"Philosopher with an Hourglass"(with)、"Groove and needle…"(from)、"This-FR-08-abribus"(this)、"What if"(what)、"Her Premiere NYFF 2013"(her) 等 |
| FAILED | 27 | 检索/生成都给不出可用图 |

结论：这一批的价值只有一个——暴露出「按字母序跑批」的口径错误，以及虚词必须前置过滤。

## 3 批次 B：30 词，跨字母等距抽样（现行口径）

`prefetch --limit 30 --stride 260 --name prefetch-b2.json`，229.3 s，平均 7,640 ms/词。

| 结果 | 数量 | 占比 |
|---|---|---|
| APPROVED | 8 | 26.7% |
| REVIEW_REQUIRED | 15 | 50.0% |
| FAILED | 7 | 23.3% |

- 批准：crisis / hall / elevator / tiger / slipper / ultraviolet / rave / granary。都是「词条本身即概念」的单标题条目，标题里没有第二个实词。
- 复核：able(Hurricane Able)、insight(2001 Honda Insight)、thrive(Thrive Mikrobenphase)、clarity(Honda Clarity)、enrollment(Central High School enrollment)、frantic(Frantic Amber 2012)、favor(Favor bicycle)、silent(Silent film)、thief(The good thief and bad thief)、complexion(A dog complexion in MOA)、conceit(Conceit - 1922 - newspaperad)、manipulate/discrepancy/nuts（pollinations 生成图，文本即单词本身）等。
- 失败：say / damage / successfully / beef / accordance / compatibility / floors，四个来源都没给出能过闸门的图。

## 4 同名实体规则收紧：邻位大写即判为专名

上一轮 7 张错图的共同形态是「单词恰好是一个专名的组成部分」，`proper_name()` 原先只检查右侧邻居，所以 `Hurricane Able`、`Honda Clarity`、`Frantic Amber` 这种「词在名字尾部」的情形漏掉了。

改成左右两侧都检查（右侧或左侧是首字母大写、非停用词的字母串即判定为专名，扣 0.35 分）：

| 范围 | 数量 |
|---|---|
| 已人工复核的 103 张批准里被新规则推翻 | 0 |
| 批次 B 的 15 条 REVIEW 里被新规则自动降级为 REJECTED | 6 |

即：规则只收紧新抓取的供给侧，不损伤已经确认过的库存。单测 `test_a_namesake_caption_is_no_longer_approved` 固定了这四个用例。

## 5 全量建设的时间与人力预算（实测外推，非承诺）

- 速度：7.6 s/词（单进程、三源+生成、含审核与落盘）。8,080 词 ≈ 17 小时连续运行；按每词 3 张图存 1280 px，磁盘增量约 12–15 GB。
- 人工面：批次 B 里 50% 落到 REVIEW。若维持当前规则，全量预计约 4,000 条需要人或视觉模型过目，这个量级不可能靠人工点完。
- 因此「全量 8231 词都有合格配图」在 1.7.1 里仍是 PARTIAL：工具链能跑，但要先把 REVIEW 的自动化判定补上（CLIP/SigLIP 权重来源未定，见 `10_remaining_blockers.md`）。

## 6 复核用文件

| 文件 | 内容 |
|---|---|
| `.work/scene-build/prefetch-b1.json` / `.log` | 批次 A 逐词结果 |
| `.work/scene-build/prefetch-b2.json` / `.log` | 批次 B 逐词结果 |
| `.work/scene-build/prefetch-checkpoint.json` | 逐词 checkpoint，可断点续跑 |
| `.work/scene-build/manifest.json` | 8,231 词 / 13,537 义项 + scope 标记 |

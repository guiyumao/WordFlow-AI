# 02 语义审核引擎

实现：`wordflow-backend/app/services/ai/scene_audit.py`。判决是显式状态，不是打分即发布。

## 状态

| 状态 | 含义 | 是否可服务 |
|---|---|---|
| `APPROVED` | 画面标题只由该词构成，或词条本体首图 | balanced/strict 均可 |
| `REVIEW_REQUIRED` | 语义无法自动确认（说明式标题、AI 生成） | 仅 balanced，且客户端显示“语义待复核” |
| `REJECTED_SEMANTIC` | 标题/描述名不副实、专名、评分过低 | 否 |
| `REJECTED_CONTENT` | 脏话、血腥、成人、政治集会标语 | 否（文件进隔离区） |
| `REJECTED_LICENSE` | 无许可信息 | 否 |
| `DUPLICATE` | 与已有槽位同图（sha1 或 dHash ≤ 6） | 否 |

`SCENE_AUDIT_MODE`：`strict`（只发 APPROVED，发布目标）/ `balanced`（默认，兼顾可用）/ `off`（回退 1.7.0）。

## 打分（确定性、可解释）

| 项 | 分值 |
|---|---|
| Wikipedia 词条本体首图 | +0.55 |
| Wikimedia 标题命中该词 | +0.35 |
| Openverse 标题命中 | +0.30 |
| 仅描述命中 | +0.10 |
| 标题即词（无其它实词） | +0.15 |
| 标题含 1–2 个其它实词 | −0.10 |
| 标题含 ≥3 个其它实词 | −0.20 |
| 说明式连接词（from/with/in…） | −0.15 |
| 专名（`Penny Market`、`Treat Williams`、`Trade-Tennessee`） | −0.35 |
| 定冠词+全大写短语（`The Commercial`） | −0.35 |
| 集会/竞选/抗议标记 | −0.30 |
| 宽 ≥800 且比例合理 | +0.10 |

自动批准额外要求：`标题即词` 且非专名且无集会标记且分数 ≥ `SCENE_AUDIT_APPROVE_SCORE`（0.80）。

## 为什么门槛这么严

1.7.0 库中 `familiar` 命中“Familiar bluets mating”（蜻蜓）、`effective` 命中杜鹃花、`deny` 命中政治涂鸦。这些都能被“标题含该词”骗过。收紧后：

| 词 | 1.7.0 | 1.7.1 |
|---|---|---|
| `deny` | APPROVED（涂鸦） | REVIEW/REJECTED |
| `familiar` | APPROVED（蜻蜓） | REVIEW_REQUIRED |
| `effective` | APPROVED（植物） | REVIEW_REQUIRED |
| `treat` | APPROVED（Treat Williams 自拍） | REJECTED_SEMANTIC（专名） |

## 视觉模型档位（未启用）

`SCENE_CLIP_DIR` 指向含 `*.onnx` 的目录且 `onnxruntime` 可用时，`clip_status()` 返回 `available=true`；当前返回：

```json
{"available": false, "reason": "未配置 SCENE_CLIP_DIR"}
```

阈值必须来自校准集，禁止直接引用 0.75 之类经验值。本机 `torch/open_clip/clip/transformers/imagehash` 均未安装，`PIL/numpy/onnxruntime` 可用。

## 补记：同名实体邻位规则（2026-12-16）

批次 B 的 15 条 REVIEW 里，`Hurricane Able`、`2001 Honda Insight`、`Honda Clarity`、`Frantic Amber 2012`、`Thrive Mikrobenphase`、`Central High School enrollment` 都是「单词只是专名的一部分」。原 `proper_name()` 只看右侧邻居，词落在名字尾部就漏判。

改为左右两邻都检查（邻居是首字母大写、长度 >1、非停用词的字母串即判专名，扣 0.35）：

| 范围 | 影响 |
|---|---|
| 已人工复核的 103 张批准 | 0 张被推翻（规则只收紧新抓取） |
| 批次 B 的 15 条 REVIEW | 6 条自动降级为 REJECTED_SEMANTIC |

单测 `test_a_namesake_caption_is_no_longer_approved` 固定正反例（`able`/`clarity` 拒绝、`slipper` 仍批准）。

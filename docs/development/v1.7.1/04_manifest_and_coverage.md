# 04 全词表清单与四类覆盖率分母

工具：`tools/scene_build.py manifest` / `report`，产物 `.work/scene-build/manifest.json`。

## 清单结构

```json
{
 "pipeline": "wf-1.7.1",
 "lexicon": "words.jsonl",
 "audit_mode": "balanced",
 "thresholds": {"approve": 0.8, "review": 0.4},
 "totals": {...},
 "words_detail": [
   {"word": "the", "word_id": 1, "order": 1, "senses": [
      {"sense": 0, "pos": "art.", "meaning_zh": "…", "asset_slots": 0, "status": "待建设"}
    ], "status": "待建设", "assets": {"approved": 0, "review": 0, "rejected": 0}}
 ]
}
```

## 当前真实数字

| 指标 | 数值 | 分母 |
|---|---|---|
| 词表规模 | 8231 | — |
| 义项规模 | 13537 | — |
| 有已批准图的词 | 100 | 8231 → **1.21%** |
| 有已批准图的义项 | 111 | 13537 → **0.82%** |
| 尚未开工的词 | 8131 | 8231 |
| 审核判决分布 | APPROVED 101 / REVIEW 270 / REJECTED 117 / DUP 6 | — |

## 三条不许混的口径

1. **图片数量 ≠ 词汇覆盖**：磁盘 100+ 张图只代表 100 个词。
2. **单轮成功率 ≠ 累计成功率**：本轮 8 词真实 HTTP 一轮 8/8，但词库整体未跑，不能外推。
3. **自动评分 ≠ 人工确认**：`audit_source` 只有 `auto-heuristic-v1` 与 `review-*`，没有“人工”字样。

## 批处理能力（已具备，未跑满）

`prefetch --limit N --offset M`：按清单挑“既无批准也无待复核”的词，逐词真实请求，每 10 词写检查点 `.work/scene-build/prefetch-checkpoint.json`，报告含 `counts / providers / avg_ms / source_health / clip`。单轮失败不会中断整批。

实测单轮速度：8 词 78.8 s（≈9.9 s/词，含检索、下载、审核、落盘）。按此推算 8231 词约 22 小时，且未计入 pollinations 45 s/张的限流——这就是“全量建设必须分批 + 断点续跑”的原因，不是一句“跑一下”能解决。

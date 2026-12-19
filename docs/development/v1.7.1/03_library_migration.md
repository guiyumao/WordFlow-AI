# 03 既有资源迁移与隔离

工具：`python tools/scene_build.py audit`（默认 dry-run）/ `audit --apply`。

## 结果（真实执行）

```
{"applied": true, "files": 466, "words": 459,
 "approved": 103, "review": 257, "rejected": 102, "duplicate": 4}
```

| 处置 | 数量 | 落盘位置 |
|---|---|---|
| 批准 | 103 | `media/scene/<asset_id>.jpg` + sidecar（含 `sense/slot/audit_status/audit_reasons/legacy_key`） |
| 待复核 | 257 | `media/scene/_audit/review/` |
| 拒绝 | 102 | `media/scene/_quarantine/` |
| 重复 | 4 | `media/scene/_quarantine/` |

迁移后 `media/scene` 顶层只剩 206 个文件（103 图 + 103 sidecar），可服务面收敛。

## 复核（AI 读图，非人工签名）

用 `tools/scene_review_sheet.py` 生成 103 格带词名拼图，逐格读图：

撤下 7 张确凿错图：

| 词 | 图里实际是什么 |
|---|---|
| fly | 蜜蜂 |
| idiot | 石砌墙面 |
| nice | 法国尼斯海滨（地名） |
| opinion | 政治标语牌 |
| politics | 体育场看台 |
| yard | 砖墙铭牌 |
| xerox | 办公楼 |

执行 `scene_build.py review --file review-overrides.json` 后：`withdrawn=7`，这些词从槽位表移除、sidecar 置 `REJECTED_SEMANTIC`、图片移入复核目录，下次请求从零重建。

> 另有 4 条复核项因我按错误拼写书写（`glasses/peer/stadium/tadpole` 与真实资源名不符）未命中，`missing=4`，未计入纠正数。

## 自动批准档位的真实精确率

| 口径 | 数值 |
|---|---|
| 自动批准 | 103 张 |
| 读图判定错误 | 7 张 |
| 纠正后可用 | 96 张 |
| 自动批准精确率 | 96/103 = **93.2%** |

结论：低于 95% 门禁。继续放大批量只会放大错图，必须先补视觉模型档位或人工确认。

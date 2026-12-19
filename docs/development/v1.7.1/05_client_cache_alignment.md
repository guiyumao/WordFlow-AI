# 05 客户端缓存对齐（预下载 ↔ 词卡 ↔ 词典）

## 1.7.0 的错位

| 面 | 旧键输入 | 结果 |
|---|---|---|
| `SceneImageWarmup` | 词 + 首义项释义 + `"生活场景"` + variant | 键 A |
| `MemoryActivity` | 词 + 全部释义拼接 + `"看义记词"` + variant | 键 B |
| 服务端 | 词 + meaning_zh + scene[:40] + variant | 键 C |

三面互不命中，同一词重复下载，预下载等于白跑。

## 1.7.1 的做法

- 客户端键 = `SceneAssetKey.of(word, sense, variant)`（`core/ai/SceneAssetKey.java`）。
- 服务端键 = 同公式（`scene_identity.asset_id`）。
- 拉取前校验 `meta.key == 本地 key`，不等则不落盘（防止服务端漂移污染缓存）。
- sidecar 增加 `pipeline` 字段；启动时一次性清理 1.7.0 遗留（无 `pipeline` 或 pipeline 不符）的 `.img/.json`。
- `SceneImageWarmup` 的 `cached` 计数在循环开始时按游标重算，修复“进度可超 total”。

## 证据

| 检查 | 结果 |
|---|---|
| `SceneAssetKeyTest` 三个向量 | 与服务端一致（PASS） |
| 真实 HTTP `dog` | 返回 `key=c1450b48815305c9`，与本地算法同值 |
| 二次请求 | `cached=true`，`same_key=true`，无二次网络 |
| 文件端点 | 200 / `image/jpeg` / 182,814 B |
| 未带令牌 | 401（配置 `CLIENT_TOKEN` 时中间件生效） |

## 未完成

- `.env` 的 `CLIENT_TOKEN` 仍为空 → 中间件短路。改动需要同步客户端设置项，本轮未动，见 10_remaining_blockers。

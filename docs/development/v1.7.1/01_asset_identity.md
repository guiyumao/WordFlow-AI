# 01 义项级资源标识（asset_id 协议）

## 公式

```
asset_id(word, sense, variant) = sha1(f"wf-1.7.1|{word_norm}|s{sense}|v{variant}")[:16]
word_norm = 小写 + 空白折叠
```

实现两端一致：

- 服务端 `wordflow-backend/app/services/ai/scene_identity.py::asset_id`
- 客户端 `app/src/main/java/com/myapp/myapplication/core/ai/SceneAssetKey.java`

JVM 单测 `SceneAssetKeyTest` 把服务端算出的值钉死做交叉校验：

| 参数 | 期望值 |
|---|---|
| `dog, 0, 0` | `c1450b48815305c9` |
| `bank, 0, 0` | `2b05d419433b733e` |
| `bank, 1, 0` | `9ea40cf55f5f61ad` |

真实 HTTP 复核：`GET /api/v1/ai/scene-image?word=dog&sense=0&variant=0` 返回 `key == asset_id == c1450b48815305c9`，磁盘文件名也是 `c1450b48815305c9.jpg`。

## 为什么不是“只用英文单词”

用户已明确纠正：`bank` 的“银行 / 河岸”共用一个键会互相串图。因此键里必须带 `sense`。同时中文释义不能进键（1.7.0 的错误就在于此：同一词在不同页面释义文案略有差异即分裂成多份资源）。

## 义项如何被选中（避免串义）

- `sense = 0`：词卡默认义项，按词检索。
- `sense > 0`：必须带 `sentence`（该义项的英文例句）。候选图的标题/描述需与例句中的实词有交集，否则 `sense:mismatch` 跳过。
- `sense > 0` 且无例句：**不生成、不借用 sense 0 的图**，直接 `50312 该义项暂无审核通过的配图，请先补充义项例句或描述。`

真实 HTTP 证据：

| 请求 | 结果 |
|---|---|
| `word=bank&sense=1`（无例句） | 503 / 50312，提示补例句 |
| `word=bank&sense=1&sentence=We walked along the river bank.` | 200，`key=9ea40cf55f5f61ad` |
| `word=dog&variant=0..4` | 5 个不同 key，`distinct=5 of 5` |

## 迁移兼容

旧键 `sha1(v2|word|释义|场景|variant)` 由 `scene_identity.legacy_key` 保留，仅用于把 1.7.0 文件映射到新 id（写入 sidecar 的 `legacy_key` 字段），服务路径不再读取旧键。

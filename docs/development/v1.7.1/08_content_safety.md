# 08 内容安全与失败分类

## 内容安全

`scene_audit.content_flags(text, word)` 在三个来源文本（标题、描述、标签）上匹配四类词表：

| 类别 | 例子 | 处置 |
|---|---|---|
| 脏话 | fuck/shit/bitch… | `REJECTED_CONTENT` |
| 血腥 | corpse/severed/massacre… | `REJECTED_CONTENT` |
| 成人 | nude/porn/lingerie… | `REJECTED_CONTENT` |
| 集会/竞选/抗议 | rally/campaign/protest/slogan… | 至少 `REVIEW_REQUIRED`（−0.30） |

规则细节：**若该词本身就是被检词的词根，则豁免**（`content_flags("gun shooting range", "gun") == []`），否则 `gun` 这类词永远无图。

被拒绝的文件从未落进 `media/scene` 顶层：迁移阶段进 `_quarantine`，运行期进 `_audit/review` 且不入槽位表。`/file` 端点对 `REJECTED_CONTENT` 的 sidecar 返回 404。

## 失败分类（不再只写“下载失败”）

`classify_status(status)` → 稳定字符串：

| HTTP | code | 含义 |
|---|---|---|
| 402 | `payment_required` | 生成通道需付费/额度用尽 |
| 403 | `forbidden` | 源站拒绝（**不再对同一 URL 重试**，尊重访问控制） |
| 404/410 | `missing` / `gone` | 文件已失效 |
| 424 | `thumb_miss` | 缩略图缓存未命中（回退原图） |
| 429 | `rate_limited` | 限流 |
| 5xx | `server_error` | 源站故障（重试一次） |
| — | `timeout` / `network` / `not_image` / `too_small` / `too_large` | 传输与格式问题 |

## 源站熔断

`_note_source(name, error)`：同一源连续 3 次失败 → 冷却 120 s；`search()` 遇到冷却源跳过并记 `wikimedia:cooling`；恢复成功即清零。`/ai/scene-image/audit` 返回 `source_health` 供排查。

单测：`test_a_dead_source_is_cooled_down_instead_of_hit_forever`、`test_search_skips_a_cooling_source`、`test_statuses_are_classified_for_the_report`。

## 503/409 的消息必须可解释

- 50312：`暂时没有合适的配图…（audit:REVIEW_REQUIRED；download:forbidden；…）`
- 40912：`没有更多合适的配图了。`
- 义项无例句：`该义项暂无审核通过的配图，请先补充义项例句或描述。`

真实抓到的拒绝消息示例：`harbour` 在 strict 模式返回
`503 50312 暂时没有合适的配图…（audit:REVIEW_REQUIRED；audit:REJECTED_SEMANTIC；audit:REVIEW_REQUIRED:generated）`

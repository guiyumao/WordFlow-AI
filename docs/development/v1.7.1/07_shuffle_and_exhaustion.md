# 07 「换一张」的语义

## 1.7.0 缺陷

```python
for candidate in found[req.variant % max(1, len(found)):]:
```

只有 1 个候选时 `variant % 1 == 0`，永远返回同一张；两张时也只是轮转。

## 1.7.1 设计

- 服务端按 `word#sense` 维护**槽位表**（`media/scene/_audit/slots.json`），`variant` = 槽位下标。
- 只有通过审核的候选才能占槽位；占位顺序即槽位序。
- 已占槽位的图以 `sha1` 与 `dHash(≤6)` 双重去重，绝不复用。
- 槽位耗尽：`409 / 40912 没有更多合适的配图了`。
- 生成图**只用于 slot 0**（`req.variant == 0`），否则「换一张」会无限调用生成接口。
- `repair_slots()` 在加载时剔除重复 asset；万一槽位表被写坏，也不会两张槽位指向同一文件。

## 证据

| 检查 | 结果 |
|---|---|
| 真实 HTTP `dog` variant=0..4 | 5 个不同 key，`distinct=5 of 5` |
| 单测 `test_a_slot_never_repeats_an_image` | 同字节候选 → 第二次 `40912` |
| 单测 `test_variant_is_a_separate_asset_and_served_from_cache` | slot0/slot1 键不同，slot1 二次命中缓存 |
| 修复前实测 | 曾出现 slot1 与 slot2 指向同一 asset（`85eef3d3…`），由槽位表陈旧写坏导致；已加 `repair_slots` + 冲突跳过 |

## 客户端

`SceneImageRepository` 把 HTTP 409 映射为 `NoMorePicturesException` → `MemoryActivity` 收到 notice：

- 停止 `artVariant++`（`noMoreArt=true`）；
- 隐藏「换一张」按钮；
- 图注显示“没有更多合适的配图了”。

未做真机点击验证（BLOCKED），逻辑分支已由单测覆盖。

## 真机补记（2026-12-16，emulator-5554）

原先 BLOCKED 的点击验证已跑通，并暴露三个只在真机上才看得见的缺陷：

| 缺陷 | 根因 | 修复 |
|---|---|---|
| 已缓存词条永不出按钮 | `showArt()` 命中缓存分支只 `setImage` 就 return，`renderCredit(null)` 从不执行，而按钮可见性写在 `renderCredit` 里 | 该分支补 `renderCredit(null)` |
| 连点「换一张」点空 | 图框高度随图片长宽比变化、图注 1 行/2 行切换，按钮上下跳动 100+ px | 图框固定 216 dp（`MotionSceneView` 在固定框内按 `SceneGeometry` 取景），图注 `minLines=2` |
| 耗尽后把图清掉 | `shuffleArt()` 先置 `netArt=null`，`showArt()` 又 `clear()`；本地只有 N 张时第 N+1 次点击整块图框变空，只剩「暂时没有可用的配图」 | 换一张不再清空当前图与图注；取不到新变体时只弹 Toast「没有找到新的配图，可稍后再试」，上一张继续显示 |

实测序列（`bank`，「沿河散步」）：`Another Believer` → `David Shankbone` → `Augustus Binu` → `Holger.Ellgaard` → `FEGreene · CC0` →（第 6 次）保持 `FEGreene` + Toast；六次点击中图框 bounds 恒为 `[84,831][996,1398]`，按钮 y 恒为 1487，不再跳动。


# 09 真机验证：已解除 BLOCKED（模拟器 emulator-5554）

上一版写「无 adb、无设备」，对这台机器不成立：本机 `C:\Users\wdx\AppData\Local\Android\Sdk\platform-tools\adb.exe` 可用，且 AVD `emulator-5554` 在线。

## 环境事实

| 条件 | 实测值 |
|---|---|
| adb | `…\Android\Sdk\platform-tools\adb.exe` |
| 设备 | `emulator-5554`，API 37 / Android 17，sdk_gphone64_x86_64，1080×2400 |
| 存储 | `/data` 剩余 3.2 G |
| 已装版本 | `com.myapp.myapplication` 21 / 1.7.1（本次修复后重装） |
| 干扰 | 同机 `com.myapp.myapplication.media`（极光音乐）会抢前台，交互前须 `am force-stop` |

## 走通的路径（每步都有截图或 uiautomator dump）

1. `am start -n com.myapp.myapplication/.MainActivity` → 首页（看图闯关 0/24、Learn 20 / Review 5）。
2. 首页 `openLibrary` → 考研英语（一）6000 词列表。
3. 点 `bank` 行 → `WordDetailActivity`。
4. 点「场景记忆 · 练习短语搭配」→ `MemoryActivity`「沿河散步 / The path follows the river bank…」。
5. 连点「换一张」6 次：图注依次 `Another Believer` → `David Shankbone` → `Augustus Binu` → `Holger.Ellgaard` → `FEGreene · CC0` →（第 6 次）保持 `FEGreene` 不变并弹 Toast。

## 截图证据（`.work/device/`）

| 文件 | 内容 |
|---|---|
| `03-wordflow.png` | 首页 |
| `07-bank-art.png` | 修复前：3000×4000 竖图未切头，但图注停在「正在为该词查找配图…」 |
| `09-mem-fixed.png` | 修复图注后：`Another Believer · CC BY-SA 3.0`，「换一张」出现 |
| `15-tap-1..6.png` | 固定图框版本，六次点击的整屏 |
| `16-tap-1..5.png` | Toast 版本，提交的最终行为 |

## 本轮发现的真机缺陷（均已修复）

| 缺陷 | 现象 | 修复 |
|---|---|---|
| 缓存命中不回填图注 | 已缓存词条的图注永远停在「正在为该词查找配图…」，「换一张」永不出现 | `showArt()` 缓存命中分支补 `renderCredit(null)` |
| 换一张后按钮跳动 | 图注一行/两行、图片长宽比不同都会让「换一张」上下移动 100+ px，连点会点空 | 图框固定 216 dp、图注 `minLines=2` |
| 耗尽后清屏 | 第 6 次点击（无更多变体）把整幅图清掉并显示「暂时没有可用的配图」 | 缓存命中时不再 `clear()`；失败只弹 Toast，保留上一张与图注 |

## 仍无法证明的部分

模拟器上应用自身的 HTTP 请求始终没有到达宿主后端（uvicorn 日志里只有浏览器那次 200），`MemoryActivity` 因此一直走不到真实检索链路。上面的验证用的是按 `SceneAssetKey` 公式算好 key 后推入 `files/scene-images/` 的离线种子，外加 `shared_prefs/wordflow_connection.xml` 指向 `http://10.0.2.2:8002/`。这条「端上真实联网」的链路仍是 PARTIAL，需要单独排查（`usesCleartextTraffic=true`、`ConnectionPrefs` 名与键都已核对无误）。

## 补充：端上联网打通（2026-12-16 02:45）

上一版把「应用 HTTP 从未到达后端」记为未解。本轮用 logcat + 服务端访问日志定位到两个真因，都已修：

| 真因 | 证据 | 修复 |
|---|---|---|
| 旧会话没有 `endpoint`/`session_epoch`，`RetrofitClient` 的守卫在发请求前就抛 `IOException("服务器或会话已变化，请重新登录")`，被仓库的 `catch (Exception)` 吞掉，于是界面永远显示「可在联网后重试」 | `shared_prefs/wordflow_session.xml` 只有 access/refresh，没有 epoch；logcat 无 `--> GET` 行 | `AccountStore.adoptLegacy(endpoint)`：会话存在但 epoch 为空时一次性补写 endpoint 与 epoch；仓库把「会话」类 IOException 作为提示语上屏 |
| 该模拟器上应用进程连 `10.0.2.2:8002` 超时（`failed to connect … after 15000ms`），而 `toybox nc`、Chrome 访问同一地址正常 | logcat `<-- HTTP FAILED: SocketTimeoutException`；`nc` 返回 0；Chrome 打开 `/api/v1/health` 得 200 | 验收改用 `adb reverse tcp:8002 tcp:8002` + `server_url=http://127.0.0.1:8002/`，不依赖 10.0.2.2 别名 |

清会话后（原 `shared_prefs/wordflow_session.xml` 中 `uia1212a` 的登录态已删除，需要重新登录），完整真实链路跑通：

```
--> GET http://127.0.0.1:8002/api/v1/ai/scene-image?word=algorithm&…&variant=0&sense=0
<-- 200 OK (16718ms, 495-byte body)   key=e28495ddc48191a7, audit_status=REVIEW_REQUIRED
--> GET /api/v1/ai/scene-image/file?key=e28495ddc48191a7
<-- 200 OK (36ms, 27128-byte body)
```

界面上图注显示「AI 生成配图｜语义待复核」，`换一张` 出现；缓存写入 `files/scene-images/e28495ddc48191a7.img/.json`。二次打开同一词条：logcat 0 条 `GET /api`、服务端 0 条新访问记录，图注与图仍在——缓存命中确认。

顺带修掉一个只在联网后才暴露的 DTO 缺陷：`SceneImageDtos.Meta` 用驼峰字段接收服务端的 snake_case（`audit_status`/`asset_id`/`provider_name`/`source_url`），Gson 默认按字段名精确匹配，这些值一直是 null，导致「语义待复核」标注与来源链接永远不显示。已加 `@SerializedName`。

截图：`17-network-art.png`（联网取图，图注「AI 生成配图」）、`18-review-label.png`（修复后「AI 生成配图｜语义待复核」）、`19-cache-hit.png`（二次打开走缓存）。

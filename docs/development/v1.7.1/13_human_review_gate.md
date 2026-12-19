# 13 人审通道、槽位并发与复核通过率（2026-12-16 09:20）

这一轮不改版本号，补的是 1.7.1 里缺的两块「另一半」：复核队列的回写路径，以及多进程写槽位表的安全。所有数字都来自命令输出，事故也照实记录。

## 1 复核队列此前只有「拒绝」，没有「通过」

`scene_build.py review` 只支持 `rejects`（按单词撤下已服务的槽位），`REVIEW_REQUIRED` 的图片一旦进了 `_audit/review/` 就再也回不到库：`servable()` 在 strict 下只认 `APPROVED`，而没有任何命令能把 REVIEW 改成 APPROVED。299 张已下载、已审核的图因此永久不可用。

新增 `accepts` 路径（`_promote`）：

- 按 asset 键从复核队列定位文件（垫三种命名：服务库 `<asset>.<ext>`、实时请求的 `<sha[:16]>`、迁移遗留的 `legacy_key`）；
- 重新量宽高、算 sha1/dHash，对同义项槽位去重；
- 复制进服务库并以 `asset_id(word, sense, slot)` 命名，写侧车 `audit_source=review-<reviewer>`、`audit_reasons+=review:<reviewer>:<note>`、`reviewed_from=<队列键>`；
- 从索引里删掉队列条目（不重复计数），把文件从队列移走。

拒绝侧补了「按 asset 拒绝队列图」：把该索引条目标成 `REJECTED_SEMANTIC` 并移进 `_quarantine`，与撤下已服务图同一套留痕。

## 2 许可与署名：不允许编造

队列的索引条目只有 `word/sense/title/source/url`，没有 license/author。第一次 promote 后上屏写的是「图片：未署名｜CC」——对一张 CC BY 4.0 的照片，这就是编造授权。

修法两层：

1. `_promote` 读同目录侧车（`<file>.json`，1.7.0 迁移时一起搬进队列的）拿 `license/author/source_url/title`；拿不到许可且不是 AI 生成图时直接 `no-licence` 拒收，不进库。
2. `reconcile` 对已入库但缺许可的侧车做回填：在队列里找「同词、图文件已不在」的侧车（那张图正是被提升走的那张），回填 license/author/source_url。

复验：`cross` 上屏「Christian Ferrer｜CC BY 4.0」、`geometry`「KUHT｜Public domain」、`man`「ThuyHaBich｜CC0」。

## 3 事故：生成回退把已批准图顶掉了

第一次验完 promote 就重启服务去查 HTTP，`burger / address / measure` 三个词返回的仍是 `pollinations` 的 REVIEW 图，槽位表里只剩一条。根因是三层叠加：

1. 服务进程把 `slots.json` 缓存在内存里（`_slots`），复核批次是另一个进程写的，服务看不到；
2. 任何一次取图都会 `persist_slots()` 整表回写，把内存里那份旧表盖回去——刚提升的槽位当场丢失；
3. 生成回退算槽位用的是 `len(book)`（旧内存表=0），算出来的 `asset_id(word, sense, 0)` 与刚提升的资产**同一个 id**，于是生成图直接覆盖了服务库里的图片和侧车。这三张的原图不可恢复（队列原文件在提升时已删除）。

四处修复：

| 问题 | 修法 |
|---|---|
| 内存槽位表过期 | `slot_book()` 按 `slots.json` 的 mtime 重读，外部批次写完即生效，不必重启 |
| 整表回写覆盖 | `persist_slots(key)`：请求路径只替换自己那条 `word#sense`，先重读磁盘再写 |
| 槽位 id 撞车 | `_free_slot(word, sense)`：以磁盘上的槽位表 + 侧车存在性判空位，不用内存长度 |
| 已丢的槽位 | 新增 `scene_build.py reconcile`：以索引为真源，把「APPROVED + 有侧车 + 有图 + 无槽位」按记录的 slot 位置回植 |

`reconcile` 实跑：`already 109 / replanted 19 / backfilled_licence 若干`，回植后 19 张全部 `APPROVED` 且立即可服务。

## 4 复核通过率：13.6%，队列不是廉价覆盖率

三张 54 格拼图（`scene_review_sheet.py` 改为在队列/隔离区找图，并加中文释义行与 `<out>.map.json` 编号映射），162 张逐张判：

- 通过 22（address 门牌号、bag 纸袋、bird 海鸥、burger 汉堡、card 扑克、caution 警示牌、cell 细胞、clasp 链条扣、cleaning 清扫车、cross 十字架、decorate 挂饰、dog 两张、geometry 黑板几何、harbour 码头、inside 教堂内部、leg 腿、man 老人、marriage 婚礼、measure 卷尺、assorted 什锦、bookkeeper 账簿）
- 拒绝 140，其中包含典型陷阱：`conceit` 给的是「Concert」海报（近音词）、`clarity` 给的是车尾品牌字样、`cocaine` 是毒品特写、`abortion` 是美国各州配色地图（法律/政治议题，不宜进词卡），以及大量 AI 生成的抽象块。

22/162 = **13.6%**。这个数字说明：REVIEW 队列里绝大多数图本来就不该进词卡，覆盖率不能靠「把人审队列清空」拿到；根因仍是检索层的语义能力，需要视觉模型档位（权重来源仍待拍板）。

入库后清单：`words_with_approved_picture 128`、`word_coverage_illustratable 0.0158`、`senses_with_approved_picture 167`（此前 100 / 0.0124 / 124）。

## 5 验收脚本自带隧道

`tools/device-acceptance.ps1` 新增 `-Network`：先 `adb reverse tcp:8002 tcp:8002`，再 `run-as … cat shared_prefs/wordflow_connection.xml` 判断应用端点，若仍是 `10.0.2.2` 打印明确警告（这台模拟器上应用进程连 10.0.2.2 必超时）；截图改用 `cmd /c "adb … exec-out screencap -p > file"`（`Set-Content -AsByteStream` 会破坏 PNG）。

实跑：`adb reverse: host-15 tcp:8002 tcp:8002`、`app endpoint: 127.0.0.1 (tunnel usable)`、`versionCode=21 / versionName=1.7.1`、设备 `files/scene-images` 列出。

## 6 仍未闭合

- 语义自动批准 93.2%，视觉模型档位 `clip_status.available=false`；
- 可配图覆盖 128/8,080 = 1.58%，全量批跑未排期；
- 队列剩 137 张未判（通过率 13.6%，期望再得约 18 张）；
- 设备端尚未复验新入库词条：模拟器上的演示会话在上一轮排查网络时被清掉，需重新登录才能看到词卡配图；
- `CLIENT_TOKEN` 仍为空，中间件短路。

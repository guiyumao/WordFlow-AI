# 11 验收矩阵（1.7.1，截至 2026-12-16 09:20）

状态词只用 PASS / PARTIAL / FAIL / BLOCKED / NOT TESTED / MOCK ONLY。

| # | 要求 | 实现 | 证据 | 状态 |
|---|---|---|---|---|
| 1 | 义项级标识 word+sense+variant | `scene_identity.asset_id` / `SceneAssetKey` | 三向量交叉一致；HTTP `dog→c1450b48815305c9` | PASS |
| 2 | 中文释义退出缓存键 | 键内仅 pipeline/word/sense/variant | 单测 `test_asset_id_ignores_page_text_and_separates_senses` | PASS |
| 3 | 预下载与词卡同键 | 两端同公式 + key 校验 + 旧缓存清理 | `cached=true/same_key=true` | PASS |
| 4 | 换一张不复用同图 | 槽位表 + sha1/dHash 去重 | `distinct=5 of 5`；单测 409 | PASS |
| 5 | 换一张耗尽语义 | 缓存命中不再清屏；服务端 409 仍走 notice | 设备：v0→v4 五个不同图注，第 5 次保留上一张 + Toast「没有找到新的配图，可稍后再试」 | PASS |
| 6 | 竖图不切头 | `SceneGeometry` 锚点 + 图框固定 216dp | 3000×4000 竖图在固定框内显示完整建筑与主体，图框 bounds 五次切换恒定 `[84,831][996,1398]` | PASS |
| 7 | 错误/不适合图片不外发 | 审核闸门 + 隔离区 + 复核 | 103 批准中撤 7；`_quarantine` 102 | PASS |
| 8 | 内容安全（政治标语/脏话） | 四类词表 + 集会降级 | `deny/opinion` 不再批准 | PASS |
| 9 | 语义达意 >95% | 自动批准 93.2% + 文章闸门 + 同名实体邻位规则 | 读图 7/103 错；邻位规则对历史库存 0 影响、对新批次自动剔除 6/15 噪声 | FAIL（仍差 1.8 个点，需视觉模型） |
| 10 | 全量资源建设 | 清单按 scope 分档 + 跨字母抽样批跑 + 人审回写 | 可配图 8,080 词；批次 A 0/40（虚词）；批次 B 8/30；人审入库 22 | PARTIAL（覆盖 128/8,080 = 1.58%，manifest `word_coverage_illustratable 0.0158`） |
| 11 | 义项覆盖 13,330（可配图口径） | 义项级接口 + 例句门槛 | `senses_with_approved_picture 167`、`sense_coverage_illustratable 0.0116` | PARTIAL |
| 12 | 检索/生成/下载失败可分诊 | `classify_status` + 熔断 + 消息 | 单测 3 条 + 真实 503 消息 | PASS |
| 13 | 客户端令牌真实生效 | 中间件已存在，`.env` 仍为空 | 配置后无 token=401；默认短路 | FAIL（未改配置，需拍板） |
| 14 | 版本号 1.7.1/21 | `build.gradle.kts` | `aapt2 dump badging` → 21 / 1.7.1 | PASS |
| 15 | 交付物一致 | `outputs/…v1.7.1….apk` | 64,009,023 B；SHA256 `09DD45C4…4974` | PASS |
| 16 | 后端回归 | `pytest -q` | 102 passed, 5 skipped | PASS |
| 17 | Android 回归 | `testDebugUnitTest --offline` | 33 XML / 187 tests / 0 failures | PASS |
| 18 | 真机（模拟器 API 37 / Android 17）验收 | `tools/device-acceptance.ps1` + uiautomator | 首页→词库→bank→场景记忆全走通；换一张链路见 #5 | PASS |
| 18b | 端上真实联网取图 | `adb reverse tcp:8002` + 127.0.0.1 | `GET …scene-image?word=algorithm` 200（16.7 s，key `e28495ddc48191a7`）→ 文件端点 200（27,128 B）→ 出图；二次打开 0 请求命中缓存 | PASS |
| 18c | 「语义待复核」标注上屏 | `@SerializedName` 修正 DTO 驼峰/snake_case | 图注实际显示「AI 生成配图｜语义待复核」 | PASS |
| 19 | 视觉模型档位 | `clip_status` 接口就绪 | `available=false`（权重来源未定） | NOT TESTED |
| 20 | 文档真实性 | 本目录 00–13 | 数字均来自命令输出 | PASS |
| 21 | 人审回写（REVIEW→APPROVED） | `scene_build.py review` 的 `accepts` + `_promote` | 22 张入库并立即可服务；单测 `test_a_human_verdict_accepts_a_queued_picture` 等 4 条 | PASS |
| 22 | 复核队列真实通过率 | 三张 54 格拼图（162 张）逐张判 | 通过 22 / 162 = 13.6%，隔离 140；队列剩 137 | PASS（结论是队列≈噪声） |
| 23 | 署名与许可不外推 | promote 继承队列侧车里的 license/author，无许可拒绝入库 | 上屏「Christian Ferrer｜CC BY 4.0」「KUHT｜Public domain」；此前会写「未署名｜CC」 | PASS |
| 24 | 槽位跨进程安全 | 槽位文件 mtime 重读、按 word#sense 单键写、`_free_slot` 防撞、`reconcile` 回植 | 曾发生一次覆盖：address/measure/burger 三词图片与侧车被生成图顶掉（不可恢复）；修复后 reconcile 回植 19 张、复验全部 APPROVED | PASS（含事故） |
| 25 | 验收脚本自带隧道 | `device-acceptance.ps1 -Network` 建 adb reverse + 读端点 + cmd 重定向截图 | 实跑输出 `adb reverse: tcp:8002 tcp:8002`、`app endpoint: 127.0.0.1 (tunnel usable)`、versionCode 21 / 1.7.1 | PASS |

## 一句话结论

**PARTIAL，仍不建议发布**：配图链路（缓存键、审核闸门、内容安全、换一张、竖图、端上联网、待复核标注、人审回写）已在设备与真实 HTTP 上闭环；但语义自动批准 93.2% 未过 95% 门禁、可配图覆盖率仅 1.58%、复核队列人审通过率仅 13.6%（说明检索层质量是根因，不是队列积压）、客户端令牌未开启，这四项仍是 NO-GO 依据。

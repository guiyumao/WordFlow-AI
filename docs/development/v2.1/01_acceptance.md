# V2.1 教练闭环 · 验收记录（2026-12-16）

## 自动化

| 检查 | 结果 |
| --- | --- |
| 后端全量 `pytest -q` | 123 passed / 5 skipped |
| 其中教练模块 `tests/test_coach.py` | 20 passed |
| Android `testDebugUnitTest` | 187 tests / 0 failures |
| APK | `app-debug.apk` 64,015,256 B |

本轮新增/加严的用例：

- `test_one_marathon_session_is_capped_at_recognition`：单日刷满也只到 Lv.2；
- `test_spelling_alone_never_promotes_past_recognition`：只有拼写不足以越过 Lv.1；
- `test_scenario_reply_stays_english_and_never_leaks_chinese_place_names`：AI 回复不得混入中文地点名；
- `test_single_word_challenge_is_padded_towards_a_real_conversation`：单词挑战会补齐到 3 个目标词，且功能词不入选；
- `test_understanding_needs_context_and_not_only_ears`：只有听音没有语境理解，停在 Lv.3；补上语境后升 Lv.4；
- `test_using_the_word_without_a_sentence_earns_nothing`：单词堆叠不产生 usage 证据；
- `test_copying_the_hint_is_marked_as_hinted`：照提示念的句子记 hint，不算无提示运用；
- `test_a_nonsense_turn_is_not_credited_and_lowers_the_usage_score`：无意义回答被拒并压低正确率；
- `test_the_same_evidence_posted_twice_is_deduplicated`：重复提交不重复计次；
- API 端到端追加断言：`turns` 返回的 `reply` 不含中文字符。

## 第三方独立验收（`evidence/coach-independent-1216/report.md`）后的整改实测

| 问题 | 整改 | 设备复核 |
| --- | --- | --- |
| P0 普通学习不写证据，永远停在 Lv.1 | 首页 Learn 按问答类型上报（拼写→拼写、其余→词义识别）；听写、复习自评、训练页同样上报；离线进队列补传 | 在 Learn 答错 compromise 一题后，服务端立即多出一条 `compromise / recognition / outcome=0` 证据；训练页连做 3 题后，bank 的单词拼写从 3 次涨到 5 次 |
| P0 无意义回答也算独立运用 | 少于 4 词、单词重复 ≥3 次、不同词占比 <50% 一律拒绝；被拒时写 `outcome=false` | 发送 `bank bank bank bank`：回复 “I need a full sentence…”，评语「自然度 30/100 · 还没用上 · "bank"重复了 4 次」，清单未打勾 |
| P1 五级只有四维 | 新增「语境理解」，Lv.4/Lv.5 门槛接入 | 词卡出现第五行「语境理解 · 无记录」，`mastery` 返回 5 维 |
| P1 诊断只给建议不给练法 | 训练页 CoachDrillActivity（拼写/听音/语境三轮），诊断每条 finding 带「▶ 开始」 | 点「▶ 开始「无提示主动回忆」」进入训练页，3 题答完显示「3 / 3 题正确」并提示隔天复测 |
| P1 离线声明与实现不符 | 训练页完全离线（本地词库 + TTS）；证据离线入队 `coach.evidence.queue`，打开词卡或下次上报时补传 | 代码路径已验证，未在断网设备上做端到端回归 |

## 本轮实测截图（`.work/device/`）

| 截图 | 内容 |
| --- | --- |
| `qa-01.png` | bank 词卡：五维进度 + 封顶说明 + 证据 14 条 |
| `qa-03.png` | 诊断弹窗：`【优先】证据都在同一天，等级不再往上走` + `▶ 开始「无提示主动回忆」` |
| `qa-04 / qa-05 / qa-06.png` | 拼写训练三题与汇总（3/3 正确，提示隔天复测才升级） |
| `qa-10.png` | 训练题干只给中文释义「银行」，不再把 bank 印在标题下 |
| `qa-11.png` | 乱答被拒：整句要求的英文回复 + `"bank"重复了 4 次` |
| `qa-12.png` | 完整句 `Could I confirm my hotel reservation` 记账 confirm、hotel |

## 首轮模拟器实测（整改前，保留作对照）

| 步骤 | 截图 | 观察 |
| --- | --- | --- |
| 词卡掌握度（有数据） | `coach-10.png` | 阶梯 初识●识记●回忆○理解○运用○；词义识别 83%·4 次、拼写 80%·3 次、听音/运用无记录；封顶说明文案出现 |
| 记忆诊断 | `coach-12.png` | 【关注】认识但没用过，附 because + 3 步训练 + 本轮优先项 |
| 场景挑战首屏 | `coach-13.png` | 纽约酒店·入住挑战，清单 1 个词，AI 开场，任务目标可见 |
| 说出目标词 | `coach-15/16.png` | 自然度 56 → 82/100，记账 bank，清单打勾，任务完成 |
| 多词挑战 | `coach-19/20.png` | 清单变成 bank/confirm/hotel；两轮分别记账，完成后输入行隐藏 |
| 全词一句话完成 | `coach-22.png` | 评语「记账 bank、confirm、hotel · 全部目标词都用上了」「任务完成」 |
| 回看词卡 | `coach-21.png` | 场景运用涨到 83%·4 次，证据总数 11 条（闭环生效） |

## 本轮修掉的真机缺陷

1. **AI 回复混中文**：完成句原本拼的是界面用中文地点名（`your 酒店大堂前台 is sorted`）。改为模板自带英文地点名（hotel front desk / boarding desk / counter / interview room / triage desk），并加断言禁止回复出现中文字符。
2. **单词挑战一句话通关**：单词详情进入的挑战只有一个目标词，说一句就完成，等于给 usage 证据开后门。改为不足 3 词时用该账号已学词补齐，`extra_words` 随响应下发。
3. **完成态自相矛盾**：同一块评语既说「任务完成」又说「还没用上 bank、confirm」。完成时改列「全部目标词都用上了」，并把输入行隐藏、收起键盘，避免继续刷证据。
4. **训练页闪退**：补齐中文释义时在主线程读 Room，触发 `Cannot access database on the main thread`；改为 diskIO 读取后回主线程重画。
5. **训练题干自带答案**：拼写/听音训练把 `bank` 印在标题下，等于把答案摊开；改为拼写只给中文释义、听音什么都不给。
6. **去重窗口吞训练**：90 秒窗口把同一单词连续三轮拼写中的后两轮当重复提交；缩短到 10 秒，只挡重复上传。
7. **诊断弹窗空白**：findings 为空时弹窗只有按钮；补空态说明，并在「证据集中在同一天」时生成一条可执行的 finding。

## 未覆盖 / 下一步

- 语音输入（按住说话）未接入，当前只有文字输入。
- 真实手机未验收，仅模拟器；跨天升级路径（Lv.3 需 ≥2 天）只由单元测试验证，未做真实跨日回归。
- 场景模板 5 个，覆盖酒店/机场/咖啡/面试/医院；悬疑、校园、环球等题材未做。
- 第二至四阶段（个性化每日任务、连续剧情、知识星球、学习伙伴）未开工。

## 第二轮验收整改复验（2026-12-16）

| 用例 | 结果 |
| --- | --- |
| 语境训练（algorithm，从词卡诊断进入） | 三题完成，题干 `The ____ sorts the list.` + 4 个有效选项；数据库新增 3 条 `reading`，同一时段三条都在 |
| 拼写训练（algorithm） | 三题全对 → 3 条 `spelling`，hint 1/0/0，证明不再合并同轮证据 |
| 首次安装冷启动（`pm clear` 后首启） | 首页正常，词库 8 包 / 8231 词，进入真题页后 `exam_paper` 6 条，logcat 无 SQLITE_BUSY、无 SQLiteException |
| 场景门禁（设备 UI，hotel，目标词 bank/confirm/hotel） | `I bank confirm hotel` → 三词全部打勾但不完成，回复 "You used the words, but I still don't know what you need..."；随后 `Could I confirm my hotel reservation, and pay by bank card?` → 完成，自然度 86/100 |
| 后端全量 | `pytest -q` 125 passed / 5 skipped（含 attempt 幂等、离线答题时间、堆词不算完成任务） |
| Android 单测 / lint | `testDebugUnitTest` 187 通过 0 失败；`lintDebug` 0 errors / 503 warnings |

截图：`.work/device/final/gate-blocked.png`（堆词被拦）、`qa-13.png`（语境训练四选项）、`qa-14.png`（语境训练 3/3）。

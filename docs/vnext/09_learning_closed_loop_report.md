# 学习业务闭环报告（WF-VNEXT 本轮）

- 日期：2026-12-09
- 判定口径：每条闭环必须有「实际操作 → 页面/数据结果 → 持久化验证」，**多条孤立单测不算一条闭环**。
- 汇总：**PASS 2 · PARTIAL 7 · MOCK_ONLY 1 · BLOCKED 1 · NOT_IMPLEMENTED 1**

---

## 1. 逐条结论

| 编号 | 闭环 | 结论 | 真实证据（测试方法 / 手工验证） | 缺什么 |
|---|---|---|---|---|
| E2E-01 | 新用户初始化 | **PARTIAL** | `ThemeSettingsRestoreDefaultTest.restoreDefaultPersistsEveryAppearanceValueAndRebuildsDefaultControls`；`CheckInDaoTest.achievementsAreSeededForFreshInstall`（首装种子）；设备实机冷启动首屏正常（`evidence/WF-VNEXT/ui/home-tech-final.png`） | 「设置目标 → 选择词包 → 生成计划 → 首次学习」无一条端到端用例串起来 |
| E2E-02 | 单词学习 | **PARTIAL** | `ReviewPersistenceTest.roomRetainsTwentyWordsAndBothGenerationsOfRatingsAfterReopen`；手工：词汇页 → `address` → 详情页多义项/例句/词根词缀正常（`tts-feedback-toast.png`） | 发音只验证了 TTS 引擎绑定，未验证可闻；FSRS 更新后的「下次复习时间」无 UI 断言 |
| E2E-03 | 到期复习 + 撤销 | **PASS** | `undoRestoresPriorCardAndReleasesDailySlotAfterSyncAcknowledgement`：撤销后卡片状态与每日名额同时回退 | — |
| E2E-04 | 词汇资源导入 | **PARTIAL** | `importsLargeCsvAndFindsEnglishOrChineseAcrossPages`：大 CSV 导入 + 去重 + 中英跨页检索 | 无导入预览 / 字段校验报告 / 事务回滚 UI；重复导入无计数核对 |
| E2E-05 | 完整模考 | **PARTIAL** | `randomSessionRestoresExactQuestionsAnswersAndTimer`：题目、答案、计时精确恢复 | **未覆盖进程被系统杀死**；交卷评分与历史记录无一条测试；题源仅 3 题 |
| E2E-06 | 逐题练习与错题 | **PARTIAL** | `practiceDraftResumesByIdAndKeepsMockCompletionSeparate`：练习草稿按 id 续答、与模考完成状态隔离 | 错题 → 错题本 → 重练 → 掌握状态更新未打通；无「加入错题本」后回流学习的断言 |
| E2E-07 | AI 语境分析 | **BLOCKED** | 路由 `/ai/context` 存在，preview 分支可返回结构 | 无模型凭证；未调用 |
| E2E-08 | 写作与翻译 | **MOCK_ONLY** | `ai/writing/correct` 有 preview 响应与 `ai_practice_record` 落库；`tests/test_ai_modules.py` 断言 `style_suggestions` 字段存在 | 翻译训练无独立入口；无真实反馈；原文/修订版本对比未验证 |
| E2E-09 | 语音与口语 | **BLOCKED** | TTS 部分：`TextToSpeech: Sucessfully bound to com.google.android.tts` + en-us 语音包加载（`evidence/WF-VNEXT/voice/tts-bind-and-voice-data.log`） | 录音、ASR、跟读评分全部无实现；无麦克风真机 |
| E2E-10 | 动态学习计划 | **PARTIAL**（修正） | `learning_plan` 表存在（`active_pack_id / daily_new_limit / daily_review_limit / target_exam_date`）；首页实机显示「今日学习计划 · KAOYAN_1」「今日新词 / 待复习」「开始学习 / 复习」「调整计划」 | 单行配置，非「每日任务」；无多类型任务（听力/写作/口语/真题）、无推荐原因、无调整原因、无历史目标语义 |
| E2E-11 | 备份与恢复 | **PASS** | `backupRoundTripIncludesReviewedWordsAndPreservesConnectionSettings`：学习记录往返 + `assertFalse(backup.contains("source-test-token"))` + 恢复不覆盖目标 `client_token` / `server_url` | — |
| E2E-12 | 诊断与计划优化 | **NOT_IMPLEMENTED** | 首页有「AI 今日推荐」「本周学习趋势」占位文案 | 无聚合事件、无诊断、无推荐任务回流 |

---

## 2. 本轮对既有判定的两处修正

### 2.1 E2E-10 从 NOT_IMPLEMENTED 改为 PARTIAL

上一版报告写「学习计划 NOT_IMPLEMENTED」是**不准确的**。实际代码存在：

- `LearningPlanEntity`（`learning_plan` 单行表）：活跃词包、每日新词上限、每日复习上限、目标考试日期、更新时间；
- `ReviewRepository.observeLearningPlan() / saveLearningPlan()`；
- 首页真实渲染「今日学习计划」卡片与「今日新词 / 待复习」计数、以及「调整计划」入口。

但它离 P6 的要求仍有实质差距，因此只能是 PARTIAL：

| P6.2 要求 | 现状 |
|---|---|
| 每日任务（多类型：新词/复习/阅读/听力/口语/写作/翻译/真题/AI） | 只有「新词数 + 复习数」两个计数，无任务实体 |
| 每个任务含推荐原因、预计耗时、完成条件、优先级 | 全无 |
| P6.3 动态调整（未完成/连续中断/复习堆积/改考期）并告知原因 | 只有用户手动改上限，无自动调整与原因说明 |
| P6.6 历史目标语义（改目标不重算历史完成率） | 单行表覆盖写，**历史目标直接丢失** |
| P6.4 错题驱动 | 无 |

其中「历史目标被覆盖」是可验证的真实缺陷：`learning_plan` 主键固定为 `id = 1`，`saveLearningPlan` 直接 `REPLACE`，改目标即抹掉旧值，历史完成率无从按当周目标计算。

### 2.2 E2E-09 从「整体 BLOCKED」细化为「TTS 可用 + ASR 缺失」

TTS 不是「未验证」，而是**已验证引擎绑定与语音资源加载成功**（日志见证据目录）。真正缺失的是采集与识别。这一区分决定了 G07 的关闭路径：不需要买服务，先做系统 `SpeechRecognizer` 即可完成「跟读匹配」，只有音素级评分才需要付费能力。

---

## 3. 缺口的结构性原因（不是「没写代码」这么简单）

```
   词库(10词) ──┐
   题库(3题) ───┼──► 没有足够真实内容 → 学习时长/正确率/薄弱点样本不足
   音频(0个) ───┤                                      │
   AI(0次) ─────┘                                      ▼
                                          诊断与推荐无从产生（E2E-12）
                                                       │
   学习计划仅两计数 ─────────────────────────────────────┘
```

即：**E2E-12 / E2E-10 的完整闭环，被 P1（词库）、P2（题库）、P4（AI）的真实内容缺口卡住**。先做计划引擎只能得到「结构正确但数据为空」的假联动。这与主提示词里「不要增加功能数量，而要形成真实闭环」的目标一致：**内容先行，联动随后**。

---

## 4. 补齐闭环建议顺序（按依赖，不按编号）

1. **E2E-04 收尾**：导入预览 + 校验报告 + 重复导入计数核对（纯工程，无外部依赖）。
2. **E2E-05 补两项**：进程被杀后续答（`am kill` + 重启断言）、交卷评分与历史记录断言。需要先有 ≥10 题的 `ORIGINAL_MOCK` 卷（原创，不涉授权）。
3. **E2E-06 打通**：错题本 → 专项练习 → 掌握状态，复用现有 `wrong_questions` 路由。
4. **E2E-02/03 加固**：给「下次复习时间」「四档评分预览间隔」加 UI 断言。
5. **E2E-09 第一步**：`SpeechRecognizer` 跟读匹配（无需付费），先把录音→识别→比对跑通。
6. **E2E-12**：等 1–5 产生真实数据后再做，否则等于用空数据编诊断。

---

## 5. 没有做的事

- 没有用「多个单测通过」冒充「一条业务闭环通过」。
- 没有为了让 E2E-05 变绿而缩小断言范围。
- 没有在报告里把 PARTIAL 写成 PASS，也没有隐瞒 E2E-05 缺「进程被杀」这一项。

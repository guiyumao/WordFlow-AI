# 23 功能与前端界面规格（V1.3 现状快照 · 供生成下一步提示词）

> 用途：这份文档描述「现在这个工程到底有什么、每个界面长什么样、数据怎么走、哪些已验证哪些没有」。
> 把它贴给 AI 当上下文，比贴代码更省 token，也比口头描述更少歧义。
> 快照时间：2026-12-12；代码规模：137 个 Java 文件、35 个布局、188 条字符串、Room 24 张表（version 14）、服务端 20 张表 / 46 个路由。

---

## 1. 工程与技术栈（不可改的部分先立住）

| 项 | 事实 |
|---|---|
| 工程根 | `C:\Users\wdx\AndroidStudioProjects\MyApplication2` |
| 客户端 | Java + XML 布局 + ViewBinding，**无 Kotlin、无 Compose**（`compileDebugKotlin NO-SOURCE`） |
| 构建 | Gradle（`gradlew.bat assembleDebug`），compileSdk 37 / minSdk 26 / Java 17；**不使用 Maven** |
| 架构 | 单 Activity（`MainActivity`）+ 5 个 Fragment + 若干二级 Activity；MVVM（ViewModel + Repository + Room DAO），单向数据流 |
| 本地库 | Room 多文件：访客库 `wordflow_ai.db`，账号库 `wordflow_ai_<sha256(username)前6字节>.db` |
| 服务端 | `wordflow-backend`：Python 3.13 + FastAPI 0.165 + SQLAlchemy 2.1 + Alembic（head 0004）+ PostgreSQL 17.7（便携集群 127.0.0.1:5432） |
| 认证 | 自写：scrypt 口令哈希 + 手写 HS256 JWT（access 30 分钟 / refresh 30 天，refresh 轮换） |
| 网络 | Retrofit + OkHttp，`RetrofitClient` 统一发号；baseUrl 存 SharedPreferences（`wordflow_connection`）+ Room 行双写 |
| 主题 | 8 套一级主题 + 跟随系统 + 玻璃质感/透明度/字号/行距/动效/触觉 6 个可调项（`ThemeManager`） |
| 硬约束 | 不删原有学习功能、不引会员/支付/广告、不重写工程、不伪造测试结论、不混淆 SQLite 与 PostgreSQL、不把一台模拟器当两台真机 |

---

## 2. 功能地图（按底部 5 个 Tab + 跨模块能力）

### 2.1 首页（`HomeFragment` / `fragment_home.xml`）—— 每日入口
从上到下 7 块：
1. 问候 + 日期 + 「今日评分 N 次 ›」（点击跳学习数据中心）。
2. **签到卡**：连续天数、本月天数、7 天圆点条、今日目标进度条（`pb_checkin_goal`）、「签到」按钮（`btn_checkin`）、「查看日历」（`btn_checkin_calendar`）。签到成功弹 `dialog_checkin_result`（连续天数/本月累计/解锁成就/中英双语句子/「开始学习」）。
3. **今日学习计划卡**：新词数 `tv_home_new_count`、待复习数 `tv_home_due_count`、「开始学习 / 复习」`btn_start_learn`、「仅复习」`btn_start_review_only`、「调整计划」`btn_edit_plan`。
4. **今日任务引擎卡**（与上面词卡计数相互独立）：任务摘要 `tv_task_summary`、一句理由 `tv_task_reason`、「查看今日任务」`btn_open_today_plan`、「学习诊断」`btn_open_diagnosis`。
5. 快捷入口两宫格：AI 推荐（`card_home_ai`）、真题（`card_home_exam`）。
6. 本周学习趋势：文字摘要 `tv_home_stats_body` + 「查看学习数据中心 ›」`btn_home_stats_more`。
7. 底部导航：首页 / 词汇 / 真题 / AI学习 / 我的。

状态：PASS（首页渲染、签到成功、数据按账号隔离均实测）。

### 2.2 词汇（`VocabularyFragment` / `fragment_vocabulary.xml`）
- 顶部：生词本计数 `tv_wordbook_badge`、导入按钮 `btn_import_words`、搜索框 `et_word_search`。
- 三段筛选：列表模式 `cg_list_mode`（全部词库 / 生词本 / 收藏夹）→ 词包 `cg_packs` → 词性 `cg_pos`（不限/n/v/adj…）+ CEFR 按钮 `btn_cefr`。
- 列表：`rv_words`（item：单词、音标、CEFR 徽标、释义、发音按钮、加入生词本按钮）+ 分页 `btn_previous_words` / `tv_word_page` / `btn_next_words` + 空态 `tv_empty_words`。
- 二级页 **词详情** `WordDetailActivity`：词包徽标、收藏、单词、CEFR、美音/英音两个发音按钮、跟读入口 `btn_shadowing`、词根词缀 `tv_root_affix`、义项列表 `container_senses`、例句 `container_examples`、掌握度滑杆 `seek_mastery`、词单管理 `btn_manage_collections`、底部加入生词本 `btn_toggle_wordbook`。
- 二级页 **单词训练** `WordStudyActivity`：顶部进度条 `progress_study` + `tv_study_counter`（如 `4 / 5`）+ 撤销 `btn_undo_rating`；卡片正面单词/音标/「点击卡片或下方按钮查看释义」`tv_tap_hint`，背面义项/例句/词根 `layout_card_back`；发音 `btn_card_speak`；底部四档评分 `btn_rate_again`（生疏·1 分钟）、`btn_rate_hard`（困难·5 分钟）、`btn_rate_good`（掌握·3 天）、`btn_rate_easy`（简单·15 天）；完成页 `layout_study_done` + `btn_finish_done`。

状态：PASS（导入、筛选、列表、详情、训练评分、UI 实测产生 progress 行并同步到 PG）。词库与真题仍是工程内示例资源（G19 MISSING）。

### 2.3 真题（`ExamFragment` / `fragment_exam.xml`）
- 顶部：错题本入口 `btn_wrong_book`（显示未解决错题数）、未完成作答恢复横幅 `banner_resume_exam` / `btn_resume_exam`。
- 体系筛选 `cg_exam_systems`：全部 / 考研英语一 / 考研英语二 / CET4 / CET6。
- 模式：分节练习 `btn_mode_section`、随机练习 `btn_mode_random`、导入真题 `btn_import_paper`。
- 试卷列表 `rv_exam_papers` → 二级页 **试卷详情** `ExamPaperDetailActivity`：来源徽标、标题、摘要、音频提示、分节列表、历史作答、`btn_paper_practice`（练习）/ `btn_paper_mock`（模拟）。
- **答题页** `ExamSessionActivity`：计时 `tv_timer`、答题卡 `btn_answer_sheet`、原文材料卡（文中单词可点查并加生词本）、题干、客观题 `rg_options`、主观题 `et_subjective_answer`、「上一题/下一题/交卷」、退出暂存 `btn_exit_exam`。
- **解析页** `ExamExplanationActivity`：题干、答案对比、AI 解析流式结果、「☆ 收藏」、底部追问输入 `et_follow_up`（追问走 LLM，无 Key 时提示未配置）。
- **错题本** `WrongQuestionActivity`：错题列表 `rv_wrong_questions`、一键重练 `btn_retry_all_wrong`、空态。

状态：PARTIAL（答题、交卷、错题落库属本地能力，本轮未逐项点验；解析与追问依赖 LLM → MOCK ONLY）。

### 2.4 AI 学习（`AILearningFragment` / `fragment_ai_learning.xml`）—— 6 张卡片
| 卡片 | 二级页 | 关键控件 | 能力 |
|---|---|---|---|
| AI 语境故事与测验 | `AIStoryActivity` | 目标词 `et_target_words`、主题 `et_theme`、体系 `sp_exam_system`、等级 `sp_cefr_level`、生成 `btn_generate_story`、朗读 `btn_read_aloud`、逐句列表、随堂题 | 把在学单词编成短文 + 翻译/语法点 + 测验 |
| AI 情景对话 | `AIDialogueActivity` | 场景 `sp_scenario`、难度 `sp_level`、开始 `btn_start_dialogue`、继续上次 `btn_resume_dialogue`、学习报告 `btn_dialogue_report`、消息列表 `container_messages`、输入/语音 `btn_voice_reply`/`btn_send` | 十大场景对话 + 实时纠错 + 报告 |
| AI 口语练习 | `AISpeakingActivity` | 模式 `sp_speaking_mode`、示范句、播放 `btn_play_ref`、ASR `btn_start_asr`、转写 `et_transcript`、分析 `btn_analyze_speaking`、报告区 | 语音识别 + 语法/自然度反馈 |
| AI 拍照识词 | `OcrActivity` | 拍照 `btn_take_photo`、相册 `btn_pick_gallery`、识别文本 `et_ocr_text`、筛生词 `btn_extract_unknown`、结果词容器 `container_ocr_words`、AI 语境 `btn_ocr_ai_context`、加入生词本 | ML Kit 离线 OCR → 生词 → 批量入库 |
| AI 写作批改 | `AIWritingActivity` | 文体 `sp_exam_type`、输入 `et_essay_input`、批改 `btn_correct_writing`、历史 `btn_writing_history`、报告区 | 区分语法错与润色建议 |
| AI 分级阅读 | `AIReadingActivity` | 等级 `sp_cefr`、体系 `sp_exam`、生成 `btn_generate_reading`、导入 `btn_import_reading`、历史、逐句正文、长难句剖析、读后题、朗读 | 分级文章 + 逐句讲解 |

状态：MOCK ONLY（后端 `llm_configured=false`，无 LLM Key；界面与接口链路都在，调用会返回未配置）。OCR 与 TTS/ASR 用设备本地能力，可离线跑。

### 2.5 我的（`ProfileFragment` / `fragment_profile.xml`）
从上到下：
1. 学习档案卡：连续签到 `tv_profile_streak`、总签到 `tv_profile_total`、本月学习时长 `tv_profile_month_words`、日历 `btn_profile_calendar`、成就 `btn_profile_achievements`、目标 `btn_profile_goal`。
2. 签到提醒状态 `tv_reminder_state`（`CheckInReminderWorker` 每日提醒）。
3. 主题入口 `btn_profile_theme` + 当前主题 `tv_theme_state` → `ThemeSettingsActivity`。
4. 学习数据中心 `btn_open_stats` → `StatisticsActivity`。
5. **账号与数据同步** `btn_account_sync` + 登录态 `tv_account_state`（如「已登录：uia1212a」/「未登录（访客模式）」）+ `btn_sync_now`（增量同步）。
6. 备份：导出 `btn_export_backup`、恢复 `btn_restore_backup`（本地 JSON，合并策略见 `BackupMergePlanner`）。
7. 服务器配置：`et_server_url`、`et_client_token`、`btn_save_config`（保存即热更新 RetrofitClient 缓存）。

状态：PASS（含账号态、地址持久化、备份导出/恢复）。

### 2.6 账号三条页（V1.3 新增）
| 页面 | 布局 | 控件 | 行为 |
|---|---|---|---|
| 登录 `LoginActivity` | `activity_login.xml` | `etUsername`/`etPassword`/`tvServerInfo`/`btnLogin`/`btnTestServer`/`btnGoRegister` | 登录 → JWT 落 SharedPreferences（AES-GCM 加密）→ 切到账号库 → 重启 UI；「测试服务器连接」打 `/health/ready` |
| 注册 `RegisterActivity` | `activity_register.xml` | `etUsername`/`etPassword`/`etPasswordConfirm`/`btnRegister` | 口令 ≥8 位；成功即登录 |
| 同步中心 `SyncCenterActivity` | `activity_account_sync.xml` | `tvAccount`/`tvServer`/`tvDevice`/`tvPending`/`tvSyncState`/`btnSyncNow`/`btnLogin`/`btnClaimLegacy`/`btnLogout` | 显示账号/服务器/设备 ID/待同步计数/游标；「立即同步」提交 WorkManager 并在 2.5 秒一轮最多 3 次刷新计数；「认领本机历史数据」把访客库复制进账号库；退出回访客模式 |

状态：PASS（设备实测：注册两个账号、切号隔离、退出、地址跨账号保留、push 计数与服务端一致）。

### 2.7 学习支撑页（非 Tab 内）
| 页面 | 作用 | 关键控件 | 状态 |
|---|---|---|---|
| `TodayPlanActivity` 今日计划 | 今日目标、计划进度、任务清单（`item_study_task`）、重新生成 `btn_regenerate`、改目标 `btn_edit_goal` | `tv_goal`/`pb_plan`/`container_tasks`/`tv_plan_reason` | PASS（本地 `PlanGenerator` 规则生成） |
| `DiagnosisActivity` 学习诊断 | 客观统计 + 规则结论 + 去今日任务 | `tv_stats`/`container_findings`/`btn_go_plan` | PASS（纯本地 `DiagnosisEngine`，不联网） |
| `StatisticsActivity` 学习数据中心 | 词汇指标、真题指标、近 7 天评分柱图（`WeeklyReviewChart`）、各词书掌握、薄弱点建议 | `tv_stats_vocab`/`tv_stats_exam`/`weekly_review_chart`/`tv_pack_stats`/`tv_weak_points` | PASS |
| `CheckInCalendarActivity` 签到月历 | 月历网格、当前/最长连续、本月天数与学习时长、成就墙（`item_achievement`）、日详情弹窗 | `layout_calendar_grid`/`tv_current_streak`/`layout_achievements` | PASS |
| `ThemeSettingsActivity` 主题 | 8 套主题卡片 + 4 页预览（首页/词汇/真题答题/AI 对话）+ 6 个开关/滑杆 | `theme_preview`/`chip_home`/`switch_dynamic_bg`/`seek_glass`/`btn_apply_theme` | PARTIAL（页面与预览已完成，未逐主题截图验收） |
| `ShadowingActivity` 跟读 | 示范句、常速/慢速播放、识别/录音两种模式、覆盖率与漏读高亮 | `pb_level`/`tv_coverage`/`tv_missed` | PARTIAL（本地 ASR 链路，未做回归） |

---

## 3. 视觉与交互规范（写新页面时必须遵守）

- **设计 token**：只用 `?attr/wf*`（`wfPrimary`/`wfAccent`/`wfTextPrimary`/`wfTextSecondary`/`wfDivider`/`wfOnPrimary`/`wfSurface…`），禁止硬编码 `#RRGGBB`；间距用 `@dimen/wf_space_*`。
- **卡片**：`@drawable/bg_glass_card` + `android:tag="wf_glass"`，由 `ThemeBackgroundView` 统一渲染玻璃/渐变背景。
- **按钮层级**：主操作 `bg_gradient_primary`；次操作 Material3 TonalButton；轻操作 TextButton（`?attr/wfAccent` 文字色）。
- **深浅色**：8 套主题里 tech/ink/dream 为深色，light/forest/sakura/mono/paper 为浅色；「跟随系统」只在浅色系统用 light、深色系统用 tech。
- **动效**：`switch_reduce_motion` 打开时必须降级为无动画；动效统一走 `ThemePreferences` 三开关（动画/触觉/动态背景）。
- **无障碍**：图标必须 `contentDescription`；点击热区不小于 44dp。
- **文案**：中文为主、英文术语保留原文；金额/会员/支付/广告相关文案一律不得出现。

---

## 4. 数据层现状

### 4.1 Room（24 实体，version 14）
`WordEntity`、`WordSenseEntity`、`WordExampleEntity`、`PackWordEntity`、`VocabularyPackEntity`、`WordCollectionEntity`、`WordCollectionItemEntity`、`UserWordProgressEntity`、`ReviewLogEntity`、`CheckInRecordEntity`、`AchievementEntity`、`UserAchievementEntity`、`LearningPlanEntity`、`DailyStudyPlanEntity`、`StudyTaskEntity`、`LearningGoalRevisionEntity`、`StudySessionEntity`、`StudyEventEntity`、`ExamPaperEntity`、`ExamAttemptEntity`、`WrongQuestionEntity`、`AIStoryEntity`、`AIPracticeRecordEntity`、`UserSettingEntity`。

要点：`UserWordProgressEntity` 内含 FSRS 状态（difficulty/stability/reps/lapses/due_at）+ `sync_status`；`ReviewLogEntity` 带 `algorithm_version`；`UserSettingEntity` 存服务器地址、主题、提醒等。

### 4.2 PostgreSQL（20 表，Alembic 0004）
`users`、`user_profiles`、`user_settings`、`user_devices`、`auth_sessions`、`login_logs`、`checkin_records`、`user_word_progress`、`user_wrong_question`、`review_log`、`exam_paper`、`exam_attempt`、`ai_story`、`ai_conversation`、`ai_conversation_message`、`ai_response_cache`、`token_usage_log`、`sync_operations`、`sync_changes`、`alembic_version`。

服务端**不含词库表**（词库在 Android 资源侧，属既有架构，不要擅自搬到服务端）。

---

## 5. 服务端接口清单（46 个）

| 分组 | 端点 |
|---|---|
| 健康/元信息 | `GET /health`、`/health/live`、`/health/ready`、`GET /settings` |
| 认证 | `POST /auth/register`、`/login`、`/refresh`、`/logout`、`GET /auth/me`、`PATCH /auth/profile`、`POST /auth/change-password`、`GET /auth/devices`、`DELETE /auth/devices/{id}`、`GET /auth/legacy-data`、`POST /auth/claim-legacy`、`DELETE /auth/account` |
| 管理 | `GET /admin/diagnostics`、`GET /admin/users`、`POST /admin/users/{id}/disable`、`POST /admin/users/{id}/revoke-sessions` |
| 同步 | `POST /sync/push`、`GET /sync/pull`、`GET /sync/status`、`POST /sync/bootstrap` |
| 学习上报 | `POST /reviews/submit`（**设备实际走的推送口**）、`GET /statistics/dashboard` |
| 真题 | `GET /exams/systems`、`/exams/papers`、`/exams/papers/{id}`、`POST /exams/papers/import`、`POST /exams/attempts`、`/attempts/{id}/answers`、`/attempts/{id}/submit`、`GET /exams/wrong-questions`、`POST /exams/wrong-questions/review` |
| AI | `POST /ai/stories`、`GET /ai/stories/{id}`、`POST /ai/context`、`POST /ai/exam/explain`、`POST /ai/conversations`、`/conversations/{id}/messages`、`GET /ai/conversations/{id}`、`POST /ai/speaking/analyze`、`/ai/writing/correct`、`/ai/reading/generate`、`/ai/ocr/analyze` |

认证方式：`Authorization: Bearer <access>`；可选 `X-Client-Token`。私有接口一律从 JWT 派生 `user_id`，忽略客户端传参。

---

## 6. 同步与账号机制（现状，别改错方向）

1. **本地权威**：所有学习行为先写 Room；`sync_status` 标记脏数据。
2. **推送**：`SyncWorker`（WorkManager 唯一任务）只推四类 —— `user_word_progress`、`review_log`、`exam_attempt`、`user_wrong_question`，走 `POST /api/v1/reviews/submit`；守卫是「有会话 + 当前库名 == 账号库名」，否则直接成功不发请求。
3. **拉取**：服务端有 `/sync/pull`、`/sync/bootstrap`，**设备侧没有入口**（UI 只有「立即同步」= push）。
4. **不参与同步**：`check_in_record`（实测 A 本地 1 条、服务端 0 条）、`study_event`、`achievement`。
5. **切号**：`AccountSession.login/logout` → `AppDatabase.switchToAccount(file)` → `rebuildForAccount()` → 重启 UI；访客库与各账号库永远并存，互不覆盖。
6. **地址**：`ConnectionPrefs`（SharedPreferences）保存 `server_url` / `client_token`，跨账号保留；Room 行存在时以 Room 为准。

---

## 7. 已验证 / 未验证（写提示词时把这句原样带上，避免 AI 夸大）

| 能力 | 状态 | 依据 |
|---|---|---|
| Android 构建 | PASS | `assembleDebug` 成功，APK 54 MB |
| 后端启动 + PG | PASS | `0.0.0.0:8002`、`db_ok=true`、20 表、alembic 0004 |
| 多用户注册/登录 | PASS | 探针 16/16 + 设备真实注册 uia1212a/uia1212b |
| 服务端数据隔离 | PASS | 跨用户写入被拒，B 计数恒 0 |
| 设备本地区隔（一账号一库） | PASS | A 库 3 条 progress、B 库 0 条，往返切换 A 数据复原 |
| 设备→服务端增量推送 | PARTIAL | progress/review 5/5、sync_changes 10；只覆盖推送方向 |
| 设备侧拉取 | NOT TESTED | UI 无入口 |
| 断网补传 | NOT TESTED | 未做断网演练 |
| 双真机跨设备 | NOT TESTED | 只有 emulator-5554 一台 |
| 备份/隔离恢复 | PASS | 60,854 B dump + 隔离库比对一致 |
| AI 六大能力 | MOCK ONLY | 无 LLM Key |
| 真实词库/真题 | MISSING | 仍为示例资源 |
| 8 主题 | PARTIAL | 代码路径完整，未逐主题截图 |

---

## 8. 已知缺口清单（下一步工作最可能落在这里）

1. 设备侧 `pull`（增量下发 → Room 合并 → UI 刷新）整条链路缺失。
2. `check_in_record` 不进同步队列，换设备后签到历史丢失。
3. `study_event` / `achievement` 未参与同步。
4. 单设备验证，缺第二台真机/第二个模拟器的跨设备用例。
5. 断网补传（离线产生脏数据 → 恢复网络 → 自动补传）无演练脚本与证据。
6. 词库与真题仍是示例资源；真题解析依赖 LLM。
7. 主题 8 套未逐主题截图；深色主题下的对比度未做无障碍校验。
8. 后端 PG 集成测试与设备证据共用一个库，跑测试会清空证据（需拆 `wordflow_pgtest`）。
9. 提醒（`CheckInReminderWorker`）只验存在，未验准点触发。
10. 同步失败重试/退避策略未做（当前失败即结束，等下次手动）。

---

## 9. 如果要写「下一步」的提示词，可直接复用的约束块

```
项目：WordFlow AI（C:\Users\wdx\AndroidStudioProjects\MyApplication2）
技术栈：Java + XML + ViewBinding + Room + Retrofit + FastAPI + PostgreSQL；禁止 Kotlin/Compose、禁止 Maven、禁止重写工程
本轮范围：<在此填本次要做的 1 件事>
必须遵守：
- 所有 UI 用 ?attr/wf* token 与 bg_glass_card，不硬编码颜色
- 学习数据先写 Room 再同步，本地权威不可绕过
- 私有接口从 JWT 派生 user_id，不接受客户端传 userId
- 不得新增会员/支付/广告
- 交付物落 docs/development/v1.3/，状态只能用 PASS/PARTIAL/FAIL/MISSING/MOCK ONLY/BLOCKED/NOT TESTED/N/A
- 必须真实改代码 + 起服务 + 跑测试 + 留证据（JSON + 截图），不得用 SQLite 结论冒充 PostgreSQL
验收：<在此填可机检的判定条件，例：换账号后 A 的 progress 条数不变、pull 后 B 设备出现 A 的 3 条 progress>
```

---

## 10. 文档索引（同目录 `docs/development/v1.3/`）

`00` 基线 · `01` 追踪 · `02` 数据库架构 · `03` PG 部署 · `04` 数据字典 · `05` 迁移报告 · `06` 认证设计 · `07` 用户数据隔离 · `08` 同步协议 · `09` 冲突策略 · `10` 局域网部署 · `11` Android 网络配置 · `12` Docker（BLOCKED）· `13` 备份恢复 · `14` 安全审计 · `15` PG 测试报告 · `16` 局域网 E2E · `17` 学习功能回归 · `18` 主题覆盖 · `19` 云端部署 · `20` 最终验收 · `21` 剩余阻塞 · `22` 缺陷修复 · `23` 本文件 · `er_diagram.md`。

证据：`evidence/lan_e2e.json`、`evidence/backup_restore.json`、`evidence/device_account_sync.json`，截图 `evidence/screenshots/01–12`。

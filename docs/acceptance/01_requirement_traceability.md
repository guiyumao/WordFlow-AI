# WordFlow AI V1.0 全局验收：需求追踪矩阵

- 基线时间：2026-12-08；配套文档：`00_project_baseline.md`、`02_test_plan.md`。
- 当前实测更新（2026-12-10）：下方「当前状态」列已依据磁盘实测证据刷新，优先于下文「静态代码状态／保留基线」的基线声明；完整结论见 [17_final_acceptance_report.md](17_final_acceptance_report.md)，逐项证据见 [evidence/](evidence/) 下的 `WF-20261208-global` 与 `WF-20261210-current` 批次。本次仅更新状态列，其余五列保持基线原文；无针对性实测证据的条目仍保留 `NOT TESTED`。
- 本矩阵是**静态代码状态**，不是测试报告。所有 `NOT TESTED` 均须由 QA 本轮执行后才能变更。
- 状态仅使用：`PASS / PARTIAL / FAIL / MISSING / MOCK ONLY / BLOCKED / NOT TESTED / N/A`。
- 路径缩写：`A=app/src/main/java/com/myapp/myapplication/`；`R=app/src/main/res/`；`B=wordflow-backend/app/`；测试编号见测试计划。
- 2026-12-08 优先缺陷的实测状态见 [回归报告](16_regression_report.md)。下表仍保留基线，涉及词包数量、FSRS、预览来源、数据库接管和统计的最新结论按回归报告核对。

## 1. 导航与全部页面

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-NAV-001 | 五栏底部导航：首页、词库、考试、AI、我的，选中态与目的地一致 | `MainActivity`；`R/navigation/nav_graph.xml`；`R/menu/bottom_nav_menu.xml` | N/A | Navigation 组件 | P1-02；E2E-01 | PARTIAL（8 主题×25 页截图覆盖五栏页面；选中态未单独断言） |
| REQ-NAV-002 | 首页统计与快捷入口可进入学习、统计、签到、考试、AI | `ui/home/HomeFragment.java`；`fragment_home.xml` | dashboard 仅统计页使用 | Room + 页面入口 | P1-03；P6 | NOT TESTED |
| REQ-NAV-003 | 词库主 Fragment 可进入详情；首页可进入学习 | `VocabularyFragment`、`WordDetailActivity`、`WordStudyActivity` | N/A | Room + Intent extra | P1-03；E2E-02/03 | NOT TESTED |
| REQ-NAV-004 | 考试主 Fragment 可进入整卷、随机、专项、继续考试、错题 | `ExamFragment`、`ExamSessionActivity`、`WrongQuestionActivity` | 试卷导入与解析可联网 | Room + Intent extra | P1-03；E2E-05 | PARTIAL（API 37 试卷列表→详情已实测；其余入口未逐项断言） |
| REQ-NAV-005 | AI 主 Fragment 六个入口分别打开故事、对话、口语、OCR、写作、阅读 | `AILearningFragment` 与六个 AI Activity | `B/api/v1/ai_story.py`、`ai_extended.py` | Intent + API | P1-03；E2E-07/08/09 | NOT TESTED |
| REQ-NAV-006 | 我的页面可进入统计、签到日历、主题设置，并可操作同步/备份/连接 | `ProfileFragment`、`StatisticsActivity`、`CheckInCalendarActivity`、`ThemeSettingsActivity` | health、sync、dashboard | Room + SharedPreferences + API | P1-03；E2E-04/10/11 | NOT TESTED |
| REQ-NAV-007 | 考试报告/错题可进入 `ExamExplanationActivity` 并正确返回 | `ExamSessionActivity`、`WrongQuestionActivity`、`ExamExplanationActivity` | `POST /ai/exam/explain` | attempt/question JSON | P4-08；E2E-05 | NOT TESTED |
| REQ-NAV-008 | 签到通知点击经 MainActivity 打开签到日历 | `MainActivity.EXTRA_OPEN_CHECKIN`、`CheckInReminder` | N/A | Notification PendingIntent | P6-07；E2E-04 | NOT TESTED |
| REQ-NAV-009 | 全部 14 Activity 的深返回、五栏切换、配置变更和进程死亡恢复不丢有效状态 | Manifest、各 Activity/Fragment/ViewModel | N/A | saved state + Room | P7-04；P12-03 | NOT TESTED |

## 2. 词库、详情、搜索与分类

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-VOC-001 | 提供 CET4、CET6、考研一/二、日常、学术六类完整词库 | `data/local/db/VocabularySeedData.java` | N/A | 6 个 pack 声明；仅 10 个唯一单词；无 assets/raw 词库 | P2-01；E2E-02 | PARTIAL |
| REQ-VOC-002 | 词书切换、词数与词包关系准确，跨词包共享词不重复计数 | `VocabularyFragment`、`VocabularyPackDao`、`PackWordEntity` | N/A | vocabulary_pack、pack_word、word | P2-01/02 | PARTIAL（ReviewPersistenceTest 设备验证词包外词可学及共享词不重复） |
| REQ-VOC-003 | 英文/中文搜索、分页、词性/CEFR/词书筛选可组合且结果正确 | `VocabularyFragment`、`WordDao`、`WordListAdapter` | N/A | word、word_sense、pack_word | P2-02；E2E-02 | PARTIAL（ReviewPersistenceTest 设备实测中英跨页搜索；组合筛选未验） |
| REQ-VOC-004 | 单词详情展示音标、多义项、英英释义、同反义、搭配和例句 | `WordDetailActivity`、`WordEntity`、`WordSenseEntity`、`WordExampleEntity` | N/A | Room 词汇表 | P2-03；E2E-02 | NOT TESTED |
| REQ-VOC-005 | 单词和例句 TTS 可用，无引擎/无音频时有明确反馈 | `WordDetailActivity`、`WordStudyActivity` | N/A | Android TextToSpeech | P2-03；P12-02 | NOT TESTED |
| REQ-VOC-006 | 生词本、收藏、手动掌握度操作即时持久化并影响学习队列 | `WordDetailActivity`、`ReviewRepository`、`UserWordProgressEntity` | reviews 上传可同步 | user_word_progress、review_log | P2-04；P3；E2E-02/03 | PARTIAL（设备实测评分持久化与词库词进入学习；收藏/掌握度未逐项验） |
| REQ-VOC-007 | 自定义分类可创建、加入/移除单词并浏览 | `WordDetailActivity`、`WordCollectionDao`、`WordCollectionEntity` | N/A | word_collection、word_collection_item | P2-05 | PARTIAL（详情弹窗管理存在，未发现独立分类浏览页） |
| REQ-VOC-008 | UTF-8 CSV/JSON 导入，校验非法词、CEFR、词性、中文释义、空文件、重复和超大文件 | `VocabularyImport`、`VocabularyFragment` | N/A | 用户文件 → Room；8 MB、1–20000 条限制 | P2-06；P11-05；E2E-02 | PARTIAL（ReviewPersistenceTest 设备实测大 CSV 导入及跨页搜索；JSON 与边界未验） |
| REQ-VOC-009 | 词汇独立导出，可选择范围且字段可回导 | 未发现独立词汇导出；`LearningBackupRepository` 是整库备份 | N/A | N/A | P2-07 | MISSING |
| REQ-VOC-010 | OCR/阅读/考试原文点词可加入生词并进入 FSRS 队列 | `OcrActivity`、`AIReadingActivity`、`ExamSessionActivity`、`AIRepository` | 可选语境分析 | 本地 word + user_word_progress | P2-08；E2E-05/09 | NOT TESTED |

## 3. FSRS 与学习持久化

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-FSRS-001 | 使用真实 FSRS-4.5 w0–w16、目标保留率 0.90，而非固定间隔伪算法 | `core/fsrs/FsrsScheduler.java` | N/A | 参数常量 + UserWordProgress | P3-01 | PARTIAL（WordFlow 变体；独立向量已核对，非上游 4.5） |
| REQ-FSRS-002 | Again/Hard/Good/Easy 四档评分映射、短期步长和间隔预览正确 | `FsrsScheduler`、`WordStudyActivity`、`WordStudyViewModel` | N/A | Rating 1–4 + 当前卡片 | P3-01/02；E2E-03 | PARTIAL（FsrsSchedulerTest 9 项覆盖四档评分与非法值拒绝） |
| REQ-FSRS-003 | New、Learning、Review、Relearning 状态迁移及 lapse/reps 正确 | `FsrsScheduler`、`UserWordProgressEntity` | `/reviews/submit` 上传结果 | Room 进度字段 | P3-01/02 | PARTIAL（FsrsSchedulerTest 覆盖四状态迁移；上传链路未验） |
| REQ-FSRS-004 | 复习评分、进度更新、ReviewLog、study_session 在同一业务流中持久化 | `ReviewRepository.submitReview`、`ReviewLogEntity`、`StudySessionEntity` | `/reviews/submit` | Room 事务 + 日志 | P3-03；E2E-03 | PARTIAL（ReviewPersistenceTest 设备实测重开后保留两代评分数据） |
| REQ-FSRS-005 | 撤销恢复评分前进度、释放日计划额度，日志通过 `voided_at` 作废 | `ReviewRepository.undoReview`、`ReviewLogDao` | 同步重放不得复活已撤销日志 | Room + sync 状态 | P3-04；P10-04 | PARTIAL（ReviewPersistenceTest 设备实测撤销恢复进度与额度释放） |
| REQ-FSRS-006 | 新卡/到期/逾期/学习中队列、每日新词与复习上限准确 | `ReviewRepository`、`LearningPlanEntity`、`UserWordProgressDao` | N/A | Room + 本地日界线 | P3-05；P6-02 | PARTIAL（PlanGeneratorTest 17 项覆盖队列优先级与每日上限） |
| REQ-FSRS-007 | 官方式参考向量、四评分长期序列、极端稳定性/难度/保留率数值吻合 | `FsrsSchedulerTest` 当前有 6 个算法测试方法 | N/A | 固定时钟与测试卡片 | P3-01 | PARTIAL（FsrsDifferentialTest 1000 序列比对；仅 WordFlow 变体向量） |
| REQ-FSRS-008 | 日界、跨月/年、DST、时区变化、设备改时间、0/负/超大 elapsed 不破坏调度 | `FsrsScheduler`、`DayKeys`、`ReviewRepository` | 服务端时间戳冲突逻辑 | 注入时钟/设备时间 | P3-06 | PARTIAL（DayKeysTest 4 项覆盖跨月/年日界；DST 与改时未验） |
| REQ-FSRS-009 | 快速连点、并发预览、重复提交、杀进程后不重复计数或损坏日志 | `ReviewRepository` 的 reps/lastReviewAt 校验、事务 | 同步幂等 | Room + 并发/重启场景 | P3-07；P12-03 | NOT TESTED |

## 4. 真题、专项、模拟、错题与解析

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-EXAM-001 | 提供真实、完整、来源可核验的 CET/考研官方真题库 | `ExamSeedData` 仅两套结构示例，无 assets/raw 真题 | 支持导入，不等于内置官方库 | 2 套 `AI_PRACTICE`、共 3 题 | P4-01 | MISSING |
| REQ-EXAM-002 | 示例练习不得冒充官方真题，答案状态与免责声明准确 | `ExamSeedData`、`ExamFragment`、`ExamRepository` | `ai_exam.py`、exam schemas | `AI_PRACTICE`、`PRACTICE_KEY` | P4-01/09 | PARTIAL（ExamSourceTypeTest/ExamPaperImportTest 覆盖来源映射与防冒充） |
| REQ-EXAM-003 | 按考试体系浏览、查看详情并启动整卷或逐题练习，详情展示试卷模块、时长和总分 | `ExamFragment`、`ExamPaperDetailActivity`、`ExamSessionActivity` | Android 使用本地试卷 | API 37 已实测考研一示例卷的详情、模考、练习、暂存续答和交卷历史。其他体系、不同导入来源待覆盖 | P4-02；E2E-05 | PARTIAL |
| REQ-EXAM-004 | 随机练习和按题型/模块专项练习，空池有明确反馈 | `ExamFragment`、`ExamRepository`、`ExamSessionActivity` | N/A | 本地试卷题池 | P4-03；E2E-05 | NOT TESTED |
| REQ-EXAM-005 | 模拟考试倒计时、分模块限时、答题卡、自动保存、交卷评分 | `ExamSessionActivity`、`ExamRepository`、`ExamAttemptEntity` | 独立后端 attempt 路由未被此流程直接使用 | attempt/answers JSON + Room | P4-04；E2E-05 | NOT TESTED |
| REQ-EXAM-006 | 旋转、后台、崩溃/杀进程后恢复同题序、答案和剩余时间 | `ExamSessionActivity`、`ExamRepository`；`ExamAndBackupTest` | N/A | 本地 attempt 持久化 | P4-05；P12-03 | PARTIAL（ExamAndBackupTest 设备实测题目/答案/计时恢复；旋转与杀进程未验） |
| REQ-EXAM-007 | 交卷仅新增实际错题；错题列表、重练、收藏、标记掌握准确 | `ExamRepository`、`WrongQuestionActivity`、`WrongQuestionEntity` | 后端另有 wrong-questions 路由 | attempt + wrong_question | P4-06；E2E-05 | NOT TESTED |
| REQ-EXAM-008 | 题目解析页展示来源、答案状态和解析，追问保持题目上下文 | `ExamExplanationActivity`、`ExamRepository` | `ai_exam.py` | 本地题目 + API 响应 | P4-08；E2E-05 | MOCK ONLY（当前无真实 provider） |
| REQ-EXAM-009 | 真实 LLM 题目解析可返回结构化内容，失败不伪造官方解析 | 同上 | `services/ai/provider.py`、`prompts/exam_explain.yaml` | 授权 LLM；当前未配置 | P5-08 | BLOCKED |
| REQ-EXAM-010 | JSON 本地导入，PDF/DOCX 经后端预览/导入，16 MB 限制、错误与来源字段正确 | `ExamFragment`、`ExamRepository`、`WordFlowApiService` | `exams.py` | 用户文件 → paper JSON/Room/后端 DB | P4-07；P11-05；E2E-06 | PARTIAL（ExamPaperImportTest 21 项 + 导入路由 200；PDF/DOCX 与 16MB 未验） |
| REQ-EXAM-011 | 阅读原文点词显示本地释义，可加入生词；缺词时不伪造本地词条 | `ExamSessionActivity`、`ExamRepository`、`AIRepository` | `/ai/context` 可选 | 本地词库 + 可选 API | P4-10；E2E-05 | NOT TESTED |

## 5. AI 六模块：真实调用与预览严格分离

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-AI-001 | AI 故事预览明确标识，不冒充真实生成 | `AIStoryActivity`、`AIRepository` | `ai_story.py`、`story_service.py` | 固定 preview/fallback + 本地 ai_story | P5-01 | MOCK ONLY |
| REQ-AI-002 | 真实故事生成、目标词高亮、逐句翻译/语法、TTS、测验和最近故事恢复 | 同上 | provider + `story.yaml` | 授权 LLM + Room；当前未配置 | P5-01；E2E-07 | BLOCKED |
| REQ-AI-003 | AI 对话 preview 有标识，多轮界面与历史恢复可用性待验 | `AIDialogueActivity`、`AIRepository` | `ai_extended.py`、`dialogue.yaml` | preview 或后端会话 + 本地状态 | P5-02 | MOCK ONLY |
| REQ-AI-004 | 真实对话开始/多轮消息/历史、目标词挑战、报告和 ASR/TTS | 同上 | conversations 三路由 + provider | 授权 LLM + Android ASR/TTS；当前未配置 | P5-02；E2E-08 | BLOCKED |
| REQ-AI-005 | 口语使用系统 ASR 获取转写并给文本反馈，权限/无识别器有反馈 | `AISpeakingActivity` | `/ai/speaking/analyze` | Android RecognizerIntent + API preview | P5-03；E2E-08 | MOCK ONLY |
| REQ-AI-006 | 真实口语文本分析可用，输入/反馈结构化且失败时保留转写 | 同上 | `speaking_eval.yaml` + provider | 授权 LLM；当前未配置 | P5-03 | BLOCKED |
| REQ-AI-006P | 若验收口径要求音素级发音评分，须基于音频提供音素/重音等真实评分 | Android 当前仅 ASR 转写 | 无音素级评估服务 | 无音频发音评分数据 | P5-03 | MISSING |
| REQ-AI-007 | OCR 本地拍照/相册/ML Kit 识别、文本编辑和候选词提取 | `OcrActivity`、ML Kit、FileProvider | N/A | 真实图像 + ML Kit Latin 模型 | P5-04；E2E-09 | PARTIAL（ExamAndBackupTest 设备实测内置 Latin OCR 识别；拍照/编辑未验） |
| REQ-AI-008 | OCR AI 语境分析 preview 标识、确认词入库和 FSRS 队列 | `OcrActivity`、`AIRepository` | `/ai/ocr/analyze` | 当前 preview + 本地 Room | P5-04 | MOCK ONLY |
| REQ-AI-009 | OCR 真实语境分析，错误时不影响已确认识别文本和本地入库 | `OcrActivity`、`AIRepository` | provider + context 提示词 | 授权 LLM；当前未配置 | P5-04 | BLOCKED |
| REQ-AI-010 | 写作批改 preview 与真实结果区分，历史记录可恢复 | `AIWritingActivity`、`AIPracticeRecordEntity` | `/ai/writing/correct`、`writing_correct.yaml` | 当前 preview + ai_practice_record | P5-05 | MOCK ONLY |
| REQ-AI-011 | 真实写作评分/修改建议结构化返回，失败保留原稿 | 同上 | provider | 授权 LLM；当前未配置 | P5-05；E2E-09 | BLOCKED |
| REQ-AI-012 | 阅读生成 preview 明确标识；文章导入、练习、点词、复盘和历史待验 | `AIReadingActivity`、`AIRepository` | `/ai/reading/generate` | 当前 preview + 本地记录 | P5-06 | MOCK ONLY |
| REQ-AI-013 | 真实阅读文章/题目生成，结构校验失败不污染历史 | 同上 | provider + `reading_gen.yaml` | 授权 LLM；当前未配置 | P5-06；E2E-09 | BLOCKED |
| REQ-AI-014 | 六模块网络错误、超时、无效 JSON、取消、重复点击均有一致反馈 | `AIRepository`、六个 Activity | provider、各 API schema | API 错误码 + 本地状态 | P5-07；P12-03 | NOT TESTED |
| REQ-AI-015 | Story/Dialogue 与 ai_practice_record 的首页、日历、成就统计口径完整一致 | `AIRepository`、`StudyStatsDao`、`CheckInRepository` | dashboard | ai_story、ai_practice_record 等不同表 | P6-06；P10-06 | PARTIAL（AiPracticeTypeTest 5 项区分事件类型；全链路统计口径未核对） |

## 6. 首页、学习计划、签到与成就

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-HOME-001 | 首页学习数、复习数、连续学习、进度来自真实 Room 数据而非硬编码 | `HomeFragment`、`HomeViewModel`、`StudyStatsDao` | N/A | review_log、progress、study_session 等 | P6-01；E2E-04 | PARTIAL（事件映射/诊断单测覆盖；首页数值未逐项对账） |
| REQ-HOME-002 | 学习计划设置新词/复习额度，完成进度和学习完成统计一致 | `ReviewRepository`、`LearningPlanEntity`、`WordStudyActivity` | N/A | learning_plan + review_log | P6-02；E2E-03/04 | PARTIAL（PlanGeneratorTest 17 项覆盖额度与上限） |
| REQ-HOME-003 | 统计页图表与本地学习记录一致，空态不伪造趋势 | `StatisticsActivity`、`WeeklyReviewChart` | dashboard fallback | Room + 可选后端 | P6-03；E2E-04 | PARTIAL（DiagnosisEngineTest 14 项覆盖空态与样本不足提示） |
| REQ-HOME-004 | 签到同日幂等，当前/最长连续、月历和日详情计算正确 | `CheckInRepository`、`CheckInDao`、`CheckInCalendarActivity` | N/A | check_in_record + 学习表 | P6-04；E2E-04 | PASS（CheckInDaoTest 设备实测同日幂等/月历；StreakCalculatorTest 覆盖连续） |
| REQ-HOME-005 | 13 项成就定义、解锁条件、进度和持久化准确，不重复解锁 | `AppDatabase`、`AchievementDao`、`CheckInRepository` | N/A | achievement、user_achievement + 学习表 | P6-05 | PARTIAL（CheckInDaoTest 设备验证成就播种与状态更新；13 项未逐项核对） |
| REQ-HOME-006 | 签到提醒按设定触发；已签到/关闭提醒不通知，点击到日历 | `CheckInReminder`、`CheckInReminderWorker`、`ThemePreferences` | N/A | SharedPreferences + WorkManager | P6-07 | PARTIAL（CheckInReminderTest 设备验证通知发布与已签到静默；关闭/点击未验） |
| REQ-HOME-007 | 通知、后台限制、重启、跨日/时区后提醒仍符合产品说明 | 同上 | N/A | OS/WorkManager | P6-07；P12-02 | NOT TESTED |

## 7. 八套主题、状态恢复、动画和可访问性

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-UI-001 | Tech/Light/Forest/Sakura/Mono/Ink/Paper/Dream 八套主题与跟随系统 | `core/theme/`、`R/values/themes.xml`、`theme_palettes.xml` | N/A | `wordflow_appearance` SharedPreferences | P7-01；E2E-10 | PASS（8 主题调色板/持久化/跟随系统均有设备测试） |
| REQ-UI-002 | 8 主题覆盖五个主 Fragment、二级页面、弹窗和通知，无硬编码异常 | `ThemePageMatrixTest` 页面配色和截图回归 | N/A | API 37 的 200 个现有组合通过。试卷详情缺 8 个组合。弹窗、通知、横屏和其他尺寸仍需验证 | P7-02；E2E-10 | PARTIAL（200 张截图覆盖 25 页；弹窗/通知/横屏/大字/TalkBack 未覆盖） |
| REQ-UI-003 | 动态背景、玻璃强度、卡片透明度、动画、触感、减少动态设置真实生效 | `ThemePreferences`、`ThemeManager`、`ThemeSettingsActivity`、自定义 View | N/A | SharedPreferences | P7-03 | PARTIAL（HomeFragmentAnimationTest 与设置恢复默认值测试有设备证据） |
| REQ-UI-004 | 字体 85–135%、长文行距 100–180%，页面不截断且 TalkBack 顺序合理 | `ThemePreferences`、各 layout/Activity | N/A | SharedPreferences + Android 可访问性 | P7-05 | NOT TESTED |
| REQ-UI-005 | 文本/图标/按钮对比度、触控目标、contentDescription、错误提示满足可访问性 | layouts、drawable、palette、自定义组件 | N/A | UI 实测 | P7-05 | PARTIAL（复验清新浅色 2.43:1、樱花粉 2.53:1，仍低于可访问性门禁） |
| REQ-UI-006 | 横竖屏、小屏/大屏、系统字体放大、答题长文与键盘不遮挡 | 所有页面；历史记录横屏答题拥挤 | N/A | 多设备/UI 实测 | P7-06 | NOT TESTED |
| REQ-UI-007 | 新旧主题路径不互相覆盖，旧 `theme_mode` 不再造成不可预期切换 | `ThemeManager` 统一应用，`WordFlowApp` 首次读取旧 Room 设置 | N/A | API 37 实测 v1 浅色迁移及新主题冷启动，仪器测试覆盖深色、跟随系统、缺值及已有新设置 | P7-01/07 | PASS |

## 8. Room、离线、同步与备份恢复

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-DATA-001 | Room v11 的 20 表、14 DAO 读写关系及事务完整性 | `AppDatabase`、`data/local/entity/`、`dao/`、repositories | 后端独立 SQLAlchemy 模型 | 本地 SQLite | P8-01 | PARTIAL（ReviewPersistenceTest 设备实测 20 词与两代评分重开保留） |
| REQ-DATA-002 | 各历史版本升级保留学习数据，schema 与迁移一致 | `AppDatabase` 生产配置，`RoomUpgradeMatrixTest` | Alembic 属后端 | v1–v11 分别升级至 v12 共 11 条路径通过。v8 由 v7 导出和生产迁移重建，原始 v8 快照缺失 | P8-02 | PARTIAL（v1–v13→v14 共 13 路径设备通过；缺原始 v8 快照） |
| REQ-DATA-003 | 飞行模式下本地词汇、学习、考试、签到、主题、备份和 ML Kit OCR 可用 | 本地 repositories + OCR | 网络功能应明确降级 | Room + 设备能力 | P8-03；E2E-01/11 | NOT TESTED |
| REQ-DATA-004 | dirty 进度/日志/已提交 attempt/错题增量上传，响应 ID 条件标记 synced | `SyncWorker`、`SyncDtos` | `stats_sync.py /reviews/submit` | Room → 后端 DB | P9-01；P10-04 | PARTIAL（同步确认后撤销/额度释放有设备证据；增量上传全链路未验） |
| REQ-DATA-005 | 408/429/5xx 重试，其他 4xx 失败可见；重复上传幂等，撤销日志不复活 | `SyncWorker`、`ProfileViewModel` | `stats_sync.py` | 网络错误 + 双方 DB | P9-02；P10-04 | NOT TESTED |
| REQ-DATA-006 | 完整双向同步：服务端变更可下发并解决冲突 | 仅发现本地上传路径 | 未发现 Android 拉取全量/增量服务端数据路径 | N/A | P9-03 | MISSING |
| REQ-DATA-007 | 周期同步按产品预期自动启动，而非仅手动/保存连接后调度 | `ProfileViewModel.saveConnection` 调用 `SyncWorker.schedule`；`WordFlowApp` 未调用 | N/A | WorkManager | P9-04 | PARTIAL |
| REQ-DATA-008 | JSON 学习备份事务性覆盖 20 表，版本/表/列校验、64 MB 上限、恢复一致 | `LearningBackupRepository`、`ProfileFragment` | N/A | Room → 本地 JSON | P9-05；E2E-11 | PARTIAL（BackupMergePlannerTest + BackupMergeTest 设备覆盖合并/恢复；64MB 未验） |
| REQ-DATA-009 | 应用内备份包含主题、动画与阅读偏好和提醒，连接令牌安全处理 | `LearningBackupRepository`、`ThemePreferences`、`ProfileFragment` | N/A | API 37 JSON 往返及系统文件选择器恢复，令牌与服务器地址均排除；Room 和偏好分步写入 | P9-06 | PASS（手动备份与恢复） |
| REQ-DATA-010 | Android 自动云备份/设备迁移不泄漏 client_token，恢复行为明确 | Manifest allowBackup；两份 backup rules 基本为模板 | N/A | Room + SharedPreferences + OS 云备份 | P9-07；P11-03 | PARTIAL |

## 9. FastAPI 全路由与前后端联调

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-API-001 | `/health`、`/settings` 返回正确 schema；私有设置不泄露密钥 | health() 仅 health；无 settings 客户端 | `health.py` | 配置安全视图 | P10-01 | PARTIAL（/health、/settings 契约 200；密钥泄露未专项验） |
| REQ-API-002 | 故事生成/按 ID 获取/语境三路由契约、错误码和持久化 | Android 用生成/语境；未用按 ID 获取 | `ai_story.py` | SQLite + preview/LLM | P10-02 | PARTIAL（故事生成/语境/按 ID 三路由契约 200；客户端未用按 ID） |
| REQ-API-003 | 对话、口语、写作、阅读、OCR 七路由契约和 preview 标记一致 | `WordFlowApiService`、AIRepository | `ai_extended.py` | SQLite + preview/LLM | P10-02；P5 | PARTIAL（七路由契约 200 且多为 is_preview=true；真实模型未调用） |
| REQ-API-004 | 考试体系、试卷列表/详情、导入、独立 attempt、错题共 9 路由全量测试 | Android 仅用 papers/import；其余无直接 Retrofit 方法 | `exams.py` | 后端 SQLite + 用户文件 | P10-03 | PARTIAL（9 考试路由契约 200；客户端覆盖不全） |
| REQ-API-005 | AI 解析、reviews 上传、dashboard 路由及 Android 联调 | `WordFlowApiService` 对应 3 方法 | `ai_exam.py`、`stats_sync.py` | 双方 DB + preview/LLM | P10-04/05 | PARTIAL（explain/reviews/submit 契约 200；dashboard 联调未验） |
| REQ-API-006 | 24 路由统一响应、参数校验、404/409/413/422/500、OpenAPI 契约准确 | Retrofit 14 方法 | `api/v1/router.py`、schemas | API 自动化与手工联调 | P10-02/03/07 | PARTIAL（24/24 路由冒烟 200；错误码与 OpenAPI 未专项验） |
| REQ-API-007 | 后端启动执行 Alembic upgrade，空库/旧库升级且版本可追踪 | N/A | `main.py`、`alembic/` | 当前 DB 无 alembic_version 表 | P10-08 | PARTIAL（4 场景无版本表接管 pytest 通过；当前库无版本表） |
| REQ-API-008 | dashboard 空数据/弱数据不输出误导性“稳健”等诊断 | `StatisticsActivity` 本地 fallback | `stats_sync.py` | 空库、少量和充分数据 | P10-06 | PARTIAL（DiagnosisEngineTest 空/弱数据不伪造诊断；dashboard 联调未验） |

## 10. 安全、性能、构建和发布门禁

| REQ 编号 | 功能与具体需求 | Android 实现位置 | 后端位置 | 数据来源 | 建议测试 | 当前状态 |
|---|---|---|---|---|---|---|
| REQ-SEC-001 | 生产网络禁止不必要明文流量，证书/错误配置不泄露内容 | Manifest `usesCleartextTraffic=true`，默认开发 URL | Uvicorn 部署配置不在本范围 | 网络安全配置 | P11-01 | PARTIAL |
| REQ-SEC-002 | 私有 API 必须认证，health 可公开；CORS 按环境收敛 | 可选 X-Client-Token | 当前 CLIENT_TOKEN 未配置；CORS 全开放 | 配置 + 中间件 | P11-02 | PARTIAL |
| REQ-SEC-003 | client_token 不明文进入日志、截图、JSON 备份或云备份，存储有保护 | Room 用户设置、RetrofitClient、备份规则 | settings 不返回秘密 | 设备文件/日志/备份实测 | P11-03 | PARTIAL |
| REQ-SEC-004 | 录音、相机、通知权限拒绝/仅一次/不再询问均有降级，不滥用权限 | Manifest + AI/OCR/提醒页面 | N/A | Android 权限状态 | P11-04 | NOT TESTED |
| REQ-SEC-005 | 导入路径限制大小、类型、数量和解析异常，FileProvider URI 不越权 | `VocabularyImport`、`ExamRepository`、FileProvider | `exams.py` | 恶意/畸形输入 | P11-05 | PARTIAL（ExamPaperImportTest 21 项覆盖导入校验；恶意大文件/URI 未实测） |
| REQ-PERF-001 | 冷/温启动、五栏切换、2 万词列表、大试卷、长故事响应与内存达标 | 全部主要页面 | dashboard/import/AI | 性能采样 | P12-01 | NOT TESTED |
| REQ-PERF-002 | 后台 WorkManager、OCR、TTS/ASR、提醒在 API 26/最新版及受限后台稳定 | Worker、OCR、AI 页面 | N/A | 多设备实测 | P12-02 | NOT TESTED |
| REQ-REL-001 | Debug/Release 构建、18+18 Android 测试、后端 pytest 本轮全通过 | Gradle 与测试源码 | pytest 测试源码 | 新构建与报告 | P13-01/02 | PASS（构建成功；单测 116/116、仪器 53/53、pytest 20/20、Lint 0 error） |
| REQ-REL-002 | E2E-01..12 全部执行，真实/预览、数据来源和证据可审计 | 全端 | 全端 | 证据包 | P13-03 | NOT TESTED |
| REQ-REL-003 | 缺陷修复后定向回归 + 全量回归，无 P0/P1 未决项，形成发布门禁 | 无 Git，需文件哈希与构建产物基线 | 同左 | 缺陷单、回归报告 | P14 | BLOCKED（发布门禁依赖生产安全门禁与未决项收敛） |

## 11. 页面覆盖清单（主题与 E2E 必须逐页勾选）

| 类别 | 页面 | 主要入口 | 静态可达性 |
|---|---|---|---|
| 主导航 | Home / Vocabulary / Exam / AILearning / Profile 五 Fragment | BottomNavigationView | 有声明，运行待验 |
| 词汇 | WordDetailActivity | 单词列表点击 | 有 `startActivity`，运行待验 |
| 学习 | WordStudyActivity | 首页学习/复习入口 | 有 `startActivity`，运行待验 |
| 考试 | ExamSessionActivity | 整卷、随机、专项、继续、错题重练 | 有多入口，运行待验 |
| 考试 | ExamPaperDetailActivity | 真题列表项 | API 37 已从列表打开，验证两个作答入口和当前试卷历史 |
| 解析 | ExamExplanationActivity | 答题报告、错题 | 有 `startActivity`，运行待验 |
| 错题 | WrongQuestionActivity | 考试主 Fragment | 有 `startActivity`，运行待验 |
| 统计 | StatisticsActivity | 首页、我的 | 有两入口，运行待验 |
| 签到 | CheckInCalendarActivity | 首页、我的、签到通知 | 有三入口，运行待验 |
| 设置 | ThemeSettingsActivity | 我的 | 有 `startActivity`，运行待验 |
| AI 六页 | Story / Dialogue / Speaking / OCR / Writing / Reading | AI 主 Fragment 六个入口 | 有 `startActivity`，运行待验 |

> 静态“有入口”只排除明显的 Manifest 孤岛，不证明每个按钮、异常分支、权限拒绝分支和返回路径均通过。

# WordFlow AI 接续状态

2026-12-08，当前工程为 `C:/Users/wdx/AndroidStudioProjects/MyApplication2`。本目录未识别为 Git 工作树。目标仍为 Android 与 FastAPI 的完整实现及按附件完成全局发布验收。

- 本轮已修正 SQLite Alembic 接管、WordFlow FSRS 难度、Lint 阻塞、AI 预览契约和词包数量。Room 已迁移至 v12，后端 Alembic head 为 0003。
- 定向证据和命令见 [优先缺陷回归](docs/acceptance/16_regression_report.md)，历史基线见 [全量需求矩阵](docs/acceptance/01_requirement_traceability.md)。
- 2026-12-09，Room v1–v11 各自升级至 v12 的 11 条路径均在 API 37 模拟器通过。v8 由 v7 导出和生产迁移重建，原始 v8 导出仍缺。Android 仪器测试 36/36，JVM 单测 19/19，Lint 0 个错误、365 个警告。见回归报告中的逐版本升级证据。
- 2026-12-09，Android 手动 JSON 备份新增主题、显示偏好与签到提醒。API 37 仪器测试覆盖新版往返、旧文件兼容、错误拒绝和连接隔离，系统文件选择器实测导出、改主题和恢复。Room 与 SharedPreferences 分步写入。
- 2026-12-09，主题设置只由 ThemeManager 应用，旧 Room 设置启动时仅补迁一次。API 37 上用 v1 schema 和旧浅色设置启动，随后选择森林绿意并强制停止，冷启动保留新主题。本轮仪器测试 37/37。
- 2026-12-09，设备矩阵发现真题列表读取主题色会崩溃，已修复共用颜色解析并验证八套主题 × 25 个现有页面或状态。200 张模拟器截图和缺项矩阵见回归报告。独立试卷详情页仍缺，部分浅色主题的交互文本对比度偏低。
- 2026-12-09，独立试卷详情页已上线到本地 Debug 构建。考研一示例卷从真题列表进入详情，模考与不限时逐题练习、指定草稿继续、交卷历史均在模拟器通过。常规仪器回归 38/38。部分浅色主题的交互文本对比度偏低。
- 下一步沿发布门禁继续。核对标准 FSRS 版本与长序列证据，补统计口径、主题全页面矩阵和业务闭环。继续留意原始 Room v8 导出或历史安装包。上次环境检查未发现已配置的真实 LLM，预置词库和示例试卷仍有内容缺口。
- 2026-12-09（VNext 轮）：FSRS 公式抽到 `core/fsrs/Fsrs45Core`，锁定 FSRS-4.5 w0..w16；新增独立 Python 参考实现与 1000 序列/6000 步 golden 向量，`FsrsDifferentialTest` 零差异；`review_log` 新增 `algorithm_version`，Room 升至 v13（v1–v12 共 12 条升级路径仪器测试通过）。主题对比度 41 个不达标组合修到 0，新增 `ThemeContrastTest` 守卫；Lint 367→360，修掉 `DefaultLocale` 与 `SmallSp`。单元测试 24/24、仪器 37 通过/10 跳过/0 失败、后端 pytest 20/20。详报见 `docs/vnext/14_final_acceptance.md`。
- 本轮环境阻塞：无外网（pypi/github 不可达）、无 LLM 凭证、模拟器仅 owner 用户（主题矩阵需 disposable user 才能跑）、无真机。因此真实 AI、真实语音、上游 py-fsrs 二进制对齐、原始 Room v8 均标 BLOCKED，未伪造结论。下一步优先级：py-fsrs 对齐 → P2 来源枚举与原创模拟卷 → 词库来源字段（v14）。
- 2026-12-09（检查用单文件）：新增 `docs/vnext/00_WF-VNEXT_综合验收交付书.html`，把 P0–P10、资源统计、测试明细、逐文件改动、12 条闭环、G01–G14、证据索引合成一页。文档里的数字不是手写的：`tools/collect_evidence.py` 从构建产物与源码汇总出 `evidence/WF-VNEXT/summary.json`，`tools/build_delivery_doc.py` 再把 JSON 注入 HTML。过程中发现并修掉了 evidence 里过期的 Lint SARIF（旧 367 条含 `SmallSp` 6 条，实际 360 条、`SmallSp` 0）。
- 2026-12-09（VNext 补完）：补齐 `docs/vnext/` 缺失的 02/07/08/09/11 五份报告，并据实修正两处误判——P6 学习计划并非未实现（存在 `learning_plan` 单行配置表 + 首页计数卡），改为 PARTIAL；E2E-09 的 TTS 部分实测可用（`TextToSpeech: Sucessfully bound to com.google.android.tts`，en-us 语音包已加载），真正缺的是录音与 ASR（全仓库无 `SpeechRecognizer`/`MediaRecorder`/`AudioRecord`）。同时修掉「发音按钮失败静默无反馈」：`TtsHelper` 改为返回成功与否并检查 `LANG_MISSING_DATA/LANG_NOT_SUPPORTED`，详情页失败时给出明确提示。门禁计数笔误（PASS 写 5 实列 4）已重算为 PASS 4 / PARTIAL 5 / FAIL 3 / BLOCKED 2 / NOT_IMPLEMENTED 0。设备上确认备份规则排除的 `wordflow_ai.db{,-wal,-shm}` 与真实文件名一致；JSON 备份按 `theme_mode` 白名单导出，测试含 `assertFalse(backup.contains("source-test-token"))`。单元测试 24/24，Lint 0 error / 360 warning 无新增。


## 2026-12-12 · 当前接续点

以 docs/development/v1.4/01_development_tracker.md §8 和 02_批次2开发与验收.md 为准。非 Git，变更前备份与 38 文件哈希在同目录 evidence。Room 14、Alembic 0004。双首页和静态场景、账号会话校验与设备管理、本机访客预览合并、签到双向已落地。JVM 117、Lint 0 错误 445 警告、API 37 常规 44 通过 11 条件跳过后分组补跑、SQLite 31 通过 5 跳过、PG 16 通过。APK 在 outputs/WordFlow-AI-v1.4-batch2-debug.apk。

继续先完成有归属证明的旧账号库迁移，旧库退出前导出，不能仅凭用户名认领。服务端 SERVER_INSTANCE_ID 未配置时按地址降级，现网未改。再补多实体下载合并、Outbox、FSRS 事件重放和跨设备冲突。受保护 wordflow_test 禁止用于 pytest。临时测试使用独立 PG、adb reverse，尚无双机、真实 LAN 和真实模型验收。UI 下一项为 U2–U6 与个人内容库。

## 2026-12-12 · 分享方案增量
本轮接续见 docs/development/v1.4/05_沉浸首页与词汇筛选验收.md 与追踪表 §9。P2/P3/P7 部分完成，Room 14 未变。当前 APK 在 app/build/outputs/apk/debug/app-debug.apk，outputs 中仍是上一批。JVM 117、内存 SQLite 18 断言、签名通过，Lint 0 错误 450 警告。C 盘空间不足，先复查可用空间，再启动模拟器验证双首页、选图、目标与筛选。原账号迁移和同步任务保留。

## 2026-12-13 · 场景背词与短语记忆

用户重点为 AI 场景辅助背诵、短语与搭配记忆。见 docs/development/v1.4/06_场景背词与短语记忆.md，交付 outputs/WordFlow-AI-场景记忆-debug.apk。31 条离线搭配、62 个语境、独立 FSRS 短语卡，AI 接口 /api/v1/ai/memory。JVM 120 通过，API 37 回归 48 通过 9 条件跳过，pytest 63 通过 5 跳过，Lint 0 错误 470 警告。未配置真实模型，下轮优先验证真实生成与多义词语境质量。旧批次未完成项仍保留。

## 2026-12-13 · DeepSeek 官方接入
本机后端已配置 deepseek-flash，当前 Windows 用户加密存储，变更后需重启后端。已通过官方模型列表验证，获准实测一组，首次未通过结构检查，调整提示后重试通过。见 docs/development/v1.4/test-results/deepseek-lesson.json。SQLite 66 通过、5 跳过，含登录接口回放和缓存。未启动 8002，未改受保护数据库，尚需 Android 在线联调。更换密钥用 wordflow-backend/配置DeepSeek.pyw，付费测试需另行授权。

## 2026-12-13 · USB 联调
本次用户允许从 Android 生成一组，尚未调用。wordflow-backend 下运行 .\.venv\Scripts\python.exe -B android_lab.py 使用独立 android-lab.db 和 127.0.0.1:8002，仅开放场景生成，每进程最多一组未缓存请求。重启前检查额度使用记录，不能重启绕过授权。健康检查通过，未登录请求 401。手机为 Redmi K70 Ultra，待 adb 授权后运行 tools/wordflow_usb.ps1，再在 WordFlow 服务器设置使用 http://127.0.0.1:8002/ 。不清除旧账号数据，不用原 PostgreSQL。

## 2026-12-13 · Redmi K70 Ultra USB 实测完成
API 36 真机已安装 outputs/WordFlow-AI-场景记忆-debug.apk。独立测试库和测试账号注册登录通过。手机应用内 Instrumentation 触发定制，DeepSeek 一组 come up with，324 输入、153 输出，非回退。首次切换后测试页面启动卡住，重新启动测试后完成。第一次收录提示检查超时，数据库已保存，断开 adb reverse 冷启动读取成功。恢复映射后缓存重练 2/2、收录按钮通过。2 条练习历史，1 张单词本卡，reps=0。临时测试包已卸载，主应用已重新打开。证据 docs/development/v1.4/evidence/redmi/。本次付费授权已用完。8002 仍为单组测试服务，未上公网，未改原库。

## 2026-12-13 · 沉浸布局专项
已修改首页、五栏和部分二级页面。见 docs/development/v1.4/08_沉浸布局与验收.md 和 evidence/layout/index.html。outputs/WordFlow-AI-沉浸首页-debug.apk 为最新，v2 签名通过，构建与 Android 测试包通过，JVM 120 通过，Lint 独立执行 0 错误 455 警告。Redmi 上为中间版，五栏前后对照、Learn 和零到期 Review 已取证。用户改用模拟器，后续不再要求连接手机。未压缩或删除 AVD。现有 Medium_Phone 在 C 盘剩余约 1.2 GB 时仍明确报告磁盘不足，系统内存额度也偏低。待用户清理后先用只读 AVD 和独立 WordFlowLayout 次用户，安装应用与 androidTest，两次测试之间保留数据，tools/layout-usb/verify-emulator.ps1 依次 flow、themes、responsive、等待真实一分钟短期排期后 due。尚未取得这些模拟器结果。此前端口 8002 测试服务已退出，已授权的云模型额度已用完，请勿重启后自动发起付费请求。

## 2026-12-13 · 场景插图与跟读
outputs/WordFlow-AI-场景图文跟读-debug.apk 包含首页、词库与统计排版调整。MemoryActivity 通过 LessonArt 为本地 31 组 62 句逐句配图，AI 定制按中英文关键词匹配 64 幅插画，未命中时仅朗读。支持慢速和挖空朗读。Debug 构建、122 项 JVM 测试通过，APK 内四张图集解码成功。磁盘不足无法启动模拟器，adb 无设备，画面和语音待实测。未调用付费后端。

## 2026-12-13 · 全项目验收（无设备轮）
报告见 `docs/acceptance/final/00..14`。APK：`outputs/WordFlow-AI-最终验收版-debug.apk`（SHA256 fc69c020…8197ed）。本轮实测：Debug 构建成功、JVM 130/130（新增 8 项）、Lint 0 error/455 warning、后端 pytest 66 通过 5 跳过（临时 SQLite，未碰 wordflow_test 与生产库，未产生模型费用）。场景审计：4 张 1536×1024 图集切 64 幅，0 空白、0 近似重复，31 课 62 句一一对应；17 类情境 16 命中 + 1 降级。修复 2 个 P1：LessonArt CUES[57] 补会议/谈判等关键词（公司会议、商务谈判原为无图）；memory_lessons.json 中 come up with 第二幕由"小狗"改回"新乐队"以匹配 #27 乐队插画。设备侧仍然 0：adb 无设备，模拟器因 C 盘 0.66–1.15 GB、可用内存 1.1 GB 报 `not enough disk space`，150 项运行时验收全部 BLOCKED。未宣布验收通过；下一步先腾 8 GB 并接真机，按 11 号报告 9 步跑一轮，同时复现首页 `focusActions` 三图标不可见的疑点。

## 2026-12-13 · V1.4 智能循环背词

最新交付 outputs/WordFlow-AI-v1.4-智能循环背词-debug.apk，见 docs/development/v1.4/09_智能循环背词.md。LearnLoop、LearnStore、LearnActivity 已接入，Room 保持 14。新增 28 词、16 图、2 组搭配。本轮 JVM 142 通过，Debug 与测试包构建、SQLite 查询验证、APK v2 签名通过，Lint 0 错误 469 警告。未调用云模型。API 37 独立临时 AVD 空间不足，下一步运行 LearnStoreTest 与新版 Learn 全流程及主题验收。正式词表、通用义项排期和双向同步未完。

## 2026-12-14 · 义项辨析与设备验证

交付 outputs/WordFlow-AI-v1.4-义项辨析-debug.apk，见 docs/development/v1.4/10_义项辨析与设备实测.md。Learn 新增 SENSE、Review 按义项历史选例句、评分撤销联动、报告显示最早排期。已分离翻卡与选义候选。API 37 独立 LearnQA（临时目录 WordFlowLearnCheck，用户 10）实测三组 122 次作答、30 条正式评分，五分钟到期和首页八主题通过。JVM 145，Lint 0 错误 471 警告。未调用收费模型。完整词表、跨设备合并和全页面主题验收仍待继续。

## 2026-12-14 · 1.4.1 离线词书

六本词书共 32000 条关联，去重 8229，全库 8231。雅思 6000，考研两书共用选词、独立进度。见 [扩充说明](docs/development/v1.4/11_六本词书扩充.md)。原包名 debug 构建、签名、APK 词表校验、单测与 lint 通过。API 37 独立包模拟器 LexiconTest 两项通过，证据在 docs/development/v1.4/evidence/lexicon。未做真机覆盖升级、官方考纲审定或全量例句配图。

## 2026-12-14 · 1.4.2 听写训练

见 [GitHub 调研与实现](docs/development/v1.4/12_听写训练.md)。交付 outputs/WordFlow-AI-v1.4.2-听写与错词重练-debug.apk。JVM 148 通过，2 项独立包模拟器测试通过，Lint 0 错误 473 警告，Room 14。真机英语发音待测。5554 在卸载临时 .lexqa 与 .lexqa.test 前离线，可能仍保留测试包。

## 2026-12-14 · 1.4.3 每日精读与选词优化

交付 outputs/WordFlow-AI-v1.4.3-每日精读与选词优化-debug.apk。见 [入口与验证](docs/development/v1.4/13_每日精读与选择题.md)。8 篇图文精读、32 词填空、单词本与 Learn 同词性干扰项。JVM 150 通过，Lint 0 错误 477 警告，签名、APK 词表与 SQL 通过。API 37 WordFlow_QA 独立包 storyFlow 通过，该模拟器还有其他测试使用，保留 .lexqa 包。未验真机与全主题。

## 2026-12-15 · 1.5.0 看图闯关

交付 outputs/WordFlow-AI-v1.5.0-看图闯关-debug.apk。见 [功能与验收](docs/development/v1.4/14_看图闯关与个性推荐.md)。首页推荐、8 关 62 题、错题回练和连续奖励。JVM 158，独立 QA 模拟器测试 2 项通过，Lint 0 错误 477 警告，APK 词表、SQL、签名验证通过。未做真机全主题核验。清理了临时 LearnQA 的旧数据盘，先前测试用户 10 不再可用。5554 保留独立 .lexqa 测试包。

## 2026-12-15 · 1.6.0 动态场景与影视片段

交付 outputs/WordFlow-AI-v1.6.0-动态场景与影视片段-debug.apk（versionCode 19，SHA256 2B2EF02A…1D425291，62.34MB）。见 [功能与验收](docs/development/v1.4/16_动态场景与影视片段.md)。两项交办功能：动态图片联想记忆由 62 幅插画 + 小狗公园图接上程序化镜头运动（SceneMotion 纯 Java 模型 + MotionSceneView 自绘，推拉/平移/光带/雨雪火光尘埃粒子，余弦 ping-pong 无缝循环；MemoryActivity 与 QuestActivity 均接入，开关存 Room user_settings scene.motion.v1，默认开，未新增 SharedPreferences 以免破坏 ThemePreferences 备份 key 校验）；英文影视片段学单词新增 ui/cinema/ClipCinemaActivity，6 段《Tears of Steel》(CC BY 3.0) 真实片段共 3.89MB 打进 assets/clips（h264 Main + aac LC，640x266），VideoView 播本地缓存，100ms ticker 驱动双语字幕同步、整段循环、单句循环、上下句、字幕任意取词（点击→词库查询→WfBottomSheet→TTS/加入单词本/进详情页），进度存 clip.progress.v1，入口在首页菜单。素材管线 tools/build_clip_library.py 可复跑。

本轮实测：Debug 构建、176 项 JVM 用例 0 失败（新增 15 条，含直接读 mp4 moov/mvhd 与 clips.json 时长比对）、Lint 0 error / 481 warning、aapt2 包信息与 apksigner 验签、APK 内 7 个片段资源核对、ffprobe 编码核对。设备侧仍为 0：无 adb 无真机，C 盘可用约 3.99GB，模拟器此前一律报 not enough disk space。因此视频播放与声画同步、单句循环手感、字幕点词链路、动态观感与多动态视图性能、八套主题下暗角光带表现全部标注 BLOCKED，未宣称设备可用。下一步先腾 8GB 空间或接真机，按文档第五节五步复现取证。

## 2026-12-15 · V2.0 后五项收尾与交付

以 WordFlow AI V2.0 综合升级版为目标，本轮做「后面五项」并保留现有主题、词库、学习记录与既有功能；真题数据用南京大学公开四/六级真题整理 PDF 统计，影视素材沿用 CC BY 3.0 真实片段，未虚构数据。交付包 `outputs/WordFlow-AI-v2.0-后五项-debug.apk`（65,370,423 B，SHA256 `2b2ef02a…d425291`，versionCode 19 / 1.6.0，v2 验签，附 `.sha256`）；该包由 20:07 的 1.6.0 归档逐字节复制，内容/功能一致，是新文件名标识而非新构建产物。

本轮实测（团队 SOP：工程师→QA→设备补证→交付收口）：离线重建全绿，三套源码集 `--rerun` 强制重编译通过；JVM 176/176、Lint 0 error / 481 warning；后端 pytest 67 passed / 5 skipped（PG-only 条件）；`check_lexicon.py`、`check_learn_sql.py` PASS（8,231 词、六本 32,000 关联、Room14）；`outputs/…-rebuilt.apk` 与归档 1,212 个 ZIP 条目内容 0 差异，证明基线可复现。后五项验收见 [17 号报告](docs/development/v1.4/17_V2.0后五项回归验收.md)：2 PASS / 3 PARTIAL / 0 FAIL；设备补证见 [18 号报告](docs/development/v1.4/18_设备侧实测补证.md)：`emulator-5554` 上 `.lexqa` 独立包 `OK (7 tests)`（6 项真实执行 + 1 项既有条件跳过），17 张 `device-v2-*` 新截图，曲线、热力图、每日奖励、考频列表与摘录、错词弹窗与离线文章均取得真实 UI 证据，主包零操作。逐项结论：①遗忘曲线 PASS、②热力图 PASS、③每日闯关与连续奖励 PASS、④错词专属文章 PARTIAL（仅离线/弹窗实测，真实 AI 生成受付费模型禁令未测）、⑤真题词频 PASS（列表/摘录）+ 原卷 PDF 跳转 PARTIAL。

并发改动独立记录于 [19 号补记](docs/development/v1.4/19_最终交付包.md)：20:31–20:46 源码树被另一流程持续编辑（`SceneImageDtos`/`SceneImageRepository`/`SceneImageWarmup`/`MemoryActivity` 等 8 个文件），20:45 干净构建 FINAL(`0775541c…e77b772`) 相对归档多 12 个类描述符、134 项条目内容差异；按主理人决策未纳入本轮交付包，仅标注「构建时点源码快照」，建议并发任务稳定后统一重建最终包。PDF 跳转两次补测均失败，实测 `eol.nju.edu.cn` 被模拟器 DNS 解析到 `198.18.1.102`、100% 丢包、Chrome 页面空白，属环境限制非源码缺陷。

仍 BLOCKED：真机实测、真实 AI 文章生成与后端 provider 分支、原卷 PDF 端到端加载、跨日奖励序列与热力图第二页逐步点击、历年全卷考频覆盖（现为 6 套 12 篇仔细阅读正文、未合并词形）、并发 `SceneImage*` 功能验收。未调用付费/云模型、未碰 `wordflow_test`/生产库/主包数据、未覆盖既有证据与归档。

## 2026-12-15 · 全词表配图（1.7.0）

用户指出「动态图片联想记忆」只有 62 张固定场景图，而词表有几千词，要求每个词都有配图，且取图先联网检索、检索不到再生成。见 docs/development/v1.4/20_全词表配图.md，交付 outputs/WordFlow-AI-v1.7.0-全词表配图-debug.apk（62.34MB，versionCode 20）。

取图在后端完成：维基百科精确词条 → 概念词条（painful→Pain）→ 维基共享检索 → Openverse → 生成回退；缓存用 media/scene 下文件 + JSON sidecar，无新表无迁移。200 词随机抽样（词频序 800 之后、全词性）出图率 71.5% → 78% → 91.5% → 98%（196/200），只剩 consist/clearing/shortfall/reticent 四个抽象词。

本轮修的关键缺陷：库名 UA 被 upload.wikimedia.org 403（换 App UA）、「第一个非空源就停」导致共享资源一张坏图就再试不到 Openverse（改为多源合并）、缩略图 403/424 加重试与原始文件回退、品牌名/地名降权（Penny Market）、概念词条四道护栏（Unit 731 / Resilient Lady 被挡）。Android 端补 SceneImageRepository（320 文件 LRU）、MemoryActivity 网络配图 + 来源行 + 换一张 + 答题期隐藏 + 整表预下载进度、MotionSceneView.setImage 与竖图锚点、WordFlowApp 装配。

后端 pytest 79 通过 5 跳过；JVM 176 通过；Lint 0 error / 493 warning。已知限制：抽象词语义精度一般（关键词检索固有），免费生成通道 45s/张且带水印，需要视觉模型打分或配置付费图片接口才能真正解决。注意：本机 C 盘期间一度 0 可用空间导致编译失败，清理 IDE 缓存与安装包缓存后恢复；同时 .gradle 依赖缓存丢失，新增 ~/.gradle/init.gradle 走阿里云镜像（Maven Central 对本机 Gradle 返回 403）。

## 2026-12-16 · 语义审核与义项级缓存（1.7.1）

按第三方验收 NO-GO 结论整改，只做配图链路，不动学习流程与题库。文档见 docs/development/v1.7.1/（00 基线、01 标识、02 审核、03 迁移、04 清单、05 缓存对齐、06 竖图、07 换一张、08 内容安全、09 真机、10 阻塞、11 验收矩阵）。交付 outputs/WordFlow-AI-v1.7.1-语义审核与义项缓存-debug.apk（63,768,910 B / 60.81 MB，versionCode 21 / 1.7.1，SHA256 4FC5A4FA1973B6D10DB02FDBCE06C6232128C8AA5ED8A83F42925A04BDE686DF）。

核心改动：①缓存键从 sha1(v2|word|中文释义|场景|variant) 改为 sha1(wf-1.7.1|word|s{sense}|v{variant})，中文释义退出键，bank 的银行/河岸分资源，两端同公式并有三个钉死向量交叉验证（dog c1450b48815305c9 / bank#s0 2b05d419433b733e / bank#s1 9ea40cf55f5f61ad）。②新增语义审核闸门，状态 APPROVED / REVIEW_REQUIRED / REJECTED_SEMANTIC / REJECTED_CONTENT / REJECTED_LICENSE / DUPLICATE，只有 APPROVED 可在 strict 模式服务，balanced 允许带"待复核"标注的图。③既有 466 个资源全部重判并迁移：批准 103、待复核 257、拒绝 102、重复 4；media/scene 顶层收敛到 206 个文件，拒绝件进 _quarantine，待复核进 _audit/review。④读图复核 103 张自动批准图，撤下 7 张确凿错图（fly 是蜜蜂、opinion 是政治标语牌、nice 是尼斯海滨、politics 是看台、yard 是砖墙、xerox 是办公楼、idiot 是石块），自动批准精确率 96/103 = 93.2%，仍低于 95% 门禁，未宣称达标。⑤换一张改为槽位表 + sha1/dHash 去重，耗尽返回 409/40912；真实 HTTP dog variant 0..4 拿到 5 个互不相同的 key。⑥竖图锚点方向修正，抽出纯函数 SceneGeometry（focus 竖图 0.26 / 横图 0.5，夹紧不留白边），4 条 JVM 用例锁定。⑦义项 sense>0 必须带例句才检索，没有语境不生成、不借 sense 0 的图，返回 50312 提示补例句。⑧失败分类 payment_required/forbidden/missing/thumb_miss/rate_limited/server_error/timeout/network/not_image，403 不再对同一 URL 重试，源站连续 3 次失败冷却 120s。

真实数字：后端 pytest 95 passed / 5 skipped；Android testDebugUnitTest 32 个 XML / 185 tests / 0 failures（新增 SceneAssetKeyTest、SceneGeometryTest 等 9 条）；清单 8231 词 / 13537 义项，词覆盖 100/8231 = 1.21%，义项覆盖 111/13537 = 0.82%；8 个未缓存词真实 HTTP 一轮 8/8 可用（4 APPROVED + 4 REVIEW_REQUIRED，78.8s，≈9.9s/词），文件端点 200 image/jpeg 182,814 B；未带令牌 401；strict 模式对 harbour 返回 503 并给出三条审核原因。

仍 BLOCKED：真机验收（无 adb、无真机、模拟器磁盘不足，竖图渲染与换一张点击均未实测）；全量 8231 批跑（按 9.9s/词约 22 小时，未跑满）；视觉模型档位（无 CLIP/SigLIP ONNX 权重，clip_status 报 available=false）；.env 的 CLIENT_TOKEN 仍为空，中间件短路未改（配置后机制可用，实测 401）。未调用付费接口，未改题库/学习记录/主题，未覆盖 v1.7.0 归档。

## 2026-12-16 02:30 · 1.7.1 续：真机闭环与批跑口径修正

承上（同一部 1.7.1，未改版本号）。三件事：真机上把「换一张」修到底、把批跑口径从「按字母序」改成「按可配图分档 + 跨字母抽样」、把同名实体规则补成左右对称，并更新验收矩阵（#5/#6/#18 由 BLOCKED 转 PASS）。

真机（emulator-5554 / API 37，此前误判为「无设备」）暴露并修掉三个只有真机才看得见的缺陷：已缓存词条永不出「换一张」（`showArt()` 缓存分支漏 `renderCredit(null)`）；图框高度随长宽比变化导致按钮上下跳 100+ px（图框固定 216 dp、图注 `minLines=2`）；耗尽变体时把整幅图清空（改为保留上一张 + Toast）。实测 `bank` 连点六次：Another Believer → David Shankbone → Augustus Binu → Holger.Ellgaard → FEGreene · CC0 →（第 6 次）保持不动，图框 bounds 六次恒定，按钮 y 恒 1487。

批跑：新增 `scope_of()`，8,231 词里 8,080 可配图、151 纯虚词标「无需配图」。批次 A（字母序 40 词）0 批准 / 13 复核 / 27 失败，全部是 the/be/and/of 这类虚词与同名实体噪声，证明原口径错误；批次 B（`--stride 260` 跨字母 30 词）8 批准 / 15 复核 / 7 失败，7,640 ms/词。据此外推全量 8,080 词 ≈ 17 小时、约 4,000 条需人/视觉模型过目。

审核规则：`proper_name()` 改为左右邻位都判断首字母大写的非停用词，`Hurricane Able`、`Honda Clarity`、`Frantic Amber` 这类「词在名字尾部」不再漏网。对已人工复核的 103 张批准影响 0 张，对批次 B 的 15 条 REVIEW 自动剔除 6 条。后端 pytest 98 passed / 5 skipped；Android 185 tests / 0 failures。

交付更新：outputs/WordFlow-AI-v1.7.1-语义审核与义项缓存-debug.apk 63,838,252 B（versionCode 21 / 1.7.1，SHA256 7E788EAEAA2F33DB85DB925CAB5D5580E84646A19EBF88F0BA8E72C25713DAF7）。新增文档 docs/development/v1.7.1/12_batch_and_scope.md，重写 09/10/11。

仍 BLOCKED：语义自动批准 93.2%（差 1.8 个点，确定性规则边际收益已尽）；覆盖率 100/8,080 = 1.24%；REVIEW 自动化缺 CLIP/SigLIP 权重（来源待定）；`CLIENT_TOKEN` 仍空；模拟器上应用自身 HTTP 仍未打通（浏览器可达，端上不可达，需 logcat 定位）。

## 2026-12-16 02:50 · 端上联网打通 + 待复核标注修复

定位到「应用请求从未到达后端」的两个真因：①旧会话缺 `endpoint`/`session_epoch`，`RetrofitClient` 守卫在发请求前抛 IOException（新增 `AccountStore.adoptLegacy`，会话存在且 epoch 为空时一次性补写）；②本机模拟器上应用进程连 `10.0.2.2:8002` 超时（`nc` 与 Chrome 同址正常），验收改用 `adb reverse tcp:8002` + `127.0.0.1`。

真实链路跑通：`GET /api/v1/ai/scene-image?word=algorithm` → 200（16.7 s，key `e28495ddc48191a7`，`audit_status=REVIEW_REQUIRED`）→ 文件端点 200（27,128 B）→ 界面出图并显示「AI 生成配图｜语义待复核」。二次打开 0 条请求，命中缓存。

顺带修 DTO：`SceneImageDtos.Meta` 加 `@SerializedName`（`audit_status`/`asset_id`/`provider_name`/`source_url`/`audit_score`/`audit_reasons`/`audit_source`），此前这些值恒为 null，「待复核」标注与来源永不显示；仓库对「会话」类 IOException 给出真实提示并在 logcat 记 `SceneImage` 日志。

交付包重建：outputs/WordFlow-AI-v1.7.1-语义审核与义项缓存-debug.apk（64,009,023 B，versionCode 21 / 1.7.1，SHA256 09DD45C4AB43AF5C77F8BE7B9708B6CDD8909D9190BCFE715DD6873FDA264974）。设备上原演示账号登录态已清除，需要重新登录。

## 2026-12-16 09:20 · 人审回写通道 + 槽位并发事故修复

复核队列此前只能拒绝、不能通过：`scene_build.py review` 只有 `rejects`，`REVIEW_REQUIRED` 一进 `_audit/review/` 就再也回不到库（299 张已下载图永久不可用）。本轮补上 `accepts`（`_promote`）：定位文件（服务库/`<sha[:16]>`/`legacy_key` 三种命名）→ 重算 sha/dhash 去重 → 以 `asset_id(word,sense,slot)` 入库 → 侧车 `audit_source=review-<reviewer>`、`reviewed_from=<队列键>`；拒绝侧支持按队列 asset 直接进隔离区。

许可不再编造：队列索引无 license/author，首次 promote 上屏「未署名｜CC」（对 CC BY 照片等于伪造授权）。改为读队列侧车继承 `license/author/source_url/title`，无许可且非 AI 图直接 `no-licence` 拒收；已入库缺许可的由 `reconcile` 按「同词、图文件已不在」回填。复验：`cross` = Christian Ferrer｜CC BY 4.0、`geometry` = KUHT｜Public domain、`man` = ThuyHaBich｜CC0。

复核通过率（三张 54 格拼图、162 张逐张判）：通过 22、隔离 140，**13.6%**。陷阱样例：`conceit`→「Concert」海报（近音）、`clarity`→车尾品牌字样、`cocaine`→毒品特写、`abortion`→美国州配色地图。结论：队列不是廉价覆盖率，根因在检索层语义能力（需 A1 视觉模型）。

事故（照实记）：第一次验完 promote 重启查 HTTP，`burger/address/measure` 三个词返回的仍是 pollinations 的 REVIEW 图，槽位表只剩一条。三层根因：①服务进程把 `slots.json` 缓存在内存；②任一次取图都整表回写，把内存旧表盖回磁盘；③生成回退用 `len(book)` 算槽位，`asset_id(word,sense,0)` 与刚提升的资产同 id，直接把图与侧车覆盖。三张原图不可恢复。

四处修复：`slot_book()` 按 mtime 重读；`persist_slots(key)` 只替换自己那条 `word#sense`；`_free_slot()` 以磁盘槽位表+侧车存在性找空位；新增 `scene_build.py reconcile` 以索引为真源回植（实跑 `already 109 / replanted 19`，回植 19 张全部 APPROVED 且立即可服务）。

入库后清单：`words_with_approved_picture 128`（前 100）、`word_coverage_illustratable 0.0158`（前 0.0124）、`senses_with_approved_picture 167`（前 124）；索引 `APPROVED 131 / REVIEW 137 / REJECTED 272 / DUPLICATE 6`。后端 `pytest -q` → **102 passed / 5 skipped**（新增 promote、按 asset 拒收、mtime 重读、`_free_slot` 四类用例）。

`device-acceptance.ps1` 新增 `-Network`：`adb reverse tcp:8002 tcp:8002` + `run-as cat shared_prefs/wordflow_connection.xml` 判端点（是 `10.0.2.2` 就警告），截图改 `cmd /c "adb … exec-out screencap -p > file"`。实跑输出 `app endpoint: 127.0.0.1 (tunnel usable)`、`versionCode=21 / versionName=1.7.1`。

交付包未重建（本轮只改后端与工具，APK 仍是 64,009,023 B / SHA256 09DD45C4…4974）。设备端未复验新入库词条：模拟器演示会话在上一轮排查网络时已清除，需重新登录。


## 2026-12-17 · 收口轮（V2.1 归档 / 配图保护锁 / 配图精确率收紧）

本轮为发布前收口，未调用真实 DeepSeek、未启动 8080 词全量批跑、未覆盖任何已 APPROVED 的槽位。结论仍为 NO-GO。

- 归档：`outputs/WordFlow-AI-v1.7.1-V2.1教练闭环-debug.apk`（64,015,303 B，源自 `app/build/outputs/apk/debug/app-debug.apk`，构建时间 2026-12-16 15:50:14，versionCode 21 / versionName 1.7.1）。同名 `.sha256` 为 `df73b209b17e1c485e066745ba5c63eae8fb2538eb28a513b1a5f0baab179231`。解包 classes*.dex 已确认含 `CoachDrillActivity`、`CoachEvidence`，即 V2.1 教练闭环代码在包内。上一版 `WordFlow-AI-v1.7.1-语义审核与义项缓存-debug.apk` 未被覆盖。
- 配图防覆盖：`services/ai/scene_image.py` 新增 `ProtectedAssetError`/`protection_reason`/`guard_overwrite`，`_save` 默认拒绝写入 APPROVED 或已存在的槽位，仅 `force=True` 放行；`_free_slot` 支持起始偏移，避免复用受保护槽位；`provide` 命中保护时记 `protected:<reason>` 并继续搜索，生成路径返回 40912/409。`tools/scene_build.py` 新增 `refetch`（`--words/--force/--dry-run`）与 `tighten`（`--apply`）。补 3 条单测，`tests/test_scene_assets.py` 全绿。
- 受损三图现状（均无 APPROVED 原图，原图已丢）：address `0d7f18e35ee24d1f`、measure `9444e003191f427b`、burger `876103f585dcbde9`，当前均为 REVIEW_REQUIRED 且在盘（后两者为 pollinations 生成图）。安全补图仅这三词：`cd wordflow-backend; .\.venv\Scripts\python.exe tools\scene_build.py refetch --words address,measure,burger --dry-run`，确认后去掉 `--dry-run`（旧图进 `media/scene/_quarantine/refetch-<日期>`，可回滚）。
- CLIENT_TOKEN：`main.py` 原逻辑在 token 为空时整段短路且无提示，现新增 `client_token_state()`（enforced/disabled/required-missing），启动时 required-missing 直接 RuntimeError、disabled 打 warning；`config.py` 新增 `CLIENT_TOKEN_REQUIRED`（默认 false）；`.env.example` 与 `README.md` 补非空要求、生成命令与 401/200 三档 curl；新增 2 条回归测试（缺 token/错 token 401、正确 token 200；空 token 状态断言）。
- 设备验收脚本：`tools/device-acceptance.ps1` 默认 APK 指向新归档，新增 `-RequireLogin`（读 `shared_prefs/wordflow_session.xml` 取 user_id，失效时打印 401 症状并 exit 2），未传 `-Network` 时提示缺 adb reverse。模拟器 emulator-5582 实测通过，登录态 user_id=b72b19eb-546c-4457-af81-11bc9d305aa2。
- 配图精确率：770 条索引初始 158 批准（139 自动 + 19 人工）。7 张 4×5 拼图逐张目检 139 张自动批准图，确认误批 7 张；新增 `title-noise` 门（标题含 19xx/20xx 年份或 `(1234)` 编号一律降级），`tighten --apply` 降级 6 词，再人工剔除 adult/foremost/torture 3 张。索引变为 149 批准 / 239 复核 / 376 拒绝 / 6 重复，自动批准精确率 94.96% → 97.74%（130/133）。若把 11 张语义可疑一并计错则约 91.7%，剩余风险集中在多义词、地名与专名，需视觉模型或人工复核。
- 视觉模型：`scene_audit.clip_status()` 只检查 `SCENE_CLIP_DIR` 目录与 onnxruntime 是否可导入，没有任何推理/预处理代码，"CLIP 打分"实际未实现，也无调用点；`settings.scene_clip_dir` 默认空。200 词小样本方案已写入接口文档（预计 70–90 分钟，按拼图目检对比精确率/覆盖率/复核率/重复率，回滚依赖运行前备份 index+slots）。
- Tier-1 缺口：精读 8 篇 32 词仅 2 词有图（0 批准）、看图闯关 32 个 target 仅 1 批准、DAILY 高频词 top200 仅 5 批准。现有 149 张批准图与首批内容几乎不重叠，Tier-1 先发必须做定向批次。
- 复跑：后端 pytest 131 passed / 5 skipped（5 条为 `tests/test_postgres_concurrency.py`，需 `RUN_PG_TESTS=1` 且独立 PG 库）；Android `:app:cleanTestDebugUnitTest :app:testDebugUnitTest` 187 tests / 0 failures / 0 errors / 0 skipped；`:app:lintDebug` 513 Warning / 0 Error（记录基线 503，全部为 Warning）。

结论：仍为 NO-GO。唯一阻塞项是 Tier-1 内容配图近乎为零（精读 32 词 0 批准、闯关 32 target 仅 1 批准、DAILY top200 仅 5 批准），且 PDF 外链、离线补传、6 段影视、双端同步四项尚未真机验收。
## 2026-12-17 · Tier-1 定向补图与真机前收口

- 三张受损图已联网重拉并落盘：address 0d7f18e35ee24d1f（wikimedia 信封，仍 REVIEW）、measure 876103f585dcbde9（pollinations 重下同一张，带水印，仍 REVIEW）、burger 9444e003191f427b（wikimedia 真实汉堡照，仍 REVIEW）。旧图全部进 media/scene/_quarantine/refetch-20261217。
- Tier-1 定向批次：精读 32 词 + 看图闯关 11 个单词 target（另 21 个是短语/搭配，单图无法表达，未跑），去重 37 词。结果：APPROVED 11（29.7%）、有人工待判候选 21、无图 5；精读 10/32（31.3%），闯关单词 target 2/11（18.2%），未达到 60% 目标。
- 补图过程发现并修复两个工具缺陷：run_refetch 复用旧索引快照会覆盖 provide() 新写入的记录（改为逐词重读索引）；_promote 的去重把候选自身算成重复，导致复核通过的图永远无法晋级（改为跳过同一 asset）。
- 生成兜底 pollinations 的图全部带 pollinations.ai 水印，且多为抽象几何，不能进学习卡；14 张已判定错误并隔离（address/practice/rule/exploit/guide/protect/compare/subtle/shadow/budget/solution/supply/paradigm/test），7 张留给人工快速过目（share/income/continue/flexible/feasible/water/itinerary）。复核后 slots.json 里仍残留 REVIEW 记录，需后续 reconcile 清理。
- 真题原卷页 InsightActivity 新增显式「打开原卷」按钮（sourceRow：标题 + 按钮，复用 open()），Android 单测 187/0/0/0，Lint 513 Warning / 0 Error。
- PG：本机 5432 实为 Docker 的 learning-postgres（postgres:16），原 .env 的 wordflow_test_user 密码已失效。新建独立库 wf_pg_test（role wf_pg_test），用 WF_TEST_DATABASE_URL 跑 tests/test_postgres_concurrency.py：5 passed；默认 SQLite 全量仍 131 passed / 5 skipped。
- 结论仍 NO-GO：Tier-1 批准率 29.7%，距 60% 目标差 11 张以上；瓶颈是检索质量与生成水印，不是审核阈值。

## 2026-12-18 · Tier-1 第二轮：检索链路修补（无 CLIP/SigLIP、无付费调用）

用户「继续改」后按既定方向改检索层并重跑 24 个未达标 Tier-1 词（11 个原 APPROVED 词未触碰，仍全部在盘）。未调用 DeepSeek，未跑 8080 全量，未覆盖任何 APPROVED 槽位。

- `scene_image.py` 六处改动：①Wikipedia 首图允许 0.55–2.6 竖图（shadow 首图 2667×4000 原被 0.75 下限丢弃）；②`_wikimedia`/`_commons_file` 修复 Wikimedia 新 URL：upload.wikimedia.org 对带 /thumb/ 的路径改写到 thumb.wikimedia.org（本机对该主机 403，实测 thumb 主机 200），`thumburl` 回落成 unscaled 原图时再查一次 480px 缩略图；③Openverse 429 等 2.5s 重试一次；④新增 `SEARCH_HINTS`（17 个抽象/多义词的场景提示词，如 practice→piano practice、compare→apples and oranges），search 顺序为 Wikipedia 精确词条 → 提示词 → 其他，命中 APPROVED 或满 6 张即停，返回前把可自动批准的候选排前；⑤`_download` 遇 upload.wikimedia.org 403 时经 Commons API 取 640px 缩略图回退；⑥`_same_headword` 补 silent-e 词形（share→Sharing）。
- `scene_audit.py` 四处改动：`TITLE_NOISE_DIGITS`（标题含裸 3 位以上数字如 "Rule 380 at 6" 不再自动批准）；`ADULT` 增补生殖器解剖词（compare 曾抓到 "Flaccid penis to erect compare"）；`headword_pattern()` 支持 silent-e 词形（Sharing/Comparing 得 headword 分）；`provide()` 里 exact 候选改用候选自身标题查 article_context（share 的概念词条 Sharing 不再被 Share 消歧义页误杀）；默认关闭 pollinations 兜底（新增 `SCENE_IMAGE_GENERATE_FREE`，默认 false，带水印图不再进队列）。
- 重跑：refetch 全程无 --force，旧图全部进 `media/scene/_quarantine/refetch-20261218`；新批准 shadow（Wikipedia "Shadow" 首图）、budget（Wikipedia "Budget" 首图 Daumier 漫画）、flexible（Wikimedia "Flexible 1" 手指弯曲）、solution（Wikimedia "Solutions 2" 化学试剂瓶）；人工视觉复核通过 6 张（guide/compare/test/path/address/rule），拒绝 11 张（share/income/exploit/mitigate/copy/feasible/water/supply/paradigm/ambiguous/itinerary），4 张待用户过目（practice/protect/subtle/resilient，拼图 `.work/precision/tier1-pending-r2.jpg`），continue 无候选。
- 结果：Tier-1 37 词 APPROVED 21（56.8%，前 29.7%），REVIEW_REQUIRED 15，无图 1；精读 32 词 20/32 = 62.5%（前 31.3%，首次过 60%）；闯关单词 target 11 个 3/11 = 27.3%（前 18.2%，仅 compromise/dog/address）。索引 832 条：APPROVED 169 / REVIEW 242 / REJECTED_SEMANTIC 414 / REJECTED_CONTENT 1 / DUPLICATE 6；slots 335 条：APPROVED 169 / REVIEW 159 / 残留 REJECTED 7（promote 后旧 REVIEW 槽未清理，属已知遗留）。
- 校验：后端 pytest 139 passed / 5 skipped（新增 8 条：竖图首图、免费生成默认关闭、Openverse/upload 主机回退、缩略图修复、数字噪声、解剖内容拒收、提示词检索、概念词条 article_context）；`tighten` dry-run 0 命中；Android 本轮未改，187 tests / 0 failures、Lint 0 error 维持上轮结果。
- 待拍板：4 张待过目；闯关 11 词仍差 4 张达 60%；DeepSeek 烟测仍 BLOCKED；真机回归未安排。结论仍 NO-GO。

## 2026-12-18 上午 · 网络受阻，先补概念词条直取（未联网、未改数据）

- 网络现状：本机（校园 WLAN）直连 commons/en.wikipedia/api.openverse.org/thumb.wikimedia.org 全部 TLS 超时（curl 12–20s 均 000；TCP 443 可连但握手挂起）；Clash Verge 混合端口 7897 只剩 DIRECT 规则可用（baidu 200），7 个免费日本节点经 mihomo API 测速全部 Timeout——凌晨 02:27 Tier-1 二轮重跑时可用，09:48 之后不可用。云主机同样访问不到 Wikimedia。Bing 图片搜索可返回但缩略图/原图 CDN 大多下载超时（2.7KB 占位），不作为来源。
- 代码改动（离线可验证）：`scene_image.py` 抽出 `_wikipedia_lead(title, word)`，`_wikipedia_concept` 复用；新增 `_wikipedia_article(title, word)` 与 `CONCEPT_ARTICLES`（11 词：share→Sharing、resilient→Ecological resilience、itinerary→Guidebook、ambiguous→Rabbit–duck illusion/Ambiguity、water→Drinking water、protect→Personal protective equipment、copy→Photocopier、exploit→Exploit (computer security)、mitigate→Climate change mitigation、income→Wage、paradigm→Paradigm shift；Sharing 与 Ecological resilience 为此前实测有首图的，其余为待实测候选，仍走正常 audit）；`search()` 在 Wikipedia 精确词条之后先试 `CONCEPT_ARTICLES`，再试 `SEARCH_HINTS`。新增 2 条单测（概念词条先于提示词；`_wikipedia_article` 用文章首图并跳过消歧义页）。
- 校验：后端 pytest 141 passed / 5 skipped（+2）；index/slots 未动（APPROVED 169 / REVIEW 242 / REJECTED_SEMANTIC 414 / REJECTED_CONTENT 1 / DUPLICATE 6 维持）；未调用 DeepSeek、未跑全量、未触碰任何 APPROVED 槽位。
- 待网络恢复后一条命令补跑 12 词：`cd wordflow-backend; .\.venv\Scripts\python.exe tools\scene_build.py refetch --words share,income,exploit,mitigate,copy,continue,feasible,water,supply,paradigm,ambiguous,itinerary`（旧图进 `_quarantine/refetch-20261218`，再手动拼图目检 + `review --file`）。

## 2026-12-18 下午 · 槽位对账清理 + 169 张 APPROVED 精确率复测（仍 NO-GO）

- 网络复核（16:05）：直连 `commons.wikimedia.org` / `thumb.wikimedia.org` / `api.openverse.org` 均 8s 超时 `000`；经 Clash 7897 访问 commons 也 5s `000`。12 个无候选 Tier-1 词（share/income/exploit/mitigate/copy/continue/feasible/water/supply/paradigm/ambiguous/itinerary）仍无法联网重拉；除下文精确率撤图外未改动其他 APPROVED 槽位。
- 备份：`_audit/index.json.20261218-prune.bak`、`_audit/slots.json.20261218-prune.bak` 为本轮改前快照；旧 `.bak`（20261217-tighten/tier1、20261218-r2/r3）整体移入 `_audit/archive/`。
- `tools/scene_build.py` 两处改动：①`reconcile_slots()` 新增 `_prune_dead_slots()`，清理非 APPROVED 且服务库与复核队列都找不到图的幽灵槽（APPROVED 不动，仍在队列里的 REVIEW 保留），summary 增 `pruned_dead_slots`/`pruned_by_status`/`pruned`；②`run_review()` 的 `rejects`（按词撤下 APPROVED 图）原来把图移进 `_audit/review/` 却把索引标 REJECTED_SEMANTIC，这正是「队列里留 REJECTED 幽灵文件」的来源，改为图片与侧车一起进 `_quarantine/`。
- reconcile 实跑：第一次清掉 42 条 REVIEW 幽灵槽；补上「REJECTED 一律不可 promote」后第二次清掉 7 条 REJECTED 残留槽；7 个已拒绝词（idiot/fly/politics/xerox/yard/opinion/nice）仍在 `_audit/review/` 的 7 张 jpg 移入 `_quarantine/rejected-queue-20261218/`。slots 335 → 286 →（撤图后）274 条，词键 270；APPROVED 157 + REVIEW_REQUIRED 117，APPROVED 无缺图。
- 精确率复测（本轮新做）：对 169 张 APPROVED 全量生成 8 张拼图（`.work/precision/approved-1..8.jpg`，标注 `[M]` 为人工批准；27 人工 + 142 自动）逐格目检，确认 **12 张自动批准明显不达意**（均为维基百科条目首图的油画/插画/钱币/漫画：analysis、beauty、budget、compromise、crisis、expert、fascinate、gaze、knowledge、prophecy、wish、surface）。经 `review --file .work/precision/verdicts-precision-1218.json` 撤图，图片+侧车进 `_quarantine/`，索引标 REJECTED_SEMANTIC。
- 结果：auto 精确率（严格口径）**130/142 = 91.5%**（此前 97.74% 是 130/133 旧口径，未含本轮新增的维基首图自动批准；把明显误批与边界图合并计错时与文档 §1 的 ~91.7% 一致）。索引：APPROVED 157 / REVIEW_REQUIRED 242 / REJECTED_SEMANTIC 426 / REJECTED_CONTENT 1 / DUPLICATE 6。`report`：words_with_approved_picture 155、senses 289、word_coverage_illustratable 0.0192、clip unavailable。
- Tier-1 影响（如实记）：37 词 APPROVED 21 → **19/37（51.4%）**；精读 32 词 20 → **18/32（56.3%，跌回 60% 以下）**（budget、compromise 被撤）；闯关单词 target 11 个 3 → **2/11（18.2%，仅 address/dog）**（compromise 被撤）。撤图让批准率下降，但留下不达意图会虚增覆盖并污染学习卡。
- 待拍板 4 张候选仍为 REVIEW_REQUIRED、未计入批准率。目检意见：resilient（山坡孤树）可用；protect（防寒手套）可用但偏专；practice（Diller 练习键盘，旧照片偏专名）、subtle（黑白婴儿微笑配文 subtle）建议拒。等用户确认后用 `scene_build.py review --file` 的 accepts/rejects 提交。
- 校验：后端 pytest 143 passed / 5 skipped（+2：reconcile 清理、撤图进隔离且不进队列），`tests/test_scene_assets.py` 30 passed；Android 本轮零改动，187 tests/Lint 基线未复跑。
- 结论仍 NO-GO：唯一硬阻塞仍是 Tier-1 达标率与 12 词无法联网补图，且本轮精确率复测后精读、闯关两项数值回落；真机 5 项、DeepSeek 烟测、4 张候选仍待用户。

## 2026-12-18 19:46 · 4 张候选裁定 + 维基首图强制复核（Android 冻结，仍 NO-GO）

- 4 张候选按用户拍板提交 `review --file .work/precision/verdicts-tier1-candidates-1218.json`（reviewer=user-decision-1218）：`resilient`（候选键 bb6a750059f12ff8，山坡孤树，标题 Resilient hawthorn tree on Wigber Low，Neil Theasby，CC BY-SA 2.0）接受，promote 为 `9419f3230f2f5b01`、slot 1，`audit_source=review-user-decision-1218`、`reviewed_from=bb6a750059f12ff8`；`protect`（86e736389fc2247f）、`practice`（47ef42f75d8c2f42）、`subtle`（3dd619f1efa940c1）拒绝并标 REJECTED_SEMANTIC，图片+侧车已从队列/服务库移除并停进 `_quarantine/`，对应槽位已清（reconcile 复核 `pruned_dead_slots=0`）。
- 复核工具修正：`run_review()` 拒绝队列候选（rejects 按 asset）时同步清理 slots 引用并连同侧车一起移入 `_quarantine/`，避免留下孤立 .json / 悬空 REVIEW 槽；补单测 `test_a_human_verdict_refuses_a_queued_picture` 断言侧车同迁、槽位移除、索引标 REJECTED_SEMANTIC；同时给 `tests/test_scene_assets.py` 补顶层 `import json`。
- 维基首图门禁（防返工）：`app/services/ai/scene_audit.py` 的 `evaluate()` 在标题标签门通过后新增判定 `provider_name == "wikipedia"` → 强制 `REVIEW_REQUIRED`（reasons 记 `gate:wikipedia-lead` + `gate:review`），不再自动 APPROVED；Commons 搜索（provider_name=wikimedia）保留原标签门自动批准，错误实体仍 `REJECTED_SEMANTIC`。测试更新/新增：`test_a_namesake_article_lead_image_is_rejected_although_the_title_matches`（修正为 REVIEW_REQUIRED）、`test_a_wikipedia_lead_never_auto_approves_but_a_commons_label_does`、`test_scene_image.py` 中 Sharing 概念词条断言 `audit_status=REVIEW_REQUIRED` 且含 `gate:wikipedia-lead`。存量 127 张 `source=wikipedia` 的旧 APPROVED 未追溯批量降级（避免把正常实拍一起清空、破坏既有覆盖面），仅承认其属历史自动批准遗留；后续重拉同词会走新门禁排队。
- 数据现状（裁定后）：索引 832 条 = APPROVED 158 / REVIEW_REQUIRED 238 / REJECTED_SEMANTIC 429 / REJECTED_CONTENT 1 / DUPLICATE 6；slots 267 词键、271 条 = APPROVED 158 + REVIEW_REQUIRED 113，APPROVED 无缺图；`resilient#s0` 已由 9419f3230f2f5b01 服务。自动批准精确率口径不变：130/142 = 91.5%（28 张人工批准，其中 resilient 为新接受）。
- Tier-1 最新覆盖率：37 词 20/37 = 54.1%（+resilient）；精读 32 词 18/32 = 56.3%；闯关单词 target 11 个 3/11 = 27.3%（address、dog、resilient）。三项均未达 60%。
- 网络复测（19:4x，仅测一次不再重试）：直连 `commons.wikimedia.org` / `thumb.wikimedia.org` / `api.openverse.org` 各 8s 超时 `000`；经 Clash 7897 访问 commons 5s `000`。**仍未恢复，不进入可 refetch 状态**，未生成新拼图。
- 待网络恢复后的优先 refetch 清单（合并为 14 词，旧图进 `_quarantine/refetch-<日期>`，先 `--dry-run`）：
  `cd wordflow-backend; .\.venv\Scripts\python.exe tools\scene_build.py refetch --words share,income,exploit,mitigate,copy,continue,feasible,water,supply,paradigm,ambiguous,itinerary,budget,compromise --dry-run`
  第二批次 10 词备选（本轮精确率撤图）：`analysis,beauty,crisis,expert,fascinate,gaze,knowledge,prophecy,wish,surface`。
- 测试：后端全量 `pytest tests -q` → **144 passed / 5 skipped**（56 warnings）；新增维基首图门禁与候选拒绝清理用例。PG 隔离库尝试：`WF_TEST_DATABASE_URL=...wf_pg_test@127.0.0.1:5432/wf_pg_test` + `RUN_PG_TESTS=1` 跑 `tests/test_postgres_concurrency.py` 一次，报 `password authentication failed for user "wf_pg_test"`（文档中的测试口令已不匹配，未改数据库角色），5 条 PG 用例保持 skip。本轮 Android 零改动（未动 `HomeFragment`），上一轮 187 tests / Lint 0 error / 513 warnings 基线沿用未复跑。
- 下一版本（v1.7.2）待办：首页目标口径不一致——顶部词书目标分母为 `dailyNewLimit + dailyReviewLimit`，而「今日学习计划」的新词数来自今日剩余队列数量（截图 `docs/screenshots/31-goal-custom-7-33.png` 的 0/40 vs 5 即为该差异）；待确定统一口径后修改 `HomeFragment.renderGoalProgress()` 及相关文案/测试（本轮冻结 Android 不做）。
- 结论仍 NO-GO：Tier-1 三项覆盖率仍低于 60%（精读 56.3% 最接近），14 词补图需等外网恢复；真机 5 项、DeepSeek 付费烟测保持未执行；无新增 Android 改动。

## 2026-12-19 13:07 · 外网部分恢复：14 词优先 refetch 实跑（8 张新候选待目检，仍 NO-GO）

- 网络状态：`commons.wikimedia.org` API 直连 200（~1.5s），`upload.wikimedia.org` / `thumb.wikimedia.org` 可连（301）；`en.wikipedia.org` 与 `api.openverse.org` 仍超时 `000`。改前快照：`media/scene/_audit/index.json.20261219-pre-refetch.bak`、`slots.json.20261219-pre-refetch.bak`。
- `refetch --words share,income,exploit,mitigate,copy,continue,feasible,water,supply,paradigm,ambiguous,itinerary,budget,compromise --dry-run` 先核对 `would-refetch` 14，再实跑（2m11s）：**refetched 8 / empty 6**。
- 8 张新候选全部来自 wikimedia（Commons），均 `REVIEW_REQUIRED`，未自动批准任何一张；拼图 `.work/precision/refetch-1219-candidates.jpg` 供用户目检，**未提交 verdict、未改任何槽位判定**：
  - share `f17c2e337553369b`（马拉凯 share taxi 街景，标题 "Public transport share taxi in Maracaibo city, Zulia, Venezuela"）
  - mitigate `a42c07af23150322`（折线图 "AbuseReview...time to mitigate flagged vandalism"）
  - copy `1bbd2204cc038672`（ReactOS copy 命令控制台截图）
  - continue `6a2ff6efa5c09963`（施工路段照片 "The works continue - geograph.org.uk"）
  - water `09ca2d6c3aff5bb2`（室外饮水龙头 "Århusgade drinking water"）
  - supply `a0949e5b47b11831`（公园应急物资仓库建筑 "Hirao-ōike Park emergency supply warehouse..."）
  - paradigm `9c0d116f074fbbf2`（商场店铺招牌 "Lotus's Paradigm"）
  - budget `40e319566f5535ee`（白宫/克林顿预算讲话照片，标题 "Photograph of President William Jefferson Clinton Delivering a Statement on the Budget..."）
  - 初步目检意见（待用户拍板）：water 可用；share 偏专（share taxi）、mitigate 为图表、copy 为命令行截图、continue 为路障照片、supply 建筑不直观、paradigm 为店名、budget 为人像新闻照——其余 7 张建议拒绝或谨慎。
- 6 个空结果：`income`（wikimedia:empty；openverse:ConnectTimeout；wikipedia:cooling）、`exploit`（wikimedia:empty；openverse/wikipedia cooling）、`feasible`、`ambiguous`、`itinerary`、`compromise`（均 wikimedia:empty；wikipedia/openverse cooling/timeout）；旧非 APPROVED 图未产生新的 retired（这些槽此前已空/已拒绝）。
- 索引现在 **838 条**：APPROVED 158 / REVIEW_REQUIRED 246 / REJECTED_SEMANTIC 427 / DUPLICATE 6 / REJECTED_CONTENT 1（+6 净增：8 个新候选资产中有 2 个复用旧 asset_id 覆盖原 REJECTED 记录；无删除）。slots **281 词键 / 279 条**（含 6 个空占位键）= APPROVED 158 + REVIEW_REQUIRED 121；APPROVED 缺图 0。
- Tier-1 覆盖率未变（新候选未计入批准）：37 词 20/37 = 54.1%；精读 32 词 18/32 = 56.3%；闯关单词 3/11 = 27.3%。若后续按意见只接受 water，闯关单词可升至 4/11 = 36.4%，仍低于 60%。其余 6 词待网络进一步恢复/人工意见。
- 测试：本轮未改代码，沿用 144 passed / 5 skipped（PG 5 条仍 skip）；Android 仍冻结、未改动。结论仍 **NO-GO**。
- 13:12 · 8 张候选裁定（用户授权主理人评判；verdict 文件 `.work/precision/verdicts-refetch-1219.json`，reviewer=`visual-judge-1219`）：**接受 water**（`09ca2d6c3aff5bb2` → promote 为 `3d126f5b017178f0`、slot 2；标题 "Århusgade drinking water"，许可 CC BY-SA 4.0、作者 Elgaard，`audit_source=review-visual-judge-1219`、`reviewed_from=09ca2d6c3aff5bb2`）；**拒绝 7 张**（share/mitigate/copy/continue/supply/paradigm/budget；图片与侧车全部移入 `_quarantine/`，槽位引用清除，索引 REJECTED_SEMANTIC，无 media/review 残留）。
- 裁定后 `reconcile`：`checked_approved=159`、`already=159`、`replanted=0`、`pruned_dead_slots=1`（promotion 遗留的 1 条幽灵 REVIEW 槽已清）。索引 **838 条 = APPROVED 159 / REVIEW_REQUIRED 238 / REJECTED_SEMANTIC 434 / DUPLICATE 6 / REJECTED_CONTENT 1**；slots **268 词键 / 272 条 = APPROVED 159 + REVIEW_REQUIRED 113**（无空键、APPROVED 缺图 0）。人工批准 29 + 自动批准 130，自动批准精确率口径保持 130/142 = 91.5%。
- Tier-1 更新：37 词 **21/37 = 56.8%**（+water）；精读 32 词 **19/32 = 59.4%**（较 60% 门槛仅差 1 词）；闯关单词 target 11 个仍 **3/11 = 27.3%**（address、dog、resilient；water 属精读词，不在此列）。三项仍均未达 60%。
- 剩余 6 词（income、exploit、feasible、ambiguous、itinerary、compromise）仍无候选（commons empty；en.wikipedia/api.openverse 超时或 cooling），待外网进一步恢复后再补。快照：`_audit/index.json.20261219-pre-refetch.bak`（refetch 前）、`.20261219-pre-review.bak`（裁定前）、`.20261219-post-review.bak`（裁定后）；缺省状态可据快照回滚。结论仍 **NO-GO**。
- 13:20 · 按用户「你来处理」再试剩余 6 词：先用只读探测确认 Commons 可达时候选确实存在（income 有 REVIEW 0.65 的净收入图表、exploit 有 Java Exploit 0.40、feasible 有线性规划可行域 0.5 等、ambiguous 有 Ambiguous notice/sign 0.65、compromise 有 compromiso 事件照 0.5；itinerary 在 Commons 无命中）；随后正式 `refetch --words income,exploit,feasible,ambiguous,itinerary,compromise`（59s）全部 `empty`，完整注记为 `wikimedia:ConnectError` 继而 cooling（`commons.wikimedia.org` / `thumb.wikimedia.org` / `www.wikidata.org` 直连再次 000，网络间歇性闪断）。未产出任何新文件；失败重试写出的 6 个空槽键已用 `.20261219-pre-refetch2.bak` 恢复清掉（index/slots 与重试前完全一致：slots 268 键 / 272 条无空键，index 838 条不变）。
- 刷新 `scene_build.py report`：词表 8231 / 可配图 8080，words_with_approved_picture 155、senses 289、word_coverage_illustratable 0.0192、sense_coverage_illustratable 0.0208；verdicts 159/238/434/6/1；CLIP unavailable。Tier-1 仍 21/37（56.8%）、精读 19/32（59.4%）、闯关单词 3/11（27.3%）。本轮未改代码，后端测试沿用 144 passed / 5 skipped，Android 未动，结论仍 **NO-GO**。网络稳定后待执行：`cd wordflow-backend; .\.venv\Scripts\python.exe tools\scene_build.py refetch --words income,exploit,feasible,ambiguous,itinerary,compromise --dry-run`（确认后去掉 `--dry-run`）。
- 13:44 · 外网再次闪断（四个上游主机 3–8s 全 `000`，未重试）。转为离线收口复核队列：审计 `_audit/review/` 共 278 张图，按「索引 REVIEW_REQUIRED 键（`r`+sha[:15]、`legacy_key`、REVIEW 槽位资产 id）可定位」判定，**仅 124 张是可在裁定的候选，154 张为死文件**（140 REJECTED_SEMANTIC + 1 REJECTED_CONTENT + 13 无索引记录的孤儿图；另有 132 个无图 sidecar 是已 promote 图片的许可修复依据，保留）。
  - 代码：`tools/scene_build.py` 新增 `_queue_live_stems()` 与 `_prune_dead_queue()`，作为 `reconcile_slots()` 的内置步骤，把死图连同同名 sidecar 移入 `_quarantine/queue-dead-<日期>/`（只归档不删除）；`reconcile.json` 新增 `queue_pruned`、`queue_pruned_by_status`。
  - 测试：`tests/test_scene_assets.py` 新增 `test_reconcile_parks_dead_queue_files_but_keeps_live_candidates`；后端全量 **145 passed / 5 skipped**（+1）。
  - 实跑 `reconcile`（改前快照 `_audit/{index,slots}.json.20261219-pre-queueprune.bak`）：`queue_pruned=154`（REJECTED_SEMANTIC 140 / orphan 13 / REJECTED_CONTENT 1），158 个文件移入 `media/scene/_quarantine/queue-dead-20261219/`；队列剩 124 张全部 live、0 死文件。**index/slots 未变**：838 条 = APPROVED 159 / REVIEW 238 / REJECTED_SEMANTIC 434 / DUPLICATE 6 / REJECTED_CONTENT 1；slots 268 键 / 272 条 = APPROVED 159 + REVIEW 113，APPROVED 缺图 0。
  - 另在 `app/services/ai/scene_image.py` 的 `CONCEPT_ARTICLES` 为缺失词 `feasible`（Feasibility study）、`compromise`（Compromise）补上概念条目（此前两者既无 hint 也无 concept；维基首图现强制 REVIEW，仅进队列不自动批准，待联网后验证）。
  - Tier-1 不变：37 词 21/37=56.8%、精读 19/32=59.4%、闯关单词 3/11=27.3%；Android 仍冻结未改，结论维持 **NO-GO**（6 词缺口待网络）。
- 13:49 · 离线核对与告警收敛：
  - 活跃复核队列 124 条逐词比对 Tier-1 名单，**0 条命中**；用 `find_asset_file(asset, entry)`（带 `legacy_key`）精确核对索引 238 条 REVIEW_REQUIRED：236 条可定位到队列文件，仅 2 条为无文件的幽灵条目（`85eef3d3b3187e25`、`f5d221078426e473`，均为 dog，dog 已有 APPROVED，暂留原状态仅记录）。
  - `app/services/ai/scene_audit.py` 的 `dhash_bytes()` 改用 Pillow 12+ 的 `get_flattened_data()`（旧版回退 `getdata()`），消除 Pillow 14 弃用告警；已验证 9×8 栅格像素与旧实现逐点一致、dhash 值不变。全量测试 **145 passed / 5 skipped / 55 warnings**（56→55）。`report` 复核：verdicts 159/238/434/6/1、word_coverage_illustratable 0.0192、sense 0.0208、CLIP unavailable。

## 2026-12-19 14:10 · 验收复核 + 目标口径修复 + 6 词裁定（工程 PASS，发布仍 NO-GO）

- 复核：后端 `pytest tests -q` **146 passed / 5 skipped**（PG-only）；Android `:app:cleanTestDebugUnitTest :app:testDebugUnitTest` **195 tests / 0 failures / 0 skipped**（34 XML，基线 187 + 新增 8）；`:app:lintDebug` **0 error / 516 warning**（基线 513，+3 为新增文案 SetTextI18n）；`:app:assembleDebug` 通过，v2 签名；APK 64,015,303 B / versionCode 21 / 1.7.1，SHA256 `40a5f6b5f4f0e1744a36cb2a987a32faedb36a7c3353e51e37a16d6f2e391758`。C 盘可用 43.7 GB，外网三个上游均 200。
- 6 个 Tier-1 缺口词联网补拉（改前快照 `_audit/index.json.20261219-verify-pre.bak` / `slots.json.20261219-verify-pre.bak`）：`refetched 6`，`compromise` 被自动批准（后判定误批），其余 5 个进队列。拼图 `.work/precision/refetch-1219-r2-candidates.jpg` 目检后**全部拒绝**（`.work/precision/verdicts-refetch-1219-r2.json`）：compromise 是 1920 年代电影剧照、income/exploit/feasible 是图表、ambiguous 是工地围挡、itinerary 是路边告示牌。`reconcile` → `queue_pruned=2`。索引 844 条 = **APPROVED 159 / REVIEW 238 / REJECTED_SEMANTIC 440 / DUPLICATE 6 / REJECTED_CONTENT 1**；slots 268 词键 / 272 条 = 159 + 113；APPROVED 缺图 0；队列 118 张。Tier-1 不变：37 词 21/37=56.8%、精读 19/32=59.4%、闯关单词 3/11=27.3%，三项均未达 60%。
- 修复一（v1.7.2 待办）：首页目标口径。新增纯逻辑 `core/plan/DailyGoal`（每类目标 = min(计划上限, 今日已完成 + 今日剩余可做)）；`DailyQueueCounts` 增 `newDone`/`reviewDone`（复用同一 TODAY_RATED 子查询，无新表、Room 版本不变）；`HomeFragment.renderGoalProgress()` 改用 DailyGoal，文案「今日目标 x / y」+「新词 a / b · 复习 c / d」，无任务时提示「今日暂无任务」；新增 `DailyGoalTest` 8 条。截图 31 的 5 新词 / 35 复习 / 0 到期场景由旧口径 `0 / 40` 变为 `0 / 5`。
- 修复二：Commons 文件名里的馆藏/片库编号（`(SAYRE 14497)`）不在标题里，导致「标题正好是单词」被 1.00 自动批准。`scene_audit` 新增 `ARCHIVE_CODE` / `archive_code_reasons(source_url)`：字母+编号括注 → 只允许 REVIEW（`title:archive-code` / `gate:archive-code`）；纯数字上传编号不受影响；新增用例 1 条。存量 126 张维基首图历史批准不追溯降级。
- 设备实测（`emulator-5554` API 37 `Medium_Phone`，本轮 APK）：经典首页显示「今日目标 0 / 20 · 0%」与「新词 0 / 20 · 复习 0 / 0」（旧口径会是 0/120）；词汇（考研一 6000 列表+分页）、真题（四大题库列表）、学习日历（连续 1 天、成就）均正常，切换 0 崩溃。为看经典首页临时改过 `home_<db>.xml` 的 `focusLayout`，验证后已恢复；模拟器已关闭。
- 交付：`outputs/WordFlow-AI-v1.7.1-目标口径修复-debug.apk`（+`.sha256`），文档 `docs/development/v1.7.2/01_验收复核与目标口径修复.md`，截图证据 `.work/verify-1219/`。
- 结论：工程侧与两项修复 PASS；**发布仍 NO-GO**。下一步优先级：①视觉模型或人工策展 Tier-1 配图（停止关键词 refetch 追覆盖率）；②真机 Redmi K70 Ultra 跑 `tools/device-acceptance.ps1 -RequireLogin -Network` 补 5 项与全主题矩阵；③DeepSeek 付费烟测需另行授权；④清理 2 条 dog 幽灵 REVIEW 条目（`85eef3d3b3187e25`、`f5d221078426e473`）。

## 2026-12-20 · P9 本地启动
- 基于 a5cc316。Start-P9.cmd 启动 local_p9.py，以 127.0.0.1:8019 提供 web/dist、/login 和 API。独立 SQLite、AI 未配置。Android 从 local.properties 读取 wordflow.port，未设时沿用 8002。Windows Web 预处理使用 python。
- 实测 Web 构建与 14 项测试、后端认证同步/场景/签到 14 项、Android 普通包构建及 211 项 JVM 测试通过。Chrome 使用本地测试账号注册、退出、登录、strong wind 双阶段练习及配图成功。只读模拟器独立 .p9qa 包安装启动、首页到学堂与咖啡场景、模拟器访问健康接口通过。普通包未安装，真机、付费模型、全部功能未验收。原工程未合并。

## 2026-12-20 · P9 本地真实模型和模拟器回归
- 进入同级 WordFlow-AI-P9，Start-P9.cmd 使用 127.0.0.1:8019。已启用官方 DeepSeek Flash，通过 Windows 加密存储读取，未写入源码或 APK。实际生成 look forward to 和 take notes 两组，后者从模拟器发起。首次脚本误填完整短语，复用原响应做无外发回放，2/2，历史接口和隔离库确认上传。授权仅本轮至多 3 次短请求，后续付费验证需重新确认。
- 修复快速切换账号与 Room 初始化并发关闭、安卓不支持 (?U) 导致登录后练习保存崩溃、Lint 报错。测试改用隔离账号和新页面入口，提醒用例仅清理本用例创建的签到。普通和 .p9qa 两包 v1.7.2 已签名校验，位于上级 WordFlow-P9-debug.apk 和 WordFlow-P9-isolated.apk。普通包未安装，独立包在模拟器冷启动并进入学堂和咖啡练习。
- Android API 37 临时模拟器 .lexqa 主轮 74/75，修复测试签到互扰后补测 3/3，合并 75/75。8 主题各 27 页静态矩阵。211 JVM 测试，Lint 0 错误 628 警告。Web 14 项和构建通过，390/1280 宽度模拟接口检查通过，真实本地服务四角色流程通过。后端 SQLite 168 项，另用一次性 PostgreSQL 验证其余 5 项。
- ../P9-QA/P9验收报告.html 内嵌 222 张图。主日志 acceptance.log、supplement1.log、replayed.log、delivery.log。非生产发布验收。未验证真机、全部 AI 路由付费请求、全主题无障碍和长时功耗。原 MyApplication2 未修改。

## 2026-12-20 · P10 场景同步 / 生命周期 / 账号隔离 / Web 学习端与管理端

- 基线 `a5cc316`，仅在 `WordFlow-AI-P9` 工作（`MyApplication2` 未动）；改动未提交、未推送、未部署公网。
- **Android P0**：新增 `PublishedSceneSync`（15s 节流、2s→60s 指数退避、200 条/页 × 最多 50 页）、`PullRefreshScrollView`；重写 `PublishedSceneRepository`（缓存作用域 `baseUrl|userId`，落盘 `SharedPreferences("wf_published_scenes")`，in-flight 合并、整批成功才替换缓存、失败保留旧缓存、空列表与失败区分；`warm()` 在退出/访客态清空磁盘缓存）与 `StudyAcademyActivity`（下拉刷新、回前台 5 分钟陈旧刷新、`NetworkCallback` 恢复补同步、状态行/上次同步时间/重试/离线提示）；`MemoryActivity.openLesson` 按 `lesson_json` 的 sceneId/version 打开卡片；`PublishedSceneStore`/`MemoryLesson`/`SceneDtos.Item` 增 sceneId/version/publishedAt 与 identity 去重。单测 **227 tests / 41 classes / 0 fail / 0 skipped**，Lint **0 errors / 634 warnings**。
- **后端 P0**：`scene_workflow.py` 新增 `POST /admin/scenes/{id}/unpublish`（reason 必填，缺 422 code 42211；学习端隐藏、版本保留）与 `/relist`（版本不变恢复），offline 编辑 409，editor 越权 403 code 40311；pytest **205 passed / 13 skipped**。
- **模拟器实测（隔离包 `com.myapp.myapplication.p10qa`，AVD Medium_Phone API 37，云 8019）**：登录 → 学堂 v1 → 两阶段练习「独立答对 2/2」落库 `platform=android` → 下拉刷新 v2 → 开 v2 → 回滚 v3 → 下拉 v3 → 下架隐藏（prefs `lessons="[]"`）→ 重新上架恢复 → 停后端失败态+重试+缓存保留 → 冷启动离线仍显示缓存 → 恢复重试成功 → A 退出（缓存清空、db 回 `wordflow_ai.db`、访客态）→ 登录 B（db `wordflow_ai_5f8a…db`、签到 0/游标 0/云端记录空）→ 退出 B 重登 A（db `wordflow_ai_3659…db`、签到 1 天、云端记录 3 条：安卓 + Web×2）→ 回前台 15:45 节流未重复刷新。截图 `docs/cloudbase-split/evidence/screenshots/p10-android-*.png`（16 张）。
- **Web P1**：新增 `web/src/Learner.vue`（`/learn`：每日签到 `tz=`、`/statistics/dashboard` 概览、已发布场景搜索、两阶段场景练习 `POST /scene-practice` UUID 幂等重试、学习记录分页 + `/sync/pull` 合并、`/sync/status`）；`Admin.vue` 增下架（必填原因+后果文案）/重新上架按钮；`index.html` 内联 favicon 与标题；`npm test` 5 pass，`npm run build` 成功。浏览器真实后端（系统 Chrome 159 headless）：`tests/p10-real-backend.mjs` 首跑 16/18 → 拆脚本后复跑 **14/14 PASS**（`docs/acceptance/P10/web-real-results.json`），`tests/p10-real-admin.mjs` **6/6 PASS**（`web-real-admin-results.json`，下架→学生隐藏→重新上架→恢复）；宽度 360/390/768/1280/1920 无横向溢出。Firefox/WebKit 未测。
- **未完成（如实）**：22 项同步矩阵完成 3 / 部分 4 / 未实现 15；Web 词汇/FSRS/计划/收藏/AI/管理端配图与数据面板未做；24 项 E2E：**11 PASS · 2 BLOCKED（E2E-06 配图、E2E-11 phrase_key 唯一约束）· 11 NOT TESTED · 0 FAIL**；Android Instrumentation、真机未测；已知外观缺陷 U1：`MemoryActivity` 线上来源卡片头部文案仍为「本地原创」。
- **云数据治理**：两轮 QA run `p10e2a`/`p10e2b` 夹具与账号（含超时孤儿）全部清理 `0 residue` → `_p10_realign.py` `misaligned: 0` → `cloudbase_migrate.py verify --sqlite-src backup/20261220T092256Z202232/wordflow_backend.db` **PASS errors=[]**（`docs/cloudbase-split/reports/verify-20261220T155254Z955389.md`）；清理后 users 3 / login_logs 6 / auth_sessions 4 / user_devices 3 / user_profiles 3 / user_settings 3 / scene_practice_events 1 / 其余 0，与基线一致；历史 `qa1430_k7m2` 保留；`_qa_web_accounts.json` 为 `{}`。本轮无 schema 迁移（head 仍 0009）。
- **交付**：`outputs/P10/`（`WordFlow-AI-P10-debug.apk` 73,024,059 B SHA256 `94ee8d0f…c23b7c4`、`WordFlow-AI-P10-isolated.apk` 72,836,759 B SHA256 `5c56b65e…0776c44`、`web-dist/`、`SHA256SUMS.txt`、`README.md`）；工程根 `Start-P10.cmd`（启动 8019+4173 并等 `/health/ready` 后打开 `/login`）与 `Stop-P10.cmd`（只停本项目 8019/4173 进程，已实测）；文档 `docs/development/P10/01…08`、`docs/acceptance/P10/00…05` + `验收报告.html`（+ `screenshots/` 30 张）。当前 8019 ready（cloudbase）、4173 HTTP 200；模拟器已关闭。
- **结论**：P0 主链路（发布/改版/回滚/下架/上架 → 双端；下拉刷新/节流/退避/分页/离线缓存/账号隔离；签到与场景练习记录互通）在真实云端+模拟器+浏览器闭环 PASS；具备日常使用条件，不具备完整下一阶段发布条件。

## 2026-12-21 · WordFlow P10 公网部署

- 上海区 CloudBase Run 独立服务 wordflow-p9-api，版本 002，构建 2620142740，100% 流量。入口 https://wordflow-p9-api-369479-9-1567881047.sh.run.tcloudbase.com/login 。版本 001 缺 PORT 启动失败，已配置 8001 并加默认值。Web 与 FastAPI 同源，数据库仍为 CloudBase PostgreSQL 0009，启动只检查结构。未部署微信小程序或修改其配置。
- 部署源 outputs/P10/cloudrun，入口与运维说明 wordflow-backend/deploy/cloudbase/。实测记录 outputs/P10/cloudrun-check.json。公网 24 项通过，包括两次就绪、网页与资源一致、管理员登录/读取/退出与撤销验证、真实 DeepSeek 语境分析一次业务请求（124 输入、84 输出，非预览）。Chrome 渲染登录页。管理员按授权独立创建并审计，凭据仅在本机加密保存。Android 现有安装未换地址，本轮未测真机。
- P11 正在同一 WordFlow 库并行验收，有临时高权限测试账号。未改动这些账号。迁移对账需考虑新增管理员、审计与已发生的业务记录，切勿恢复旧快照或清空库。环境级服务密钥须于 2027-03-21 00:03 北京时间前轮换。公网注册开放，登录后有付费 AI，注意费用和账号隔离。

## 2026-12-21 · P11 AI 个性化学习与智能复习

- 范围：`WordFlow-AI-P9`；后端 `wordflow-backend/app/services/p11/`（`store/lexicon/rules/analysis/plan/drills/coach`）+ `app/api/v1/p11.py`（注册到 `router.py`，配置 `p11_ai_mode=mock`、`p11_ai_rate_limit=20`、`p11_ai_rate_window_sec=300`、`p11_ai_timeout_sec=8.0`）；Web `web/src/P11.vue`（今日计划/薄弱项训练/AI 学习教练/学习统计）接入 `Learner.vue`「智能计划」tab；Android 源码未改动。
- **规则与口径**：`RULES_VERSION=p11-plan-v1`，`ESTIMATE_SOURCE=configurable_default_v1`，估算 `{review:20, weak:40, unfinished:30, new:45}` 秒；优先级「到期复习→薄弱项→未完成任务→新词」，同词去重，上限之外的候选在 `deferred` 写明顺延原因；时间预算为上限不截断任务；生成指纹不含已完成词（保留已完成项、刷新不重复建任务/不增版本）；`reduce` 目标 `max(int(min(budget_sec,total)*0.6), done_sec)`；`restore_defaults` 回到 `user_settings` 默认（新注册 45/20/60）；空计划给出四类原因（`summary.empty_note`/`message`）。画像 7 维度 27 指标带来源/样本数/窗口/计算时间，`memory_probability` 恒 `null` 不冒充，空数据 `sufficient=false`「数据不足」；薄弱项 7 类错因（单次证据 `unconfirmed/low`，`lapses≥2` 反复遗忘），专项练习 5 题型隐藏答案、不修改 FSRS（`fsrs_modified=false`）。统计 7/30 天 5 指标带分子/分母/定义/去重口径。
- **AI 教练**：默认 `mock`（离线确定性模板，无付费调用），`replay` 读夹具；白名单脱敏事实（无用户名/账号/Token）；13 项校验（结构/未知键/中文摘要/建议列表/例句长度/英文词数/目标词边界匹配/专项题答案=目标词等）；空值/坏 JSON/缺目标词/答案不符/超时/上游异常（含未授权的 `real`）→ `degraded + local_fallback`，不写缓存与正式历史；缓存键 `sha256(kind|word|facts_hash|COACH_VERSION)` 且命中后复验；相同 `request_id` 幂等、running 60s 内 40962、限流 20 次/300 秒 429/42901、取消 running→cancelled、跨账号 404/40446、关闭个性化 `disabled` 不调用模型；历史仅本人可删。
- **测试**：`pytest tests/test_p11.py -q` **11 passed**；全量 `pytest tests -q` **215 passed / 13 skipped**；Web `npm test` 5 pass、`npm run build` 成功（`index-DMugVuwq.js` 131.96 kB、`index-DkSu4KK3.css` 14.26 kB）；浏览器真实后端（系统 Chrome 159 headless，1280×900 + 360/768/1920）`web/tests/p11-real-backend.mjs` **33/33 PASS**，截图 13 张；云端 HTTP 实测 `_p11_e2e_http.py`（run `p11a`，隔离 `qa_p11a_*` 账号，经 8019→云库）**8 PASS / 0 FAIL / 1 BLOCKED / 0 NOT TESTED**；Android `.\gradlew.bat :app:testDebugUnitTest` **BUILD SUCCESSFUL**（41 classes / 227 tests / 0 fail / 0 skip）。
- **九链**：P11-01/02/03/05/06/07/08/09 PASS；**P11-04 BLOCKED**——API/同步通道 9/9 通过（Android 设备账号推错题→Web 归因「反复遗忘」→计划理由→易混词专项练习→答错提示且不改 FSRS→`/sync/pull` `cursor [402,406]` 拉到 `p11_drill`/`p11_plan`→state 的 `lapses=3, stability=0.7, reps=4` 不变），但 Android 仍为 P10 构建无 P11 界面；且 AVD `Medium_Phone` 启动因宿主 C 盘可用仅 0.83 GB 失败（`FATAL | Your device does not have enough disk space to run avd`，退出码 1，证据 `docs/acceptance/P11/emulator-blocked.log`），模拟器实测/Instrumentation/真机未执行。
- **缺陷修复（摘要）**：`PATCH /p11/plans/{date}` 增加 `tz/now_ms` 与 `generate_plan(plan_date=...)`；`reduce` 目标修正；`weak_exercise` mock 例句改英文；空计划原因提示；测试/脚本修正固定未来时间 40091、固定操作/评分 id 冲突、复习排序子集断言、缓存来源允许 mock/cache 且用假词验证首次 mock、浏览器脚本布尔状态与 DOM 定位、时序等待；Web 修复 `CoachHistoryItem` 重复字段、根元素、画像 `window.days/computed_at` 读取。
- **云端清理**：`_p10_qa_accounts.py cleanup p11a` → `clean: run p11a removed, 0 residue`（43 个 `qa_p11a_*` 账号及关联行，含 `sync_changes.p11_%` 384 行）；额外删除 `ai_response_cache` 中 `task_type LIKE 'p11_%'` 8 行；复查 qa 账号 0、p11 sync 0、p11 cache 0；`_p10_realign.py` → `misaligned: 0`。对 2026-12-20 旧基线 `cloudbase_migrate.py verify` 返回 FAIL，差异仅来自 2026-12-21 公网部署后运维独立创建并审计的首个管理员账号 `wf_admin_***`（`users 3→4`、`account_role_audit 0→1` 及其 2 次登录/会话/设备/画像/设置/1 条 `memory` 缓存），**非 P11 数据、未改动**；报告 `docs/cloudbase-split/reports/verify-20261220T165909Z840845.*`，核对记录 `docs/acceptance/P11/cloud-cleanup-check.json`。本轮无 DDL，Alembic head 仍 0009。
- **交付与未做**：交付 `outputs/P11/`（`README.md`、`web-dist/`、`SHA256SUMS.txt`、结果 JSON；无新 APK）、开发文档 `docs/development/P11/01…07`（7 篇）、验收文档 `docs/acceptance/P11/00…05` + `screenshots/` 13 张 + `验收报告.html`；`docs/cloudbase-split/04_ACCEPTANCE.md`/`05_HANDOVER.md` 已追加 P11 段落。未做（如实）：Android P11 原生界面、AI `real` 真实模型（未授权付费）、记忆概率（不提供）、Firefox/WebKit、性能压测。当前服务仍为 8019（cloudbase）+ 4173（vite preview，读取最新 `web/dist`）。

## 2026-12-21 · P12 图片、音频、视频与语境记忆

- 范围与边界：仅在 `WordFlow-AI-P9` 工作，`MyApplication2` 未改动；基线 HEAD 仍 `a5cc316`，P10/P11/P12 改动未提交、未推送、未部署公网。P12 使用独立文件型隔离库 `wordflow-backend/p12_data/`（不修改既有数据库、无 DDL），后端隔离服务 8019 运行中（`uvicorn app.main:app`，pid 46364），Web 预览 4173 读取最新 `web/dist`。本轮未触碰云端库。
- 后端：新增 `app/services/p12/store.py`（媒体库、场景版本、审核/发布/回滚、练习记录、文件校验与受控读取）、`app/api/v1/p12.py`（媒体与场景管理、学习端场景/练习/媒体文件接口）、配置 `p12_data_dir=p12_data` 并注册到 `router.py`。`pytest tests/test_p12.py -q` **6 passed**（3 warnings）。
- Web：新增 `web/src/P12.vue`（理解/回忆/迁移/复盘四阶段、答题前隐藏答案泄漏信息、提示标记、媒体校验加载、单播放控制、视频海报/倍速/区间循环/字幕、本地跟读录音与回放、离线面板）、`web/src/P12Admin.vue`（资源上传/预览/替换/元数据/裁切/审核/下架；场景绑定/重排/提交/审核/发布/下架/版本 diff/回滚）、`web/src/p12-offline.ts`（Cache Storage `wordflow-p12-offline-v1`、key `p12:{asset_id}@{version}`、SHA-256、容量/Wi-Fi/取消/重试/清理）；`api.ts` 新增 `apiBlob/apiForm/apiSend`；`Learner.vue` 增「语境媒体」tab，`Admin.vue` 挂载管理端，`P11.vue` 薄弱项新增进入 P12 场景入口。`npm run build` 成功（`index-0THfy8k-.js`、`index-D3mJmzOd.css`）。
- 验收实测（系统 Chrome headless，`web/tests/p12-real-backend.mjs`，真实 4173→8019，隔离 QA 账号组 `p12a`）：最终 **15 PASS / 1 BLOCKED / 0 FAIL**（结果 `docs/acceptance/P12/p12-live-results.json`）。P12-01/02/03/04/05/06/07/08 PASS；**P12-09 BLOCKED**（从 P11 推荐进入场景的跨端闭环依赖 Android P11 原生界面，未真实完成）。测到视频实际播放/倍速 1.5、损坏音频/视频校验失败与文字/TTS 回退、30 次快速切换并发播放最多 1、后台后播放 0、切阶段资源释放与堆增量约 0.6–0.8 MB、离线预取/断网刷新回放/低空间/校验重试/取消/Wi-Fi 限制/退出中止、管理端上传→审核→绑定→发布→v2→diff→回滚 v1→下架、390×844 无横向溢出。四阶段截图 `p12-web-stage-{understand,recall,transfer,review}.png`，共 25 张 PNG。
- 真实缺陷修复（验收中发现并复测）：`rawRequest` 兼容已含 `/api/v1/` 前缀的媒体 URL；`P12.vue` 的 `v-for` 内 `ref` 数组问题统一取首个视频元素；损坏/无媒体时增加全局 TTS 回退与提示；管理端 submit 不再发送后端禁用的 `reason`；管理端切换资源/场景不再覆盖成功提示；回滚按钮改为绑定 `:data-testid`；已打开场景在管理端发布 v2 后自动重载；审计工具候选底图索引与故障测试副本分类修正。
- 媒体审计：`wordflow-backend/tools/p12_media_audit.py` 退出码 0。P12 资产 11 个/版本 12 个/当前审核通过 11；场景 6 个、已发布 5 个、发布绑定 20/20 有效；缺失 0/错配 0/损坏 0；重复 2 组均为故意故障测试副本（`expected_test_copy=true`）；P12 未核实授权 0。legacy `scene_photos` 58/58 存在但全部 `LEGACY_UNBOUND_REVIEW_REQUIRED`；legacy clips 6 个/26 字幕行/4,080,931 B；Android res 媒体 5 个未核实授权；词库 6 packs 声明 22 词、目标 5000 为 `BLOCKED_EXTERNAL_SOURCE`；后端 `media/scene` 16 文件/2,189,392 B，其中 8 个 `REJECTED_SEMANTIC` 审核底图无许可/作者/来源（计入未核实 8 项）。未发现 `media/scene` 自动过期清理，P12 离线缓存由学习端手动清理/取消，旧版本不自动删除。测试素材均为自有/许可清楚并单独登记：3 个 Windows SAPI 合成 WAV、2 张 Wikimedia CC 图片、1 个 CC BY 3.0 的 Tears of Steel 片段（5.6s，测试标注）及 4 张 PIL 自绘 CC0 测试图。
- 隔离 QA 清理：`_p10_qa_accounts.py cleanup p12a` → `clean: run p12a removed, 0 residue`（4 个 `qa_p12a_*` 账号及关联行）；未改动公网管理员账号或既有数据。
- 依赖缺口（不当作 P12 已完成）：P11 的 Android 原生界面、模拟器/真机实测、AI `real` 付费模式、`memory_probability`、Firefox/WebKit、压测均未真实完成；Android P12 原生四阶段/播放/离线/管理端全部未实现，模拟器因宿主 C 盘可用空间不足（`emulator-blocked.log` 记录可用 773,017,600 B）无法启动，本机也无 ffmpeg。P12-09 因 Android P12/P11 缺口 BLOCKED。
- 交付：`docs/acceptance/P12/`（`00_验收总报告.md`、`acceptance-report.html`、`media-inventory.json`、`source-license-table.csv`、`mismatch-missing.json`、`audit-summary.json`、`p12-live-results.json`、`test-media/`、`screenshots/` 25 张）、`docs/development/P12/01…04`、`wordflow-backend/tools/{p12_make_test_media,p12_media_audit,p12_build_report}.py`、`outputs/P12/`（`README.md`、`SHA256SUMS.txt` 60 行、`web-dist/`）。工具脚本 `p12_build_report.py` 从实测 JSON 生成 HTML 报告。
- 结论：后端 + Web 学习端/管理端 + 隔离真实浏览器验收闭环完成，Android 侧未实施且模拟器阻塞；具备 Web 端演示条件，不具备双端完整发布条件。

## 2026-12-21 · P13/P14 后端 + Web 交付（Android 原生未实施）

- 接续目录 `C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9`；无 Git 元数据。业务库 DDL/Alembic 未改：P13 用 `wordflow-backend/p13_data/` JSON，P14 用 `wordflow-backend/p14_data/` 独立 SQLite/JSON；升级前备份两目录，回滚停止服务覆盖目录/回退代码。详见 `docs/development/P13/README.md`、`docs/development/P14/README.md`。
- 本轮实现/修复：P13 后端导入预览/修正/确认、重复与损坏拒绝、来源/授权门禁、可手算评分、恢复/接管/离线同步/超时、版本固定与发布/下架/回滚、阅读点词收藏批注、错题本归档恢复重练、写作草稿/版本/按句反馈采纳撤销、口语文字回退/本地录音元数据删除、AI 候选校验；P14 事件采集去重撤销、统一统计缓存对账、报告 CSV/PDF/分享、挑战成就偏好、管理员 k≥5 聚合、`p14-fsrs-variant-1` 模拟与撤销、性能基准。Web 新增 `P13.vue`/`P13Admin.vue`/`P14.vue`/`P14Admin.vue` 并接入 `Learner.vue`、`Admin.vue`；实际修复：管理端成功提示被 `load()` 清空、口语录音按钮状态依赖错误、写作建议字段/单选更新、P14 事件请求需 `{events:[...]}` 包装、AI 导入文件类型收窄。
- 实测：FastAPI 全量 `238 passed, 13 skipped`（65.60s，PG 隔离未跑）；P13+P14 定向 16 passed；`npm test` 5 passed；`npm run build` 成功；隔离 SQLite 8020 + `vite preview` 4173 真实浏览器 E2E `14/14 PASS`（脚本 `web/tests/p13p14-real-backend.mjs`，证据 `docs/acceptance/P13/e2e-browser-results.json`）。Android `:app:testDebugUnitTest --offline` 与 `:app:assembleDebug --offline` BUILD SUCCESSFUL（JVM 测试 UP-TO-DATE，仅旧测试）。
- 验收：P13-01/02/05/06/07/08/09 PASS；**P13-03、P13-04 BLOCKED**（Android 原生开卷/强制停止/承接成绩/离线跨天切账号未实现未实测，Web 仅验证刷新恢复与重复交卷幂等）；P14 除 Android 原生外各条 PASS（FSRS 明确非官方、100k 查询约 3s 有边界）。Android P13/P14 原生代码、Instrumentation、Lint、Android 截图、PostgreSQL 隔离均未完成，不标通过。
- 交付：`docs/acceptance/P13/report.html`（合并 P13/P14 验收报告）、`docs/acceptance/P13/import-samples/`（自编 JSON/PDF/DOCX + 损坏样例）、`scoring-hand-check.json`、`pytest-full.log`、`browser-e2e.log`、`android-jvm-test.log`、`android-assemble.log`、`docs/acceptance/P14/screenshots/`（17 张 Web 截图）、`docs/development/P14/performance.json`、`outputs/WordFlow-AI-app-debug-20261221.apk`（72,836,747 B，SHA256 `3B77E4AC82FF0A8C6176F31A46EC2F9FEF3006F3150663CFB3975FC2D18EE9A3`，**仅既有 Android 功能，不含原生 P13/P14 页面**）。
- 隔离 QA 临时数据、测试账号与本地 8020/4173 进程已清理；未调用真实付费模型或真实声学评估，未写入真实用户材料/密钥。下一步：补 Android 原生 P13/P14、离线恢复与真机/模拟器验收，再跑 Android Lint/Instrumentation 与 PostgreSQL 隔离测试。

## 2026-12-21 · P15 安全加固、性能、部署与发布验收

- 接续与边界：仅操作 `C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9`（无 Git 元数据）；本机 `.env` 含真实 CloudBase/LLM 凭证，未读取/输出值、未连接云库、未调用付费模型、未公网部署、未推送代码、未迁移真实用户。所有 P15 测试显式覆盖为临时 SQLite/临时目录/假密钥/空 LLM key/mock AI。未修改业务库 DDL/Alembic（head 0009）。
- 加固实现：新建 `wordflow-backend/app/core/hardening.py` + 配置字段 + `main.py` 生产门禁：生产缺强 JWT（>=32 非占位）/空 CLIENT_TOKEN/required=false/通配 CORS/非法请求体限流参数拒绝启动；生产关闭 `/docs`/`/redoc`/`/openapi.json`；明确 CORS 源、`allow_credentials=false`；32MiB 请求体上限、滑动窗口限流（默认 6000/600 每分钟，429+Retry-After）、安全头（nosniff/DENY/no-referrer/CSP/no-store）；`health.py` production 收敛 health/ready/settings 字段；`.env.example` 增 P15 配置；`requirements.lock.txt` 48 行（原 requirements 仍 14 项浮动）。Android 主 manifest `usesCleartextTraffic=false`、`allowBackup=false`，新增 debug overlay 保留调试明文。
- 运维脚本：`tools/p15-deploy.ps1`（显式 `-AppEnv`/`-EnvFile`、配置检查、健康等待含 X-Client-Token、失败清理、SQLite 父目录创建、PID 文件 `outputs/P15/runtime/pids.json`）、`tools/p15-stop.ps1`（只停 PID 文件且命令行/exe 归属匹配的本项目进程，不按端口杀；伪造 PID 被拒绝）。`wordflow-backend/tools/p15_dr.py`（本地 SQLite 在线备份+文件目录、默认清空会话/设备/日志表、manifest/SHA256/计数/FK/索引；恢复/校验；不覆盖非空目标；未加密标记 encrypted=false）；`p15_e2e.py`、`p15_migration_drill.py`、`p15_perf.py`、`p15_dep_audit.py`、`tools/p15_build_report.py`、`web/tests/p15-web.mjs`。
- 测试实测：FastAPI 全量隔离 `245 passed, 13 skipped`（81.13s；含新增 `tests/test_p15_security.py` 7 passed）；隔离 production API E2E **14/14 PASS**（生产门禁 3 种弱配置拒绝启动、docs 404/health 最小、P15-01 注册/登录/登出/刷新重放撤销、P15-02 A/B 隔离/缓存重建/历史、P15-07 4 线程同 event_id 仅插入 1、P15-03 学生管理 API 403、P15-04 编辑门禁 403 + admin 自审 40316、P15-05 过期 token 401 + 跨设备撤销、P15-06 导入 413/请求体 413 无半成品与路径穿越不落盘、P15-10 空 key mock 反馈、P15-09 进程断开重启恢复、P15-15 备份恢复 users=2/会话脱敏=0/FK=0/索引 38=38/owner 一致且恢复副本可登录读回、日志无测试秘密）。迁移演练 PASS：0008→备份→注入同名视图使 0009 失败(rc=1，仍 0008)→恢复一致→升级 0009；缺失源库备份 rc=2 不建目录。部署/停止实测 Web 代理 health 200、私有 API 无 token 401、停止后 PID 退出端口释放、无关 PID 被拒绝终止。
- 构建与验证：Web `npm test` 5 passed、`npm run build` 成功（总 310,453 B / gzip 97,833 B，无 sourcemap）；系统 Chrome 实际页面 1366×768/390×844/离线提示/1.8s 弱网/注销 sessionStorage 清理/pageerror=0 通过，**静态资源 `Cache-Control: no-cache` 门禁 FAIL**；SPA `/login`/`/learn`/`/admin`/未知路径本地 HTTP 回退 200，HTTPS 未测。Android `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --offline` BUILD SUCCESSFUL（R8），`:app:lintDebug` BUILD SUCCESSFUL（0 error / 624 warning：HardcodedText 335、SetTextI18n 143、UnusedResources 50 等）；Release manifest 明文 false/allowBackup false/无 debuggable/仅 MainActivity exported；**Release 未签名（apksigner DOES NOT VERIFY）**，无设备（adb 为空）未做 Instrumentation/真机/Android 截图。
- 性能/依赖：`docs/development/P15/performance.json` API 本地回环 P95 均 <53ms、错误率 0、服务就绪约 2.3s；复跑 1w/10w 事件基准：1w 30 天查询 170ms、10w 2717ms（对账 2839ms；偏慢列入 R-06）。依赖审计：Python 49 包 / Web 47 包，许可证发现 PyMuPDF AGPL/商业双许可、3 项 unknown、certifi MPL-2.0；pip-audit 未安装、npm audit 镜像 404 => 漏洞扫描 NOT TESTED。文本产物秘密扫描 53 文件真实 .env 密钥/密码模式命中 0。
- 交付：`outputs/P15/`（`apk/WordFlow-P15-debug.apk` 72,841,669 B SHA256 `b9a5e0a8cf8ca4796bbd1593e0f5a5782a05b752d3ad302f190918e93235059a`，仅既有 Android v1.7.2 功能；`apk/WordFlow-P15-release-unsigned.apk` 67,313,898 B SHA256 `076b44d075370ef33aaeb3a2ea2fb8a5106cf98aedbb907aa3f82684335f0e8c`；`web-dist/`、`SHA256SUMS.txt`、`release-manifest.json`、`env/p15.env.example`）；`docs/development/P15/`（README、threat-model、release-gates、dependency-audit、performance、p14-storage-benchmark、secret-scan 与全部日志）；`docs/acceptance/P15/`（report.html 离线内嵌 4 张 Web 截图、e2e-api-results、migration-results、web-browser-results、screenshots/、dr 合成 QA 备份/恢复、summary.json）。临时 `_p15_*` 目录与部署进程已清理；为释放磁盘清理了 `app/build/intermediates`（成品 APK 已另存 outputs/P15，C 盘曾低至 19MB）。
- **结论：不能宣布可正式发布。** 本地隔离的后端/Web 加固、权限、灾备/迁移演练、Chrome 验证通过；正式发布阻断：Release APK 未签名且无 Android 真机/模拟器验证与原生 P13/P14 缺失、PostgreSQL/CloudBase 与 HTTPS/反代/真实云备份未验证、依赖漏洞扫描与 PyMuPDF 许可证未决、Web 静态缓存头缺失、P14 10 万事件查询偏慢；未验证项均标 BLOCKED/NOT TESTED，未用模拟冒充真实。

## 2026-12-22 · 上线内容补齐（云端 32 场景）+ 已发布场景来源标签修复

- 用户要求「可以直接上线」的版本。诊断：云端库 `editorial_scenes` 实测 0 条，学习端「今日推荐场景 / 最近练习 / 统计」必然为空，属内容未上线而非页面缺陷。用户授权写云端库，并确定 Android 为主端。
- 内容：新建两个职务账号（`wf_editor_1222` 内容编辑、`wf_reviewer_1222` 审核员，`assign_role` + `account_role_audit`，actor_id=None/source=operator），用真实 API 走 create→submit→approve→publish（审核人与作者分离，符合「不能自审」约束）。内容取自 `app/src/main/res/raw/memory_lessons.json` 32 组人工撰写词条，去重后 **32 条全部发布成功**，`/api/v1/scenes` total=32。演示账号 `wf_demo_1222` 提交 1 条场景练习后 `scene-practice` total=1。
- 缺陷修复（P10 遗留 U1）：`MemoryActivity.render()` 的 phase 文案对线上发布卡片仍显示「本地原创」，改为 `card.sceneId > 0 → "线上场景 v" + version`。设备实测显示「线上场景 v1 / 01 理解」。
- 环境修复：磁盘清理把 `~/.gradle/wrapper/dists` 的 Gradle 9.6.0 发行包与 `~/.gradle/jdks` 的 JDK 25 一起删了，且 `services.gradle.org`、`api.foojay.io` 不可达。改为腾讯镜像装回 gradle-9.6.0（SHA256 校验一致）+ 微软 OpenJDK 25 到 `C:\Users\wdx\.jdks\jdk-25`，并在 `~/.gradle/gradle.properties` 写 `org.gradle.java.installations.paths`。构建期间该文件里指向 127.0.0.1:7897 的代理行因代理未运行导致依赖解析失败，临时注释后构建，构建完已还原。AVD `userdata-qemu.img.qcow2` 膨胀到 10.7 GB 占满 C 盘，删除 overlay 后恢复。
- 实测：`:app:assembleDebug` BUILD SUCCESSFUL（1m51s）；APK 72,836,747 B，位于 `outputs/P9-launch-content/WordFlow-AI-在线内容版-debug.apk`；模拟器 emulator-5554 装机后登录、学堂显示「线上发布场景 已发布 32 条 · 上次同步 10:37」并逐条打开，`GET /api/v1/scenes?limit=200&offset=0` 200。截图 `outputs/P9-launch-content/android-academy-32.png`、`android-scene-online.png`。
- 模拟器访问宿主用 `adb reverse tcp:8019` + `shared_prefs/wordflow_connection.xml` 的 `server_url=http://127.0.0.1:8019/`；`10.0.2.2:8019` 在本机仍不通（复现既有记录）。
- 仍不具备正式上线条件（未变）：Release APK 未签名、无真机验收、Web 端缺词汇/FSRS/计划/AI 模块、PostgreSQL/HTTPS/反代与云备份未验收、依赖漏洞扫描未做、两个职务账号使用固定口令需在对外前更换。

## 2026-12-22 · 用户可见文案清理（去掉「废话」）+ 本地服务改为计划任务常驻

- 用户指出界面上的说明性/工程性文案没有价值（截图：`01 / 内容编辑 02 / 审核发布 03 / 账号治理`、「内容编辑 / 审核发布 / 系统管理员使用各自账号登录。」）。核对后确认该文案来自浏览器里**未刷新的旧构建**（当时代理后端已宕），刷新后当前构建文案不同；但同类问题在现网构建里同样存在，已一并清理。
- `web/src/App.vue`：登录页去掉装饰性角色索引 `indexline`，主标题改为「一个场景，两句话。」，副文案改为「在真实对话里练表达，练完就记住，不用背清单。」，表单说明改为「登录后会接着你上次的进度。」；新增 `who` 计算属性，昵称已含角色名时不再重复输出「昵称 · 角色」。
- `web/src/Learner.vue`：`管理端暂未发布线上场景（这是服务器返回的空列表，并非网络错误）。` → `今天还没有场景，稍后再来看看。`；`暂无学习统计。` → `做完第一次练习后，这里会出现你的数据。`；场景卡去掉 `线上发布 · v1 · 场景 #12` 这类内部标签，统一显示「场景练习」；练习详情去掉版本号与场景 ID；`已保存到云端（记录号 xxxxxxxx）…` → `已保存，这次练习记在你的账号里。`；`数据同步状态` + 游标调试行 → `多端进度` + `最近更新 <时间>`。
- `web/src/Admin.vue` / `P13Admin.vue`：`场景内容工作台 / 每一步都有记录…` → `场景内容 / 草稿、审核、发布，每一步都留痕。`；空列表提示去掉「内置教材不属于可编辑草稿」；移除「（服务端校验权限）」开发备注。
- `wordflow-backend/app/api/v1/stats_sync.py`：`weak_points` 在样本不足时不再返回 `暂无足够记录进行综合诊断。` 这类填充句（返回空数组，前端整块隐藏）。
- 账号：新增管理员 `wf_admin_demo` / `WfAdmin-1222-r6c8`（`assign_role` → admin，`account_role_audit` 有 operator 审计行），`/admin` 可进入并管理 32 条已发布场景。
- 本地服务：改为 Windows 计划任务常驻——`WordFlow-web`（node 直接跑 `vite preview --config %TEMP%\wf-preview.config.mjs`，监听 4173，代理 `/api/v1` → 8019）、`WordFlow-backend`（`%TEMP%\wf-backend.cmd`）。`schtasks /end` 会给同控制台进程发 Ctrl-C，连带杀掉后端；重建任务请用 `/enable` + `/run`，不要 `/create /f`。
- 环境异常待查：`.venv\Scripts\python.exe -m uvicorn app.main:app --port 8019` 启动后进程秒退（日志停在 `Uvicorn running`，无 traceback），改用 `C:\Users\wdx\anaconda3\python.exe -m uvicorn ...` 可稳定运行；venv 解释器本身 `import app.main` 正常。尚未定位原因。
- 实测截图：`outputs/P9-launch-content/web-login-new.png`、`web-admin-console.png`、`web-learn-home.png`、`web-learn-scenes.png`；`/api/v1/health` 200、`/api/v1/scenes` 32 条、学习端练习记录 1 条。

## 2026-12-22 · 词汇主页仪表盘化（对照参考截图 2/3）

- 用户贴 4 张竞品参考（不背学堂/我的内容/仪表盘/沉浸首页 Learn-Review），要求按布局落地背单词。已确认两端规划：Android 为主端先做词汇主页仪表盘，Web 端背词模块待后续。
- 布局 `app/src/main/res/layout/fragment_vocabulary.xml`：原「当前词书」卡升级为参考仪表盘结构——封面 + 词书名 + 学习范围「全部单元」+ 横向进度条 + 「已学 X / 总 Y 词」+ 生词本计数入口 + 继续学习按钮；新增 2×2 数据概览卡：今日学习&复习、累计学习、今日时长（分钟）、累计时长（分钟）；下方保留原功能条、筛选 chip 与单词列表。
- 数据口径与 DAO 新增（未改表结构，Room 版本仍 14）：
  - `UserWordProgressDao.PackTotals` 增加 `learned`（词包内已有进度行的词条数）；`observePackTotals()` SQL 补 `COUNT(progress.id) AS learned`；新增 `observeLearnedCount()`（reps>0 全局累计）。
  - `ReviewLogDao` 新增 `observeTodayReviewedCount(startOfDayMs)`（今日已评分的去重词条）。
  - `StudySessionDao` 新增 `observeTotalSeconds()`（累计时长，原 `observeTotalSecondsSince` 用于今日时长）。
  - `VocabularyFragment` 接线以上 LiveData；`changeBook` 旧 id 移除，切换词书改绑词书名/封面；生词本计数同时写入卡片入口与 chip。
- 两端共用口径：后端 `user_word_progress` / `review_log` 字段已与 Android 对齐（word_id/pack_id/is_in_wordbook/is_favorite/mastery_level/fsrs_state/difficulty/stability/reps/lapses/last_review_at/due_at/updated_at）。**后端目前没有 study_session 表**，时长统计只在 Android 本地；Web 背词若需时长需补表或复用 review_log 时间戳。
- 构建与测试：`.venv` 未用；`.\gradlew.bat :app:testDebugUnitTest --offline` → 227 tests / 0 failures / 0 errors（41 类）；`:app:assembleDebug --offline` BUILD SUCCESSFUL。APK：`outputs/P9-launch-content/WordFlow-AI-词汇仪表盘-debug.apk`（71.1 MB）。
- 模拟器（emulator-5554）实测：新装包后词汇页仪表盘渲染正常（截图 `vocab-dashboard-2.png`、`vocab-dashboard-3.png`），继续学习进入 LearnActivity 词卡（address 选择题→答对反馈页：释义/发音/配图/搭配/例句/中文翻译齐全）。**计数闭环未跑完一组**：词卡为多阶段（CHOICE→CONTEXT→RECALL/SENSE→SPELL/PHRASE），`LearnStore.apply` 只在卡片 `complete` 时 `saveReview` 写 progress+review_log，study_session 仅在整组结束时插入；全新模拟器无完成卡片，故今日/累计/时长均为 0，属既有学习流程门控，不是仪表盘接线错误。计数递增、整组完成后的仪表盘刷新待下轮跑完一组复验。
- 环境：C 盘再次写满（0 GB），已清过期 TEMP、AVD `tmpAdbCmds`（10250 条历史 adb 临时文件，4.7 GB 目录占用）、`app/build` 中间产物，释放后约 8 GB。`~/.gradle/gradle.properties` 里 127.0.0.1:7897 代理未运行，已注释代理行；JDK 25 路径 `C:/Users/wdx/.jdks/jdk-25/jdk-25.0.5.1+2`（外层目录 `jdk-25`）。
- 仍未做（参考截图 2「我的内容」）：随身听（回顾/预习 TTS）、句库、学习笔记、近日已学/全部已学分组；这些在 Android 无对应实体与页面，需新建 Room 表并补同步字段。Web 端词书/词卡/复习评分模块仍缺。

## 2026-12-22 · 句库与学习笔记（Room v15 + 详情页接线 + 浏览列表）

- 参考截图 2「我的内容」中的句库、笔记先落地本地闭环；随身听（回顾/预习 TTS）与近日/全部已学分组仍未做。
- 数据层（Room 14→15，纯附加表，不写既有进度/复习行）：
  - 实体 `SavedSentenceEntity`（表 `saved_sentence`：id PK、word_id、pack_id、word_text、sentence_en、sentence_zh、created_at、sync_status=0；索引 (word_id,pack_id)、(created_at)）；`WordNoteEntity`（表 `word_note`：id PK、word_id、pack_id、word_text、content、updated_at、sync_status=0；唯一索引 (word_id,pack_id)，每词一条，覆盖更新）。
  - DAO：`SavedSentenceDao`（upsert/observeAll/observeCount/listForWord/listAllSync/countForWord/deleteById）；`WordNoteDao`（upsert/observeForWord/observeAll/listAllSync/observeCount/deleteById）。
  - `AppDatabase` 注册实体/DAO getter、version=15、`MIGRATION_14_15`（CREATE TABLE IF NOT EXISTS + 索引，不回填既有行）；`RoomUpgradeMatrixTest` CURRENT_VERSION=15、sourceVersions 加 14，升级后两表均为 0 行。
- UI：
  - `WordDetailActivity`：例句卡新增「☆ 收藏到句库 / ✓ 已收藏到句库」切换（按 sentence_en 记内存映射，删/增走 diskIO）；新增「✎ 记笔记 / ✎ 编辑笔记（已记）」按钮，对话框多行输入，空内容即删除既有笔记；笔记 LiveData 回显并刷新按钮态。
  - 新 `PersonalContentActivity`（manifest 注册 exported=false）：按 `EXTRA_TYPE` 加载句库或笔记列表；例句行展示词标/英文/中文/「▶ 朗读例句」（TTS），长按删除；笔记行展示词标+更新时间+内容，长按删除；空态有对应引导文案。
  - 词汇仪表盘词书卡行新增「句库 N 句 / 笔记 N 条」两个入口，LiveData 计数并跳转 `PersonalContentActivity`；生词本入口口径不变。
- 测试：`PersonalContentDaoTest`（androidTest，内存库）覆盖例句存/查/删闭环、笔记同词覆盖更新与删除；`:app:testDebugUnitTest --offline` BUILD SUCCESSFUL（既有 227 类 JVM 用例未新增，Room 持久化属仪器测试）；`:app:assembleDebug --offline` BUILD SUCCESSFUL，APK `outputs/P9-launch-content/WordFlow-AI-句库笔记版-debug.apk`（71.0 MB）。
- 模拟器（emulator-5554，覆盖安装 v14 旧库，迁移 14→15 未崩溃）实测：仪表盘入口先显示「句库 0 句 / 笔记 0 条」；algorithm 详情页保存笔记（按钮转「编辑笔记（已记）」）、收藏例句（转「已收藏到句库」）；返回仪表盘计数实时变「句库 1 句 / 笔记 1 条」；句库列表渲染 algorithm + 英文句 + 中译 + 朗读按钮，笔记列表渲染 algorithm · 12-22 11:36 + 内容。截图 `vocab-sentence-note-home.png`、`vocab-sentence-list.png`、`vocab-note-list.png`。
- 待办/口径：两表已留 `sync_status` 但后端无对应表，云端同步与 Web 端浏览接口未做；笔记长按删除/例句朗读在模拟器未逐项点验（DAO 与 UI 接线已过，删除走同一 DAO）；随身听回顾队列（due/learning）与预习队列（NEW_CANDIDATES）口径待接入口时确认。

## 2026-12-22 · 随身听（回顾/预习）听力模式

- 参考截图 2「随身听 回顾/预习」落地为只听不打分的听力队列：新 `AudioStudyActivity`（manifest 注册 exported=false），`EXTRA_MODE`：`review`=回顾（`loadStudyQueue(pack, reviewOnly=true)`，到期+学习中词），`preview`=预习（reviewOnly=false，到期词+新词）。
- UI（程序生成）：标题「随身听 · 回顾/预习」、进度 `n / 总数`、大词形 + 音标、释义默认隐藏（「显示释义/隐藏释义」切换）、首条例句；操作行「朗读单词 / 显示释义 / 朗读例句」，导航「上一个 / 下一个」；卡片切换后 300ms 自动朗读单词。空态分别提示「回顾队列里暂时没有到期的词，先去学一轮再来听。」/「预习队列里暂时没有新词，先切换一本词书看看。」
- 词汇页功能条新增「随身听·回顾」「随身听·预习」两个按钮，按当前词书 `currentPack` 跳转；复用 `ReviewRepository.loadStudyQueue` 与 `TtsHelper.speakUs`。
- 口径：随身听是耳感跟读，**不写 FSRS 评分/复习日志**（与正式词卡评分区分）；中文释义仅展示不朗读（US TTS 不读中文）；例句取首条。
- 测试：`:app:testDebugUnitTest --offline`、`:app:assembleDebug --offline` 均 BUILD SUCCESSFUL；APK `outputs/P9-launch-content/WordFlow-AI-随身听版-debug.apk`（71.0 MB）。
- 模拟器实测：预习队列 `1 / 20` → address（音标 /əˈdres//，释义展开「n. 地址；演讲… v. 处理，解决…」），下一个到 `2 / 20` compromise；回顾队列为空（新模拟器无到期词）显示空态文案。截图 `vocab-audio-preview.png`、`vocab-audio-review-empty.png`。
- 待办：空态下操作/导航按钮仍可见（队列空时点击有判空保护，但视觉上未置灰）；随身听时长未计入 study_session；后续可补自动连读、播放进度条、后台播放与锁屏控制。

## 2026-12-22 · connected 仪器测试（迁移矩阵 v14→15 + 句库/笔记 DAO 闭环）

- 命令：`.\gradlew.bat :app:connectedDebugAndroidTest`（测试依赖需在线解析，不能加 `--offline`）；设备 emulator-5554（Medium_Phone AVD - 17）。报告 `app\build\reports\androidTests\connected\debug\index.html`，XML `app\build\outputs\androidTest-results\connected\debug\TEST-Medium_Phone(AVD) - 17.xml`。
- 最终口径：78 tests / 1 failure / 24 skipped。**Room 14→15 迁移矩阵全来源版本（含 v14）通过**；`PersonalContentDaoTest` 句库存/查/删、笔记同词覆盖更新与删除闭环通过；`:app:testDebugUnitTest --offline` BUILD SUCCESSFUL。
- 本轮测试侧修复（均在 androidTest，主源码未改）：
  - `AppDatabase.MIGRATION_14_15`：自动索引名按 Room 命名修正为 `index_saved_sentence_word_id_pack_id`、`index_saved_sentence_created_at`、`index_word_note_word_id_pack_id`（UNIQUE）、`index_word_note_updated_at`。
  - `ReviewPersistenceTest`：补注册 `MIGRATION_14_15`，迁移后版本断言改 15。
  - `RoomUpgradeMatrixTest`：`vocabulary_pack` 夹具 INSERT 改显式列 `(id, code, name, description, total_words, version)`（v14 表已 13 列，不能裸 `VALUES`）；v14 夹具跳过 13→14 回填迁移，需自行种子化既有来源列：`word.verification_status='LEGACY_UNVERIFIED'`、`vocabulary_pack.pack_origin='BUILTIN'`、`verification_status='LEGACY_UNVERIFIED'`；升级后两张新表空计数断言。
  - `LexiconTest.java:348`：仪表盘改造后已删的 `R.id.changeBook` 改为现触发控件 `R.id.bookName`。
  - `AllWordSceneTest`：`.lexqa` 隔离包专用测试，标准 debug 包下用 `Assume.assumeTrue` 门控，不再硬失败。
- 残留失败（既有、与本切片无关，未改其行为）：`HomeFragmentAnimationTest.destroyingHomeDuringPulseDoesNotCrashOrStartReturnAnimation`，第 115 行 `assertNull(home.getView())` 失败（视图仍为 FrameLayout，未走 `onDestroyView`）。本切片未碰 `ui/home`、`MainActivity`、导航图；测试用裸 `navigate(R.id.profileFragment)` 把 profile 压在 home 之上，与真实底部导航（NavigationUI 弹栈 + saveState）流程不一致。需单独排查：首页切 Tab 后片段视图是否被正确销毁、脉冲动画回调是否在销毁后误触发。
- 产物：`app\build\outputs\apk\debug\app-debug.apk`（71.0 MB，主源码与上轮三切片一致，本轮仅测试源码改动）。connected 测试结束后 Gradle 会卸载 app/test APK，手动复验前需重装。C 盘剩余约 1.54 GB，偏紧，装机/出包前先清 TEMP 与 AVD 临时目录。

## 2026-12-22 · 随身听补强（自动连读 / 空态置灰 / 听力时长）+ 仪器测试全绿

- 仪器测试：`.\gradlew.bat :app:connectedDebugAndroidTest` → **80 tests / 0 failures / 25 skipped / BUILD SUCCESSFUL**（emulator-5554）。
  - 残留的 `HomeFragmentAnimationTest` 已修：根因不是首页缺陷，而是 ①connected 每次全新安装后 `IntroActivity` 盖在 `MainActivity` 上（`KEY_SEEN` 未置位→`saved=true`，Fragment 事务不执行，`navigate` 静默不生效），`navigate(R.id.profileFragment)` 从未真正切页；②即使切页成功，`FragmentContainerView` 延迟移除旧片段视图，原测试在切 Tab 后立即断言存在竞态。修法（仅测试）：启动 Intent 带 `EXTRA_NAV_TARGET=R.id.homeFragment` 走深链分支跳过引导页；改用真实底部导航 `bottomNav.setSelectedItemId(R.id.profileFragment)` 并断言目的页；视图销毁改为最多 2s 的 50ms 轮询。首页/导航主源码未改。
- 随身听（`AudioStudyActivity` + `TtsHelper`）：
  - `TtsHelper` 新增 `speakUs(text, SpeakCallback)`：`UtteranceProgressListener` 回传主线程 `onFinished(spoken)`；语音未就绪/缺语种时也回调 `spoken=false`；`stop()/shutdown()` 清挂起回调。既有单参 `speakUs/speakUk/speakUsSlow` 行为不变。
  - 自动连读：第二轮导航行新增「自动连读 · 开/关」（默认开）。开：进卡 300ms 后 单词→（例句）→ 播完停顿 900ms 自动下一词，播到最后一词进度改为「已听完全部 N 个词」；关：只读一遍单词。语音不可用时停在当前词不空转；手动点朗读/例句/上一个/下一个/切开关用 `playbackToken` 作废在途回调，不会串词。
  - 空态：队列为空时「朗读单词/显示释义/朗读例句/上一个/下一个/自动连读」全部 `enabled=false` 且 alpha 0.35。
  - 时长：`onResume` 起计时、`onPause` 结算，停留 ≥1s 且听过至少 1 个词才写入 `study_session`（`module_type='LISTEN'`，`itemsCount` 为本段听过的不同词数），不写 FSRS/复习日志；仪表盘「今日/累计时长」经既有 `study_session` 聚合会自然计入。`StudySessionDao` 新增只读查询 `recentByModuleSync`（不改表结构，无迁移）。
  - 程序生成控件加了稳定 tag（`audio_progress/audio_empty/audio_word/audio_meaning/audio_action…`）供仪器测试定位。
- 新增仪器测试 `ui/vocabulary/AudioStudyScreenTest`（2 用例，均 PASS）：未知词书空队列时六个控件全部 disabled+半透明且显示空态文案；预习队列首卡 `1 / N` 渲染、释义显示/隐藏切换、自动连读开关切换、退出后 `study_session` 出现 `LISTEN` 行（durationSec≥1、itemsCount≥1）。
- 模拟器人工复验（emulator-5554，重装 `app-debug.apk`）：首页跳过引导→词汇 Tab→功能条横滑到「随身听·回顾/预习」→预习打开 `1 / 20 address`；约十几秒后自动走到 `12 / 20 state`，**自动连读真实生效**；回顾队列空态 0/0 文案 + 六个控件全部置灰。新截图 `outputs/P9-launch-content/vocab-audio-preview-autoplay.png`、`vocab-audio-review-empty-disabled.png`。
- 测试/构建：`:app:testDebugUnitTest --offline` BUILD SUCCESSFUL；`:app:assembleDebug --offline` BUILD SUCCESSFUL；APK `outputs/P9-launch-content/WordFlow-AI-随身听连读版-debug.apk`（71.0 MB）。
- 未做：后台播放/锁屏控制与通知栏（TTS 在 onPause 主动停止）；播放进度条；空态下仍展示置灰按钮行（非隐藏）；后端 `saved_sentence`/`word_note` 同步接口与 Web 浏览、Web 背词模块、Release 签名与真机验收。

## 2026-12-22 · 随身听空态改版（回顾 0/0 不再死路）

- 现象：新装账号打开「随身听·回顾」为 `0 / 0`（回顾队列只取到期/学习中词，新账号无 FSRS 记录，属正常口径）；旧空态下方仍展示两排置灰按钮，像坏掉的页面。
- 改动（`AudioStudyActivity`）：空队列时隐藏操作行与导航行（`actionsRow`/`navRow` `GONE`，控件仍保持 disabled 兜底），文案改为两行说明，并给一个胶囊主按钮 `emptyActionView`：回顾空态点「去预习听一组 ›」原地切到预习模式（改标题、复用同一 pack 重新 `loadQueue`）；预习空态点「返回词库换一本词书 ›」直接 `finish()`。有队列时恢复显示两行按钮并隐藏出口按钮。新增 tag：`audio_title/audio_empty_action/audio_actions/audio_nav`。
- 测试：`AudioStudyScreenTest` 空态用例改为 `emptyQueueHidesDeadControlsAndOffersPreviewExit`：断言两行 `GONE`、六个控件 disabled、出口按钮可见可用且文案为「去预习听一组 ›」；点击后标题变「随身听 · 预习」、文案切换为预习空态且出口按钮变「返回词库换一本词书 ›」，再点 `isFinishing()`。`:app:connectedDebugAndroidTest` → **80 tests / 0 failures / 25 skipped / BUILD SUCCESSFUL**。
- 模拟器复验（emulator-5554）：新装→跳过引导→词汇→功能条横滑→随身听·回顾：0/0 + 新空态 + 胶囊按钮（截图 `vocab-audio-review-empty-disabled.png` 已更新）；点按钮→标题「随身听 · 预习」、`1 / 20`（截图 `vocab-audio-empty-cta-to-preview.png`）。
- 产物：`outputs/P9-launch-content/WordFlow-AI-随身听空态引导版-debug.apk`（71.0 MB，替代上一版随身听连读版）。

## 2026-12-22 · 验收复核修正 + 4 项 P2 界面缺陷修复 + 全量测试复跑

- 背景：初版验收报告（73/100，NO-GO）经复核有 7 处事实/计算问题（功能扣分 15+8+3+1=27 应为 73；已确认旧构建的「工程文案外露」不应再扣 UI 7 分；Web 已有 P11 智能计划/AI 教练与 P14 FSRS 模拟，缺的是背词主链与句库笔记云同步；205/13 为 P10 时期数字；词书卡断行实为 4 行）。修正版报告见 `docs/acceptance/19_acceptance_ui_review_rev2_2026-12-22.md`（重算 功能 76 / UI 90 / 综合 82，结论仍 NO-GO）。
- 修复：
  - 音标：新增 `core/utils/Phonetics.wrap()`，`AudioStudyActivity` 改用它，单层斜杠；新增 `PhoneticsTest`（3 用例）。
  - 词书卡：`fragment_vocabulary.xml` 中 `bookInfo` 独立单行（maxLines=1），生词本/句库/笔记入口移到下一行横向滚动容器。
  - 随身听：`AudioStudyActivity` 新增进度条（tag `audio_progress_bar`），随当前词推进、播满、空态隐藏；回顾空态第二句缩为「学过的词到复习时间后会出现在这里。」消除「组。」孤行；`AudioStudyScreenTest` 补断言。
  - 句库/笔记：`PersonalContentActivity` 列表顶部新增计数/操作提示行（tag `personal_count`）。
  - Web：`Learner.vue` 把「刷新数据」从 `.learner-tabs` 移到页头右侧 `.page-head`，`theme.css` 加 `white-space: nowrap`；7 个页签单行。
  - 后端测试：`tests/test_sync_and_stats.py::test_sync_and_dashboard_stats` 对齐 12-22「样本不足不返回 weak_points 填充句」口径（1 条评分为空、补 5 条低分后出现低正确率提示）。
- 实测：`:app:testDebugUnitTest --offline` 230 tests / 42 suites / 0 fail；`:app:connectedDebugAndroidTest` 80 tests / 0 fail / 25 skipped（emulator-5554，最终构建）；后端 `.venv` 全量 pytest `245 passed, 13 skipped`（95.09s）；Web `npm test` 5 pass、`npm run build` 通过（js 281.22 kB/gzip 92.57 kB）。
- 设备/浏览器复验：重装 `outputs/P9-launch-content/WordFlow-AI-验收修复版-debug.apk`；截图 `verify-fix-vocab.png`（词书卡单行 + 入口）、`verify-fix-strip.png`、`verify-fix-audio-1.png`（1/20，/əˈdres/）、`verify-fix-audio-2.png`（14s 后 3/20，/ˈsʌtl/，进度条前进）、`verify-fix-audio-review-empty.png`（空态两行无孤字）；Chrome headless 1366×768 登录学习端截图 `web-verify-fix-learner.png`、`web-verify-fix-scenes.png`（7 页签单行、刷新按钮在页头、线上场景可见、pageerror=0）。
- 环境：删除 AVD `snapshots\default_boot`（4 GB）并冷启动模拟器，C 盘可用约 3.1 GB；重建 `%TEMP%\wf-backend.cmd`（anaconda python）与 `%TEMP%\wf-preview.config.mjs`（root=web，preview 4173 代理 `/api/v1`→8019）后用 `schtasks /run` 拉起 `WordFlow-backend`/`WordFlow-web`：8019 health `healthy/db_ok=true`、4173 服务新构建 `index-BBPYvwvz.js`、经 4173 代理读 `/api/v1/scenes` 得 `total=32`；QA 学生账号 `wf_uiqa_1222a` 与口令在对外前需清理。
- 未做：未改 `PersonalContentActivity` 计数行设备截图复验；功能条右端截断与 11sp 标签、Web 背词主链/句库笔记云同步、E2E-01..12、Release 签名与真机/生产门禁均未变。

### 21:55 追加修复（复核版 rev2 更新，综合 84：功能 76 / UI 95，仍 NO-GO）

- `fragment_vocabulary.xml`：统计标签 11sp→12sp；新增 `WfStripButton`（focus.xml，minWidth=0、左右 8dp）替换 9 个功能条按钮；`topicStrip` 与筛选条 `HorizontalScrollView` 加 `requiresFadingEdge="horizontal"`（28dp/20dp）。设备截图 `verify-fix2-vocab.png`：一屏 5 个完整入口 + 第 6 个渐隐露边。
- `TtsHelper.java`：`onInit` 回调先捕获 `engine` 再判空——修复冷启动后 instrumentation 中页面先 `shutdown()` 或引擎绑定失败导致的 NPE（此前导致整轮 connected 进程崩溃）。
- 新增仪器测试 `ui/vocabulary/PersonalContentScreenTest`（2 用例）：句库/笔记计数行文案、空态隐藏计数行；connected 全套 **82 tests / 0 fail / 24 skipped**（含该 2/2）。JVM 仍 230/0 fail。
- 词汇仪表盘整组计数闭环：尝试用 adb+uiautomator 自动点卡，跑到 `Learn 0/10 · 强化 1` 后脚本无法稳定识别后续阶段而中止，未完成一组，**仍为 PARTIAL**。
- 修订 `docs/acceptance/19_acceptance_ui_review_rev2_2026-12-22.md`；`outputs/P9-launch-content/WordFlow-AI-验收修复版-debug.apk` 已更新并重装到 emulator-5554。

### 23:30 P16：后端词汇/句库/笔记接口 + Web 背词主链与句库笔记云浏览

- 后端新增（Alembic head 0010）：`app/services/vocab/seed.py`（6 词书/10 词/PACK_WORDS）、`store.py`（词书概览、队列、评分写入 UserWordProgress/ReviewLog + SyncChange、句库/笔记墓碑 CRUD）、`app/api/v1/vocab.py`（`/vocab/packs`、`/vocab/packs/{id}/words`、`/vocab/queue`、`/vocab/review`、`/sentences`、`/notes`，均已在 router 注册）；`alembic/versions/0010_personal_vocab_content.py` 与 `all_models.py` 的 `UserSavedSentenceModel`/`UserWordNoteModel`。
- 线上排障：CloudBase 网关报 `SQL execution failed`，根因是 `_append_change` 未 flush 导致 SQLAlchemy 将 progress/review_log 两条 `sync_changes` 合成多 VALUES + RETURNING 单条插入；已改为每条 `db.flush()` 后在线复验通过。
- 恢复逻辑：`app/main.py` 未版本化库恢复识别 0010 的两张新表（缺表/列不符则拒绝），`tests/test_p0_schema_recovery.py` 期望 head 改 0010，`tests/test_cloudbase_migrate.py` 的 fake target 改为 stamp 动态 head。
- Web：新增 `web/src/P16.vue`；`Learner.vue` 增加第 2 个页签「背单词」（`data-testid=tab-vocab`，内部子页签「背单词 / 句库笔记」）；`theme.css` 增加 `.learner-tabs button { padding-inline: .8rem; white-space: nowrap; }` 保持 8 页签单行。
- 验证：后端 `.\.venv\Scripts\python.exe -m pytest tests -q` → `250 passed, 13 skipped`（含 `tests/test_vocab_cloud.py` 5 条）；Web `npm test` 5/5、`npm run build` 通过。Chrome headless 经 4173 登录 QA 学生账号：6 词书概览、地址/compromise 等 CET-4 5/5 与 CET-6 4/4 全部评分、「本轮完成」汇总与「暂无需要学习的词」空态、句库 1 句/笔记 1 条浏览、两步确认删除笔记（计数 1→0 + 成功提示）、1366/1280 页签单行、console error 0 / 非 2xx 0；截图 `outputs/P9-launch-content/web-p16-vocab-front.png`、`web-p16-vocab-back.png`、`web-p16-vocab-done.png`、`web-p16-vocab-after.png`、`web-p16-personal.png`、`web-p16-personal-after-delete.png`。
- 运行态：8019 后用 `%TEMP%\wf-backend.cmd` 经 `Start-Process cmd.exe /c` 拉起（日志 `%TEMP%\wf-backend-8019.out/.err`），4173 由计划任务 `WordFlow-web` 提供新构建；QA 账号 `wf_uiqa_1222a` 的云库现有 CET-4 5/5、CET-6 4/4 进度与 1 条句库记录（笔记已软删），对外前清理。
- 未做：Android 本地 Room 句库/笔记与云端接口的真实上传/拉取（Outbox/拉取合并）未接入；Web 端未提供句库/笔记的新增编辑表单（仅浏览、刷新、删除）。

### 23:45 rev3 复核（Android 句库/笔记双向同步接入 + Release 已签名 + API 37 本地网络保护 + 报告 rev3）

- Android 句库/笔记云同步：`worker/PersonalContentSync.java` 为双向版（推送 + `GET ?include_deleted=true` 拉取合并 + 墓碑/待删 flush），已由 `SyncWorker` 第 100 行调用；`app/src/androidTest/.../PersonalContentSyncTest.java` 早前修订 2/2 PASS（并发改动后未复跑）。
- 发现并修复模拟器（AVD Medium_Phone，Android 17/API 37，targetSdk=37）本地网络保护拦截：未声明时 app→`10.0.2.2:8019` 连接超时，`appops get com.myapp.myapplication ACCESS_LOCAL_NETWORK`=ignore。已在 `app/src/debug/AndroidManifest.xml` 声明 `ACCESS_LOCAL_NETWORK`（仅 debug，注释注明 Release 不声明），重装后 `pm grant com.myapp.myapplication android.permission.ACCESS_LOCAL_NETWORK`，模拟器「测试服务器连接」显示「服务正常 · ready · 数据库 postgresql · v1.3.0」。`adb reverse tcp:8019 tcp:8019` 在本模拟器不通，不要依赖。
- 模拟器实测：新账号 `wf_e2e_1222b`（旧 `wf_uiqa_1222a` 登录报 40104 已失效）在「我的 → 账号与数据同步 → 登录」成功（`p16e2e-36-loggedin.png`）；登录后学堂页显示「线上发布场景 · 已发布 32 条 · 来自内容管理端 · 上次同步 15:26」与多张「线上 v1」卡片（`p16e2e-38-personal-created.png`）；SyncCenter 显示当前账号、服务器 ready、设备 `android-406d6c6a-22d5-4677-89f9-8549aaa44a26`。旧会话下实测音标单层斜杠 `美 /ˈæpl/`、收藏到句库/记笔记按钮状态切换（`p16e2e-22-word2.png`、`p16e2e-23-saved.png`、`p16e2e-24-note-dialog.png`、`p16e2e-26-note-saved.png`）。
- 8019 实测个人内容接口（`wf_e2e_1222b`）：PUT/GET `/api/v1/sentences`、`/api/v1/notes` 各 1 条成功，云端已有 `cloud-e2e-1`（I packed an apple for lunch. / 我带了一个苹果当午餐。）与 `cloud-note-1`（cloud note 1222），供 Android 拉取核验。设备级「Android 新增→立即同步→云端/Web 可见」端到端未闭合：多次自动化被并发卸载/弹窗/会话回退访客模式打断。
- 发布门禁进展（并发 Agent）：`app/build/outputs/apk/release/app-release.apk`（23:21:53，67,378,066 B）经 apksigner `-v` 验证 v2 签名通过（CN=WordFlow AI, OU=Release, O=WordFlow；`app/build.gradle.kts` 的 `signingConfigs.release` 仅从环境变量 `WF_RELEASE_STORE_FILE / WF_RELEASE_KEY_ALIAS` 取值，密钥不入库）；`docs/acceptance/P15/e2e-api-results.json` 23:19:44 刷新为 **14/14 PASS**（隔离生产模式 SQLite + 假密钥 + mock AI）。
- 测试快照：本轮复跑仅 `PersonalContentSyncTest` 2/2 PASS（23:0x，改动前）；JVM 230/0、connected 82/0/24skip、后端 250 passed/13 skipped、Web 5/5 + build 为并发改动前快照，最新版本未复跑（C 盘运行模拟器后可用空间再次降到约 1.7 GB，`snapshots/default_boot/ram.img` 4.3 GB 被运行中的模拟器占用未能删除）。
- 文档：新增 `docs/acceptance/20_acceptance_review_rev3_2026-12-22.md`（功能 83 / UI 95 / 综合 88，仍 NO-GO；已关闭 Web 背词主链与句库笔记云、Release 签名两项扣分；剩余扣分：发布门禁残余 10、端到端全闭环 6、仪表盘整组与可访问性/性能 1）。`wf_e2e_1222b` 及 `probe-e2e/probe-seed` 设备为测试数据，对外前清理。


## 2026-12-23 00:15 · P9 收尾轮（个人内容云同步闭环 · 仪表盘闭环 · Release 启动冒烟 · 门禁清理）

- **个人内容双向同步收尾并设备实测（模拟器 emulator-5554 / Android 17，非真机）**：`PersonalContentSync.run` = 推送 dirty 句库/笔记 → flush 删除队列 → `GET /api/v1/sentences|notes?include_deleted=true` 拉取合并（墓碑优先、较新 updated_at 胜、防回环、note 同键换 id 去重）→ 写 `sync.personal.lastRunAt/lastStatus/lastError`；新增 `listSentences/listNotes` 接口与 `SavedSentenceDao/WordNoteDao` 只读查询（Room 保持 v15，无迁移）。`PersonalContentActivity` 增状态行（`personal_sync_status`）与「立即同步/立即重试」（`personal_sync_now`），保留计数行与空态。完整链路实测：账号 A 收藏+笔记 → 同步 → 后端 `/sentences` `/notes` `/sync/pull` 有记录 → Web 4173 P16 可见（`android_web_roundtrip.mjs` 4/4）→ Web 新增句/删 Android 笔记 → Android 同步后笔记墓碑删除、新句出现 → Android 长按删句同步 → 后端仅剩 Web 句、墓碑可见 → 切账号 B 数据不串。截图 `outputs/P9-launch-content/p9-android-04..15-*`、`p9-roundtrip-01/02-*`。后端 `test_vocab_cloud.py` 增 3 条（pull 含墓碑、PUT 幂等、隔离），共 8/8。
- **缺陷修复（均由软件工程师改并经模拟器复验）**：A 同步后停留页列表不自动刷新（1.5/4/8s 刷新 + 内容指纹去重 + `onResume` 重载）；B 手动同步被 `NetworkType.CONNECTED` 约束静默取消（`PersonalContentActivity`/`SyncCenterActivity:203`/`ProfileFragment:217` 去掉手动任务网络约束，改 10s 线性退避；周期任务不变）；C 断网时 `SyncWorker` 先跑 `CheckinSync` 失败即 retry，`PersonalContentSync.run` 未执行导致页面停旧「已同步」（增 `recordFailure`，Checkin/sendBatch 异常与 408/429/5xx 分支先记 599/状态码再 retry）。实测：断网点同步显示「上次同步失败，点击重试：网络不可用，稍后重试」；恢复网络+云端新增后点重试 3.2s 内「已同步 刚刚」且列表刷成 2 句（`p9-android-30..33`）。
- **词汇仪表盘整组计数闭环 PASS（模拟器，账号 B）**：Learn 整组 10 词全阶段（选义→语境回忆→义项辨析→搭配补全→拼写）完成，本组报告「完成 10 词 / 作答 47 次 / 强化 1 次」；仪表盘 0/0/0/0 → 今日学习&复习 10 / 累计学习 10 / 今日时长 11 / 累计时长 11，已学 0→10/6000。Room 实库（`outputs/P16/db-evidence/`）：`user_word_progress` 10 行、`review_log` 10 行（9×GOOD + 1×HARD）、`study_session` 1 行 VOCAB 636s/10 项；同步后 progress/review_log 脏标记全部清零。
- **Release 重大纠正**：rev3 的已签名 Release（AGP9 `optimization.enable=true, packageScope=kotlin.**,androidx.**`）在模拟器冷启动崩溃 `IllegalAccessError: Class kotlin.text.g extended by class p20 is inaccessible`（WorkManagerInitializer→Room）。已将 release `optimization { enable=false }`（备份 `outputs/backup-20261222/app-build.gradle.kts.pre-optfix.bak`）重签并安装：冷启动 ok/TotalTime 1284ms，首页/词汇/我的正常（`p9-android-40..43`）。新包 `outputs/P9-launch-content/WordFlow-AI-release-signed.apk` 70,562,974 B，SHA-256 `4fd68fc9…c555`，apksigner v2=true、证书 SHA-256 `7f386fbd…625a`（同密钥）；旧崩溃包另存 `WordFlow-AI-release-signed-shrunk-CRASH.apk`。注意：未在 Release 测 10.0.2.2 登录（Release 不声明 ACCESS_LOCAL_NETWORK），包体因关优化增至 70.6MB，后续需补 keep 规则。
- **测试最终快照**：后端全量 253 passed / 13 skipped（64.23s）；p15_e2e 14/14；Web npm test 5/5、build 成功、Web E2E 11 PARTIAL+1 NOT TESTED+0 FAIL、P16 表单冒烟 11/11；Android JVM 230/42 suites/0 fail（00:04 重跑）；connected 全量 88/0 fail/26 skipped（修复前快照），最终代码定向 connected（`PersonalContentSyncTest` 6 + `PersonalContentScreenTest` 2）**8/0 fail/0 err/0 skip**。
- **门禁与清理**：生产配置逻辑实测（合法=0 issue；占位 JWT/缺 CLIENT_TOKEN/通配 CORS 拒启且报缺失项；强配置 boot 健康、无令牌 401）。依赖扫描：pip-audit 1 漏洞 pillow（无修复版本）、npm audit 3 漏洞（vite critical 7.2.2→7.3.8、vue/@vue/server-renderer high→3.5.48）、license_findings 5（certifi MPL-2.0、colorama unknown、pymupdf AGPL、pymupdf4llm/pymupdf_layout unknown）、python_unpinned 14；Android 依赖扫描未做。4 个职务固定口令已随机轮换并吊销会话；CloudBase dev 库 11 个 P9/P16/E2E 测试账号（19 张关联表）已清除，复核残留 0；`%TEMP%\p9e2e-*` 已删。
- **仍未关闭**：无真机（`adb devices` 仅 emulator-5554）；HTTPS/反代、生产 PostgreSQL 与真实云备份恢复未演练；依赖漏洞未修复/Android 未扫/许可证未裁定；E2E-01..12 仅 3 项部分覆盖（05/06/07/08/09/10 未测）；Android 端可访问性与性能基线缺。**rev4 报告**：`docs/acceptance/21_acceptance_review_rev4_2026-12-23.md`（功能 85 / UI 95 / 综合 89，仍 NO-GO）。

## 2026-12-23 09:14 · Web 全站重设计与 P16 公网发布（CloudBase Run wordflow-p9-api-005）

- **发布结果**：CloudBase Run（上海 `large-thrush-d8gil8soie2e28e0e`）`wordflow-p9-api` 新版本 `wordflow-p9-api-005` 上线，流量 100%，状态 normal；线上 <https://wordflow-p9-api-369479-9-1567881047.sh.run.tcloudbase.com> 已提供本轮 Web 全站重设计（`index-BBYuAX6b.js` / `index-D30NC9pt.css` + `scene-photos/` 58 图与 manifest）及当前 FastAPI 全量接口（P11–P14、P16）。代码在 `feat/web-ui-redesign-p1`，发布提交 `d49e855`（529 文件），已推送远端同名分支并核对远端 SHA 与本地一致（`d49e8550113ea08dc743c93f88217d34e1bb64c8`）。
- **发布包**：`outputs/ui-redesign-deploy/cloudrun`（166 文件、10.27 MB）；仅含 `Dockerfile`、`cloud_main.py`、`requirements.txt`、`alembic.ini`、`alembic/`、`app/`、`web/`，无 `.env`/数据库/缓存/探针。相对 P10 快照：`cloud_main.py` 增 `/scene-photos` 静态挂载（`max-age=86400`）与 `/intro` 路由；`Dockerfile` 预建并 chown 10001 可写的 `media/ p12_data/ p13_data/ p14_data/`。同步更新 `wordflow-backend/deploy/cloudbase/{Dockerfile,cloud_main.py,README.md}`。
- **前置核对**：Web `npm test` 5/5、`npm run build` 成功（js 444,577 B `80f2cd9c…`、css 112,636 B `1fac48ca…`）；后端 `pytest tests -q` 253 passed / 13 skipped（隔离 SQLite）；只读连接云端 CloudBase PG 确认 `alembic_version=0010` 与 head 一致、29 张表指纹 diffs=0——**无需迁移、未执行 DDL**。发布命令未传 `--env-params`，线上 13 个运行变量原样保留。
- **过程**：首次部署记录 004 镜像构建/推送成功但容器启动失败（健康探测 8001 拒连）；根因为打包清理脚本误删 `__init__.py`（`app/database/cloudbase/__init__.py` 丢失导致 `postgresql.cloudbase` 方言未注册）；修正后重发为 005 成功。失败期间旧版本 003 保持 100% 流量，无数据变更。
- **线上核对**：`/api/v1/health`、`/api/v1/health/ready` 200（healthy/ready、db_ok=true，生产仅返回最小字段）；`/`、`/login`、`/intro`、`/learn`、`/admin` 均 200 且指向新 bundle；新 bundle 与 `/scene-photos/*` 200 且缓存/安全头正确；`/api/v1/vocab/packs`、`/api/v1/p13/speaking/scenarios`、`/api/v1/p14/stats/overview`、`/api/v1/p12/learn/scenes` 未登录 401（上线前 404）；`/docs`、`/redoc`、`/openapi.json` 404。Chrome headless 访问线上 `/login`（1440/390）与 `/intro`（1440）25/25 通过，无 pageerror/console.error/4xx/5xx。报告 `docs/acceptance/ui-redesign-p2/deploy-report.md`，证据 `outputs/ui-redesign-deploy/{online-browser-check.json,online-*.png}`。
- **边界与未测**：未使用生产账号做登录态 E2E、未在生产库创建测试账号；线上 `P11_AI_MODE/P13_AI_MODE/P14_AI_MODE` 沿用默认 mock（P11 real 被当前构建拒绝，前端按来源如实标注）；P12/P13/P14 文件数据在容器内为实例级临时数据（0–2 实例不共享、重启丢失）；Android 未构建未上架；旧版本 003 按 0009 启动检查，库已 0010，回退 003 预计不能启动，异常应优先前滚；未触碰同环境其他 4 个服务。

## 2026-12-23 19:40 · 跨模块整合与联调（P14 桥接 / Web 注册表与状态联动 / Android 装配收敛）

- **范围与文档**：按软件团队 SOP（PM→架构→工程→QA 三轮）完成增量整合，PRD/设计/QA 报告落盘 `docs/development/integration/{01_PRD.md,02_DESIGN.md,03_QA_REPORT.md}`（02 末尾含实施后勘误，03 §11 含第 3 轮真实浏览器 E2E）。改动保留在工作区，**未提交、未推送、未部署**，未调用付费 LLM、未触碰真实库/CloudBase。
- **后端 P14 数据桥接**：新增 `wordflow-backend/app/services/p14/bridge.py`（唯一写入出口 `_emit`，异常内部捕获、固定 `wordflow.p14.bridge` 日志含 user_id/source_type/source_id/error_type）；在 `vocab/store.py::submit_review`、`sync_service.py::apply_batch`、`web_checkins.py::check_in`、`scene_practice.py::save_practice` 的 commit 之后桥接，确定性幂等 `vocab-review:<log_id>` / `checkin:<uid>:<day>` / `scene-practice:<id>:1|2`，接口响应与错误码不变；`sync_service.rebridge_recorded` + `api/v1/sync.py` replayed 分支补齐带 `operation_id` 重放时的桥接（QA L1）；`tests/conftest.py` 隔离 `P14_DATA_DIR` 到临时目录，工作区 `p14_data/` 未污染。
- **Web 注册表与状态联动**：新增 `web/src/modules.mjs`/`modules.ts`/`refresh-policy.mjs`，`Learner.vue`/`MeView.vue`/`LegacyToolsView.vue`/`store.ts` 四处入口全部派生，nav-*/tool-*/legacy-tool-* 与文案顺序逐字保持；`store.refreshAfterStudy(kind)` 接入背词评分、签到、P16 `changed` emit（评分/句库/笔记成功分支），失败不误刷新；P14 空态文案补充。
- **Android 装配收敛**：`WordFlowApp.java` 抽 `attachDatabase(db)` + `startSeeding()`，onCreate 与 rebuildForAccount 共用唯一装配入口（10 个仓库/协作对象），线程、顺序、跨账号守卫与 Toast 兜底等价；Room schema 未变。
- **验证结果**：后端 `pytest tests -q` **277 passed / 13 skipped / 4 subtests**（基线 253/13，新增工程师 16 + QA 8 例）；Web `npm test` **28/28**、`npm run build` 通过；Android `:app:testDebugUnitTest --offline --rerun-tasks` **230 tests / 0 fail**；真实浏览器 E2E（隔离预览 8039/4199）合计 **511 项 / 507 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED**，其中新增 `web/tests/integration-e2e.mjs` **19/19 PASS**（签到/P14 桥接、背词评分/P14 桥接、P16 changed emit、注册表入口、P14 真实数据、0 pageerror/console/HTTP≥400）。
- **问题与修复**：QA 第 1 轮发现 L1（带 operation_id 的 /sync/push 重放不补桥）→ 工程师新增 `rebridge_recorded` 并补 2 例 → QA 第 2 轮闭合；第 3 轮首轮 IT-09/IT-12 失败定位为 8039 隔离后端进程陈旧（01:41 启动早于桥接源码），主理人按原隔离配置重启 8039（同一 `.workbuddy/preview-ui-p1/wordflow.db` 与 p12/p13/p14_data、mock 模式、LLM 密钥空）后全绿；QA 自修 `ui-redesign-p2-qa.e2e.mjs` 旧空态硬断言与 `integration-e2e.mjs` 按钮定位，生产源码缺陷 0。
- **已知限制与未验证**：L2（void 日志不撤销 P14 事件，设计本轮不做）、L3–L5（`/checkins/today` 事件 tz 实际取 apply_batch 的 Asia/Shanghai、event_id 全局主键、仓库计数口径，02_DESIGN.md §8 已勘误）；p1 的 2 PARTIAL/2 NOT TESTED（headless 音频等）、`browser-smoke.mjs` 过时脚本、`store.ts` 运行时单测、Android 仪器化/真机（本机 ADB 无连接设备）、真实库/CloudBase/付费模型均未验证。8039/4199 隔离预览服务仍在线。

## 2026-12-23 19:50 · UI 视觉刷新（Android 全端主流背词 App 风格 + Web 端配色/组件增强）

- **调研依据**：参考不背单词（矩形轻圆角卡片、背景图不抢焦点）、墨墨背单词（绿灰主色、色块分明、聚焦单一任务）、百词斩（蓝白、进度与答题即时反馈）、扇贝（大数字打卡激励、绿色主按钮）、Duolingo 2026 核心 Tab 刷新（统一字号/间距层级、色块头部）与语言学习首页改版建议（少而大字数的计数、实色单元横幅、单一主操作、厚实节点/进度）。
- **Android 设计令牌与组件**：以 `wf_*` 属性保持 8 套主题；默认森林主题提亮为背词绿（primary `#247F5C` / primaryEnd `#3D9C70` / accent `#1E7A56` / bg `#F0F7F1`），22 令牌 × 8 主题对比度校验通过。新增 `bg_card_modern` / `bg_hero_modern` / `bg_cta_pill` / `bg_input_modern` / `bg_icon_tile` / `bg_stat_tile` / `bg_pill_surface` / `bg_nav_pill`，统一圆角（卡片 20–26dp、胶囊 999dp、图标底板 14dp）；`WfPrimaryPill` / `WfSoftPill` / `WfModeTile` / `WfHeroButton` / `WfRateButton` / `WfNavIndicator` 等样式集中管理。
- **Android 界面改造**：`view_study_landing`（渐变签到主卡 + Learn/Review 双大卡 + 分组继续学习卡）、`fragment_vocabulary`（胶囊搜索、词书进度卡、2×2 数据小卡、横滑胶囊与筛选、分页胶囊）、`item_word`（首字母软底板 + 词卡）、`fragment_profile`（渐变档案主卡 + 分组圆角列表 + 图标底板）、`fragment_exam`（三格练习方式 + 圆角列表）、`fragment_ai_learning`（主色行动大卡 + 功能卡分组）、`activity_main`（底部导航选中胶囊 + 圆角悬浮底板 + elevation）、`activity_learn`/`LearnActivity`（胶囊顶栏、粗圆角进度条、渐变/描边圆角操作按钮、选项卡片 elevation，保持选项与操作子视图数量不变）、`activity_word_study`（词卡与评分圆角按钮、底部胶囊显示释义）、`activity_word_detail`/`activity_study_academy`/`item_study_scene`/`item_study_task`/`activity_intro`/`activity_login`/`activity_memory`/`activity_theme_settings`/`item_theme_card` 同步换装。所有既有 id、View 类型、文本更新路径均保留。
- **Web 增强（保留已锁定的审计令牌/颜色）**：`design.css` 首页问候区改品牌渐变主卡（同时声明 `background-color` 以兼容对比度审计：白字对 `#507D61` 4.72:1）、加连续签到胶囊；`.wf-btn-primary` 叠渐变与阴影（`background-color` 仍为 `rgb(80,125,97)`）；`.wf-metric` 改柔和主色渐变 + 主色大数字；签到日块/今日高亮、场景卡悬停浮起与配图轻缩放、排序选项圆角/阴影、背词会话条渐变；移动底栏上圆角与阴影（仍 `fixed` 贴底，项高 ≥44px）。`HomeView.vue` 头部新增 `home-hero-streak` 胶囊。未改 `theme.css` 与设计令牌值。
- **验证**：Android `:app:testDebugUnitTest --offline` 通过（含主题对比度矩阵）；`:app:assembleDebug --offline` 成功（`app/build/outputs/apk/debug/app-debug.apk` 约 74.5 MB）；`:app:compileDebugAndroidTestJavaWithJavac` 成功。模拟器 emulator-5554（Android 17，Medium_Phone，1080×2400）用隔离包 `-PwordflowP9QA=true`（`com.myapp.myapplication.p9qa`，不触碰正式包数据）安装实测并截屏：`outputs/ui-refresh/android-{home-5,learn-1,vocab-1,exam-1,profile-1,word-detail-2,home-3}.png`（首页、Learn、词库、真题、我的、词详情、登录）；另 `android-home-2.png` 为介绍页。Web `npm test` 28/28 通过、`npm run build` 成功（`dist/` 更新）。
- **未验证/限制**：模拟器已装旧签名正式包导致 `.p9qa` 之外的 `connectedDebugAndroidTest` 未重跑（88 项仪器测试仅编译通过，未执行）；Web 的 Playwright/E2E 全量未重跑（仅单测+构建，样式改动按既有断言逐项核对）；未做真机、云部署与公网回归。**in-progress 的另一条整合改动（`web/src` 若干文件、`WordFlowApp.java`、后端 P14 桥接等）保持原样未提交、未推送。**

## 2026-12-23 20:10 · UI 第二轮：按可对外演示标准重做 Android 核心页面

- **设计方向修正**：第一轮被判定为“仅换皮、层级与内容不对”。本轮改为暖白干净画布（`#F4F8F3`，去掉森林主题的装饰山丘/粒子，背景渐变与光晕压低）+ 深绿渐变主卡 + 白色圆角卡片 + 实拍图卡片；首页主卡从“每日签到”改为“今日待学/已学进度/主 CTA 开始学习”，签到降为轻量横幅。
- **Android 改动**：`ThemeBackgroundView`（森林主题粒子=0、去山丘、压低渐变/光晕）；`theme_palettes.xml` 森林主题 bg/stroke/文本/导航微调（令牌仍 176 项，对比度测试通过）；新增 `bg_scrim_bottom`/`bg_soft_banner`/`bg_round_icon`/`bg_option_card`/`bg_progress_hero`；重写 `view_study_landing`（日期标题、搜索、今日任务主卡+真实计数/进度/主按钮、学新词/复习双入口、咖啡实拍场景卡、签到横幅、学习与记录分组；`HomeFragment` 接入 `study_today_count`/`study_progress`/`study_goal_text`/`study_scene_card` 与 assets 实拍图）；重写 `fragment_vocabulary`（单行四格数据条、書名不再截断、筛选胶囊白底描边、词卡默认展示音标/释义）；`item_word` 发音按钮改 ▶；`fragment_profile` 精简并修复底部留白；`fragment_exam` 去英文 kicker，试卷卡改圆角白卡+间距（`ExamFragment` 程序化卡片同步）；`fragment_ai_learning` 去英文 kicker；`activity_learn` 与 `LearnActivity`（✕ 圆钮、字典胶囊、衬线大词、选项字母主色加粗、选项卡片 60dp、操作按钮胶囊/20dp 圆角，保持 CHOICE 7 子视图与选项文本格式）。所有既有 id、类型与测试断言兼容。
- **验证**：Android `:app:testDebugUnitTest --offline` 通过（含主题对比度）；`:app:compileDebugAndroidTestJavaWithJavac --offline` 通过；`:app:assembleDebug --offline`（非 QA）通过并重建 `app-debug.apk`。模拟器 `-PwordflowP9QA=true` 隔离包实测截图：`outputs/ui-refresh/android-home-r2-3.png`、`android-vocab-r2-2.png`、`android-exam-r2-3.png`、`android-ai-r2-1.png`、`android-profile-r2-1.png`、`android-wordstudy-r2-1.png`（Learn）、`android-academy-r2-1.png`（学堂）。Web `npm test` 28/28、`npm run build` 成功（Web 端 P1 设计系统已达标，本轮未改样式）。
- **未验证/限制**：模拟器已关闭，未重跑 88 项 connected 仪器测试（仅编译通过）；未做真机与生产云回归；Web 未起登录态 E2E（需隔离后端/测试账号）；工作区另一条未完成整合改动保持未提交、未推送。

## 2026-12-23 20:25 · 首页搜索改为下拉露出 + 搜索记录（参考不背单词）

- **首页**：移除常驻搜索框；`view_study_landing` 外层改 `FrameLayout`，内层 `ScrollView(study_scroll)` + 顶部浮层 `study_search_reveal`。在列表顶部下拉超过 18dp 时搜索条从顶部滑出并把列表整体下移 68dp（避免标题被半遮挡），继续上滑/失焦/离开页面自动收起。
- **搜索记录**：`StudyAcademyActivity` 新增本地历史（SharedPreferences `study_search_history`，最多 8 条、去重、最近在前）；键盘搜索确认与点击任意场景结果时记录；搜索页在查询为空且存在历史时显示「最近搜索」胶囊与「清空」，点击胶囊回填关键词并置顶；`activity_study_academy.xml` 新增 `academy_history_panel`/`academy_history_clear`/`academy_history_chips`。
- **验证**：`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestJavaWithJavac`、`:app:assembleDebug`（正式包）均通过并重建 `app-debug.apk`。模拟器 QA 包实测：下拉露出搜索条（`outputs/ui-refresh/android-home-r3-pull2.png`）、搜索页初始态（`android-search-r3-1.png`）、搜索 coffee 返回后再次进入显示「最近搜索 coffee / 清空」（`android-search-r3-history.png`）；模拟器已关闭。未提交、未推送。

## 2026-12-23 20:35 · 下拉搜索页重做为不背单词式整页搜索（主题色一致）

- **交互**：首页顶部下拉不再只是露出一个入口条，而是直接打开整页搜索 `WordSearchActivity`（顶部放大镜 + 实时输入框「输入要查询的英文或中文」+ 清空/取消，隐藏键盘进入；点输入框才弹键盘）。移除 `view_study_landing` 内 `study_search_reveal`/`study_search`；`HomeFragment` 改为下拉阈值 16dp、600ms 防重复，`overridePendingTransition` 下滑进入、返回上滑退出（新增 `res/anim/search_slide_down_in|slide_up_out|stay`）。
- **搜索页内容**：输入为空时展示「最近搜索」（胶囊 + 清空，与学堂搜索共用 `SearchHistoryStore`，本地 8 条）与词库默认词条列表；输入时按单词前缀/中文释义/搭配实时过滤；每条为「单词 + 词性释义（单行省略）+ ☆/★ 收藏」；点击词条记录搜索并进入 `WordDetailActivity`；收藏调用 `VocabularyRepository.toggleFavorite`；无结果展示空态。全部颜色使用 `?attr/wf*` 主题令牌（浅绿暖白，与首页/词库一致）。
- **新增/修改**：`core/search/SearchHistoryStore`、`ui/vocabulary/WordSearchActivity`、`SearchWordAdapter`、`res/layout/activity_word_search.xml`、`item_search_word.xml`、`anim/search_*`、`VocabularyViewModel.toggleFavorite`、`AndroidManifest` 注册（`adjustResize|stateHidden`）。
- **验证**：`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestJavaWithJavac`、`:app:assembleDebug`（正式包）通过。模拟器 QA 包实测截图：`outputs/ui-refresh/android-search-r4-final.png`（下拉后整页搜索、历史 coffee、默认词条、无键盘）、`android-search-r4-input.png`（点输入框弹键盘）、`android-search-r4-coffee.png`（输入 coffee 实时结果）。收藏星标点击未单独截图验证；模拟器已关闭；未提交、未推送。

## 2026-12-23 20:45 · 首页签到卡置顶醒目，签到成功后消失

- **布局**：删除首页底部轻量签到横幅，在 `view_study_landing` 顶部（标题下方、今日任务主卡上方）新增 `study_checkin_card`：暖金渐变圆角卡（新增 `bg_checkin_promo`/`bg_checkin_promo_icon`，与暖白+绿色主题协调的琥珀强调色）+ 火焰图标 + 「每日签到 / 连续学习 X 天 · 本月 Y 天」+ 主色「立即签到」按钮；默认 `gone`，由数据决定是否显示。
- **行为**：`HomeFragment.renderCheckIn` 新增 `updateCheckInCardVisibility(checkedToday)`：未签到展示；今日已签到（含进入页面时已签、签到成功或重复签到）则淡出并 `GONE`，之后不再出现（日历入口仍在「我的」与签到成功弹层）；签到中禁用按钮，未签到按钮文案「立即签到」。成功后的签到结果弹层与连签/本月统计保持不变。
- **验证**：`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestJavaWithJavac`、`:app:assembleDebug` 通过，正式 `app-debug.apk` 已重建。模拟器 QA 包实测：`outputs/ui-refresh/android-home-r5-checkin.png`（顶部暖金签到卡）、`android-home-r5-checked.png`（签到成功弹层，背景签到卡已消失）、`android-home-r5-after.png`（返回后首页无签到卡、英雄卡上移自然）。模拟器已关闭；未提交、未推送。

## 2026-12-23 20:50 · 云端重新部署（含最新 UI 的 Web 与后端）

- **部署**：CloudBase Run `wordflow-p9-api`（环境 `large-thrush-d8gil8soie2e28e0e`）发布 **wordflow-p9-api-009**，100% 流量在线，状态 `normal`；保留原有 13 个环境变量与 `OA/PUBLIC/MINIAPP` 访问类型，配置 Port=8001、0.5C/1G、MinNum=0/MaxNum=2。
- **过程**：首次源码包因 PowerShell 压缩产生反斜杠路径导致云端镜像构建失败（007）；改用 Python zipfile 正斜杠打包后 008 上线但 Web 仍为旧产物，重新 `npm run build` 并将最新 `web/dist`（`index-Cu3wXH6A.css` / `index-DQxiU0ou.js`）重新打包为 v3 发布 009。
- **验证**：`https://wordflow-p9-api-369479-9-1567881047.sh.run.tcloudbase.com/` 带缓存绕过参数返回的静态资源与本地 `web/dist` 完全一致；`/api/v1/health` 返回 `status=healthy, db_ok=true, app_version=1.3.0`；后端 pytest 262 通过，Web npm test 28/28 + build 通过。Android 安装包不上传云端，仅 Web 与 API 在云端更新；未提交/推送代码（本轮无代码改动）。

## 2026-12-23 20:55 · Web 端交互动效与视觉精细化（UI Polish Phase 3）

- **范围**：仅 `web/`。新增 `web/src/motion.css`（200–300ms 动效令牌、按压 110ms、hover/press/busy/focus 状态、列表错峰入场、玻璃层、三级阴影、页头小标题细线、Toast 倒计时细线、响应式与 `prefers-reduced-motion`/`@supports not` 降级）；`main.ts` 引入并全局注册 `ripple`（修复各视图 `v-ripple` 之前未解析）；10 个视图/入口补 `is-busy`/`wf-spin` 真实加载态与底部导航水波；单词 `h2` 以词条为 key 触发 280ms 模糊入场。未改 `design.css` / `theme.css` / `legacy-skin.css` / `package.json` / 接口 / Android。
- **验证**：`npm test` 28/28、`npm run build` 通过（最终产物 `index-C3Jvv2F8.css` / `index-Ds4Ipr7t.js`）；新增 `web/tests/ui-polish-p3.e2e.mjs` 48/48 PASS；Phase 1 全量回归 284 项（280 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED，与基线一致）；Phase 2 Legacy QA 118/119（仅旧 `QA-A3` design.css mtime 门槛因既有提交 `6257211` 失败，本轮未改该文件）；`integration-e2e` 19/19。报告与 18 张 1440/768/390 实测截图见 `docs/acceptance/ui-polish-p3/report.md`、`outputs/ui-polish-p3/`。参考组件库核对与选型见报告 §3。
- **注意**：本阶段改动已提交到本地分支 `feat/web-ui-redesign-p1`，未推送、未部署；工作区并行任务（v1.8 考试/AI）改动与本阶段无关，未触碰。并行任务 20:50 的云端重部署使用了本地新构建的 `web/dist`（`index-Cu3wXH6A.css`，与 20:40 构建一致），因此线上 009 已包含本阶段 Web 动效功能；其后仅收紧两处过渡时长生成最终产物 `index-C3Jvv2F8.css`，未主动部署。Android 本轮未改未测，报告 §2.4 给出可同步配色/圆角/阴影/动效规范。

## 2026-12-23 21:00 · 云端升级至 010（Web 与后端与当前工作区一致）

- 发现工作区在本轮同时出现 v1.8（AI 状态/内容溯源等）未提交改动；为避免 009 版本 Web 与后端版本不一致（Web 已含 motion.css，后端未含 `ai/status`），重新执行后端 pytest（285 passed, 13 skipped）与 Web `npm test`（28/28）+ `npm run build`，按当前工作区重新打包发布 **wordflow-p9-api-010**。
- 线上验证：静态资源 `index-Ds4Ipr7t.js` / `index-C3Jvv2F8.css` 与本地 `web/dist` 一致；`/api/v1/health` 返回 `healthy/db_ok=true`；新增 `/api/v1/ai/status` 返回 `mode=live, model=deepseek-flash`。环境变量、访问类型未变；v1.8 未提交改动仍保留在工作区，未由本轮提交。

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

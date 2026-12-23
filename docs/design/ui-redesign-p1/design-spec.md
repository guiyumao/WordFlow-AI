# WordFlow Web 学习端 UI/UX 重设计 · 第一阶段设计规范

> 范围：`web/` 学习端（学生角色，`/learn`）。Admin 保持原样（`theme.css` 仅新增少量兼容变量，不改变管理端结构与配色）。
> 约束：不改后端契约 / FSRS / 账号隔离 / 令牌；不新增会员、支付、广告；不把 Web 嵌入 Android；不安装或拷贝任何参考组件库源码与素材；不引用外部字体、图标或图片 CDN。

## 1. 设计令牌（`web/src/design.css` `:root`）

| 令牌 | 值 | 用途 |
| --- | --- | --- |
| `--wf-bg` | `#F7F8F2` | 页面底色（暖白） |
| `--wf-card` / `--wf-card-soft` | `#FFFFFF` / `#FBFCF8` | 卡片 / 次级卡片 |
| `--wf-primary` | `#507D61` | 主色（按钮、强调、选中态） |
| `--wf-primary-strong` | `#3F6650` | 主色深（hover、强调文字） |
| `--wf-primary-soft` | `#E8F2E8` | 浅绿（选中底、chip） |
| `--wf-primary-tint` | `#F1F7F1` | 极浅绿（hover） |
| `--wf-accent` / `--wf-accent-soft` | `#E7A66B` / `#FBEEE0` | 暖橙强调（到期复习、重点标签） |
| `--wf-ink` / `--wf-ink-soft` / `--wf-muted` | `#20372A` / `#3E5346` / `#596D61` | 主文字 / 次文字 / 说明文字（`--wf-muted` 对 `#F7F8F2`/白底对比度 5.2/5.6，满足 WCAG AA；QA 第 1 轮后加深一档） |
| `--wf-line` / `--wf-line-strong` | `#E2E9DF` / `#CBD8C8` | 1px 浅描边 / 输入描边 |
| `--wf-danger` / `--wf-danger-soft` | `#B4543A` / `#FBEDE8` | 错误 |
| `--wf-warn` / `--wf-warn-soft` | `#9A6A22` / `#FBF3E4` | 提醒 / 降级 |
| `--wf-r-sm/md/lg/xl/pill` | `12 / 16 / 20 / 24 / 999px` | 圆角层级（卡片 16–24px） |
| `--wf-shadow-1` / `--wf-shadow-2` | `0 1px 2px rgba(32,55,42,.05), 0 8px 24px rgba(32,55,42,.06)` / 更深 | 微阴影 / 浮层 |
| `--wf-dur-fast` / `--wf-dur` / `--wf-dur-slow` | `150ms` / `220ms` / `300ms` | 动效时长（150–300ms 区间） |
| `--wf-ease` | `cubic-bezier(.22,1,.36,1)` | 统一缓动 |
| `--wf-rail` / `--wf-assistant` | `224px` / `380px` | 左侧固定导航 / 桌面 AI 助手侧栏 |
| `--wf-font` | 系统字体栈（不加载外部字体） | 中文/英文正文 |

间距使用 `--wf-s1..s9`（4px 基准）。

## 2. 布局与导航

- **桌面（≥821px）**：左侧固定 `.wf-rail` 224px；主内容 `.wf-content`（`margin-left: 224px`），`#wf-main` 最大 1120px 居中；AI 助手为右侧固定 `380px` 面板，`≥1200px` 打开时主内容让位（`margin-right: 380px`）。`821–1199px` 助手以遮罩 + 侧滑面板覆盖。
- **平板/手机（≤820px）**：隐藏左侧 rail，底部固定导航 `.wf-bottom-nav`（首页 / 场景 / 背词 / 口语 / 我的），`min-height: 52px`，所有主要按钮/输入 ≥44px；`padding-bottom` 预留 `env(safe-area-inset-bottom)`；`viewport-fit=cover` 已在 `index.html` 声明。
- **页面切换**：`<Transition name="wf-page" mode="out-in">`（220ms 上移淡入 / 150ms 淡出）。
- 旧的 `App.vue` 顶部 `header.top` 仅对非 learner（Admin、denied、not-found）显示；learner 账号信息在左侧 rail 底部与「我的」页。
- `/learn` 仍为直达可刷新入口：`App.vue` 继续用 `location.pathname` + `admin-gate.mjs` 决定 staff→`/admin`、student→`/learn`。

## 3. 视觉与动效规范

- 卡片：16–24px 圆角、1px `--wf-line` 描边、`--wf-shadow-1` 微阴影；`SpotlightCard` 在细指针设备（`@media (hover:hover) and (pointer:fine)`）上用 `pointermove` 设置 `--wf-mx/--wf-my` 呈现柔和高光，触屏不启用。
- 图标：`web/src/ui/AppIcon.vue` 纯 inline SVG 原创路径（无 emoji、无图标字体、无第三方图标库）。
- 动效清单（全部 CSS + Vue `<Transition>`，未引入动画库）：
  - `150–300ms` 状态过渡、按压 `scale(.97~.99)`、hover 提亮；
  - `v-ripple` 自定义指令（`ui/ripple.ts`，点击扩散 480ms）；
  - `CountUp` 数字滚动（`requestAnimationFrame`，ease-out，560ms；`aria-label`/`data-final` 为终值）；
  - 进度条宽度过渡（`ProgressBar`，role=progressbar + aria-valuenow）；
  - 答案揭晓 `wf-answer-reveal`：`blur(4px)+translateY(8px)` → 清晰（220ms）；
  - 口语状态球 `StateOrb`：idle 呼吸 / recording 脉冲 / recognizing 旋转 / scoring 加速 / speaking 声波跳动；
  - 助手面板、详情面板、toast 进出场滑动/淡入；
  - `@media (prefers-reduced-motion: reduce)` 全量关闭动画、ripple、spotlight，CountUp 直接显示终值，状态球静态。
- 图片：场景授权图只从 `web/public/scene-photos/` 本地静态目录读取；仅当 `published scene.content` 的 `phrase` 与 `manifest.json` 精确匹配（多条同短语时须例句逐字匹配，单条时按短语唯一匹配），否则使用渐变 + 首字母占位并标注「暂无匹配授权图片」；`ATTRIBUTION.md` 保留 58 张图的作者、许可证、来源与修改说明。

## 4. 文件清单

### 新建
| 文件 | 说明 |
| --- | --- |
| `web/src/design.css` | 设计令牌、`wf-*` 组件样式、shell/页面/弹层/登录页覆盖、响应式与 reduced-motion |
| `web/src/store.ts` | learner 全局 store（`provide/inject`，真实接口，无假数据兜底） |
| `web/src/sceneCatalog.ts` | 分类关键词规则、分类 chip 映射、manifest 加载/校验、精确配图匹配与占位原因 |
| `web/src/format.ts` | 时间/间隔/问候/平台/独立答对计数/答案归一化/种子洗牌 |
| `web/src/wfTypes.ts` | 词书、口语、P11 coach 响应类型 |
| `web/src/Learner.vue`（重写） | 新 shell：rail + bottom nav + 页面切换 + AssistantPanel + toast + store provide |
| `web/src/views/HomeView.vue` | 首页 |
| `web/src/views/ScenesView.vue` | 场景库 + 详情面板 + 两阶段练习 |
| `web/src/views/WordStudyView.vue` | 背词（两轮 + 答案揭晓 + 自动评分） |
| `web/src/views/SpeakingView.vue` | AI 口语陪练（文本评估、可编辑转写、历史恢复） |
| `web/src/views/AssistantPanel.vue` | AI 学习助手（P11 coach） |
| `web/src/views/MeView.vue` | 我的 |
| `web/src/views/LegacyToolsView.vue` | 旧功能承载页（P11–P14、P16 personal、学习记录） |
| `web/src/ui/AppIcon.vue`、`CountUp.vue`、`SpotlightCard.vue`、`ProgressBar.vue`、`StateOrb.vue`、`SidePanel.vue`、`AssistantTrigger.vue` | 基础 UI 组件 |
| `web/src/ui/ripple.ts`、`tts.ts` | ripple 指令、speechSynthesis 朗读封装 |
| `web/public/scene-photos/*.jpg`（58）+ `manifest.json` + `ATTRIBUTION.md` | 从 `app/src/main/assets/scene_photos` 复制的授权图与清单 |
| `docs/design/ui-redesign-p1/design-spec.md`、`component-selection.md` | 本文档与组件参考清单 |

### 修改
| 文件 | 改动 |
| --- | --- |
| `web/src/App.vue` | learner 不显示旧 `header.top`；向 `Learner` 传 `:who` 与 `@signout`；Admin/登录/403/404 逻辑不变 |
| `web/src/main.ts` | 在 `theme.css` 后引入 `design.css` |
| `web/src/P16.vue` | 新增可选 `initialSub?: 'study' \| 'personal'`（默认 `study`，传 `personal` 时挂载即调用 `openPersonal()`，原 props/行为不变） |
| `web/src/ui/AppIcon.vue`（新文件内补全） | 增加 `mic` 图标 |
| `web/index.html` | 主题色 `#F7F8F2`、favicon 改新主色 `#507D61`、viewport 增加 `viewport-fit=cover`（title 不变） |

> 未改动：后端、Android、`Admin.vue`、`P11.vue`~`P14.vue` 源码、`theme.css`、测试脚本。

## 5. 页面规格与真实数据映射

### 5.1 HomeView
- 顶部搜索（提交非空即 `store.searchScenes(q)` → 场景库带 query；空值仅聚焦）+ 一致助手按钮。
- 问候（时段 + `who`）+ 本地日期；7 天签到来自 `GET /checkins?tz`，`POST /checkins/today?tz` 只提交一次（按钮 busy/已签到禁用），失败可重试；连续天数按真实 `days` 计算；无「本地假签到」。
- 「继续学习」：`GET /vocab/packs` 的真实 `learned/word_count/due` + 进度条；跳转背词并写入词书偏好（仅 localStorage）。
- 「场景练习」：真实已发布场景中优先有精确配图者；`home-start-scene` → 打开场景库并自动进入练习。
- 概览：`GET /statistics/dashboard` 真实值（CountUp）、`weak_points`；错误→重试；加载→骨架。
- 精选场景、最近练习（`GET /scene-practice`）、同步摘要（`GET /sync/status` + `/sync/pull`）：加载 / 错误重试 / 真实空态，失败不显示假数据。

### 5.2 ScenesView
- 分类 Bento：`全部/日常/旅行/校园/职场/自然/文化/其他`，`classifyScene` 关键词规则（`sceneCatalog.ts` 可解释映射），仅统计真实已发布场景。
- 卡片：精确配图或占位+原因、分类、target/搭配、中文释义、真实进度（练习记录 `独立答对 x/2` 或「未开始」/同步单词进度）。
- 详情 `SidePanel`（桌面右侧面板 / ≤820px 底部抽屉）：焦点陷阱、Esc、遮罩、关闭恢复焦点；大图+署名许可、学习目标、词义、两条例句+译文、提示、最近独立答对记录、「开始练习/继续练习」、`查看完整语境媒体`→P12。
- 练习：阶段 0 仅语境与目标（绝不显示图片）→ 阶段 1 回忆词头 → 阶段 2 迁移搭配 → 阶段 3 结果（独立答对 n/2、保存中/已保存/失败重试、完成后才展示精确配图与署名）。校验反馈沿用旧逻辑（词数、第 i 个词首字母、请再试一次）；显示答案或提示后不计独立答对；`attemptId` 幂等，保存成功前禁止离开；`POST /scene-practice` 仅一次。

### 5.3 WordStudyView
- 顶部词书选择（真实 learned/word_count/due + 进度条；偏好仅 localStorage `wf.web.vocab.pack`）、本轮进度、重来、退出、切换词书。
- 队列 `GET /vocab/queue?pack_id&mode=mixed&limit=10`；词池 `GET /vocab/packs/{id}/words`。
- 学习卡：超大单词、US/UK 音标切换、`speechSynthesis` 真实朗读（不支持/失败给出可读提示）。
- 首轮英译中：干扰项仅来自同词书真实词池；不足 4 个不同释义时不编造，回退「先回想 → 显示释义」。
- 第二轮例句提示：第一条真实例句挖空 + 译文 → 选释义（答错可再试一次，两次不对显示答案）；无例句则跳过。
- 答案揭晓：精确匹配场景图（仅当已发布场景 `content.target` 与当前词精确相等且 phrase 命中 manifest 且配图未被标记加载失败），否则占位「本词暂无匹配授权场景图」；全部词义（首义标「重点」并注明不代表考频）；真实例句；cue；固定文案「搭配/词根词缀：当前词库未提供搭配/词根词缀数据。」
- 自动映射 rating：首次全对→3；提示/二次答对→2；看答案或两次未答对→1（不自动给 4）；每词只 `POST /vocab/review` 一次，`duration_ms` 为真实停留（200ms–10min），展示 `interval_days`、`due_at`、`model`；提交中禁用、失败保留当前词可重试；完成显示本轮统计与「再来一轮」。

### 5.4 SpeakingView
- 3 个真实 `GET /p13/speaking/scenarios` 情景 + `GET /p13/speaking/sessions` 历史（点击 `GET sessions/{id}` 恢复）。
- 开始 `POST sessions`；桌面左对话右状态卡（`StateOrb` 待机/录音/识别/评分/播放 + 模式/消息轮次/评估类型 `text_only` + 隐私说明）。
- 文字输入，或在浏览器支持时用 `SpeechRecognition`（`en-US`）做真实本地转写；不支持/拒绝时明确提示并回退文字。`MediaRecorder` 仅用于本地音量与录音态展示（`/p13/speaking/recordings` 仅登记字节大小等元数据，不上传音频）；转写后进入可编辑文本框再提交。
- 提交 `POST turns {text, transcript_source}`；反馈卡只显示服务端真实 `latest_evaluation`：`pronunciation_score=null`→「发音未测」、`phoneme_score=null`→「音素未测」、`word_count`、`unique_ratio`、`text_band`、`comment`、`disclaimer`、`acoustic_evaluated=false`；中文建议只由词数/词汇多样度/文本等级推导；固定说明「当前服务仅返回文本统计与评语，未返回错误片段/英文改写」。
- 评分反馈先显示；对话模式下助教回复写入 `pendingReply` 不展示，点「继续（查看助教回复）」后才进入对话流并可 TTS 播放（状态球播放→待机）；保留「重试本轮」「编辑转写」、错误/重试与历史恢复。

### 5.5 AssistantPanel
- 每个主页面顶部一致的 `AssistantTrigger`；桌面右侧 380px / ≤820px 底部抽屉（86dvh、圆角、遮罩、Esc、焦点管理）。
- 上下文 chip：当前页面 + 详情；背词/场景详情通过 `store.setAssistantContext` 传入当前单词或搭配（`assistant-context-word`）。
- 快捷问题：`daily_advice`、`error_explain`、`example_sentences`、`plan_explain`、`weak_exercise`；需词类型（`error_explain/example_sentences/weak_exercise`）在空词时提示并聚焦输入框，不假装有词。
- `GET /p11/meta` 显示模型模式：mock→「离线模拟：规则生成，不会调用付费模型」，失败→「模型模式不可用」+重试。
- `POST /p11/coach/suggest`：同一次失败重试复用 `request_id`（换 kind/word 才生成新 id）；`tz`、`now_ms` 真实；可 `POST /p11/coach/requests/{id}/cancel` 取消并明确「已取消：未生成内容不会写入记录」。
- 响应展示 `content.summary/tips/example/exercise` 与 source badge；`mock/cache/local_fallback/none/replay/real` 均有独立说明文案，绝不把 mock/local_fallback 说成真实大模型；`degraded/disabled` 显示告警与原因并提供重试。
- 历史：`GET /p11/coach/history` 展示、展开、刷新；`DELETE /p11/coach/history` 二次确认清空；关闭面板保留当前对话（组件 `v-show` 常驻）。

### 5.6 MeView / LegacyToolsView
- 账号卡（昵称/角色、退出登录）、真实概览（CountUp）、签到、最近练习、多端同步计数。
- 工具入口：句库与笔记（P16 加 `initialSub="personal"` 直接打开）、P11、P12、P13（保留旧口语入口并提示新版）、P14、学习记录；旧功能全部可达，原 props/事件不变（`@open-p12` 仍转发到 P12，并把 `p12Word` 带入）。
- 旧工具统一页 header + 返回「我的」；第二阶段已用「学习工具切换」胶囊导航取代第一阶段占位的 `data-testid="legacy-visual-note"`，并额外提示 P13 新版口语入口（详见第 9 节）。

### 5.7 登录页
- 沿用 `form.login-card`、`input[name=username/password]`、`button.primary.full` 与按钮文案「登录 WordFlow」，仅在 `design.css` 中覆盖为绿系配色、24px 圆角、渐变品牌面板与胶囊主按钮。

## 6. 无障碍
- 语义化 `main`/`nav`/`aside`/`dialog`（`role=dialog aria-modal`）、`aria-current="page"`、`aria-pressed`、`aria-live` 状态区、跳过导航链接、可见 focus ring、`aria-label` 按钮、键盘操作（Esc 关闭面板/抽屉、Enter 提交搜索与答案）、`prefers-reduced-motion`。

## 7. Android 可同步取值（第二阶段参考，本次未改 Android）
- 颜色：`#F7F8F2` 背景、`#FFFFFF` 卡片、`#507D61` 主色、`#3F6650` 主色深（eyebrow 小字用）、`#E8F2E8`/`#F1F7F1` 浅绿、`#E7A66B`/`#FBEEE0` 强调、`#20372A` 主文字、`#596D61` 说明（AA 加深后）、`#E2E9DF`/`#CBD8C8` 描边、`#B4543A`/`#FBEDE8` 错误、`#9A6A22`/`#FBF3E4` 提醒。
- 圆角：12/16/20/24，胶囊 999；卡片内边距 22–26dp，栅格间距 14/22dp。
- 时长：快 150ms、标准 220ms、慢 300ms；缓动 `cubic-bezier(.22,1,.36,1)`。
- 最小点击区 44dp（底部导航 52dp + `safe-area-inset-bottom`）。

## 8. 本阶段已知缺口（如实保留）
1. 口语后端只返回 `text_only` 评估（无发音/音素分、无错误片段、无英文改写），前端不伪造，只展示真实字段与说明。
2. 词库无搭配/词根词缀字段，答案揭晓固定显示数据缺失说明；种子里 10 个词暂无与已发布场景 `target` 精确匹配者，故背词场景图多为占位（匹配逻辑已就绪）。
3. P11–P14 旧页面视觉统一已在第二阶段完成（见第 9 节）：旧组件已通过 `.wf-legacy-skin` 与新 scoped 样式统一到新视觉系统；旧 E2E 脚本中点击已移除的旧顶部 tab（`tab-p12/p13/p14`）或 `header.top` 的用例已改为「我的 → 工具入口」（`nav-me` / `bottom-nav-me` → `tool-p*`）与 `rail-signout`。
4. 浏览器端语音转写依赖 `SpeechRecognition`（Chrome/Edge 可用）；无此 API 时只回退文字输入，不做服务端 ASR。

## 9. 第二阶段：旧工具页视觉统一（phase 2）

> 范围：仅 Web 旧工具页（P11–P14、P16 个人内容、学习记录）与「我的」入口文案；不改变业务逻辑、接口、数据结构、FSRS、图片匹配与既有 `data-testid` / 文案语义，不改 Android、后端与真实数据库；未引入任何第三方依赖、CDN、外部字体或图片。

### 9.1 作用域与令牌映射
- 新增 `web/src/legacy-skin.css`（在 `main.ts` 中紧跟 `design.css` 后导入），全部选择器限定在 `.wf-legacy-skin` 后代；另有一条 `body:has(.wf-legacy-skin){background:#f7f8f2}`，只在旧工具页挂载时生效，不影响登录页、管理端与新视觉页面。
- `LegacyToolsView.vue` 根节点 `div.wf-page.wf-legacy-skin`；`MeView.vue` 不再输出 `旧版界面` chip，功能入口副标题改为统一说明。
- 旧主题变量在 `.wf-legacy-skin` 内重映射：`--paper #fff`、`--line #E2E9DF`、`--control #B9C9BC`、`--muted #596D61`、`--focus #3F6650`、`--ink #20372A`、`--green #507D61`、`--green-strong #3F6650`、`--leaf #E8F2E8`、`--shadow` 新阴影，字体统一 `--wf-font`；旧共享类（`.box/.card/.chip/.alert/.success/.empty/.metrics/.actions/.practice-history/.learner-tabs/.p11*/.study-welcome/.page-kicker`、`input/select/textarea/button` 等）重写为：白卡 20px 圆角 + `#E2E9DF` 描边 + 轻阴影；主按钮 `#507D61` / hover `#3F6650`、白字、≥44px；次按钮白底浅描边；输入 14px 圆角 + 聚焦光环 `box-shadow:0 0 0 3px rgba(80,125,97,.16)`；`prefers-reduced-motion` 下过渡/动画归零且禁用按压位移。
- 标题去重：保留外层 `.wf-page-head`（eyebrow / h1 / subtitle / AssistantTrigger）作为唯一可见 h1，内部组件重复标题区视觉隐藏（P11 `.page-kicker` 与 `.study-welcome` 为 `display:none`；P12 `.p12-head > div`、P13 `.p13head > div`、P14 `.p14head > div`、P16 `.p16-head > div` 用 1px clip 隐藏，仍留在 DOM/无障碍树）；各页刷新、离线开关、P16 子 tab 仍可见并右/左对齐（`.p12-head/.p13head/.p14head{justify-content:flex-end}`、`.p16-head{justify-content:flex-start}`）。

### 9.2 工具切换栏
- `LegacyToolsView.vue` 新增 `nav.wf-tool-switch`（`aria-label="学习工具切换"`、`data-testid="legacy-tool-switch"`），6 个胶囊按钮：`legacy-tool-p11|p12|p13|p14|p16-personal|records`，当前项 `aria-current="page"`，点击 `store.openLegacy(tool)`，行为与「我的」入口完全一致（持久化到 sessionStorage、滚动置顶）。
- 删除第一阶段占位 `data-testid="legacy-visual-note"`；保留 P13 的 `legacy-p13-speaking-note`（文案改为指向主导航「口语」的新版 AI 口语陪练 + 本页保留旧训练入口，原接口不变）。
- meta 文案：eyebrow/h1/用途副标题更新；h1 必须保留原需求关键词「智能计划 P11」「语境媒体 P12」「考试读写 P13」「学习分析 P14」「句库与笔记」「学习记录」。

### 9.3 各页改造点
- `P12.vue`（仅 `<style scoped>`）：旧硬编码 `#d9d5cc/#1d2a3a/#c9a227/#f7f5ef/#fff3cd/#ffe5d9/#eef1f5` 等全部替换为 `--wf-*` 令牌；场景卡白卡 16px 圆角、选中主色描边 + 光环；四阶段 tabs 胶囊容器（选中主色白字）；遮罩句用白卡 + 暖橙左描边；图片/视频占位与离线面板白卡化；640px 下媒体单列、stage tabs 100% 且按钮 ≥44px。
- `P13.vue`（仅 `<style scoped>`）：蓝色系（`#1e5aa8/#163b65/#e3edf7/#d7e2ec/#eef5fc`）彻底替换为绿色系；`.tabs` 胶囊（选中 `#507D61` 白字）；`.box` 白卡 20px 圆角；`.qnav` 44px 题号按钮（当前主色描边光环、已标记暖色、已答浅绿）；`.lookup` 浅绿底 + 主色左描边；`.passage`、`.feedback`、`.opt`、`.confirm` 等卡片化；输入统一 14px 圆角 + 焦点光环。
- `P14.vue`（仅 `<style scoped>`）：蓝色系全部替换为绿色系；`.box`/`.card` 白卡；`.heatcell` 徽章色板按要求：`.lv0 #EEF3EC`、`.lv1 #F7E3DA`、`.lv2 #FBEDD9`、`.lv3 #DCEBDD`、`.lv4 #BFDCC7`，文字统一 `#20372A`；`.calday` 浅绿底/选中描边；`.weaklist li` 胶囊；`.drillbox` 浅绿底主色左描边；`.report/.lookup/.challenge` 圆角卡片；600px 下 `.cards` 两列。
- `P16.vue`（仅 `<style scoped>`）：旧 `--green/--line` 等替换为新令牌；`.p16-sub`（role=tablist）胶囊（选中主色白字）；`.p16-pack` 卡片与 `.active` 浅绿/主色描边；`.p16-rate` again/hard/good/easy 分别错误/提醒/主色/浅绿；`.p16-list/.p16-item` 分隔线、`.p16-danger` 危险浅底、`.p16-form` 浅底圆角表单；640px 下评分两列、条目竖排、子 tab 100% 且 ≥44px。
- `P11.vue`：无 scoped 样式，完全由 `legacy-skin.css` 覆盖（`.learner-tabs` 胶囊、`.p11-*` 卡片/表单/指标/教练回复、`.study-welcome` 由外层标题替代后隐藏）。
- `views/LegacyToolsView.vue`：新增 `wf-legacy-skin`、`wf-tool-switch`；删除 `legacy-visual-note`；保留 `legacy-back`、`legacy-p13-speaking-note` 及所有原有模板/事件；records 卡片继续使用 `wf-card`/`wf-record-list`/`wf-empty`。
- `views/MeView.vue`：移除 `旧版界面` chip 与字段；入口副标题改为「学习工具、个人内容与学习记录入口；全部已统一到新版视觉系统。」；页面副标题同步更新；6 个 `tool-*` testid 与点击行为不变。

### 9.4 保留旧功能与 N/A 映射
| 旧版功能（原入口） | 第二阶段落点 | 说明 |
| --- | --- | --- |
| AI 写作 / 阅读 / 真题 / 模拟考试 / 专项训练 | P13「考试读写」与 P11「薄弱项训练」 | 原接口与组件全部保留，仅统一视觉；P13 口语入口保留并提示主导航新版 |
| 拍照识词 / 语法检查 / 系统设置 | 仅 Android 原生 | Web 端无对应页面（N/A）；本次未实测、未改 Android |
| P11–P14、P16 个人内容、学习记录 | 「我的」6 个入口 + 页内工具切换栏 | 全部可达，原 props/事件/testid 不变 |

### 9.5 Android 说明
- 第二阶段仅 Web；Android 端未改动、未实测，视觉取值可参考第 7 节与上述 `--wf-*` 令牌。

### 9.6 验证摘要（隔离预览 4199/8039）
- `cd web && npm test`：5/5 通过。
- `npm run build`：通过（vue-tsc + vite）；bundle `dist/assets/index-D30NC9pt.css`（112.64 kB，gzip 20.12 kB）与 `dist/assets/index-BBYuAX6b.js`（444.58 kB，gzip 144.09 kB）。
- `web/tests/ui-redesign-p2.e2e.mjs`：89 项，88 PASS / 1 PARTIAL / 0 FAIL；PARTIAL 为预览库当前无已发布 P12 场景（已验证空态加载与离线面板展开，场景卡片点击未覆盖）。
- 旧 E2E 脚本仅改导航/退出选择器并全部 `node --check` 通过：`p15-web.mjs`、`p11-real-backend.mjs`、`p12-real-backend.mjs`、`p12-capture-stages.mjs`、`p13p14-real-backend.mjs`；`ui-redesign-p1.e2e.mjs` 未改。
- 截图：`outputs/ui-redesign-p2/screenshots/`（1440/768/390 × P11/P12/P13/P14/P16/记录，工具切换、我的、P12 离线、reduced-motion）；结果：`outputs/ui-redesign-p2/results.json`。

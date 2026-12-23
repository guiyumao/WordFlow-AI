# WordFlow Web 学习端第一阶段 UI/UX 重设计 · 独立验收测试报告

- 验收人：严过关（QA Engineer，独立测试，不复用工程师自测脚本）
- 日期：2026-12-23（Asia/Shanghai）
- 被测分支：`feat/web-ui-redesign-p1`（HEAD `a5cc316`，工作区含大量未提交改动；QA 未做任何 git reset/checkout/stash/clean/commit）
- 被测对象：`web/src` Vue 3 学习端第一阶段重设计（五页 + AI 助手 + 旧功能宿主）、`web/dist` 构建产物
- 最终结果文件：`outputs/ui-redesign-p1/qa-results.json`（284 条断言记录）

---

## 1. 结论（TL;DR）

**通过，可交付（附条件说明）。**

- 最终全量独立回归：**TOTAL 284｜PASS 280｜FAIL 0｜PARTIAL 2｜NOT TESTED 2**（脚本退出码 0；`ranAt 2026-12-22T17:36:41Z`＝本地 2026-12-23 01:36）。
- 第 1 轮发现 **2 个源码缺陷** + 1 处对比度低于 WCAG AA，均已由工程师修复并经我复验转 PASS：
  1. `web/src/store.ts` 的全局加载失败提示（`loadError` / `learner-load-error`）是死代码，后端整体不可用时永不出现（已修复，`J.outageGlobal` FAIL→PASS）。
  2. `web/src/Admin.vue` + `P14Admin.vue`：内容编辑（`content_editor`）进入管理端会无条件请求无权限的 `/p14/admin/analytics`，页面出现 403 错误框 + console 报错（已修复，`H.editorP14` FAIL→PASS）。
  3. `.wf-eyebrow` 对比度 4.42:1（<4.5:1）、`.wf-muted` 约 4.50:1 压线（已修复：eyebrow 6.09、muted 卡片内 5.55、页面底文 5.20，`K.contrastAll` PARTIAL→PASS）。
- **2 项 PARTIAL（主理人决定不修，属模态预期取舍，已记录）**：场景详情模态（SidePanel `role=dialog aria-modal`）打开时覆盖页头「打开 AI 学习助手」入口按钮；关闭详情后助手上下文只保留「当前页面：场景库」，未保留刚看过的搭配（`G.detailAssistantReach`、`G.detailWordAfterClose`）。
- **2 项 NOT TESTED（环境/硬件限制，如实标注）**：单词真实发声（TTS 音频输出）与口语真实语音播放/声学评估——headless 无音频设备，只验证了点击无异常与 null 分数的诚实展示；麦克风被拒时的诚实回退文案已验证。
- 无伪造 PASS、无被隐藏的失败：所有断言明细（含 PASS/FAIL/PARTIAL/NOT TESTED 的状态与 detail）均落盘在 `qa-results.json`，运行日志可复现。
- 证据隔离：全部截图在我独立目录 `outputs/ui-redesign-p1/qa-screenshots/`（48 张），未覆盖工程师的 `outputs/ui-redesign-p1/screenshots/`（39 张）；测试只连接隔离后端（127.0.0.1:8039，隔离 SQLite）与 vite preview（127.0.0.1:4199），未触碰真实环境数据库/Android/后端代码。

---

## 2. 环境、分支与隔离说明；真实命令与结果

### 2.1 隔离环境（未动真实环境）

| 组件 | 配置 | 实测 |
|---|---|---|
| 后端（隔离） | `.venv/Scripts/python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8039`；`DATABASE_URL` 指向 `.workbuddy/preview-ui-p1/wordflow.db`；`APP_ENV=development`；`P11_AI_MODE=mock`；`P12_DATA_DIR/P13_DATA_DIR/P14_DATA_DIR` 指向 `.workbuddy/preview-ui-p1/p12_data|p13_data|p14_data` | `GET /api/v1/health` → 200（A1 PASS）；日志 `.workbuddy/preview-ui-p1/qa-backend.log` |
| 前端预览 | `cd web && WORDFLOW_BACKEND=http://127.0.0.1:8039 npx vite preview --host 127.0.0.1 --port 4199 --strictPort`（服务 `web/dist`，同源代理 `/api/v1`） | `http://127.0.0.1:4199/login` → 200；页面引用 `assets/index-D8DhbJH1.js`、`assets/index-BQo54g5I.css` |
| 数据库 | 仅隔离 SQLite `.workbuddy/preview-ui-p1/wordflow.db`（由 `seed.py` 写入种子账号 + 14 个已发布场景；QA 新建 `qa{prefix}_{run}` 学生账号、临时管理端场景均只落在此库） | `D.all ui=14 api=14`；管理闭环临时场景已下架（status=offline） |
| 浏览器 | 本机 Chrome `C:/Program Files/Google/Chrome/Application/chrome.exe`，Playwright（`C:/Users/wdx/AndroidStudioProjects/P9-QA/node_modules/playwright`）以真实 Chromium headless 驱动，`--mute-audio --no-sandbox` | 浏览器版本 **159.0.8154.110**；Node **v22.23.4** |
| 账号 | 种子账号 `student_wf / editor_wf / reviewer_wf / admin_wf`（密码使用本地临时口令，不写入本报告）；QA 内新建账号 `qa*_<run>` | 仅隔离库；测试结束不删除种子数据 |

> 说明：第 1 轮全量尝试（`run-full-round1.log`）执行到中途时工程师正好在重新构建 `web/dist`（`vite build` 先清空 outDir），预览短暂 404 导致该轮 H 段之后报 `ERR_HTTP_RESPONSE_CODE_FAILURE`。该轮结果已作废删除；我在预览恢复且确认新 bundle 后重跑，最终结果来自稳定环境。

### 2.2 真实命令与结果（2026-12-23）

| 命令 | 结果 |
|---|---|
| `cd web && npm test` | `# tests 5 / # pass 5 / # fail 0`（既有 `tests/admin-gate.test.mjs`；QA 脚本未命名为 `*.test.mjs`，未加入 package.json 的 scripts/deps） |
| `cd web && npm run build`（工程师修复后 01:28 构建；我于 01:38 独立复跑） | `vue-tsc --noEmit && vite build` 0 类型错误；vite v7.2.2；81 modules；`dist/index.html 0.73 kB`；`dist/assets/index-BQo54g5I.css 88.48 kB (gzip 17.13)`；`dist/assets/index-D8DhbJH1.js 444.11 kB (gzip 143.92)`；`✓ built in 1.93s`。产物哈希与预览实际引用一致（独立复核工程师修复已进入 bundle） |
| `WF_PASSWORD='<本地口令>' node web/tests/ui-redesign-p1.e2e.mjs` | 退出码 0；`TOTAL 284 \| PASS 280 \| FAIL 0 \| PARTIAL 2 \| NOT TESTED 2`；结果落盘 `outputs/ui-redesign-p1/qa-results.json`；日志 `.workbuddy/preview-ui-p1/run-full-final.log` |
| 分段/修复过程复跑 | `WF_ONLY=D,E,F,G`：160 项 155 PASS/1 FAIL/2 PARTIAL（该 FAIL 为脚本对 `source=cache` 断言过窄，已自修）；`WF_ONLY=H,I,J,K` 首跑 71 项 4 FAIL（2 条源码缺陷 + 2 条脚本问题已自修）；`WF_ONLY=I` 18/18 PASS；修复后全量首轮 281 项 276 PASS/0 FAIL/2 PARTIAL/3 NOT TESTED；补管理闭环后最终 284 项 280 PASS/0 FAIL/2 PARTIAL/2 NOT TESTED |

---

## 3. 覆盖矩阵（A–K，状态 + 证据）

统计口径：`qa-results.json` 284 条记录（含各段 `*.start` 起止标记 12 条与 `Z.origins`）。分段计数：A 5、B 29、C 17、D 29、E 90（89 PASS + 1 NOT TESTED）、F 21（20 PASS + 1 NOT TESTED）、G 19（17 PASS + 2 PARTIAL）、H 34、I 17、J 12、K 10、Z 1。

### A. 构建 / 依赖 / 外链约束 — **PASS 5/5**
- A0 环境标记：Chromium 159.0.8154.110；preview=http://127.0.0.1:4199；api=http://127.0.0.1:8039/api/v1。
- A1 隔离后端 `/health` 200。
- A2 `web/package.json`：`dependencies=[vue]`（vue 3.5.24）；`devDependencies=[@types/node,@vitejs/plugin-vue,typescript,vite,vue-tsc]`，未新增任何第三方组件/UI 库；QA 脚本未写入 package.json。
- A3 扫描 `web/src/**`（vue/ts/mjs/css/html）与 `index.html` 中所有 `http(s)://`：仅命中白名单（`commons.wikimedia.org/wiki/File:`、`creativecommons.org`、`www.w3.org`、占位文本 `https://…`），无外部 CDN/字体/脚本。
- Z.origins：浏览器全程仅请求 `http://127.0.0.1:4199`（无第三方域；许可证超链接未发起跳转请求）。
- 许可证说明：主理人已修正 `docs/design/ui-redesign-p1/component-selection.md` 的许可证结论（React Bits/Vue Bits/Animate UI 为 MIT+Commons Clause；Libraries.dev 九库 npm 包 MIT、Pro/Studio 付费）。本项目实际未引入任何第三方组件库，故不触发上述条款；A2/A3 为实测印证。

### B. 三视口布局与导航（390×844 / 768×1024 / 1440×900，真实浏览器）— **PASS 29/29**

| 检查 | 1440×900 | 768×1024 | 390×844 |
|---|---|---|---|
| 导航形态 | 左侧 rail `position:fixed`，宽 224px，内容左缘 224（不重叠）；底栏 `display:none` | 底部导航 `fixed`，5 项，每项高 52px，贴底 1024 | 底部导航 `fixed`，5 项×52px，贴底 844 |
| 滚动后固定 | rail top=0 h=900 仍在 | 底栏仍贴底 1024 | 底栏仍贴底 844 |
| 五页切换 | home/scenes/vocab/speaking/me 均可切、`aria-current=page`、h1 存在、`scrollWidth<=innerWidth`（1440/1440） | 同左（768/768） | 同左（390/390） |
| 场景详情面板 | 侧栏 480×900（x=960）不溢出 | 抽屉 768×942（y=82）不溢出 | 抽屉 390×776（y=68）不溢出 |
| AI 助手面板 | 右侧停靠 380×900（x=1060），全高 | 底部抽屉 768×881（y=143），点遮罩可关 | 底部抽屉 390×726（y=118），点遮罩可关 |
| 触控目标（≥44px） | — | — | 签到 136×44、继续背词 134×48、立即开始 134×48、AI 助手 114×44 |
| 全程错误 | 无 pageerror/console.error/失败请求 | 同左 | 同左 |

证据截图：`qa-screenshots/{1440,768,390}-home.png`、`-home-full.png`、`-scenes.png`、`-scenes-full.png`、`-scene-detail.png`、`-assistant.png`、`-me.png`；背词/口语补三视口截图见 E/F。

### C. 首页（真实数据与交互）— **PASS 17/17**
- C.stats：首页 6 项指标 `data-final` = `["9","0","9","22.2%","16","0"]`，与 `/statistics/dashboard`＋`/scene-practice` 返回逐项相等。
- C.recent：最近练习 4 条（ui=4/api=4），短语与「独立答对 N/2」与 `/scene-practice?limit=20` 一致。
- C.sync：同步摘要 5 项 `["9","9","16","0","1"]` = `/sync/status.counts`＋练习总数。
- 签到（种子学生）：按钮禁用且文案「今日已签到」；`.wf-day.checked` 数 ui=1=api；日期 `2026-12-23`。
- 搜索 `coffee` 回车 → 进入场景库：`scenes-search` 值 `coffee`，1 张卡，头部「当前搜索「coffee」命中 1 个」；截图 `1440-scenes-search-coffee.png`。
- 「继续背词」→ 背词页 h1=背词；「浏览场景」→ 场景库；首页精选场景卡 → `scene-practice`（C.featured）。
- 全新注册学生：签到按钮可点、文案「今日签到」→ 点击后**恰 1 次** `POST /checkins/today`；变「今日已签到」且「已连续签到 1 天」与 `/checkins` 一致；刷新后仍已签到且无重复 POST；截图 `1440-fresh-checkin-after.png`。
- 全程无错误。

### D. 场景库（真实清单、照片匹配、详情与两阶段练习）— **PASS 29/29**
- 全部已发布场景可见：`ui=14 api=14`（D.all）；分类 chip（全部/日常/旅行/校园/职场/自然/文化/其他）与渲染卡数一致（D.categories）。
- 搜索 `coffee / book a room / 咖啡 / 订房 / public transport`：逐项与前端 haystack 过滤结果一致（1/1）。
- 图片匹配（我独立重实现 manifest 严格规则 `expectedPhotoMatch` 对照）：13/14 张真实图片卡，`img` 数=1、src 结尾=匹配文件、alt=manifest caption；`meet the deadline` 无匹配 → 不渲染图片、显示占位文案「暂无匹配授权图片」（D.photos、D.noPhotoCard PASS）；所有实际图片 `complete && naturalWidth>0`。
- 场景详情 SidePanel（`book a room`）：`role=dialog`、`aria-modal=true`；署名区含作者/许可 CC BY 2.0/来源 Wikimedia Commons/修改说明；存在 `creativecommons.org` 与 `commons.wikimedia.org/wiki/File:` 链接；图片 naturalWidth>0 且 src 结尾 `hotel_reception.jpg`；含两句例句与最近独立答对记录；Tab 焦点循环停留在面板内（D.focusTrap initial=true/trapped=true）；Esc 关闭且焦点回到 `scene-card-1`（D.esc）；点遮罩关闭且焦点回到卡片（D.mask）；关闭按钮可用；截图 `1440-scene-detail.png`。
- 两阶段练习（`meet the deadline`）：阶段 0/1/2 均无图片泄露（`imgs=0, urls 不含 scene-photos, 无 practice-photo`；masked 含 `______` 且不含答案/搭配）；错误答案反馈「再想想第 1 个词，它以 d 开头。」且不发送 POST（posts=0）。
- 完成 `book a room`：正确作答后显示「独立答对 2 / 2」、恰 1 次 `POST /scene-practice` 200；请求体 `{id(uuid), scene_key, target:'book', phrase:'book a room', first_independent:true, second_independent:true, completed_at}` 与页面一致；结果图 src 结尾 `hotel_reception.jpg`、署名齐全；截图 `1440-practice-result.png`。
- 保存失败注入（`page.route` 首次 POST `/scene-practice` 返回 500）：显示「保存失败：QA 注入：保存失败」+「重试保存」，仍保留「独立答对 2 / 2」；点击重试复用**同一练习 id**（ids 相同），后端仅按 id 存 1 条（去重），重试后图片正常（`bicycle_commuter_city.jpg`）；返回首页最近记录首条为 `ride a bike`（独立答对 2/2），「我的」场景练习次数 ui=18=api=18，记录总数仅 +1。
- 全程无 pageerror/console.error。

### E. 背词（两轮评分、自动映射、失败重试、回想模式）— **PASS 89 + NOT TESTED 1**
- 词书列表 6 本（CET4/CET6/KAOYAN_1/KAOYAN_2/DAILY/ACADEMIC）与 API 一致；CET4 显示「已学 0 / 5 词」；排队 `queue=5 due=0 new=5`；截图 `1440-vocab-intro.png`。
- 对 CET4 全部 5 词逐词实测（address / compromise / exploit / …）：
  - 进度「第 i / 5 词」与词面 = 队列 `word`；第 1 轮**不提前泄露**释义/例句/图片/reveal（noLeak：imgs=0、无例句、meanings=0、无 reveal）。
  - 第 1 轮 4 个真实选项、全部来自 API 释义集合、唯一正确项；答对显示「回答正确」且选项禁用。
  - 第 2 轮真实例句完形（masked 含 `______`、不含目标词、中文提示为 `examples[0].zh`、无图），4 个真实选项；作答前后**未提前 POST**（noEarlyPost 基线一致）。
  - 点击「查看答案」→ 自动提交，恰 1 次 `POST /vocab/review`（singlePost），body 含 `{word_id, pack_id:'CET4', rating:3, duration_ms}`；评分按真实表现自动映射（无用户自选评分控件，文案「评分由本轮真实表现自动映射…」，并标注非官方 FSRS 权重）。
  - 揭晓区释义 `ui=2/2=api`、例句 `ui=2/2=api`、真实学习提示；显示「已自动提交：认识（rating 3）」「下次复习约 1.2 天（12/24 06:22）· 调度模型 p14-fsrs-variant-1」；无对应场景搭配图时 `vocab-no-scene-photo` 占位=1、真实场景图=0（不放假图）。
  - 失败注入（某词首次 `POST /vocab/review` 返回 500）：显示「评分保存失败：QA 注入：评分保存失败 当前词已保留，不会静默跳过；请重试保存后再进入下一词。」+「重试保存」，当前词不前进、「下一词」禁用；重试成功后同词仅 2 次 POST 且 rating 均 3（retrySameWord）。
- 本轮完成：`本轮共完成 5 个词`，统计 5/5/5/0/0（认识 5·模糊 0·重来 0）；「再来一轮」→「暂无需要学习的词」；截图 `1440-vocab-done.png`、`1440-vocab-reveal.png`，768/390 的 `-vocab-card/-vocab-example/-vocab-reveal.png`。
- DAILY 词池不足 4（回想模式）：不渲染任何假选项（`vocab-option`=0），显示「不足 4 个释义时不会伪造选项」提示 + 「查看释义」；揭晓真实释义 ui=2/2、ui=1/1 = api；第二轮不给假选项（`vocab-example-reveal`）；提交 rating=1，结果「重来（不认识）（rating 1）」与响应一致；本轮统计 2/0/0/0/2。
- **E.audio NOT TESTED**：单词真实发声（TTS 输出）——headless 无音频设备，仅验证点击 `vocab-speak` 无 pageerror 且无 TTS 报错（E.speak PASS）。
- 768/390 背词视图无横向溢出、无错误（E.768/E.390 overflow+clean）。

### F. 口语（口语陪练，真实会话/反馈/历史恢复/诚实标签）— **PASS 20 + NOT TESTED 1**
- 3 个场景卡 id 与 API 完全一致（sp-library / sp-reading / sp-interview）；新用户历史空态「还没有口语练习会话」；截图 `1440-speaking-lobby.png`。
- 开始会话 `POST /p13/speaking/sessions` 200（sid=`sp-…`，mode=dialogue）；首条开场白来自真实会话；发送 `POST /turns` 200。
- 反馈来自真实 `latest_evaluation`：`feedback_type:'text_only'`、`pronunciation_score:null`、`phoneme_score:null`、`acoustic_evaluated:false`；UI 逐项显示「发音未测（pronunciation_score）」「音素未测（phoneme_score）」、词数 17/17、词汇多样性 0.94/0.94、文本等级「良好（文本）」、评语与声明；并明确提示「未返回错误片段/英文改写；本页不会伪造分数、错误片段或英文改写」；截图 `1440-speaking-feedback.png`、`768/390-speaking-feedback.png`。
- 下一句助教回复在点「继续」前隐藏（assistantBubbles=1、replyHidden=true），点「继续」后展示（assistant=2、反馈卡消失）。
- 播放按钮点击无 pageerror（buttons=2、tts 无错误）；**F.audio NOT TESTED**：真实语音播放与声学评估。
- 编辑转写：label 变「你的英文回答 / 可编辑转写（文字输入）」，可改后重新发送；「重试」把上一句填回转写区（提示「已把上一句填回转写区，可修改后重新提交（本轮原文仍保留在会话记录中）」）、不新增 POST、反馈卡清空。
- 麦克风不可用/拒绝：诚实回退「麦克风/语音识别权限被拒绝，请改用文字输入。」且不修改转写输入框；截图 `1440-speaking-mic-fallback.png`。
- 历史恢复：重进历史会话气泡数 ui=5=api 5；整页刷新后仍停留在口语视图并可点历史恢复（ui=5=api=5）。
- 768/390 口语视图无溢出、无错误。

### G. AI 学习助手（五页入口、真实字段、失败/降级/取消、上下文）— **PASS 17 + PARTIAL 2**
- 五个主页面均有 `[assistant-open]` ×1（G.entry）。
- 面板头部显示真实模型模式：「模型模式：离线模拟：规则生成，不会调用付费模型」+ `coach_mode: mock` + `规则 p11-plan-v1`（与 `/p11/meta` 一致，G.meta）。
- 需目标词的快捷问题在空词时校验「该建议需要目标词，请先输入单词（不会自动假装有词）。」且不发请求。
- 成功请求 `POST /p11/coach/suggest`：请求体含 32 位 `request_id`、`kind:error_explain`、`word:coffee`、`tz:Asia/Shanghai`；响应按结构展示摘要/学习提示；来源徽标与说明按响应真实 `source` 显示（本次为 `cache · 已验证缓存（未重复调用模型）`；mock 时显示离线模拟），并展示真实 `request_id`；截图 `1440-assistant-response.png`、`390-assistant.png`、`768-assistant.png`。
- Esc 关闭后焦点回到入口按钮；重新打开保留上一轮对话（G.retain）。
- 降级/关闭状态（`page.route` 模拟响应，非真实服务端状态）：分别显示降级原因与「这不是真实大模型结果…」、显示「个性化建议已关闭：当前设置关闭了个性化建议。」。
- 失败重试：注入 500 后显示错误与「重试（复用同一 request_id）」，重试请求 `request_id` 完全相同；取消：显示「已取消本次请求：未生成的内容不会写入记录。」，迟到的 200 响应不会渲染为结果（responseCards=0）。
- 上下文带入：场景练习视图「当前页面：场景库 · 早上的一杯咖啡」+ 目标词 `a cup of coffee`；背词卡「当前页面：背词 · 大学英语六级 CET-6」+ 目标词 `resilient`。
- **PARTIAL（主理人决定不修，模态预期取舍）**：
  - `G.detailAssistantReach`：场景详情模态打开时，页头助手入口虽然存在（triggers=1）但被模态遮罩覆盖不可点（covered=true）；
  - `G.detailWordAfterClose`：关闭场景详情后助手上下文仅「当前页面：场景库」，未保留刚看过的搭配（wordChip=0）。

### H. 管理端落地、旧功能回归与最小审核发布闭环 — **PASS 34/34**
- 角色落地（真实登录 UI）：
  - `admin_wf` → `/admin`：有「新建草稿」「账号角色」，场景列表/搜索工作库正常，不渲染学习端壳；退出→`/login`→重登→`/admin`；
  - `editor_wf` → `/admin`：有「新建草稿」、无「账号角色」；**P14 聚合分析不再请求/不再显示 403 错误框**（H.editorP14 PASS，修复后复验）；
  - `reviewer_wf` → `/admin`：无「新建草稿」「账号角色」；P14 聚合分析真实加载（无错误框，卡片高 682px，H.reviewerP14 PASS）；
  - `student_wf` → `/learn`；直接访问 `/admin` 被送回 `/learn` 且 `main.workspace.admin` 从未渲染；退出清空 `sessionStorage['wordflow.web.session']`、旧 access_token `/auth/me` 立即 401；重登恢复上次视图并可回首页加载 6 项指标。
- 旧功能宿主（`我的` → 6 个入口：句库与笔记/学习记录/P11/P12/P13/P14）：
  - P11 智能计划：`/p11/plans/today`、`/p11/settings` 200，显示今日计划/规则版本，无错误；截图 `1440-legacy-p11.png`；
  - P12 语境媒体：`/p12/learn/scenes` 200，四阶段练习 UI 渲染无错误；截图 `1440-legacy-p12.png`；
  - P13 考试读写：`/p13/catalog` 200；旧版口语 tab 可打开并调用 `/p13/speaking/scenarios` 200；旧入口说明可见；截图 `1440-legacy-p13-speaking.png`；
  - P14 学习分析：`/p14/stats/overview`、`/p14/settings`、`/p14/achievements`、`/p14/reports`、`/p14/challenges/today`、`/p14/fsrs/state/wind-demo`、`/p14/fsrs/history` 全部 200，显示「当前范围没有有效学习事件…不会填充演示统计」真实空态且无 `p14-error`；截图 `1440-legacy-p14.png`；
  - 学习记录：新账号显示真实空态（场景练习记录/多端同步进度空）；`/sync/status` 200；
  - P16 句库与笔记：`/sentences`、`/notes` 200；**新增笔记** PUT `/notes` 200（词书 CET6）→ 列表出现 + `GET /notes` 可核对；**编辑**回填原内容、同 id 更新且未新增重复笔记；**删除**（删除→确认删除）DELETE 200，列表与 `GET /notes` 均不再返回；**新增例句** PUT `/sentences` 200 可核对；**删除例句** DELETE 200 后不再返回；截图 `1440-legacy-p16.png`；
  - 每页「返回我的」均正确回到学习端「我的」；旧功能全流程无 pageerror/console.error/失败请求。
- 既有单元测试独立执行：`npm test` → tests=5 / pass=5 / fail=0。
- **最小管理端权限与发布闭环（隔离库 API 实测，4 条断言）**：
  - `H.adminPermCreate`：学生、审核员 `POST /admin/scenes` 均 403；内容编辑 200/draft；
  - `H.adminPermPublish`：编辑提交（200/submitted）后自行 approve/publish 均 403（40311 需要审核发布权限）；
  - `H.adminLifecycle`：admin approve 200/approved → reviewer publish 200/published → 学习端 `GET /scenes` 立即出现该新场景（id 匹配、version=1）；
  - `H.adminUnpublish`：admin 下架（带原因）200 → 学习端 `/scenes` 不再返回，管理端 `status=offline` 且 `published_version=1` 保留。
  - 闭环用临时场景为隔离库专用，验证后已下架（offline），学习端可见场景仍为 14。
- 局限：管理端页面上的「提交审核/审核通过/退回/发布/回滚/下架」按钮点击流未逐一点击（用 API 闭环 + 三角色页面核心按钮/权限显示 + P14 修复渲染核验替代），详见第 6 节。

### I. 账号隔离与同步一致性 — **PASS 17/17**
- 账号 A（`qaisoA_*`）通过真实接口建立足迹：签到、CET4 复习 1 词（rating 3）、场景练习 1 次（POST 200）、口语会话 1 个、助手建议 1 次；A 的 API：`checked_today=true`、`tracked=1`、`total_reviews=1`、练习 `total=1`、口语会话 1、CET4 `learned=1`、`sync.counts={progress:1, review_logs:1, checkins:1}`。
- 账号 B（`qaisoB_*`）API 全零/空：未签到、`tracked=0`、`total_reviews=0`、`attempts=0`、练习 0、口语会话 0、CET4 `learned=0`、同步计数全 0。
- 账号 B 真实 UI：首页指标 `0,0,0,0.0%,0,0`、同步计数 `0,0,0,0,0`（与自身 API 一致）；签到按钮可用为「今日签到」、无「今日已签到」标记、最近练习空态、记录行 0；背词 CET4「已学 0 / 5 词」；口语空态（empty=1、history=0）；「我的」概览/同步全 0、无记录。
- 退出登录：`sessionStorage['wordflow.web.session']` 置空、学习端 UI 卸载回 `/login`、旧 access_token `/auth/me` 200→401；退出后直接访问 `/learn` 只渲染登录表单（无 rail/main 学习壳）。
- 账号 A 重新登录（UI）：首页指标 `1,0,1,100.0%,1,0`、同步 `1,1,1,0,1` 与自身 API 完全一致；签到按钮禁用「今日已签到」；最近练习 1 条（`book a room … 独立答对 2/2`）；口语历史可见 `sp-…`；背词 CET4「已学 1 / 5 词」；「我的」概览/同步一致且今日已签到；截图 `1440-isoA-home.png`。
- 全程无 pageerror/console.error。

### J. 失败 / 加载 / 空态（`page.route` 注入）— **PASS 12/12**
- 加载态：对 `/statistics/dashboard` 与 `/scenes` 各延迟 1.9s，刷新后 450ms 采样：可见骨架屏 14 个、状态「正在加载学习数据…」、尚未出现任何指标（metricsBefore=0）；加载完成后骨架 0、指标 6 项。
- 单接口失败：`/statistics/dashboard` 503 → 仅统计卡片显示「QA 注入：统计服务暂不可用」+「重试」，不填假数字（metrics=0）、不误弹全局错误（globalError=false）、签到等其他真实数据照常；撤销后点重试 → 6 项真实统计（全 0）且错误消失。
- 后端整体 503（全部 `/api/v1/**`）：出现全局 `[data-testid="learner-load-error"]`「学习数据暂时加载失败，请检查网络后重试。重试」（修复后复验 PASS），同时 9 条错误提示/9 个重试按钮，伪造统计/同步/记录均为 0，签到按钮不可用；截图 `1440-outage-503.png`；恢复后刷新 → 错误消失、6 指标 + 5 同步计数回归、无残留告警。
- 空态：新用户口语页「还没有口语练习会话…」；「我的」最近练习「还没有场景练习记录」且记录行 0。
- 注入期噪声（console 8 / http 8 / pageerror 0 / failed 0）为预期并已清理；恢复后无任何 pageerror/console.error 残留。

### K. 可访问性（减少动效 / 跳过链接 / 焦点 / 对比度 / 可访问名称）— **PASS 10/10**
- `prefers-reduced-motion: reduce`（独立 context）：matchMedia=true；`.wf-card/.wf-btn/.wf-page/.wf-nav-item/.wf-skeleton` 的 transition/animation 计算时长均 0.00001s（≤0.02s）；CountUp 直接显示真实值（display=data-final）；无错误。
- 键盘：首个 Tab 聚焦 `.wf-skip-link`「跳到主要内容」，Enter 后焦点进入 `#wf-main`；继续 Tab 到 `assistant-open` 时 `:focus-visible` 轮廓为 3px solid（非 outline:none）。
- 对比度（相对亮度算法，文本与合成后背景）：核心项 h1 11.98、nav-item 7.98、nav-current 5.67、assistant-open 5.67、checkin-btn 4.72（均 ≥4.5:1）；全部探针：muted-on-card 5.55、body-text 5.20、eyebrow 6.09（修复后）、ghost-btn 6.51、nav 7.98 —— 全部 ≥4.5:1（修复前 eyebrow 4.42、muted 卡内 4.81/页面 4.50 压线）。
- 可访问名称：首页 1 个输入框、26 个按钮全部有非空可访问名称（0 个缺失）；5 个导航项「首页/场景/背词/口语/我的」；助手入口「打开 AI 学习助手」；助手面板 `role=complementary` + `aria-label=AI 学习助手`。
- 过程无 pageerror/console.error。

---

## 4. 页面 × 视口检查表

| 页面 / 视图 | 1440×900 | 768×1024 | 390×844 |
|---|---|---|---|
| 登录（/login） | H/I/J/K 多段登录/退出/角色落地通过 | — | — |
| 首页（home） | PASS：rail 224 固定；统计/记录/同步与 API 一致；发现 coffee 跳转；截图 `1440-home.png`、`1440-home-full.png` | PASS：底栏 5×52 固定；无溢出；截图 `768-home.png`、`768-home-full.png` | PASS：底栏固定；触控目标≥44；无溢出；截图 `390-home.png`、`390-home-full.png` |
| 场景库 / 详情 / 练习（scenes） | PASS：14 卡、搜索、13/14 真实图 + 1 占位、详情焦点陷阱/Esc、两阶段无图泄露、保存失败重试去重；截图 `1440-scenes.png`、`-full.png`、`-scene-detail.png`、`-practice-result.png`、`-scenes-search-coffee.png` | PASS：抽屉详情 768×942 无溢出；截图 `768-scenes.png`、`-full.png`、`-scene-detail.png` | PASS：抽屉详情 390×776 无溢出；截图 `390-scenes.png`、`-full.png`、`-scene-detail.png` |
| 背词（vocab） | PASS：6 词书、5 词流程、自动评分、重试、回想模式；截图 `1440-vocab-intro/reveal/done.png` | PASS：两轮/揭晓无溢出无错误；截图 `768-vocab-card/example/reveal.png` | PASS：同左；截图 `390-vocab-card/example/reveal.png` |
| 口语（speaking） | PASS：3 场景、会话、真实 text_only 反馈、隐藏/继续、编辑/重试、麦克风回退、历史恢复；截图 `1440-speaking-lobby/feedback/mic-fallback.png` | PASS：无溢出无错误；截图 `768-speaking-lobby/feedback.png` | PASS：无溢出无错误；截图 `390-speaking-lobby/feedback.png` |
| 我的（me） | PASS：概览/签到/最近/同步与 API 一致、6 入口、退出；截图 `1440-me.png`、`1440-isoA-home.png` | PASS：无溢出；截图 `768-me.png` | PASS：无溢出；截图 `390-me.png` |
| AI 助手面板 | PASS：右侧 380 全高；截图 `1440-assistant.png`、`1440-assistant-response.png`；2 项 PARTIAL（模态遮挡/上下文） | PASS：底部抽屉 + 遮罩关闭；截图 `768-assistant.png` | PASS：底部抽屉 + 遮罩关闭；截图 `390-assistant.png` |
| 旧功能 P11–P16 / 记录 | PASS（1440 截图冒烟 + DOM 断言）：`1440-legacy-p11/p12/p13-speaking/p14/p16.png` | 未做响应式视觉核验（旧视觉留待第二阶段，如实说明） | 未做响应式视觉核验（同上） |
| 失败/离线态 | PASS：`1440-outage-503.png`（整体 503 真实错误 + 重试、无假数据） | — | — |

---

## 5. 缺陷清单与阶段缺口

### 5.1 源码缺陷（均已修复并经第 2 轮复验）

| # | 严重级别 | 状态 | 位置 | 复现与证据 |
|---|---|---|---|---|
| 1 | 中低（全局错误提示缺失，影响故障可见性） | **已修复·复验 PASS** | `web/src/store.ts` `loadAllImpl()` | 第 1 轮：`page.route('**/api/v1/**')` 全部 503 后刷新 → `[data-testid="learner-load-error"]` 不出现（`globalEl=false`），仅各卡片 7 条错误；根因：7 个 loader 都在内部 catch 吞异常，`allSettled` 的 rejected 恒为 0 → `loadError` 永不赋值。修复：汇总 `scenesError/checkinError/statsError/historyError/syncError/packsError/manifestError` 计数 + rejected 后 `failed>0 && nothing` 才设 `loadError`（刷新先清空、单接口失败因仍有真实数据不误弹）。第 2 轮复验：`J.outageGlobal` PASS（globalEl=true，文案「学习数据暂时加载失败，请检查网络后重试。重试」），`J.statsError` 仍单卡错误不误弹，`J.outageRecover` 恢复清零。 |
| 2 | 中低（管理端出现 403 错误框 + console 错误） | **已修复·复验 PASS** | `web/src/Admin.vue:67` + `web/src/P14Admin.vue` | 第 1 轮：`editor_wf`（content_editor）登录落 `/admin` 后底部出现 `<p role=alert data-testid="p14admin-error">仅管理员/审核员可查看聚合分析。</p>`，console `403 .../api/v1/p14/admin/analytics`；curl 实测 editor_wf GET 该接口 → 403 `{code:40380}`，reviewer/admin → 200。根因：Admin.vue 对所有 staff 挂载 P14Admin，P14Admin `onMounted` 不看 role 就请求。修复：`<P14Admin v-if="identity && ['admin','reviewer'].includes(identity.role)" …>`（后端鉴权不变）。第 2 轮复验：`H.editorP14` PASS（errorBox=false）、`H.editor.clean` PASS（无 console 错误）、`H.reviewerP14` PASS（box 682px）、`H.role.editor`/`H.role.admin`/`H.role.reviewer` 全 PASS。 |
| 3 | 低（UI 打磨：对比度略低于 WCAG AA） | **已修复·复验 PASS** | `web/src/design.css` | 第 1 轮：`.wf-eyebrow`（#507d61 on 页面底色，11px 大写）4.42:1 < 4.5:1；`.wf-muted` 页面底文约 4.50:1 压线（`K.contrastAll` PARTIAL）。修复：`--wf-muted` 改 `#596d61`，`.wf-eyebrow` 改用 `--wf-primary-strong`（#3f6650）。第 2 轮复验：`K.contrastAll` PASS（eyebrow 6.09、muted-on-card 5.55、body-text 5.20、ghost-btn 6.51，全部 ≥4.5:1）。 |

### 5.2 UI 打磨/设计取舍（主理人决定不修，保留 PARTIAL 说明）

| 项 | 级别 | 说明 |
|---|---|---|
| 场景详情模态打开时覆盖页头助手入口 | 低（设计取舍） | `G.detailAssistantReach` PARTIAL：`[assistant-open]` 仍存在但被 `aria-modal` 遮罩覆盖不可点；模态期间不提供助手入口。若产品需要可在模态内加入口（二期）。 |
| 关闭详情后助手不保留刚看搭配上下文 | 低（设计取舍） | `G.detailWordAfterClose` PARTIAL：关闭后助手上下文为「当前页面：场景库」，wordChip=0；场景练习视图/背词卡视图上下文正常（`G.contextScene`/`G.contextVocab` PASS）。 |

### 5.3 已知后端/阶段缺口（工程已声明，经我实测吻合，不属本轮 UI 缺陷）

- 口语仅文本评估：真实 `latest_evaluation` 为 `feedback_type:'text_only'`、发音分/音素分 `null`、`acoustic_evaluated:false`；UI 如实显示「发音未测/音素未测」+ 声明，不伪造分数、错误片段或英文改写（F.feedbackReal / F.gapNote PASS）。
- 词汇词库无搭配/词根词缀扩展数据（不在本轮 UI 范围）。
- P11–P14 旧页面视觉统一留待第二阶段：页面有明确 `legacy-visual-note` 提示；本轮对旧功能只做加载冒烟 + P16 CRUD + 管理端权限/闭环，未做旧页面 768/390 响应式核验。
- 无真实大模型调用：`P11_AI_MODE=mock`，助手 `coach_mode=mock`/`source` 真实显示（mock / cache），degraded/disabled 状态通过 `page.route` 模拟验证 UI 行为。
- 无真实设备/Android 回归（不在本轮范围）。

---

## 6. 未测项与原因

| 未测项 | 原因 | 已做的替代验证 |
|---|---|---|
| E.audio 单词真实发声（TTS 音频输出） | headless 浏览器无音频设备/输出，无法听检 | `vocab-speak` 点击无 pageerror、无 TTS 错误提示（E.speak PASS）；截图见背词三视口 |
| F.audio 口语真实语音播放 / 声学评估 | headless 无音频设备；后端本身仅 text_only，无真实声学评估 | 播放按钮点击无异常（F.playNoError PASS）；`pronunciation_score/phoneme_score null` 显示「未测」诚实标签与 gap note（F.feedbackReal/F.gapNote PASS） |
| 真实麦克风 / SpeechRecognition 识别 | 无真实麦克风与权限环境 | 模拟不可用/拒绝：显示「麦克风/语音识别权限被拒绝，请改用文字输入。」且不改写输入框（F.micHonest PASS） |
| 管理端审核/发布 UI 按钮点击流（提交审核→通过/退回→发布→回滚→下架逐按钮 + 版本/审计展示） | 本轮范围为 UI 重设计；用 API 最小闭环覆盖权限与状态机；逐按钮 UI 流需多角色交替操作 | API 闭环（H.adminPermCreate/H.adminPermPublish/H.adminLifecycle/H.adminUnpublish 4 条 PASS）+ 三角色管理端落地（非 admin 无新建/无账号角色、P14 不再 403）+ 管理端页面核心按钮/列表/搜索渲染核验 |
| P11–P16 旧功能内部全量业务回归 | 旧功能视觉与行为留待第二阶段；仅需验证入口保留与不破坏 | 6 入口全部打开、关键接口 200、P16 笔记/例句增改删实测、旧页面无错误 |
| 真实模型调用 / degraded、disabled 的真实服务端状态 | 隔离环境 `P11_AI_MODE=mock`，无付费模型 | `page.route` 模拟响应验证 UI 展示与文案（标注为模拟） |
| 真实跨设备同步 / 真实 Android 客户端 / 后端与 Android 自身回归 | 不在本轮授权与范围 | 隔离环境内 `/sync/status`、`/sync/pull` 驱动的首页/我的同步计数与 API 交叉核对（C.sync、I.*） |
| 单词/口语真实音频素材、P12 离线资源缓存与音视频播放 | 属旧功能，未在本轮范围 | 仅 P12 入口加载 `/p12/learn/scenes` 200 与无错误 |

---

## 7. 工程师自测不可直接采信声明

- 工程师自测结论（如 207/207 smoke 通过、npm test 5/5、build pass）**未被直接采信**；本报告所有 PASS/FAIL/PARTIAL/NOT TESTED 均来自我独立编写的 `web/tests/ui-redesign-p1.e2e.mjs` 在隔离环境的真实运行。
- 我的脚本与工程师 smoke（`.workbuddy/preview-ui-p1/smoke.cjs`）**无代码复用**：独立的 manifest 严格匹配重实现（`expectedPhotoMatch`）、独立的 API 交叉核对（`/statistics/dashboard`、`/scene-practice`、`/sync/status`、`/p14/*` 等）、独立的 `page.route` 故障注入与并发/幂等验证、独立的焦点/对比度/减少动效计算、独立截图目录 `outputs/ui-redesign-p1/qa-screenshots/`（不覆盖工程师 `screenshots/`）。
- 独立结果与工程师自测存在差异且发现了其 smoke 未覆盖的问题：2 个源码缺陷（全局 `loadError` 死代码、editor 管理端 403 错误框）+ 对比度低于 AA；修复后我的全量 284 项中 FAIL=0。工程师声称的数字不作为验收依据，本报告的 284 项断言、日志与 48 张截图可复现。
- 第 2 轮修复不是只看工程师说明：我重新核对了 `web/src/store.ts`（汇总 7 个 xxxError 计数 + rejected，且 `nothing && failed>0` 才提示）、`web/src/Admin.vue`（P14Admin `v-if` 仅 admin/reviewer）、`web/src/design.css`（`--wf-muted:#596d61`、eyebrow 用 `--wf-primary-strong`），独立复跑 `npm run build` 得到相同产物哈希（`index-D8DhbJH1.js` / `index-BQo54g5I.css`）后，在稳定预览上重跑全量。

---

## 8. 证据文件清单

| 证据 | 路径 | 说明 |
|---|---|---|
| 独立 E2E 脚本 | `web/tests/ui-redesign-p1.e2e.mjs` | 2359 行，ESM，未加入 package.json，不匹配 `*.test.mjs`；env：`WF_BASE/WF_API/WF_PASSWORD/WF_PLAYWRIGHT/CHROMIUM_PATH/WF_ONLY`；有 FAIL 退出码 1；每条断言行含 id/name/status/detail |
| 最终结果 JSON | `outputs/ui-redesign-p1/qa-results.json` | `summary={total:284,pass:280,fail:0,partial:2,notTested:2}`；`browser=159.0.8154.110`；`ranAt=2026-12-22T17:36:41.172Z`；284 条记录 |
| 截图（QA 独立） | `outputs/ui-redesign-p1/qa-screenshots/`（48 张 PNG） | `1440-*`（25 张：home/-full、me、scenes/-full、scene-detail、scenes-search-coffee、practice-result、fresh-checkin-after、vocab-intro/reveal/done、speaking-lobby/feedback/mic-fallback、assistant/-response、legacy-p11/p12/p13-speaking/p14/p16、isoA-home、outage-503）；`768-*`（11 张：home/-full、me、scenes/-full、scene-detail、assistant、vocab-card/example/reveal、speaking-lobby/feedback）；`390-*`（12 张，同 768 结构） |
| 工程师自测截图（未覆盖） | `outputs/ui-redesign-p1/screenshots/`（39 张） | 保留原样 |
| 运行日志 | `.workbuddy/preview-ui-p1/run-full-final.log`（最终全量 284）；`run-full-round2.log`（修复后首轮全量 281）；`run-HIJK.log`（第 1 轮缺陷证据）；`run-HIJK2.log`、`run-I3.log`、`rerun-DEFG.log`（分段复跑）；`run-full-round1.log`（构建冲突作废轮，仅留档） | 中文在 Git Bash 终端可能显示为乱码，文件内为 UTF-8；`qa-results.json` 为权威 |
| 隔离环境 | `.workbuddy/preview-ui-p1/wordflow.db`（+wal/shm）、`p12_data/`、`p13_data/`、`p14_data/`、`seed.py`、`seed-summary.json`、`qa-backend.log`、`preview.log` | 仅隔离库；含 QA 新建账号与已下架临时场景（offline） |
| 辅助探针（非交付） | `.workbuddy/preview-ui-p1/qa-probe*.mjs`、`qa-admin-flow.mjs`（管理端闭环 API 探针，已并入主脚本 H 段）、`qa-summarize*.cjs`（统计脚本） | 记录用 |
| 报告 | `docs/acceptance/ui-redesign-p1/test-report.md` | 本文件 |

> 说明：QA 未修改任何生产源码；git 状态中 78 M / 16 D / 171 ?? 为分支既有改动，HEAD 仍为 `a5cc316`，无新 commit。`web/dist` 为构建产物（工程师修复后重建；我独立 `npm run build` 复跑得到相同哈希）。

---

## 9. 轮次与修复记录（最多 2 轮）

1. **第 1 轮（分段实测 A–K）**：
   - D/E/F/G 首跑 160 项：155 PASS / 1 FAIL / 2 PARTIAL（FAIL 为脚本对 `source=cache` 断言过窄，自修）；
   - H/I/J/K 首跑 71 项：65 PASS / 4 FAIL / 1 PARTIAL / 1 NOT TESTED（4 FAIL = 2 源码缺陷 `H.editorP14`、`J.outageGlobal` + 2 脚本问题 `I.A.restore` 的练习体缺 UUID/`scene_key`、`homeReady` 误用于「我的」视图；脚本问题自修）；
   - K.contrastAll PARTIAL（对比度打磨）。
   - 立即通过 team-lead 向工程师提交缺陷报告（summary「发现 2 个源码缺陷」，截止当时含对比度打磨与模态 PARTIAL 说明）。
2. **工程师修复（01:28）**：`store.ts` 汇总真实失败计数设 `loadError`；`Admin.vue` 对 P14Admin 加 `v-if="identity && ['admin','reviewer'].includes(identity.role)"`；`design.css` 调整 `--wf-muted` 与 `.wf-eyebrow` 颜色；重建 dist（`index-D8DhbJH1.js` 444.11 kB / `index-BQo54g5I.css` 88.48 kB）。
3. **第 2 轮（修复后复验 + 最终全量）**：
   - 复核源码修改并确认预览 bundle 为最新；`WF_ONLY=I` 18/18 PASS；修复后全量首轮 281 项：276 PASS / 0 FAIL / 2 PARTIAL / 3 NOT TESTED（`H.editorP14`、`J.outageGlobal`、`K.contrastAll` 均转 PASS）；
   - 按主理人要求补充最小管理端权限/审核发布闭环（4 条断言，隔离库内建临时场景并下架）；最终全量 284 项：**280 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED**（PARTIAL=模态预期取舍 2 项；NOT TESTED=音频相关 2 项）；
   - 独立复跑 `npm test` 5/5；独立复跑 `npm run build` 成功且哈希一致。

---

## 10. QA 约束声明

- 未执行 `git reset / checkout / stash / clean / commit`；未修改任何生产源码（发现的源码缺陷只记录并回传 team-lead，由工程师修复）；未触碰真实环境数据库、Android 工程与后端代码；测试只连接隔离后端（8039/隔离 SQLite）与隔离预览（4199）。
- 报告与脚本不包含任何明文口令或 token；种子账号口令仅在本地命令环境变量中传入。
- 未测项均以 `NOT TESTED` 真实记录在 `qa-results.json`，无任何伪造 PASS。

# WordFlow AI · Web 端动效与视觉精细化（UI Polish Phase 3）验收报告

- 日期：2026-12-23
- 分支：`feat/web-ui-redesign-p1`（已提交到本地分支，未推送；不是主分支）
- 实施范围：`web/`（Vue 3 + TypeScript + Vite），共 12 个文件变动
- 明确未做：未改 `design.css` / `theme.css` / `legacy-skin.css`；未改 `package.json` 依赖；未改后端接口契约与数据模型；未改 Android 代码；未触发任何部署

> 说明：当前工作区另有并行任务产生的大量未提交改动（`app/`、`wordflow-backend/`、`docs/development/v1.8/` 等）。本报告只覆盖 Web UI Phase 3 的改动，未触碰、未提交这些并行改动。

## 1. 交付结论

| 项目 | 结果 |
| --- | --- |
| 新增样式系统 | `web/src/motion.css`（动效令牌、状态反馈、入场错峰、玻璃层、阴影层级、响应式/无障碍降级） |
| 新增浏览器验收脚本 | `web/tests/ui-polish-p3.e2e.mjs`（48 项检查，覆盖 1440/768/390 与 reduced-motion） |
| 单元测试 | `npm test` 7 文件 28 用例全部通过 |
| 构建 | `npm run build` 通过：`dist/assets/index-C3Jvv2F8.css` 140,029 B / `index-Ds4Ipr7t.js` 448,821 B |
| Phase 3 浏览器实测 | 48 / 48 PASS（真实隔离后端 + Chromium 159 无头） |
| Phase 1 全量回归 | 280 PASS / 0 FAIL / 2 PARTIAL（音频、场景详情打开时助手上下文）/ 2 NOT TESTED（真实语音、真实模型），与改动前基线逐项一致 |
| Phase 2 Legacy 回归 | 118 / 119 PASS；唯一 FAIL 为旧脚本 `QA-A3` 的 `design.css` 修改时间门槛（该文件在 20:25 提交 `6257211` 中已更新，早于本轮；本轮未修改该文件） |
| 跨模块集成回归 | `integration-e2e.mjs` 19 / 19 PASS |
| 可交互预览 | http://127.0.0.1:4199/login （隔离后端 `127.0.0.1:8039`，测试账号 `student_wf` / `Wordflow#2026`） |
| 实测性质 | **全部为真实浏览器实测截图**，不是静态设计稿；本轮**无 Android 实测**（未改 Android） |

## 2. 可同步的设计规范（Web 与 Android 共用）

### 2.1 色彩层次（沿用既有锁定主色，仅补充层级令牌）

| 令牌 | 值 | 用法 |
| --- | --- | --- |
| 背景画布 | `#F7F8F2` + 两层径向微渐变（绿 10% / 暖橙 10%） | 页面环境层，避免大面积纯平 |
| 主色 / 深主色 | `#507D61` / `#3F6650`，渐变 `#558468 → #507D61 → #3F6650` | 主按钮、英雄卡、选中导航文字 |
| 浅绿 / 浅绿底 | `#E8F2E8` / `#EEF6EC` | 选中导航背景、软按钮、气泡 |
| 强调色 | `#E7A66B`（深 `#D98F4E`） | 签到、进度、倒计时细线 |
| 文本 | 主 `#20372A` / 次 `#5B6F62` / 弱 `#7D8E82`（沿用原值） | 不新增低对比文字色 |
| 毛玻璃 | `rgba(255,255,255,.88)` + `blur(14–20px) saturate(1.25)` | 侧边导航、底部导航、助手头部/面板、Toast |

说明：所有既有对比度探测点（导航选中项、主按钮、小标题等）保持原 `background-color` / `color` 不变，仅叠加渐变或阴影，因此既有对比度检查全部维持通过。

### 2.2 阴影、圆角、间距

- 阴影令牌：`--wf-shadow-0`（1px 2px 4%）、`--wf-shadow-1`（既有）、`--wf-shadow-2`（悬停）、`--wf-shadow-3`（浮层/Toast）、`--wf-shadow-primary`（主按钮投影）；卡片叠加 1px 顶部内高光。
- 圆角：卡片保持既有 16–24px；新增 `--wf-r-xs: 10px` 仅用于小控件内部；不改变任何既有圆角令牌。
- 间距：沿用既有 4/8/12/16/20/24/32 阶梯，仅体感微调（见 `motion.css`），不改变页面主结构。
- 默认状态计算值保持不变：`.wf-card` 仍为白底 + `#E2E9DF` 描边，主按钮仍为 `#507D61`。

### 2.3 动效令牌

| 令牌 | 值 | 场景 |
| --- | --- | --- |
| `--wf-dur-press` | `110ms` | 点击瞬间缩放（即时反馈） |
| `--wf-dur-fast` | `200ms` | hover / 状态色 / 导航指示条 / 按钮过渡 |
| `--wf-dur` | `240ms` | 页面切换、列表错峰入场、气泡入场 |
| `--wf-dur-slow` | `300ms` | 助手/侧栏抽屉、单词揭示 |
| `--wf-ease` | `cubic-bezier(.22,.61,.36,1)` | 通用缓动 |
| `--wf-ease-out` | `cubic-bezier(.16,1,.3,1)` | 入场、浮起 |
| `--wf-ease-spring` | `cubic-bezier(.34,1.45,.64,1)` | 指示条、对勾、正确选项回弹 |

- 所有交互过渡 200–300ms；按压反馈 110ms 即时响应。
- 入场动画刻意从 `opacity: .35` 起步而不是 0，避免内容在慢设备上长时间“不可见”，同时不触发旧脚本的 `opacity === 0` 可见性判定。
- 列表错峰步进 24ms、上限 96ms，仅动画 `transform/opacity`，避免整页重排。
- 常驻无限动画首页仅 1 个（进度条流光），`prefers-reduced-motion: reduce` 下全部关闭。

### 2.4 Android 同步建议（本轮未落地 Android，仅规范）

- 颜色：`colors.xml` 补 `wf_surface_glass`（`#E6FCFDF9` 语义）、`wf_primary_deep`（`#2F5240`）、`wf_accent_strong`（`#D98F4E`）。
- 圆角：卡片 20dp、按钮 14dp、选项 16dp、导航指示 999dp。
- 阴影：`elevation` 0/1/3/6dp 对应 `--wf-shadow-0..3`；主按钮改用 `clipToOutline` + 1dp 顶部高光。
- 动效：按压 `scale 0.97` + `110ms`；展开/抽屉 `300ms` `FastOutSlowInInterpolator`（对应 `--wf-ease-out`）；列表入场 `RecyclerView` item `alpha .35→1 + translationY 8dp + 240ms`，系统“移除动画”开启时跳过。

## 3. 参考组件库与选型表（2026-12-23 实际访问）

| 参考站点 | 参考组件 | 采用方式（Vue/CSS 原创实现，未复制源码、未购买订阅） | 项目落点 |
| --- | --- | --- | --- |
| React Bits https://reactbits.dev/ 与 Vue Bits https://vue-bits.dev/ | Spotlight Card / Animated List / Blur Text / Count Up | 鼠标聚光用 CSS 径向遮罩；列表错峰用 CSS `wf-rise-in`；数字滚动已有 `CountUp.vue`；单词揭示用 `wf-blur-reveal` | `ui/SpotlightCard.vue`、`ui/CountUp.vue`、`motion.css` 第 7 节 |
| Aceternity UI https://ui.aceternity.com/components | Bento Grid / Card Spotlight / Background Gradient | 场景库两/三列 Bento 用 Grid 实现；首页英雄区与环境背景用多层径向渐变；聚光卡沿用现有实现 | `ScenesView.vue`、`HomeView.vue`、`motion.css` 第 1 节 |
| Motion Primitives https://motion-primitives.com/ | Animated Group / Text Morph / Progressive Blur | 页面切换 `blur(3px) + translateY(10px) → none`；错峰入场；答案/词条模糊揭示 | `motion.css` `.wf-page-enter-*`、`.wf-blur-reveal`、`.wf-answer-reveal` |
| Cult UI https://www.cult-ui.com/ | Expandable / SidePanel / DirectionAwareTabs | 场景详情侧滑面板、折叠详情段、legacy 工具页方向感切换（Phase 1/2 已实现，本轮补玻璃层与入场） | `ui/SidePanel.vue`、`ScenesView.vue`、`motion.css` 第 6 节 |
| Animate UI https://animate-ui.com/ | Dialog / Tabs / Progress / Toast / Bottom Navigation / Ripple Button | 助手与弹窗 mask 模糊淡入；进度条流光；Toast 倒计时细线；底部导航玻璃 + 顶部指示条；全局注册 `v-ripple` 修复此前未解析的指令 | `main.ts`、`Learner.vue`、`AssistantPanel.vue`、`motion.css`、`ui/ripple.ts` |
| Libraries.dev https://libraries.dev/introduction | Orb / Beam / Gooey | 仅保留口语状态球 `Orb` 并增强状态过渡；**未采用 Beam/Gooey**（全屏 GPU 特效与性能目标冲突） | `ui/StateOrb.vue`、`motion.css` `.wf-orb-core` |
| Motion for Vue https://motion.dev/docs/vue | 声明式动画 API | **未安装**：为满足“不新增依赖、不引外链”的回归门禁，采用 CSS 变量 + Vue `<Transition>` 原生实现；后续如需弹簧拖拽手势可单独评估 | `motion.css`、`Learner.vue` |

许可证结论：以上官网均提供免费/开源组件展示；本次没有拷贝或再分发任何源码文件，全部为按设计模式原创编写的 Vue/CSS，无付费订阅。

## 4. 逐页改动

- **首页**：环境双层径向渐变；快捷搜索聚焦时图标变色放大；英雄卡新增内高光与径向高光；签到按钮/刷新按钮在请求期间展示 `is-busy` 旋转指示；签到成功 Toast 增加毛玻璃与 3.6s 倒计时细线；指标卡 hover 上浮与阴影层级；列表错峰入场。
- **学堂与场景库**：分类胶囊选中态渐变与投影、按压回弹；场景卡 hover 上浮 4px、封面图片 420ms 放大、底部渐变压暗；详情内容段依次入场；保存到云端时显示内联旋转指示。
- **单词学习**：大词条切换时 280ms 模糊入场；选项 hover 微浮、正确项 `wf-pop` 回弹、错误项 `wf-shake` 轻抖；进度条流光；开始/下一题/重来按钮 loading 态；`v-ripple` 按压水波恢复生效。
- **AI 口语陪练**：状态球过渡；录音按钮 `is-recording` 麦克风脉冲 + 暖橙渐变；创建会话/发送按钮 loading；历史卡片禁用态内联旋转；会话气泡入场与品牌浅绿渐变；助手/侧栏玻璃层。
- **智能助手**：桌面侧栏与移动底部抽屉保留原逻辑，新增毛玻璃背板与头部吸顶模糊、快捷问题按压反馈、加载/失败卡片入场、清空确认按钮 loading。
- **我的内容 / 统计**：工具项 hover 图标放大 + 箭头位移；指标/记录/同步卡片层级；刷新按钮旋转指示；日期格 hover 与今日环、已签到圆点回弹。
- **登录与其它既有页（AI 写作/阅读/真题/模拟/语法/设置等）**：登录主按钮渐变与 loading 指示、输入框 focus 环；legacy 工具页通过全局 `.wf-btn` 状态增强获得一致的 hover/press/loading，既有 `legacy-skin.css` 数值不变；管理端未改动。

## 5. 修改文件清单（仅本阶段）

新增：
- `web/src/motion.css`
- `web/tests/ui-polish-p3.e2e.mjs`
- `docs/acceptance/ui-polish-p3/report.md`（本报告）
- `outputs/ui-polish-p3/`（results.json、p1/p2 回归日志、18 张截图）

修改：
- `web/src/main.ts`：引入 `motion.css`；全局注册 `ripple` 指令（修复各视图 `v-ripple` 之前未解析）
- `web/src/Learner.vue`：底部导航增加 `v-ripple`
- `web/src/App.vue`：登录按钮 `is-busy` 类绑定
- `web/src/views/HomeView.vue`：签到/刷新按钮 loading 与图标旋转
- `web/src/views/ScenesView.vue`：保存状态内联 loading 类
- `web/src/views/WordStudyView.vue`：词条 key 触发入场动画；刷新词书/开始/重来/下一题 loading 与图标旋转
- `web/src/views/SpeakingView.vue`：刷新/创建会话/发送 loading；录音状态类
- `web/src/views/AssistantPanel.vue`：刷新历史/清空/取消 loading 类
- `web/src/views/MeView.vue`：两处刷新按钮 loading 与旋转
- `web/src/views/LegacyToolsView.vue`：练习记录刷新 loading 与旋转

未改动：`design.css`、`theme.css`、`legacy-skin.css`、`package.json`、`store.ts`、`ui/*.vue` 与后端/Android 代码。

## 6. 测试与验证证据

### 6.1 静态与单元验证

- `cd web; npm test` → 7 files / 28 tests passed
- `cd web; npm run build` → 通过，产物见上表
- `web/tests/ui-polish-p3.e2e.mjs` 内静态检查：依赖未变（仅 `vue`）、无外链 CDN/字体/脚本、动效令牌齐全、reduced-motion 与 `@supports not` 回退存在、三个锁定 CSS 未被本轮修改

### 6.2 浏览器实测（Chromium 159，隔离后端 8039，预览 4199）

| 套件 | 结果 | 证据 |
| --- | --- | --- |
| Phase 3 新增（1440/768/390 + reduced-motion） | 48 / 48 PASS | `outputs/ui-polish-p3/results.json` |
| Phase 1 全量 UI 回归 | 280 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED（与基线一致） | `outputs/ui-polish-p3/p1-rerun.log`、`outputs/ui-redesign-p1/qa-results.json` |
| Phase 2 Legacy QA | 118 / 119 PASS（仅旧 `QA-A3` mtime 门槛 FAIL，属既有提交，非本轮引入） | `outputs/ui-polish-p3/p2-qa-rerun.log` |
| 跨模块集成 | 19 / 19 PASS | 终端运行记录 |

Phase 3 覆盖项：三档视口无横向溢出与导航形态切换、环境渐变/玻璃层生效、首页常驻无限动画 = 1、按钮/导航 200ms 过渡与缓动曲线、卡片内高光/阴影层级、`v-ripple` 实际挂载、导航 hover 背景变化、主按钮 hover 浮起/按压缩放至 0.97、请求延迟下 `is-busy` 旋转指示、签到 Toast 倒计时细线、场景卡 hover 上浮、词条 280ms 模糊入场、选项作答 `wf-pop/wf-shake`、口语状态球会话、桌面助手右侧停靠玻璃面、助手加载到响应流程、移动端底部抽屉贴合视口、reduced-motion 下过渡/动画 ≤ 0.05ms 且无位移、全程 0 pageerror/console.error/HTTP≥400。

时序说明：Phase 1 / Phase 2 / 集成回归在最终构建之前执行；其后仅把封面缩放过渡 420ms→300ms、页面退场 160ms→200ms 两处时长收紧到 200–300ms 区间，功能逻辑与选择器未变，并重新执行了 `npm test`（28/28）、`npm run build` 与 Phase 3 E2E（48/48）。

### 6.3 真实运行截图（浏览器实测）

桌面 1440（首页签到后、场景库、背词、口语、助手）：

![1440 首页](../../../outputs/ui-polish-p3/screenshots/1440-home-after-checkin.png)
![1440 场景库](../../../outputs/ui-polish-p3/screenshots/1440-scenes.png)
![1440 背词作答](../../../outputs/ui-polish-p3/screenshots/1440-vocab-card.png)
![1440 口语会话](../../../outputs/ui-polish-p3/screenshots/1440-speaking-session.png)
![1440 助手响应](../../../outputs/ui-polish-p3/screenshots/1440-assistant-response.png)

移动 390（首页、背词、口语、助手抽屉）与平板 768（首页、背词、口语、助手）：

![390 首页](../../../outputs/ui-polish-p3/screenshots/390-home.png)
![390 背词](../../../outputs/ui-polish-p3/screenshots/390-vocab.png)
![390 口语](../../../outputs/ui-polish-p3/screenshots/390-speaking.png)
![390 助手](../../../outputs/ui-polish-p3/screenshots/390-assistant.png)
![768 首页](../../../outputs/ui-polish-p3/screenshots/768-home.png)

全部 18 张截图位于 `outputs/ui-polish-p3/screenshots/`（含 reduced-motion 截图）。

## 7. 未完成项与如实说明

- **Android 未做本轮实测**：未改 Java/XML，仅在 §2.4 给出可同步规范；Android 现有“下拉整页搜索/签到卡”等改动不在本报告范围。
- **真实语音播放/声学评分未验证**：无头 Chromium 无音频设备，沿用 Phase 1 的 `NOT TESTED` 结论；口语流程仅验证 UI 状态与真实后端 mock 对话。
- **真实大模型未验证**：隔离后端以 `P11_AI_MODE=mock` 运行，验证的是加载/响应/错误链路与诚实状态，不代表真实模型质量。
- **管理端、会员、支付、广告**：未新增、未修改，符合不改契约要求。
- **Motion for Vue**：评估后未引入依赖，动效由 CSS + Vue Transition 实现（见 §3）。
- **并行改动与部署提示**：本阶段改动已提交到本地分支 `feat/web-ui-redesign-p1`，未推送、未执行部署。工作区并行任务在 20:50 重新构建并部署了本地 `web/dist`（当时产物 `index-Cu3wXH6A.css`，与本阶段 20:40 构建一致），因此线上 009 版本包含本次 Web 动效功能；其后的两处时长收紧产生最终本地产物 `index-C3Jvv2F8.css`（未由本阶段部署）。

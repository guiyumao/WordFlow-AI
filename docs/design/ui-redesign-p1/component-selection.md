# 参考组件清单（component-selection）

> 结论先行：**本次没有安装、引入、拷贝或改写任何第三方组件库的源码、样式或素材**。仅在真实 Chrome 中打开各官网组件页、保存实拍截图到 `outputs/ui-redesign-p1/reference/`（16 张，由 `reference/capture.mjs` 生成），观察交互气质后用仓库内原生 Vue 3.5 + TypeScript + 自写 CSS（`web/src/design.css`、`web/src/ui/*`）重新实现。所有图标为原创 inline SVG（`AppIcon.vue`），不加载外部字体/图标/图片 CDN。
>
> 许可证列为本目录核对时点的公开信息：Vue Bits、React Bits、Motion Primitives、Cult UI、Animate UI 取自对应 GitHub 仓库 LICENSE 文件；Aceternity UI 官网仅声明免费组件可用于任意 React/Next.js 项目、Blocks/Templates 为付费，未见统一 OSI 许可；Libraries.dev 官网 FAQ 明确九个库为 MIT 且 npm 免费，Pro/Studio 为付费自定义，三个端侧模型商用需 Pro/Business。无论许可证宽松与否，本仓库均未复制其代码或素材，因此不构成对其许可条款的依赖。

| 参考库 | 官网 URL | 参考组件 / 页面 | 观察到的效果（据官网实拍） | 在 WordFlow 的采用方式（全部自写，不拷贝） | 许可证（核对时点） | 不拷贝结论 |
| --- | --- | --- | --- | --- | --- | --- |
| React Bits（React 原版） | https://reactbits.dev/ | Spotlight Card / Animated List / Blur Text / Count Up | 239 个免费组件；文本、列表、卡片聚光等交互演示；Pro 为 260 组件 + blocks + templates 的付费产品 | 仅作为 Vue Bits 官方移植的上游对照，实际采用同名 Vue 概念并以原生 Vue 重写 | `DavidHDev/react-bits` LICENSE.md：MIT + Commons Clause v1.0（Copyright 2026 David Haz；可用于应用/产品，不得单独出售、转授权或再分发组件/工具本身） | 未安装、未拷贝；未购买 Pro |
| Vue Bits | https://vue-bits.dev/components/spotlight-card | Spotlight Card | 柔和光斑跟随指针在卡片上移动，强调边缘与邻近卡片；参数含颜色/形状/强度/尺寸/柔度 | `ui/SpotlightCard.vue`：仅在 `(hover:hover) and (pointer:fine)` 且非 reduced-motion 时用 `pointermove` 写 `--wf-mx/--wf-my`，CSS `radial-gradient` 做柔光，不跟随触屏 | `DavidHDev/vue-bits` LICENSE.md：MIT + Commons Clause v1.0（Copyright 2025 David Haz；可用于应用/网站/产品，不得单独出售/再分发组件或移植版） | 未安装、未拷贝；仅参考「光斑跟随指针」的交互概念并自行以 CSS 变量实现 |
| Vue Bits | https://vue-bits.dev/components/animated-list | Animated List | 列表项依次淡入/上移，逐项错峰出现 | 首页/记录列表用普通 CSS 过渡与页面级 `<Transition name="wf-page">`，不做逐项错峰动画（保持列表可读与性能） | 同上（MIT + Commons Clause v1.0） | 未使用其实现 |
| Vue Bits | https://vue-bits.dev/text-animations/blur-text | Blur Text | 文本由模糊/位移逐词过渡到清晰 | 借「模糊上移 → 清晰」思路，用 `@keyframes wf-reveal-in`（220ms，`filter: blur(4px)` + `translateY(8px)`）实现答案揭晓 `.wf-answer-reveal`，不逐词拆字 | 同上 | 未拷贝；自写 keyframes 应用于答案揭晓卡 |
| Vue Bits | https://vue-bits.dev/text-animations/count-up | Count Up | 数字从起始值滚动到目标值，缓动收尾 | `ui/CountUp.vue`：`requestAnimationFrame` + ease-out cubic（560ms），终值写入 `aria-label`/`data-final`；reduced-motion 直接显示终值 | 同上 | 未拷贝；按相同「数字滚动」概念自写组件 |
| Aceternity UI | https://ui.aceternity.com/components/bento-grid | Bento Grid | 非对称栅格卡片（标题/描述/插图），主卡跨列突出 | 场景库 `.wf-bento` 采用 CSS Grid auto-flow dense：首张主卡跨 2 列 2 行，其余卡片按列填充；无 JS 布局库 | 官网标注 "Free for any React or Next.js project"；Bento Grid 等组件未见 all-access 标记；Blocks/Templates/All-Access 为付费（$169 起），未见统一开源许可证 | 未安装/未拷贝，未购买 All-Access；只用 CSS Grid 复现信息层级 |
| Aceternity UI | https://ui.aceternity.com/components/card-spotlight | Card Spotlight | 指针位置驱动的卡片描边/高光 | 与 Vue Bits spotlight 合并为同一 `.wf-spot` 方案（单一实现，无重复组件） | 同上 | 未拷贝 |
| Aceternity UI | https://ui.aceternity.com/components/background-gradient | Background Gradient | 背景渐变流动/渐变边框 | 仅用于登录页与品牌面板的静态线性渐变（无动画背景），避免学习端视觉噪音 | 同上 | 未拷贝；仅用 CSS `linear-gradient` |
| Motion Primitives | https://motion-primitives.com/docs/animated-group | Animated Group | 子元素成组错峰进入 | 页面级过渡一次完成，不引入分组动画库 | `ibelick/motion-primitives` LICENCE.md：MIT（Copyright 2024 ibelick） | 未安装/未拷贝（也未安装 `motion-v`） |
| Motion Primitives | https://motion-primitives.com/docs/text-morph | Text Morph | 文本形态平滑切换 | 未采用（会干扰单词学习与测试可读性） | MIT | 未使用 |
| Motion Primitives | https://motion-primitives.com/docs/progressive-blur | Progressive Blur | 滚动边缘渐进模糊遮罩 | 未采用（避免额外合成层；仅保留答案揭晓一处模糊过渡） | MIT | 未使用 |
| Cult UI | https://www.cult-ui.com/docs/components/expandable | Expandable | 卡片点击展开为详情面板 | 场景详情用 `ui/SidePanel.vue`（桌面右侧面板/移动底部抽屉，Teleport + Transition + 焦点陷阱 + Esc + 遮罩），非直接复制其交互 | `nolly-studio/cult-ui` LICENSE.md：MIT（Copyright 2023 Jordan-Gilliam）；站点另售 AI SDK Agents 模板，与本次所用组件无关 | 未拷贝；未购买 AI SDK Agents |
| Cult UI | https://www.cult-ui.com/docs/components/direction-aware-tabs | Direction Aware Tabs | 按切换方向决定滑入/滑出方向 | 退化为固定 `wf-page` 上移淡入淡出（方向不随导航方向改变），减少状态复杂度 | MIT | 未拷贝 |
| Animate UI | https://animate-ui.com/docs/vue/primitives/animate-ui/ripple-button | Ripple Button（Vue） | 点击位置产生 ripple 扩散并淡出，按压 `scale(.97)`（spring），reduced-motion 下静态淡入 | `ui/ripple.ts` 自定义指令 `v-ripple`：pointerdown 生成 `.wf-ripple` span，CSS `@keyframes wf-ripple` 480ms 扩散淡出；按压 `scale(.97)` 在按钮 CSS 内；reduced-motion 跳过 | `imskyleen/animate-ui` LICENSE.md：MIT + Commons Clause；README 明示可用于任意应用/网站/产品（含商用），不得出售或再分发组件本身；npm `@animate-ui/vue@2.4.7` license 指向 LICENSE.md | 未安装 `@animate-ui/vue`/`motion-v`，未拷贝；按相同交互概念自写指令与 keyframes |
| Libraries.dev | https://libraries.dev/orbs.html | Thinking Orbs | 多种「思考中」状态球，点阵/圆环呼吸与脉冲表达进行中状态 | `ui/StateOrb.vue` + `design.css` `.wf-orb`：纯 CSS 渐变球 + 圆环，`data-state=idle/recording/recognizing/scoring/speaking` 切换呼吸/脉冲/旋转/声波动画；状态来自口语页真实状态，reduced-motion 静态 | 官网 FAQ：九个库均 MIT、npm 免费（npm `thinking-orbs` license MIT）；Pro/Studio 为付费自定义；三个端侧模型商用需 Pro/Business（本次不用） | 未安装、未拷贝、未购买 Pro；自写球体与动画 |
| Libraries.dev | https://libraries.dev/beam.html | Border Beam | 沿边框行进的描边光束 | 未采用（学习端强调低噪音，且避免持续动画耗电） | 同上（npm `border-beam` license MIT） | 未使用 |
| Libraries.dev | https://libraries.dev/gooey.html | Gooey | 粘滞/融合的加载视觉 | 未采用（加载态统一为骨架屏 `.wf-skeleton` 与小型呼吸点 `.wf-orb-mini`） | 同上（npm `liquid-gooey` license MIT） | 未使用 |

> 补充（第二阶段，旧工具页视觉统一）：旧工具页顶部的「学习工具切换」胶囊导航与 P11–P16 各页子 tab（`learner-tabs` / `tabs` / `p12-stage-tabs` / `p16-sub`）的胶囊分段选中视觉，参考了 **Animate UI Tabs**（https://animate-ui.com/docs/components/tabs）与 **Cult UI DirectionAwareTabs**（https://www.cult-ui.com/docs/components/direction-aware-tabs）的分段胶囊/选中态切换设计；Web 端全部以自写 Vue 模板 + CSS `[aria-current="page"]` 实现（`web/src/legacy-skin.css` 的 `.wf-tool-switch` 与各组件 scoped 样式），**未安装 `@animate-ui/vue`、`motion-v` 或 cult-ui 包，未拷贝其源码/样式**，也未引入方向感知滑动动画（统一用轻量颜色/边框过渡，`prefers-reduced-motion` 下无过渡）。

## 其他外部资源

| 资源 | 位置 | 许可 / 归属 |
| --- | --- | --- |
| 场景授权照片 58 张 | `web/public/scene-photos/`（源：`app/src/main/assets/scene_photos/`） | Wikimedia Commons 各文件 CC 许可；逐文件作者、许可证、来源、修改说明见 `web/public/scene-photos/ATTRIBUTION.md` 与 `manifest.json` |
| 字体 | 无外部字体 | 系统字体栈（`--wf-font`） |
| 图标 | `web/src/ui/AppIcon.vue` | 原创 inline SVG 路径 |

## 复现参考截图

```bash
cd outputs/ui-redesign-p1/reference && node capture.mjs   # 需要本机 Playwright + Chrome，仅用于观察气质
```

截图文件：`vuebits-spotlight.png`、`vuebits-animated-list.png`、`vuebits-blur-text.png`、`vuebits-count-up.png`、`aceternity-bento.png`、`aceternity-card-spotlight.png`、`aceternity-bg-gradient.png`、`motion-animated-group.png`、`motion-text-morph.png`、`motion-progressive-blur.png`、`cult-expandable.png`、`cult-direction-tabs.png`、`animate-vue-ripple.png`、`libraries-orbs.png`、`libraries-beam.png`、`libraries-gooey.png`。

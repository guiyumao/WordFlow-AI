# 第二阶段界面重构 · 独立验收测试报告（P2）

- 验收角色：QA（Edward），独立于工程师自测，不修改生产源码
- 验收日期：2026-12-23
- 分支：`feat/web-ui-redesign-p1`（工作区含未提交改动，未做任何 git 写操作）
- 被验范围：旧工具页 P11–P14、P16 personal、records 的视觉统一（`legacy-skin.css` + 工具切换栏 + 「我的」入口），以及旧 E2E 导航适配
- 最终结论：**通过（无阻塞缺陷）**
  - 独立 QA 脚本：**119 / 119 PASS，0 FAIL，0 PARTIAL，0 NOT TESTED**
  - p1 全量回归：**284 条，280 PASS / 0 FAIL / 2 PARTIAL / 2 NOT TESTED**，与验收前基线逐条状态完全一致（0 条状态差异）
  - 运行时错误：`pageerror=0`、`console.error=0`、HTTP 4xx/5xx=0、失败请求=0（登录/刷新等无 401 重试噪声）

---

## 1. 环境与可复现命令

| 项 | 值 |
|---|---|
| 前端预览 | `http://127.0.0.1:4199`（读取 `web/dist`，未重启） |
| 后端预览 | `http://127.0.0.1:8039/api/v1`（FastAPI，隔离 SQLite `.workbuddy/preview-ui-p1/wordflow.db`；P11/P13/P14 mock 模式；数据目录 `.workbuddy/preview-ui-p1/{p12_data,p13_data,p14_data}`） |
| 健康检查 | `GET /api/v1/health` → `200`，`code:0`，`status:healthy`，`db_ok:true` |
| 构建产物 | `index-BBYuAX6b.js`（444,577 B，sha256 `80f2cd9c40d4…`）/ `index-D30NC9pt.css`（112,636 B，sha256 `1fac48cae17a…`） |
| 测试账号 | `student_wf`（学习端 UI）；`editor_wf` / `reviewer_wf`（仅用于 P12 隔离补种，走真实上传→审核→绑定→发布 API） |
| 浏览器 | Playwright + 本机 Chrome（`C:/Program Files/Google/Chrome/Application/chrome.exe`，headless） |
| 视口 | 1440×900、768×1024、390×844（含 `prefers-reduced-motion: reduce` 会话） |

复现命令（工作目录 `C:/Users/wdx/AndroidStudioProjects/WordFlow-AI-P9`）：

```bash
# 静态/构建校验（QA 已独立执行）
cd web && npm test          # 5/5 pass
cd web && npm run build     # vue-tsc + vite build 成功，bundle 哈希与预览一致（BBYuAX6b / D30NC9pt）
node --check web/tests/ui-redesign-p2-qa.e2e.mjs

# 独立 QA 脚本（新增，119 项）
node web/tests/ui-redesign-p2-qa.e2e.mjs

# p1 全量回归（已被 QA 重跑，原始结果与截图已备份）
node web/tests/ui-redesign-p1.e2e.mjs
```

> 说明：`web/tests/ui-redesign-p2-qa.e2e.mjs` 为本次 QA 独立编写，不依赖工程师的 `ui-redesign-p2.e2e.mjs`。脚本内 UPLOAD/P12 补种通过隔离后端 8039 的真实 P12 HTTP API 写入 `.workbuddy/preview-ui-p1/p12_data`；运行时仅在隔离库中为 `student_wf` 生成了一次 P11 今日计划（快捷预算 5 分钟，作为真实功能验证）和 1 个 P12 已发布 QA 场景。

---

## 2. 静态 / 构建审查结果（任务 1、5、6）

| 检查 | 结果 | 证据摘要 |
|---|---|---|
| `web/package.json` 无新增依赖 | PASS | `dependencies={vue@3.5.24}`，`devDependencies={@types/node@24.10.1,@vitejs/plugin-vue@6.0.2,typescript@5.9.3,vite@7.2.2,vue-tsc@3.1.3}`；仅移除 `prepare:baseline` 相关旧脚本（p1 遗留改动，mtime 12-20） |
| 无外部 CDN / 外部字体 / 第三方动画库 | PASS | 扫描 `web/index.html` + `web/src/**/*.{vue,ts,css,mjs}` 共 41 个文件；除 w3 SVG 命名空间与许可证 URL 字符串外无 `http(s)://` 资源引用，无 `@import url(http…)` |
| `design.css` / `theme.css` 未被 P2 改动 | PASS | mtime：`design.css=2026-12-22T17:28:13Z`、`theme.css=2026-12-22T14:08:04Z`，均早于 P2 开始时间（`legacy-skin.css=2026-12-23T00:34:12Z`）；`theme.css` 的 git diff 仅 +319 行（p1 追加的 entrance/兼容块），无 P2 新增大面积旧色值 |
| `legacy-skin.css` 作用域隔离 | PASS | 解析全部规则（去除注释/at-rule 声明行）：所有选择器均含 `.wf-legacy-skin`（含 `body:has(.wf-legacy-skin)` 一条，仅在旧工具页挂载时生效）；登录/管理端/助手/p1 新页面不受影响 |
| 旧色值残留（源码扫描） | PASS | `legacy-skin.css` 与 `P11/P12/P13/P14/P16.vue`、`LegacyToolsView.vue` 中无 `#1e5aa8/#163b65/#1d2a3a/#c9a227/#2659a5` 及旧蓝 `rgb(30,90,168)` 等硬编码 |
| 旧 E2E 脚本语法 | PASS | `p11-real-backend.mjs`、`p12-real-backend.mjs`、`p12-capture-stages.mjs`、`p13p14-real-backend.mjs`、`p15-web.mjs`、`ui-redesign-p1.e2e.mjs`、`admin-gate.mjs` 全部 `node --check` 通过 |
| `ui-redesign-p1.e2e.mjs` 未被 P2 改动 | PASS | mtime `2026-12-22T17:33:58Z`，早于 P2；与备份的原始 p1 结果一致（见第 5 节） |
| 独立构建与预览一致性 | PASS | QA 自行运行 `npm test`（5/5）与 `npm run build` 成功；`GET /` 返回的 `index-BBYuAX6b.js` / `index-D30NC9pt.css` 与 `web/dist/assets` 磁盘文件 sha256 一致（建后哈希未变化） |
| 静态令牌对比度（缺数据态） | PASS | 27 组源码令牌/色值对计算全部 ≥4.5；最低 P11 主按钮 `#fff on #507d61 = 4.72`、P11 tag ghost `5.10`、muted-on-bg `5.20`、P13 qnav 标记 `5.27` |

---

## 3. 视觉 / 令牌 / 非回归（任务 2）

浏览器真实渲染检查（1440 / 768 / 390）：

### 3.1 「我的」入口与文案
- 6 个入口全部存在且可点击：`tool-personal / tool-records / tool-p11 / tool-p12 / tool-p13 / tool-p14`（1440 高度均 ≥44px，实测 71.2px；390 下最小 71.2px）。
- 页内无「旧版界面」「留待第二阶段」残留文案（1440/768/390 均检查为 0）。
- 三档宽度无横向溢出（`scrollWidth <= innerWidth`）。

### 3.2 6 个工具页外壳与工具切换栏（1440 全量 + 768/390 回归）

| 工具 | 外层 h1 | 内部重复标题视觉隐藏 | 切换栏 6 按钮 / 当前项唯一 | 唯一可见 h1 | 卡片（白底/圆角/描边） | 主按钮/选中项主色 | 旧蓝/旧金计算色 | 对比度失败 | 溢出(1440/768/390) |
|---|---|---|---|---|---|---|---|---|---|
| P11 智能计划 | 智能计划 P11 | `display:none`（kicker/welcome） | 6 / 唯一 | 1 | `#fff` / 20px / `rgb(226,233,223)` | `rgb(80,125,97)` + 白字 | 0 | 0（29 节点，390 复测 101 节点 0 失败） | 无 |
| P12 语境媒体 | 语境媒体 P12 | 1×1 clip（存在且隐藏） | 6 / 唯一 | 1 | 同上 | 选中项同色 | 0 | 0（16 节点） | 无 |
| P13 考试读写 | 考试读写 P13 | 1×1 clip | 6 / 唯一 | 1 | 同上 | 选中项/主按钮同色 | 0 | 0（23 节点） | 无 |
| P14 学习分析 | 学习分析 P14 | 1×1 clip | 6 / 唯一 | 1 | 同上 | 主按钮同色 | 0 | 0（143 节点） | 无 |
| P16 句库笔记 | 句库与笔记 | 1×1 clip（内含 h2） | 6 / 唯一 | 1 | 同上 | —（当前态无主按钮） | 0 | 0（22 节点） | 无 |
| records 学习记录 | 学习记录 | 无内部标题（天然唯一） | 6 / 唯一 | 1 | `.wf-card` `#fff` / 24px / `rgb(226,233,223)` | — | 0 | 0（79 节点） | 无 |

- 令牌实测：旧工具页挂载时 `body` 背景 `rgb(247,248,242)`；字体族含 `"PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", system-ui…`；白卡描边 `rgb(226,233,223)`；主色/选中 tab/主按钮 `rgb(80,125,97)` 白字。
- 跨工具切换：P11 → 切换栏点 P13（h1 变为「考试读写 P13」，切换栏当前项唯一，P13 内 tab 当前项唯一=考试训练，P13 口语说明条可见）→ P16/records 均正常；`legacy-back` 返回「我的」正常（`QA-D1..D3`）。
- `legacy-p13-speaking-note` 仅在 P13 出现且可见。
- 390 触达尺寸（每工具均测）：底部导航可见（最小 52×74px）；工具切换按钮高 44px；页内 tab 按钮高 44px（P11/P13/P16 实测 44）；正文次要按钮最小高 44px（`legacy-back`，因 `.wf-legacy-skin button` 统一 44px），无 <36px 的小按钮。
- 390 下 P12 有数据时也无横向溢出（`QA-G-p12-mobile-data`，截图 `390-p12-with-data.png`）。

### 3.3 对比度（真实计算前景/背景，AA）
- 在 1440 对 6 个工具页做**全量可见文本节点扫描**（含主按钮、选中/未选中 tab、chip、muted、alert/success、P14 全部摘要/卡片、P16 表单/卡片、records 列表），390 下对 P11 复测；
- 计算考虑祖先背景叠加、元素 opacity、字号/字重的大字号阈值（≥24px 或 ≥18.66px 且 weight≥700 用 3:1，其余 4.5:1），跳过 `disabled` 控件；
- 结果：**0 失败**（P11 29、P12 16、P13 23、P14 143、P16 22、records 79、390-P11 101 个文本节点全部达标）。
- 当前隔离数据下未实际渲染的色组（P13 lookup/passage/qnav 标记、P14 热力格 lv0–lv4、P12 各色 chip、P16 danger/tag、alert/success、P11 tag）用源码真实色值做静态对比度计算，27 组全部 ≥4.5（见 `QA-A10` 与下表最低值）：

| 组 | 最低比值 |
|---|---|
| 主按钮 | 4.72（`#fff on #507d61`） |
| P14 热力格 lv0–lv4 | 最低 8.70（`#20372a on #BFDCC7`；其余 10.33–11.37；整体最低 11.37/10.33/11.10/10.34/8.70） |
| P13 lookup/passage/qnav | 最低 5.27（qnav 标记 `#8a5a20 on #fbf1e3`）；lookup 11.77、passage 12.79、qnav answered 5.67、qnav normal 8.22 |
| P12 chip/test/warn/masked/hint | 最低 5.27（chip test）；chip 5.67、chip warn 6.52、masked 12.79、hint 7.19 |
| P11 tag / ghost | 5.10（ghost `#596d61 on #f4f6f1`）；tag 5.98 |
| P16 tag/danger/rate | 最低 5.27（rate hard）；tag 6.51、danger 6.69、rate easy 5.67 |
| muted 文本 | 5.20（body bg）/ 5.55（白卡） |
| alert / success | 6.69（`#8c3a26 on #fbede8`）/ 5.67（`#3f6650 on #e8f2e8`） |

> 数值来自脚本动态计算与输出；未逐条硬编码，详见 `outputs/ui-redesign-p2/qa-results.json`。

### 3.4 prefers-reduced-motion: reduce
- `matchMedia` 命中为 true；`.wf-tool-switch-item`、`button`、`.box`、`.learner-tabs button` 的 computed `transition-duration / animation-duration` 全部 **0.01ms**（≤0.05ms），`transform: none`；无位移（`QA-F-reduced-motion`，截图 `1440-p11-reduced-motion.png`）。

### 3.5 运行时错误
- 全流程（4 个独立浏览器会话 + 旧选择器流程）聚合：`pageerror=0`、`console.error=0`、HTTP 4xx/5xx=0、`requestfailed=0`（`QA-I-runtime-errors`）。
- 未出现 401 重试噪声。

---

## 4. 功能回归（真实隔离后端，任务 3）

| 功能 | 结果 | 细节 |
|---|---|---|
| 登录 & 外壳 | PASS | `student_wf` 经 UI 登录 → `main.wf-shell` + `.wf-rail` 可见；退出后回到 `form.login-card`，`sessionStorage.wordflow.web.session` 已清空，`.wf-legacy-skin` 不再存在 |
| P11 今日计划/快捷预算 | PASS | 初始无计划态渲染正常（无 `.alert/[role=alert]`）；点「5 分钟」→ `POST /p11/plans/generate 200`，计划生成并有 7 条任务（截图 `1440-p11-functional.png`） |
| P11 4 个子 tab | PASS | 今日计划 / 薄弱项训练 / AI 学习教练 / 学习统计逐个切换：选中项正确、内容渲染、无告警；P11 API 全部 200（`QA-G-p11-tabs` / `QA-G-p11-api`） |
| P12 空态 + 离线面板 | PASS | `p12_data` 为空时显示「暂无已发布场景…」、无错误；点「离线资源」展开面板、再点收起均正常（截图 `1440-p12-empty.png`） |
| **P12 补种已发布场景** | PASS | 用 `docs/acceptance/P12/test-media/` 既有素材（`existing-licensed-wind_windsock.jpg` + `test-sentence-strong-wind.wav`），走真实 API：`POST /p12/admin/assets`（editor）→ `review approve`（reviewer）→ 创建场景 `qa-p2-p12-f0p5v`（4 阶段）→ 绑定图片×4 阶段 + 音频×1 → `submit` → `approve` → `publish`，状态 `published`；只写入隔离 `.workbuddy/preview-ui-p1/p12_data` |
| P12 有数据交互 | PASS | 刷新后场景卡出现（媒体 5 项/含测试素材 chip）；点击卡片：`p12-masked = "A ____ lifted the windsock at the airfield."`（**未泄漏** `strong wind`）、`p12-reveal` 未出现、4 阶段 tab 存在；填「强风」提交 → `POST …/answer 200`，揭晓完整句 `A strong wind lifted the windsock at the airfield.`，verdict「✓ 回答正确 · 标准答案：强风」，展示 2 张媒体卡，无错误（截图 `1440-p12-with-data.png` / `1440-p12-answered.png` / `390-p12-with-data.png`） |
| P13 6 个 tab | PASS | 考试训练/阅读训练/错题本/写作训练/口语训练/AI 候选题：逐一点击，`aria-current` 正确、区块渲染、无告警；写作 tab 加载真实写作题目与草稿框（`p13-draft`）；口语 tab 加载真实情景（3 个选项，含 sp-library）；AI tab 输入/文本框可见；P13 API 全部 200（13 次请求） |
| P13 只读交互 | PASS | 仅切 tab/加载表单，不写库；`legacy-p13-speaking-note` 可见 |
| P14 概览/空态 | PASS | `p14-error` 未出现、无 403；当前无事件 → 显示真实空态（`p14-empty`）且摘要区域仍渲染；筛选（切 30d → `/p14/stats/overview?...range=30d 200`）与「刷新数据」（200）均可用；19 次 `/p14/` 请求全部 200 |
| P16 personal（句库/笔记） | PASS | 入口打开即处于「句库笔记」子 tab；`/sentences`、`/notes` 各 2 次成功（当前空态，文案正常）；点「新增笔记」展开表单（词/词书 6 项/内容/词 ID/保存），取消后收起；无告警 |
| records 学习记录 | PASS | 场景练习记录列表真实加载（2 张卡片、27 条记录、同步区 9 条进度）；点「刷新」→ `/scene-practice 200`，无告警（截图 `1440-records.png`） |
| 助手入口 | PASS | 旧工具页（桌面 1440 的 records 页）点开助手面板成功，上下文显示「当前页面：我的 · 学习记录」，可关闭；390 下 P11 页也能打开助手（截图 `1440-records-assistant.png` / `390-p11-assistant.png`） |

> 说明：P13 当前隔离库无已发布阅读/试卷（`/p13/catalog.papers=[]`），因此 P13 阅读 tab 与错题本为空态（真实空态，无伪造）；未触发 P13 写作提交/口语发送等写操作。P14 当前事件库为空（`/p14/stats/overview.empty=true`），无热力格实例，未触发 P14 写事件。

---

## 5. p1 全量回归（任务 4）

- 已在启动前备份原始证据：
  - `outputs/ui-redesign-p2/qa-p1-original-results.json`（原 284 条）
  - `outputs/ui-redesign-p2/qa-p1-original-screenshots/`（48 张）
- 独立重跑 `node web/tests/ui-redesign-p1.e2e.mjs`（BASE 4199 / API 8039，完整全量，日志 `outputs/ui-redesign-p2/qa-p1-rerun.log`；重跑结果另存 `outputs/ui-redesign-p2/qa-p1-rerun-results.json`；`outputs/ui-redesign-p1/qa-results.json` 与 `qa-screenshots/` 已被 p1 脚本按原逻辑重写为最新版，原始文件保留在上述备份中）。
- 对比结果：

| 指标 | 原始（p1 阶段产出） | 本次 P2 期间重跑 | 差异 |
|---|---|---|---|
| Total | 284 | 284 | 0 |
| PASS | 280 | 280 | 0 |
| FAIL | 0 | 0 | 0 |
| PARTIAL | 2（`G.detailAssistantReach`、`G.detailWordAfterClose`） | 2（同前，原因为场景详情模态面板相关覆盖限制，非本阶段回归） | 逐条状态差异 0 |
| NOT TESTED | 2（`E.audio`、`F.audio`，headless 无音频输出） | 2（同前） | 0 |

- 额外独立跑了 `QA-H-old-e2e-flow`（旧选择器流程）：390 下 `bottom-nav-me → tool-p13 → p13-tab-reading → p13-reading` 渲染成功；1440 下 `rail-signout → form.login-card`、session 清除、无遗留 `.wf-legacy-skin`。

---

## 6. 旧 E2E 适配合理性（任务 5）

已阅读适配后的导航选择器（当前 DOM 均存在且实测成立）：

| 文件 | 位置 | 选择器 / 行为 | 当前 DOM 核验 |
|---|---|---|---|
| `web/tests/p11-real-backend.mjs` | L94–102 `openP11` | `main.wf-shell`（waitFor）→ `[data-testid="nav-me"]:visible, [data-testid="bottom-nav-me"]:visible` → `[data-testid="tool-p11"]` → `.p11 .learner-tabs` | PASS（Shell/Me 入口/工具页/子 tab 均存在；实测由 QA 脚本与 p1 回归双重覆盖） |
| `web/tests/p12-real-backend.mjs` | L247–257 `openP12`；L555 | 同上 + `[data-testid="tool-p12"]` → `.p12` → `[data-testid="p12-refresh"]` → `.p12-scene-card`；退出用 `[data-testid="rail-signout"]` | PASS（卡片与刷新按钮存在；有数据场景已由 QA 实测渲染） |
| `web/tests/p12-capture-stages.mjs` | L24–27 | `main.wf-shell` → `nav-me/bottom-nav-me` → `tool-p12` → `p12-refresh` → `p12-scene-p12-strong-wind` | PASS（`p12-refresh` / 场景卡 testid 约定与当前 `P12.vue` 一致；需真实 P12 数据时按原脚本前置 seed） |
| `web/tests/p13p14-real-backend.mjs` | L49–56 `openLegacy` | `main.wf-shell` → `nav-me/bottom-nav-me` → `[data-testid="tool-${tool}"]` → `[data-testid="p13"]/[data-testid="p14"]` | PASS（QA 实测 tool-p13/p14 → 页面渲染） |
| `web/tests/p15-web.mjs` | L53、L64–66 | `main.wf-shell`、`[data-testid="rail-signout"]`、`form.login-card`、`sessionStorage` | PASS（QA-H 实测：登录→退出→登录表单出现、session 清理） |

**未整脚本重跑清单（如实标注）**：`p11-real-backend.mjs`、`p12-real-backend.mjs`、`p12-capture-stages.mjs`、`p13p14-real-backend.mjs`、`p15-web.mjs` 按任务约定**不要求整脚本重跑**（各自依赖原始隔离数据/端口/账号或会改写业务数据）；本阶段仅完成 `node --check` 语法校验 + 选择器逐项对照 + 「登录→nav-me→tool-p13→P13 渲染 / 退出回登录」实测。

---

## 7. 缺陷与观察

- **阻塞/需修复缺陷：0 个。**
- 非阻塞观察（无功能/可访问性影响，供工程师知悉，不要求本阶段修复）：
  1. **P12 标题行按钮对齐**：`legacy-skin.css` 中 `.wf-legacy-skin .p12-head { justify-content: flex-end; }` 位于 `.wf-legacy-skin .between { justify-content: space-between; }` 之前且同特异性（0,2,0），后者胜出。内部标题 div 被视觉隐藏后，流内仅剩「离线资源」按钮，实际 computed `justify-content: space-between` → 按钮靠左显示（x=306，与卡片左缘对齐，高 44px）。截图 `1440-p12.png` / `1440-p12-with-data.png` 显示无重叠、无溢出，视觉可接受；如希望按钮靠右可调整规则顺序或特异性（留待后续，不阻塞）。
  2. **数据状态限制导致无法在页面渲染的对比度对象**：P13 阅读材料/试卷为空（papers=0）、P14 事件为空（no heat cells），故 P13 lookup/passage/qnav 与 P14 heatcell 5 级只在源码令牌层完成对比度验证（全部 ≥4.5），未做线下真实 DOM 采样；待有数据环境可补测。
  3. **P11 旧工具页的次要按钮 hover/focus 样式**：`legacy-back`、`assistant-open` 等壳层按钮位于 `.wf-legacy-skin` 内，会被 `.wf-legacy-skin button` 规则统一成 44px 白色描边样式（与 p1 原生成的 ghost/soft 外观略有差异，但尺寸/对比度/可达性均达标，视觉统一无破版）。

---

## 8. PARTIAL / NOT TESTED 清单

- 本阶段独立 QA 脚本（119 项）：**无 PARTIAL、无 NOT TESTED**。
- 以下为**范围外/环境限制未验证项**（如实标注，不计为失败）：
  1. 旧 real-backend 完整脚本（P11/P12/P13P14/P15）未整脚本重跑——见第 6 节。
  2. 真实音频输出与声学评估（headless 无音频设备；p1 基线 `E.audio` / `F.audio` 同为 NOT TESTED）。
  3. P13 阅读点词/批注 lookup/passage/qnav 的真实交互与 P14 热力图真实格子——隔离库无相应数据（仅做空态与静态令牌对比度验证）。
  4. P12 离线预取/取消/容量上限等离线缓存流程（仅验证面板展开/收起；未触发实际下载）。
  5. P11 AI 教练真实建议生成（仅进入 tab 并验证历史加载/无告警，未点击生成，避免写入 mock 建议历史）；P13 口语发送/写作提交/考试作答等写操作未触发。
  6. P14 写操作（生成报告、挑战完成、成就评估、FSRS 评分）未触发；仅概览/筛选/刷新只读验证。
  7. P16 personal 笔记保存/删除未触发（仅表单展开/取消）。
  8. 管理端 `/admin` 与登录页视觉未单独截图重跑；按任务边界属 p1 范围，本阶段通过 `legacy-skin.css` 作用域审计 + 登录页退出后无 `.wf-legacy-skin` 残留验证未受污染。

---

## 9. 与工程师自测的关系

- 工程师自测：`web/tests/ui-redesign-p2.e2e.mjs` 输出 `outputs/ui-redesign-p2/results.json`，89 项（88 PASS / 1 PARTIAL：`D.p12-scene-click`，原因「预览库无已发布 P12 场景」）。
- QA 独立复核未复用工程师脚本与结果，另写 `web/tests/ui-redesign-p2-qa.e2e.mjs`（119 项，全部 PASS）；并通过隔离后端真实 API 补种 1 个已发布 P12 场景（`qa-p2-p12-f0p5v`，含图片+音频 5 条绑定），完整覆盖了工程师标为 PARTIAL 的「P12 场景卡片点击 / 答题前隐藏 / 提交后揭晓」链路。工程师的 PARTIAL 项已由独立证据关闭。

---

## 10. 产物清单与证据路径

| 产物 | 路径 |
|---|---|
| 独立 QA 脚本 | `web/tests/ui-redesign-p2-qa.e2e.mjs` |
| 独立 QA 结果 JSON（119 项，含 summary） | `outputs/ui-redesign-p2/qa-results.json` |
| 独立 QA 运行日志 | `outputs/ui-redesign-p2/qa-run.log` |
| 独立 QA 截图（34 张，覆盖 1440/768/390 的 me、P11–P14、P16 personal、records、场景有数据态、P12 答题后、P13 写作/口语、P11 功能/教练/统计、助手、reduced-motion 等） | `outputs/ui-redesign-p2/qa-screenshots/` |
| p1 原始结果/截图备份（重跑前） | `outputs/ui-redesign-p2/qa-p1-original-results.json`、`qa-p1-original-screenshots/`（48 张） |
| p1 全量重跑日志/结果 | `outputs/ui-redesign-p2/qa-p1-rerun.log`、`qa-p1-rerun-results.json`（当前 `outputs/ui-redesign-p1/qa-results.json` 为最新重跑版，与 `qa-p1-rerun-results.json` 一致） |
| 本报告 | `docs/acceptance/ui-redesign-p2/test-report.md` |
| 隔离预览 P12 数据变更说明 | `.workbuddy/preview-ui-p1/p12_data/` 现有 1 个 QA 已发布场景 `qa-p2-p12-f0p5v`（+ 2 个 QA 资源 `qa-p2-f0p5v-img` / `qa-p2-f0p5v-wav`）；此前一次试运行数据已移至 `outputs/ui-redesign-p2/qa-artifacts/p12_data-prior-run/` |
| 辅助探针（可保留/可删） | `outputs/ui-redesign-p2/qa-probe-p12head.mjs` |

---

## 11. 约束遵从

- 未修改任何生产源码（仅新增 QA 脚本 `web/tests/ui-redesign-p2-qa.e2e.mjs`，写入 `outputs/ui-redesign-p2/` 与 `docs/acceptance/ui-redesign-p2/`）。
- 未执行任何 git 写操作；未触碰 Android、后端代码、真实数据库、主分支、云端或线上。
- 未输出密钥/口令/令牌；仅输出登录后界面计数与状态。
- 未重启 4199/8039 服务；仅按允许范围向隔离 `p12_data` 补种 QA 场景（通过真实 P12 API），以及在隔离 SQLite 为 `student_wf` 生成 1 次 P11 今日计划。

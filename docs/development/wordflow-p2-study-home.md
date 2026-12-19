# WordFlow P2：学习首页联调底稿

当前实现是功能联调版，不是下一轮视觉定稿。只调整 Web 学习端；保留 Android、后端契约、管理端流程和 FSRS。

- 首页：清楚的练习入口；同一个已登录页面内真实未完成的两轮练习可续做；刷新/退出不假装能够恢复。独立搜索、编辑推荐（非 AI 个性化）和本人历史。
- 场景：保留双语两轮、配图署名、答题前提示与答后讲解。完成后显示各轮独立判定和回执，可返回首页或查看云端记录。
- 记录：来自既有历史 API。区分加载、无记录、待同步、请求失败及本次失败前已读取的记录；联网重试沿用 P1 的幂等队列。复习统计单独显示，不将场景练习直接记为 FSRS。
- 桌面侧栏，窄屏三栏底部导航。没有新增付费模型、后台路由或业务接口。

## 本地验收

按 `web/README.md` 准备只监听 loopback 的 FastAPI 和 Vite，使用一个新的 SQLite 文件。先执行 Web 的 `npm test` 和 `npm run build`。安装 Python Playwright，准备 Chromium，然后运行 `web/tools/p2_study_home_smoke.py`。脚本要求设置 `P2_WEB_URL`、`P2_API_URL`、`P2_CHROMIUM`、`P2_SCREENSHOTS`，以及与启动后端一致的临时 `DATABASE_URL`（格式 `sqlite:////tmp/wordflow-p2-…`）。它验证真实空态、检索、两轮、第二轮回到首页续做、回执、首页记录、安卓协议读取、断连重试和 390px 布局；不是运行 Android APK 的验收。使用相应环境变量运行 P0/P1 浏览器回归脚本，可核对编辑发布、隔离和补传未退化。

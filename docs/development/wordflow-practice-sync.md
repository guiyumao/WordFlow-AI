# WordFlow：Web 与 Android 场景练习同步

## 用户操作

用同一个学习账号登录指向同一后台的 Web 和 Android。任一端完成两轮场景题，就创建一条共享记录。在 Web 的「最近场景练习」或 Android 场景页「记录 → 云端记录」查看另一端完成的练习。每条记录显示来源、练习时间和独立完成轮数；提示或查看答案不等于独立完成。

Web 无需配置外部模型。学习助手根据当前练习和已有学习统计提供填空提示、答后讲解及复习建议。答题前不从题库复述答案，无法处理的自由提问会明确提示支持的内容。它不是不限主题的生成式聊天。

## 同步边界

- Alembic 0009 增加独立的练习记录表。需先更新服务端（以及服务器的数据库迁移），再使用新 Web 和 Android。下载历史不改写 Room 的复习排程，也不凭空生成 FSRS 评分。Web 仍可查看原有安卓复习、词汇与签到汇总；这些旧模块在 Web 没有对应的写入流程。
- 数据按登录账号隔离。每次练习用稳定 UUID，网络重试不会产生第二条记录；修改已上传 UUID 的内容会返回 409。未联网的 Web 写入按账号存于当前浏览器，重连或再次登录补传；清除浏览器站点数据会删除未上传的记录。Android 在本机当前账号的 Room 中暂存，网络可用时补传。
- 「已发布」的 Web 内容仍由上一阶段审核发布，不会在本阶段自动替换 Android 的内置课程包。两端共享的是完成记录，不是所有页面、草稿或复习进度。
- 没有默认管理员，没有付费 AI，没有公网部署。正式测试使用可信 HTTPS 后端和隔离测试账号。

## 可重复验收

- Backend: 在临时 SQLite DB 上运行 `python -m unittest discover -s tests -p 'test_p[01]_*.py'`。关注 0004–0009 启动恢复、登录、同账号两种来源、跨账号隔离、重复提交、注销清除及 FSRS 不变。
- Web: 在 `web/` 执行 `npm ci && npm test && npm run build`，用真实的隔离后台在 loopback 启动 Vite 和 API。安装 Playwright，设置 `P1_WEB_URL`、`P1_API_URL`、`P1_CHROMIUM` 以及显式临时 SQLite `DATABASE_URL` 后运行 `python web/tools/p1_browser_smoke.py`。浏览器脚本的 Android 一侧是使用 Android 设备登录的 HTTP 客户端，不是运行中的 APK。
- Android: 使用 Java/XML。先跑 `./gradlew -PwordflowLexQA=true :app:testDebugUnitTest :app:assembleDebug`。另用测试机安装 QA 变体，在同一测试账号做双向互看、飞行模式补传、换账号隔离。JVM 编译或 Android 协议测试不能代替真机验收。

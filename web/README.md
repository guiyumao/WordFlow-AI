# WordFlow Web · 学习 / 内容管理工作台

需要 Node 22.12+、Python 3 和同一仓库中的 Android 内置教材。前后端均在回环地址运行；不会部署或购买服务。

1. 用主项目说明完成后端迁移，启动 FastAPI（默认 http://127.0.0.1:8001）。
2. 在 web 目录执行 npm ci，随后 npm run dev -- --port 5173。浏览器打开 http://127.0.0.1:5173/login。其他后端地址通过 WORDFLOW_BACKEND 指定。
3. 普通账号注册后为学习者。内容编辑、审核发布员和系统管理员角色由有权限的管理员在服务端分配；不要在浏览器配置凭据或管理员角色。
4. npm test 验证教材计数、挖空、分义配图和署名链接。npm run build 运行 vue-tsc 并生成 dist。dev/test/build 会从 Android 源文件生成 819 个词头、846 个搭配练习以及图片清单中的授权素材（P8 为 58 张，覆盖 50 个词头），保留词句和图片的原始署名；没有联网补素材。后续增加配图只需更新 Android 图片文件和清单，Web 导出会校验文件与清单一致，以及搭配、练习轮次、原句、JPEG 和署名。
5. 前端条件与失败回归：构建后在有 Playwright、Chromium 的测试环境执行 node tests/browser-smoke.mjs。可用 WORDFLOW_PLAYWRIGHT 指定 Playwright 模块，CHROMIUM_PATH 指定浏览器。此脚本用合成接口响应测试 390/1280px 页面、服务不可用和用户隔离；不代表 Android 真机/多设备同步验收。

学习台读取 /api/v1/scenes（只读已发布）、/statistics/dashboard 和 /sync/status。两轮网页场景练习仅存在于本页会话，不修改原有 FSRS、签到或复习计划。学生直接访问 /admin 返回无权限页面。管理员可依服务器角色草拟、提交、退回、审批、发布，选择历史版本回滚并查看审计；仅系统管理员可改他人角色。所有变更以真实接口响应为准。

身份令牌仅在页面内存中，刷新或关闭需重新登录；sessionStorage 仅保存本标签页的随机设备标识。开发代理可从服务器进程环境 WORDFLOW_WEB_CLIENT_TOKEN 获取共享客户端令牌，不在浏览器代码或 VITE_ 变量存储共享秘密。生产需要 HTTPS 同源反向代理提供 /api/ 和静态文件，非 API 路径回退到 index.html；Vite dev/preview 不是公网托管服务。

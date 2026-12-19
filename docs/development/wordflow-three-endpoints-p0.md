# WordFlow AI 三端开发 P0

基线：私有仓库 f22edec（Android 1.7.1/21）。本阶段增加 Web 学习端和独立的 Web 管理页面，沿用 FastAPI 身份体系，无 Android Java/XML 或 Room 改动。没有部署公网，也没有更改生产数据。

## 账号与入口

- Web 共用登录页 `/login`。普通账号到 `/learn`；编辑、审核、系统管理员到 `/admin`。账号和权限由 FastAPI 验证，普通账号绕过页面直接请求管理 API 也会得到 403。
- 编辑负责自己的草稿及提交，审核员独立审核、发布、回滚，系统管理员管理角色。普通注册总是学生；早期安装的管理员在迁移 0007 中保留。已有管理员可在后台授权；全新库由拥有数据库操作权限的人一次性运行现有账号提权工具，无默认账号或密码：
  `python -m tools.bootstrap_first_admin --username <已注册用户名> --reason <初始化理由>`。
- 审核工作流采用草稿、提交、退回/通过、发布。旧版内容在新稿未发布时仍可见。回滚写成新版本，不修改历史发布记录；版本和审计可查。
- Web 构建读取 Android 的精确数据，复制并验证 819 个词头、846 条搭配练习、46 张图片的内容与授权署名。内置练习只读；后台维护并发布新增/修订的动态内容。其线上发布目前仅接入 Web，**不会直接替换 Android APK 里的内置内容**。

## 环境与启动

建议使用 Python 3.12、Node 22 LTS。开发环境请使用新的可丢弃 SQLite 文件，切勿把下面命令指向生产库。

1. 从仓库根目录进入 `wordflow-backend`，创建并启用 Python 环境，安装 `requirements.txt`。显式设定 `DATABASE_URL=sqlite:///./wordflow_p0_dev.db`、`APP_ENV=development`、`LLM_WINDOWS_KEY=false`。本地不需要模型密钥；不做在线 AI 验证。
2. 运行 `python -m uvicorn app.main:app --host 127.0.0.1 --port 8001`。启动会运行 Alembic 迁移；审核相关的最近头是 0008。可从新库注册普通测试账号、按需初始化管理账号。
3. 另开终端在仓库根执行 `python3 web/tools/prepare-baseline.py`，再进入 `web` 运行 `npm ci && npm run dev`，打开 `http://127.0.0.1:5173/login`。默认 Vite 代理到 8001，若要改地址，在 Vite 进程设置 `WORDFLOW_BACKEND`。生成资源在 `web/public/baseline/`，不提交重复 JPG 或生成 JSON。
4. `npm run build` 生成前端静态产物。部署需 HTTPS、同源 SPA 回落和先匹配 `/api/v1/` 的反代。启用了服务端 `CLIENT_TOKEN_REQUIRED` 的部署仅由受控同源代理加配 `X-Client-Token`，绝不能写入 `VITE_*`、浏览器、本文件或仓库。Vite 的本地代理可由服务端进程变量 `WORDFLOW_WEB_CLIENT_TOKEN` 读取本地测试配置；不要把 Vite 开发服务暴露公网。

## 验收与限度

- 账号回归：原登录、刷新和同步端点保持兼容；普通用户不能升级自己；角色变更后以服务端最新权限为准。迁移测试使用临时 SQLite。未跑 PostgreSQL 生产验收。
- 现有 Android 同步协议发到服务器的个人记录，Web 可只读查看。网页两轮场景练习不会改变手机的 FSRS/评分，也不承诺将 Web 练习回写手机。双向 Web↔Android 的练习记录同步和 Android 下载发布内容不是本次交付。
- 浏览器联调脚本为 `web/tools/p0_browser_smoke.py`。只在本地 loopback 和全新测试库运行，需要 Playwright/Chromium；临时账号、草稿、发布与回滚不能对着真实库运行。
- 详细角色维护见 `wordflow-backend/docs/p0_account_roles.md`。并发、审核失败和回滚用例见后端测试。

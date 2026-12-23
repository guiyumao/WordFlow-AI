# WordFlow Web · 内容管理端

`web/` 的构建产物只服务内容管理与账号治理：草稿、提交、审核、发布、回滚与账号角色。学习功能在 Android 应用内，浏览器端不再提供学习入口，也不再打包任何内置教材资源。

## 启动

需要 Node 22.12+；端到端脚本另需 Python 3 与 Playwright/Chromium。

1. 按主项目说明完成后端迁移并用 SQLite 启动 FastAPI（默认 `http://127.0.0.1:8001`）。
2. 在 `web/` 执行 `npm ci`，再执行 `npm run dev -- --port 5173`；浏览器打开 `http://127.0.0.1:5173/login`。未登录访问 `/`、`/login` 或 `/admin` 都显示同一登录页；管理员访问这些路径会进入 `/admin`，`/learn` 也会重定向到 `/admin`。
3. 后端地址可用 `WORDFLOW_BACKEND` 指向别处；开发代理可用 `WORDFLOW_WEB_CLIENT_TOKEN` 从服务器进程环境注入共享客户端令牌。前端代码、`VITE_` 变量与构建产物均不保存任何网关地址或密钥。

## 角色

- `content_editor`：新建草稿、编辑自己的草稿、提交审核。
- `reviewer`：审核通过/退回、发布、回滚历史版本。
- `admin`：以上全部权限，并在“账号角色”中变更他人角色（不能改自己）。
- `student`：仅能登录，随后看到 `403 / 仅限内容管理` 拒绝页和退出按钮，Web 不提供学习界面。

注册接口仍恒为 `student`，管理成员由 `admin` 在“账号角色”中提权；首个 admin 走后端的 `tools/bootstrap_first_admin.py`。登录页不提供注册入口。身份令牌只保存在页面内存，刷新或关闭页面需重新登录；`sessionStorage` 仅保存本标签页的随机设备标识。

## 测试与构建

- `npm test`：运行 `node --test tests/*.test.mjs`，覆盖 `src/admin-gate.mjs` 的 4 角色 × 5 路径落地矩阵、非法角色及大小写/尾斜杠健壮性；不需要后端。
- `npm run build`：先 `vue-tsc --noEmit`，再生成 `dist/`；产物不含学习端 chunk 与 `baseline` 静态数据。
- `node tests/browser-smoke.mjs`：先构建，再用合成接口响应在 390/1280px 下检查登录页、拒绝页、管理端、`/learn` 重定向、登出、404 页、无横向溢出与无 `pageerror`。可用 `WORDFLOW_PLAYWRIGHT` 指定 Playwright 模块、`CHROMIUM_PATH` 指定浏览器。
- `python tools/p0_browser_smoke.py`（仓库根的虚拟环境）：真实后端 + 真实浏览器 E2E，需要新建的一次性 SQLite 数据库（`DATABASE_URL` 指向 `sqlite:///.../wordflow-*.db`），覆盖角色落地矩阵、内容发布全链路、revision 409、角色治理。云端数据后端下请按 T05 流程在 SQLite 通过后单独复跑核心链路。

生产部署需 HTTPS 同源反向代理同时提供 `/api/` 与静态文件，非 API 路径回退到 `index.html`；Vite dev/preview 不是公网托管服务。

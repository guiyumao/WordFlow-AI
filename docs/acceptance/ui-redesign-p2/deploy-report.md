# 线上部署与验证记录 · 2026-12-23

## 结论

- **部署成功**：CloudBase Run（上海区 `large-thrush-d8gil8soie2e28e0e`）服务 `wordflow-p9-api` 新版本 **`wordflow-p9-api-005`** 已上线，流量 100%，服务状态 `normal`，更新时刻 `2026-12-23 09:14:42`（北京时间）。
- **线上地址**：<https://wordflow-p9-api-369479-9-1567881047.sh.run.tcloudbase.com>
- **代码分支**：`feat/web-ui-redesign-p1`（基线 `a5cc316`；发布提交 `d49e8550113ea08dc743c93f88217d34e1bb64c8`，529 文件），已推送远端同名分支 `origin/feat/web-ui-redesign-p1`（核对远端 SHA 与本地一致）。
- **线上实际运行**：本轮 Web 全站重设计（`index-BBYuAX6b.js` / `index-D30NC9pt.css` + 58 张授权场景图）+ 当前 FastAPI 全量接口（含 P11/P12/P13/P14 与 P16 词汇/句库/笔记）；自研 Web 与 FastAPI 同容器同源发布。

## 打包与发布过程

1. 部署包：`outputs/ui-redesign-deploy/cloudrun`（166 个文件，约 10.27 MB）：`Dockerfile`、`cloud_main.py`、`requirements.txt`、`alembic.ini`、`alembic/`、`app/`、`web/`；已清除 `__pycache__`/`.pyc`；不含 `.env`、数据库、日志、探针脚本或测试。
2. 相对 P10 快照的入口修正（`wordflow-backend/deploy/cloudbase/` 同步修改）：
   - `cloud_main.py`：新增 `/scene-photos` 静态目录挂载（`public, max-age=86400`）与 `/intro` 页面入口；`/assets/*` 维持一年 immutable；`/`、`/login`、`/intro`、`/learn`、`/admin` 回退 `index.html`。
   - `Dockerfile`：创建并 chown 10001 用户可写的 `media/ p12_data/ p13_data/ p14_data/`，避免非 root 容器在首次访问 P12/P13/P14 时创建数据目录失败。
3. 发布前本地验证：
   - Web：`npm test` 5/5；`npm run build` 成功；`index-BBYuAX6b.js` 444,577 B（SHA-256 `80f2cd9c40d493a10585b33e61e98d57d34ca3082d6004036a3d6889653aca2c`）、`index-D30NC9pt.css` 112,636 B（SHA-256 `1fac48cae17ae8b3158b981a13d9e1e5009360873d4b92db9cb8c25858e6469b`）。
   - 后端：`.venv/Scripts/python.exe -m pytest tests -q` → 253 passed, 13 skipped（隔离 SQLite，未触碰生产库）。
   - 云端库结构（只读检查，经 `wordflow-backend/.env` 的 CloudBase 网关）：`alembic_version=0010` = 代码 head `0010`，期望 29 张表 / 实际 29 张表，指纹差异 0；**无需迁移，未执行任何 DDL**。
   - 本地以生产配置直接拉起部署包 `cloud_main:app` 验证启动通过（仅结构检查，无写操作）。
4. 发布命令：`tcb cloudrun deploy -e large-thrush-d8gil8soie2e28e0e -s wordflow-p9-api --source <cloudrun 包绝对路径> --port 8001 --min-num 1 --max-num 2 --force --wait`（灰度部署选择 No；**不传 `--env-params`**，线上 13 个运行变量原样保留）。
5. 过程记录：首次尝试（部署记录 004，BuildId 2620633491）镜像构建/推送成功，但容器启动即连接被拒；根因是打包清理脚本误删 `__init__.py`（含 `app/database/cloudbase/__init__.py`，导致 SQLAlchemy `postgresql.cloudbase` 方言未注册、入口 import 崩溃）。修正打包流程保留 `__init__.py` 后重新构建部署为 005，成功并全量切流。失败期间旧版本 003 持续 100% 服务，无数据写入、无库变更。

## 线上核对结果（发布后实测）

| 项目 | 请求 | 结果 |
| --- | --- | --- |
| 健康 | `GET /api/v1/health` | 200，`status=healthy`、`db_ok=true`、`app_version=1.3.0`（生产模式按加固约定仅返回最小字段） |
| 就绪 | `GET /api/v1/health/ready` | 200，`status=ready`、`db_ok=true` |
| 入口页 | `/`、`/login`、`/intro`、`/learn`、`/admin` | 均 200，返回新构建（`index-BBYuAX6b.js` / `index-D30NC9pt.css`） |
| 新构建 | `/assets/index-BBYuAX6b.js`、`/assets/index-D30NC9pt.css` | 200；`Cache-Control: public, max-age=31536000, immutable`；`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY` |
| 授权图与新构建 | `/scene-photos/manifest.json`、`/scene-photos/bakery_bread.jpg`、`/scene-photos/ATTRIBUTION.md` | 均 200；图片 174,607 B；`Cache-Control: public, max-age=86400` |
| 新接口已上线 | `/api/v1/vocab/packs`、`/api/v1/p13/speaking/scenarios`、`/api/v1/p14/stats/overview`、`/api/v1/p12/learn/scenes` | 未登录返回 401（路由存在；上线前为 404） |
| 既有接口 | `/api/v1/scenes`、`/api/v1/checkins`、`/api/v1/statistics/dashboard`、`/api/v1/sync/status` | 未登录返回 401（鉴权正常） |
| 公开元信息 | `/api/v1/p11/meta` | 200（规则版本等公开元信息） |
| 加固 | `/docs`、`/redoc`、`/openapi.json` | 均 404（生产关闭） |
| 浏览器渲染 | Playwright + Chrome headless 访问 `/login`（1440×900、390×844）与 `/intro`（1440×900） | **25/25 PASS**：200、标题、新主色按钮 `rgb(80,125,97)`、登录背景 `rgb(247,248,242)`、无横向溢出、无 `pageerror`、无 `console.error`、无 4xx/5xx 请求 |

浏览器验证证据：`outputs/ui-redesign-deploy/online-browser-check.json`；截图 `online-1440-login.png`、`online-390-login.png`、`online-1440-intro.png`。

## 配置与已知边界（如实标注）

- **保留的线上运行变量（仅列名称）**：`APP_ENV`、`CLOUDBASE_API_KEY`、`CLOUDBASE_AUTO_MIGRATE`、`DATABASE_URL`、`JWT_SECRET`、`LLM_API_KEY`、`LLM_BASE_URL`、`LLM_MODEL`、`LLM_PROVIDER`、`LLM_WINDOWS_KEY`、`PORT`、`SCENE_IMAGE_GENERATE`、`SERVER_INSTANCE_ID`。服务配置仍为 0.5C / 1GB、1–2 实例、端口 8001。
- **未做生产登录态端到端**：未使用生产管理员/用户账号，也未在生产库创建测试账号；线上验证限于匿名只读请求与登录/引导页渲染。已登录后的学习端/管理端交互依据本地隔离环境 QA（p1 284 项、p2 119 项）与后端/前端单测，不冒充线上实测。
- **AI 模式**：线上未设置 `P11_AI_MODE`/`P13_AI_MODE`/`P14_AI_MODE`，沿用默认 `mock`；P11 `real` 在当前构建中被代码拒绝，前端会按 `source` 如实显示规则/离线来源，不伪造真实大模型输出。既有 DeepSeek 配置（`LLM_*`）继续服务原有 AI 功能。
- **P12/P13/P14 数据**：使用容器内 `p12_data/`、`p13_data/`、`p14_data/`（已保证非 root 可写）；为实例本地临时数据，不跨实例共享、重启丢失；账号、学习记录、FSRS、词库、句库/笔记仍走 CloudBase PostgreSQL（0010，不随容器重启丢失）。
- **未验证/未部署**：Android 包未构建、未安装、未上架；README/文档中的历史 P9–P16 交付物（APK、CloudBase 迁移演练等）未在本轮重做。
- **回退说明**：旧在线版本 003 的启动结构检查按数据库 0009 编写，而云端库已是 0010（含 P16 两表），直接回退到 003 预计无法通过启动检查；如线上异常应优先前滚修复，不应在未评估数据影响前降级数据库。本次未执行回退、未改数据库、未重新部署其他服务（`pharma-ims`、`ai-lab-tunnel`、`teachhub-learn`、`zhixu-learn` 均未触碰）。

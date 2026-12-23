# P15 安全加固、性能、部署与发布验收（开发交付说明）

日期：2026-12-21　工程：`C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9`（无 Git 元数据）　App 版本：1.7.2（versionCode 23）

> 结论先行：**本阶段完成了可本地复现的安全加固、部署/停止脚本、隔离备份恢复与迁移演练、性能基线、Debug/Release(未签名) 构建与离线验收报告；当前不具备宣布正式发布的条件。** 正式发布被未签名 Release、Android 原生 P13/P14 与设备验证缺失、PG/CloudBase 及 HTTPS/反代未验证、依赖漏洞扫描和 PyMuPDF 许可证未决等阻断项阻止。详见 `../../acceptance/P15/report.html` 与 `release-gates.md`。

## 1. 实际接续状态

- 后端/Web 已实现到 P14（P13/P14 仅后端 + Web，Android 原生未实现），本阶段没有假设 P10–P14 全部完成。
- 当前本机 `wordflow-backend/.env` 指向 CloudBase 且配置了真实 LLM key；**本轮所有测试均显式覆盖为临时 SQLite/临时目录/空 key/mock AI，未连接 CloudBase、未调用付费模型、未修改真实用户数据、未推送代码**。
- 开发环境本机无 `git` 命令；无 Android 设备/模拟器连接（`adb devices` 为空）；无 PostgreSQL 服务与 `psql`。

## 2. 本轮代码/配置变更

| 文件 | 变更 | 目的 |
|---|---|---|
| `wordflow-backend/app/core/config.py` | 新增 `cors_allowed_origins`、`max_request_body_bytes=32MiB`、`rate_limit_enabled`、`rate_limit_per_minute=6000`、`auth_rate_limit_per_minute=600`、`rate_limit_window_sec`、`trust_proxy_headers=false`、`security_headers_enabled` | 环境化 CORS/限流/请求体上限 |
| `wordflow-backend/app/core/hardening.py`（新） | 生产配置校验 `production_config_issues()`、滑动窗口限流、可重放请求体上限 ASGI 中间件、安全响应头中间件 | 生产缺密钥/弱 JWT/空 client token/通配 CORS 拒绝启动；413/429/安全头 |
| `wordflow-backend/app/main.py` | 生产配置门禁；`APP_ENV=production` 时关闭 `/docs`、`/redoc`、`/openapi.json`；CORS 改为明确来源且 `allow_credentials=false`；注册三件中间件 | 收敛攻击面并保持老测试兼容（development 仍保留 docs/health 详细字段） |
| `wordflow-backend/app/api/v1/health.py` | production 下 `/health`、`/health/ready`、`/settings` 仅返回最小字段（不泄露模型/后端/驱动/环境） | 健康检查按环境收敛 |
| `wordflow-backend/.env.example` | 追加 P15 加固配置说明（无真实凭证） | 环境模板补全 |
| `app/src/main/AndroidManifest.xml` | `usesCleartextTraffic=false`、`allowBackup=false` | Release 禁止明文与系统备份 |
| `app/src/debug/AndroidManifest.xml`（新） | Debug 单独 overlay 允许明文 HTTP | 仅开发调试保留本机/局域网 HTTP |
| `wordflow-backend/requirements.lock.txt`（新） | `pip freeze` 的 48 行精确锁定（部署镜像建议使用） | 供应链可复现；`requirements.txt` 保留开发输入但仍有 14 项 `>=`（见风险） |
| `wordflow-backend/tests/test_p15_security.py`（新） | 7 个安全回归：生产配置拒绝/允许、CORS/安全头、请求体 413、限流 429、登出/刷新重放撤销、注销拒绝管理 API、生产 health 收敛 | 回归保护 |
| `tools/p15-deploy.ps1`、`tools/p15-stop.ps1`、`tools/p15-rollback.ps1`（新） | 显式 `-AppEnv` + `-EnvFile` 部署，配置检查、构建、健康等待、失败清理；停止只读 PID 文件并校验进程命令行归属，不按端口杀进程 | 可重复部署/安全停止 |
| `wordflow-backend/tools/p15_dr.py`（新） | 本地 SQLite + 文件目录在线备份、默认脱敏会话/设备/日志表、manifest/SHA256/计数/FK/索引；恢复与校验；拒绝覆盖非空目标 | 隔离灾备/回滚 |
| `wordflow-backend/tools/p15_e2e.py`、`p15_migration_drill.py`、`p15_perf.py`、`p15_dep_audit.py`（新） | 隔离生产模式 API 验收、迁移失败恢复演练、性能基线、依赖/许可证盘点 | 可复跑证据 |
| `web/tests/p15-web.mjs`（新） | Chromium 真实浏览器：桌面/390px、离线提示、弱网延迟、注销 sessionStorage 清理、缓存头观察、console/pageerror | Web 验收 |

未修改任何数据库表结构（DDL）或迁移脚本；P13/P14 仍使用其原有 JSON/SQLite 独立目录。

## 3. 部署/停止脚本用法

```powershell
# 1) 复制无凭证模板并填入受控密钥（不要提交、不要写入文档/截图）
Copy-Item outputs\P15\env\p15.env.example D:\secure\wordflow-p15.env
# 2) 显式环境部署（本机/预发布；固定 127.0.0.1 监听，公网 HTTPS 由反代终止）
.\tools\p15-deploy.ps1 -AppEnv production -EnvFile D:\secure\wordflow-p15.env -BackendPort 8019 -WebPort 4173
# 3) 停止（只关闭 PID 文件记录且命令行匹配的本项目进程；不按端口杀）
.\tools\p15-stop.ps1
# 可选 -PidFile 指定其它记录文件
```

- 生产模式启动前检查：`JWT_SECRET>=32` 且非占位、`CLIENT_TOKEN` 非空且 `CLIENT_TOKEN_REQUIRED=true`、`CORS_ALLOWED_ORIGINS` 非空且无 `*`、请求体上限/限流 >0；失败退出不启动服务。
- 脚本只把 `-EnvFile` 的键值注入子进程环境，不打印值；若端口被占用直接报错，不终止占用者。
- 已实测（`docs/development/P15/deploy-test.log`、`stop-test.log`、`stop-guard-test.log`）：production 临时环境部署成功，Web 代理 `/api/v1/health` 200，未带 token 访问私有 API 401；停止后记录 PID 均退出且端口释放；指向无关进程的伪造 PID 文件被拒绝终止。

## 4. 备份、恢复、迁移与回滚

```powershell
# 隔离备份（默认清空 auth_sessions/user_devices/login_logs 等敏感表；不备份 .env/日志）
.\wordflow-backend\.venv\Scripts\python.exe wordflow-backend\tools\p15_dr.py backup `
  --db .\_p15_source.db --data-dir .\_p15_p13 --data-dir .\_p15_p14 --out outputs\P15\dr\backup
# 恢复到空目录并自动校验哈希/完整性/外键/行数
.\wordflow-backend\.venv\Scripts\python.exe wordflow-backend\tools\p15_dr.py restore --backup outputs\P15\dr\backup --target outputs\P15\dr\restore
```

- 实测：`docs/acceptance/P15/e2e-api-results.json`（P15-15：恢复后 users=2、auth_sessions=0（已脱敏）、FK 违规 0、索引 38=38、P13 私有试卷 owner 一致；用恢复副本启动可登录并读回 P14 事件与私有试卷）。
- 迁移演练 `p15_migration_drill.py`：临时 SQLite 从 head 降到 `0008` → 迁移前备份 → 注入同名视图使 `0009` 升级失败（rc=1，revision 仍 0008）→ 恢复备份（行数/版本一致）→ 正常升级到 `0009`；不存在的源库备份 rc=2 且不创建半成品目录。
- **回滚策略**：结构回滚优先“恢复到迁移前备份 + 重新部署上一版本应用”，不要依赖未演练的降级；`p15_migration_drill.py` 证明迁移前备份可恢复。当前 P15 未改 DDL；真实生产库迁移/CloudBase 备份仍需授权与隔离预发布环境验证。
- 生产备份加密、独立介质、保留频率与 KMS 权限**未实现/未验证**（`p15_dr.py` 明确标记 `encrypted=false`，仅隔离演练）。
- 账号注销：既有 `DELETE /api/v1/auth/account?purge_data=true` 撤销会话并清理既有学习表；**未级联清理 P13/P14 文件型数据**，列为残余风险 R-08。

## 5. 性能基线（2026-12-21，本机 Windows 11 / Python 3.12.3 / SQLite 3.50.4 / 20 逻辑核）

- 环境：隔离 `APP_ENV=production` 单 worker uvicorn + 本地 SQLite + 临时数据 + 假密钥 + mock AI；1 用户、100 条 P14 事件、1 份私有 P13 试卷；回环网络。
- API（`docs/development/P15/performance.json`）：health median 1.71ms/P95 2.08ms；p13 catalog 9.01/11.28ms；p13 papers 6.48/8.51ms；p14 overview(cached) 10.25/13.87ms；p14 reconcile 43.57/52.86ms；p13 attempts list 7.17/8.32ms；错误率均为 0。
- 服务启动就绪：2400 / 2301 / 2293 ms（3 次）。
- 数据规模（复跑 `tools/p14_benchmark.py`，`p14-storage-benchmark.json`）：1 万事件 30 天查询中位 170ms、对账 197ms；**10 万事件查询中位 2717ms、对账 2839ms**（缓存概览约 102ms），10 万事件查询偏慢列入 R-06；本轮未做优化前后对比（基线已建立，需后续优化时用同数据对比）。
- Web：生产构建总大小 310,453 B（gzip 约 97,833 B），JS 278.02 kB（gzip 91.33 kB）、CSS 31.73 kB（gzip 6.91 kB），无 sourcemap；真实 Chrome `no-cache` 响应头（R-05）。
- 未测：Android 冷/热启动、数据库首次就绪、滑动/卡顿、大词库分页、长时内存、图片缓存/解码、离线补传真实网络（无设备/模拟器），均记为 BLOCKED/NOT TESTED；不模拟这些数据。

## 6. 测试日志摘要

| 项目 | 命令/日志 | 结果 |
|---|---|---|
| FastAPI 全量（隔离 SQLite） | `pytest tests -q` `/docs/development/P15/pytest-full.log` | **245 passed, 13 skipped**（81.13s；含 7 个 P15 新测试；PG/云相关 skip 与未授权模型模式） |
| P15 隔离 API E2E | `tools/p15_e2e.py` `/docs/acceptance/P15/e2e-api-results.json` | 14/14 PASS（含生产门禁/docs 隐藏/health 收敛/并发幂等/重启/DR/日志扫描） |
| 迁移演练 | `tools/p15_migration_drill.py` `/docs/acceptance/P15/migration-results.json` | PASS（0008→失败→恢复→0009） |
| Web 单测/构建 | `npm test`、`npm run build` `web-test.log`/`web-build.log` | 5 passed；build 成功 |
| Web 浏览器 | `web/tests/p15-web.mjs` `web-browser-results.json` | Chrome 桌面/390px/离线/弱网/注销/console PASS；**静态缓存头 FAIL（no-cache）** |
| Android JVM/Build/Lint | `gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --offline`、`:app:lintDebug` `android-*.log` | BUILD SUCCESSFUL；Lint 0 error / 624 warning（HardcodedText 335、SetTextI18n 143、UnusedResources 50 等）；仅既有 Android 测试，无原生 P13/P14 |
| Android Instrumentation/真机 | `adb devices` 为空 | NOT TESTED / BLOCKED |
| PostgreSQL 隔离 | 无 `psql`/未设置 `WF_TEST_DATABASE_URL` | BLOCKED |
| 依赖漏洞 | pip-audit 未安装；npm audit 镜像 404 | NOT TESTED |
| 产物秘密扫描 | `secret-scan.json` | 检查 53 个文本文件/构建产物：真实 `.env` 密钥命中 0、明文密码模式命中 0 |

原始失败与修复：P15 开发中首次 P15 测试 `logout` 缺请求体返回 422 → 测试补 `{"all_devices": false}` 后通过；E2E 首次发现 P15-02 `/p14/events` 返回 `items` 结构、P15-04 审核员不能创建公共题（权限设计由 content_editor/admin 创建）→ 调整脚本使用正确结构与 content_editor/admin 双路径；部署脚本首次健康等待因 production `/health/ready` 需 `X-Client-Token` 且未创建 SQLite 父目录导致超时 → 补请求头与目录创建后通过。未通过删测试/降断言制造通过。

## 7. 依赖与许可证

- 详见 `dependency-audit.json` / `dep-audit.log`：Python 已装 49 包、Web node_modules 47 包；`requirements.txt` 14 项浮动 `>=`（已补 `requirements.lock.txt` 作为部署锁定）；npm 有 `package-lock.json`。
- 许可证需复核：`pymupdf 2.3`（metadata 标为 AGPL 3.0 / Artifex 商业双许可）、`pymupdf4llm`、`pymupdf_layout`（unknown）、`certifi`（MPL-2.0）、`colorama`（unknown）。PyMuPDF AGPL/商业授权未确认前不得声称许可证合规，列入发布阻断。
- 漏洞扫描未完成（无 pip-audit、npm 镜像 audit 404）；不得把“未扫描”表述为“无漏洞”。

## 8. 构建产物与校验

- `outputs/P15/apk/WordFlow-P15-debug.apk`（72,841,669 B，SHA256 `b9a5e0a8cf8ca4796bbd1593e0f5a5782a05b752d3ad302f190918e93235059a`，Android Debug 证书，仅开发；仅既有 Android v1.7.2 功能，不含原生 P13/P14）。
- `outputs/P15/apk/WordFlow-P15-release-unsigned.apk`（67,313,898 B，SHA256 `076b44d075370ef33aaeb3a2ea2fb8a5106cf98aedbb907aa3f82684335f0e8c`，R8 已开启但**未签名，无法安装为正式 Release**）。
- `outputs/P15/web-dist/`（与 `web/dist` 一致，`SHA256SUMS.txt` 提供逐文件 SHA256，无 `.map`）。
- `outputs/P15/release-manifest.json` 记录版本、包名、哈希、性能与发布阻断；`outputs/P15/SHA256SUMS.txt` 供 `certutil -hashfile`/`sha256sum -c` 核对。
- 清单核查 `android-manifest-check2.log`：Debug 明文 true（仅 Debug overlay），Release 明文 false、allowBackup false、无 debuggable、仅 MainActivity exported=true。

## 9. 使用与边界

- 本地正常开发仍可沿用 `Start-P10.cmd` 等旧脚本（本轮未改）；正式/预发布使用 `p15-deploy.ps1` 并显式传环境文件，不要使用本机含真实凭证的 `.env` 做验收。
- Android Debug APK 仅供本地开发安装；正式 Release 必须配置外部 keystore 重新签名、在真机/模拟器验证后替换本未签名包。
- 本机 C 盘空间紧张（曾低至 19MB），已清理 P15 临时目录与 `app/build/intermediates` 中间产物，APK 成品与校验文件保留；下次 Gradle 构建会重新生成缓存。
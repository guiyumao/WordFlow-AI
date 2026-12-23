# WordFlow AI P15 发布门禁表

状态只使用 `PASS / FAIL / BLOCKED / NOT TESTED`；每项附证据路径。通过范围均注明“本地隔离/静态检查”，不代表生产环境通过。

## Android

| 门禁项 | 状态 | 证据 |
|---|---|---|
| applicationId/版本号正确 | PASS | `app/build.gradle.kts`：`com.myapp.myapplication`、versionCode 23、versionName 1.7.2；`outputs/P15/release-manifest.json` |
| Room 升级真实验证 | NOT TESTED | 无连接设备/模拟器，未运行 Instrumentation；本轮未做 Room 迁移 |
| Release 构建与 R8 实测 | PASS（构建） | `docs/development/P15/android-build.log`：`:app:assembleRelease` R8 成功，产物 `outputs/P15/apk/WordFlow-P15-release-unsigned.apk` |
| Release 正式签名 | FAIL | `android-manifest-check.log` / `apksigner`：`DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`，未配置正式 keystore；Release 不可安装为正式包 |
| 网络、安全和权限静态检查 | PASS | `android-manifest-check2.log`：Release `usesCleartextTraffic=false`、`allowBackup=false`、无 `debuggable`、仅 `MainActivity exported=true`；Debug overlay 仅调试允许明文 |
| 账号切换、离线和通知场景真机复测 | BLOCKED | `adb devices` 为空；Android 原生 P13/P14 未实现，只有既有 v1.7.2 功能 |
| 安装、启动、登录、核心学习流程 | BLOCKED | 无设备/模拟器；Release 未签名；未产生新的 Android 运行截图 |
| SHA256 与构建产物一致 | PASS | `outputs/P15/SHA256SUMS.txt`、`release-manifest.json`；Debug/Release 哈希均从交付文件复算 |
| 冷/热启动、滑动、长时内存、离线补传性能 | NOT TESTED | 无设备/模拟器，未用模拟数据冒充 |

## Web

| 门禁项 | 状态 | 证据 |
|---|---|---|
| 生产构建通过 | PASS | `web-build.log`：`vue-tsc --noEmit && vite build` 成功；`web-test.log` 5 passed；`outputs/P15/web-dist` |
| 无开发默认账号、凭证或服务端密钥 | PASS | `secret-scan.json` 扫描 Web 产物与 P15 文本：真实 `.env` 密钥命中 0、明文密码模式 0；dist 无 `127.0.0.1/localhost` 硬编码 |
| 不依赖 localhost 后端 | PASS | 构建产物无 localhost/127.0.0.1 字符串（`web-spa-fallback.log` 记录扫描）；API 使用相对 `/api/v1`，由反代转发；本地预览代理仅验收用 |
| HTTPS / TLS 终止 | BLOCKED | 未提供证书/域名/反代环境；仅验证本地 HTTP preview |
| API 路由与静态资源回退 | PASS（本地 HTTP） | `web-spa-fallback.log`：`/`、`/login`、`/learn`、`/admin`、未知路由均返回 index（200）；代理 `/api/v1/health` 200、私有 API 无 token 401（`deploy-test.log`） |
| CORS | PASS（生产模式隔离） | E2E 测试：允许源返回精确 origin，恶意源无 ACAO；生产禁止 `*` 配置门禁通过 |
| 桌面与小屏幕布局 | PASS（Chrome） | `web-browser-results.json`：1366×768、390×844 无横向溢出；截图 `docs/acceptance/P15/screenshots/p15-web-*.png` |
| 离线/弱网与浏览器错误路径 | PASS（Chrome） | 离线登录提示并保留表单；1.8s 延迟显示“正在连接…”后成功；pageerror=0；离线请求产生预期网络 console error |
| 注销清理客户端缓存 | PASS（Web） | 注销后 `sessionStorage` 会话键为 null；Android 侧 BLOCKED（见 P15-11） |
| 静态资源缓存策略 | FAIL | `web-browser-results.json`：Vite preview 下 HTML 与 `/assets/index-*.js` 均 `Cache-Control: no-cache`，未配置 immutable/长缓存；需生产反代/CDN |
| 目标浏览器覆盖 | PARTIAL/NOT TESTED | 仅 Chrome（系统 Chrome，Playwright headless）实测；Firefox/Safari 未测，无证据 |

## 后端与数据库

| 门禁项 | 状态 | 证据 |
|---|---|---|
| 生产配置校验通过 | PASS | `p15_e2e.py` P15-GATE：占位 JWT、空 CLIENT_TOKEN/required=false、通配 CORS 三种弱配置均拒绝启动；合法隔离 production 配置启动成功 |
| 身份认证和角色权限由服务端执行 | PASS（本地隔离） | `pytest-full.log` 245 passed；P15-01/03/04/05、P13/P14 既有鉴权测试；学生访问管理 API 403，编辑/管理员自审 403/40316 |
| 限流/请求体上限/安全头/错误日志 | PASS（进程内） | `test_p15_security.py` 7 passed；P15-06 413 不落半套题；P15-LOG 无测试密码/令牌/JWT；`threat-model.md` |
| 生产 docs/health 收敛 | PASS | P15-12：`/docs`、`/openapi.json` 404；health 仅 `app_version/db_ok/status` |
| 数据迁移、备份和恢复有证据 | PASS（隔离 SQLite） | P15-08 `migration-results.json`：0008 备份→注入失败→恢复一致→升级 0009；P15-15 恢复校验 users/FK/索引/所有权；真实 PG/CloudBase 迁移 **BLOCKED** |
| 数据库隔离与并发限制 | PASS（SQLite 本地）/ BLOCKED（PG/云） | P15-02 A/B 隔离，P15-07 4 线程重复 event_id 仅插入 1 次；无 PostgreSQL 服务，PG 隔离未测 |
| 线上管理端写入动作有审计记录 | PASS（代码与既有测试）/ NOT TESTED（线上） | P13/P14 store 审计记录与现有测试；未连接线上管理端验证真实审计落盘 |
| Health 不泄露敏感信息 | PASS（隔离 production） | P15-12 / `test_p15_security.py` |
| PostgreSQL 隔离全量测试 | BLOCKED | 本机无 `psql`/`pg_isready`，未设置 `WF_TEST_DATABASE_URL` |
| CloudBase/生产库备份恢复 | BLOCKED | 未授权访问/切换生产库；未运行真实云备份/恢复；`p15_dr.py` 仅本地 SQLite |
| 依赖漏洞扫描 | NOT TESTED | 无 `pip-audit`；npm audit 镜像返回 404；`dependency-audit.json` |
| 许可证合规 | FAIL/BLOCKED | PyMuPDF 为 AGPL 3.0/商业双许可，`pymupdf4llm`/`pymupdf_layout`/`colorama` 许可证未知，需法务/授权确认 |

## 最终发布判定

**不能宣布可正式发布。** 本地隔离范围内的后端/Web 安全加固、接口权限、灾备与迁移演练、Chrome 弱网/尺寸验证通过；正式发布仍被以下阻断项阻止：Release APK 未签名、无 Android 设备/原生 P13/P14 验证、PG/CloudBase 与 HTTPS/反代未验证、依赖漏洞扫描与 PyMuPDF 许可证未决。Android 运行时截图与 Instrumentation 因无设备未产出，不拿历史截图冒充。
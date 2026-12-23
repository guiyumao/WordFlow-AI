# WordFlow AI P15 威胁模型与风险登记

- 评估日期：2026-12-21
- 评估对象：当前工作区 `C:\Users\wdx\AndroidStudioProjects\WordFlow-AI-P9` 实际源码与构建产物（非 Git 仓库，无提交号）
- 边界：本地开发（`.env`，CloudBase/真实 LLM key 仅保留在本机且未读取输出）、隔离验收（临时 SQLite/目录 + 假密钥 + mock AI）、生产配置模拟（`APP_ENV=production`）。未授权访问/切换生产数据库、未公网部署、未迁移真实用户数据、未调用付费模型。

## 1. 资产与信任边界

| 资产 | 位置 | 信任边界 | 本轮检查 |
|---|---|---|---|
| 用户账号、密码哈希、会话 | 业务数据库 `users` / `auth_sessions` / `user_devices` | 仅后端可写 | scrypt 哈希；Bearer access JWT + 服务端 session 校验；refresh 轮换/重放撤销；跨设备撤销；账号注销撤销全部会话 |
| P13 考试/写作/口语/AI 候选 | `p13_data/*.json` | 后端按用户/角色判断 | 私有试卷仅 owner 可见；审核员/管理员不能审核自己提交内容；口语仅保存元数据不存音频字节 |
| P14 学习事件/报告/偏好 | `p14_data/events.sqlite` + JSON | 后端按 `user_id` 过滤 | 事件幂等、撤销、缓存重建、独立 SQL 对账；并发重复插入只计一次 |
| 词汇/复习/场景/AI 历史 | 业务数据库表 | 后端鉴权，客户端无授权权 | 角色依赖 `require_roles` 服务端执行；注销 purge 清理既有学习表 |
| 服务端密钥 | `wordflow-backend/.env`（仅本机） | 仅后端环境变量 | 不进入 Web 构建、APK、P15 报告/日志；P15 文档仅含模板占位值 |
| 静态前端 | `web/dist` -> `outputs/P15/web-dist` | 公开静态资源 | 扫描 P15 产物/文档与 Web 产物：真实 `.env` 密钥命中 0 |
| Android 客户端 | `outputs/P15/apk/*` | 用户设备 | Debug 允许明文（仅开发）；Release 禁止明文、`allowBackup=false`、仅 MainActivity exported、无可调试标记 |

## 2. 威胁、控制与结论

| 类别 | 威胁场景 | 现有/新增控制 | 状态与证据 |
|---|---|---|---|
| 认证与会话 | 弱口令、暴力登录、Token 重放、刷新复用、过期 Token | scrypt、密码强度、按用户名失败计数、access JWT 校验 iss/exp/kind/signature + session 撤销、refresh 轮换复用撤销全 session、`logout all_devices`；生产要求 JWT>=32 非占位、CLIENT_TOKEN 非空且 required | PASS 本地隔离：`test_p15_security.py`、`test_session_boundaries.py`、P15-01/05；真实 HTTPS/代理头未验证 |
| 客户端共享令牌 | CLIENT_TOKEN 为空导致私有 API 静默裸奔 | `client_token_state` + 生产配置门禁拒绝空 token/required=false | PASS：P15-GATE；本地 development 可为空（文档警示） |
| 角色与越权 | 学生访问管理 API、编辑自审、A/B 越权 | 服务端 `require_roles`、资源 owner 校验、自审返回 40316 | PASS：P15-03/04/02、P13-09 既有测试 |
| CORS/CSRF | 任意源跨域携带凭据 | 明确来源列表（生产禁止 `*`），`allow_credentials=False`，白名单方法与头 | PASS：P15-02 单测 + E2E；生产模板仅允许显式 https 源 |
| 请求体/上传 | 超大请求、超大导入、路径穿越、损坏/重复文件、半套题 | 全局 ASGI 请求体上限 32MiB 可配（超限 413），P13 导入上限 8MiB、重复/损坏拒绝且不保存半成品，文件名不用于落盘路径 | PASS：P15-06、P13-01/07 既有测试；ZIP 压缩炸弹未单独构造（格式仅 JSON/PDF/DOCX，DOCX 恶意/图片炸弹风险仍需专用扫描） |
| XSS | 用户草稿/解析渲染脚本 | 前端 Vue 默认转义；API JSON；安全头 CSP `default-src 'none'`（docs 除外）与 `nosniff` | PASS 代码审查 + 安全头测试；未做专门 XSS 模糊测试 |
| SQL 注入 | 查询拼接 | SQLAlchemy 参数化；P14 sqlite 使用绑定参数；P15 DR 表名来自 `sqlite_master` 白名单枚举 | PASS 代码审查 + 既有测试 |
| 命令注入/SSRF | 导入/链接抓取、模型地址 | 导入不执行外部命令；LLM base URL 仅服务端配置且不支持任意用户 URL 抓取；P13/P14 mock；未调用真实模型 | PASS 代码审查；真实模型/搜索外联未启用 |
| 限流与滥用 | 登录爆破、枚举、AI 长提示/刷调用 | 进程内滑动窗口（全局 6000/min、认证 600/min 默认，生产模板 600/60），429 + `Retry-After`；P11 已有 AI 频率/预算；P14 预算 0；请求体上限 | PASS 本地单测/E2E；枚举响应（注册重名 409）未统一为模糊提示，属残余风险；多实例需网关/Redis 统一限流 |
| 敏感错误/日志 | 堆栈、连接串、密钥、密码、个人数据泄露 | 通用 500 仅返回 request_id；业务错误统一 JSON；日志记录 method/path/status/duration/request_id；生产 health/ready/settings 收敛字段；docs/openapi 生产关闭；E2E 日志扫描无测试密码/令牌/JWT | PASS：P15-12、P15-LOG；真实历史日志未全量清洗 |
| AI Prompt Injection/输出质量 | 恶意原文诱导、非法结构、改写公共答案、付费滥用 | P13/P14 校验结构/目标词/证据/唯一性，低可信进待审核，不改公共答案；真实模式无授权拒绝付费调用；超时/429/无效结构已有 mock 单测 | PASS 本地模拟（`test_p11.py`、`test_p13.py`、`test_p14.py`、P15-10）；真实供应商 429/超时未请求 |
| 备份/导出 | 备份含会话/设备/日志或未加密 | `p15_dr.py` 默认清空 auth_sessions/user_devices/login_logs/llm_usage 并生成 manifest/SHA256/表计数/FK/索引；恢复校验哈希、完整性、FK、行数 | PASS 隔离演练（P15-08/15）；本地备份未加密，生产需 OS/KMS 加密与独立介质（依赖运营配置） |
| Android 网络与组件 | 明文流量、备份泄露、导出组件、调试证书 | Release manifest `usesCleartextTraffic=false`、`allowBackup=false`、仅 MainActivity exported、R8 开启；Debug 独立 overlay 允许本地 HTTP；Release 未签名 | PASS 清单核查；Release 未配置正式签名（发布阻断） |
| Web 供应链/缓存 | 产物含服务端变量、sourcemap、缺缓存头 | Vite 仅暴露 `VITE_*`；dist 无 `.map`、无密钥命中；浏览器实测 Chrome 桌面/390px/弱网/离线 | 秘密扫描 PASS；Vite preview 资产 `Cache-Control: no-cache` => 缓存门禁 FAIL，需生产反代/CDN 配置 |
| 依赖与许可证 | 浮动版本、已知 CVE、AGPL | 生成 `requirements.lock.txt`（48 行）与依赖/许可证清单；npm lock 存在 | 漏洞扫描 NOT TESTED（pip-audit 未装、镜像 npm audit 404）；PyMuPDF 双许可 AGPL/商业需法务确认；`requirements.txt` 仍为 `>=` 开发输入，部署需用 lock |
| 业务边界/测试痕迹 | 假管理员、默认账号、QA 数据进入产物 | 源码角色由数据库 role 决定；P15 隔离数据只落被清理的 `_p15_*` 与合成 QA DR 备份，不进入 APK/Web；模板无可用凭证 | PASS 产物扫描；发布前需删除/隔离合成 DR 证据目录（不含真实用户） |

## 3. 风险登记（残余风险）

| ID | 级别 | 风险 | 发布影响 | 处置建议/负责人 |
|---|---|---|---|---|
| R-01 | 高 | Release APK 未配置正式签名，且无连接 Android 设备/模拟器完成安装升级、登录、学习与 Performance 验证 | 阻止正式发布 | 提供正式 keystore（不入库），签名后真机/模拟器执行 P15-13、Room 升级、冷/热启动、滑动、长时内存、离线补传 |
| R-02 | 高 | Android 原生 P13 考试/阅读/写作/口语与 P14 分析未实现，仅有既有 Android 功能（v1.7.2）；跨端流程不完整 | 阻止正式发布（若 P13/P14 为发布范围） | 在 Android 原生补齐并通过 Instrumentation/真机；否则明确降级发布范围 |
| R-03 | 高 | PostgreSQL/CloudBase 隔离测试、真实云备份恢复、TLS/反向代理、`/api/` 与 SPA 回退路由未在预发布环境实测 | 阻止正式发布 | 预备隔离 PG/CloudBase 项目与 HTTPS 反代环境执行全量测试与恢复演练，不触碰生产库 |
| R-04 | 高 | 依赖漏洞扫描未完成（pip-audit 缺失、npm audit 镜像 404）；PyMuPDF/AGPL 双许可需要法务结论 | 阻止正式发布（供应链/许可证门禁未通过） | 安装离线漏洞库扫描/CI；确认 PyMuPDF 商业许可或替换 PDF 解析库；将 lock 用于部署镜像 |
| R-05 | 中 | Web 静态资源无长缓存（Vite preview 返回 no-cache），首屏缓存命中未验证；仅 Chrome 实测，Firefox/Safari 未测 | 发布候选改进项，正式上线前修 | Nginx/CDN 为 `/assets/*` 设置 immutable 长缓存、`index.html` no-cache；补充跨浏览器矩阵 |
| R-06 | 中 | P14 10 万事件 30 天统计查询中位数约 2.72s、对账约 2.84s，交互延迟偏高 | 中间件/大库上线前优化 | 预聚合日表或物化缓存、限制默认时间窗、分页与异步报告；保留同数据前后对比 |
| R-07 | 中 | 进程内限流在 uvicorn 多 worker/多实例间不共享；`TRUST_PROXY_HEADERS=false` 默认下代理后所有请求同 IP | 正式多实例部署需修 | 网关/WAF/Redis 统一限流，明确可信代理跳数并启用受控配置 |
| R-08 | 中 | 备份脚本为本地未加密演练，生产备份加密、独立介质、保留频率、RPO/RTO 尚无真实证据；账号注销仅清理既有业务表，未级联清理 P13/P14 文件数据 | 发布前补 | 使用 KMS/加密对象存储与离线介质；补充注销对 P13/P14/P12 文件数据的清理策略并验证 |
| R-09 | 中 | 注册重名 409 可被用于账号枚举；文档 `/docs` 仅在应用创建时按 `APP_ENV=production` 关闭 | 低-中 | 对外统一注册/找回提示，网关限制探测；生产由配置门禁强制 `APP_ENV=production` |
| R-10 | 低 | 历史 P13/P14 合成 QA 备份保留在 `docs/acceptance/P15/dr/`（无真实用户，含合成密码哈希/业务数据） | 交付证据管理 | 仅内部验收归档，发布包不得包含；归档访问受控 |

## 4. 结论边界

- 本轮仅能证明：**本地隔离的生产模式配置/API/SQLite/Web 构建/Chrome 弱网/隔离灾备与迁移演练**通过。
- 不能据此宣布可发布：正式发布仍被 R-01 ~ R-04 等发布阻断项阻止，依赖真实云、真实签名密钥、设备与运营配置的项均保持 `BLOCKED` / `NOT TESTED`。
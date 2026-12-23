# WordFlow 云托管

WordFlow 的 Web 和 FastAPI 随同一容器发布。域名根路径提供 Web，/api/v1 提供接口。微信小程序和 CloudBase 的共享静态托管根目录均不在本部署范围。

## 发布边界

- 在控制台核对上海区 large-thrush 环境和 wordflow-p9-api 服务。只对该服务发布。避免运行全环境部署或数据库迁移。
- 此次打包目录为 outputs/P10/cloudrun。保留 P10 快照，后续发布另建目录。仅复制本目录的 Dockerfile、cloud_main.py，后端的 app、alembic、alembic.ini、运行依赖 requirements.txt，以及同版本的 Web 构建产物到 web 子目录。禁止打包 .env、数据库、缓存、上传文件、测试脚本、账号文件或密钥。前端必须使用同源 /api/v1。
- 容器以非 root 用户运行。Port 与 PORT 都设置为 8001，APP_ENV=production。JWT_SECRET 应为独立的随机值，长度至少 48。SERVER_INSTANCE_ID 保持稳定。账号认证由 WordFlow 处理，管理员接口额外验证角色。网页不需要共享令牌。
- DATABASE_URL 使用 postgresql+cloudbase:// 加环境 ID。CLOUDBASE_API_KEY 使用服务端专用密钥，CLOUDBASE_AUTO_MIGRATE=false。启动入口仅做结构检查。P10 要求业务表版本 0009，切换 P11 之前需重新验收兼容性。
- DeepSeek 使用 LLM_PROVIDER、LLM_BASE_URL、LLM_MODEL、LLM_API_KEY，LLM_WINDOWS_KEY=false。不要将运行环境变量复制到源码或前端。默认关闭图片生成，图片搜索缓存为实例临时文件。
- 服务允许公开注册，登录后可请求 AI。每个进程每分钟限制注册 5 次、登录 60 次、AI POST 20 次、图片搜索 60 次。限制随进程重启重置，不能替代供应商预算限制。旧数据认领、旧数据统计与图片审计仅限本机。未开启公开 API 文档。
- 云托管按需运行 0 到 2 个实例。缩容至零后首次访问可能需等待唤醒。服务负责人应在 2027-03-21 00:03（北京时间）前轮换 wordflow-p9-cloudrun 密钥。创建替代密钥，只更新本服务 CLOUDBASE_API_KEY，验证两次 /api/v1/health/ready 及登录，再撤销旧密钥。不要轮换小程序密钥。
- 更新时保留服务其他运行变量，核对实际部署版本、流量和日志。回退仅切换本服务到已验证的成功版本，没有可用旧版时用已验收快照重发。数据库独立备份，应用回退不应重写数据库。

## 2026-12-23 发布：Web 全站重设计 + P11–P14/P16 接口（版本 wordflow-p9-api-005）

- 打包目录：`outputs/ui-redesign-deploy/cloudrun`（不覆盖 P10 快照）。内容为当前 `wordflow-backend/app`、`alembic`、`alembic.ini`、`Dockerfile`、`cloud_main.py`、`requirements.txt` 与本轮 `web/dist`（含 `assets/` 与 `scene-photos/` 58 张授权图 + manifest）；不含 `.env`、数据库、缓存、测试或探针脚本。
- `cloud_main.py` 新增 `/scene-photos` 静态挂载（`Cache-Control: public, max-age=86400`）、`/intro` 入口页；`/assets/*` 保持一年 immutable；`/`、`/login`、`/intro`、`/learn`、`/admin` 回退 `index.html`。
- `Dockerfile` 预建并 chown 非 root 用户（10001）可写的 `media/ p12_data/ p13_data/ p14_data/`。P12/P13/P14 的 JSON/SQLite 数据位于容器本地文件系统，属于实例级临时数据（0–2 实例下不做跨实例共享，重启/扩缩容会丢失），不是核心账号/学习记录存储。
- 发布前核对：云端 CloudBase PostgreSQL `alembic_version=0010` 与代码 head 一致，29 张期望表与实际表结构 `diffs=0`，无需迁移、未执行任何 DDL；发布命令不传 `--env-params`，线上 13 个运行变量原样保留（含 `APP_ENV=production`、`CLOUDBASE_AUTO_MIGRATE=false`、`CLOUDBASE_API_KEY`、`JWT_SECRET`、`LLM_*`）。`P11_AI_MODE`/`P13_AI_MODE`/`P14_AI_MODE` 未在线上设置，保持默认 `mock`（P11 `real` 在本构建会拒绝并返回错误，前端按来源如实标注，不冒充真实大模型）。
- 发布后核对见 `docs/acceptance/ui-redesign-p2/deploy-report.md`；回退注意：旧版本 003 的启动结构检查按 0009 编写，库已为 0010，回退 003 预计无法通过启动检查，应优先前滚修复。

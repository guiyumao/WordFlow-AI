# 00 当前基线（V1.3）

工程：`C:\Users\wdx\AndroidStudioProjects\MyApplication2`（本机，非 Git 仓库，`git status` 报 fatal）。

## 技术基线
- Android：Java + XML，无 Kotlin、无 Compose；约 201 个 java 源文件；compileSdk 37 / minSdk 26 / Java 17。
- Room：version 14，含 MIGRATION_13_14；访客库 `wordflow_ai.db`，账号库 `wordflow_ai_<hash6>.db`。
- 后端：`wordflow-backend`，Python 3.13.14 venv；fastapi 0.165.2 / SQLAlchemy 2.1.10 / alembic 1.20.1 / pytest 9.2.0 / httpx 0.29.0 / psycopg 3.3.10。
- 认证：标准库实现 scrypt 密码哈希、手写 HS256 JWT（access 30min / refresh 30 天，refresh 只存 sha256）。
- 迁移：Alembic 0001–0004，head=0004。

## 环境基线
- PostgreSQL 17.7（EDB 便携版），集群 `C:\Users\wdx\wordflow-infra\pgdata`，仅监听 127.0.0.1:5432。
- 后端监听 0.0.0.0:8002（本机 8001 被无关进程占用）。
- 局域网 IPv4：192.168.43.57。
- 模拟器 emulator-5556（唯一可用 Android 设备），无真实手机。
- Docker CLI 挂起（Docker Desktop 未就绪），容器化部署未验证。

## 本轮已实测
| 项 | 结果 |
|---|---|
| SQLite 全量 pytest | 30 passed, 5 skipped |
| PostgreSQL 模式 pytest（认证/同步/并发） | 15 passed |
| 数据库迁移 | wordflow_test `alembic upgrade head` 成功，revision=0004，20 张表 |
| LAN E2E 探针（真实 HTTP） | 16/16 PASS |
| Android assembleDebug | BUILD SUCCESSFUL |
| Android 单元测试 | 116 项，0 失败 |
| lintDebug | BUILD SUCCESSFUL（SARIF 418 条，未分级） |

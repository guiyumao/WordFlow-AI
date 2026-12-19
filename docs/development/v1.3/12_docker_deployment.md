# 12 Docker Compose 部署

状态：**BLOCKED**。`docker version` 在本机挂起（Docker Desktop 未就绪），未执行任何容器部署。

已提供但未验证：
- `deploy/docker-compose.yml`：wordflow-api + wordflow-postgres，独立卷、健康检查、内部网络、迁移任务。
- `deploy/api.Dockerfile`、`deploy/.env.deploy.example`（口令占位）。
- 固定镜像 tag，不使用 latest；PG 端口不发布到宿主机。

解除阻塞后按 `docker compose config` → `up -d` → `ps` → `logs` 顺序验证；禁止 `down -v`。

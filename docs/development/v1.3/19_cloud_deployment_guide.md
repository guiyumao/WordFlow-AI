# 19 云端部署准备（未执行）

架构：云服务器 → Nginx(443) → FastAPI(8002) → PostgreSQL(仅内网)。
步骤：建独立生产库与账号 → 生产 JWT/AI 密钥 → 部署 API → `alembic upgrade head` → 从授权备份恢复 → Nginx 反代 + HTTPS + 流式响应 → 健康检查 → 安全测试 → Android 切生产地址 → 真实验收。

Nginx 要点：`proxy_buffering off`（AI 流式）、请求体上限、超时、HSTS 等安全头、限流。
禁止：数据库端口对公网、把测试数据直接当生产数据、无授权购买云资源。

状态：文档 PASS，实际部署 NOT TESTED。

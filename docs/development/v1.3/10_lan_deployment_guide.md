# 10 局域网部署指南

1. PG：`Start-Process pg_ctl -ArgumentList '-D','C:\Users\wdx\wordflow-infra\pgdata','-w','start'`。
2. 环境变量：`wordflow-backend\.env`（APP_ENV=lan_test、DATABASE_URL、JWT_SECRET、PORT=8002）。
3. 启动后端：
```
cd wordflow-backend
.\.venv\Scripts\python.exe -m uvicorn app.main:app --host 0.0.0.0 --port 8002 --env-file .env
```
4. 健康检查：`http://192.168.43.57:8002/api/v1/health/live`、`/ready`（返回 db_ok=true、database=postgresql）。
5. 手机与电脑同一 Wi-Fi，关闭客户端隔离；路由器为电脑保留 DHCP 地址。
6. Android 填 `http://192.168.43.57:8002/`（本机 WLAN IPv4 实测值）。**模拟器也要填局域网 IP**：本机 emulator-5554 从 wlan0 到 `10.0.2.2:8002` 的 TCP 恒 15 秒超时（详见 11 号文档实测段），10.0.2.2 只在「App 未绑定 wlan0」的环境里可用。
7. 排障脚本：`deploy\scripts\lan_check.ps1`、`lan_e2e.py`。

## 本轮实测启动/关闭顺序（2026-12-12）
1. `pg_ctl start` 用 `Start-Process … -l <log>`；`-w` 会挂住终端超过 120 秒，转后台后 6 个 `postgres.exe` 起来、`pg_isready` accepting 即可继续。
2. uvicorn 首次启动约 18 秒才对外，`health/live` 早查会「目标计算机积极拒绝」，等 ready 再测。
3. 停止顺序：先停 uvicorn（Ctrl+C 或 Stop-Process 对应 pid），再 `pg_ctl stop`；PG 异常终止（日志无 shutdown 记录、只有 checkpoint）时可直接 `pg_ctl start` 恢复，不会丢已提交事务。
4. 认证失败的第一嫌疑是连到了 Docker / WSL 里的另一个 5432：`Get-NetTCPConnection -LocalPort 5432 -State Listen` 看 OwningProcess 是否指向 `C:\Users\wdx\wordflow-infra\pgsql\bin\postgres.exe`。

注意：HTTP 明文仅限受控测试；长期使用建议上可信 HTTPS。

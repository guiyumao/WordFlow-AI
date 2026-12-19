# WordFlow AI 后端

使用 Python 3.11 或更新版本。在本目录安装依赖并启动本机服务。

```powershell
python -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
Copy-Item .env.example .env
.\.venv\Scripts\python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

启动时由 Alembic 更新数据库。默认数据库为本机 SQLite，已启用 WAL。需要使用 PostgreSQL 时，安装 `psycopg[binary]` 并使用 `postgresql+psycopg://…` 连接串。

应用的「我的 → FastAPI 后端地址」可配置服务器。Android 模拟器通常使用 `http://10.0.2.2:8000/`。若模拟器无法访问这个地址，可用以下方式建立本机连接，再在应用中填入 `http://127.0.0.1:8000/`。

```powershell
adb reverse tcp:8000 tcp:8000
```

> Windows 上如果 `10.0.2.2:8000` 连接超时，通常是本机防火墙或代理拦截了模拟器到 `127.0.0.1` 的连接；此时直接使用上面的 `adb reverse` 方式并在应用内填 `http://127.0.0.1:8000/`。

`CLIENT_TOKEN` 可为局域网的业务接口启用访问令牌保护。启用后，在应用同一设置页填写相同的令牌。LLM 的 `LLM_API_KEY` 仅在后端配置。空密钥模式用于界面与流程预览，示例结果会在相关页面标注。

`CLIENT_TOKEN` 为空时，`/api/v1/*`（`/api/v1/health` 除外）**完全不校验** `X-Client-Token`：这是开发便利，不是安全配置，启动日志会打印警告。`APP_ENV=lan_test` 或生产环境必须：

1. 生成非空令牌：`python -c "import secrets;print(secrets.token_urlsafe(24))"`，写入 `.env` 的 `CLIENT_TOKEN`；
2. 把 `CLIENT_TOKEN_REQUIRED` 置为 `true`（此时空令牌直接拒绝启动，而不是静默放行）；
3. 手机端「我的 → 服务器设置」的客户端令牌填同一个值，否则所有业务请求返回 401（`code=40101`）。

验证（本机）：

```powershell
curl.exe -s -o NUL -w "%{http_code}\n" http://127.0.0.1:8002/api/v1/settings            # 期望 401
curl.exe -s -o NUL -w "%{http_code}\n" -H "X-Client-Token: wrong" http://127.0.0.1:8002/api/v1/settings  # 期望 401
curl.exe -s -o NUL -w "%{http_code}\n" -H "X-Client-Token: <你的令牌>" http://127.0.0.1:8002/api/v1/settings # 期望 200
```

本机健康检查为 `GET /api/v1/health`。运行 `python -m pytest -q` 会使用单独的临时数据库，并模拟模型错误场景。

依赖安装建议使用官方源：`pip install --index-url https://pypi.org/simple -r requirements.txt`（部分镜像站会对 pip 的请求返回 403）。

## 已知限制

- 空密钥模式返回的示例内容都带 `is_preview`，应用在故事、对话、阅读、写作、拍照识词、题目解析页面标注「示例预览」。
- 音素级发音评估未接入专业语音服务，口语报告仅基于转写文本。


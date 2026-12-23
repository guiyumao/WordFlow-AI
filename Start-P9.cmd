@echo off
cd /d "%~dp0wordflow-backend"
curl.exe -fsS --max-time 2 http://127.0.0.1:8019/api/v1/health >nul 2>nul
if not errorlevel 1 (
  start "" http://127.0.0.1:8019/login
  exit /b 0
)
echo WordFlow P9 - http://127.0.0.1:8019/login
echo Keep this window open. Press Ctrl+C to stop.
.venv\Scripts\python.exe local_p9.py --open
if errorlevel 1 pause

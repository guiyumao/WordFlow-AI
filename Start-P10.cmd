@echo off
rem WordFlow AI P10 one-click start: FastAPI backend (8019) + Web learner/admin preview (4173).
rem Running services are left untouched; no other port or project is touched.
setlocal
set "ROOT=%~dp0"
set "ROOT=%ROOT:~0,-1%"

cd /d "%ROOT%\wordflow-backend"
curl.exe -fsS --max-time 2 http://127.0.0.1:8019/api/v1/health >nul 2>nul
if errorlevel 1 (
  echo [P10] Starting FastAPI backend on http://127.0.0.1:8019 ...
  start "WordFlow P10 Backend" /min "%ROOT%\wordflow-backend\.venv\Scripts\python.exe" -m uvicorn app.main:app --host 127.0.0.1 --port 8019
) else (
  echo [P10] Port 8019 already serves the WordFlow backend - left as is.
)

cd /d "%ROOT%\web"
curl.exe -fsS --max-time 2 http://127.0.0.1:4173/ >nul 2>nul
if errorlevel 1 (
  if not exist "dist\index.html" (
    echo [P10] web\dist missing, building ...
    call npm run build
  )
  echo [P10] Starting Web preview on http://127.0.0.1:4173 ...
  start "WordFlow P10 Web" /min cmd /c "set WORDFLOW_BACKEND=http://127.0.0.1:8019&& npm run preview -- --port 4173 --strictPort"
) else (
  echo [P10] Port 4173 already serves the WordFlow Web preview - left as is.
)

echo [P10] Waiting for the backend ...
for /l %%i in (1,1,40) do (
  curl.exe -fsS --max-time 2 http://127.0.0.1:8019/api/v1/health/ready >nul 2>nul
  if not errorlevel 1 goto backend_ready
  ping -n 2 127.0.0.1 >nul
)
echo [P10] Backend not ready within 40s - check the "WordFlow P10 Backend" window.
goto open_page
:backend_ready
echo [P10] Backend is ready.
:open_page
start "" http://127.0.0.1:4173/login
echo [P10] Learner / Admin login: http://127.0.0.1:4173/login
echo [P10] Run Stop-P10.cmd to stop the services started by this script.
endlocal
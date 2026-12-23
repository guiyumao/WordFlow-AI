param(
  [Parameter(Mandatory=$true)][ValidateSet('development','lan_test','production')][string]$AppEnv,
  [Parameter(Mandatory=$true)][string]$EnvFile,
  [int]$BackendPort = 8019,
  [int]$WebPort = 4173,
  [switch]$SkipWeb,
  [switch]$SkipBuild,
  [string]$PidFile = ""
)
# WordFlow P15 显式环境部署脚本（仅本机/隔离验证；不触碰未授权生产库）
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$envFile = (Resolve-Path -LiteralPath $EnvFile).Path
if (-not $PidFile) { $PidFile = Join-Path $root 'outputs\P15\runtime\pids.json' }
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $PidFile) | Out-Null
if (Test-Path -LiteralPath $PidFile) { throw "PID 文件已存在，请先运行 p15-stop.ps1 停止已部署实例: $PidFile" }

# 只把任务显式提供的模板/环境文件载入子进程环境，不读取、不打印、不落盘任何值。
$envMap = @{}
foreach ($raw in Get-Content -LiteralPath $envFile) {
  $line = $raw.Trim()
  if (-not $line -or $line.StartsWith('#') -or $line.StartsWith(';')) { continue }
  $idx = $line.IndexOf('=')
  if ($idx -le 0) { continue }
  $k = $line.Substring(0, $idx).Trim()
  $v = $line.Substring($idx + 1).Trim().Trim('"')
  if ($k -match '^[A-Za-z_][A-Za-z0-9_]*$') { $envMap[$k] = $v }
}
$required = @('APP_ENV','DATABASE_URL','JWT_SECRET','CLIENT_TOKEN','CLIENT_TOKEN_REQUIRED','CORS_ALLOWED_ORIGINS')
foreach ($k in $required) { if (-not $envMap.ContainsKey($k) -or -not $envMap[$k]) { throw "环境文件缺少必填项: $k" } }
if ($envMap['APP_ENV'] -ne $AppEnv) { throw "APP_ENV 不一致：参数=$AppEnv 文件=$($envMap['APP_ENV'])" }
if ($AppEnv -in @('lan_test','production')) {
  foreach ($k in @('LLM_API_KEY')) { if (-not $envMap.ContainsKey($k)) { $envMap[$k] = '' } }
}
$python = Join-Path $root 'wordflow-backend\.venv\Scripts\python.exe'
$node = (Get-Command node.exe -ErrorAction Stop).Source
$backendDir = Join-Path $root 'wordflow-backend'
$webDir = Join-Path $root 'web'
$old = @{}
foreach ($k in $envMap.Keys) { $old[$k] = [Environment]::GetEnvironmentVariable($k, 'Process'); [Environment]::SetEnvironmentVariable($k, $envMap[$k], 'Process') }
try {
  # 配置检查在子进程完成，失败即退出且不启动任何服务。
  Push-Location $backendDir
  try {
    $check = @'
from app.core.config import settings
from app.core.hardening import production_config_issues, parse_origins
issues = production_config_issues(settings) if settings.is_production else []
if settings.app_env.strip().lower() == 'lan_test':
    if not settings.client_token.strip() or not settings.client_token_required:
        issues.append('lan_test requires CLIENT_TOKEN and CLIENT_TOKEN_REQUIRED=true')
    if settings.jwt_secret == 'wordflow-dev-only-secret-change-me' or len(settings.jwt_secret) < 32:
        issues.append('lan_test requires a non-placeholder JWT_SECRET >=32 chars')
if issues:
    raise SystemExit('CONFIG_REJECTED: ' + '; '.join(issues))
print('CONFIG_OK', settings.app_env, len(parse_origins(settings.cors_allowed_origins)), 'origins')
'@
    $checkOut = & $python -c $check 2>&1
    if ($LASTEXITCODE -ne 0) { throw "配置检查失败: $($checkOut -join ' ')" }
    Write-Host "[P15] $($checkOut -join ' ')"
  } finally { Pop-Location }

  if (-not $SkipWeb) {
    if (-not $SkipBuild -or -not (Test-Path (Join-Path $webDir 'dist\index.html'))) {
      Push-Location $webDir
      try { & npm.cmd run build 2>&1 | Out-Host; if ($LASTEXITCODE -ne 0) { throw 'Web 构建失败' } } finally { Pop-Location }
    }
  }

  # SQLite 文件所在目录不存在时先创建（仅本地/隔离；不触碰远端连接串）
$dbUrl = [string]$envMap['DATABASE_URL']
if ($dbUrl.StartsWith('sqlite:///')) {
  $dbPathRaw = $dbUrl.Substring('sqlite:///'.Length)
  if ($dbPathRaw -and $dbPathRaw -ne ':memory:') {
    $dbPath = if ([System.IO.Path]::IsPathRooted($dbPathRaw)) { $dbPathRaw } else { Join-Path $backendDir $dbPathRaw }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dbPath) | Out-Null
  }
}

$pids = [ordered]@{ app_env = $AppEnv; started_at = (Get-Date).ToString('s'); services = @() }
  $started = @()
  # 端口占用检测只报错，绝不杀占端口进程。
  foreach ($p in @($BackendPort) + $(if ($SkipWeb) { @() } else { @($WebPort) })) {
    $c = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($c) { throw "端口 $p 已被 PID $($c.OwningProcess) 占用；脚本不会终止其他进程" }
  }
  try {
    $backendProc = Start-Process -FilePath $python -ArgumentList @('-m','uvicorn','app.main:app','--host','127.0.0.1','--port',"$BackendPort",'--log-level','warning') -WorkingDirectory $backendDir -PassThru -WindowStyle Hidden
    $started += $backendProc
    $pids.services += [ordered]@{ name='backend'; pid=$backendProc.Id; port=$BackendPort; exe=$python }
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
      Start-Sleep -Milliseconds 500
      $headers = @{}
      if ($envMap.ContainsKey('CLIENT_TOKEN') -and $envMap['CLIENT_TOKEN']) { $headers['X-Client-Token'] = $envMap['CLIENT_TOKEN'] }
      try {
        $r = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$BackendPort/api/v1/health/ready" -Headers $headers -TimeoutSec 2
        if ($r.StatusCode -eq 200) { $ready = $true; break }
      } catch {}
      if ($backendProc.HasExited) { break }
    }
    if (-not $ready) { throw "后端在 60 秒内未就绪 (port $BackendPort)" }
    Write-Host "[P15] backend ready on 127.0.0.1:$BackendPort"
    if (-not $SkipWeb) {
      $viteBin = Join-Path $webDir 'node_modules\vite\bin\vite.js'
      if (-not (Test-Path -LiteralPath $viteBin)) { throw "缺少 $viteBin，请先在 web 安装依赖" }
      $env:WORDFLOW_BACKEND = "http://127.0.0.1:$BackendPort"
      if ($envMap.ContainsKey('CLIENT_TOKEN')) { $env:WORDFLOW_WEB_CLIENT_TOKEN = $envMap['CLIENT_TOKEN'] }
      $webProc = Start-Process -FilePath $node -ArgumentList @($viteBin,'preview','--host','127.0.0.1','--port',"$WebPort",'--strictPort') -WorkingDirectory $webDir -PassThru -WindowStyle Hidden
      $started += $webProc
      $pids.services += [ordered]@{ name='web'; pid=$webProc.Id; port=$WebPort; exe=$node }
      $webReady = $false
      for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Milliseconds 500
        try {
          $r = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$WebPort/" -TimeoutSec 2
          if ($r.StatusCode -eq 200) { $webReady = $true; break }
        } catch {}
        if ($webProc.HasExited) { break }
      }
      if (-not $webReady) { throw "Web 预览在 20 秒内未就绪 (port $WebPort)" }
      Write-Host "[P15] web ready on 127.0.0.1:$WebPort (API -> 127.0.0.1:$BackendPort)"
    }
    ($pids | ConvertTo-Json -Depth 5) | Set-Content -LiteralPath $PidFile -Encoding utf8
    Write-Host "[P15] deployed; PID file: $PidFile"
  } catch {
    foreach ($proc in $started) {
      try { if ($proc -and -not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue } } catch {}
    }
    throw
  }
} finally {
  foreach ($k in $old.Keys) { [Environment]::SetEnvironmentVariable($k, $old[$k], 'Process') }
}
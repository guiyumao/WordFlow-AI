param(
  [string]$PidFile = ""
)
# WordFlow P15 停止脚本：只停止 PID 文件中记录的、由 p15-deploy.ps1 启动的进程。
# 不按端口查找或杀进程，不终止无关进程。
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
if (-not $PidFile) { $PidFile = Join-Path $root 'outputs\P15\runtime\pids.json' }
if (-not (Test-Path -LiteralPath $PidFile)) { Write-Host "[P15] PID 文件不存在，无本脚本启动的服务需要停止: $PidFile"; exit 0 }
$data = Get-Content -LiteralPath $PidFile -Raw | ConvertFrom-Json
$rootLower = $root.ToLowerInvariant()
foreach ($svc in @($data.services)) {
  $procId = [int]$svc.pid
  $p = Get-CimInstance Win32_Process -Filter "ProcessId=$procId" -ErrorAction SilentlyContinue
  if (-not $p) { Write-Host "[P15] $($svc.name) PID $procId 已不存在，跳过"; continue }
  $cmd = [string]$p.CommandLine
  $exe = [string]$p.ExecutablePath
  $owned = ($cmd.ToLowerInvariant().Contains($rootLower) -or $exe.ToLowerInvariant().Contains($rootLower)) -and ($cmd -match 'uvicorn|vite')
  if (-not $owned) {
    Write-Host "[P15] PID $procId 与记录的 WordFlow 服务不匹配，拒绝终止"
    continue
  }
  Write-Host "[P15] 停止 $($svc.name) PID $procId (仅此 PID)"
  Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
  Start-Sleep -Milliseconds 300
}
Remove-Item -LiteralPath $PidFile -Force
Write-Host "[P15] 完成；未触碰其他端口或进程。"
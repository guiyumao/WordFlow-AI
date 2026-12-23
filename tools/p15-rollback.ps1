param(
  [Parameter(Mandatory=$true)][string]$BackupDir,
  [Parameter(Mandatory=$true)][string]$TargetDir
)
# P15 回滚封装：把迁移前备份恢复到一个全新的隔离目录并自动校验。
# 不覆盖正在运行的数据库/数据目录；确认校验通过后，由人工停服并按备份目录内容替换（保留旧目录）。
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$python = Join-Path $root 'wordflow-backend\.venv\Scripts\python.exe'
$dr = Join-Path $root 'wordflow-backend\tools\p15_dr.py'
$backup = (Resolve-Path -LiteralPath $BackupDir).Path
$target = [System.IO.Path]::GetFullPath($TargetDir)
if (Test-Path -LiteralPath $target) {
  $existing = Get-ChildItem -LiteralPath $target -Force -ErrorAction SilentlyContinue
  if ($existing) { throw "回滚目标必须为空或不存在，禁止覆盖现有数据: $target" }
}
& $python $dr restore --backup $backup --target $target
if ($LASTEXITCODE -ne 0) { throw "回滚恢复或校验失败，未改动现有服务数据。" }
& $python $dr verify --target $target
if ($LASTEXITCODE -ne 0) { throw "回滚副本复核失败，请保留现场并人工排查。" }
Write-Host "[P15] 回滚副本已恢复到: $target 并通过哈希/行数/外键校验。"
Write-Host "[P15] 上线步骤：停止本项目服务（p15-stop.ps1）→ 保留现目录作为回滚点 → 用该副本替换数据目录 → 启动并执行健康检查。"
Write-Host "[P15] 若为数据库 schema 迁移失败，同时回退到迁移前应用版本；不要假设未演练的 downgrade。"
# WordFlow AI V1.3 - PostgreSQL logical backup (pg_dump, custom format).
# Usage: .\backup_db.ps1 [-Database wordflow_test] [-OutDir ..\backup] [-KeepDays 7]
param(
    [string]$Database = "wordflow_test",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "backup"),
    [int]$KeepDays = 7
)

$ErrorActionPreference = "Stop"
$pgBin = if ($env:PG_BIN) { $env:PG_BIN } else { "C:\Users\wdx\wordflow-infra\pgsql\bin" }
$pgDump = Join-Path $pgBin "pg_dump.exe"
if (-not (Test-Path $pgDump)) { throw "pg_dump not found at $pgDump (set PG_BIN)." }

$user = if ($env:PGUSER) { $env:PGUSER } else { "wordflow_backup" }
$hostAddr = if ($env:PGHOST) { $env:PGHOST } else { "127.0.0.1" }
$port = if ($env:PGPORT) { $env:PGPORT } else { "5432" }
if (-not $env:PGPASSWORD) { throw "PGPASSWORD is not set; export the backup role password first." }

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$file = Join-Path $OutDir "${Database}_$stamp.dump"

& $pgDump -h $hostAddr -p $port -U $user -d $Database -Fc -f $file
if ($LASTEXITCODE -ne 0) { throw "pg_dump failed with exit code $LASTEXITCODE" }

$hash = (Get-FileHash -Algorithm SHA256 $file).Hash
"$hash  $([System.IO.Path]::GetFileName($file))" | Set-Content -Path "$file.sha256" -Encoding ascii
Write-Host "Backup OK: $file ($([math]::Round((Get-Item $file).Length / 1MB, 2)) MB)"

# Retention: keep the newest $KeepDays daily dumps, never delete anything else.
Get-ChildItem $OutDir -Filter "$Database`_*.dump" |
    Sort-Object LastWriteTime -Descending |
    Select-Object -Skip $KeepDays |
    ForEach-Object {
        Remove-Item $_.FullName -Force
        if (Test-Path "$($_.FullName).sha256") { Remove-Item "$($_.FullName).sha256" -Force }
        Write-Host "Pruned old backup: $($_.Name)"
    }

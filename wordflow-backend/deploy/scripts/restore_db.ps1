# WordFlow AI V1.3 - restore a pg_dump archive into an ISOLATED database.
# Never restores over a live database; the target must not exist yet.
# Usage: .\restore_db.ps1 -Dump ..\backup\wordflow_test_20261211_120000.dump -TargetDb wordflow_restore_check
param(
    [Parameter(Mandatory = $true)][string]$Dump,
    [Parameter(Mandatory = $true)][string]$TargetDb
)

$ErrorActionPreference = "Stop"
$pgBin = if ($env:PG_BIN) { $env:PG_BIN } else { "C:\Users\wdx\wordflow-infra\pgsql\bin" }
$createdb = Join-Path $pgBin "createdb.exe"
$pgRestore = Join-Path $pgBin "pg_restore.exe"
$psql = Join-Path $pgBin "psql.exe"
foreach ($exe in @($createdb, $pgRestore, $psql)) {
    if (-not (Test-Path $exe)) { throw "Missing $exe (set PG_BIN)." }
}
if (-not (Test-Path $Dump)) { throw "Dump file not found: $Dump" }
if ($TargetDb -match "prod|wordflow_test$") { throw "Refusing to restore into a live database name: $TargetDb" }

$user = if ($env:PGUSER) { $env:PGUSER } else { "wordflow_admin" }
$hostAddr = if ($env:PGHOST) { $env:PGHOST } else { "127.0.0.1" }
$port = if ($env:PGPORT) { $env:PGPORT } else { "5432" }
if (-not $env:PGPASSWORD) { throw "PGPASSWORD is not set." }

if (Test-Path "$Dump.sha256") {
    $expected = (Get-Content "$Dump.sha256").Split(" ")[0]
    $actual = (Get-FileHash -Algorithm SHA256 $Dump).Hash
    if ($expected -ne $actual) { throw "Checksum mismatch for $Dump" }
    Write-Host "Checksum OK"
}

& $psql -h $hostAddr -p $port -U $user -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$TargetDb'" | Out-Null
$exists = ((& $psql -h $hostAddr -p $port -U $user -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$TargetDb'") | Out-String).Trim()
if ($exists -eq "1") { throw "Target database already exists: $TargetDb (choose a new isolated name)." }

& $createdb -h $hostAddr -p $port -U $user $TargetDb
if ($LASTEXITCODE -ne 0) { throw "createdb failed." }

& $pgRestore -h $hostAddr -p $port -U $user -d $TargetDb --no-owner --no-privileges $Dump
if ($LASTEXITCODE -ne 0) { throw "pg_restore failed with exit code $LASTEXITCODE" }

& $psql -h $hostAddr -p $port -U $user -d $TargetDb -c "SELECT version_num FROM alembic_version;" 
Write-Host "Restore OK into isolated database $TargetDb"

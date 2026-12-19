# WordFlow AI V1.3 - initialise a portable PostgreSQL 17 cluster for LAN testing.
# No administrator rights and no Windows service are required; the cluster lives in
# the user profile and only listens on 127.0.0.1.
# Passwords come from environment variables, never from this file:
#   $env:WF_ADMIN_PW, $env:WF_DEV_PW, $env:WF_TEST_PW, $env:WF_PROD_PW, $env:WF_BACKUP_PW
param(
    [string]$PgBin = "C:\Users\wdx\wordflow-infra\pgsql\bin",
    [string]$DataDir = "C:\Users\wdx\wordflow-infra\pgdata",
    [int]$Port = 5432
)

$ErrorActionPreference = "Stop"
foreach ($name in @("WF_ADMIN_PW", "WF_DEV_PW", "WF_TEST_PW", "WF_PROD_PW", "WF_BACKUP_PW")) {
    if (-not (Get-Item "env:$name" -ErrorAction SilentlyContinue)) { throw "Environment variable $name is required." }
}
$initdb = Join-Path $PgBin "initdb.exe"
$pgCtl = Join-Path $PgBin "pg_ctl.exe"
$psql = Join-Path $PgBin "psql.exe"
foreach ($exe in @($initdb, $pgCtl, $psql)) { if (-not (Test-Path $exe)) { throw "Missing $exe" } }

if (Test-Path (Join-Path $DataDir "PG_VERSION")) {
    Write-Host "Cluster already initialised at $DataDir (reusing it)."
} else {
    New-Item -ItemType Directory -Force -Path $DataDir | Out-Null
    $pwFile = Join-Path $env:TEMP "wordflow_pg_admin_pw.txt"
    Set-Content -Path $pwFile -Value $env:WF_ADMIN_PW -Encoding ascii -NoNewline
    try {
        & $initdb -D $DataDir -U wordflow_admin --pwfile=$pwFile --auth-host=scram-sha-256 --auth-local=trust -E UTF8 --locale=C
        if ($LASTEXITCODE -ne 0) { throw "initdb failed." }
    } finally {
        Remove-Item $pwFile -Force -ErrorAction SilentlyContinue
    }
}
if (-not (Test-Path (Join-Path $DataDir "log"))) { New-Item -ItemType Directory -Path (Join-Path $DataDir "log") | Out-Null }

$conf = Join-Path $DataDir "postgresql.conf"
$hba = Join-Path $DataDir "pg_hba.conf"
# Loopback only: phones must reach FastAPI, never PostgreSQL directly.
(Get-Content $conf) -replace "^#?listen_addresses.*", "listen_addresses = '127.0.0.1'" `
    -replace "^#?port = .*", "port = $Port" | Set-Content $conf
# Rebuild host rules: scram for loopback, nothing for the LAN.
$hbaLines = @(
    "# TYPE  DATABASE        USER            ADDRESS         METHOD",
    "local   all             all                             trust",
    "host    all             all             127.0.0.1/32    scram-sha-256",
    "host    all             all             ::1/128         scram-sha-256"
)
Set-Content -Path $hba -Value $hbaLines

& $pgCtl -D $DataDir -l (Join-Path $DataDir "log\postgres.log") -w start
if ($LASTEXITCODE -ne 0) { throw "pg_ctl start failed; see $DataDir\log\postgres.log" }

$env:PGPASSWORD = $env:WF_ADMIN_PW
& $psql -h 127.0.0.1 -p $Port -U wordflow_admin -d postgres -f (Join-Path $PSScriptRoot "..\postgres\init_wordflow.sql") `
    -v dev_pw="$env:WF_DEV_PW" -v test_pw="$env:WF_TEST_PW" -v prod_pw="$env:WF_PROD_PW" -v backup_pw="$env:WF_BACKUP_PW"
if ($LASTEXITCODE -ne 0) { throw "Database bootstrap failed." }

& $psql -h 127.0.0.1 -p $Port -U wordflow_admin -d postgres -c "\l"
Write-Host "PostgreSQL ready on 127.0.0.1:$Port (databases: wordflow_dev, wordflow_test, wordflow_prod)."

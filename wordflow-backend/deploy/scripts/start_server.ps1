# WordFlow AI V1.3 - start the FastAPI backend for LAN testing.
# Usage:  .\start_server.ps1 [-Port 8001] [-EnvFile .env]
param(
    [int]$Port = 0,
    [string]$EnvFile = ".env"
)

$ErrorActionPreference = "Stop"
$backend = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $backend

if (-not (Test-Path ".venv\Scripts\python.exe")) {
    throw "Python venv not found at $backend\.venv. Create it and install requirements first."
}

if ($Port -le 0) {
    $Port = if ($env:PORT) { [int]$env:PORT } else { 8001 }
}

$env:APP_ENV = if ($env:APP_ENV) { $env:APP_ENV } else { "lan_test" }
Write-Host "APP_ENV=$env:APP_ENV  PORT=$Port"
# Do not print database credentials.

& ".venv\Scripts\python.exe" -m uvicorn app.main:app --host 0.0.0.0 --port $Port --env-file $EnvFile

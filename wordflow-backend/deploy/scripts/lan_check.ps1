# WordFlow AI V1.3 - LAN connectivity self-check.
# Prints real LAN IPv4 addresses, tests the FastAPI health endpoints and the
# PostgreSQL listener, and reports which ports 8001-8004 are already taken.
param(
    [int]$ApiPort = 0,
    [string]$PgHost = "127.0.0.1",
    [int]$PgPort = 5432
)

$ErrorActionPreference = "Continue"
if ($ApiPort -le 0) { $ApiPort = if ($env:PORT) { [int]$env:PORT } else { 8001 } }

Write-Host "== LAN IPv4 addresses =="
$ips = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } |
    Select-Object IPAddress, InterfaceAlias, PrefixLength
if (-not $ips) {
    # Fallback that does not depend on Get-NetIPAddress
    $ips = Get-CimInstance Win32_NetworkAdapterConfiguration -Filter "IPEnabled = True" |
        ForEach-Object { $_.IPAddress | Where-Object { $_ -match '^\d+\.\d+\.\d+\.\d+$' -and $_ -notlike '127.*' } } |
        ForEach-Object { [pscustomobject]@{ IPAddress = $_; InterfaceAlias = "unknown"; PrefixLength = 0 } }
}
$ips | Format-Table -AutoSize | Out-String | Write-Host

Write-Host "== Port usage 8001-8004 =="
foreach ($p in 8001..8004) {
    $listeners = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
    if ($listeners) {
        $owners = $listeners | Select-Object -ExpandProperty OwningProcess -Unique |
            ForEach-Object { (Get-Process -Id $_ -ErrorAction SilentlyContinue).ProcessName }
        Write-Host ("  {0}: IN USE by {1}" -f $p, ($owners -join ","))
    } else {
        Write-Host ("  {0}: free" -f $p)
    }
}

Write-Host "== FastAPI health =="
foreach ($path in @("/api/v1/health/live", "/api/v1/health/ready")) {
    try {
        $r = Invoke-RestMethod -Uri "http://127.0.0.1:$ApiPort$path" -TimeoutSec 8
        Write-Host ("  {0}: {1}" -f $path, ($r | ConvertTo-Json -Compress))
    } catch {
        Write-Host ("  {0}: FAILED - {1}" -f $path, $_.Exception.Message)
    }
}

Write-Host "== PostgreSQL listener =="
$t = Test-NetConnection -ComputerName $PgHost -Port $PgPort -WarningAction SilentlyContinue
Write-Host ("  {0}:{1} reachable={2}" -f $PgHost, $PgPort, $t.TcpTestSucceeded)

Write-Host "== Phone checklist =="
Write-Host "  1) Phone and PC on the same Wi-Fi (no guest/client isolation)."
Write-Host "  2) Phone browser: http://<LAN-IP>:$ApiPort/api/v1/health/live must return JSON."
Write-Host "  3) APK debug build must point at the same <LAN-IP>:$ApiPort."


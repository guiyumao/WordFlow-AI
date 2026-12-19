# Run after starting wordflow-backend/android_lab.py. Never overwrite existing mappings.
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$health = Invoke-RestMethod 'http://127.0.0.1:8002/api/v1/health' -TimeoutSec 5
if (!$health.data.db_ok -or !$health.data.llm_configured) { throw 'Backend not ready' }
$serial = & $adb -d get-serialno
if ($LASTEXITCODE -ne 0 -or !$serial) { throw 'Connect and authorize one USB phone' }
$before = & $adb -s $serial reverse --list
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect USB mappings' }
if (!($before -match '\s+tcp:8002\s+tcp:8002\s*$')) {
    & $adb -s $serial reverse --no-rebind tcp:8002 tcp:8002
    if ($LASTEXITCODE -ne 0) { throw 'Could not set USB mapping' }
}
$after = & $adb -s $serial reverse --list
if (!($after -match '\s+tcp:8002\s+tcp:8002\s*$')) { throw 'USB mapping unavailable' }
Write-Output 'USB ready. WordFlow server URL = http://127.0.0.1:8002/'

# WordFlow AI 1.7.1 device acceptance, one command.
#
# It only does what adb can prove: install, launch, screenshot, read the on-device scene
# cache, and flip airplane mode. Everything a screenshot cannot show (portrait focus
# point, 换一张 click sequence, contrast of the credit line) is printed as a checklist
# item for a human to tick, and nothing is reported as PASS without a file behind it.
#
#   pwsh tools\device-acceptance.ps1                 # check only, prints what is missing
#   pwsh tools\device-acceptance.ps1 -Install        # install the debug APK and launch
#   pwsh tools\device-acceptance.ps1 -Airplane on    # only with a human watching the screen
param(
    [switch]$Install,
    [switch]$Network,
    [switch]$RequireLogin,
    [string]$Port = "8002",
    [string]$Airplane = "",
    [string]$Apk = "..\outputs\WordFlow-AI-v1.7.1-V2.1教练闭环-debug.apk",
    [string]$Out = "..\.work\device-acceptance"
)

$ErrorActionPreference = "stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$project = Split-Path -Parent $here
$pkg = "com.myapp.myapplication"

function Find-Adb {
    $candidates = @(
        (Get-Command adb -ErrorAction SilentlyContinue | Select-Object -First 1).Source,
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        (Join-Path $env:USERPROFILE "AppData\Local\Android\Sdk\platform-tools\adb.exe"),
        "C:\Platform-Tools\adb.exe"
    ) | Where-Object { $_ -and (Test-Path $_) }
    return $candidates | Select-Object -First 1
}

$adb = Find-Adb
if (-not $adb) {
    Write-Output "BLOCKED: no adb on this machine (install Android platform-tools, or use a phone with USB debugging on)."
    Write-Output "Everything below stays unverified until a real device is attached:"
    Write-Output "  1. portrait picture must show the subject, not cut off the head"
    Write-Output "  2. tap 换一张 five times: five different pictures, then it must say 没有更多合适的配图了"
    Write-Output "  3. warmup progress must reach 100% with the on-device cache growing"
    Write-Output "  4. airplane mode: cached words still show pictures, uncached words fall back to the illustration"
    exit 1
}

$devices = & $adb devices | Select-String "\sdevice$"
if (-not $devices) {
    Write-Output "BLOCKED: adb found at $adb but no authorised device is connected."
    Write-Output "Run 'adb devices' after enabling USB debugging and accepting the RSA prompt."
    exit 1
}

Write-Output "adb: $adb"
Write-Output ("devices: " + ($devices -join ", "))
$serial = ($devices[0] -split "\s+")[0]

$target = if ($Apk -match "^[A-Za-z]:") { $Apk } else { Join-Path $project $Apk }
if (-not (Test-Path $target)) { Write-Output "BLOCKED: APK not found at $target"; exit 1 }

New-Item -ItemType Directory -Force -Path $Out | Out-Null

if ($Install) {
    & $adb -s $serial install -r $target
    & $adb -s $serial shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 | Out-Null
    Start-Sleep -Seconds 8
}

# Emulator networking is the step that cost a whole session: 10.0.2.2 answers ping, nc and
# Chrome but times out for the app's own socket, so the acceptance run always brings up an
# adb reverse tunnel to 127.0.0.1 and checks what endpoint the app actually stores.
if ($Network) {
    & $adb -s $serial reverse "tcp:$Port" "tcp:$Port"
    $forwarded = & $adb -s $serial reverse --list
    Write-Output ("adb reverse: " + ($forwarded -join " "))
    $prefs = & $adb -s $serial shell run-as $pkg cat shared_prefs/wordflow_connection.xml 2>$null
    if ($prefs -match "127\.0\.0\.1") {
        Write-Output "app endpoint: 127.0.0.1 (tunnel usable)"
    } elseif ($prefs -match "10\.0\.2\.2") {
        Write-Output "WARN: app endpoint is 10.0.2.2; on this emulator the app socket times out there."
        Write-Output "      set 设置 -> 服务器地址 to http://127.0.0.1:$Port/ after starting the tunnel."
    } elseif ($prefs) {
        Write-Output ("app endpoint: " + (($prefs | Select-String "server_url" -SimpleMatch) -join " "))
    } else {
        Write-Output "NOTE: wordflow_connection.xml unreadable (run-as needs the debug build)."
    }
} else {
    Write-Output "NOTE: -Network not passed: no adb reverse tunnel was created. On this emulator the"
    Write-Output "      app's own socket to 10.0.2.2 times out even though ping/nc/Chrome work; run with"
    Write-Output "      -Network and set 设置 -> 服务器地址 to http://127.0.0.1:$Port/ before judging a 401."
}

# Login state: every coach/coach-evidence call is per account. A cleared or expired
# session looks exactly like a network failure from the outside ("401" or an empty word
# card), so it is checked explicitly and named before any screenshot is taken.
$session = & $adb -s $serial shell run-as $pkg cat shared_prefs/wordflow_session.xml 2>$null
$sessionText = ($session -join "`n")
$loginUser = ""
if ($sessionText -match '<string name="user_id">([^<]*)</string>') { $loginUser = $Matches[1].Trim() }
if (-not $sessionText.Trim()) {
    Write-Output "login: UNKNOWN - shared_prefs/wordflow_session.xml unreadable (run-as needs the debug build)."
} elseif ($loginUser) {
    Write-Output "login: signed in as user_id=$loginUser"
} else {
    Write-Output "WARN: 演示账号登录态已失效（wordflow_session.xml 里没有 user_id）。"
    Write-Output "      症状：所有 /api/v1 请求 401、词卡与教练数据空白，很容易被误判成网络问题。"
    Write-Output "      处理：1) 在应用「我的」里登录演示账号；或 2) 重装后 pm clear $pkg 再注册。"
    Write-Output "      登录后再跑：pwsh tools\device-acceptance.ps1 -Network -RequireLogin"
    if ($RequireLogin) { Write-Output "BLOCKED: -RequireLogin was set and no demo account is signed in."; exit 2 }
}

# A screenshot is the only evidence that survives review; timestamps keep them in order.# screencap -p is a binary PNG stream, so it must be redirected by cmd, not by Set-Content.
$shot = Join-Path $Out ("home-" + (Get-Date -Format "HHmmss") + ".png")
& cmd /c "`"$adb`" -s $serial exec-out screencap -p > `"$shot`""
Write-Output "screenshot: $shot"

$version = & $adb -s $serial shell dumpsys package $pkg | Select-String "versionName|versionCode" |
    Select-Object -First 2
Write-Output ("package: " + ($version -join " / "))

# The app's own cache is the only proof that prefetch actually wrote files on the phone.
$cache = & $adb -s $serial shell run-as $pkg ls -R files 2>$null
if ($LASTEXITCODE -eq 0 -and $cache) {
    Write-Output "on-device files:"
    $cache | Select-Object -First 40 | ForEach-Object { Write-Output ("  " + $_) }
    $list = Join-Path $Out "device-files.txt"
    $cache | Set-Content -Path $list
    Write-Output "file list saved: $list"
} else {
    Write-Output "NOTE: run-as failed (debug build must be installed); on-device cache unverified."
}

if ($Airplane -in @("on", "off")) {
    & $adb -s $serial shell cmd connectivity airplane-mode $Airplane
    Write-Output "airplane mode: $Airplane (remember to turn it back off)"
}

Write-Output ""
Write-Output "Manual checks that still need a human eye (record PASS/FAIL in docs/development/v1.7.1/09_device_verification.md):"
Write-Output "  A. portrait picture keeps the subject whole"
Write-Output "  B. 换一张 5 times = 5 distinct pictures, then an explicit 'no more'"
Write-Output "  C. warmup %.d reached, cache files grew, restart keeps the pictures"
Write-Output "  D. airplane mode: cached word renders, uncached word shows the illustration, no crash"

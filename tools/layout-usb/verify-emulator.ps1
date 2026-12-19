param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][ValidateRange(10,9999)][int]$TestUser,
    [Parameter(Mandatory)][ValidateSet('flow','themes','due','responsive')][string]$Case
)
# Run only in a dedicated secondary profile within a disposable emulator.
$ErrorActionPreference='Stop'
$adb=Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'
$repo=Resolve-Path "$PSScriptRoot/../.."
$out=Join-Path $repo 'docs/development/v1.4/evidence/layout/emulator'
if ((& $adb -s $Serial shell getprop ro.kernel.qemu) -ne '1') {throw 'Expected Android emulator'}
if ((& $adb -s $Serial shell am get-current-user) -ne "$TestUser") {throw 'Check the active test user'}
if (!((& $adb -s $Serial shell pm list users) -match "UserInfo\{${TestUser}:WordFlowLayout:")) {throw 'Only the WordFlowLayout test profile is allowed'}
New-Item -ItemType Directory -Force $out | Out-Null
$pkg='com.myapp.myapplication'
$test="$pkg.FocusHomeTest#$Case"
$result=& $adb -s $Serial shell am instrument --user $TestUser -w -e focusUi true -e class $test "$pkg.test/androidx.test.runner.AndroidJUnitRunner"
$result | Set-Content "$out/$Case.log" -Encoding utf8
$result
foreach ($name in (& $adb -s $Serial shell run-as $pkg --user $TestUser ls files)) {
    if ($name -match '^focus-([a-z-]+)\.png$') {
        & $adb -s $Serial exec-out run-as $pkg --user $TestUser cat "files/$name" > "$out/$name"
    }
}
if (!($result -match 'OK \(1 test\)')) {throw "Check $Case.log"}

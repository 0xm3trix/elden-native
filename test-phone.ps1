# Launch the registered standalone game or inspect its active session.
param([int]$WaitSeconds = 18)
$ErrorActionPreference = 'Stop'
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$id = '0400F5802371E000'
$app = 'dev.nxnative.android.play'
$base = "/storage/emulated/0/Android/data/$app/files"
$folder = "$PSScriptRoot\draft\phone"
if ((& $adb shell getprop ro.product.model).Trim() -ne 'NX809J') { throw 'Expected a single connected NX809J' }
$active = & $adb shell "pidof ${app}:game"
$before = & $adb shell "ls -t $base/logs/$id*.log 2>/dev/null | head -1"
if (!$active) {
    & $adb shell "am start -W -n $app/.Launch --es title_id $id"
    if ($LASTEXITCODE) { throw 'Standalone launcher failed' }
}
Start-Sleep -Seconds $WaitSeconds
$log = & $adb shell "ls -t $base/logs/$id*.log | head -1"
if (!$log -or (!$active -and $before -eq $log)) { throw 'No standalone game log. Check the launcher for a prompt.' }
$log = $log.Trim()
& $adb pull $log "$folder/"
if ($LASTEXITCODE) { throw 'Cannot collect game log' }
$file = Join-Path $folder ($log.Split('/')[-1])
Select-String -LiteralPath $file -Pattern 'CRASH sig|FATAL|\[vk\] driver:|pipelines up to frame|\[mem\] heap' | ForEach-Object Line | Select-Object -Last 7
& $adb shell "pidof ${app}:game"

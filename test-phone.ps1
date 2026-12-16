# Launch or inspect Elden Native on a connected Android device (AYN Odin 3 or any single ADB device).
param(
    [int]$WaitSeconds = 18,
    [string]$Model = '',
    [string]$Package = 'dev.eldennative.android',
    [string]$Install = '',
    [switch]$PullLogOnly
)
$ErrorActionPreference = 'Stop'
$adb = if (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") {
    "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
} else {
    'adb'
}
$id = '0400F5802371E000'
$base = "/storage/emulated/0/Android/data/$Package/files"
$folder = "$PSScriptRoot\draft\phone"
New-Item -ItemType Directory -Force $folder | Out-Null

$connected = ((& $adb shell getprop ro.product.model) -join "`n").Trim()
if (!$connected) { throw 'No ADB device connected' }
if ($Model -and $connected -ne $Model) { throw "Expected connected $Model, found $connected" }
Write-Host "Device: $connected ($Package)"

if ($Install) {
    & $adb install -r $Install
    if ($LASTEXITCODE) { throw "Failed to install $Install" }
}

$active = ((& $adb shell "pidof ${Package}:game" 2>$null) -join "`n").Trim()
$before = ((& $adb shell "ls -t $base/logs/$id*.log 2>/dev/null | head -1") -join "`n").Trim()
if (!$PullLogOnly -and !$active) {
    & $adb shell "am start -W -n $Package/.Launch --es title_id $id"
    if ($LASTEXITCODE) { throw 'Standalone launcher failed' }
    Start-Sleep -Seconds $WaitSeconds
} elseif (!$PullLogOnly -and $WaitSeconds -gt 0) {
    Start-Sleep -Seconds $WaitSeconds
}

$log = ((& $adb shell "ls -t $base/logs/$id*.log 2>/dev/null | head -1") -join "`n").Trim()
if (!$log -or (!$PullLogOnly -and !$active -and $before -eq $log)) {
    throw 'No game log found. Check the launcher for a prompt.'
}
& $adb pull $log "$folder/"
if ($LASTEXITCODE) { throw 'Cannot collect game log' }
$file = Join-Path $folder ($log.Split('/')[-1])
Write-Host "Pulled: $file"
Select-String -LiteralPath $file -Pattern 'CRASH sig|FATAL|GPU hang|DEVICE_LOST|\[vk\] driver:|\[auto\]|\[vk\] pace up to frame|asked for a view|pipelines up to frame|\[mem\] heap' | ForEach-Object Line | Select-Object -Last 15
& $adb shell "pidof ${Package}:game"

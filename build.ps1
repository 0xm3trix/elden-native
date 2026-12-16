# Rebuild Elden Native APK on Windows (standalone by default when no .nup is in project root).
# No device operations and no copyrighted game files bundled. Outputs go to draft/.
param(
    [switch]$Scan,
    [switch]$Standalone,
    [string]$Driver = '',
    [string]$AppSuffix = '',
    [string]$StageApk = ''
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PYTHONUTF8 = '1'
$env:DM_GAME = '0400F5802371E000'
Remove-Item Env:DM_GAMES_DIR -ErrorAction SilentlyContinue

$package = @(Get-ChildItem -File *.nup -ErrorAction SilentlyContinue)
if ($Standalone -or (!$Scan -and $package.Count -eq 0)) {
    $py = if (Test-Path "$PSScriptRoot\draft\tools\venv\Scripts\python.exe") {
        "$PSScriptRoot\draft\tools\venv\Scripts\python.exe"
    } elseif (Test-Path "$env:TEMP\er-nup-env\Scripts\python.exe") {
        "$env:TEMP\er-nup-env\Scripts\python.exe"
    } else {
        'python'
    }
    $pyArgs = @('build-standalone.py')
    if ($Driver) { $pyArgs += @('--driver', $Driver) }
    if ($AppSuffix) { $pyArgs += @('--app-suffix', $AppSuffix) }
    if ($StageApk) { $pyArgs += @('--stage-apk', $StageApk) }
    & $py @pyArgs
    if ($LASTEXITCODE -ne 0) { throw "Failed ($LASTEXITCODE) build-standalone.py" }
    return
}

if ($package.Count -ne 1) { throw 'Expected one .nup in the project root for legacy PC-pack build (or pass -Standalone)' }
$ndk30 = if (Test-Path "$env:ANDROID_HOME\ndk\30.0.16248370") {
    "$env:ANDROID_HOME\ndk\30.0.16248370"
} elseif (Test-Path 'C:\Android\Ndkr30\android-ndk-r30') {
    'C:\Android\Ndkr30\android-ndk-r30'
} else {
    throw 'NDK r30 not found'
}
$env:Path = "$ndk30\shader-tools\windows-x86_64;$env:Path"
$env:J = '6'
$py = "$env:TEMP\er-nup-env\Scripts\python.exe"
function Invoke-BuildStep([string]$tool, [string[]]$parameters) {
    & $tool @parameters
    if ($LASTEXITCODE -ne 0) { throw "Failed ($LASTEXITCODE) $tool $parameters" }
}
if (!(Test-Path $py)) {
    Invoke-BuildStep python @('-m','venv',"$env:TEMP\er-nup-env")
    Invoke-BuildStep $py @('-m','pip','install','lz4','zstandard','capstone','fonttools')
}
if ($Scan) {
    Invoke-BuildStep cargo @('build','--locked','--release','--manifest-path','decoder/Cargo.toml')
    Invoke-BuildStep $py @('survey.py')
    Invoke-BuildStep $py @('scan_shaders.py')
}
$profile = "runtime/dm/games/$env:DM_GAME"
if ($Scan) {
    Copy-Item "draft/$env:DM_GAME/*.tsv" $profile
    Copy-Item "draft/$env:DM_GAME/patches.py" $profile
}
Invoke-BuildStep $py @('runtime/dm/games/game.py','header',$env:DM_GAME,'draft/game_profile.h')
Invoke-BuildStep $py @('runtime/dm/gfx/tools/vk_android_win.py','--target','vulkan','draft/package','draft/vulkan-cache')
Invoke-BuildStep $py @('runtime/scripts/pack_android.py',$package[0].FullName,'--out','draft/android-pack','--shader-cache','draft/vulkan-cache','--shader-pkg','draft/package','-j','2')
# Two cinematic shaders are captured at runtime and absent from the static scan.
$layerTool = "import sys,runpy;sys.path.insert(0,'runtime/dm/gfx/tools');import vk_android_win;vk_android_win.install();runpy.run_path('runtime/dm/gfx/tools/shader_layer.py',run_name='__main__')"
Invoke-BuildStep $py @('-c',$layerTool,'--game',$env:DM_GAME,'--root','draft/layer','--build','--verify')
$layerPath = 'draft/android-pack/shaders/layer'
New-Item -Force -ItemType Directory -Path $layerPath | Out-Null
Copy-Item 'draft/layer/*' $layerPath -Recurse -Force
Push-Location runtime/android/app
try {
    Invoke-BuildStep .\gradlew.bat @("-PnxGames=$env:DM_GAME",'-PnxPackEngine=fake',"-PnxPython=$py",'--max-workers=3','assembleDebug')
    Copy-Item build/outputs/apk/debug/nxnative-debug.apk "$PSScriptRoot/draft/ER-test.apk"
} finally { Pop-Location }

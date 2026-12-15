# Rebuild from the local Banana Native v0.3.54 checkout and this game's package.
# No device operations. Outputs go to draft. Use -Scan to regenerate the profile.
param([switch]$Scan)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path = "$env:ANDROID_HOME\ndk\30.0.16248370\shader-tools\windows-x86_64;$env:Path"
$env:PYTHONUTF8 = '1'
$env:DM_GAME = '0400F5802371E000'
# The profile is copied into dm/games below. The packer rejects two copies
# of the same build's patch definitions on its search path.
Remove-Item Env:DM_GAMES_DIR -ErrorAction SilentlyContinue
$env:J = '6'
$py = "$env:TEMP\er-nup-env\Scripts\python.exe"
$package = @(Get-ChildItem -File *.nup)
if ($package.Count -ne 1) { throw 'Expected one .nup in the project root' }
function Invoke-BuildStep([string]$tool, [string[]]$parameters) {
    & $tool @parameters
    if ($LASTEXITCODE -ne 0) { throw "Failed ($LASTEXITCODE) $tool $parameters" }
}
if (!(Test-Path $py)) {
    Invoke-BuildStep python @('-m','venv',"$env:TEMP\er-nup-env")
    Invoke-BuildStep $py @('-m','pip','install','lz4','zstandard','capstone')
}
if ($Scan) {
    Invoke-BuildStep cargo @('build','--locked','--release','--manifest-path','decoder/Cargo.toml')
    Invoke-BuildStep $py @('survey.py')
    Invoke-BuildStep $py @('scan_shaders.py')
}
$profile = "BananaNative/dm/games/$env:DM_GAME"
New-Item -Force -ItemType Directory -Path $profile | Out-Null
Copy-Item "draft/$env:DM_GAME/*.tsv" $profile
Copy-Item "draft/$env:DM_GAME/patches.py" $profile
Invoke-BuildStep $py @('BananaNative/dm/games/game.py','header',$env:DM_GAME,'draft/game_profile.h')
Invoke-BuildStep $py @('BananaNative/dm/gfx/tools/vk_android_win.py','--target','vulkan','draft/package','draft/vulkan-cache')
Invoke-BuildStep $py @('BananaNative/scripts/pack_android.py',$package[0].FullName,'--out','draft/android-pack','--shader-cache','draft/vulkan-cache','--shader-pkg','draft/package','-j','2')
# Two cinematic shaders are captured at runtime and absent from the static scan.
$layerTool = "import sys,runpy;sys.path.insert(0,'BananaNative/dm/gfx/tools');import vk_android_win;vk_android_win.install();runpy.run_path('BananaNative/dm/gfx/tools/shader_layer.py',run_name='__main__')"
Invoke-BuildStep $py @('-c',$layerTool,'--game',$env:DM_GAME,'--root','draft/layer','--build','--verify')
$layerPath = 'draft/android-pack/shaders/layer'
New-Item -Force -ItemType Directory -Path $layerPath | Out-Null
Copy-Item 'draft/layer/*' $layerPath -Recurse -Force
Push-Location BananaNative/android/app
try {
    Invoke-BuildStep .\gradlew.bat @("-PnxGames=$env:DM_GAME",'-PnxPackEngine=fake',"-PnxPython=$py",'--max-workers=3','assembleDebug')
    Copy-Item build/outputs/apk/debug/nxnative-debug.apk "$PSScriptRoot/draft/ER-test.apk"
} finally { Pop-Location }

# REDMAGIC 11S Pro test build

## Standalone Play APK

### Experimental 60 FPS timing

In **Performance → Speed**, enable **60 FPS timing** and restart the game. Leave the separate frame rate cap at 60 fps. The switch defaults to off. On Tarnished Edition 1.0.1 it changes mode 13 from 25 ms to the game's 16.67 ms timing in the loaded image. It leaves the other modes alone.

On the REDMAGIC with 1080p output, Dynamic rendering and frame generation off, the title screen went from 40 to 60 FPS. A copied save in Limgrave still ran around 30 FPS with 26–30 ms of GPU work in typical frames. The play timer advanced 60 seconds over 60.4 seconds of wall time. This checks the timer only. Combat and cutscene timing still need testing.

### Limgrave frame pacing

With 60 FPS timing, a 60 FPS cap, native frames and a 60 Hz display, Turnip sometimes spends more than 10 ms per frame presenting while holding the graphics queue lock. If 12 frames take 390–410 ms with over 60 ms spent presenting, the renderer lets other work use the queue for 14 ms between submitting the copy and presenting it for six frames. This can temporarily increase latency. After three consecutive unsuccessful adjustments it waits 120 frames before sampling again. Set `DM_ER_PACING=0` to disable the adjustment.

Tests used a copied save in Limgrave, Turnip Gen8 V39, 1080p Dynamic and `DM_VK_PRESENT_PREWAIT=0`. On the initial test build, looking down at the Site of Grace gave 30.05 FPS before enabling the adjustment and 40.37 and 40.93 FPS in two subsequent 110-frame captures. SurfaceFlinger measured 39.89 FPS over 89 intervals. Facing the open landscape gave 28.22 FPS and 31.93 ms of GPU work.

The build with the cooldown initially stayed around 30 FPS. After a small camera adjustment, SurfaceFlinger measured 32.98 FPS across 89 intervals. These short tests show that the game can display more than 30 native frames per second. They do not establish a sustained rate in combat or while travelling.

### Limgrave landscape shader test

The main geometry pass used a 1152×648 viewport within 1920×1080 targets in both captures. To check the viewport, set `DM_VK_RT_LOG_LINES=2200` and then `DM_VK_RT_LOG=1920x1080` after loading the scene. Look for `vp` in the draw records for fragment shader `1a168d4a5f0a7841`. The scissor and target sizes alone overstate the active area here. Disable the log during timing captures.

Moving 60 instructions past the first discard in the optimized shader left the three texture samples in place. The original averaged 29.08 ms of GPU work and 29.98 FPS over 224 frames. The override averaged 29.76 ms and 29.52 FPS over another 224 frames. The camera angle differed slightly and draw counts averaged 1646 and 1618 respectively. The override showed no clear benefit and was removed.

### Masked color targets on Turnip

In Limgrave, the game binds six color targets in eight slots. When writes to slots 3 through 5 are masked at pass start, the renderer can bind just the first three. It restores the full set before a draw writes to the others. Pending clears keep all targets. Set `DM_ER_TRIM=0` to disable this optimization.

With a fixed camera facing the open landscape, five interleaved 96-frame captures per setting on the test build gave the following results at 1080p Dynamic with frame generation off.

| Pass start | GPU ms/frame | FPS | 95th percentile frame time | Draws/frame |
| --- | ---: | ---: | ---: | ---: |
| All targets | 31.27 | 28.76 | 37.48 ms | 1626 |
| Masked targets omitted | 30.78 | 29.46 | 36.48 ms | 1626 |

Switching back to fewer targets within an open pass added about 15 passes per frame for another 0.06 ms of GPU savings in a shorter run. The build only trims at pass start. These measurements cover a stationary view. Combat, travel and other areas remain untested.

### Turnip render pass reuse

The game records copies of texture objects when it binds render targets. The Turnip renderer now checks the bound image serial when a snapshot address changes. The texture views must still match. Set `DM_ER_RT_SERIAL=0` to compare against address matching. Run `python gpu-steps.py <log> --site` on a full GPU step capture to see which source line closed each pass. Older logs point to the shared barrier inside the pass ending function.

On the REDMAGIC 11S Pro with Turnip Gen8 V39, 1080p Dynamic, 60 FPS timing and frame generation off, five captures per setting covered two stationary views in Limgrave. Each setting had 538 frames.

| Matching | Passes/frame | GPU ms/frame | FPS | 95th percentile frame time |
| --- | ---: | ---: | ---: | ---: |
| Address only | 216.3 | 31.27 | 28.27 | 38.07 ms |
| Address or serial | 181.5 | 30.67 | 28.71 | 37.71 ms |

These are short tests. Combat, transitions and longer sessions still need checking. A separate diagnostic restricted drawing to a 128-pixel square and reached 56.6 FPS over five seconds in gameplay. This measures frame submission with an incomplete picture. It does not measure simulation speed or normal gameplay performance. The full picture often held at 30 FPS even with 24–26 ms GPU time. The cause of that pacing remains open.

### Earlier Vulkan submissions on Turnip

In Limgrave, a long submission included a 4096-square depth pass and a six-color pass. With both draw thresholds at 600, the renderer often stopped in the middle of the six-color pass. Setting `DM_VK_CHUNK=256` lets the GPU start work at an earlier pass boundary. The separate mid-pass threshold `DM_VK_CHUNK_PASS` stays at 600. Set `DM_VK_CHUNK=600` to reproduce the old behavior.

For the warm-phone comparison, the REDMAGIC reported a battery temperature of 43 °C. At the same gate with 1080p Dynamic and native frames, the original threshold averaged 19.19 FPS over 216 frames. The earlier submission averaged 20.86 FPS over 288 frames. The 95th percentile frame time fell from 56.36 to 52.13 ms. The app requested 120 Hz for both settings and the panel stayed at 60 Hz. The final build leaves the display request unchanged.

With the normal 60 Hz request restored, two 86-frame captures per setting in the gate view ran in the order 600, 256, 256, 600. Mean FPS rose from 28.60 to 29.99, GPU time fell from 30.52 to 30.08 ms and the 95th percentile frame time fell from 37.48 to 35.76 ms. Each setting had two frames over 40 ms. No whole frame reached the 16.67 ms budget. These measurements cover a stationary view only.

### Profiling the open landscape in Limgrave

Use `DM_VK_GPUPROF_SPLIT=1` and `DM_VK_GPUPROF=24` for a few seconds, then set both to zero. Run `python gpu-steps.py <log> --split` to rank shader pairs. The profiler splits passes between draws, which changes the workload. It subtracts an estimated minimum cost for each pass shape. Treat the results as a way to prioritize tests. Measure FPS and GPU time separately with profiling off.

In eight profiles facing the landscape near the gate, the pair `9a87cac8c0132868/1a168d4a5f0a7841` averaged 130 draws, 493,377 vertices and 3.27 ms above the estimated minimum per frame. The fragment shader has three discard instructions. Forcing early depth writes could change which surfaces remain visible.

At 1080p Dynamic with Turnip Gen8 V39, the 600-draw mid-pass threshold averaged 29.70 FPS and 30.40 ms GPU time across 480 frames. The 300-draw setting averaged 29.87 FPS and 30.38 ms across 288 frames, and its 99th percentile frame time rose from 39.13 to 43.10 ms. The 1024-draw test in a separate run fell to 27.50 FPS. Optimizing four SPIR-V modules with `spirv-opt -O` yielded 28.87 FPS and 30.97 ms GPU time over 210 frames after restarting. Camera placement and lighting differed slightly between launches. None of the overrides were retained.

### Output and 3D render resolution

In the game card, open **Performance → Picture**. Output resolution sets the framebuffer for the whole picture. 3D render resolution controls the scene as a percentage of each output dimension. Both apply on the next game launch. Default output is 1920 × 1080 and the default scene setting is Dynamic.

On the REDMAGIC, the 1.0.1 build produced these gameplay viewports in Limgrave. Check the swapchain with `WindowInitialize` and the geometry viewport with `DM_VK_RT_LOG` at the output size. The game rounds each viewport dimension to the nearest multiple of four.

| Output | Scene scale | Measured 3D viewport |
| --- | --- | --- |
| 1280 × 720 | 62.5% | 800 × 452 |
| 1600 × 900 | 75% | 1200 × 676 |

### Shader preparation

Current builds require all 21,258 profile shaders before Play. On a fresh install, verify that preparation offers no skip option and that a paused job resumes. On an upgrade, verify that a complete, compatible library opens without rebuilding and an older code-only install requires shader preparation. Earlier notes about optional preparation apply to older builds.

### GPU timing and visibility checks

Run `python gpu-steps.py draft/phone/0400F5802371E000-20261214-181907.log --first 10015 --last 10081` for the seven complete profiled frames in the gate view. The 31.32–32.42 ms totals include instrumentation. The largest group (two 1080p colour attachments and depth) took 8.10 ms across about 44 steps. The 4096-square depth group took 4.62 ms and the six-colour 1080p group took 3.91 ms. Target dimensions describe allocations, not active viewport sizes. A step can include earlier compute commands. The optional --shader grouping uses only the first listed shader pair, so do not assign a whole step's cost to an individual shader.

The 182741 log contains the read-only depth test, dropped after it saved no meaningful work, and 240 consecutive samples-passed reports forming 120 pairs. The 183040 build supports DM_ER_PAIRED_OQ=1 for this title. Each observed pair has its first record at offset 64 modulo 128 and its second 16 bytes later. The option counts the actual draws between those records and skips counting outside the pair. If the pattern changes it falls back to cumulative counting. Absolute sample totals can differ, and other locations may use the counter differently. Default off. The phone's previous DM_VK_PRESENT_PREWAIT=0 setting remains separate.

### Stormveil fog gate driver tests

After restoring Turnip, six alternating captures of 112 frames each (181907 log) showed fewer long frames with DM_VK_PRESENT_PREWAIT=0. The default averaged 27.03 FPS, with 36 of 336 frames over 40 ms. Disabling the extra wait averaged 27.58 FPS, with 7 of 336 over 40 ms. The GPU still averaged about 32.2 ms. The renderer retains its Vulkan semaphore dependency. This was a stationary comparison on one phone. The REDMAGIC has this change live and in Android/data/dev.nxnative.android.play/files/env-0400F5802371E000.txt. Remove just that line and restart to restore the default. The APK itself retains its existing default.

On the REDMAGIC, the restored camera at the gate showed about 570 draws each frame. Compare against that view, not the earlier hallway. Capture order in the 181344 log matters because the Turnip driver options were changed through its private debug file outside the renderer. The first ten 112-frame runs used sysmem, automatic, gmem, automatic, sysmem, automatic, nobin, forcebin, sysmem with nobin, automatic. All except gmem averaged 26.29–26.74 FPS. The gmem capture overlapped the return to automatic, so use the steady 5-second interval ending at frame 2147 for that mode (12.2 FPS). Draw instancing gave 26.63 FPS. Removing the presentation gate wait increased p95 time to 59.61 ms from 41.31 ms with the normal wait.

The Qualcomm system driver (181736 log) rendered full-screen fog in gameplay. DM_VK_LRZ_TOUCH=1 left horizontal stripes. See draft/sys-check3.png and draft/sys-lrz.png. Exclude those timings from comparisons. All driver overrides were temporary. The pretest save copy is in draft/pre-turnip-memory-save.

### 2026-12-14 native rendering tests

Rebuild with `python build-standalone.py`. The title profile sets a 60 FPS ceiling. Turnip Gen8 V39 and SGSR1 stayed selected, with DM_LSFG=0. The final APK uses 12 Vulkan submission slots for this title. The live DM_VK_SUBMIT_DEPTH override accepts 8 through 12, with 8 as the original baseline.

The Stormveil Castle hallway used a 1920×1080 output on the 2688×1216 display. Main geometry draws used 1172×660 and 1152×648 viewports in two samples. These are snapshots of dynamic resolution. The 1536×864 initialization message alone does not identify the gameplay viewport.

Run `python frame-report.py draft/phone/0400F5802371E000-20261214-180119.log draft/phone/0400F5802371E000-20261214-180634.log` for individual captures. In the first log, three 112-frame samples per setting showed 16 frames over 40 ms at depth 8 and 3 at depth 12. Larger depths were inconsistent. In the installed build, the first three default captures averaged 29.39–29.57 FPS with 25–30 ms GPU time per frame. A subsequent pair measured 27.44 FPS at 8 and 30.04 at 12, with worse 99th percentile latency at 12. The short stationary tests do not establish a sustained gain during traversal or combat.

The active standalone save was restored from the original test app's committed save in draft/saves-before-test-removal/original/0400F5802371E000. All 12 files matched before launch. The previous standalone save is preserved in draft/standalone-before-restore on the PC and Android/data/dev.nxnative.android.play/files/pre-restore on the phone. The restored character loaded into Stranded Graveyard.

Use this variant for phone testing. The test-phone.ps1 helper launches the registered title through dev.nxnative.android.play/.Launch or collects the existing session's log if it is already running. The REDMAGIC has Turnip Gen8 V39 selected. The sole NUP is /storage/emulated/0/Games/ER-0400F5802371E000.nup. The file picker linked it to the existing game card. The 233304 log and draft/stand-moved-title.png confirm launch after the move. The earlier test app was uninstalled. Verified pre-removal save backups are under draft/saves-before-test-removal/original and draft/saves-before-test-removal/standalone. The standalone app retains its own saves.

Use draft/ER-Standalone.apk for a fresh installation. This is an unofficial debug-signed ARM64 Android 13+ Play variant of Banana Native v0.3.54, package dev.nxnative.android.play. It includes the Elden Ring profile, Android packer, archive decoder, shader translator, renderer fixes and StevenMXZ's Turnip Gen8 V39. Supply your own original 1.0.1 NUP. No game package, prepared game code, compiled game shaders or saves are bundled.

1. Install the APK and open **Banana Native**. The existing **Banana Native test** app is independent.
2. Tap **+**, select the NUP option and choose the local file. Keep the file in place. No broad storage permission is required for the file picker.
3. Leave **Also build all shaders now** off. Tap **Prepare**, wait for completion and press **Play**. Initial scenes can look incomplete while shaders build.

The Turnip update installs the bundled driver in the app's private storage on first launch. On an Adreno 8xx device, open the game card and choose **Performance → GPU driver → Turnip Gen8 V39** to use it. The system driver remains the default. The APK installed on the REDMAGIC matches draft/ER-Standalone.apk.sha256. The extracted library matches the one used in the earlier test app. See draft/turnip-options.png. The rebuild uses draft/Turnip_Gen8_V39.zip from the phone and verifies its SHA-256 before packaging.

On the REDMAGIC the app read a separate, checksum-verified copy in its own files/games directory, selected through the extra local file option under **+**. This uses about 44.3 GB extra on this phone. No prepared pack or save was copied into the Play app. Both modules prepared on the phone matched draft/verified-pack.sha256. The final APK was installed over the prepared Play variant after an optional full-scan indexing fix. It built shaders on demand with the Qualcomm system driver and reached the title screen (draft/stand-title.png). The full shader scan was checked separately on Windows with the same scanner and the Windows build of the decoder. It matched the profile's tables for 21,258 shaders and 9,940 pairs. The Android full shader build, system file picker route, world gameplay with this variant and other phones remain unverified.

For development only, python build-standalone.py rebuilds this APK from the modified checkout, the local v0.3.54 release in draft/bn-original.apk and the existing toolchain. It requires the aarch64-linux-android Rust target and fontTools in the project virtual environment. The stage uses the original release's native packer libraries and Python runtime. Gradle checks the embedded translator's source digest. The scanner includes DCX/BND4/CGSB support adapted from bf88eb1 and loads the project's Rust decoder on Android.

## Earlier PC-prepared test APK

The following historical notes describe the removed debug app dev.nxnative.android. That APK required the separate PC-prepared pack and the original .nup. Its on-device packer was disabled.

## Site of Grace

### Guidance trail in Stormveil Castle

The two-point ribbon uses hull shader `27118db06d5185c0` and domain shader `a64f3eff8e916f39`. The hull sets four outer levels and two inner levels. When the game provides no explicit mode, the renderer now uses quads with equal spacing and clockwise order for this pair. Look for `patch draw: size 2 mode 0x49` in the log.

With the camera fixed in the corridor, `DM_ER_GRACE_QUADS=0` reproduced the triangular gaps. Restoring the default `1` showed continuous gold strands and individual sparks. Local screenshots are `draft/grace-triangles-before.png` and `draft/grace-quads-after.png`.

### Earlier floating flame test

The installed APK matches draft/ER-grace.apk, draft/ER-test.apk and draft/verified-apk.sha256. This custom debug build uses [Banana Native](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative) v0.3.54 (41b24b4) with Vulkan tessellation changes adapted from bf88eb1. Android reports the debug version name 0.1-bringup.

The previous renderer skipped all patch draws. The update records NVN patch size and uses it for the Vulkan pipeline, with domain origin and execution modes handled by the renderer. The 225733 log shows one-control-point effects from gxffxshader, including 6f3aed12098ea642. At frame 2400 the log showed 643 graphics and 23 compute pipelines with zero failures. The floating flame is visible at Stranded Graveyard from two angles in draft/grace-result.png and draft/grace-lit.png. Compare draft/grace-1.png.

This test used grace-test-01, a copy of the regular save. The launch override was removed and the next full launch uses the regular save. The previous APK is preserved as draft/ER-visibility.apk.

## Visibility while moving

This title reads cumulative samples-passed counters without sending a reset. The original renderer returned 1 for every read, so a difference between successive values was always zero. The updated Vulkan renderer begins measuring at the first report for this game. Subsequent reports count samples between reads.

The 223923 log shows synthetic values before the change. The 224403 log shows GPU queries running and no synthetic counter reports in the outdoor sample. Some individual draws were still skipped. The player confirmed objects stayed visible while moving the camera. See draft/before-visibility.png and draft/outside-after.png. The chapel and nearby exterior ran at about 30 FPS. The regular save matched its pre-test checksums.

## New Game and Continue

- The original New Game crash after character creation occurred at main+0x2c99688. The log ending in 192838 shows the 1152 MiB texture pool filled before a 960 by 540 HDR allocation.
- The active profile allocates 896 MiB to pool 1 and 1792 MiB to pool 3, keeping the total at 2688 MiB. The two changed defaults are specific to this build. See draft/0400F5802371E000/patches.py.
- Continue on a copy of the saved character passed the failed allocation. The cinematic initially had subtitles over black. The runtime captured two shader requests in draft/layer/req. Both translated and validated on the PC. The running game loaded the extra layer and displayed the artwork. See draft/intro4.png.
- A subsequent Continue on the test copy reached the chapel. The virtual stick moved the character to the door and the Open prompt appeared. The Vulkan log ending in 223923 reports about 30 FPS in this room. See draft/world-live.png and draft/world-door5.png. Performance elsewhere remains unverified. The renderer reports skipped tessellation draws and some texture view format fallbacks. Later gameplay stability is unknown.
- The test session used test-world-01. Its temporary override was removed after launch. Fully exit the game and relaunch to use the normal save in saves/0400F5802371E000. The two save folders are independent.
- The PC copy in draft/android-pack matches the device for the files listed in draft/verified-pack.sha256, including the cinematic shader library. The APK also matched. Do not uninstall to update.

## Verified startup on 13 December 2026

- The current device configuration uses app-local Turnip Gen8 V39 from the phone's Downloads folder. The Vulkan log identifies Mesa 27.0.0-devel, Vulkan 1.4.367. The Android system driver was untouched.
- See draft/title.png and draft/after-title.png. Touching A at the title prompt displayed the agreement. The main menu appeared afterward with New Game highlighted, as seen in draft/main-menu.png. Title-screen performance was about 40 FPS.
- The original 512 MiB texture pool filled during startup. A temporary empty-image workaround displayed a logo and then crashed at the HDR render target on both Qualcomm and Turnip. That workaround is absent from the current pack.
- The intermediate 1536 and 1152 MiB split got through the menu but exhausted texture space on New Game. The final split was tested with Turnip only.
- The launcher can start the registered game from its library. No temporary environment file is needed. Test runs used direct ADB commands. PowerShell script execution is disabled on this PC, so test-phone.ps1 has only been syntax checked. It stops the debug app before launching. Avoid interrupting an active save.

## Earlier results before the graphics pool change

- The app presented 600 frames in its standalone graphics test. See draft/phone/selftest-20261213-184555.log.
- The original package and the device copy match by SHA-256. The installed Vulkan library also matches the PC copy.
- The main executable and 12 shader archives yielded 21,258 shaders. One unmatched control section in main was skipped. The translator validated 30,564 SPIR-V modules and reported unresolved buffer slots in 33 shaders. There is no evidence yet tying them to the startup crash.
- The initial heap allocation failed. Reporting 86 MiB of module usage in the game profile allowed startup to proceed. The runtime accounts for large BSS separately.
- Six subsequent runs hit SIGSEGV at main+0x18cb844 reading address 0x40 during menu initialization. The display showed the touch overlay over black. No gameplay FPS measurement exists.
- MENU_Load_00004 appeared in the crash data and in the menu texture index. The latest test used loose menu/low files, confirmed by the file descriptor in draft/phone/0400F5802371E000-20261213-191203.log, with the same crash. The temporary overlay and env.txt have been removed. All 118 files checked directly in menu and menu/low matched their NUP hashes.
- The trace linked these failures to graphics pool exhaustion. Missing optional file probes alone did not establish a cause.

## Reproduce

Use build.ps1 in PowerShell with the existing local folders. The optional -Scan flag regenerates the profile and shader package using the scanner worktree at bf88eb1 and the local Rust decoder. The runtime and translator use BananaNative v0.3.54 at 41b24b4. The development branch's translator did not match its source lock. The tagged release passed the checks. The combined script is provided for rebuilding. Its individual stages were run separately.

The device stores games/ER-0400F5802371E000.nup and packs/0400F5802371E000 under Android/data/dev.nxnative.android/files. Uninstalling the debug app removes app-specific files, including saves. Keep the original PC package. The test launcher accepts debug control intents and should be used only for development.


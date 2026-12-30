# REDMAGIC 11S Pro test build

## Switch 2 startup in the dual APK, 30 December 2026

Tested on NX809J with Tarnished Edition 1.0.1, Turnip Gen8 V39, the same picked
NUP, a warm pipeline cache, Skip intro logos and 60 FPS timing enabled, and a
30 FPS cap. Each run started a fresh game process from the warm launcher via
`adb shell am start -W -n dev.eldennative.android/.Launch --es title_id 0400F5802371E000`.
Stop at the title screen through the in-game panel before each repeat.

| Build | Seconds to visible title, in run order | Median |
| --- | --- | --- |
| Dual with logo skip | 11.73, 11.50, 17.58 | 11.73 |
| Dual with startup changes | 10.01, 10.67, 10.00 | 10.01 |

Times are approximate, from launch to the first sample showing the gold title.
Samples were about 0.6–0.9 seconds apart. At 2688 × 1216, sample every fourth
pixel in both axes over x=485..2189, y=288..477. Count pixels where red exceeds
90 and blue is below 82% of red. The threshold was 2,200 pixels. The slow
baseline stayed in portrait for several seconds. This test does not establish
a fix for that delay.

Check the host log for one NUP index and `fs rom: reusing boot_param NUP index`.
Only raw, identical descriptor-backed mounts qualify. With these settings,
the first 150 presents can run at 60 Hz. Frame 151 returned to 33.3 ms.
The warm Vulkan cache was written on the normal save interval.
Cold shader preparation and loading a save were outside this measurement.

## Standalone Play APK

### ZeroFG and ZeroPacer on Android

The standalone build uses the engine, headers and precompiled shaders from
[ZeroFG 1.3.0](https://github.com/hy300leosquizz-ctrl/ZeroFG/tree/1e4b887c535d68d94051a9603026d04f60994e0b)
in `runtime/dm/third_party/zerofg`. The same build switch as LSFG includes
both engines. ZeroFG uses Vulkan and requires no DLL or Hexagon module.

1. Open **Performance → Frame generation**, select **ZeroFG**, enable frame
   generation and select **2×**. Leave **ZeroPacer** checked. Launch at 30 FPS
   on a 60 Hz panel. The engine can also be switched in-game. Changes to
   ZeroPacer, Snapdragon NPU and BacterIA take effect on the next launch.
2. Check the game log for `ZeroFG 1.3.0` and `ZeroPacer on`. After 300 frames,
   check how many frames used display timestamps. Without timing feedback,
   the renderer falls back to evenly spaced interpolation phases.
3. Load the Stormveil gate save. Check that the HUD shows **ZeroFG** when
   generating and **ZeroFG idle** during warm-up or when no interpolation
   is scheduled. Pan the camera and compare the log with SurfaceFlinger.
4. Quit normally. Repeat with ZeroPacer off to check fixed interpolation.
5. With a valid Lossless.dll installed, start with ZeroFG. During gameplay
   open **Performance → Frame generation** and select **LSFG**. Check the
   HUD and performance status and verify the saved LSFG flow, shader and
   NPU settings. Switch to ZeroFG and back again without restarting. Check
   that the log records each engine change and that the shader library is
   decoded only once. Quit and confirm the launcher retained the last choice.
6. Without Lossless.dll, the in-game LSFG option should be disabled and
   ZeroFG should remain available.

For standalone timing checks, compile `tools/inline_pacer_check.cc` in the
ZeroFG directory with C++20 and the engine's `include` directory. The NDK
arm64 build passed on the REDMAGIC 11S Pro.

### Snapdragon LSFG at Stormveil, 16 December 2026

For the NPU build with BacterIA, use the [DroidDeck DSP pin](https://github.com/Droid-Deck/DroidDeck/blob/174833df740d93871a39d3d227bb2993a79a392f/tools/lsfg-npu/release.env).
In Ubuntu 24.04 or WSL with clang-18, lld-18 and binutils installed, run
these commands from the checkout root.

```bash
set -e
mkdir -p draft/hexagon-src
curl -fsSL https://github.com/daniel-h-0/lsfg-hexagon/archive/a931d0b05e6b8ed8520fa049ba0417f491e493a2.tar.gz -o draft/hexagon.tar.gz
echo 'ca91f980f6fdb04d1bd0b4856ce9f43c446df728ada94dc1170fb30c5367b8cf  draft/hexagon.tar.gz' | sha256sum -c -
tar -xzf draft/hexagon.tar.gz --strip-components=1 -C draft/hexagon-src
CLANG=clang++-18 LLD=ld.lld-18 bash draft/hexagon-src/build_dsp.sh draft/hexagon-out
echo '9f5082b66836784283cbe0d3f289b2db37c57c5e740b84474a74aaa4678eb539  draft/hexagon-out/libthorflow_skel.so' | sha256sum -c -
cp draft/hexagon-out/libthorflow_skel.so draft/
```

Run `python build-standalone.py` on Windows. The builder checks the DSP
library again. Omit `draft/libthorflow_skel.so` for a GPU-only build.

#### HUD protection (BacterIA)

With LSFG, Fixed 2×, Performance and Snapdragon NPU selected, turn on
**HUD protection (BacterIA)** and relaunch. Confirm the log reports
`BacterIA enabled` and a 120-frame average. The option defaults off.
If the DSP lacks support, either dimension is not divisible by four, or
the estimated work exceeds 80% of the frame interval, LSFG continues
without HUD protection. The app overlay is drawn after interpolation.

At Stormveil with 1080p output and 50% flow, 120-frame DSP averages
were about 12.5 ms with protection and 9.6 ms without. Three early
camera pans measured 50.7, 50.7 and 32.2 displayed FPS. After disabling
and re-enabling protection, each set of three pans measured about 60 FPS.
These short runs do not isolate the cause of the early dips.

#### Baseline before adding HUD protection

1. Import your own `Lossless.dll`. In **Performance → Frame generation**,
   select fixed 2×, Performance, 50% flow and **Use Snapdragon NPU (experimental)**.
   Launch at 1920×1080 with a 30 FPS cap. Adaptive mode, Quality, higher
   multipliers and resolutions above 1080p use the GPU.
2. Confirm the NPU path and 960×540 flow resolution in the performance panel.
   Pan left and right at the Stormveil gate. Compare native FPS in the log
   with actual presentation timestamps from SurfaceFlinger for the game surface.
3. On the REDMAGIC 11S Pro at 60 Hz, four consecutive 60-interval samples
   after a fresh launch measured 54.58, 60.03, 60.04 and 60.04 displayed FPS
   at 30 native FPS. The first sample missed six refreshes. Scheduling two
   refreshes later may add input latency. These short samples do not measure
   sustained performance or end-to-end latency.

#### Regression check for slow loads with 2× NPU generation

Use the settings above. From a fresh launch, choose Continue, wait at the
gate for 20 seconds, then use System → Quit Game and repeat Continue.
Leave LSFG enabled throughout. Check that native FPS recovers to about 30
after each load. The previous build stayed near 23 FPS after loading.
With the frame pair scheduled from the target period, the first run went
from 28.1 to 30.0 native FPS and the second from 29.4 to 30.2. SurfaceFlinger
measured 50.4 FPS early in the first run and 58.1–60.0 during camera pans.

### Stormveil render area and submission tests, 16 December 2026

The REDMAGIC 11S Pro ran Turnip Gen8 V39 at 1080p Dynamic with native frames, 60 FPS timing and a temporary 60 FPS cap. The saved 30 FPS cap and frame generation preference were overridden per launch. The camera stayed at the castle gate. Each render-area variant used eight interleaved 112-frame captures. Display rates come from separate SurfaceFlinger samples immediately before each capture.

| Passes bounded by the viewport | GPU ms/frame | Native FPS | Displayed FPS | Frame p95 |
| --- | ---: | ---: | ---: | ---: |
| None | 27.24 | 30.09 | 30.02 | 34.93 ms |
| Geometry with three or more colors and depth | 27.22 | 30.00 | 29.99 | 34.98 ms |
| Color and depth | 27.22 | 29.99 | 29.96 | 34.89 ms |
| All eligible color passes | 27.19 | 30.04 | 30.02 | 34.98 ms |

The test restricted the area only for eligible filled triangles with no pending clears and reopened the pass for a draw that could reach outside it. A separate GPU profile confirmed a 1408×800 render area on the 1920×1080 geometry targets. The six-color pass still took about 4.5 ms. The trial code was removed.

In a separate 36-capture run, 16 submission slots initially appeared faster than 12. Reducing the depth back to 12 also reached 33 FPS when the renderer switched from about 149 to 134 passes per frame. The follow-up showed frequent long frames at depths 16 and 17. Compare matched workloads within short time windows. Even with the camera fixed, draw counts, passes and GPU times changed over longer runs.

### Stormveil presentation trials, 16 December 2026

At the gate on the REDMAGIC 11S Pro, Turnip Gen8 V39 exposed one graphics queue. The display ran at 60.05 Hz. Both tests used native frames, 1080p output, dynamic scene resolution, 60 FPS timing and a temporary 60 FPS cap. Each setting had two 96-frame captures in opposite sweep orders.

- Waiting for the copy fence outside the queue lock with budgets of 0, 4, 8, 12 and 16 ms produced 30.00–30.02 FPS. The 12 ms budget reduced time inside the present call from about 10.7 to 6.3 ms, but the wait moved earlier in the frame.
- FIFO and MAILBOX, each with the minimum requested image count and one extra requested image, produced 30.02–30.19 FPS in the renderer. Android allocated 4–6 images. Both MAILBOX requests yielded five images during the sweep. GPU time averaged 27.16–27.32 ms per frame.
- A separate SurfaceFlinger check sampled the last 40 display intervals after each mode settled, starting and ending with FIFO. All five samples measured 30.02 FPS. Initial mode-switch traces contained gaps and were excluded from this check.

Neither trial improved sustained display throughput. The trial code was removed. A 60 FPS target allows 16.67 ms per frame, so the measured GPU work alone exceeds the budget by about 10.5 ms.

### Stormveil vertex shader trial, 16 December 2026

On the REDMAGIC 11S Pro with Turnip Gen8 V39, the local test switched between four pipelines for vertex shader `af8212f15c985365`. Output stayed at 1080p with dynamic scene resolution, native frames, 60 FPS timing and a temporary 60 FPS cap. The camera stayed at the gate. Both sweeps followed 0, 1, 2, 3, 3, 2, 1, 0. Each row covers 192 frames with profiling off and 24 separate timestamp profiles of the 4096×4096 depth pass.

| Variant | Depth pass mean | GPU ms/frame | Native FPS | Frames over 40 ms |
| --- | ---: | ---: | ---: | ---: |
| 0 Original | 4.282 ms | 27.33 | 29.96 | 1 |
| 1 Three aligned vector reads for twelve matrix components | 4.213 ms | 27.29 | 30.03 | 3 |
| 2 Signed division by 13 after the original integer multiply | 4.241 ms | 27.13 | 29.96 | 4 |
| 3 Both changes | 4.257 ms | 27.42 | 29.99 | 7 |

All variants passed SPIR-V validation and the device logged the expected vertex input conversion (unsigned mask 0x2). A host check of the original quotient calculation covered magnitudes 0 through 2³¹. The matrix indexing check covered 100,007 inputs including wraparound. No variant showed a meaningful frame rate gain. The test hooks and replacement modules are excluded from the app.

Use `python gpu-steps.py draft/gpu-gate-03/game.log --compare DM_ER_VERTEX_TRIAL --target "4096x4096x1 d:124"` for the local trace. Use `python frame-report.py draft/gpu-gate-03/game.log` for the unprofiled captures. For other trials, substitute a live switch from the log and an exact pass label. The comparison matches switch changes to GPU frame numbers because the timing records arrive later. Frames without the pass contribute zero to the mean.

### Stormveil reflection and depth tests, 16 December 2026

With the gate in view, set `DM_VK_BIND_LOG=51a67c67f88d8708,d786007768e70bee,612ec2159ad1daeb` briefly and clear it. Run `python gpu-steps.py <log> --bindings` on the log from one launch. The report compares image serials across bindings. The log samples only the first 12 matching draws and 12 dispatches. An empty report cannot establish independence.

Compute shader `51a67c67f88d8708` used changing input cubemaps and bound serial 1496 for writing at slots 3–9. Slot 10 was unbound. Fragment shader `d786007768e70bee` sampled the same 64×64 cubemap at binding 269 through a different texture ID. Preserve the alternating order to avoid overwriting results before a draw uses them.

Five complete depth passes in the first trace each had 418 draws whose viewports fit in the upper half of the 4096×4096 target. A local Turnip trial bounded the render area to 4096×2048 for compatible triangle draws. GPU timestamps confirmed the smaller area. The median pass took 3.965 ms at full size (27 observations) and 3.966 ms at half size (20 observations). The trial code was removed. The profiler now includes the render area when it differs from the target size.

Each row below combines two 96-frame captures with profiling off, in A/B/B/A order within each comparison. The scene workload varied over time. Compare within each pair only. Output stayed at 1080p with dynamic rendering, native frames and a temporary 60 FPS cap.

| Trial | FPS | GPU ms/frame | Frames over 40 ms |
| --- | ---: | ---: | ---: |
| Original depth area | 33.04 | 27.91 | 2 |
| Upper half | 33.10 | 27.92 | 1 |
| Instancing off | 29.96 | 30.98 | 1 |
| Instancing on | 28.95 | 31.81 | 10 |

In seven later single-draw profiles, vertex shader `af8212f15c985365` led the estimates at 2.08 ms and 2.49 million submitted vertices per frame. Inspect vertex processing for this shader before making further changes to the depth target.

### Stormveil gate GPU profile, 16 December 2026

The REDMAGIC 11S Pro used Turnip Gen8 V39, 1920×1080 output, dynamic scene resolution, 60 FPS timing and no frame generation. The initial 112-frame capture averaged 30.00 FPS and 27.49 ms GPU time. Leave profiling off for performance comparisons.

Set `DM_VK_GPUPROF_LIST=1` and `DM_VK_GPUPROF=20` briefly, then return both to zero. Run `python gpu-steps.py <log> --work` to separate graphics steps from those containing both draws and compute dispatches. Add `--site` to identify the line that ended each step. Nine complete frames averaged 26.62 ms of profiled GPU work. Target sizes describe allocations and can exceed the active viewport.

| Target group | GPU ms/frame | Steps/frame |
| --- | ---: | ---: |
| Two 1080p color targets plus depth, draws only | 3.82 | 8.8 |
| Six 1080p color targets plus depth, draws only | 3.69 | 1.7 |
| Two 1080p color targets plus depth, draws and compute together | 2.97 | 19.7 |
| 4096×4096 depth only | 2.67 | 1.0 |

The mixed group repeatedly alternates compute shader `51a67c67f88d8708` with draws. Check the buffers each draw consumes before trying to combine passes. The measured time includes all work in those steps. A separate eight-frame split profile identified vertex shader `af8212f15c985365` with about 2.05 million vertices per listed frame. Splitting changes pass costs and the camera differed between runs.

In a 12, 14, 16, 16, 14, 12 submission depth sweep, each setting covered 200 frames. The respective means were 33.07, 33.21 and 31.73 FPS with 0, 4 and 9 frames over 40 ms. Keep 12. Changing the submission threshold from 256 to 128 draws moved the mean from 32.88 to 33.05 FPS.

The pacing trial checks the active cap every frame. Verify the log shows adaptive pacing enabled at explicit 60 and at the panel's 60 (stored as 0), then disabled at 30. In the second gate view, two captures per setting averaged 30.05 FPS enabled and 30.01 disabled over 220 frames each. Six frames exceeded 40 ms enabled versus zero disabled. Recheck latency before release. A separate 200-frame comparison of presentation prewait off/on gave 30.00/30.46 FPS and 46.07/51.42 ms at the 99th percentile. No tuning defaults changed.

### PR #14 local trial, 16 December 2026

The REDMAGIC 11S Pro ran the Stormveil Castle gate scene with a stationary camera, Turnip Gen8 V39, 1920×1080 output, native frames, 60 FPS timing and a temporary 60 FPS cap. Both runs used `DM_VK_PRESENT_PREWAIT=0`, `DM_ER_POOL_2032=1` and `DM_ER_RGBA8_FMTLIST=1`. The runtime confirmed modes 4 and 13 and the 656 + 2032 MiB split. The original fog fix stayed enabled.

| Submission depth | Four complete five-second samples (FPS) | Mean FPS | Median GPU time range |
| --- | --- | --- | --- |
| 24 | 31.4, 31.2, 31.5, 29.9 | 31.0 | 27.5–28.0 ms |
| 12 | 32.8, 32.9, 32.9, 33.0 | 32.9 | 28.1–28.2 ms |

Change `DM_VK_SUBMIT_DEPTH` live and exclude the interval spanning each change. Depth 24 eliminated the measured command buffer slot wait but gave no FPS gain. Keep 12 as the default. This comparison isolates depth only. Test the pool split through the Torrent cutscene and the format list on an Adreno 830 before drawing conclusions about those changes.

### Experimental 60 FPS timing

In **Performance → Speed**, enable **60 FPS timing** and restart the game. Leave the separate frame rate cap at 60 fps. The switch defaults to off. On Tarnished Edition 1.0.1 the PR #14 trial uses the game's 16.67 ms timing for modes 4 and 13, normally 33.33 and 25 ms. Check game speed in combat and cutscenes as well as the play timer. Disabling the switch and restarting restores both original values.

The earlier mode 13 only test on the REDMAGIC used 1080p output, Dynamic rendering and frame generation off. The title screen went from 40 to 60 FPS. A copied save in Limgrave still ran around 30 FPS with 26–30 ms of GPU work in typical frames. The play timer advanced 60 seconds over 60.4 seconds of wall time. This checks the timer only.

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

Rebuild with `python build-standalone.py`. The title profile sets a 60 FPS ceiling. Turnip Gen8 V39 and SGSR1 stayed selected, with DM_LSFG=0. The default is 12 Vulkan submission slots for this title. The live DM_VK_SUBMIT_DEPTH override accepts 8 through 24 in the PR #14 trial, with 8 as the original baseline.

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

## Fog beyond the portcullis

On the REDMAGIC 11S Pro with Turnip Gen8 V39, face the raised gate from the torchlit corridor. Watch the moving mist against the dark arch for several seconds with the camera stationary. Dropping domain shader `d82a5fa29c084adf` removed the fog. Its hull `6f3aed12098ea642` writes four outer and two inner levels, while the cached domain declares triangles. The fallback selects quads only for the four listed soft particle pairs when no mode is supplied.

In the same session, `DM_ER_FOG_QUADS=0` reproduced hard diagonal cuts and `DM_ER_FOG_QUADS=1` (default) restored continuous moving fog. Look for `patch draw: size 1 mode 0x49` on this pair. Three 84-frame captures without screen recording measured 22.73 FPS on, 22.69 off and 22.88 on with the phone warm. This scene verifies the fog pair. The other three pairs have the same shader mismatch but were not visually isolated.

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

## Arm GPU compatibility

Run the standalone build on a Mali device using System. Keep the readiness report and launch log together. Check the following before loading a save.

- With `gpu.vendor=0x13b5` and `feature.textureCompressionBC=0`, look for `MaliBridge compatibility layer active` and actual BC decode messages. Native BC devices and Turnip should skip the layer.
- When placed maps and opaque FD export fail, look for `memory.fdAlias=1` with an Android hardware buffer probe and `exported alias GPU probe: coherent both ways`. A failed probe is a compatibility failure.
- Check the title screen and a populated outdoor scene for missing textures and memory pressure. Direct decoding uses more RAM. Use `DM_VK_MALIBRIDGE=0` for a baseline run with the same driver.

### Liurnia attachment selection trial

On Turnip with DM_ER_TRIM enabled, use ctl.txt to switch DM_ER_PASS_PLAN between 0 (baseline) and 1 (experimental). The trial keeps a prefix of the six color targets based on pending clears, shader outputs and channel masks. A later write beyond the prefix starts another pass. Check the "ER pass plan per frame" log over a full 300-frame interval. Omitted slots count attachment bindings, not measured memory traffic.

REDMAGIC NX809J, stationary in Liurnia, 60 FPS selected, frame generation off, unchanged resolution. Six 112-frame captures with GPU profiling off, in order.

| Plan | FPS | GPU ms | Passes/frame |
| --- | ---: | ---: | ---: |
| Off | 30.01 | 24.96 | 180.94 |
| On | 32.62 | 25.48 | 181.72 |
| On | 32.85 | 25.47 | 182.33 |
| Off | 33.02 | 25.40 | 181.31 |
| Off | 33.19 | 25.33 | 181.30 |
| On | 32.81 | 25.40 | 182.25 |

The initial baseline remained at 30 FPS. Later baselines reached 33 FPS. The trial reopened about two trimmed passes per frame, adding roughly one pass over baseline. No GPU time saving was established. Leave the switch off. The next test should track which draws read each attachment of the repeated 1920x868 dual-color passes before changing synchronization.

### POCO 23113RKC6G renderer trials, 19 December 2026

Use the 0.27 local build, Turnip 27.0.0 R2 on Adreno 740, 1920x864 widescreen output, dynamic 3D resolution, SGSR1 and native frames. The display reported 120 Hz. Keep the camera still. Changing weather, loading, clock limits and the thermal state affect the results.

The control line `limit 60` uses the same runtime limiter as the performance panel without saving a preference. Restore the original cap after the run. It accepts integer limits from 5 to 60. Low limits are only for idle intervals between captures. Do not include those frames in measurements. Use `capture 64` after warming up and alternate test order. Wait for `ctl: capture done` before the next change. The capture ring holds at most 112 reported frames. Leave the GPU step profiler off while measuring frame times.

- `DM_ER_LOAD_FLOOR=1` lets Android control the clock on a light scene after 45 light frames. In the POCO log, KGSL switched to 0% at frame 49 and restored the requested floor during loading. It also released the constraint when Android reported thermal status 3. The percentage is the constraint sent to the driver, not a measurement of clock speed or power.
- `DM_ER_ENC_PARK=1` asks the encoder to go directly to its normal sleep path after the last batch in a submission. Compare the replay and encoder CPU times together. For short captures, use the change in each thread's schedstat runtime divided by the elapsed sampling interval. The 5-second pace logs can straddle setting changes.
- `DM_ER_MASK_SPLIT=12` lets the renderer submit a long geometry pass once 12 consecutive draws have masked color slots 3 through 5 after the first 256 draws in that part. The existing trim path then opens a three-color pass. Keep `DM_ER_PASS_PLAN=0` to isolate this experiment. Check `DM_VK_PARTLOG=1` separately to confirm when a split occurs.

In the first 30 FPS test, 180 frames per setting, the existing 600-draw threshold averaged 27.75 ms of GPU work. A fixed 350-draw split averaged 26.97 ms and removing the mid-pass split averaged 27.31 ms. The output rate stayed close to the cap.

The new submission policy was tested in Limgrave at a temporary 60 FPS limit with the encoder change off. Captures used 56 frames in baseline/test/test/baseline order and 40 frames in the reverse order. All eight captures had zero skipped draws. The phone was already warm. The camera stayed still while the scene continued to animate.

| Submission policy | Frames | Native FPS | GPU ms | Recording ms | Frame p95 ms | Draws/frame |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Existing | 192 | 25.91 | 33.01 | 37.40 | 42.12 | 1037 |
| Masked run of 12 | 192 | 27.50 | 32.35 | 34.77 | 41.19 | 1030 |

Both tables use the nearest-rank p95 from `frame-report.py`. Frames over 40 ms fell from 30 to 17 in the 192-frame samples. Run `python -m unittest test_frame_report` to check grouping by cap and exclusion of incomplete, out-of-order and mixed-setting captures.

Recording includes waits and overlaps GPU work. A separate 256-frame test of encoder parking alone averaged 25.86 FPS off and 25.87 on. The encoder and replay threads together occupied 0.560 CPU cores off and 0.532 on. These short tests do not establish a temperature change, battery saving or sustained FPS over a long session.

The local build enables the masked split, end-of-submission encoder sleep and load-based KGSL floor by default only for Elden Ring on Turnip Adreno 740. On the POCO, the part log showed the first split after 279 to 291 draws. Two further 160-frame comparisons switched the split and encoder sleep together at a temporary 60 FPS cap. Each row compares two 40-frame captures per setting in the same launch.

| Build | Capture order | Baseline FPS | Enabled FPS | Baseline / enabled GPU ms | Baseline / enabled p95 frame ms |
| --- | --- | ---: | ---: | ---: | ---: |
| Renderer | On, off, off, on | 25.58 | 27.21 | 33.04 / 33.01 | 46.83 / 41.55 |
| Renderer and overlay | Off, on, on, off | 25.76 | 27.82 | 33.29 / 32.08 | 41.33 / 41.68 |

The runs had no skipped draws. Thermal status reached 3 in both final capture windows and the clock policy released the floor. The average FPS improvement repeated, but the tail latency varied. The two launches cannot isolate an FPS gain from the overlay change.

For the Mobile layout, compare Android UI frames using `dumpsys gfxinfo dev.eldennative.android:game` before and after a stationary interval. This counter measures the controls layer separately from native game presents. On the paused title screen, about seven seconds produced 176 UI frames before and zero after. The POCO remained awake. During heavy gameplay, the overlay produced 69 frames in 5.14 seconds with no touches. Watch that input still redraws immediately and that resuming restarts the gold effects. Motion uses elapsed time, with a longer gap between decorative frames when average GPU time reaches 22 ms and the usual interval restored below 16 ms.

At a 60 FPS cap, two 48-frame captures on each side of a clock-floor comparison averaged 27.26 FPS with the governor and 27.25 FPS with the maximum clock requested. In the updated 740 profile, a headroom reading of 0.85 releases the clock request early. The request may return below 0.80. The existing profiler supplies this reading, so the renderer makes no additional headroom queries. Missing samples expire after 15 seconds. Android thermal status and GPU busy time still apply independently.

A subsequent shorter smoke test started with a cooler phone. It showed the governor taking over at frame 1021 with thermal status 0. The first 60 frames measured after loading at the saved 30 FPS cap averaged 22.59 FPS. The subsequent 60 frames at the temporary 60 FPS limit averaged 30.15 FPS. Treat these as different loading phases. Use `python frame-report.py <log>` to separate the active limits and exclude captures with missing frame records.

With partial descriptor pushes enabled separately, the driver received 41% of the descriptors in affected pushes. The comparison ended early at the temperature guard and did not establish an FPS improvement. Leave `DM_VK_PUSH_DELTA` off. The push-key cache now rotates three fixed buffers, one each for graphics, compute and the key being assembled. The old and new functions agreed for 150,000 generated calls under AddressSanitizer and UndefinedBehaviorSanitizer, including full pushes, skips, partial updates and command-buffer invalidation.

On the POCO, the isolated 32-descriptor benchmark took 81.2 ns per call before buffer rotation and 62.1 ns after. This measures CPU time in the cache routine alone. In the descriptor cache build, a 96-frame Limgrave check with the saved 30 FPS limit averaged 29.58 FPS and 27.81 ms of GPU time. Frame p95 was 38.99 ms with three frames over 40 ms, 1,122 draws per frame on average and zero skipped draws. This short check verifies the restored settings and rendering path. It does not measure sustained thermal performance.

The next build writes complete eight-byte c2 texture and sampler rows in one pass, keeping image priority at shared slots. It skips unpacking handles when both pool offsets are zero. On the POCO, 30,000 generated inputs matched the previous c2 logic byte for byte. The same comparison passed under AddressSanitizer and UndefinedBehaviorSanitizer. The isolated Android test took about 43 ns with zero offsets and 169 ns with both offsets active, down from about 471 ns. These CPU timings exclude GPU execution.

With this change installed, another 96-frame Limgrave check at the saved 30 FPS limit averaged 29.75 FPS and 27.99 ms of GPU time. Frame p95 was 33.54 ms with two frames over 40 ms and no skipped draws. The two capped runs are smoke tests. They do not isolate an FPS change from c2 handling.

### POCO Vulkan shader checks, 19 December 2026

The Turnip Adreno 740 profile for Tarnished Edition now simplifies arithmetic in private vertex and fragment module copies at load time. It replaces a component index only when all 32 bits are known and a same-type literal already exists. A separate matcher recognizes the translated division sequence for strides 13 and 17. The library on disk stays unchanged. The driver can compile new pipelines on first use. Set `DM_ER_SHADER_MATH=0` before launch for the original path. Supplying `DM_VK_SPV_OVERRIDE` also disables both passes.

On the local shader library, 29,349 of 30,218 vertex and fragment modules changed. All changed modules passed `spirv-val --target-env vulkan1.3` and a second application made no further changes. Run `t_android_er_pass` for the synthetic matching, rejection and bit propagation tests. Run `python -m unittest test_gpu_steps test_frame_report` for the analysis scripts. Use `python gpu-steps.py LOG --areas` to group bounded and full render areas. The percentages describe render area coverage only.

#### Stationary Limgrave comparison

The POCO used Turnip 27.0.0 R2, the same dynamic resolution setting and 1920?864 output, a 120 Hz panel, a temporary 60 FPS limit and no frame generation. The in-process test build warmed shader variants and switched between them without restarting the level. One run used the modified shaders first and last. The second reversed the order. Each run captured four 36-frame blocks. Both completed without skipped draws. The final implementation selects the shader path at device startup.

| Shader path | Frames | Native FPS | Mean GPU time | Frame time p95 | Frames over 40 ms | Mean draws |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Original | 144 | 30.05 | 26.56 ms | 41.44 ms | 11 | 1,102 |
| Simplified | 144 | 31.42 | 23.67 ms | 42.08 ms | 14 | 1,107 |

GPU time fell 10.9% and throughput rose 4.5% in these short samples. Frame time p95 increased by 0.64 ms. These tests do not establish a sustained FPS or temperature change. Thermal limits, weather, pipeline warmup and dynamic resolution can all affect comparisons. Two separate checks of the startup path at the saved 30 FPS cap each averaged 30.00 FPS over 96 frames. The first recorded 25.35 ms GPU time and 33.60 ms frame time p95. The final APK recorded 26.55 ms GPU time and 33.51 ms frame time p95. Neither sample had skipped draws or frames over 40 ms. The first launch had extra driver compilation and some skipped draws during loading before capture.

The 16-slot submission trial reduced recording waits but increased frames over 40 ms from 8 to 26 in 136 frames per setting. The 12-slot default stays in place. Pass merging, bounded render areas, depth store changes, descriptor templates, presentation waits and extra row-index sharing showed no consistent benefit in these trials and are excluded from the build.

### Stage 5 and initial stage 6 measurements, 20 December 2026

Local dual-edition 0.29 build on POCO 23113RKC6G, Switch 2 in stationary Limgrave. Turnip R2, 120 Hz display, 1920x864 output, 60 timing, frame generation off. The renderer keeps 12 slots. Android UI changes from the paused 0.27 branch were excluded. No stock comparison in this run.

Use ctl capture 96 and frame-report.py. The new optional columns measure slot reuse (including fence handling), memory joins, submit lock acquisition, driver submission and time holding the queue lock in vkQueuePresentKHR. These are cumulative counter deltas across overlapping threads. They can include work from adjacent frames and do not add up to frame time. The last timing column averages frames above 40 ms.

| Cap | Frames | Native FPS | GPU ms | Frame p95 ms | Over 40 ms | Slot ms | Lock ms | Present ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 30 | 384 | 30.02 | 26.48 | 37.09 | 4 | 14.57 | 2.79 | 3.94 |
| 60 | 384 | 30.33 | 25.50 | 38.19 | 11 | 16.14 | 7.39 | 5.75 |

Order 30/60/60/30 then 60/30/30/60. Zero skipped draws. Exclude the later 72-frame warmup before profiling. On the 11 slow frames at 60 the slot and lock means were 20.93 and 9.05 ms. These waits may reflect GPU backpressure.

Separate DM_VK_GPUPROF_LIST=1 and DM_VK_GPUPROF=12 run over 21 frames. The 4096 square depth step took 2.163 ms. Full-resolution six-color, three-color and dual-color plus depth groups averaged 4.212, 3.475 and 4.150 ms. Steps may combine graphics and compute. Next investigate attachment reads and transitions in the 15 dual-color plus depth steps before attempting to remove any synchronization.

With profiling off and cap 60, DM_VK_CHUNK=256/512/512/256 (96 frames each) gave 30.41 vs 30.34 FPS, p95 40.37 vs 42.21 ms, and 10 vs 23 frames above 40 ms. Thermal status reached 3 before reverse order. Inconclusive. Keep 256. Clear the override and restore the saved cap.

### Stage 6 image dependencies, 20 December 2026

On the POCO, use a different positive integer for each live DM_ER_TRACE_IMAGES request. Reset it to zero afterwards. Run python gpu-steps.py LOG --images on a single launch. The trace records up to 512 paired B10G11R11 color draws and compute dispatch bindings during one observed frame number. This can be a partial frame. It omits other passes, buffers and subresource ranges. Matching texture serials are potential dependencies. A mismatch cannot rule out aliases. Never use a trace as proof that a barrier can be dropped.

In Limgrave, the first capture showed seven successive compute 51a67c67f88d8708 storage bindings of texture 1496 followed by draws d786007768e70bee sampling that serial. The following fullscreen draw sampled both preceding HDR targets. Keep the dependencies intact. Separate GPU measurements over 21 complete frames put the seven mixed steps together at 0.671 ms per frame.

A different four-draw step averaged 1.109 ms. Its pixel shader keys in order were 132b03c77e440cef, 0fb34bebde21ba2b, 57d3f960ff9b7d7c and 40247f3a2563e41e. The second pair includes a 63,354-vertex draw seen in all four earlier split captures. Split times are not comparable to normal rendering. An offline SPIRV-Tools trial on the four original pixel modules reduced their combined byte size from 381112 to 313248. All four passed spirv-val for Vulkan 1.3. Texture sample and conditional branch counts stayed unchanged. These offline candidates were superseded by the runtime comparison below.

### Stage 6 fragment shader comparison, 20 December 2026

Regenerated the four candidates after applying the Adreno 740 stride and component passes. SPIRV-Tools constant propagation, simplification, redundancy elimination and dead code removal reduced 381112 bytes to 307668 bytes. Vulkan 1.3 validation passed. Interface declarations matched. Function-local stores fell by 579 across the four modules. Output stores and texture sample instruction counts stayed the same.

An initial test selector rejected unrelated prewarm entries. Exclude that launch. In the two measured launches the test build verified the four runtime modules byte for byte before loading their alternates. Stationary Limgrave, POCO, native frames at a temporary 60 cap, unchanged resolution, 40 frames per block. The first run stopped after two blocks as the phone heated. After cooling, repeat in reverse order. No skipped draws or obvious visual difference in screenshots.

| Path | First run FPS | Reverse run FPS | Combined FPS | GPU ms | Frame p95 ms | Over 40 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Existing | 28.19 | 28.60 | 28.39 | 30.90 | 40.54 | 5/80 |
| Candidates | 28.60 | 28.44 | 28.52 | 30.73 | 41.99 | 10/80 |

Keep the existing path. These samples do not establish a gain or a thermal improvement. Trial selector and test files removed from the device. Next prioritize the six-color geometry pass and check its actual bandwidth and vertex workload before changing shader math again.

### Stage 6 geometry split, POCO, 20 December 2026

Limgrave, Turnip R2, dynamic resolution, 1920x864 output, native frames. The render-target trace showed 37 draws with the upper three color slots enabled, two with them disabled, another write and a long masked run. With DM_ER_MASK_SPLIT=1 the short run could consume the single split allowed in that submission, leaving hundreds of draws using all six attachments. Keep the 12-draw threshold.

DM_ER_PASS_LOCAL=1 tests counting from the current render pass without waiting for 256 draws in the command buffer. The existing target checks, required consecutive run and one split per submission remain. Default 0. Test at a temporary 60 FPS cap in order 0/1/1/0. Profile separately with DM_VK_GPUPROF=2 and DM_VK_GPUPROF_LIST=1. Exclude frames before the first setting and the first two frame numbers after each change. Sum both the three- and six-target groups because the split moves work between them.

| Policy | Profile frames | Six-target draws/frame | Six-target ms | Combined geometry ms | Native FPS | GPU ms | Frame p95 ms | Over 40 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Existing | 28 | 157.4 | 3.862 | 9.583 | 28.44 | 30.93 | 41.49 | 7/60 |
| Pass start | 29 | 63.8 | 2.057 | 9.468 | 28.68 | 30.56 | 40.30 | 4/60 |

Throughput and frame timing used separate 30-frame blocks with profiling off. Zero skipped draws. The small difference needs reverse-order and sustained checks. No measured bandwidth or heat reduction.

Use python gpu-steps.py LOG --vertices with DM_VK_RT_LOG=1920x864 and DM_VK_RT_LOG_LINES=2600. In a separate capture, frame 986 contained 22 candidate depth and color draw pairs, representing a count times instance count of 497103 per side. These counts include repeated indices. Nine pairs used vertex shader eb5583575fc917d0. Only attribute 0 metadata and sampled positions, shader key, draw shape and depth target matched. The equal depth test needs the prepass. Check index ranges, uniforms, viewport, other attributes, depth and stencil side effects before considering reuse.

### Stage 6 depth-only vertex trial, 20 December 2026

POCO in stationary Limgrave, local 0.29 renderer, Turnip, native frames, temporary 60 FPS limit and unchanged resolution settings. Four depth-writing vertex variants with no fragment, geometry or tessellation stages retained built-in writes and removed unused interpolator stores before dead-code elimination. The first attempt missed the integer vertex input variants and is excluded. In the measured launch the runtime checked source module bytes, adapted the remaining integer inputs and created all four alternatives. The trial kept all depth and stencil operations. No prepared shader files changed.

GPU profiling order was existing/trial/trial/existing. For the archived trial log use gpu-steps.py LOG --compare DM_ER_TRIAL6V --target "1920x864x1 c0:64 c1:37 c2:43 d:129" --match-draws 28 --settle 2. This filters by draw count, not an exact replay. The measured step includes other draws. Mean step time was 0.515 ms existing (35 frames) and 0.511 ms trial (37 frames). Median was 0.514 vs 0.510 ms. Combined geometry averaged 7.325 vs 7.321 ms in those frames.

With profiling disabled, two 30-frame blocks per variant in reverse order averaged 30.93 vs 31.80 FPS, 22.77 vs 24.26 GPU ms, and 1021 vs 1076 draws. Both recorded zero skipped draws. No obvious difference in two screenshots. The workload varied and the matched step improvement was only 0.004 ms. No reliable throughput or thermal benefit established. Removed the trial loader and restored the local renderer build.

### Stage 6 queue and encoder tests, 20 December 2026

POCO Adreno 740, Android 0.29 worktree, Turnip R2, 120 Hz panel, stationary Limgrave. Unchanged dynamic 3D setting and 1920x864 output. Native frames only, temporary 60 FPS limit. The driver offered one graphics queue. Waiting up to 6 ms for the display copy before taking the queue lock changed FPS from 29.11 to 28.95 and frame p95 from 38.75 to 39.85 ms (72 vs 108 frames). The thermal cutoff ended the comparison. Removed the queue changes.

DM_ER_ENC_BATCH is an experimental live setting, off by default, restricted to this title on Adreno 740 Turnip. Switch at submission boundaries. Use 0 for the baseline, 1 to fold consecutive identical global memory barriers, 2 to finish up to 4096 unpublished bytes on the recording thread when the encoder has caught up, or 3 for both. The encoder still handles callbacks. Direct calls that synchronize the encoder invalidate the barrier marker. Profiling that bypasses the encoder cannot exercise these paths.

The first instrumented build used DM_ER_ENC_TRIAL with the same flags. In steady intervals roughly 510 of 600 submissions finished their last batch inline and 609 duplicate barriers folded per 600 submissions. These are encoder counts. The existing frame report counts barrier requests before folding. Tests below use complete captures within each launch. FPS is the reciprocal of mean frame time. The Android temperature cutoff interrupted several sequences, so compare within a launch and check the individual sample counts.

| Launch and order | Frames 0 / 3 | Native FPS 0 / 3 | GPU ms 0 / 3 | Frame p95 ms 0 / 3 | Frames over 40 ms 0 / 3 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Instrumented 0/1/2/3/3/2 | 32 / 64 | 30.65 / 32.00 | 24.38 / 22.84 | 39.36 / 38.29 | 1 / 3 |
| Instrumented 3/0/0 | 72 / 36 | 29.41 / 29.68 | 23.62 / 24.21 | 39.66 / 39.55 | 2 / 1 |
| Clean 0/3/3 | 24 / 48 | 30.37 / 31.16 | 23.82 / 23.36 | 45.48 / 41.37 | 4 / 4 |
| Clean 3/0/0/3 | 40 / 40 | 31.11 / 29.38 | 23.18 / 24.30 | 42.39 / 44.33 | 3 / 5 |

The final balanced sequence ran at 26.64, 30.06, 32.24 and 32.76 FPS. The early block accounts for all five slow frames with mode 3. Android display timestamps showed the same ramp (26.38, 29.68, 32.48 and 32.96 FPS) over slightly wider intervals. Keep the early block in the results. Across the five phone logs, 180 queue-test frames and 452 encoder-test frames reported zero skipped draws. Across both clean launches the baseline recorded 30.83 FPS over 64 frames and mode 3 recorded 30.33 FPS over 88 frames. The two launches differ in order, warmup and sample count. No repeatable gain in native FPS or evidence of cooler operation. Leave DM_ER_ENC_BATCH off. In the next session wait for stable world rendering before starting captures and compare isolated mode 2 with mode 0.

Run python frame-report.py LOG and check the limit, mode, draw counts and skips. For follow-up, start with a cool phone, alternate 0/3/3/0 and 3/0/0/3, then repeat at the saved cap. Collect longer runs before changing the default. Keep the same driver, camera and resolution settings. The first instrumented samples of flags 1 and 2 alone were 31.68 and 31.34 FPS respectively, with unequal counts and no independent repeat.

The Linux encoder test runs the production ring and stop logic with a simulated driver, including callback ordering, wrap padding, a busy consumer and 4096 mode changes. Twenty sanitizer runs passed. Another 15 passed under taskset with CPU masks 0, 0-1 and 0,12, five runs each. A separate Linux llvmpipe check with 21 synthetic submissions per iteration verified 5.04 million buffer copies. With a 200 microsecond spin setting using x86 pause, the mean CPU-side recording interval dropped from 0.374 to 0.149 ms for that workload. The desktop test used fills and copies. It cannot predict Android FPS or device power.

A separate llvmpipe timestamp test compared resetting 66 queries every time against resetting just two after a successful one-part submission. All 7.92 million availability checks passed across five runs. The reduced reset touched 277952 vs 1584000 entries per run, with no elapsed-time improvement. Left the query code unchanged in the renderer. Cache-line alignment was also tested on the desktop only and left out of the app.

### Stage 6 REDMAGIC NX809J, 20 December 2026

Adreno 840, Turnip Gen8 V39, 1920x868 output, unchanged 3D settings, 60 FPS timing, maximum rate (DM_FPS_LIMIT=0), frame generation off, panel reporting 60 Hz. Same stationary save facing the gate in Limgrave. Each row covers four 80-frame blocks after loading. Zero skipped draws in the captures. Light, temperature and draw count varied between launches.

| Build | Native FPS | GPU ms | Frame p95 ms | Draws/frame |
| --- | ---: | ---: | ---: | ---: |
| Installed 0.29 | 30.34 | 26.99 | 35.37 | 1314 |
| Rewrite with experimental shader math on 840 | 30.50 | 27.08 | 35.03 | 1255 |
| Rewrite defaults | 30.01 | 27.96 | 36.00 | 1245 |

In the clean default launch, alternating the geometry split and encoder sleep together off/on/on/off produced 29.92 vs 29.89 FPS. Then adaptive pacing on/off/off/on produced 30.02 vs 30.03 FPS. No clear gain. Keep the 740-specific defaults scoped to that GPU. A separate profile of 47 frames averaged 5.594 and 2.870 ms for the six- and three-target groups, 5.009 ms for the two HDR targets with depth, and 4.888 ms for 4096-square depth. Steps can contain both compute and graphics.

Build caution: the earlier batch6 artifact still contained DM_ER_COPY_WAIT_US after source restoration preserved older timestamps. An incremental 840 shader trial stalled before the title screen with inconsistent Vulkan feature reports. Exclude those builds from the REDMAGIC comparison. Treat earlier POCO encoder performance as provisional until repeated. Rebuild every native object depending on vka.h after restoring a layout change. Verified the rebuilt libraries lack the discarded queue switch. Both clean launches completed prewarm with zero dropped entries.

### Stage 6 geometry and shadow paths, Adreno 840, 20 December 2026

DM_ER_840_PASSES is experimental and off by default. It applies to this title under Turnip with the device name Adreno (TM) 840. Bit 1 selects the six-target geometry layout and its three-color continuation. Bit 2 selects the single-layer 4096x4096 D16 depth-only pass. Both reuse the target and depth sampling checks within a draw if the pass stays open, and reuse the vertex layout across new stamps only when the shader, active attributes and all stream descriptors still match. Buffer address checks remain separate. Bit 4 optionally drops unbound trailing color slots where no clear needs them. Use 3 to test state reuse alone, 7 to add slot trimming, and 0 as control.

REDMAGIC NX809J, Turnip Gen8 V39, native frames, 1920x868 output, dynamic resolution unchanged, stationary facing the gate in Limgrave. Comparison within one launch. Frame captures of 48 frames each, profiling off. Zero skipped draws across 1728 measured frames. Compare with frame-report.py on the final log. Group by limit and settings, including the explicit profiler zeros after the profile run.

| Cap | Sequence | Mode | Frames | Native FPS | GPU ms | Frame p95 ms | Over 40 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 60 | 05677650 then 76500567 | 0 | 192 | 31.41 | 27.52 | 35.61 | 2 |
| 60 | same | 5 | 192 | 31.34 | 27.46 | 35.10 | 3 |
| 60 | same | 6 | 192 | 30.99 | 27.38 | 36.96 | 2 |
| 60 | same | 7 | 192 | 32.17 | 27.68 | 34.21 | 1 |
| 60 | 03303003 then 30030330 | 0 | 384 | 31.12 | 27.38 | 35.68 | 5 |
| 60 | same | 3 | 384 | 31.67 | 27.62 | 34.47 | 1 |
| 30 | 0330 | 0 | 96 | 30.01 | 27.30 | 35.29 | 0 |
| 30 | same | 3 | 96 | 30.01 | 27.28 | 33.53 | 0 |

Separate GPU profiles using gpu-steps.py with --compare DM_ER_840_PASSES --settle 3 and each --target. Modes 0/3/7 had 45/67/69 frames. The combined three- and six-color groups took 8.494/8.492/8.574 ms and the D16 shadow group took 4.007/4.032/3.987 ms. No consistent GPU savings. Short captures suggest better frame pacing, with no evidence yet for sustained gains or lower heat. Repeat while moving before selecting a default.

Run the native t_android_er_pass test for slot and clear coverage. A separate local sanitizer harness checked the production vin_build_kept function against a stub layout builder over 100000 input changes. The launcher settings and starting APK were restored after Quit Game.

### Stage 6 Adreno 840 vertex and early depth trials, 20 December 2026

Switch 2 on REDMAGIC NX809J with Turnip Gen8 V39. Set DM_ER_840_SHADERS before startup to 1 for grouped vertex uniform loads, 2 for early depth or 3 for both. Default 0. Keep DM_ER_840_PASSES off for this comparison. The runtime checks module fingerprints and rewrites in memory. Alpha testing and alpha-to-coverage keep the original fragment module. All four vertex modules (23 uniform rows) and both fragment modules passed spirv-val for Vulkan 1.3.

Separate launches had different draw counts. For a closer comparison a temporary build warmed all variants and selected them with DM_ER_TRIAL840 in one session. Stationary Limgrave gate, 1920x868 dynamic 3D, 60 Hz, 60 FPS cap, native frames. Blocks of 48 frames in order 01233210 then 32100123. Each mode had 192 frames with no skips. GPU pass times came from a separate profile with gpu-steps.py --compare DM_ER_TRIAL840 --settle 3. Geometry sums the six- and three-color groups. Shadows use the 4096 square D16 target.

| Mode | Native FPS | GPU ms | Frame p95 ms | Profile frames | Geometry ms | Shadows ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Original | 30.84 | 27.24 | 36.52 | 67 | 8.417 | 3.598 |
| Vertex | 30.88 | 27.34 | 34.70 | 61 | 8.409 | 3.602 |
| Early depth | 31.30 | 27.24 | 34.35 | 64 | 8.431 | 3.602 |
| Both | 31.01 | 27.26 | 34.70 | 68 | 8.410 | 3.634 |

No consistent reduction in GPU time. Short frame pacing gains need a longer moving test. Fragment invocation counts and heat were unmeasured. Leave both off. Removed the temporary selector and restored the original APK and saved preferences.

### Engine graphics discovery, Switch 2 1.0.1, 20 December 2026

For main ae47a0f46afa8322153bc8541855a908 only. The Gconfig lookups try a suffixed name (%s_ps4 for shadows) and can fall back to an unsuffixed key. These names belong to the Switch executable. The initialization path copies a 0x470-byte preset table and selects rows into a separate 0xe8-byte buffer. The 14 indices can also be overwritten at main+0x1834a70. A selected index alone cannot prove a feature runs.

To reproduce with the runtime's read-only peek command, use the current log's main base. Read the 64-bit pointer at main+0xc6bfab0 and check the object's first word against main+0x3f3a6c0. Use little-endian pointers. Skip if unavailable or mismatched. Collect only these DM_CTL peek result lines in order for python engine_graphics.py snapshot.txt. Counts are 32-bit words.

1. Read 20 words at object+0x139a8. The pointers at header+0x40 and +0x48 are the source and applied buffers.
2. Read 64 words at each of source+0, +0x100, +0x200 and +0x300, then 28 at +0x400.
3. Optionally read 60 words at the applied buffer (last 8 bytes ignored). Check ambiguous matches and padding before interpreting a mismatch.

On the REDMAGIC running 0.29, the selector block and source table matched between Limgrave and the returned title screen. Texture filter index 2, ray tracing index 0, other indices 3. Shadow row 3 has raw words (1,1,1,128,2048,-1,1). Row 2 changes the third and fifth to 2 and 1024. The applied buffer was not captured. Next compare applied bytes before and after a temporary shadow-only change and measure the actual depth targets. Preserve all settings, resolution and other rows. No FPS or image quality result from this read-only test.

### Engine row 2 trials on REDMAGIC, 20 December 2026

DM_ER_QUALITY_TRIAL accepts shadow, ssao, volume or reflection at launch. Each forces row 2 for one field in both the startup and refresh copies. Leave unset for normal behavior. The first startup-only shadow trial read back row 3 in Limgrave and was excluded. For each run capture the applied buffer as well as both pointers and the source table. Verify with python engine_graphics.py trial.txt --verify base.txt Shadow (or SSAO, VolumetricEffect, Reflection). This checks the applied bytes and unchanged selectors. It cannot prove the feature is used by a particular frame.

For live testing, main+0x2c90ac0 compares the previous selectors at object+0x13970 with the requested selectors at +0x139a8. A difference branches to +0x2c90bc0 to copy the selected records. Changes are tracked after +0x2c90d98. Test whether this path runs during play with the launch override off. Observe requested, previous and applied values and actual GPU work separately. Resource recreation and live switching remain unverified.

Stationary Limgrave cliff, Turnip Gen8 V39, 1920x868 with unchanged dynamic rendering, native 60 FPS cap and 60 timing. Each capture logged 112 frames with no skipped draws. All four applied buffer comparisons passed. The 4096 square depth target persisted with shadow row 2.

| Run in order | Native FPS | GPU ms | Draws |
| --- | ---: | ---: | ---: |
| Default | 36.56 | 20.59 | 672 |
| Shadow | 30.85 | 21.02 | 665 |
| SSAO | 42.94 | 20.14 | 661 |
| VolumetricEffect | 31.58 | 24.94 | 668 |
| Reflection | 36.92 | 23.74 | 629 |
| Default repeat | 30.56 | 24.11 | 635 |

Weather changed before reflection. Compare that run to the repeat. Skin temperature rose from 34 to 38 C across launches. Short samples, varying pacing, GPU clocks unavailable. No repeatable speedup established. Leave overrides unset. Original APK, launcher preferences and environment verified after quitting.

### Switch 2 live graphics presets

Use Performance > Live graphics on the renderer development build. Leave DM_ER_QUALITY_TRIAL unset. Original uses the game's defaults and releases the session override. Max requests index 4 for all 13 controls, Balanced requests 2 and Performance requests 0. Custom exposes the current indices on independent 0 to 4 sliders. The hidden ray tracing record serves as a read-only marker for the first engine refresh. It is never overridden. The engine may use identical values for multiple indices.

For manual checks start in Original. Select each preset, open Custom and inspect its sliders, then change one slider and switch back to Original. Compare the selectors and applied records with the initial snapshot. The temporary hold at object+0x139e0 should be released and ray tracing unchanged. No frame timing capture is started. For automation use quality FF N with a two-digit field number from 00 to 12 and an index from 0 to 4, or quality reset.

### Saved Switch 2 graphics

Choose Graphics Settings under Performance before launching or change them through the running game panel. Both screens share er_graphics for the title. Original removes the override. A custom selection has a C prefix in preferences and sends only its 13 digits as DM_ER_GRAPHICS. The request remains pending through the title screen until the engine processes it.

On REDMAGIC, select Balanced before launch and read the active records before opening the in-game panel. All 13 should match row 2. In Custom change texture filtering to 4 and motion blur to 0, quit through System and check both persisted in the launcher. Set ambient occlusion to 1 there, confirm, relaunch and check for 4212022222222 in the active selectors. Finish by choosing Original and confirming the preference is removed.

### Switch 2 ocean rendering

Look down at the sea from a Limgrave cliff and pan across the coast in both directions. Check that waves continue across the screen center and that the water stays behind foreground cliffs. Check the log for "ER ocean: neutralized forward surface clip plane". For comparison, launch with DM_ER_OCEAN=0 and look for a straight vertical cut at the center of the sea. Remove the override and relaunch. The shader library on disk should stay unchanged.

### Performance and Continue

On Switch 2 game version 1.0.1, launch with Performance and confirm the log contains "ER shadows: missing resource guard active". Choose Continue and check all 13 selectors and applied records are at index 0. Switch Shadows to 3 and back to 0, compare the same view, then quit through System and choose Continue again. The old build crashed at main+0x2c5e85c when neither shadow object existed. Check that a saved 0000010000000 maps to Performance while C0000010000000 retains Custom with Shadows at 1.

### Switch 2 graphics worker resource check

For game 1.0.1 on Android, check the log for "ER bindings: resource address range guard active". On the POCO, launch Performance, use Continue, rotate the camera past frame 1400 and repeat after returning to the title screen through System. Verify all 13 indices remain zero and inspect the terrain, character and effects for missing textures. Repeat from a fresh launch on Custom with AA at 4 and all other selectors at 0.

For an ARM64 replay, start at main+0x2ee7724 with the resource slot at [x8+0x620] containing 0xbe974f0000000000 or 1 and x9=32. The original faults at main+0x2ee7734. The previous high-address check still faulted at main+0x2ee773c for 1. Check that 0xffff is rejected and 0x10000 passes the range check before the load. The guard should take the same exit at main+0x2ee76fc as a null slot. Compare valid types 2, 3 and 6 for resource kinds 0, 1 and 2 against the original. Check both type 6 loads (+0x20 and +0x28). Addresses with only an Android top-byte tag should pass the check. This is a mitigation for malformed addresses and does not identify the writer.

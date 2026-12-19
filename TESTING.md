# REDMAGIC 11S Pro test build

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

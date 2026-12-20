# Elden Native dual-edition prototype

The local dual build keeps the 0.27 Switch 2 path and adds an experimental PS4 launcher and runtime. The isolated build uses a separate test application ID and data folder. The standard Switch build is still the default. No game files are included.

## Update the main installation locally

Run `python build-standalone.py --dual-update` and `python runtime/android/test_dual_apk.py --dual-update`. The output `draft/Elden-Native-Update.apk` updates the main Elden Native installation when signed with the matching key. Both editions share the main app identity. The separate test app’s PS4 data requires a migration before uninstalling that app.

## Build and verify the isolated app

Follow the standalone Windows setup in [BUILDING.md](../../BUILDING.md) first. Run these from the repository root.

```powershell
python build-standalone.py --dual
python runtime/android/test_dual_apk.py
```

The output is `draft/Elden-Native-Dual.apk`. The test package is `dev.eldennative.android.dual`. It has no normal release update feed. It does not share permissions, prepared data, or saves with the main installation. Keep the original installation intact.

The build stages pinned Java sources under `draft/dual-stage`. It uses the [Daedalus 0.1.0 release](https://github.com/erickmendes22/Elden-Ring-Daedalus-Android/releases/tag/0.1.0) for the ARM64 binaries and driver, [its corresponding launcher](https://github.com/erickmendes22/Elden-Ring-Daedalus-Android/tree/3bbb7afd4fd05100832bd035f1299a67ea8f5ea3) and [SDL 3.4.18](https://github.com/libsdl-org/SDL/tree/829a65d769d935c4852f8159e964312c0957260a). The script verifies the upstream APK digest. Source revisions and component notices are packaged in assets/ps4. Review corresponding source, license obligations and redistribution of native dependencies before any public release.

## Compatibility

- Android 13 or later. The PS4 path needs a native ARM64 CPU with RCpc and 4 KB memory pages. An x86 emulator with ARM translation can exercise the launcher, but the tested translator cannot execute all of the instructions used during PS4 runtime startup.
- The PS4 driver is the Daedalus Turnip ER16 profile for Adreno 8xx. The Switch 2 driver picker, MaliBridge and graphics settings apply only to Switch 2. Installing on a compatible CPU does not guarantee the GPU or game will work.
- PS4 setup checks for the executable, required modules, installation marker and title ID. This is a quick check. It cannot certify every file or guarantee a successful boot. A rejected replacement folder leaves a working selection intact.
- An untested device can still use the Switch 2 route independently. On the REDMAGIC, the previous dual build reached the PS4 title screen with CUSA18723 1.00. In-world gameplay is unverified.

## Test on Android

1. Open Elden Native Dual. The existing Elden Native home screen includes a Switch 2 / PS4 selector beside the GitHub icon. Switch 2 is the default. The last selection is remembered.
2. Choose PS4 and tap Add game. Choose a folder or a .pkg from the Add game dialog. For an existing installation, use Settings → Game files. Use only a compatible PS4 game folder or package. A Switch .nup cannot supply the PS4 executable. In PS4 Settings, L1 and R1 cycle between the categories. The About section lists PS4 hardware requirements.
3. After a valid folder selection or successful package installation, preparation should finish on the Elden Native PS4 home screen. Check that no extra Play menu appears, that errors remain visible, and that Launch Game starts the prepared game directly. If a previously selected game needs preparation, the first launch completes preparation and returns home.
4. With PS4 data available, test a cold launch and a second launch, controller input, save/reload and driver selection. Return to Switch 2 and confirm its settings are unchanged.

The PS4 launcher and game use the private :ps4 process and a separate :ps4restart helper. Their external app files live in files/ps4 and their preferences use ps4_launcher. The two Adreno hook sets ship with distinct filenames. The PS4 renderer receives a private directory of links to its libraries. Switch-specific shader translation, cheats, performance controls and save formats do not carry over to PS4.


The PS4 manual backup folder is `Documents/Elden Native/PS4`. Use the PS4 export and restore controls for these backups. The Switch 2 import and export controls expect a different save format.

## Local emulator checks

Build the test runner separately from the app. Use the disposable AVD named `DualTest` on emulator port 5584, with its own ADB server on port 5048. The script checks the device type and AVD name before installing. It leaves physical phones alone.

```powershell
python build-standalone.py --dual-tests
python runtime/android/test_dual_apk.py
$adb = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
& $adb -P 5048 connect 127.0.0.1:5585
python runtime/android/smoke_dual.py
```

The host tests inspect the final APK signature, manifest, library payloads and folder checks. The emulator loads the Switch 2 host and input bridge first. A separate instrumentation run checks SDL, native PS4 metadata reads, driver files and disposable save profiles. The test switches editions, resumes Home and verifies that PS4 Settings and Add game return to the selected edition. A launcher-only result means libmain was skipped. The test never starts a game.

## Manual checks before a device trial

- Use the separate dual app. Check the app label and available storage before importing anything. Keep the main app and saves installed.
- Choose PS4 and open Settings, then About. Check the CPU and page size report. Open Settings and confirm a chosen game folder survives rotation. Confirm a wrong replacement path leaves a previously recognized folder selected.
- Test the default PS4 driver with compatible files. If the game cannot start, record the exact error and the selected PS4 driver. The Android emulator checks cannot confirm graphics, controls, save compatibility with a real game or performance.
- Return to Home with Back and choose Switch 2. Verify that the Switch 2 storage, save and driver selections have not changed.

## PS4 mobile controls

Select **PS4 → Settings → Controls → Control style** before launch. Mobile is the default. Custom and Classic use the Daedalus touch panel. Auto hides the mobile overlay when a controller is connected.

Mobile shares the Elden Native artwork and gesture handling. Cross jumps, Circle dodges, Triangle interacts and Square uses an item. PAD clicks the PS4 touchpad for the map and OPT presses Options. L2 uses the weapon skill. The PS4 runtime receives trigger pressure and both stick axes through its touch API.

Open the shared Elden Native drawer with Back, an edge swipe, Insert or L3 + R3. Opening the drawer releases mobile inputs. The game keeps running. Resume closes the drawer.

Enable **Widescreen (experimental)** under PS4 **Performance → Resolution & FPS** or the in-game Display panel. Relaunch the game to apply it. Leave Fullscreen off for aspect-preserving output. Widescreen defaults to off and keeps the selected width while adjusting height in four-row steps, up to 3:1. For example, the 720p preset renders at 1280 × 580 on a 2688 × 1216 display. Disable Widescreen and relaunch to restore the original resolution. No new game preparation is required.

Display controls the movable HUD and version label. The FPS reading comes from the PS4 presenter's original and total frame counters. Frame time is an estimate from the original FPS. GPU frame time is unavailable. The PS4 bridge reads the pinned renderer's settings header and resolves its API after SDL loads the game. Keep the headers and library revision paired when updating Daedalus.

The NDK test at `app/src/dual/test/ps4_touch_test.c` uses a recording callback in place of the game. Compile it for Android with `runtime/dm/host/android/input_map.c`, the same directory on the include path and `-ldl -lm`. Run it separately from the game.

During staging, `prepare_ps4.py` adapts the pinned ARM64 libbbgpu.so to disable the native drawer, its button, shortcuts and FPS counter. The original APK stays intact. The build checks the renderer digest and all six instruction sites. Review those against bbport_overlay.cpp whenever updating the renderer, then confirm the packaged digest and retest touch, keyboard and controller input. Game text entry and native touch-pad drawing remain enabled. The Daedalus layout editor and GPU capture action are no longer available in the in-game menu.

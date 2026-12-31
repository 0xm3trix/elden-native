<p align="center"><img src="images/elden-native.svg" alt="Elden Native gold sword icon" width="128"></p>

# Elden Native

**[Download Elden Native for Android](https://github.com/0xm3trix/elden-native/releases/latest/download/Elden-Native.apk)** · [Release notes and checksum](https://github.com/0xm3trix/elden-native/releases/latest)

Play **Elden Ring** on Android using either the **Nintendo Switch 2** or **PlayStation 4** edition, all within a single APK.

Elden Native features on-device game preparation, custom mobile touch controls, widescreen support and configurable performance settings.

**The APK does not include any game files. You must provide your own copy of the game.**

## Supported editions

| Edition | Status | Game format |
|---|---|---|
| Nintendo Switch 2 | Supported | `.nup` |
| PlayStation 4 | Experimental | `.pkg` or extracted game folder |

## Before you download

- **Android** — Android 13 or newer.
- **Processor** — 64-bit ARM processor.
- **Storage** — Sufficient space for your game files, preparation and shader cache.

### Nintendo Switch 2

- Elden Ring Tarnished Edition version **1.0.1**.
- Title ID `0400F5802371E000`.
- Approximately 44 GB for the original game file, plus additional storage for preparation.

### PlayStation 4

- Compatible ARM64 processor with RCpc support.
- 4 KB memory pages.
- Your own PS4 game package or extracted game folder.
- Supported versions are **1.00** (base game), **1.17** (update) and **1.24** (update for `CUSA18723` only). Install the base game before applying an update.
- Recognized title IDs are `CUSA18581`, `CUSA18723`, `CUSA28527` and `CUSA28863`.

> **PS4 support is experimental.** Compatibility, performance and stability may vary between devices.

## Install Elden Native

1. [Download Elden-Native.apk](https://github.com/0xm3trix/elden-native/releases/latest/download/Elden-Native.apk).
2. Open the APK and allow installation from this source if prompted.
3. Tap **Install**, then **Open**.

## Add your game

### Nintendo Switch 2

1. Select **Switch 2** on the home screen.
2. Tap **Add game** and select your `.nup` file.
3. Tap **Verify and continue** to check for damaged game files, or **Skip**.
4. Tap **Prepare** and wait for shader preparation to finish.
5. Tap **Launch Game**.

Keep your `.nup` file in its original location after importing it.

### PlayStation 4

1. Select **PS4** on the home screen.
2. Select your extracted game folder containing `eboot.bin`, or choose **Install PKG**.
3. Follow the on-screen preparation instructions.
4. Once preparation finishes, tap **Launch Game** on the home screen.

#### PS4 updates and DLC

For **CUSA18723**, install the base game first. In **PS4 → Settings → Game files → Install PKG**, choose **Update** and select the matching 1.24 package. Updates replace files in the selected folder. To keep 1.00 playable, select a separate copy of the base game before updating.

Choose **Install PKG → DLC** once for **Shadow of the Erdtree** and again for **Tarnished Pack**. Use packages matching the selected game's title ID.

Check **PS4 → Settings → Game files** for the installed package version and detected add-ons. The title screen may still show **1.17** because the tested **1.24** package uses the same executable as the supported 1.17 build. Other executable revisions still require separate verification.

## Graphics and performance

To skip the opening logos, turn on **Skip intro logos** for each edition you use.
On Switch 2, open **Performance → Game → Game options**. On PS4, open **Performance → Resolution & FPS**.
The setting takes effect on the next launch. Turn it off to restore the original startup sequence.

On PS4, open **Performance → Graphics patches** to adjust five groups of effects.
Use **World detail → Grass density** to reduce grass independently. Reduced density can leave visible gaps.
**Turbo mode (GPU)** under **Resolution & FPS** requests higher GPU clocks during play and may increase heat and battery use.

Graphics and performance are still being tested and optimized across both editions. Frame rates, visual quality and stability may vary depending on your device.

## Protect your saves

**Back up before uninstalling, clearing app storage, or switching phones.** Those actions can leave you without access to your local save.

### Nintendo Switch 2

1. In the game, choose **System → Quit Game** and wait for the title screen.
2. On the Elden Native home screen, choose **Saves → Back up saves**. Keep the backup ZIP outside the app’s folder.
3. On a new phone, install Elden Native and add the same game. Open **Saves → Import save** and select the ZIP. Back up any existing progress on that phone first.

### PlayStation 4

Versions **1.17** and **1.24** share a save profile. Version **1.00** uses a separate profile. A PS4 save backup ZIP includes both profiles. Back up saves before updating.

## Quick fixes for Switch 2

- **Black screen or stuck loading?** Open **Performance → Storage → Verify game files**. Keep Elden Native open while it checks the contents of your `.nup`. If it reports damage, copy the original file again and repeat the check. Verification leaves your saves untouched.
- **The game file disappeared from the list.** Tap **Add game** and select the original `.nup` again. Check that the filename ends in lowercase `.nup`.
- **Launch Game is unavailable after an update.** Finish shader preparation. Elden Native reuses a complete, compatible shader library.
- **Prepare fails.** Check free storage and confirm that the game version and title ID match the ones above.

## Credits

- [Banana Native v0.3.54](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative) — Nintendo Switch 2 runtime.
- [Daedalus](https://github.com/erickmendes22/Elden-Ring-Daedalus-Android) — PlayStation 4 runtime.
- [MaliBridge](https://github.com/ASEbrahim/MaliBridge) — Experimental Mali GPU compatibility.

Elden Native is an unofficial project. See the [runtime source](runtime/), [build guide](BUILDING.md), [testing notes](TESTING.md), and [license](LICENSE).

### Experimental Mali support

[MaliBridge by ASEbrahim](https://github.com/ASEbrahim/MaliBridge) provides the optional Vulkan compatibility layer for Arm GPUs. Elden Native adds an Android device-layer adapter. The standalone APK includes the adapted source and notices based on [this revision](https://github.com/ASEbrahim/MaliBridge/tree/98abe0c06eef8c3a3cf42b758af0c60a2da0ffd4) in `assets/MaliBridge-source.zip` (GPL-3.0-or-later). Device compatibility is still being tested.

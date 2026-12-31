# Building Elden Native

Experimental Android build for title `0400F5802371E000`, based on [Banana Native v0.3.54](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative) at `41b24b42ee94b833e90d25be37cd73d75e5926d5`. See [LICENSE](LICENSE) for upstream attribution. This is an unofficial project.

The standalone Play build uses the Android application ID `dev.eldennative.android`. Its Java namespace stays `dev.nxnative.android` for compatibility with native code. Use `dev.eldennative.android/.Launch` for frontend shortcuts.

Android installs this build beside the original `dev.nxnative.android.play` release. Back up saves in the old app, select the same game file in the new one, and import the backup before removing the old app. Later in-place updates require the same application ID and signing certificate. Keep the signing key private.

## Included source

A regular clone of this repository contains the full [runtime source](runtime/), including the Android project, graphics translator tools, renderer, third-party notices, and [upstream license](runtime/LICENSE). The original v0.3.54 snapshot is in commit `61f8a5d` under `runtime/`. Its Git tree ID is `231c05718a5dec15bab785361caa33842cdb26b4`. Later commits apply the Elden Native changes directly to these files.

The standalone build reads [the game profile](runtime/dm/games/0400F5802371E000/) and [tessellation header](runtime/dm/gfx/vk_android/vka_tess.h) in place. The standalone build fetches the pinned [MaliBridge by ASEbrahim](https://github.com/ASEbrahim/MaliBridge) revision with Git on first use. Install Android SDK CMake 3.22.1. The script builds only the Vulkan layer with the local Android adapter and includes its corresponding source and notices in the APK. Run the commands below from the repository root.

## Build the dual-edition APK

For the combined Switch 2 and PS4 app, follow the setup below and use
`python build-standalone.py --dual-update`. This stages the pinned PS4 dependencies
and produces `draft/Elden-Native-Update.apk` with the main application ID.
The output is debug-signed. Sign it with the matching release key before updating
a release-signed installation.

The PS4 runtime uses the [Daedalus 0.1.1 release APK](https://github.com/erickmendes22/Elden-Ring-Daedalus-Android/releases/tag/0.1.1)
for native libraries and the bundled ER23 driver. The release tag points to an older source tree.
For Java sources, `runtime/android/prepare_ps4.py` pins [ER164](https://github.com/erickmendes22/Elden-Ring-Daedalus-Android/commit/fed0bc0afe5f969d192de76cd569d43a82483893),
the last revision on the release branch before publication with the matching version code (111126).
The script checks the APK and renderer hashes before adapting the in-game overlay.
Run `python runtime/android/test_dual_apk.py --dual-update` after building.

The build uses the Android SDK under `%LOCALAPPDATA%\Android\Sdk`, API 36, NDKs 28.2.13676358 and 30.0.16248370, a Gradle-compatible JDK, Rust with the Android ARM64 target, and the upstream Android build prerequisites. Set up the Python environment used by the build script.

```powershell
rustup target add aarch64-linux-android
python -m venv "$env:TEMP/er-nup-env"
& "$env:TEMP/er-nup-env/Scripts/python.exe" -m pip install fonttools
New-Item -ItemType Directory -Force draft
```

Place the original v0.3.54 Android release in `draft/bn-original.apk` and the Turnip Gen8 V39 driver archive in `draft/Turnip_Gen8_V39.zip`. Download [Banner Standard R2](https://github.com/The412Banner/Banners-Turnip/releases/download/v27.0.0-20261217-r2/Turnip-v27.0.0-20261217-r2.zip) to `draft/Turnip-v27.0.0-20261217-r2.zip`. The script verifies all three SHA-256 hashes and checks both bundled drivers in the APK.

## Development

Edit files under `runtime/` directly. To review changes against the imported release, run `git diff 61f8a5d HEAD -- runtime/`. The previous patch-based workflow is preserved in Git history at `075bb43`.

See [testing notes](TESTING.md) for historical measurements and the optional tools. The older desktop scan workflow uses a separate scanner checkout at `bf88eb129dc87d83700d59c93a8dd2c598ce8b91` and local game data. The standalone build uses the checked-in profile.

# Building Elden Native

Experimental Android build for title `0400F5802371E000`, based on [Banana Native v0.3.54](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative) at `41b24b42ee94b833e90d25be37cd73d75e5926d5`. See [LICENSE](LICENSE) for upstream attribution. This is an unofficial project.

The standalone launcher keeps the Android ID `dev.nxnative.android.play`. Android updates an existing installation in place when the signing certificate also matches. Keep the original signing key private and back up saves before changing devices.

## Restore the runtime

Run these commands from the project root on Windows with Git and Python installed.

```powershell
python runtime.py restore
python runtime.py check
```

The restore command fetches the pinned release, verifies its commit, applies `runtime.patch`, then adds the profile metadata and tessellation header from `profile/`. The upstream checkout stays in its own ignored directory. The patch includes Android branding, driver bundling, graphics fixes and experimental renderer controls. The profile contains lookup keys, shader identifiers, paths and build settings. Supply your own game package on the phone.

## Build the standalone APK

The build uses the Android SDK under `%LOCALAPPDATA%\Android\Sdk`, API 36, NDKs 28.2.13676358 and 30.0.16248370, a Gradle-compatible JDK, Rust with the Android ARM64 target, and the upstream Android build prerequisites. Set up the Python environment used by the build script.

```powershell
rustup target add aarch64-linux-android
python -m venv "$env:TEMP/er-nup-env"
& "$env:TEMP/er-nup-env/Scripts/python.exe" -m pip install fonttools
New-Item -ItemType Directory -Force draft
```

Place the original v0.3.54 Android release in `draft/bn-original.apk` and the Turnip Gen8 V39 driver archive in `draft/Turnip_Gen8_V39.zip`. The script verifies both SHA-256 hashes before using them. Run `python build-standalone.py` to produce `draft/Elden-Native.apk` and its checksum. This is a debug-signed Play build.

## Development

After editing the runtime checkout, use `python runtime.py export` to refresh the patch and profile. Review both Git working trees before committing. Export includes tracked changes in the selected Android and graphics paths and explicitly listed new profile files. Add new paths to the exporter as needed.

See [testing notes](TESTING.md) for historical measurements and the optional tools. The older desktop scan workflow uses a separate scanner checkout at `bf88eb129dc87d83700d59c93a8dd2c598ce8b91` and local game data. The standalone build uses the checked-in profile.

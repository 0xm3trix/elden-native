<p align="center"><img src="images/elden-native.svg" alt="Elden Native gold sword icon" width="128"></p>

# Elden Native

**[Download Elden Native for Android](https://github.com/0xm3trix/elden-native/releases/latest/download/Elden-Native.apk)** · [Release notes and checksum](https://github.com/0xm3trix/elden-native/releases/latest)

Play **Elden Ring Tarnished Edition** on Android using your own Switch 2 game file. Elden Native prepares the game and builds shaders on your phone. You don’t need a PC.

**The APK does not include the game.** This experimental build supports version **1.0.1** of Tarnished Edition.

## Before you download

- **Phone** — Android 13 or newer with a 64-bit ARM processor. We tested on a REDMAGIC 11S Pro with 16 GB of RAM and an Adreno 840 GPU. Other devices may behave differently.
- **Game** — Your own `.nup` file for version 1.0.1, title ID `0400F5802371E000`.
- **Storage** — The tested game file is about 44 GB. Leave extra space for the app, prepared game files, and shader cache.

## Install Elden Native

1. [Download Elden-Native.apk](https://github.com/0xm3trix/elden-native/releases/latest/download/Elden-Native.apk) and open it from **Downloads**.
2. If prompted, tap **Settings**, enable **Allow from this source**, then go back.
3. Tap **Install**, then **Open**.

## Add your game

1. Put the `.nup` in a permanent folder such as **Internal storage → Games**.
2. Open **Elden Native**, tap **Add game**, and choose the option to use a `.nup` file where it is.
3. Select your `.nup` in the Android file picker. **Keep it in that folder.** The app reads the file directly, so moving or deleting it can prevent the game from starting.
4. Tap **Verify and continue** to check for damaged files, or **Skip** to go straight to setup.
5. Tap **Prepare** and wait for all 21,258 shaders to finish. You can pause and resume.
6. When preparation finishes, tap **Launch Game**. The first launch can take longer while the app builds graphics pipelines.

## Graphics and performance

Graphics and performance are still being tested and optimized. Frame rates, visual quality, and stability may vary depending on your device. Further improvements are planned for future releases.

## Protect your saves

**Back up before uninstalling, clearing app storage, or switching phones.** Those actions can leave you without access to your local save.

1. In the game, choose **System → Quit Game** and wait for the title screen.
2. On the Elden Native home screen, choose **Saves → Back up saves**. Keep the backup ZIP outside the app’s folder.
3. On a new phone, install Elden Native and add the same game. Open **Saves → Import save** and select the ZIP. Back up any existing progress on that phone first.

## Quick fixes

- **Black screen or stuck loading?** Open **Performance → Storage → Verify game files**. Keep Elden Native open while it checks the contents of your `.nup`. If it reports damage, copy the original file again and repeat the check. Verification leaves your saves untouched.
- **The game file disappeared from the list.** Tap **Add game** and select the original `.nup` again. Check that the filename ends in lowercase `.nup`.
- **Launch Game is unavailable after an update.** Finish shader preparation. Elden Native reuses a complete, compatible shader library.
- **Prepare fails.** Check free storage and confirm that the game version and title ID match the ones above.

Elden Native is an unofficial project based on [Banana Native v0.3.54](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative). This repository includes the [full runtime source](runtime/). See the [build guide](BUILDING.md), [testing notes](TESTING.md), and [license](LICENSE).

### Experimental Mali support

[MaliBridge by ASEbrahim](https://github.com/ASEbrahim/MaliBridge) provides the optional Vulkan compatibility layer for Arm GPUs. Elden Native adds an Android device-layer adapter. The standalone APK includes the adapted source and notices based on [this revision](https://github.com/ASEbrahim/MaliBridge/tree/98abe0c06eef8c3a3cf42b758af0c60a2da0ffd4) in `assets/MaliBridge-source.zip` (GPL-3.0-or-later). Device compatibility is still being tested.

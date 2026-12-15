# Elden Native

**[Download Elden Native for Android](https://github.com/0xm3trix/elden-native/releases/download/v0.1-bringup/Elden-Native.apk)** · [Release notes and checksum](https://github.com/0xm3trix/elden-native/releases/tag/v0.1-bringup)

Play **Elden Ring Tarnished Edition** on Android using your own Switch 2 game file. Elden Native prepares the game and builds shaders on your phone. You don’t need a PC.

**The APK does not include the game.** This experimental build supports version **1.0.1** of Tarnished Edition.

## Before you download

- **Phone** — Android 13 or newer with a 64-bit ARM processor. We tested on a REDMAGIC 11S Pro with 16 GB of RAM and an Adreno 840 GPU. Other devices may behave differently.
- **Game** — Your own `.nup` file for version 1.0.1, title ID `0400F5802371E000`.
- **Storage** — The tested game file is about 44 GB. Leave extra space for the app, prepared game files, and shader cache.

## Install Elden Native

1. Tap the download link above, then open **Elden-Native.apk** from **Downloads**. If you see a 404 error, sign in to GitHub in your phone’s browser with an account that has access to this private repository.
2. If Android asks for permission, open **Settings** from the prompt and enable **Allow from this source** for the browser or file manager you used. Return to the installer and tap **Install**. You can turn that permission off afterward.
3. Tap **Open**. Look for the gold sword icon on your home screen or in the app drawer.

## Add your game

1. Put the `.nup` in a permanent folder such as **Internal storage → Games**.
2. Open **Elden Native**, tap **+**, and choose **A .nup or .nsp file (used where it is)**.
3. Select your `.nup` in the Android file picker. **Keep it in that folder.** The app reads the file directly, so moving or deleting it can prevent the game from starting.
4. Tap **Prepare**. If asked about shaders, leave the option to build them all now off for a quicker first launch. Turn it on if you prefer to wait longer up front for smoother first visits to new areas.
5. When preparation finishes, tap **Play**. The first launch can take longer while the app builds graphics pipelines.

## Graphics and performance

On the tested REDMAGIC, the system driver sometimes covered the scene in fog or black stripes. For an **Adreno 8xx** phone, open the game card and choose **Performance → GPU driver → Turnip Gen8 V39**. The driver is bundled with the APK and applies only inside Elden Native. On other GPUs, start with the system driver.

We measured around **27–30 FPS** near the Stormveil Castle fog gate on the test phone with frame generation off. Selecting **60 FPS** raises the limit. Actual speed depends on the scene, phone, and temperature.

## Protect your saves

**Back up before uninstalling, clearing app storage, or switching phones.** Those actions can leave you without access to your local save.

1. In the game, choose **System → Quit Game** and wait for the title screen.
2. Return to Elden Native, open the game card, and choose **Saves → Back up saves**. Keep the backup ZIP outside the app’s folder.
3. On a new phone, install Elden Native and add the same game. Open **Saves → Import save** and select the ZIP. Back up any existing progress on that phone first.

**Already installed an earlier APK?** The original download used `dev.nxnative.android.play`. The updated APK on the same release page uses `dev.eldennative.android` and installs beside the original with the same name and gold sword icon. Back up your save in the old app first. Open the new app from the installer, select the same game file, and import your ZIP under **Saves → Import save**. Confirm your character loads before removing the old app.

For updates with the same package ID, open the newer APK and tap **Update**. If Android reports a package conflict, keep the installed app and ask for an APK signed with the same key.

## Quick fixes

- **The game file disappeared from the list.** Tap **+** and select the original `.nup` again. Check that the filename ends in lowercase `.nup`.
- **Some objects are missing on first launch.** Let shader building finish. If the issue persists, check your GPU driver selection.
- **Prepare fails.** Check free storage and confirm that the game version and title ID match the ones above.

Elden Native is an unofficial project based on [Banana Native v0.3.54](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative). This repository includes the [full runtime source](runtime/). See the [build guide](BUILDING.md), [testing notes](TESTING.md), and [license](LICENSE).

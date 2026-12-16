"""Rebuild the standalone Play (or side-by-side Odin 3) APK on Windows."""
import argparse
import hashlib
import io
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

UPSTREAM_BN_SHA256 = "462157f548bbbd12fb632720333985899afcfc89e667e44beace58e508116ebc"
UPSTREAM_V39_SHA256 = "572e415c11b636ea2a4c4968c60a9b24e459302549c8ea38e814dbd07e40654d"
STAGE_LIBS = ("python3.14", "nxpack", "zbicdec", "cra", "dmsh_xlate", "SPIRV-Tools-shared")


def find_jdk(root: Path) -> str | None:
    if os.environ.get("JAVA_HOME") and Path(os.environ["JAVA_HOME"], "bin/java.exe").is_file():
        return os.environ["JAVA_HOME"]
    jdk_base = root / "draft/tools/jdk"
    if jdk_base.is_dir():
        for d in sorted(jdk_base.iterdir()):
            if (d / "bin/java.exe").is_file():
                return str(d)
    return None


def find_python(root: Path) -> Path:
    for cand in (
        root / "draft/tools/venv/Scripts/python.exe",
        Path(os.environ.get("TEMP", "")) / "er-nup-env/Scripts/python.exe",
    ):
        if cand.is_file():
            return cand
    raise FileNotFoundError("Missing build Python venv (draft/tools/venv or %TEMP%/er-nup-env)")


def find_ndk30_bin(sdk: Path) -> Path:
    candidates = [
        sdk / "ndk/30.0.16248370/toolchains/llvm/prebuilt/windows-x86_64/bin",
        Path("C:/Android/Ndkr30/android-ndk-r30/toolchains/llvm/prebuilt/windows-x86_64/bin"),
    ]
    ndk_root = sdk / "ndk"
    if ndk_root.is_dir():
        for d in sorted(ndk_root.iterdir(), reverse=True):
            candidates.append(d / "toolchains/llvm/prebuilt/windows-x86_64/bin")
    for c in candidates:
        if (c / "aarch64-linux-android33-clang.cmd").is_file():
            return c
    raise FileNotFoundError("Could not find Android NDK LLVM toolchain with aarch64-linux-android33-clang.cmd")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--driver", type=Path, default=None, help="Path to custom Turnip/Adreno driver .zip (default: draft/Turnip_Gen8_V39.zip)")
    parser.add_argument("--stage-apk", type=Path, default=None, help="Source APK for native packer libs (default: draft/bn-original.apk or draft/upstream-v0.12.apk)")
    parser.add_argument("--app-suffix", default="", help="Optional -PnxApp suffix (e.g. 'odin3' builds dev.nxnative.android.odin3 side-by-side)")
    parser.add_argument("--version", default="0.12-odin3", help="APK versionName")
    parser.add_argument("--out-name", default="", help="Output APK filename under draft/ (default: Elden-Native.apk or Elden-Native-<suffix>.apk)")
    args = parser.parse_args()

    root = Path(__file__).resolve().parent
    out = root / "draft"
    stage = out / "native-stage"
    libs = stage / "lib"
    app = root / "runtime/android/app"
    os.chdir(root)

    driver = args.driver.resolve() if args.driver else (out / "Turnip_Gen8_V39.zip")
    if not driver.is_file():
        raise FileNotFoundError(f"Missing driver archive: {driver}")
    if args.driver is None and hashlib.sha256(driver.read_bytes()).hexdigest() != UPSTREAM_V39_SHA256:
        raise ValueError("Expected the verified Turnip Gen8 V39 archive (pass --driver to override)")

    assets = stage / "turnip-assets"
    if assets.exists():
        shutil.rmtree(assets)
    (assets / "drivers").mkdir(parents=True, exist_ok=True)
    # Keep bundled asset filename expected by GpuDriver.java while allowing custom Turnip zip content.
    shutil.copyfile(driver, assets / "drivers/Turnip_Gen8_V39.zip")

    stage_apk = args.stage_apk.resolve() if args.stage_apk else (
        out / "bn-original.apk" if (out / "bn-original.apk").is_file() else out / "upstream-v0.12.apk"
    )
    libs.mkdir(exist_ok=True, parents=True)
    if stage_apk.is_file():
        if stage_apk.name == "bn-original.apk" and hashlib.sha256(stage_apk.read_bytes()).hexdigest() != UPSTREAM_BN_SHA256:
            raise ValueError("Expected the same Banana Native v0.3.54 Android release used for this build")
        with zipfile.ZipFile(stage_apk) as z:
            for lib in STAGE_LIBS:
                name = "lib" + lib + ".so"
                (libs / name).write_bytes(z.read("lib/arm64-v8a/" + name))
            with zipfile.ZipFile(io.BytesIO(z.read("assets/pack/python.zip"))) as python_home:
                python_home.extractall(stage / "python")
    else:
        missing = [f"lib{l}.so" for l in STAGE_LIBS if not (libs / f"lib{l}.so").is_file()]
        if missing or not (stage / "python").is_dir():
            raise FileNotFoundError(f"Missing stage APK ({stage_apk}) and staged files ({missing})")

    sdk = Path(os.environ.get("ANDROID_HOME") or (Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk"))
    python = find_python(root)
    toolchain = find_ndk30_bin(sdk)
    env = os.environ.copy()
    jdk = find_jdk(root)
    if jdk:
        env["JAVA_HOME"] = jdk
        env["PATH"] = str(Path(jdk) / "bin") + os.pathsep + env.get("PATH", "")
    cargo_bin = root / "draft/tools/cargo/bin"
    cargo_exe = "cargo"
    if cargo_bin.is_dir():
        env["CARGO_HOME"] = str(root / "draft/tools/cargo")
        env["RUSTUP_HOME"] = str(root / "draft/tools/rustup")
        env["PATH"] = str(cargo_bin) + os.pathsep + env.get("PATH", "")
        if (cargo_bin / "cargo.exe").is_file():
            cargo_exe = str(cargo_bin / "cargo.exe")
    env.update(
        ANDROID_HOME=str(sdk),
        PYTHONUTF8="1",
        CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=str(toolchain / "aarch64-linux-android33-clang.cmd"),
        RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384",
    )

    subprocess.run([str(python), "-c", "import fontTools"], check=True, env=env)
    subprocess.run(
        [cargo_exe, "build", "--locked", "--release", "--target", "aarch64-linux-android", "--manifest-path", "decoder/Cargo.toml"],
        check=True,
        env=env,
    )
    shutil.copyfile("decoder/target/aarch64-linux-android/release/liber_dcx.so", libs / "liber_dcx.so")

    gradle_args = [
        str(app / "gradlew.bat"),
        "-PnxGames=0400F5802371E000",
        f"-PnxVersion={args.version}",
        "-PnxVersionCode=3",
        f"-PnxTurnipAssets={assets}",
        "-PnxPackEngine=native",
        f"-PnxPackStage={stage}",
        f"-PnxPython={python}",
        "--max-workers=3",
        "assembleDebug",
    ]
    if args.app_suffix:
        gradle_args.insert(2, f"-PnxApp={args.app_suffix}")
    else:
        gradle_args.insert(2, "-PnxPlay=true")
    subprocess.run(gradle_args, cwd=app, check=True, env=env)

    artifact = app / "build/outputs/apk/debug/nxnative-debug.apk"
    with zipfile.ZipFile(artifact) as z:
        if z.read("assets/drivers/Turnip_Gen8_V39.zip") != driver.read_bytes():
            raise ValueError("Bundled Turnip archive differs from the source driver zip")
        for name in (
            "assets/pack/python.zip",
            "assets/pack/tools.zip",
            "lib/arm64-v8a/liber_dcx.so",
            "lib/arm64-v8a/libnxpack.so",
            "lib/arm64-v8a/libdmsh_xlate.so",
            "lib/arm64-v8a/libnxhost_0400F5802371E000.so",
        ):
            z.getinfo(name)

    out_name = args.out_name or (f"Elden-Native-{args.app_suffix}.apk" if args.app_suffix else "Elden-Native.apk")
    target = out / out_name
    shutil.copyfile(artifact, target)
    target.with_suffix(".apk.sha256").write_text(
        hashlib.sha256(target.read_bytes()).hexdigest() + "  " + target.name + "\n", encoding="ascii"
    )
    print(f"Built {target} ({target.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()

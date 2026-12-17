"""Rebuild the standalone play APK on this Windows development machine."""
import hashlib
import io
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

root = Path(__file__).resolve().parent
out = root / "draft"
stage = out / "native-stage"
apk = out / "bn-original.apk"
app = root / "runtime/android/app"
os.chdir(root)
# Original v0.3.54 release, downloaded from the checkout's upstream repository.
if hashlib.sha256(apk.read_bytes()).hexdigest() != "462157f548bbbd12fb632720333985899afcfc89e667e44beace58e508116ebc":
    raise ValueError("Expected the same Banana Native v0.3.54 Android release used for this build")
libs = stage / "lib"
driver = out / "Turnip_Gen8_V39.zip"
if hashlib.sha256(driver.read_bytes()).hexdigest() != "572e415c11b636ea2a4c4968c60a9b24e459302549c8ea38e814dbd07e40654d":
    raise ValueError("Expected the verified Turnip Gen8 V39 archive")
assets = stage / "turnip-assets"
(assets / "drivers").mkdir(parents=True, exist_ok=True)
shutil.copyfile(driver, assets / "drivers" / driver.name)
skel = out / "libthorflow_skel.so"
packed_skel = assets / "lsfg" / skel.name
if skel.exists():
    if hashlib.sha256(skel.read_bytes()).hexdigest() != "9f5082b66836784283cbe0d3f289b2db37c57c5e740b84474a74aaa4678eb539":
        raise ValueError("Expected the verified lsfg-hexagon a931d0b library with BacterIA")
    packed_skel.parent.mkdir(exist_ok=True)
    shutil.copyfile(skel, packed_skel)
else:
    packed_skel.unlink(missing_ok=True)
libs.mkdir(exist_ok=True, parents=True)
with zipfile.ZipFile(apk) as z:
    for lib in ("python3.14", "nxpack", "zbicdec", "cra", "dmsh_xlate", "SPIRV-Tools-shared"):
        name = "lib" + lib + ".so"
        (libs / name).write_bytes(z.read("lib/arm64-v8a/" + name))
    with zipfile.ZipFile(io.BytesIO(z.read("assets/pack/python.zip"))) as python_home:
        python_home.extractall(stage / "python")

sdk = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk"
python = Path(os.environ["TEMP"]) / "er-nup-env/Scripts/python.exe"
toolchain = sdk / "ndk/30.0.16248370/toolchains/llvm/prebuilt/windows-x86_64/bin"
os.environ.update(ANDROID_HOME=str(sdk), PYTHONUTF8="1",
                  CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=str(toolchain / "aarch64-linux-android33-clang.cmd"),
                  RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384")
subprocess.run([python, "-c", "import fontTools"], check=True)
subprocess.run(["cargo", "build", "--locked", "--release", "--target", "aarch64-linux-android",
                "--manifest-path", "decoder/Cargo.toml"], check=True)
shutil.copyfile("decoder/target/aarch64-linux-android/release/liber_dcx.so", libs / "liber_dcx.so")
subprocess.run([app / "gradlew.bat", "-PnxGames=0400F5802371E000", "-PnxPlay=true",
                "-PnxVersion=0.23", "-PnxVersionCode=6",
                f"-PnxTurnipAssets={assets}",
                "-PnxPackEngine=native", f"-PnxPackStage={stage}", f"-PnxPython={python}",
                "--max-workers=3", "assembleDebug"], cwd=app, check=True)
artifact = app / "build/outputs/apk/debug/nxnative-debug.apk"
with zipfile.ZipFile(artifact) as z:
    if z.read("assets/drivers/" + driver.name) != driver.read_bytes():
        raise ValueError("Bundled Turnip archive differs from the original")
    for name in ("assets/pack/python.zip", "assets/pack/tools.zip", "lib/arm64-v8a/liber_dcx.so",
                 "lib/arm64-v8a/libnxpack.so", "lib/arm64-v8a/libdmsh_xlate.so"):
        z.getinfo(name)
target = out / "Elden-Native.apk"
shutil.copyfile(artifact, target)
target.with_suffix(".apk.sha256").write_text(hashlib.sha256(target.read_bytes()).hexdigest() + "  " + target.name + "\n", encoding="ascii")

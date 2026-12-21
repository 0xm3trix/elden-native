"""Rebuild the standalone play APK on this Windows development machine."""
import argparse
import runpy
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
parser = argparse.ArgumentParser()
parser.add_argument("--dual", action="store_true", help="Build the isolated Switch 2 and PS4 test app")
parser.add_argument("--dual-tests", action="store_true", help="Also build the emulator-only test runner")
parser.add_argument("--dual-update", action="store_true", help="Build both editions for the existing Elden Native installation")
args = parser.parse_args()
if args.dual_update and (args.dual or args.dual_tests):
    parser.error("--dual-update requires the main app identity")
dual = args.dual or args.dual_tests or args.dual_update
extra = ["-PnxPs4Main=true"] if args.dual_update else []
if dual:
    stage_ps4 = runpy.run_path(str(root / "runtime/android/prepare_ps4.py"))["stage"]()
    extra.append(f"-PnxPs4Stage={stage_ps4}")
(out / "native-stage/lib").mkdir(parents=True, exist_ok=True)
# Original v0.3.54 release, downloaded from the checkout's upstream repository.
if hashlib.sha256(apk.read_bytes()).hexdigest() != "462157f548bbbd12fb632720333985899afcfc89e667e44beace58e508116ebc":
    raise ValueError("Expected the same Banana Native v0.3.54 Android release used for this build")
libs = stage / "lib"
drivers = {
    "Turnip_Gen8_V39.zip": "572e415c11b636ea2a4c4968c60a9b24e459302549c8ea38e814dbd07e40654d",
    "Turnip-v27.0.0-20261217-r2.zip": "e7a8c20e62a3e29b6291cbc0841fc6bf3bc65f63c6e8ed4fa87c1c238955c869",
}
assets = stage / "turnip-assets"
(assets / "drivers").mkdir(parents=True, exist_ok=True)
for name, digest in drivers.items():
    if hashlib.sha256((out / name).read_bytes()).hexdigest() != digest:
        raise ValueError(f"Unexpected driver archive: {name}")
    shutil.copyfile(out / name, assets / "drivers" / name)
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
# Build only the standalone Vulkan layer. Keep its exact source (including
# COPYING notices and third-party licences) with the separately loaded .so.
revision = "98abe0c06eef8c3a3cf42b758af0c60a2da0ffd4"
bridge = out / "MaliBridge"
if not bridge.exists():
    subprocess.run(["git", "init", str(bridge)], check=True)
git = ["git", "-C", str(bridge)]
if subprocess.run(git + ["cat-file", "-e", revision], stderr=subprocess.DEVNULL).returncode:
    subprocess.run(git + ["fetch", "--depth=1", "https://github.com/ASEbrahim/MaliBridge.git", revision], check=True)
source = out / ("mb-" + revision)
archive = assets / "MaliBridge-source.zip"
upstream = out / ("mb-" + revision + ".zip")
subprocess.run(git + ["archive", "--format=zip", "-o", str(upstream), revision], check=True)
# Android's loader requires identical exported instance and device layer
# properties to chain vkCreateDevice. Package the adapted source alongside it.
adapter = root / "runtime/android/mali/device-layer.inc"
with zipfile.ZipFile(upstream) as z, zipfile.ZipFile(archive, "w") as packaged:
    for entry in z.infolist():
        if entry.is_dir():
            continue
        data = z.read(entry)
        if entry.filename == "layer/layer.cpp":
            data = data.replace(b"VK_LAYER_MALIBRIDGE_compat", b"VK_LAYER_ELDEN_compat")
            data = data.replace(b"MaliBridge Compatibility & Feature Emulation Layer for Arm Mali",
                                b"Elden Native Android compatibility layer (modified)")
            data += b"\n" + adapter.read_bytes()
        target = source / entry.filename
        if not target.is_file() or target.read_bytes() != data:
            target.parent.mkdir(exist_ok=True, parents=True)
            target.write_bytes(data)
        packaged.writestr(entry, data)
cm = sdk / "cmake/3.22.1/bin"
build = out / ("mb-build-" + revision[:8])
subprocess.run([cm / "cmake.exe", "-S", source, "-B", build, "-G", "Ninja",
                f"-DCMAKE_MAKE_PROGRAM={cm / 'ninja.exe'}",
                f"-DCMAKE_TOOLCHAIN_FILE={sdk / 'ndk/30.0.16248370/build/cmake/android.toolchain.cmake'}",
                "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-29",
                "-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release"], check=True)
layer = "VkLayer_malibridge_compat"
subprocess.run([cm / "cmake.exe", "--build", build, "--target", layer, "-j", "4"], check=True)
layer_lib = "lib" + layer + ".so"
shutil.copyfile(build / layer_lib, libs / layer_lib)
subprocess.run([app / "gradlew.bat", "-PnxGames=0400F5802371E000", "-PnxPlay=true",
                *extra, "-PnxVersion=0.30", "-PnxVersionCode=12",
                f"-PnxTurnipAssets={assets}",
                "-PnxPackEngine=native", f"-PnxPackStage={stage}", f"-PnxPython={python}",
                "--max-workers=3", "assembleDebug",
                *(["assembleDebugAndroidTest"] if args.dual_tests else [])], cwd=app, check=True)
artifact = app / "build/outputs/apk/debug/nxnative-debug.apk"
with zipfile.ZipFile(artifact) as z:
    for name, digest in drivers.items():
        if hashlib.sha256(z.read("assets/drivers/" + name)).hexdigest() != digest:
            raise ValueError(f"Bundled driver archive differs from the original: {name}")
    for name in ("lib/arm64-v8a/" + layer_lib, "assets/MaliBridge-source.zip", "assets/pack/python.zip", "assets/pack/tools.zip", "lib/arm64-v8a/liber_dcx.so",
                 "lib/arm64-v8a/libnxpack.so", "lib/arm64-v8a/libdmsh_xlate.so"):
        z.getinfo(name)
    if dual:
        for lib in ("ps4platform", "bbprepare", "bbgpu", "main", "SDL3", "orbis_pkg", "ps4_hook_impl", "hook_impl"):
            z.getinfo("lib/arm64-v8a/lib" + lib + ".so")
        z.getinfo("assets/ps4/licenses.txt")
target = out / ("Elden-Native-Update.apk" if args.dual_update else "Elden-Native-Dual.apk" if dual else "Elden-Native.apk")
shutil.copyfile(artifact, target)
target.with_suffix(".apk.sha256").write_text(hashlib.sha256(target.read_bytes()).hexdigest() + "  " + target.name + "\n", encoding="ascii")

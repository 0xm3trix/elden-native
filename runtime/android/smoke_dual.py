"""Exercise only the dedicated DualTest Android emulator. No game or phone required."""
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

from prepare_ps4 import APP, CACHE

ADB = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/platform-tools/adb.exe"
PKG = "dev.eldennative.android.dual"
HOME = PKG + "/dev.nxnative.android.MainActivity"
PS4 = PKG + "/com.daedalus.eldenring.Launcher"


def adb(*args):
    return subprocess.check_output([ADB, "-P", "5048", "-s", "127.0.0.1:5585", *args],
                                   timeout=60).decode("utf8").strip()


def wait_for(activity):
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        window = adb("shell", "dumpsys window | grep mCurrentFocus")
        if activity + "}" in window:
            return
        time.sleep(.25)
    raise AssertionError(f"Expected {activity}, got {window}")


def home_nodes():
    wait_for(HOME)
    dump = adb("shell", "uiautomator dump /data/local/tmp/dual.xml >/dev/null && cat /data/local/tmp/dual.xml")
    return list(ET.fromstring(dump).iter("node"))


def check_edition(label):
    nodes = home_nodes()
    if not any(n.get("text") == label and n.get("selected") == "true" for n in nodes):
        raise AssertionError("Incorrect edition selection: " + label)
    text = " ".join(n.get("text", "") for n in nodes)
    if label == "PS4" and ".nup" in text or label == "Switch 2" and ".pkg" in text:
        raise AssertionError("Wrong file instructions for " + label)


def tap(label):
    for node in home_nodes():
        if node.get("package") == PKG and label in (node.get("content-desc"), node.get("text")):
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            wait_for(HOME)
            adb("shell", "input", "tap", str((left + right)//2), str((top + bottom)//2))
            return
    raise AssertionError("Missing home option " + label)


def main():
    if (adb("shell", "getprop", "ro.kernel.qemu") != "1" or
            adb("shell", "getprop", "ro.boot.qemu.avd_name") != "DualTest"):
        raise SystemExit("Requires the dedicated DualTest emulator")
    for apk in (CACHE / "Elden-Native-Dual.apk",
                APP / "build/outputs/apk/androidTest/debug/nxnative-debug-androidTest.apk"):
        if "Success" not in adb("install", "-r", apk):
            raise AssertionError("Installation failed for " + str(apk))
    runner = PKG + ".test/com.daedalus.eldenring.DualProbe"
    result = adb("shell", "am", "instrument", "-w", "-e", "edition", "switch", runner)
    print(result)
    if "INSTRUMENTATION_CODE: -1" not in result or "switch=host and input bridge loaded" not in result:
        raise AssertionError("Switch 2 load failed")
    result = adb("shell", "am", "instrument", "-w", runner)
    print(result)
    if "INSTRUMENTATION_CODE: -1" not in result or "driverPaths=separate" not in result:
        raise AssertionError("Native or save tests failed")
    def launch():
        adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
            "-c", "android.intent.category.LAUNCHER", "-f", "0x10200000", "-n", HOME)
        wait_for(HOME)
    launch()
    tap("Switch 2")
    check_edition("Switch 2")
    tap("PS4")
    check_edition("PS4")
    adb("shell", "input", "keyevent", "HOME")
    time.sleep(.6)
    launch()
    time.sleep(1.5)  # Android may rotate twice while returning from the system launcher.
    check_edition("PS4")
    config = adb("shell", "am get-config")
    width = re.search(r"-w(\d+)dp", config)
    if not width:
        raise AssertionError("Missing screen width")
    narrow = int(width.group(1)) < 600
    tap("Settings")
    wait_for(HOME if narrow else PS4)
    time.sleep(.7)
    dump = adb("shell", "uiautomator dump /data/local/tmp/dual.xml >/dev/null && cat /data/local/tmp/dual.xml")
    if "Game files" not in dump or "Graphics driver" not in dump:
        raise AssertionError("Missing PS4 settings categories")
    if narrow:
        tap("Graphics driver")
        wait_for(PS4)
        adb("shell", "input", "keyevent", "BACK")
        wait_for(HOME)
        if not any(n.get("text") == "Game files" for n in home_nodes()):
            raise AssertionError("Back did not return to PS4 categories")
    adb("shell", "input", "keyevent", "BACK")
    wait_for(HOME)
    tap("Add game")
    labels = " ".join(n.get("text", "") for n in home_nodes())
    if "Cancel" not in labels or not ("eboot.bin" in labels or "All files access" in labels):
        raise AssertionError("Missing PS4 Add game dialog")
    adb("shell", "input", "keyevent", "BACK")
    check_edition("PS4")
    tap("Switch 2")
    check_edition("Switch 2")


if __name__ == "__main__":
    main()

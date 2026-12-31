"""Run after python build-standalone.py --dual."""
from pathlib import Path
import hashlib
import os
import sys
import re
import subprocess
import tempfile
import unittest
from unittest import mock
import zipfile
import xml.etree.ElementTree as ET
import prepare_ps4 as ps4


MAIN = "--dual-update" in sys.argv
if MAIN:
    sys.argv.remove("--dual-update")


class DualBuild(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.apk = zipfile.ZipFile(ps4.CACHE / ("Elden-Native-Update.apk" if MAIN else "Elden-Native-Dual.apk"))
        cls.addClassCleanup(cls.apk.close)

    def test_runtime_payloads(self):
        lib = "lib/arm64-v8a/"
        with zipfile.ZipFile(ps4.CACHE / "daedalus-0.1.1.apk") as original:
            for path in original.namelist():
                if path.startswith(lib) and path.endswith(".so"):
                    name = Path(path).name
                    if name in ps4.HOOKS:
                        name = "libps4_" + name[3:]
                    data = original.read(path)
                    if name == "libbbgpu.so":
                        data = ps4.elden_overlay(data)
                    self.assertEqual(self.apk.read(lib + name), data, path)
        for name in ("hook_impl", "main_hook"):
            self.assertNotEqual(self.apk.read(lib + "lib" + name + ".so"),
                                self.apk.read(lib + "libps4_" + name + ".so"))
        for name in ("nxpack", "ps4platform", "nxhost_0400F5802371E000", "nxlaunch_0400F5802371E000", "dmsh_xlate"):
            self.assertGreater(self.apk.getinfo(lib + "lib" + name + ".so").file_size, 0)
        for path in ("ps4/licenses.txt", "ps4/sources.txt", "pack/python.zip", "pack/tools.zip",
                     "translations.json", "drivers/Turnip_V41_Elden_Ring_ER23.zip"):
            self.assertGreater(self.apk.getinfo("assets/" + path).file_size, 0)
        self.assertFalse(any(p.lower().endswith((".pkg", ".nup", "eboot.bin")) for p in self.apk.namelist()))

    def test_elden_only_overlay(self):
        renderer = self.apk.read("lib/arm64-v8a/libbbgpu.so")
        self.assertEqual(hashlib.sha256(renderer).hexdigest(),
                         "75f31660210e53ddae4fa5c40cc751052e38d2e0b75a76a7b7351f6637632d2a")
        with self.assertRaises(ValueError):
            ps4.elden_overlay(renderer)
        for name in self.apk.namelist():
            if name.startswith("classes") and name.endswith(".dex"):
                self.assertNotIn(b"PS4 tools", self.apk.read(name))

    def test_installed_manifest(self):
        # Check Gradle's final, merged binary manifest including applicationId and processes.
        apk = Path(self.apk.filename)
        self.assertEqual(apk.with_suffix(".apk.sha256").read_text().split()[0],
                         hashlib.sha256(apk.read_bytes()).hexdigest())
        sdk = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/build-tools"
        tools = max((d for d in sdk.iterdir() if (d / "aapt2.exe").exists()
                     and (d / "apksigner.bat").exists() and re.fullmatch(r"[0-9.]+", d.name)),
                    key=lambda d: tuple(map(int, d.name.split("."))))
        subprocess.run([tools / "apksigner.bat", "verify", apk], check=True)
        xml = subprocess.check_output([tools / "aapt2.exe", "dump", "xmltree", apk,
                                       "--file", "AndroidManifest.xml"]).decode()
        self.assertIn('package="dev.eldennative.android"' if MAIN else 'package="dev.eldennative.android.dual"', xml)
        self.assertRegex(xml, r':extractNativeLibs\(\w+\)=true')
        self.assertNotIn("E: instrumentation ", xml)
        blocks = re.split(r"(?m)^ +E: activity(?:-alias)? ", xml)[1:]
        launchers = [b for b in blocks if "android.intent.category.LAUNCHER" in b]
        self.assertEqual(len(launchers), 1)
        self.assertIn('"dev.nxnative.android.MainActivity"', launchers[0])
        for name, proc in (("Launcher", ":ps4"), ("GameActivity", ":ps4"),
                           ("GameActivity$Restart", ":ps4restart")):
            matches = [b for b in blocks if '"com.daedalus.eldenring.' + name + '"' in b]
            self.assertEqual(len(matches), 1, name)
            self.assertRegex(matches[0], r':exported\(\w+\)=false')
            self.assertRegex(matches[0], r':process\(\w+\)="' + proc + '"')

    def test_stage_recovery(self):
        with tempfile.TemporaryDirectory() as folder:
            cache = Path(folder)
            stage = cache / "dual-stage"
            stage.mkdir()
            marker = stage / "AndroidManifest.xml"
            marker.write_text("working", encoding="utf8")
            payload = b"local test fixture"
            (cache / "daedalus-0.1.1.apk").write_bytes(payload)
            with mock.patch.multiple(ps4, CACHE=cache, STAGE=stage, SHA=hashlib.sha256(payload).hexdigest()):
                with mock.patch.object(ps4, "populate", side_effect=ValueError("source mismatch")):
                    with self.assertRaisesRegex(ValueError, "source mismatch"):
                        ps4.stage()
                self.assertEqual(marker.read_text(), "working")
                # An unrelated directory with a manifest must not be replaced.
                with mock.patch.object(ps4, "populate"):
                    with self.assertRaisesRegex(ValueError, "Unexpected contents"):
                        ps4.stage()
                self.assertEqual(marker.read_text(), "working")

    def test_staged_routes(self):
        ns = "{http://schemas.android.com/apk/res/android}"
        manifest = ET.parse(ps4.STAGE / "AndroidManifest.xml")
        activities = {a.get(ns+"name"): a for a in manifest.findall("application/activity")}
        self.assertEqual([name for name,a in activities.items()
                          if any(c.get(ns+"name") == "android.intent.category.LAUNCHER"
                                 for c in a.findall("intent-filter/category"))], [".MainActivity"])
        self.assertIn(".MainActivity", activities)
        for name in ("Launcher", "GameActivity", "GameActivity$Restart"):
            a = activities["com.daedalus.eldenring." + name]
            self.assertEqual(a.get(ns+"exported"), "false")
            self.assertTrue(a.get(ns+"process").startswith(":ps4"))

    def test_ps4_preparation_routes(self):
        package = ps4.STAGE / "java/com/daedalus/eldenring"
        launcher = (package / "Launcher.java").read_text(encoding="utf8")
        installer = (package / "PkgInstaller.java").read_text(encoding="utf8")
        self.assertNotIn("playButton",launcher)
        self.assertNotIn("thenPlay",launcher)
        self.assertIn("if(success)activity.runOnUiThread(installed);",installer)
        self.assertIn("this::completeImport",launcher)
        self.assertIn("if (dir.equals(folder()) && prepared()) returnHome();",launcher)
        self.assertIn("setResult(RESULT_OK);",launcher)

    def test_intro_logos(self):
        self.run_java_test("IntroLogos")

    def test_widescreen(self):
        self.run_java_test("Ps4Screen")

    def run_java_test(self, name):
        package = Path("com/daedalus/eldenring")
        dual = ps4.APP / "src/dual"
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", folder,
                            dual / "java" / package / f"{name}.java",
                            dual / "test" / package / f"{name}Test.java"], check=True)
            subprocess.run(["java", "-cp", folder, f"com.daedalus.eldenring.{name}Test"], check=True)

    def test_setup(self):
        package = Path("com/daedalus/eldenring")
        dual = ps4.APP / "src/dual"
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", root,
                            dual / "java" / package / "Ps4Setup.java",
                            dual / "test" / package / "Ps4SetupTest.java",
                            ps4.STAGE / "java" / package / "EldenFiles.java"], check=True)
            game = root / "test game folder"
            game.mkdir()
            subprocess.run(["java", "-cp", root, "com.daedalus.eldenring.Ps4SetupTest", game], check=True)

    def test_ps4_content(self):
        package = Path("com/daedalus/eldenring")
        dual = ps4.APP / "src/dual"
        staged = ps4.STAGE / "java" / package
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", folder,
                            dual / "java" / package / "Ps4Content.java",
                            dual / "test" / package / "Ps4ContentTest.java",
                            staged / "EldenFiles.java", staged / "EldenPackage.java"], check=True)
            subprocess.run(["java", "-cp", folder, "com.daedalus.eldenring.Ps4ContentTest", folder], check=True)

    def test_settings_are_separate(self):
        package = ps4.STAGE / "java/com/daedalus/eldenring"
        for f in package.glob("*.java"):
            s = f.read_text(encoding="utf8")
            self.assertNotIn('getSharedPreferences("launcher"', s)
            self.assertNotIn('getExternalFilesDir(null)', s)
        self.assertIn('Ps4Hooks.dir(this)', (package / "GameActivity.java").read_text(encoding="utf8"))


if __name__ == "__main__":
    unittest.main()

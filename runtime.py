"""Restore the pinned upstream checkout or export reviewed local changes."""
from pathlib import Path
import argparse
import shutil
import subprocess

ROOT = Path(__file__).resolve().parent
BASE = "41b24b42ee94b833e90d25be37cd73d75e5926d5"
URL = "https://git.eden-emu.dev/Wick3dPhant0m/BananaNative.git"
PATCH = ROOT / "runtime.patch"
PROFILE = ROOT / "profile"
TITLE = "0400F5802371E000"
FILES = ["game.tsv", "geo_pairs.tsv", "patches.py", "pso_pairs.tsv",
         "shader_facts.tsv", "shader_files.tsv", "shader_map.tsv", "shader_pairs.tsv"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["restore", "export", "check"])
    parser.add_argument("--checkout", type=Path, default=ROOT / "BananaNative")
    args = parser.parse_args()
    repo = args.checkout.resolve()

    def git(*cmd):
        return subprocess.check_output(["git", "-C", str(repo), *cmd])

    if args.action == "restore" and not repo.exists():
        subprocess.run(["git", "clone", "--depth", "1", "--branch", "v0.3.54", URL, str(repo)], check=True)
    if git("rev-parse", "HEAD").decode().strip() != BASE:
        raise SystemExit("Expected Banana Native v0.3.54 at " + BASE)
    files = {name: repo / "dm/games" / TITLE / name for name in FILES}
    files["vka_tess.h"] = repo / "dm/gfx/vk_android/vka_tess.h"
    if args.action == "restore":
        if git("status", "--porcelain") or any(p.exists() for p in files.values()):
            raise SystemExit("Restore requires a clean upstream checkout. Existing files left alone.")
        git("apply", "--check", str(PATCH))
        git("apply", str(PATCH))
        for name, target in files.items():
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(PROFILE / name, target)
    changes = git("diff", "--no-ext-diff", "--no-color", "--full-index", BASE,
                  "--", "android/app/build.gradle", "android/app/src/main", "dm/gfx", "dm/host/crash.c")
    if args.action == "export":
        if not changes or b"Binary files " in changes:
            raise SystemExit("Expected a nonempty source patch")
        PROFILE.mkdir(exist_ok=True)
        for name, source in files.items():
            shutil.copyfile(source, PROFILE / name)
        PATCH.write_bytes(changes)
    if changes != PATCH.read_bytes():
        raise SystemExit("Runtime patch differs from checkout")
    for name, source in files.items():
        if source.read_bytes().replace(b"\r\n", b"\n") != (PROFILE / name).read_bytes().replace(b"\r\n", b"\n"):
            raise SystemExit("Profile differs at " + name)
    print("Verified runtime patch and profile against", BASE)


if __name__ == "__main__":
    main()

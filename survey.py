"""Survey the local NUP with Banana Native. No package files are written."""
from pathlib import Path
import sys
root = Path(__file__).resolve().parent
repo = root / "scanner"
sys.path.insert(0, str(repo / "dm/games"))
import profile_guess as pg
import nup

package, = root.glob("*.nup")
image = nup.Nup(str(package))
base = image.default()
title = f"{base.title_id:016X}"
if title != "0400F5802371E000" or base.kind != nup.BASE or base.version != 131072:
    sys.exit("Expected the Tarnished Edition base package")
path = str(package) + ":base/"
facts = pg.facts_of(path + "exefs", path + "romfs")
if facts["program"] != base.title_id:
    sys.exit("Program ID differs from package ID")
settings = pg.guess(facts)
modules = settings["modules"][0].split()
ids = [name + "=" + facts["mods"][name]["bid"] for name in modules]
version = "v" + str(base.version)
lines = [
    "# Experimental only. No launch or shader validation on Android.",
    "# Display version from the package filename.",
    "title_id\t" + title, "program_id\t" + title,
    "name\tELDEN RING Tarnished Edition",
    "romfs_marker\tregulation.bin", "pad_layout\tfull",
    # Banana Native indexes the base slot as v0, even with an embedded revision.
    "\t".join(["build", "v0", "1.0.1", *ids]),
    "package\tv0",
]
report = [f"{title} {version}, {image.nf} files, SDK {facts['sdk']}",
          f"GLSLC outputs in main: {facts['glslc']}, loose SPIR-V files: {facts['romfs']['mags']['SPIR-V']}"]
for name, mod in facts["mods"].items():
    report.append(f"{name}: {mod['bid']}")
for key, (value, reason) in settings.items():
    report.append(f"{key}: {value} ({reason})")
    if key not in {"title_id","program_id","name","pad_layout","build","package"}:
        lines.append(f"{key}\t{value}")
lines.extend(["shader_groups\t/shader/=shader",
              "shader_note\tELDEN RING Tarnished Edition experimental shader archive scan",
              "shader_versions\t" + version,
              # First phone run measured 0x54d8000 bytes excluding large BSS.
              "mem_used\t0x5600000"])
draft = root / "draft" / title
draft.mkdir(parents=True, exist_ok=True)
(draft / "game.tsv").write_text("\n".join(lines)+"\n", encoding="utf-8")
(root / "profile-preview.txt").write_text("\n".join(report)+"\n", encoding="utf-8")

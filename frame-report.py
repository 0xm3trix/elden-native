"""Summarize completed Banana Native ctl captures from one or more launcher logs."""
from pathlib import Path
from statistics import mean
import math
import re
import sys

FRAME = re.compile(
    r"capture frame [0-9]+: ([0-9.]+) ms, ([0-9]+) draws \(([0-9]+) skipped\).*?"
    r"([0-9]+) render passes, ([0-9]+) full barriers, .*?"
    r"([0-9]+) submissions; recording ([0-9.]+) ms, GPU ([0-9.]+) ms"
)


def report(rows, label):
    if not rows:
        return
    dt, draws, skips, passes, barriers, submits, rec, gpu = zip(*rows)
    budget = 1000 / 60
    times = sorted(dt)
    percentiles = [times[math.ceil(p * len(dt)) - 1] for p in (.50, .95, .99)]
    print(f"{label}: {len(dt)} frames, {1000/mean(dt):.2f} fps, "
          f"frame p50/95/99 {'/'.join(f'{ms:.2f}' for ms in percentiles)} ms, "
          f">40ms {sum(ms > 40 for ms in dt)}, draws {mean(draws):.0f}, "
          f"skips {sum(skips):.0f}, passes {mean(passes):.1f}, barriers {mean(barriers):.1f}, submits {mean(submits):.1f}, "
          f"recording {mean(rec):.1f} ms, GPU {mean(gpu):.2f} ms, "
          f"within 60 FPS budget: GPU {sum(t <= budget for t in gpu)}/{len(rows)}, "
          f"whole frame {sum(t <= budget for t in dt)}/{len(rows)}")


def summarize(path):
    settings = {}
    batches = {}
    rows = []
    label = None
    print(path.name)
    with path.open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if "[vk] driver: " in line:
                print("Driver", line.split("[vk] driver: ", 1)[1].split(" (")[0].strip())
            if "ctl: env " in line and " applied at frame " in line:
                option = line.split("ctl: env ")[1].split()[0]
                settings[option.split("=")[0]] = option
            elif "ctl: capture of frames" in line:
                rows = []
                label = " ".join(settings.values()) or "default"
            elif "ctl: capture frame " in line:
                match = FRAME.search(line)
                if match:
                    rows.append(tuple(map(float, match.groups())))
            elif "ctl: capture done" in line and label:
                report(rows, label)
                if rows and settings:
                    batches.setdefault(label, []).append(rows)
                label = None
    for name, samples in batches.items():
        if len(samples) > 1:
            report([row for sample in samples for row in sample], f"Combined {len(samples)} captures {name}")


if __name__ == "__main__":
    for name in sys.argv[1:]:
        summarize(Path(name))

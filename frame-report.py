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


PHASES = ("slot", "join", "lock", "submit", "present")
TIMING = re.compile(r"; " + ", ".join(name + r" ([0-9.]+)" for name in PHASES) + " ms")


def report(rows, label):
    if not rows:
        return
    dt, draws, skips, passes, barriers, submits, rec, gpu = zip(*(row[:8] for row in rows))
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


    if all(len(row) == 8 + len(PHASES) for row in rows):
        slow = [row for row in rows if row[0] > 40]
        print("  ms mean/p95" + ("/mean over 40ms frames" if slow else "") + " (overlapping counters)")
        for i, name in enumerate(PHASES, 8):
            values = sorted(row[i] for row in rows)
            tail = f"/{mean(row[i] for row in slow):.3f}" if slow else ""
            print(f"  {name} {mean(values):.3f}/{values[math.ceil(.95*len(rows))-1]:.3f}{tail}")


def summarize(path):
    settings = {}
    batches = {}
    rows = []
    label = None
    expected = None
    print(path.name)
    with path.open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if "[vk] driver: " in line:
                print("Driver", line.split("[vk] driver: ", 1)[1].split(" (")[0].strip())
            # The panel and the live limit command both bypass env overrides.
            # Keep captures at different frame limits in separate batches.
            limit = re.search(r"main: frame limit (\d+) fps", line)
            if limit:
                settings["limit"] = f"limit={limit[1]}"
            elif "ctl: env " in line and " applied at frame " in line:
                option = line.split("ctl: env ")[1].split()[0]
                settings[option.split("=")[0]] = option
            if label and settings != start_settings:
                print(f"Excluded capture with changed settings {label}")
                label = None
            if "ctl: capture of frames" in line:
                rows = []
                start_settings = settings.copy()
                span = re.search(r"capture of frames (\d+)-(\d+)", line)
                expected = int(span[2]) - int(span[1]) + 1 if span else None
                label = " ".join(settings.values()) or "default"
            elif label and "ctl: capture frame " in line:
                match = FRAME.search(line)
                if match:
                    # Keep FRAME's eight metrics stable for live capture clients.
                    number = int(match[0].split(":", 1)[0].split()[-1])
                    if span and number != int(span[1]) + len(rows):
                        print(f"Excluded out-of-sequence capture at frame {number} {label}")
                        label = None
                        continue
                    timing = TIMING.search(line, match.end())
                    values = match.groups() + (timing.groups() if timing else ())
                    rows.append(tuple(map(float, values)))
            elif "ctl: capture done" in line and label:
                if expected is not None and len(rows) != expected:
                    print(f"Excluded incomplete capture ({len(rows)}/{expected} frames) {label}")
                    label = None
                    continue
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

"""Summarize Banana Native ctl captures, [vk] pace telemetry, and GPU hangs/format warnings from launcher logs."""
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

PACE = re.compile(
    r"pace up to frame (\d+) \(([0-9.]+) s\): .*?; ([0-9.]+) fps; "
    r"GPU busy p50/p90 ([0-9.]+)/([0-9.]+) ms, recording start to GPU end p50/p90 ([0-9.]+)/([0-9.]+) ms; "
    r"replay recording ([0-9.]+) ms a frame \(its CPU ([0-9.]+)\), (\d+) draws; .*?"
    r"thermal (-?\d+), headroom ([^;]+); .*?GPU MHz (\d+)/(\d+)"
)

PACE_COST = re.compile(
    r"pace cost up to frame (\d+), a frame: recording ([0-9.]+) ms = draws ([0-9.]+) \+ texture prepare ([0-9.]+) \+ "
    r"submission start ([0-9.]+) \(waiting for a command buffer slot's GPU work ([0-9.]+), .*?all queue submits ([0-9.]+) a frame: "
    r"their lock ([0-9.]+) ms, the driver ([0-9.]+) ms; the lock held by the present ([0-9.]+) ms"
)

OQ_LINE = re.compile(r"occlusion queries per frame.*?([0-9.]+) reports.*?([0-9.]+) queries begun")
DESC_LINE = re.compile(r"push descriptor sets ([0-9.]+) % skipped.*?partial pushes \(DM_VK_PUSH_DELTA\) wrote ([0-9.]+) %")
LONGFRAME = re.compile(r"\[longframe\] frame \d+ \([0-9.]+ s\) whole frame ([0-9.]+) ms")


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
    paces = []
    costs = []
    oqs = []
    descs = []
    long_gt40 = 0
    hangs = []
    fmt_fallbacks = 0
    print(path.name)
    with path.open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if "[vk] driver: " in line:
                print("Driver", line.split("[vk] driver: ", 1)[1].split(" (")[0].strip())
            if "GPU hang:" in line or "VK_ERROR_DEVICE_LOST" in line or "CRASH sig=" in line or "FATAL " in line:
                hangs.append(line.strip())
            if "asked for a view as VkFormat" in line:
                fmt_fallbacks += 1
            if "[longframe]" in line:
                lm = LONGFRAME.search(line)
                if lm and float(lm[1]) > 40.0:
                    long_gt40 += 1
            if "occlusion queries per frame" in line:
                om = OQ_LINE.search(line)
                if om:
                    oqs.append((float(om[1]), float(om[2])))
            if "partial pushes (DM_VK_PUSH_DELTA)" in line:
                dm = DESC_LINE.search(line)
                if dm:
                    descs.append((float(dm[1]), float(dm[2])))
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
            elif "pace up to frame " in line:
                m = PACE.search(line)
                if m:
                    paces.append((
                        int(m[1]), float(m[3]), float(m[4]), float(m[5]),
                        float(m[6]), float(m[7]), float(m[8]), float(m[9]),
                        int(m[10]), int(m[11]), int(m[13]), int(m[14])
                    ))
            elif "pace cost up to frame " in line:
                m = PACE_COST.search(line)
                if m:
                    costs.append(tuple(float(m[i]) for i in range(2, 11)))
    for name, samples in batches.items():
        if len(samples) > 1:
            report([row for sample in samples for row in sample], f"Combined {len(samples)} captures {name}")
    active = [p for p in paces if p[2] >= 5.0 and p[8] >= 100]
    if active:
        fps = mean(p[1] for p in active)
        g50, g90 = mean(p[2] for p in active), mean(p[3] for p in active)
        s50, s90 = mean(p[4] for p in active), mean(p[5] for p in active)
        rec, cpu = mean(p[6] for p in active), mean(p[7] for p in active)
        draws = mean(p[8] for p in active)
        gclk = [p[10] for p in active]
        th_max = max(p[9] for p in active)
        print(f"Pace (active {len(active)}/{len(paces)} windows): {fps:.2f} fps, "
              f"GPU p50/p90 {g50:.1f}/{g90:.1f} ms, span p50/p90 {s50:.1f}/{s90:.1f} ms, "
              f"rec {rec:.1f} ms (CPU {cpu:.1f}), draws {draws:.0f}, "
              f"GPU MHz min/avg/max {min(gclk)}/{mean(gclk):.0f}/{max(gclk)} (cap {active[-1][11]}), thermal max {th_max}")
    if costs:
        active_costs = [c for c in costs if c[5] >= 5.0]
        if active_costs:
            print(f"Pace cost (active {len(active_costs)} windows): submits {mean(c[5] for c in active_costs):.1f}/f, "
                  f"slot-wait {mean(c[4] for c in active_costs):.1f} ms, "
                  f"submit-lock {mean(c[6] for c in active_costs):.1f} ms, "
                  f"present-lock {mean(c[8] for c in active_costs):.1f} ms")
    if oqs:
        print(f"Occlusion queries ({len(oqs)} windows): {mean(x[0] for x in oqs):.1f} reports/f, {mean(x[1] for x in oqs):.1f} queries begun/f")
    if descs:
        print(f"Descriptors ({len(descs)} windows): push-dedup {mean(x[0] for x in descs):.1f}% skipped, push-delta wrote {mean(x[1] for x in descs):.1f}%")
    if long_gt40:
        print(f"Longframes >40 ms: {long_gt40}")
    if fmt_fallbacks:
        print(f"Format-list view fallbacks: {fmt_fallbacks}")
    if hangs:
        print(f"Hangs/Crashes ({len(hangs)}):")
        for h in hangs[:10]:
            print("  ", h)


if __name__ == "__main__":
    for name in sys.argv[1:]:
        summarize(Path(name))

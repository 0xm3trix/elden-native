"""Group full DM_VK_GPUPROF_LIST captures by Vulkan target and shader."""
import argparse
import re
from collections import Counter
from statistics import mean, median


def frames(lines):
    current = None
    for line in lines:
        header = re.search(r"gpu prof: frame (\d+): (\d+) timestamps, ([\d.]+) ms GPU", line)
        if header:
            if current:
                yield current
            rows = []
            current = (int(header[1]), int(header[2]), float(header[3]), rows)
        if current and "gpu prof: step #" in line:
            match = re.search(r"step #\d+ ([\d.]+) ms: (.*?), (\d+) draws, (\d+) ops(.*)", line)
            if match:
                rows.append((float(match[1]), int(match[3]), int(match[4]), match[5], match[2]))
    if current:
        yield current


def split_frames(lines, first, last):
    """Only single-draw profiles attribute each step to one shader pair."""
    rows = None
    for line in lines:
        if "gpu prof split:" not in line:
            continue
        header = re.search(r"split: frame (\d+), (\d+) draws", line)
        if header:
            rows = [] if first <= int(header[1]) <= last and header[2] == "1" else None
        elif rows is not None:
            if "split: by pixel shader" in line:
                if rows:
                    yield rows
                rows = None
                continue
            match = re.search(
                r"split:\s+([vm] [a-f0-9]+/[a-f0-9]+) x(\d+) \((\d+) (vertices|workgroups)\): "
                r"[\d.]+ ms, ([\d.]+) above the floor", line)
            if match:
                rows.append((match[1], int(match[2]), int(match[3]), match[4], float(match[5])))


def report_split(parser, args):
    costs, draws, work, seen = Counter(), Counter(), Counter(), Counter()
    n = 0
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for rows in split_frames(log, args.first, args.last):
            n += 1
            for pair, count, units, kind, ms in rows:
                key = pair, kind
                costs[key] += ms
                draws[key] += count
                work[key] += units
            seen.update({(pair, kind) for pair, _, _, kind, _ in rows})
    if not n:
        parser.error("No complete DM_VK_GPUPROF_SPLIT=1 reports in range")
    print(f"{n} frames. Only the top 40 pairs per frame are logged.")
    print("Means cover listed frames only. Times exclude the estimated pass overhead.")
    print("     ms   draws        work              seen  shader pair")
    for key, cost in costs.most_common(16):
        k = seen[key]
        print(f"{cost/k:7.3f} {draws[key]/k:7.1f} {work[key]/k:11.0f} {key[1]:10} {k:4}  {key[0]}")


def report_bindings(parser, args):
    """Find potential image dependencies in one launch's DM_VK_BIND_LOG."""
    pattern = re.compile(
        r"bindings of (draw )?([a-f0-9]+)(?: stage (\d+))?: binding (\d+) .*?"
        r"what (\d+) desc \d+ dim \S+ flags (\S+) tid \d+ .*? serial (\d+) "
    )
    writers, readers = {}, {}
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for line in log:
            match = pattern.search(line)
            if not match:
                continue
            draw, key, stage, binding, what, flags, serial = match.groups()
            # vka_bind.h: VKA_R_IMG and VKA_R_TEX. Compare the backing
            # texture serial since storage and sampled views have distinct IDs.
            if not draw and what == "6" and int(flags, 0) & 3:
                writers.setdefault(serial, set()).add((key, int(binding)))
            elif draw and what == "5":
                readers.setdefault(serial, set()).add((key, stage, int(binding)))
    if not writers and not readers:
        parser.error("No image binding records. Enable DM_VK_BIND_LOG for both shader keys.")
    shared = writers.keys() & readers.keys()
    print(f"Shared texture count = {len(shared)}. Check access order and mip ranges before batching.")
    for serial in sorted(shared, key=int):
        print(f"Texture {serial}")
        for key, binding in sorted(writers[serial]):
            print(f"  compute {key} writable binding {binding}")
        for key, stage, binding in sorted(readers[serial]):
            print(f"  draw {key} stage {stage} sampled binding {binding}")


def report_comparison(parser, args):
    """Attribute GPU work by recorded frame number since results arrive asynchronously."""
    applied = re.compile(r"ctl: env " + re.escape(args.compare) + r"=(\S*) applied at frame (\d+)")
    changes = {}
    groups = {}
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for line in log:
            match = applied.search(line)
            if match:
                changes[int(match[2])] = match[1] or "(unset)"
        if not changes:
            parser.error(f"No live changes recorded for {args.compare}")
        schedule = iter(sorted(changes.items()))
        change = next(schedule)
        setting = "(initial)"
        log.seek(0)
        previous = -1
        for index, stamps, total, rows in frames(log):
            if index < previous:
                parser.error("Use one launch with increasing GPU frame numbers")
            previous = index
            while change and change[0] <= index:
                setting = change[1]
                change = next(schedule, None)
            if not args.first <= index <= args.last or not complete(stamps, total, rows):
                continue
            selected = [row for row in rows if f"; pass {args.target};" in row[3] + ";"]
            groups.setdefault(setting, []).append((sum(r[0] for r in selected), sum(r[1] for r in selected), len(selected)))
    if not any(row[2] for samples in groups.values() for row in samples):
        parser.error("No matching steps in complete frames. Use the exact target label from the default report.")
    print(f"{args.target} by {args.compare} (means include frames without the target)")
    print("frames  steps/frame  draws/frame  mean ms  median ms  setting")
    for value, samples in groups.items():
        times, draws, steps = zip(*samples)
        print(f"{len(samples):6}  {mean(steps):11.2f}  {mean(draws):11.1f}  {mean(times):7.3f}  {median(times):9.3f}  {value}")


def complete(stamps, total, rows):
    # Each step is rounded to 0.001 ms and the total to 0.01 ms.
    return bool(rows) and abs(sum(r[0] for r in rows) - total) <= .01 + stamps * .00051


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log")
    parser.add_argument("--first", type=int, default=0)
    parser.add_argument("--last", type=int, default=2**63)
    parser.add_argument("--shader", action="store_true", help="Group by the first listed shader pair in each step")
    parser.add_argument("--site", action="store_true", help="Group each target by the source line that ended the step")
    parser.add_argument("--work", action="store_true", help="Separate mixed draw/compute steps from graphics-only steps")
    parser.add_argument("--split", action="store_true", help="Rank shader pairs from single-draw GPU profiles")
    parser.add_argument("--bindings", action="store_true", help="Match compute outputs and draw inputs in a single launch's DM_VK_BIND_LOG")
    parser.add_argument("--compare", metavar="SWITCH", help="Compare GPU time by a live switch in a single launch")
    parser.add_argument("--target", help="Exact pass label for --compare, e.g. '4096x4096x1 d:124'")
    args = parser.parse_args()
    if args.compare or args.target:
        if not args.compare or not args.target or args.bindings or args.split or args.shader or args.site or args.work:
            parser.error("Use --compare SWITCH and --target LABEL together, optionally with --first and --last")
        return report_comparison(parser, args)
    if args.bindings:
        if args.split or args.site or args.shader or args.work or args.first != 0 or args.last != 2**63:
            parser.error("--bindings reads the entire binding log and must be used alone")
        return report_bindings(parser, args)
    if args.split:
        if args.site or args.shader or args.work:
            parser.error("--split uses a separate profile format and cannot be combined with --site, --work or --shader")
        return report_split(parser, args)
    costs, counts = Counter(), Counter()
    n = 0
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for index, stamps, total, rows in frames(log):
            if not args.first <= index <= args.last or not rows:
                continue
            if not complete(stamps, total, rows):
                print(f"Skipping incomplete frame {index}")
                continue
            print(f"Frame {index}   {total:.2f} ms   {len(rows)} steps")
            n += 1
            for ms, draws, ops, desc, site in rows:
                target = re.search(r"; pass ([^;]+)", desc)
                key = target[1] if target else "transfers" if ops else "other"
                if args.work:
                    compute = re.search(r"\b\d+v \d+m [1-9]\d*c\b", desc)
                    if compute or draws:
                        kind = "mixed" if compute and draws else "compute" if compute else "draw"
                        key = kind + " " + (target[1] if target else "no target")
                shader = re.search(r" [vmc] ([a-f0-9]+/[a-f0-9]+)", desc)
                if args.shader and shader:
                    key += " " + shader[1]
                if args.site:
                    key += " " + site
                costs[key] += ms
                counts[key] += 1
    if not n:
        parser.error("No complete frames with step data in range")
    print("ms/frame   steps/frame   target (a step may include compute and graphics)")
    for key, cost in costs.most_common(16):
        print(f"{cost/n:8.3f}   {counts[key]/n:11.1f}   {key}")


if __name__ == "__main__":
    main()

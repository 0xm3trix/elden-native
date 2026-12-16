"""Group full DM_VK_GPUPROF_LIST captures by Vulkan target and shader."""
import argparse
import re
from collections import Counter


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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log")
    parser.add_argument("--first", type=int, default=0)
    parser.add_argument("--last", type=int, default=2**63)
    parser.add_argument("--shader", action="store_true", help="Group by the first listed shader pair in each step")
    parser.add_argument("--site", action="store_true", help="Group each target by the source line that ended the step")
    parser.add_argument("--split", action="store_true", help="Rank shader pairs from single-draw GPU profiles")
    args = parser.parse_args()
    if args.split:
        if args.site or args.shader:
            parser.error("--split uses a separate profile format and cannot be combined with --site or --shader")
        return report_split(parser, args)
    costs, counts = Counter(), Counter()
    n = 0
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for index, stamps, total, rows in frames(log):
            if not args.first <= index <= args.last or not rows:
                continue
            measured = sum(r[0] for r in rows)
            if abs(measured - total) > .01 + stamps * .00051:
                print(f"Skipping incomplete frame {index}")
                continue
            print(f"Frame {index}   {total:.2f} ms   {len(rows)} steps")
            n += 1
            for ms, draws, ops, desc, site in rows:
                target = re.search(r"; pass ([^;]+)", desc)
                key = target[1] if target else "transfers" if ops else "other"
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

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
            match = re.search(r"step #\d+ ([\d.]+) ms: .*?, (\d+) draws, (\d+) ops(.*)", line)
            if match:
                rows.append((float(match[1]), int(match[2]), int(match[3]), match[4]))
    if current:
        yield current


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log")
    parser.add_argument("--first", type=int, default=0)
    parser.add_argument("--last", type=int, default=2**63)
    parser.add_argument("--shader", action="store_true", help="Group by the first listed shader pair in each step")
    args = parser.parse_args()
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
            for ms, draws, ops, desc in rows:
                target = re.search(r"; pass ([^;]+)", desc)
                key = target[1] if target else "transfers" if ops else "other"
                shader = re.search(r" [vmc] ([a-f0-9]+/[a-f0-9]+)", desc)
                if args.shader and shader:
                    key += " " + shader[1]
                costs[key] += ms
                counts[key] += 1
    if not n:
        parser.error("No complete frames with step data in range")
    print("ms/frame   steps/frame   target (a step may include compute and graphics)")
    for key, cost in costs.most_common(16):
        print(f"{cost/n:8.3f}   {counts[key]/n:11.1f}   {key}")


if __name__ == "__main__":
    main()

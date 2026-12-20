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


def vertex_replays(lines):
    """Match sampled attribute 0 and draw shape across depth and equal-test passes."""
    frame = target = pending = None
    depth = Counter()
    for line in lines:
        if "rt log pass " in line:
            pending = target = None
            header = re.search(r"begin: frame (\d+) (\d+x\d+x\d+).*? depth serial (\d+) ", line)
            if header:
                if frame != header[1]:
                    depth.clear()
                frame = header[1]
                if header[3] != "0":
                    target = (frame, header[2], header[3])
            continue
        if not target or "rt log draw " not in line:
            continue
        attr = re.search(r"rt log draw (\d+) vertices: (attribute 0 .*?; [1-9]\d* vertices read: .*?; raw .+)", line)
        if attr and pending and attr[1] == pending[0]:
            _, shape, is_depth, count = pending
            key = (target, shape, attr[2].strip())
            if is_depth:
                depth[key] += 1
            elif depth[key]:
                depth[key] -= 1
                yield frame, shape[0], count
            pending = None
            continue
        pending = None
        draw = re.search(r"rt log draw (\d+): vertex (\w+) fragment (\w+) prim (\d+) count (\d+) "
                         r"instances (\d+) indirect 0; .*?depth test 1 write ([01]) op (\d+) ", line)
        if not draw:
            continue
        idx, vs, fs, prim, n, inst, write, op = draw.groups()
        pre = int(fs, 16) == 0 and write == "1"
        if pre or (int(fs, 16) and write == "0" and op == "2"):
            pending = (idx, (vs, prim, n, inst), pre, int(n) * int(inst))


def report_vertices(args):
    counts, work = Counter(), Counter()
    with open(args.log, encoding="utf-8", errors="replace") as log:
        for key1, key2, n in vertex_replays(log):
            counts[key1, key2] += 1
            work[key1, key2] += n
    print("Partial matches only. Index data, uniforms and remaining attributes may differ.")
    print("frame  vertex shader     pairs  count x instances")
    for key, n in work.most_common():
        print(f"{key[0]:>5}  {key[1]}  {counts[key]:5}  {n:17}")


IMAGE_ROW = re.compile(
    r"ER images (\d+) frame (\d+) #(\d+) pass (\d+) ([DC]) ([0-9a-f]+) "
    r"targets (\d+) (\d+) (\d+) masks ([0-9a-f]+) dw ([01])((?: [it]\d+)*)"
)


def image_dependencies(lines):
    """Latest observed producer per serial, restricted to one trace in one launch."""
    scope = None
    sources = {}
    expected = 0
    for line in lines:
        row = IMAGE_ROW.search(line)
        if not row:
            continue
        request, frame, index, rp, kind, shader, c0, c1, depth, mask, dw, refs = row.groups()
        index = int(index)
        if scope != (request, frame) or expected != index:
            sources.clear()
            scope = request, frame
        expected = index + 1
        # Within a draw, resolve reads before registering potential writes.
        refs = set(refs.split())
        for ref in sorted(refs):
            serial = ref[1:]
            if ref[0] == "t" and serial in sources:
                origin, key, prev = sources[serial]
                yield frame, serial, origin, key, prev, kind, shader, rp
        for ref in refs:
            if ref.startswith("i") and ref != "i0":
                sources[ref[1:]] = ("storage", shader, rp)
        for serial, enabled in ((c0, int(mask, 16) & 15), (c1, int(mask, 16) & 240), (depth, dw == "1")):
            if enabled and serial != "0":
                sources[serial] = ("attachment", shader, rp)


def report_images(parser, args):
    with open(args.log, encoding="utf-8", errors="replace") as log:
        pairs = Counter(image_dependencies(log))
    if not pairs:
        parser.error("No matching image bindings. Absence of a match does not establish independence.")
    print("Potential dependencies only. Check shader access, aliasing and subresources separately.")
    for (frame, serial, origin, key, prev, kind, shader, rp), count in pairs.items():
        print(f"frame {frame} image {serial} {origin} {key} at {prev} -> {kind} {shader} at {rp} x{count}")


PASS_SIZE = re.compile(r"; pass (\d+)x(\d+)x(\d+)(?: area:(\d+)x(\d+))?([^;]*);?")


def pass_area(desc):
    """Return the allocation label, full and active pixel counts across layers."""
    match = PASS_SIZE.search(desc)
    if not match:
        return None
    width, height, layers = map(int, match.groups()[:3])
    aw, ah = int(match[4] or width), int(match[5] or height)
    if not (0 < aw <= width and 0 < ah <= height and layers > 0):
        return None
    label = f"{width}x{height}x{layers}{match[6]}"
    return label, width * height * layers, aw * ah * layers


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
        applied_at = None
        log.seek(0)
        previous = -1
        for index, stamps, total, rows in frames(log):
            if index < previous:
                parser.error("Use one launch with increasing GPU frame numbers")
            previous = index
            while change and change[0] <= index:
                applied_at, setting = change
                change = next(schedule, None)
            if not args.first <= index <= args.last or not complete(stamps, total, rows):
                continue
            if applied_at is not None and index - applied_at < args.settle:
                continue
            if args.areas:
                selected = [row for row in rows if (area := pass_area(row[3])) and area[0] == args.target]
            else:
                selected = [row for row in rows if f"; pass {args.target};" in row[3] + ";"]
            if args.match_draws is not None:
                selected = [row for row in selected if row[1] == args.match_draws]
                if len(selected) != 1:
                    continue
            groups.setdefault(setting, []).append((sum(r[0] for r in selected), sum(r[1] for r in selected), len(selected)))
    if not any(row[2] for samples in groups.values() for row in samples):
        parser.error("No matching steps in complete frames. Use the exact target label from the default report.")
    scope = ("means include frames without the target" if args.match_draws is None else
             f"only frames with exactly one {args.match_draws}-draw match")
    print(f"{args.target} by {args.compare} ({scope})")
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
    parser.add_argument("--areas", action="store_true", help="Group full and bounded render areas together, including in --compare")
    parser.add_argument("--compare", metavar="SWITCH", help="Compare GPU time by a live switch in a single launch")
    parser.add_argument("--target", help="Exact pass label for --compare, e.g. '4096x4096x1 d:124'")
    parser.add_argument("--images", action="store_true", help="Find ordered image dependencies from DM_ER_TRACE_IMAGES")
    parser.add_argument("--vertices", action="store_true", help="Match depth prepass draws to equal-test draws in DM_VK_RT_LOG")
    parser.add_argument("--match-draws", type=int, help="Compare only frames with one target step of this draw count")
    parser.add_argument("--settle", type=int, default=0, help="Exclude this many frame numbers after each live change")
    args = parser.parse_args()
    if args.match_draws is not None or args.settle:
        if not args.compare or args.settle < 0 or (args.match_draws is not None and args.match_draws < 0):
            parser.error("--match-draws and --settle need --compare and nonnegative counts")
    if args.vertices:
        if any((args.images, args.bindings, args.compare, args.target, args.split, args.site, args.shader,
                args.work, args.areas, args.first != 0, args.last != 2**63)):
            parser.error("--vertices reads the entire trace and must be used alone")
        return report_vertices(args)
    if args.images:
        if any((args.bindings, args.compare, args.target, args.split, args.site, args.shader,
                args.work, args.areas, args.first != 0, args.last != 2**63)):
            parser.error("--images reads the entire trace and must be used alone")
        return report_images(parser, args)
    if args.areas and (args.bindings or args.split):
        parser.error("--areas needs full step data")
    if args.compare or args.target:
        if not args.compare or not args.target or args.bindings or args.split or args.shader or args.site or args.work:
            parser.error("Use --compare SWITCH and --target LABEL together, optionally with --first, --last and --areas")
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
    full, active = Counter(), Counter()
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
                area = pass_area(desc) if args.areas else None
                if area:
                    key = area[0]
                if args.work:
                    compute = re.search(r"\b\d+v \d+m [1-9]\d*c\b", desc)
                    if compute or draws:
                        kind = "mixed" if compute and draws else "compute" if compute else "draw"
                        key = kind + " " + (key if target else "no target")
                shader = re.search(r" [vmc] ([a-f0-9]+/[a-f0-9]+)", desc)
                if args.shader and shader:
                    key += " " + shader[1]
                if args.site:
                    key += " " + site
                if area:
                    full[key] += area[1]
                    active[key] += area[2]
                costs[key] += ms
                counts[key] += 1
    if not n:
        parser.error("No complete frames with step data in range")
    if args.areas:
        print("Area shows the share of allocated pixels inside render areas. Memory traffic is unmeasured.")
    heading = "   area" if args.areas else ""
    print(f"ms/frame   steps/frame{heading}   target (a step may include compute and graphics)")
    for key, cost in costs.most_common(16):
        coverage = (f" {active[key]/full[key]:6.1%}" if full[key] else "      -") if args.areas else ""
        print(f"{cost/n:8.3f}   {counts[key]/n:11.1f}{coverage}   {key}")


if __name__ == "__main__":
    main()

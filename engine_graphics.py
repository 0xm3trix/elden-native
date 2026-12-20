"""Read one Elden Ring Switch 2 1.0.1 graphics snapshot from DM_CTL peek lines."""
import argparse
from pathlib import Path
import re
import struct

# Gconfig lookup order at main+168d320..168fce4. Source offset, row size
# and destination offset from the initialization copies at 2c8f718..2c8f908.
FIELDS = (
    ("TextureFilter", 0, 8, 0),
    ("AA", 0x28, 2, 8),
    ("SSAO", 0x32, 7, 0xa),
    ("DOF", 0x58, 12, 0x14),
    ("MotionBlur", 0x94, 20, 0x20),
    ("Shadow", 0xf8, 28, 0x34),
    ("Lighting", 0x184, 12, 0x50),
    ("Effect", 0x1c0, 40, 0x5c),
    ("Decal", 0x288, 1, 0x84),
    ("Reflection", 0x290, 28, 0x88),
    ("Water", 0x31c, 1, 0xa4),
    ("Shader", 0x321, 3, 0xa5),
    ("VolumetricEffect", 0x330, 36, 0xa8),
    ("Raytracing", 0x3e4, 28, 0xcc),
)
LINE = re.compile(r"DM_CTL: peek (0x[0-9a-f]+): .*?\(([0-9a-f]{8}(?: [0-9a-f]{8}){3})\)\s*$")


def decode(lines):
    chunks = []
    for line in lines:
        if "DM_CTL: peek" not in line:
            continue
        match = LINE.search(line)
        if not match:
            raise ValueError("Unreadable or malformed peek")
        chunks.append((int(match[1], 16), struct.pack("<4I", *(int(w, 16) for w in match[2].split()))))
    if len(chunks) not in (76, 91):
        raise ValueError("Expected one header, table and optional applied settings snapshot")

    def block(first, count, address):
        parts = chunks[first:first+count]
        if not address or any(a != address + i*16 for i, (a, _) in enumerate(parts)):
            raise ValueError("Discontinuous snapshot or wrong table pointer")
        return b"".join(data for _, data in parts)

    header = block(0, 5, chunks[0][0])
    indices = struct.unpack_from("<14I", header)
    if max(indices) > 4:
        raise ValueError("Index outside the five-row table")
    source, dest = struct.unpack_from("<QQ", header, 64)
    table = block(5, 71, source)
    applied = block(76, 15, dest)[:0xe8] if len(chunks) == 91 else None
    return indices, table, applied


def report(indices, table, applied):
    for index, (name, offset, size, out) in zip(indices, FIELDS):
        rows = [table[offset+i*size:offset+(i+1)*size] for i in range(5)]
        status = "unverified"
        if applied is not None:
            matches = [str(i) for i, row in enumerate(rows) if row == applied[out:out+size]]
            status = ",".join(matches) or "no exact match"
        yield f"{name:18} index={index} applied matches={status}"
        if name == "Shadow":
            for i, row in enumerate(rows):
                yield f"  row {i} raw words {struct.unpack('<7i', row)}"


def verify_trial(before, after, field):
    """Require exactly one targeted transition from row 3 to row 2."""
    indices, table, original = before
    current, rows, applied = after
    if original is None or applied is None:
        raise ValueError("Both snapshots need applied settings")
    if indices != current or rows != table:
        raise ValueError("Selectors or source table changed")
    for name, offset, size, out in FIELDS:
        if name != field:
            continue
        old = table[offset+3*size:offset+4*size]
        new = table[offset+2*size:offset+3*size]
        if old == new or original[out:out+size] != old:
            raise ValueError("Baseline must match a distinct row 3")
        if applied != original[:out] + new + original[out+size:]:
            raise ValueError("Expected only the selected field to change to row 2")
        return
    raise ValueError("Unknown field")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--verify", nargs=2, metavar=("BASELINE", "FIELD"),
                        help="verify a single row 3 to 2 trial against BASELINE")
    args = parser.parse_args()
    try:
        data = decode(args.snapshot.read_text().splitlines())
        if args.verify:
            baseline, field = args.verify
            verify_trial(decode(Path(baseline).read_text().splitlines()), data, field)
            print(f"Verified {field} row 3 to row 2")
        print(*report(*data), sep="\n")
    except (ValueError, OSError) as error:
        parser.error(str(error))

#!/usr/bin/env python3
"""Compile a GLSL Vulkan shader with glslc into a C static uint32_t SPIR-V header."""
import argparse
from pathlib import Path
import subprocess


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--glslc", required=True)
    ap.add_argument("--in", dest="src", required=True)
    ap.add_argument("--out", dest="dst", required=True)
    ap.add_argument("--symbol", required=True)
    args = ap.parse_args()

    res = subprocess.run(
        [args.glslc, "-O", "--target-env=vulkan1.1", "-mfmt=num", args.src, "-o", "-"],
        check=True,
        capture_output=True,
        text=True,
    )
    body = res.stdout.strip()
    header = (
        f"// Generated from {Path(args.src).name} by glslc (-O --target-env=vulkan1.1)\n"
        f"#pragma once\n"
        f"#include <stdint.h>\n"
        f"static const uint32_t {args.symbol}[] = {{\n"
        f"{body}\n"
        f"}};\n"
    )
    out = Path(args.dst)
    out.parent.mkdir(parents=True, exist_ok=True)
    if not out.is_file() or out.read_text(encoding="ascii") != header:
        out.write_text(header, encoding="ascii")


if __name__ == "__main__":
    main()

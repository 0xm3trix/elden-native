"""Summarize observed texture offsets from a Banana Native DM_ER_TRACE log.

The highest observed end offset is not a live memory count. Requests can
interleave, and a size query is not always followed by initialization.
"""
from pathlib import Path
import re, sys
source = Path(sys.argv[1]) if len(sys.argv) > 1 else max(
    (Path(__file__).parent/'draft/phone').glob('0400F5802371E000-*.log'))
pools = {}
last = None
for line in source.read_text(encoding='utf-8', errors='replace').splitlines():
    if 'CRASH sig=' in line or 'FATAL ' in line:
        print(line)
        if last:
            print('Last size query:', last)
        break
    if '[er]' not in line:
        continue
    match = re.search(r'\[er\] pool (0x[0-9a-f]+) size ([0-9a-f]+)', line)
    if match:
        pools[match[1]] = [int(match[2],16),0,0]
    match = re.search(r'\[er\] size (\S+ fmt \w+) flags \w+ = (\d+)', line)
    if match:
        last = (match[1],int(match[2]))
    match = re.search(r'\[er\] init (\S+ fmt \w+) pool (0x[0-9a-f]+) off ([0-9a-f]+)', line)
    if match and match[2] in pools:
        pool = pools[match[2]]
        end = int(match[3],16)
        if last and match[1] == last[0]:
            end += last[1]
        pool[1] = max(pool[1],end)
        pool[2] += 1
        last = None
print(source.name)
for name,(size,high,count) in pools.items():
    if count:
        print(f'{name}  highest estimated end {high/2**20:.2f} of {size/2**20:.2f} MiB, {count} texture initializations')
if not pools:
    print('No pool trace recorded.')

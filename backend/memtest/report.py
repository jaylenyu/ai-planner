#!/usr/bin/env python3
"""Print the snapshot table of a run:  report.py out/<name>/snaps.jsonl  (sizes in MB)"""
import json
import sys

rows = [json.loads(line) for line in open(sys.argv[1])]
hdr = ['label', 'rss', 'hwm', 'cg_cur', 'cg_anon', 'cg_file', 'threads', 'cpu_s', 'heap_used', 'heap_comm',
       'meta_comm', 'nmt_total']
print(' | '.join(hdr))
for r in rows:
    print(' | '.join(str(r.get(h, '')) for h in hdr))
print()
for r in rows:
    print(r['label'], {k: v for k, v in r.get('nmt', {}).items() if v >= 3})

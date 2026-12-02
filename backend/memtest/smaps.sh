#!/usr/bin/env bash
# RSS by mapping for the running harness container (mt-app): total / private-dirty (anon-like) per mapping.
docker exec "${1:-mt-app}" cat /proc/1/smaps | python3 -c "
import re,sys,collections
cur=None;agg=collections.Counter();pd=collections.Counter()
for l in sys.stdin:
    m=re.match(r'^([0-9a-f]+)-([0-9a-f]+) (\S+) \S+ \S+ \S+\s*(.*)\$',l)
    if m:
        cur=(m.group(4) or '[anon]'); continue
    if l.startswith('Rss:'): agg[cur]+=int(l.split()[1])
    if l.startswith('Private_Dirty:'): pd[cur]+=int(l.split()[1])
print('RSS_MB  dirty_MB  mapping')
for k,v in agg.most_common(8): print('%6.1f %8.1f  %s'%(v/1024,pd[k]/1024,k))
print('%6.1f total'%(sum(agg.values())/1024))
"

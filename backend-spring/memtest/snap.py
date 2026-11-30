#!/usr/bin/env python3
"""Memory snapshot helpers for the harness (stdlib only).

  snap.py wait  <port> [timeout]            wait for GET /health == 200, print seconds
  snap.py snap  <container> <label> [--deep] [--tsv FILE]
        quick: process RSS/HWM, threads, cgroup memory (current/peak/anon/file), CPU seconds, docker stats
        deep : + jcmd GC.heap_info and VM.native_memory summary (needs a JDK image; jcmd starts a short-lived JVM
               inside the container, so the cgroup peak after a deep snapshot is not trustworthy - VmHWM is)
  snap.py hist  <container> [N]             class histogram (forces a full GC) - top N rows by bytes
  snap.py oom   <container>                 OOMKilled / exit code / cgroup oom events
All sizes are MB (1 MB = 1048576 B).
"""
import json
import re
import subprocess
import sys
import time
import urllib.request

MB = 1048576.0


def sh(*a, check=False, timeout=120):
    r = subprocess.run(list(a), capture_output=True, text=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(r.stderr)
    return r.stdout


def dexec(c, script):
    return sh('docker', 'exec', c, 'sh', '-c', script)


def wait(port, timeout=180):
    t0 = time.time()
    while time.time() - t0 < timeout:
        try:
            if urllib.request.urlopen(f'http://127.0.0.1:{port}/health', timeout=2).status == 200:
                return time.time() - t0
        except Exception:
            time.sleep(0.2)
    return None


def quick(c):
    out = dexec(c, 'grep -E "^(VmRSS|VmHWM|Threads):" /proc/1/status; echo ---; cat /proc/1/stat; echo ---;'
                   'cat /sys/fs/cgroup/memory.current; cat /sys/fs/cgroup/memory.peak 2>/dev/null || echo 0;'
                   'grep -E "^(anon|file|shmem|kernel|slab) " /sys/fs/cgroup/memory.stat')
    p1, rest = out.split('---\n', 1)
    stat, rest = rest.split('---\n', 1)
    d = {}
    for line in p1.splitlines():
        k, v = line.split(':')
        d[k] = int(v.split()[0])
    fields = stat.rsplit(')', 1)[1].split()
    ticks = int(fields[11]) + int(fields[12])
    lines = rest.splitlines()
    ms = {l.split()[0]: int(l.split()[1]) for l in lines[2:]}
    st = sh('docker', 'stats', '--no-stream', '--format', '{{.MemUsage}}|{{.CPUPerc}}', c).strip()
    return {
        'rss': round(d['VmRSS'] / 1024, 1), 'hwm': round(d['VmHWM'] / 1024, 1), 'threads': d['Threads'],
        'cg_cur': round(int(lines[0]) / MB, 1), 'cg_peak': round(int(lines[1]) / MB, 1),
        'cg_anon': round(ms.get('anon', 0) / MB, 1), 'cg_file': round(ms.get('file', 0) / MB, 1),
        'cg_kernel': round(ms.get('kernel', 0) / MB, 1),
        'cpu_s': round(ticks / 100.0, 1), 'docker_mem': st.split('|')[0], 'docker_cpu': st.split('|')[1],
    }


JCMD = 'jcmd -J-Xmx16m -J-XX:+UseSerialGC -J-XX:TieredStopAtLevel=1 -J-Xshare:auto 1 '


def deep(c):
    heap = dexec(c, JCMD + 'GC.heap_info')
    nmt = dexec(c, JCMD + 'VM.native_memory summary scale=KB')
    d = {}
    m = re.search(r'(?:def new generation|Eden|total)\s', heap)
    # SerialGC: "Heap\n def new generation total X K, used Y K ... tenured generation total X K, used Y K"
    used = comm = 0
    for tm in re.finditer(r'(?:def new generation|tenured generation|garbage-first heap|PSYoungGen|ParOldGen)\s+total (\d+)K, used (\d+)K', heap):
        comm += int(tm.group(1))
        used += int(tm.group(2))
    d['heap_used'] = round(used / 1024, 1)
    d['heap_comm'] = round(comm / 1024, 1)
    mm = re.search(r'Metaspace\s+used (\d+)K, committed (\d+)K', heap)
    if mm:
        d['meta_used'] = round(int(mm.group(1)) / 1024, 1)
        d['meta_comm'] = round(int(mm.group(2)) / 1024, 1)
    m = re.search(r'Total: reserved=\d+KB, committed=(\d+)KB', nmt)
    d['nmt_total'] = round(int(m.group(1)) / 1024, 1) if m else None
    cats = {}
    for cm in re.finditer(r'^-\s+(.+?) \(reserved=\d+KB, committed=(\d+)KB', nmt, re.M):
        cats[cm.group(1).strip()] = round(int(cm.group(2)) / 1024, 1)
    d['nmt'] = cats
    return d


def main():
    cmd = sys.argv[1]
    if cmd == 'wait':
        t = wait(int(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 180)
        print('NaN' if t is None else f'{t:.2f}')
    elif cmd == 'snap':
        c, label = sys.argv[2], sys.argv[3]
        row = {'label': label}
        row.update(quick(c))
        if '--deep' in sys.argv:
            row.update(deep(c))
        print(json.dumps(row, ensure_ascii=False))
        if '--tsv' in sys.argv:
            with open(sys.argv[sys.argv.index('--tsv') + 1], 'a') as f:
                f.write(json.dumps(row, ensure_ascii=False) + '\n')
    elif cmd == 'hist':
        c = sys.argv[2]
        n = int(sys.argv[3]) if len(sys.argv) > 3 else 25
        out = dexec(c, JCMD + 'GC.class_histogram')
        print('\n'.join(out.splitlines()[:n + 3]))
    elif cmd == 'oom':
        c = sys.argv[2]
        print(sh('docker', 'inspect', '-f', '{{.State.Status}} OOMKilled={{.State.OOMKilled}} exit={{.State.ExitCode}} restarts={{.RestartCount}}', c).strip())
    else:
        sys.exit(__doc__)


if __name__ == '__main__':
    main()

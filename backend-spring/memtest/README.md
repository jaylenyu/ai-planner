# Spring backend memory harness

Measures the Spring image (`backend-spring/Dockerfile`) inside a memory-limited container next to a throw-away
Postgres, under a synthetic load, and records RSS / cgroup memory / JVM heap / Native Memory Tracking per phase.
Everything is local: all external-integration env vars are empty, AWS IMDS is disabled, no `.env` is read, nothing is
pushed or contacted. Requirements: Docker, Python 3.9+ (stdlib only), bash 3.2+ (macOS ok).

```
cd backend-spring/memtest
./memtest.sh build          # app image (aip-spring:base, the real Dockerfile) + JDK "measure" image (adds jcmd)
./memtest.sh infra-up       # postgres on a private network, Flyway schema, contract-diff seed + big seed
                            #   (8k+ plans / 48k+ items / 300+ users; HEAVY_PLANS=5000 OTHER_PLANS=3000 ...)
LIMIT=320m ./memtest.sh run base-320            # full scenario, deep snapshots -> out/base-320/
LIMIT=288m ./memtest.sh stability my-288        # worst-path loop, no jcmd (peak numbers trustworthy), one RESULT line
./stab-matrix.sh F128:256m F144:288m            # heap variant x limit matrix  -> out/stability.txt
./boot-matrix.sh b03 e05                        # boot-only A/B of flag sets    -> out/boot.txt
python3 report.py out/base-320/snaps.jsonl      # table of one run
./memtest.sh up; ./probe.sh; ./smaps.sh; ./memtest.sh down   # poke a running container (timings, RSS per mapping)
./memtest.sh infra-down
```

Env knobs: `LIMIT` (docker `--memory`, swap disabled with `--memory-swap`), `CPUS` (default 2, like a t3.micro),
`JAVA_OPTS` (replaces the image default; the harness appends NMT + GC logging), `EXTRA_ENV="-e K=v ..."`,
`IMAGE` (default `aip-spring:measure`; use `aip-spring:base` for the real JRE image - no jcmd, so use `stability`),
`DUR_NORMAL`, `DUR_HEAVY`, `CONC`, `HEAVY_CONC`, `PORT`.

## What the scenario does

| step | what | why |
|---|---|---|
| `01` / `02` | just started / idle 30 s | floor |
| `03` / `04` | mixed API load, 30 then 50 concurrent connections (plan get/list/memo, me, notifications, login with bcrypt, light admin pages) | normal traffic |
| `05` | "heavy": `GET /api/plan/list` of a 1000-plan user + admin aggregates/lists over 9k plans | big responses |
| `05b` | `GET /api/plan/list` of a 5000-plan user (15 MB JSON) c=1 | worst single response |
| `06` | admin ops endpoints (CloudWatch / Cost Explorer / GA4 / Sentry fall-backs) | unconfigured SDK paths |
| `07` / `08` | idle after load / after a forced full GC (class histogram) | what stays resident |

`snaps.jsonl` fields (MB): `rss`/`hwm` = process VmRSS / VmHWM (hwm is the peak), `cg_cur`/`cg_peak`/`cg_anon`/`cg_file`
= cgroup v2 `memory.current` / `memory.peak` / anon / file, `threads`, `cpu_s` = total CPU seconds of the JVM,
`heap_used`/`heap_comm`, `meta_*`, and `nmt` = committed MB per Native Memory Tracking category.

Notes on reading the numbers:

* `rss` includes the file-backed pages of the AppCDS archive and libjvm (clean, reclaimable); `cg_anon` is what the
  kernel OOM killer can not reclaim. A container is OOM-killed when anon + non-reclaimable file exceeds the limit.
* `jcmd` starts a short-lived JVM inside the container: `cg_peak` after the first `--deep` snapshot is polluted.
  `hwm` and the `stability` scenario (no jcmd) are not.
* NMT (`-XX:NativeMemoryTracking=summary`) adds about 5-6 MB; it is on for every harness run, off in production.
* The measure image uses the JDK base so `jcmd` exists; the AppCDS archive is trained the same way as in the real
  Dockerfile. `RegionProbe.java` measures what `RegionService` retains (`memtest.sh` documents how it is compiled).
* Local runs are aarch64 (Apple silicon / Docker Desktop VM); a t3.micro is x86_64. JIT code size and some native
  structures differ by a few percent - re-run `stability` on the real instance before locking the limit.

# backend-spring 메모리 실측과 튜닝 (t3.micro 공존용)

재실행: `memtest/README.md`. 원본 수치: `memtest/results/` (`final-320/snaps.jsonl`, `boot.txt`, `stability.txt`).
측정 환경: 로컬 Docker(aarch64), postgres 16 + Spring 이미지, `--memory=<한도> --memory-swap=<한도>`(스왑 없음), `--cpus=2`,
외부 연동 환경변수 전부 비움(AWS IMDS 비활성). 시드: 플랜 9,005 / 아이템 54,009 / 사용자 314.
**t3.micro(x86_64) 실측이 아님** - 배포 전 실제 인스턴스에서 `memtest.sh stability` 재실행 필요(JIT/네이티브 구조가 수 %p 다를 수 있음).

## 권고

JAVA_OPTS (Dockerfile 기본값, 환경변수로 덮어쓰기 가능):

```
-XX:SharedArchiveFile=/app/app.jsa -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0
-XX:+UseSerialGC -XX:MaxRAMPercentage=45 -Xms32m -Xmn24m -Xss512k
-XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -XX:MaxDirectMemorySize=32m -XX:TieredStopAtLevel=1
-XX:+ExitOnOutOfMemoryError
```

compose:

```yaml
mem_limit: 320m          # 288m 도 통과했으나 여유 32MB 확보용. 256m 은 최악 경로에서 OOMKilled
mem_reservation: 256m
cpus: 1.0                # 미실측(하네스는 2 CPU). 기동 CPU 는 TieredStopAtLevel=1 로 -35%. 1.0 에서 기동시간은 서버에서 확인
healthcheck:
  start_period: 30s      # 로컬 기동 2.5~3.3s. t3.micro 크레딧/공존 시 3~5배 가정해도 15s 이내
```

한도 320m 이면 힙 약 144MB(`MaxRAMPercentage=45`), 288m 이면 약 130MB. 한도를 바꾸면 힙이 비례해 따라간다.

## 시점별 (최종 구성, 한도 320m, NMT 켜짐 +5MB, MB)

| 시점 | VmRSS | cgroup(=docker stats) | cgroup anon | 힙 사용 | 스레드 |
|---|---|---|---|---|---|
| 기동 직후 (2.7s) | 326 | 240 | 235 | 69 | 36 |
| idle 30s | 324 | 237 | 233 | 69 | 35 |
| 일반 부하 c=30, 2분 (51.5k req, 5xx 0) | 344 | 258 | 253 | 68 | 57 |
| 일반 부하 c=50, 1분 | 347 | 261 | 256 | 89 | 77 |
| 큰 응답: 1000플랜 list + admin 집계 (3MB 응답 x 4.5k) | 357 | 270 | 265 | 109 | 77 |
| 5000플랜 list 15MB 응답 | 358 | 271 | 266 | 93 | 76 |
| admin AWS/GA4/Sentry 미설정 폴백 | 358 | 271 | 266 | 100 | 77 |
| 부하 후 idle / 강제 GC 후 | 358 | 271 | 266 | 65 | 76 |

* **목표 280MB 판정**: docker stats/cgroup 기준 최대 271MB로 달성. 단 `VmRSS` 는 358MB 로 목표 초과. VmRSS 에는 AppCDS 아카이브(119MB, mmap 된 파일 페이지, 회수 가능)가
  포함된다. OOM 판단 기준은 cgroup(anon + 회수 불가 파일 페이지)이며 anon 최대 266MB. "RSS" 를 VmRSS 로 정의하면 280MB 이하는 달성 못 한다.
* NestJS(128MB 한도에서 99MB) 대비 약 2.7배. JVM 고정 비용(힙 144 + 코드캐시/메타스페이스/스레드 약 50 + CDS 매핑)이라 더 줄이려면 힙(아래 표)밖에 없다.
* regions.json(9.4MB, 2.1만 레코드) 보유 힙: 스트리밍 + 문자열 합치기로 통째 매핑 대비 약 절반(alias 16.5만 개 중 고유 약 2.1만). 동작 동일(`RegionServiceTest` + `RegionServiceLoadTest`).

## 한도별 안정성 (`memtest/results/stability.txt`, 최악 경로 반복: 일반 c=30 + 큰 응답 + 15MB list x2, cgroup 피크는 jcmd 미사용 값)

| 힙(-Xmx/-Xmn) | 한도 | 결과 | cgroup 피크 |
|---|---|---|---|
| 128m/24m | 320m | 통과, 요청 70k 오류 0 | 258MB |
| 144m/32m | 320m | 통과, 66k 오류 0 | 282MB |
| 128m/24m | 288m | 통과, 65k 오류 0 | 259MB |
| 144m/32m | 288m | 통과, 70k 오류 0 | 283MB |
| 128m/24m | 272m | 통과, 71k 오류 0 | 258MB |
| 128m/24m | 256m | **OOMKilled** (heavy 단계) | - |
| 128m/24m | 240m | **OOMKilled** (normal 단계) | - |
| 112m/20m | 256m | 통과, 65k 오류 0 | 240MB |
| 112m/20m | 240m | 힙 OOM(ExitOnOutOfMemoryError, 2x heavy) | - |

가장 작은 안정 한도: 힙 128MB 로 272MB, 힙 112MB 로 256MB(큰 응답 여유는 적음). 권고는 **320m + 힙 144MB**(MaxRAMPercentage=45):
피크 cgroup 282MB 로 한도 대비 38MB 여유, 큰 응답에서 힙 OOM 가능성을 줄인다. 공존 컨테이너 때문에 더 아껴야 하면 288m(힙 130MB)까지 내릴 수 있다.

## 튜닝별 절감량 (기동 직후 VmRSS, `memtest/results/boot.txt`, 한도 900m 에서 A/B, MB)

| 단계 | VmRSS | 변화 | 비고 |
|---|---|---|---|
| 기존 기본값 (`MaxRAMPercentage=70`, 한도 없음 기준) | 401.7 | - | 부하 후 피크 VmRSS 546 (900m, -Xmx224m 실행) |
| `-Xms32m` | 399.9 | -2 | |
| `TieredStopAtLevel=1` | 369.5 | -32 | 코드캐시 -8~15MB, 기동 CPU -35%. 처리량은 C2 대비 낮을 수 있음(부하 428 rps, p95 122ms 로 충분) |
| 코드캐시 32m + 메타스페이스 상한 | 367.7 | -2 | 상한만으로는 거의 안 줄고 폭주 방지용 |
| `-Xmx128m -Xmn24m` (힙 160 -> 128) | 337 | -32 | 힙 상한이 가장 직접적 |
| **AppCDS(동적 아카이브) + 레이아웃 풀기** | 313.7 | -23 | 메타스페이스 94 -> 13MB, 기동 5.2 -> 2.7s. 클래스 메타데이터가 파일 매핑으로 이동 |
| `-Xmx112m -Xmn20m -UsePerfData MaxDirectMemory=16m` | 297 | -16 | 힙 112MB 는 큰 응답 여유가 적어 권고 아님 |
| `ArchiveRelocationMode=0` | cgroup anon 약 -50 | | 재배치 없이 매핑해 anon 사본 방지 |
| `spring.main.lazy-initialization=true` | 381 vs 399.9 | -18 | **미채택**: `@Scheduled`/seed/Runner 동작 검증 전. lazy 빈은 처음 주입될 때까지 스케줄 등록이 안 될 수 있어 위험 |
| `DB_POOL_SIZE=3` + Tomcat threads 20 | 399.3 vs 399.9 | -1 | 효과 미미, 기본 풀 5 유지 |
| `UsePerfData` 끔, `StringDeduplication` | -1 ~ -3 | | 미채택 |

미수행/미채택: AWS/GA4 클라이언트 지연 생성(admin 폴백 단계에서 NMT/힙 증가 없음 - 06 단계 = 05 단계 +0.3MB 라 실익 없음),
jlink(사용 모듈 목록 유지 비용 대비 CDS 로 이미 클래스 메타 절감), url-connection-client 교체(클래스패스 변경 위험, 폴백 경로 메모리 영향 미관측).

## 코드/설정 변경 (동작 불변)

* `Dockerfile`: regions.json 을 `classpath:regions/regions.json`(RegionConfig 가 읽는 경로)로 복사하도록 수정(기존 `resources/regions.json` 은 로더와 경로 불일치),
  풀어낸 JAR 레이아웃 + AppCDS 학습 단계, 위 JAVA_OPTS, `start-period=30s`.
* `RegionService`: 스트리밍 파싱 + 문자열 합치기. `RegionServiceLoadTest` 3건 추가, 기존 RegionServiceTest 전부 통과.

## 알려진 한계

* 로컬 aarch64 측정. t3.micro 에서 `LIMIT=320m ./memtest.sh stability x86-320` 로 재확인할 것.
* CPU 크레딧 소진/스왑 없음 환경에서 GC 스래싱 여부는 한도 근접(272m 이하) 시 `fullgc` 횟수(`stability.txt`, 반복당 약 900회)로 판단.
* 한도가 낮을수록 풀 GC 빈도가 올라간다(144m 힙 654회 vs 128m 힙 880~937회 / 동일 부하).

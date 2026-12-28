# 1GB 서버 메모리 측정 (013, 기록용)

`specs/013-one-gb-server` plan 결정 5. "1GB 서버에서 OOM 없이 돈다"를 로컬에서 확인한 기록이다. 메모리를 보려는 측정이고 속도 측정은 아니다. 머지: 백엔드 PR #37(`9f25801`, head `517dc8f`).

## 환경

맥(Docker Desktop VM 10코어·16GB)에서 운영 `deploy/compose.yaml`을 띄웠다. 프로젝트 이름은 `camgong-onegb`이고 볼륨도 따로 썼다. `DOMAIN=localhost`라 Caddy 내부 인증서를 쓴다.
- k6는 맥에서 `https://localhost`(Caddy 경유)로 보냈다. 기존 시나리오 7개를 차례로 돌렸다.
  - browse: 공구 1만·학교 20, 20VU
  - mixed: 60초
  - last-seat
  - s2
  - check-sheet: 60초
  - list-during-close: 공구 2,000건이 60초 안에 마감
  - notifications: 참여 1,000명 공구 취소 → 알림 1,000건, 60초
- `docker stats`, 컨테이너별 cgroup(`memory.peak`·`memory.swap.peak`·`memory.events`), VM 스왑을 2~5초마다 기록했다.
- 이미지는 맥의 arm64다. 서버는 amd64다.
- web은 정적 파일 없는 `caddy:2`로 바꿔 돌렸다. Caddyfile과 `/api` 프록시는 같다. 처리방침 자리표시 4개가 남아 있어서 `build:release`가 일부러 멈추기 때문이다. 운영 web은 dist를 서빙하므로 페이지 캐시가 더 붙는다.

## 설정 (머지된 값)

| 서비스 | `mem_limit` | 설정 |
|--------|-------------|------|
| mysql | 288m | `deploy/mysql/camgong.cnf`: `performance_schema=OFF`, `mysqlx=OFF`, 버퍼 풀 128M(기본값과 같음), 로그 버퍼 8M, `max_connections=40`, tmp/heap 테이블 16M, `temptable_max_ram=64M`(8.4 기본 1GiB), table open/definition 캐시 400 |
| backend | 460m | `-Xms224m -Xmx224m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError`, `MALLOC_ARENA_MAX=2`. Tomcat·Hikari는 기본값 |
| web | 128m | `GOMEMLIMIT=64MiB` |

한도 합은 876m다. 서버에는 스왑 2GB를 붙인다(plan 결정 3). 컨테이너는 따로 정하지 않았으므로 각자 `mem_limit`만큼 스왑을 쓸 수 있다.

## 결과

| 항목 | 기준선(한도 없음) | 한도(final3) | 한도(final2) |
|------|------------------|--------------|--------------|
| mysql docker stats 최대 / memory.peak | 529.9MiB / — | 219.5 / 283.5MiB | 224.5 / 258.7MiB |
| backend docker stats 최대 / memory.peak | 803.9MiB / — | 411.5 / **460.0MiB(한도)** | 398.7 / 460.0MiB |
| web docker stats 최대 / memory.peak | 95.5MiB / — | 87.6 / 109.0MiB | 78.0 / 112.1MiB |
| 컨테이너 스왑 최대 | 0 | backend 0.2MiB, 나머지 0 | backend 4.0MiB |
| VM 스왑 최대 → 끝 | 0 | 0.1 → 0.0MiB | 2.2 → 1.3MiB |
| OOMKilled·재시작·`OutOfMemoryError` | 0 | 0 | 0 |
| 5xx / 의도하지 않은 4xx / check 실패 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |

- docker stats는 inactive_file을 빼고 센다. `memory.peak`는 페이지 캐시까지 센다.
- 4xx는 의도한 409(NOT_JOINABLE·INSUFFICIENT)만 나왔다. last-seat에서 99건이고, s2에서 기준선 47건, final3 47건, final2 46건이다.
- backend는 페이지 캐시까지 합쳐 한도에 닿는다. 그때 캐시를 비우며 돌았다: `memory.events max=66`(final2 81), `oom_kill 0`. 측정이 끝난 시점에 익명 메모리는 416MB(final2 402MB), 파일 캐시는 33MB였다.
- final2는 맥 load average가 약 6일 때 돌아 처리량이 떨어졌다(mixed 요청 34k). 그래서 새 스택으로 final3를 다시 돌렸다. 메모리 수치는 두 번이 비슷하다.

p95(ms). 기록만 한다(목표 수치를 정한 적이 없다).

| 시나리오 | 기준선 | final3 | final2 |
|----------|--------|--------|--------|
| browse | 21.6 | 11.5 | 13.7 |
| mixed | 24.6 | 16.6 | 59.7 |
| last-seat | 55.8 | 207.5 | 57.3 |
| s2 | 25.6 | 17.0 | 216.5 |
| check-sheet | 3.5 | 2.6 | 9.0 |
| list-during-close | 3.6 | 2.7 | 7.5 |
| notifications | 2.4 | 1.8 | 4.6 |

- final3 요청 수: mixed 130,168, check-sheet 197,936, notifications 291,504.
- last-seat·s2는 100명·50명이 동시에 한 번씩 보내는 시나리오다. 그래서 한 번 튀면 p95가 흔들린다. 튄 원인은 확인 못 했다. 두 번 다 스왑이 0 가까울 때 났다. SerialGC 멈춤일 수도 있지만 GC 로그는 보지 않았다.

**판정**: plan 결정 5의 통과 조건을 로컬에서 충족했다(OOMKilled 0, `OutOfMemoryError` 0, 의도한 409 말고는 오류 0, 스왑이 계속 늘지 않음).

## 한도를 정한 과정

- 첫 시도(mysql 320m, backend 420m, 아레나 기본값)는 통과하지 못했다. backend가 420MiB 한도에 붙은 채 스왑을 118MiB 썼다(mixed 동안 늘다가 그 뒤 평평). 처리량도 mixed 81k → 31k 요청으로 떨어졌다.
- NMT로 본 JVM 커밋은 약 428MiB였다: 힙 224, 메타스페이스 97, 심볼 39, 코드 35, 클래스 18, 공유 클래스 12.
- 힙은 줄이지 않았다(plan 결정 6). 대신 `MALLOC_ARENA_MAX=2`를 넣고 한도를 실측에 맞췄다.
- 검수에서 web을 96m → 128m로 올렸다. 96m는 한도 없을 때의 최대(95.5)와 같아서 한도까지 찼고 스왑을 9.2MiB 썼기 때문이다. `temptable_max_ram`도 같이 넣었다.
- 맥 CPU는 서버보다 빠르다. `cpus: 1`로 돌린 진단에서 browse p95는 197ms였다(CPU 탓).

## 한계와 남은 확인

- 실행마다 새 JVM으로 같은 시나리오를 돌렸는데, backend 익명 메모리가 384 → 402 → 416MB로 늘었다. 힙은 고정이고 메타스페이스(128m)와 코드 캐시(48m)에는 상한이 있다. 그래서 끝없이 늘지는 않는다고 보지만, 몇 시간짜리 측정은 하지 않았다.
- mysql `memory.peak`는 한도의 98%다. 파일 캐시를 포함한 값이고 스왑은 0이다. 버퍼 풀이 128M로 고정이라 데이터가 늘면 메모리보다 디스크 읽기가 먼저 는다.
- 남은 몫이 OS·dockerd에 필요한 메모리보다 작을 수 있다. 1GB 서버에서 쓸 수 있는 메모리는 약 960MiB(백엔드 추정, 서버의 `free`로 확인 못 함)이고, 여기서 한도 합 876m를 뺀 만큼이 남는다. 순간 초과는 스왑 2GB가 받는다는 전제다.
- 서버에서 할 확인은 `docs/deploy-checklist.md` 7.1에 있다(배포 직후, 며칠 뒤, 백업 중). 서버에서 스왑이 계속 늘면 2GB(월 $10) 전환을 사용자에게 묻는다(plan 결정 6).
- 실제 서버(1 vCPU)에서의 k6 재측정(plan 결정 5)은 아직 하지 않았다. 시드를 운영 DB에 넣을 수 없다. 방법은 서버가 준비되면 정한다.

## 2026-12-23 재측정 (015~017 뒤)

main `3721005`(015 운영자, 016 약관, 017 남용 막기, #53·#54 머지 뒤)에서 같은 측정을 다시 했다. `mem_limit`·JVM 옵션·`camgong.cnf`는 013 그대로다. 야간 작업(`docs/overnight/REPORT-2026-12-23.md`)에서 했다.

**환경과 013과 다른 점**
- 맥 OrbStack VM(10코어, 15.7GiB)에서 운영 `deploy/compose.yaml`을 띄웠다. 프로젝트 이름 `camgong-onegb2`, 볼륨 따로, `DOMAIN=localhost`. k6(v2.3.0)는 맥에서 `https://localhost`(Caddy 경유)로 보냈다.
- web은 실제 web 이미지다(`build:release` 통과, dist 서빙). 013은 정적 파일 없는 `caddy:2`였다. 시나리오는 정적 파일을 받지 않는다.
- 이미지는 맥의 arm64로 새로 빌드했다. 배포용 amd64 이미지(`camgong/*:latest`)를 덮어쓰지 않게 `image:` 이름만 바꾸는 override를 붙였다. `.env`는 가짜 값으로 임시로 만들었다가 지웠다(메일은 보내지 않음).
- 시드는 모두 `--default-character-set=utf8mb4`로 넣고 한글 제목을 확인했다.
- 측정 도구는 013 때도 커밋되지 않아 이 문서와 `load/`로 다시 만들었다. 013에 적히지 않은 값은 이렇게 정했다.
  - list-during-close: 마감이 시드 시각부터 0~60초에 흩어진 공구 2,000건, 5VU 60초.
  - notifications: 취소(204) 뒤 알림 1,000건을 확인하고 60초.
- cgroup 값은 보조 컨테이너가 2초마다, `docker stats`는 2~3초마다 읽었다.
- **맥이 매우 바빴다.** 다른 프로젝트의 테스트(Testcontainers, Playwright 등)가 내내 돌아 1분 load average가 실행 1에서 15~62, 실행 2에서 14~46이었다. 그래서 새 스택으로 두 번 돌렸다. 처리량·p95는 013과 비교할 수 없다. 메모리 수치는 두 번이 비슷하다.

| 항목 | final3(013) | 재측정 1 | 재측정 2 |
|------|-------------|----------|----------|
| mysql docker stats 최대 / memory.peak | 219.5 / 283.5MiB | 198.6 / 260.1MiB | 203.8 / 263.6MiB |
| backend docker stats 최대 / memory.peak | 411.5 / 460.0MiB(한도) | 389.5 / **460.0MiB(한도)** | 385.2 / **460.0MiB(한도)** |
| web docker stats 최대 / memory.peak | 87.6 / 109.0MiB | 62.3 / 81.3MiB | 54.9 / 92.3MiB |
| 컨테이너 스왑 최대 | backend 0.2MiB, 나머지 0 | 0 | 0 |
| VM 스왑 최대 → 끝 | 0.1 → 0.0MiB | 0 → 0 | 0 → 0 |
| `memory.events` max (mysql / backend / web) | backend 66 | 0 / 92 / 0 | 0 / 126 / 0 |
| OOMKilled·재시작·`OutOfMemoryError`·`oom_kill` | 0 | 0 | 0 |
| 5xx / 의도하지 않은 4xx / check 실패 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |

- 4xx는 의도한 409만 나왔다. last-seat는 두 번 다 99건이다. s2는 실행 1 47건, 실행 2 45건(NOT_JOINABLE 40 + INSUFFICIENT_QUANTITY 5)이다.
- 429는 0이다. 시나리오가 가입 신청·재발송·재설정을 부르지 않아 017의 IP 한도와 하루 메일 상한에 걸리지 않았다.
- backend는 이번에도 페이지 캐시까지 합쳐 한도에 닿았고, 캐시를 비우며 돌았다.
  - 처음 닿은 때는 첫 시나리오 browse다(실행 1의 max 92 중 82).
  - 끝난 시점 익명 메모리는 377 / 372MiB, 파일 캐시는 12 / 13MiB다(final3 416 / 33MB).
- mysql은 본 측정에서 한도의 90~92%였다. 본 측정 전 같은 스택으로 한 점검 실행(스모크 + 시나리오 5초씩)에서는 `memory.peak`가 한도 288MiB에 닿았다(max 68, 스왑 0, oom 0).
- list-during-close: k6가 끝날 때 확정된 공구는 1,443건 / 993건이다. 나머지는 그 뒤 스케줄러가 마저 확정했다(둘 다 2,000건 모두 FAILED). 바쁜 맥에서 1분 안 확정(005 FR-005)은 못 맞췄다. 속도라 판정하지 않는다.
- browse 실행 1은 p95<50ms 임계값을 넘었다(check 실패 0). 맥 부하 탓으로 본다(실행 2는 31.5ms).

p95(ms). 기록만 한다.

| 시나리오 | final3 | 재측정 1 | 재측정 2 |
|----------|--------|----------|----------|
| browse | 11.5 | 59.3 | 31.5 |
| mixed | 16.6 | 329.9 | 43.0 |
| last-seat | 207.5 | 309.6 | 131.0 |
| s2 | 17.0 | 44.6 | 51.5 |
| check-sheet | 2.6 | 4.5 | 6.7 |
| list-during-close | 2.7 | 3.9 | 13.0 |
| notifications | 1.8 | 3.4 | 6.7 |

- 요청 수(final3 → 재측정 1 / 2):
  - mixed: 130,168 → 13,765 / 57,422
  - check-sheet: 197,936 → 144,440 / 81,307
  - notifications: 291,504 → 191,974 / 89,814

**판정**: 015~017 뒤에도 plan 결정 5의 통과 조건을 로컬에서 충족한다. OOMKilled 0, `OutOfMemoryError` 0, 의도한 409 말고는 오류 0, 스왑 0이다. 속도는 맥이 바빠 판정하지 않는다. 남은 일: 조용한 맥에서 다시 재기, amd64·실서버 확인.

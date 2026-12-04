# 캠공

캠공은 같은 학교 학생끼리 박스 단위로 파는 물건을 수량으로 나눠 사는 공동구매 서비스입니다.

> 개인 사이드 프로젝트입니다. 기능 구현과 검수를 마치고 배포를 준비하고 있습니다.

![공구 목록, 공구 상세, 개설자 체크표 화면](docs/readme/camgong-screens.png)

## 배경

기숙사 공동구매는 지금 에브리타임 글과 개인 연락으로 진행됩니다. 개설자는 댓글을 보며 누가 몇 개를 잡았는지 직접 세야 하고, 거의 같은 시각에 댓글이 달리면 누가 먼저인지 가리기 어렵습니다. 입금과 수령 확인은 DM으로 흩어지고 끝난 공구는 기록이 남지 않습니다.

## 동작 방식

공구 하나에는 상품 한 종류가 있고 참여자들이 전체 수량을 나눠 가집니다. 예를 들어 햇반 24개 한 박스를 개설자 9개, 참여자 A 9개, 참여자 B 6개로 나누고, 24개가 다 차면 그 자리에서 모집이 끝납니다.

- 마감 전에 수량이 다 차면 모집 완료, 마감까지 못 채우면 모집 실패로 자동 처리합니다.
- 결제는 서비스 밖에서 하고, 개설자가 참여자별 입금과 수령을 체크표에 기록합니다.
- 참여자끼리는 개설자가 올린 오픈채팅 링크로 연락합니다. 링크는 모집이 끝난 뒤 참여자에게만 보입니다.

```mermaid
stateDiagram-v2
    [*] --> OPEN: 개설
    OPEN --> COMPLETED: 수량이 다 참
    OPEN --> CANCELLED: 개설자 취소
    OPEN --> FAILED: 마감까지 못 채움
```

## 기능

| 번호 | 기능 | 내용 |
|------|------|------|
| 001 | 공구 개설, 수정, 취소 | 상품, 수량, 마감, 구매처와 오픈채팅 링크 입력 |
| 002 | 가입, 로그인 | 학교 이메일 인증 가입 (기숙사 거주는 확인하지 않음) |
| 003 | 목록, 상세 조회 | 상태와 카테고리 필터, 검색, 더 보기 |
| 004 | 참여, 수량 변경, 참여 취소 | 남은 수량을 두고 동시에 들어오는 요청 처리 |
| 005 | 마감 확정 | 마감이 지난 미충족 공구 자동 모집 실패 처리 |
| 006 | 개설자 체크 | 참여자별 입금, 수령 체크표 |
| 007 | 알림 | 모집 완료, 실패, 수정, 취소를 앱 안 알림함으로 전달 |
| 008 | 웹 화면 | 모바일 우선 웹 (PWA) |
| 009 | 학교 범위 | 대학 메일로 가입, 같은 학교 공구만 노출 |
| 010 | 회원 탈퇴 | 이름, 이메일, 비밀번호 삭제, 공구 기록은 '탈퇴한 회원'으로 유지 |
| 011 | 비밀번호 재설정 | 학교 메일로 받은 링크에서 재설정 |
| 012 | 기록 보관 기간 | 끝난 공구와 참여 기록을 1년 뒤 삭제 |

결제 연동, 앱 안 채팅, 이메일과 푸시 알림은 MVP에서 뺐습니다. 013(서버 메모리 1GB 한도)과 014(서버 밖 백업)는 배포 준비 작업입니다.

## 기술 스택

- 백엔드: Java 21, Spring Boot, JPA, Flyway, MySQL 8.4
- 프론트엔드: React, Vite, PWA
- 테스트와 측정: Testcontainers(MySQL), k6
- 배포: Docker Compose (MySQL, 백엔드, Caddy)

## 기술적 도전

공동구매에서 생기는 동시성, N+1, 스케줄러 중복 실행 문제를 직접 풀고 테스트와 측정 기록으로 남기는 것이 이 프로젝트의 목표입니다.

### 남은 1개에 100명이 동시에 참여할 때

락 없음, 비관적 락, 낙관적 락, 조건부 UPDATE 네 가지로 같은 시나리오를 구현해 k6로 30회씩 비교했습니다. 락이 없으면 30회 모두 초과 참여가 생겼고 나머지 세 방식은 매번 1명만 성공했습니다. 쓰기가 몰리는 부하에서 낙관적 락은 요청의 약 50%가 재시도 끝에 거부되어, 결과가 비슷한 비관적 락과 조건부 UPDATE 중 비관적 락을 기본값으로 정했습니다.

[측정 기록](docs/benchmarks/participation-concurrency.md)

### 참여자 명단 조회의 N+1

참여자 50명인 공구의 명단을 불러올 때 쿼리가 53번 나갔습니다. fetch join, batch size, DTO 프로젝션을 비교해 쿼리 4번으로 끝나는 DTO 프로젝션을 골랐고, `QueryCountIT`가 쿼리 수 상한을 회귀 테스트로 확인합니다.

[측정 기록](docs/benchmarks/browse-n-plus-one.md)

### 마감 스케줄러 중복 실행 방지

서버가 여러 대여도 같은 공구를 한 번만 마감하도록 공구를 한 건씩 `FOR UPDATE SKIP LOCKED`로 잡고 건마다 트랜잭션을 나눴습니다. 마감 시각이 같은 공구 1,000건을 5.5초에 처리했고, 마감과 참여, 취소가 겹치는 경쟁 테스트(`CloseRaceIT`)를 1,000회 돌려 잘못 확정된 공구는 없었습니다.

[측정 기록](docs/benchmarks/close-batch.md)

측정은 모두 로컬 PC 한 대에서 앱, MySQL 컨테이너, k6를 함께 돌려서 했습니다. 서버 여러 대 상황은 한 JVM 안의 여러 스레드로 검증했고 운영 규모의 성능은 아직 확인하지 않았습니다. 설계가 기대는 DB 동작은 구현하기 전에 따로 실험해 확인했습니다.

## 개발 방식

GitHub Spec Kit으로 기능마다 spec, plan, tasks 문서를 먼저 쓰고 구현했습니다. 락 방식, 쿼리, 스케줄러 같은 설계 결정과 검토한 대안은 기능별 `research.md`에 남겼습니다. 구현은 Claude Code 세션이 맡았고, 핵심 로직 태스크는 커밋 전에 승인을 받는 규칙으로 진행했습니다.

## 문서

| 문서 | 내용 |
|------|------|
| [docs/design-plan.md](docs/design-plan.md) | 설계 단계 계획과 결정 기록 |
| [docs/architecture.md](docs/architecture.md) | 스택, 패키지 구조, 공통 규약 |
| [docs/domain.md](docs/domain.md) | 용어, 상태 변화, 불변식, ERD |
| [docs/screens.md](docs/screens.md) | 화면 목록, 화면과 API 대조 |
| [docs/cross-check.md](docs/cross-check.md) | 기능 간 교차 점검 |
| [docs/spikes.md](docs/spikes.md) | 가정 검증 스파이크 |
| [docs/benchmarks/](docs/benchmarks/) | 측정 기록 (동시성, N+1, 마감 확정, 1GB 서버) |
| [docs/deploy-checklist.md](docs/deploy-checklist.md) | 배포 전 점검과 결정 기록 |
| [specs/](specs/) | 기능별 spec, plan, 데이터 모델, API 계약, 검증 시나리오 |
| [.specify/memory/constitution.md](.specify/memory/constitution.md) | 프로젝트 원칙 |

## 실행

Java 21, Node.js 24, Docker가 필요합니다.

```sh
# DB
docker run -d --name camgong-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=pw -e MYSQL_DATABASE=camgong mysql:8.4

# 백엔드 (local 프로필은 인증 메일을 보내지 않고 로그에 남깁니다)
./gradlew bootRun --args='--spring.profiles.active=local'

# 프론트엔드 (/api 요청은 http://localhost:8080으로 전달)
cd frontend && npm install && npm run dev
```

테스트는 `./gradlew test`와 `cd frontend && npm test`로 실행합니다. 백엔드 테스트는 Testcontainers가 MySQL을 띄웁니다.

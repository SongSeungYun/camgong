# 백엔드 세션 시작 지시

이 저장소(`camgong`)의 백엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 018 헤더 학교 이름 (2026-12-18)

- **작업 트리**: `/Users/song/projects/camgong-backend`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `backend/018-school-name` 브랜치를 만든다(017과 학교 경계 테스트 #52는 머지됨).
- **대상**: `specs/018-school-name/tasks.md`의 Phase 2~5(T005~T019)와 마무리의 백엔드 몫(T020 백엔드 전체 테스트, T021의 plan 검증 4·5).
  - 프론트 태스크(T014~T016)와 관제탑 태스크(T001~T004, T022·T023)는 하지 않는다.
- **먼저 읽을 것**:
  - 018의 `spec.md`, `plan.md`(결정 1~5, 7의 1~4, 검증), `contracts/school-name-change.md`, `tasks.md`
  - `specs/002-login-signup/contracts/auth-api.md`의 verify·login·me(018 반영본)
  - `SchoolDomains.java`와 `SchoolDomainsTest`(#52에서 경계 입력의 현재 동작을 고정했다)
- **원자료**: KESS "2026년 고등교육기관 주소록"(교육통계서비스 게시물 6876968, 기준 2026-04-01). 관제탑이 조사 때 받은 사본이 `/private/tmp/claude-501/-Users-song-projects-camgong/94366261-1e81-405b-a653-a34abe65eb57/scratchpad/school-names/raw/kess/higher_2026-04-01.xlsx`에 있다(임시 폴더라 없을 수 있다). 원본 xlsx는 커밋하지 않는다(T005).
- **`(핵심 로직)` 태스크**: T009·T010(저장소 묶음과 운영 설정 합치기). T010이 끝나 T009를 통과시키면 커밋하기 전에 멈추고, 사용자 승인과 설명 체크를 받는다. 나머지는 단계(기반, US1, US2, US3, 마무리)가 끝날 때 묶어서 승인을 받는다.
- **테스트 설정 주의**: `application-test.yml`의 `skku.edu` 묶음은 파일과 겹친다. T010에서 뺀다(tasks T010).
- **사용자 확인(2026-12-18)**: 대표 키는 KESS 홈페이지 키, 줄임 예외표는 11개(plan 결정 3), 옛 별칭은 자동으로 묶지 않는다.
- **승인 요약**: 사용자에게 보이는 것과 함께 관제탑 세션에도 보낸다. 관제탑의 이름은 `ListAgents`로 확인한다.
- **멈출 때**: tasks와 계약이 모호하거나 서로 충돌하면 임의로 정하지 말고 멈춰서 알린다. 손 관리 목록의 줄을 빼야 하면 빼고 PR에 적는다. 계약을 바꿔야 한다고 보이면 관제탑에 알린다.

## 공통

- 이미 확인된 기술 사실:
  - Spring Boot 4.1.x, Hibernate 7, Testcontainers 2(MySQL 8.4)
  - JDBC URL에 `useAffectedRows=true`
  - `hibernate.jdbc.time_zone=UTC`
  - 선점 쿼리는 id를 지정한다(범위 + `LIMIT 1` 금지).
  - 근거는 `docs/spikes.md`에 있다.
- 마이그레이션은 이미 적용된 파일을 고치지 않는다. 새 번호로 더한다. 015는 V6, 016은 V7, 017은 V8이다. 018은 DB 변경이 없다.

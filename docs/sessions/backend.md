# 백엔드 세션 시작 지시

이 저장소(`camgong`)의 백엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 017 가입·재설정 남용 막기 (2026-12-11)

- **작업 트리**: `/Users/song/projects/camgong-backend`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `backend/017-auth-abuse-guard` 브랜치를 만든다(015·016은 머지됨). 보안 low PR(`backend/security-low`)을 하고 있으면 그것을 먼저 끝낸다.
- **대상**: `specs/017-auth-abuse-guard/tasks.md`의 Phase 2~6(T007~T019).
  - 프론트 태스크(T020~T023)와 관제탑 문서 태스크(T001~T006)는 하지 않는다.
- **먼저 읽을 것**:
  - 017의 `spec.md`, `plan.md`(결정 1~8, 검증), `contracts/abuse-guard-change.md`, `tasks.md`
  - `specs/002-login-signup/contracts/auth-api.md`의 signup·resend·verify(017 반영본)
  - `specs/011-password-reset/contracts/password-reset-api.md`(017 반영본)
- **`(핵심 로직)` 태스크**: T010·T011(하루 상한 조건부 UPSERT). T011이 끝나 T009·T010을 통과시키면 커밋하기 전에 멈추고, 사용자 승인과 설명 체크를 받는다. 나머지는 단계(US2, US3, 마무리)가 끝날 때 묶어서 승인을 받는다.
- **IP 한도 주의**: 테스트 기본값은 `ip-hourly-limit: 10000`이다(T008). 017 테스트는 T009에 적힌 `@TestPropertySource` 속성을 글자와 순서까지 똑같이 쓴다.
- **승인 요약**: 사용자에게 보이는 것과 함께 관제탑 세션에도 보낸다. 관제탑의 이름은 `ListAgents`로 확인한다.
- **멈출 때**: tasks와 계약이 모호하거나 서로 충돌하면 임의로 정하지 말고 멈춰서 알린다. 계약을 바꿔야 한다고 보이면 관제탑에 알린다.

## 공통

- 이미 확인된 기술 사실:
  - Spring Boot 4.1.x, Hibernate 7, Testcontainers 2(MySQL 8.4)
  - JDBC URL에 `useAffectedRows=true`
  - `hibernate.jdbc.time_zone=UTC`
  - 선점 쿼리는 id를 지정한다(범위 + `LIMIT 1` 금지).
  - 근거는 `docs/spikes.md`에 있다.
- 마이그레이션은 이미 적용된 파일을 고치지 않는다. 새 번호로 더한다. 015는 V6, 016은 V7, 017은 V8이다.

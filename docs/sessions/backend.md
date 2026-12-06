# 백엔드 세션 시작 지시

이 저장소(`camgong`)의 백엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 015 운영자 기능 (2026-12-07)

- **작업 트리**: `/Users/song/projects/camgong-backend`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `backend/015-operator-actions` 브랜치를 만든다.
- **대상**: `specs/015-operator-actions/tasks.md`의 백엔드 태스크 T001~T017(Phase 1~4).
  - 프론트 태스크(T018~T023)는 하지 않는다.
  - 관제탑 문서 태스크(T024~T027)는 이미 끝났다.
- **먼저 읽을 것**:
  - 015의 `spec.md`, `plan.md`(결정 1~10), `contracts/operator-api.md`, `tasks.md`
  - `docs/domain.md` 3·4절(REMOVED 상태, I7)
  - 잠금 순서의 근거:
    - 010 탈퇴: `WithdrawService`, `ActiveMember`
    - 011 plan 결정 3: 세션 끊기
    - 012 plan 결정 2: 정리할 때의 잠금 순서
- **`(핵심 로직)` 태스크**: T003, T008, T013.
  - 태스크마다 커밋 전에 승인 요약과 설명 체크 질문 1개를 보인다.
  - 이 기능에는 `research.md`가 없어서, 질문은 아래 plan 결정에서 낸다.
    - T003: REMOVED를 새 상태로 두면 참여, 수정·취소, 마감 확정을 따로 막지 않아도 되는 이유는? (plan 결정 1·2)
    - T008: 내리기와 마지막 수량 참여가 동시에 오면 둘은 어떤 순서로 처리되고, 결과는 어떤 두 가지인가? (plan 결정 4)
    - T013: 막기와 그 회원의 공구 개설이 동시에 와도 막힌 회원의 모집 중 공구가 남지 않는 이유는? (plan 결정 6)
- **그 밖의 태스크**: 단계(Phase)가 끝날 때 묶어서 승인을 받는다.
- **동시성 테스트**: 기존 테스트 모양을 따른다. `awaitLockWait`로 확정적으로 겹치게 하는 테스트와 반복 경쟁 테스트를 둘 다 둔다.
- **운영자 주소**: 실제 운영자 메일 주소는 저장소에 넣지 않는다. 테스트도 마찬가지다. 테스트에는 예시 주소를 쓰고, `deploy/.env.example`에는 `OPERATOR_EMAIL=`만 둔다.
- **승인 요약**: 사용자에게 보이는 것과 함께 관제탑 세션에도 보낸다. 관제탑의 이름은 `ListAgents`로 확인한다.
- **멈출 때**: tasks와 계약이 모호하거나 서로 충돌하면 임의로 정하지 말고 멈춰서 알린다. 계약을 바꿔야 한다고 보이면 관제탑에 알린다.

## 공통

- 이미 확인된 기술 사실:
  - Spring Boot 4.1.x, Hibernate 7, Testcontainers 2(MySQL 8.4)
  - JDBC URL에 `useAffectedRows=true`
  - `hibernate.jdbc.time_zone=UTC`
  - 선점 쿼리는 id를 지정한다(범위 + `LIMIT 1` 금지).
  - 근거는 `docs/spikes.md`에 있다.
- 마이그레이션은 이미 적용된 파일을 고치지 않는다. 새 번호로 더한다. 015는 V6이다.

# Tasks: 운영자 기능 (공구 내리기, 회원 막기)

**Input**: [spec.md](spec.md), [plan.md](plan.md), [contracts/operator-api.md](contracts/operator-api.md)

규칙:
- 테스트를 먼저 쓰고, 실패하는 것을 확인한 뒤 구현한다.
- 작업 세션은 docs/·specs/를 고치지 않는다. 문서는 관제탑이 고친다(Phase 6).
- 백엔드를 먼저 한다. 프론트는 목으로 병렬로 진행한다.

## Phase 1: 백엔드 기반

- [ ] T001 `V6__operator.sql` 마이그레이션.
  - `member.blocked_at DATETIME(6) NULL`
  - `operator_action` 표: plan 결정 7의 열, `created_at` 인덱스, FK 없음
- [ ] T002 테스트 → 구현: 운영자 판정(plan 결정 3).
  - 설정 `camgong.operator.email`(`OPERATOR_EMAIL`)을 더한다. 비어 있으면 운영자가 없다.
  - `AuthFilter`가 `CurrentMember.operator`를 채운다.
  - `MemberView.operator`를 `/api/auth/me`, 로그인, 가입 확인 응답에 넣는다.
  - `deploy/.env.example`에 `OPERATOR_EMAIL=`을 더한다.
  - 테스트:
    - 설정한 회원이면 `true`다.
    - 다른 회원, 설정이 빈 경우, 운영자가 탈퇴한 뒤에는 `false`다.
    - 설정값이 대소문자나 공백만 달라도 같은 회원이다.
- [ ] T003 (핵심 로직) 테스트 → 구현: `GroupBuyStatus.REMOVED`와 숨김 규칙 하나(plan 결정 2).
  - `isHidden()`과 `HIDDEN`을 둔다.
  - plan 결정 2에 적은 부정형 조건을 모두 바꾼다.
  - `default` 없는 switch 3곳을 고친다.
  - 테스트: DB에서 상태를 REMOVED로 바꾼 공구를 쓴다.
    - 비로그인 목록, 학교 검색, 회원 목록·검색·상세, 내 활동에서 빠진다.
    - 참여, 수량 변경, 참여 취소, 수정, 취소, 체크 토글, 체크표가 모두 404다. 본문은 취소된 공구와 같다.
    - 게이트 세 개(pessimistic, optimistic, conditional)에서 모두 확인한다.
    - 마감 확정 대상이 아니다.

## Phase 2: US1 내리기 (P1)

- [ ] T004 [US1] 테스트: 운영 API 4개의 권한.
  - 비로그인은 401이다.
  - 일반 회원은 403 `OPERATOR_ONLY`다.
  - 운영자 설정이 비어 있으면 403 `OPERATOR_ONLY`다.
  - Origin이 다르면 403 `FORBIDDEN_ORIGIN`이다.
- [ ] T005 [US1] 테스트: 다른 학교의 모집 중 공구(참여자 2명) 내리기.
  - 204를 받는다.
  - 상태는 REMOVED, `ended_at`은 내린 시각이다.
  - 알림이 3건 간다. 개설자 포함, 타입 `GROUPBUY_REMOVED`, `linkable=false`, 내린 시점의 제목이다.
  - REMOVE 기록이 1줄 남는다.
  - 다시 내리면 204이고, 알림과 기록은 그대로다.
  - 없는 id는 404다.
- [ ] T006 [US1] 테스트: 상태별 내리기와 알림 대상.
  - 완료·실패 공구: 알림이 가고, `ended_at`은 그대로다. 완료 공구는 체크표가 404가 된다.
  - 취소된 공구: 기록만 남고 알림은 없다.
  - 탈퇴한 참여자에게는 알림이 가지 않는다.
- [ ] T007 [US1] 테스트: 마감이 지난 OPEN 공구를 내린 뒤 마감 확정을 돌린다. 상태는 REMOVED 그대로이고, 실패 알림은 없다.
- [ ] T008 [US1] (핵심 로직) 테스트: 마지막 수량 참여와 내리기를 동시에 반복한다(예: 100회).
  - 결과는 둘 중 하나다.
    - 완료된 뒤 내려짐: 완료 알림과 내림 알림이 둘 다 간다.
    - 내려진 뒤 참여: 참여가 404다.
  - I1·I2를 지키고, 500은 없다.
  - 확정적으로 겹치는 경우를 하나 만든다: 공구 행을 잡아 둔 채 두 요청을 보내고, `awaitLockWait` 뒤에 푼다.
- [ ] T009 [US1] 테스트: 운영자의 상세 보기(plan 결정 5).
  - 운영자:
    - 다른 학교 공구, 취소된 공구, 내린 공구가 모두 200이다.
    - `openChatUrl`이 있다.
    - 참여자 명단은 운영자가 개설자일 때만 있다.
    - `status`로 `CANCELLED`·`REMOVED`가 나온다.
    - `organizerStatus`는 `ACTIVE`, `BLOCKED`, `WITHDRAWN` 중 하나다.
  - 일반 회원:
    - `organizerStatus`가 `null`이다.
    - 내린 공구는 404다.
  - 목록의 `status=REMOVED`와 `status=CANCELLED`는 400 `errors[status]`다.
- [ ] T010 [US1] 구현: plan 결정 4·5.
  - 내리기 API
  - 운영자 상세 분기
  - `DisplayStatus`의 두 값과 목록 파라미터 거르기
  - `GroupBuyRemoved` 이벤트, 알림 타입, `linkable`
  - 이벤트 로그(받는 사람 수만)
  - 운영 기록과 `operator-action` 로그

## Phase 3: US2 막기·풀기 (P1)

- [ ] T011 [US2] 테스트: 막기.
  - 두 기기에 로그인한 개설자를 막으면 두 기기 모두 다음 요청이 401이다. 커밋 뒤 세션 삭제를 막아 둔 경우에도 401이다.
  - 모집 중 공구 2개(마감 대기 포함)가 내려지고, 공구마다 참여자에게 알림이 간다.
  - 완료 공구는 그대로다.
  - 기록은 BLOCK 1줄과 REMOVE 2줄이다.
  - 운영자 자신이 개설자면 409 `CANNOT_BLOCK_SELF`다.
  - 탈퇴한 개설자는 409 `ORGANIZER_WITHDRAWN`이다.
  - 이미 막힌 개설자는 204이고, 아무것도 바뀌지 않는다.
- [ ] T012 [US2] 테스트: 막힌 회원의 로그인.
  - 맞는 비밀번호면 403 `ACCOUNT_BLOCKED`다. 세션 행도 쿠키도 생기지 않는다.
  - 틀린 비밀번호면 지금과 같은 401 `INVALID_CREDENTIALS`다.
  - 비밀번호 재설정은 요청하면 202이고 메일이 간다. 재설정한 뒤에도 로그인은 403이다.
- [ ] T013 [US2] (핵심 로직) 테스트: 막기와 그 회원의 공구 개설이 겹칠 때.
  - 둘을 동시에 반복한다. 막힌 뒤 그 회원의 OPEN 공구는 0건이고, 500과 교착은 없다.
  - 확정적으로 겹치는 경우: 개설이 회원 행 S를 잡은 채로 막기를 보낸다. 막기는 새로 생긴 공구까지 내린다.
  - 막힌 뒤 그 회원의 새 개설과 새 참여는 401이다.
- [ ] T014 [US2] 테스트: 풀기.
  - 상세 경로와 이메일 경로 각각:
    - 풀면 바로 로그인이 200이다.
    - 내린 공구는 그대로다.
    - UNBLOCK 기록이 1줄 남는다.
  - 이메일은 대소문자와 공백을 정규화해서 찾는다.
  - 없는 이메일과 탈퇴 회원 이메일은 404 `MEMBER_NOT_FOUND`다.
  - 빈 이메일은 400 `errors[email]`이다.
  - 막혀 있지 않은 회원은 204이고, 아무것도 바뀌지 않는다.
- [ ] T015 [US2] 구현: plan 결정 6.
  - 막기·풀기 API 3개
  - `ActiveMember.lockShared`에 `blocked_at IS NULL`
  - `AuthFilter`에서 막힌 회원 거르기
  - 로그인 403
  - 커밋 뒤 세션 삭제

## Phase 4: 정리와 회귀

- [ ] T016 테스트 → 구현: `RetentionCleanup`에 운영 기록 1년 정리를 더한다(plan 결정 7).
  - 365일 + 1분 지난 기록은 지운다.
  - 364일 된 기록은 남긴다.
  - 대상 공구가 1년 정리로 먼저 지워져도 기록은 제 날짜까지 남는다.
- [ ] T017 기존 테스트가 모두 통과하는지 확인한다. 특히 004·005 동시성 통합 테스트, 010 탈퇴, 012 정리.

## Phase 5: 프론트 (목으로 병렬)

- [ ] T018 [P] 타입과 목(MSW)을 계약대로 만든다.
  - `Member.operator`
  - 상세의 `organizerStatus`와 상태 `CANCELLED`·`REMOVED`
  - 알림 `GROUPBUY_REMOVED`
  - 운영 API 4개
  - 로그인 403 `ACCOUNT_BLOCKED` 시나리오
  - 시드에 운영자 회원
  - 목에서도 내린 공구는 운영자가 아니면 404다.
- [ ] T019 테스트 → 구현: 상세의 "운영자" 카드(plan 결정 8).
  - 운영자에게만 보인다.
  - 버튼 노출 규칙과 `ConfirmDialog` 문구를 plan대로 한다.
  - 성공하면 상세를 다시 읽는다.
  - 409 두 종(`CANNOT_BLOCK_SELF`, `ORGANIZER_WITHDRAWN`)의 안내를 보인다.
  - 취소되거나 내린 공구면 위에 안내를 보인다.
  - 배지에 '취소됨'과 '내림' 라벨을 더한다. 목록 필터 옵션은 지금의 넷 그대로다.
- [ ] T020 테스트 → 구현: 내 활동의 "회원 풀기" 카드(운영자만).
  - 이메일 칸과 버튼이 있다.
  - 204면 "풀었어요"를 보인다.
  - 404면 "이 이메일로 가입한 회원이 없어요"를 보인다.
  - 400이면 칸 옆에 오류를 보인다.
- [ ] T021 테스트 → 구현: 로그인 안내와 알림 문구.
  - 로그인 403 `ACCOUNT_BLOCKED` 안내를 보인다. 세션 만료로 처리하지 않는다.
  - 알림함에 `GROUPBUY_REMOVED` 문구를 넣고, 링크는 없다.
  - 문의 메일 주소는 처리방침과 같은 상수를 쓴다.
- [ ] T022 `PrivacyText.tsx`와 `ConsentText.tsx`를 관제탑이 고친 문서(T026)와 같게 맞춘다. `CONSENT_VERSION`은 v1 그대로다.
- [ ] T023 e2e.
  - 목 e2e(360·430·1280):
    - 운영자가 내리기, 막기, 풀기(상세와 이메일)를 한다.
    - 막힌 회원의 로그인 안내가 나온다.
  - 실서버 e2e:
    - 테스트 백엔드에 `OPERATOR_EMAIL`을 넣는다.
    - 운영자가 공구를 내리면 다른 회원에게 404다.
    - 막으면 다른 기기가 401이다.
    - 풀면 다시 로그인된다.

## Phase 6: 관제탑 (문서)

- [ ] T024 `docs/domain.md`의 I7과 상태 전이 표를 고친다(plan 결정 1).
- [ ] T025 `specs/008-frontend-web/contracts/ui-api-map.md`를 고친다.
  - 화면과 API를 잇는 표에 운영 API 4개를 더한다.
  - 3절 문구표에 `ACCOUNT_BLOCKED`, `OPERATOR_ONLY`, `CANNOT_BLOCK_SELF`, `ORGANIZER_WITHDRAWN`, `MEMBER_NOT_FOUND`와 내림 알림 문구를 더한다.
- [ ] T026 처리방침과 동의문을 고친다(plan 결정 9).
  - `docs/privacy-policy-v1.md`
  - `docs/consent-v1.md`는 한 줄만 고친다.
- [ ] T027 `docs/deploy-checklist.md`를 고친다.
  - 환경변수 표에 `OPERATOR_EMAIL`을 더한다.
  - 7.1-6 복구 뒤 할 일에 "최근 7일 신고를 다시 본다"를 더한다(plan 결정 10).

## 의존 관계

- 백엔드: T001 → T002 → T003 → US1 테스트(T004~T009) → T010 → US2 테스트(T011~T014) → T015 → T016 → T017
- 프론트: T018~T021은 목으로 바로 시작한다. T022는 T026 뒤에 한다. T023의 실서버 e2e는 백엔드 머지 뒤에 한다.
- 관제탑: T024~T027은 바로 시작한다. T025는 프론트 T019~T021 전에 끝낸다.
- 정식으로 열기 전에 015 머지, 016 약관, 처리방침 시행일 확정, 재빌드를 차례로 한다.

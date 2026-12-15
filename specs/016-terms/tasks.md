# Tasks: 이용약관 (짧은 약관, 가입 때 동의)

**Input**: [spec.md](spec.md), [plan.md](plan.md), [contracts/verify-change.md](contracts/verify-change.md), `docs/terms-v1.md`

규칙:
- 테스트를 먼저 쓰고, 실패하는 것을 확인한 뒤 구현한다.
- 작업 세션은 docs/·specs/를 고치지 않는다. 문서는 관제탑이 고친다(Phase 1).
- `(핵심 로직)` 태스크는 없다. 단계가 끝날 때 묶어서 승인을 받는다.
- 백엔드는 015 백엔드가 머지된 뒤 main에서 시작한다. 프론트는 015 프론트가 머지된 뒤 시작한다(plan 결정 9).

## Phase 1: 관제탑 (문서)

- [x] T001 약관 초안 `docs/terms-v1.md`를 쓴다(plan 결정 6). 68af815, 사용자 확인 2026-12-09 "016 ㅇㅇ".
- [x] T002 [P] `specs/002-login-signup/contracts/auth-api.md`의 `POST /api/auth/verify`에 `contracts/verify-change.md`를 반영한다.
  - 본문 예시에 `termsConsent`, `termsVersion`을 더한다.
  - 오류 표에 `errors[termsConsent]` "이용약관에 동의해야 합니다."와 `errors[termsVersion]` "이용약관 버전이 필요합니다."를 더한다. 토큰은 소진되지 않는다.
- [x] T003 [P] `specs/008-frontend-web/contracts/ui-api-map.md`를 고친다.
  - 인증 확인 줄의 본문에 `termsConsent, termsVersion`을 더한다.
  - `/terms` 줄을 더한다. 로그인이 필요 없고, API 호출이 없다.
  - 모든 화면 아래 링크에 "이용약관"을 처리방침 앞에 더한다.
- [x] T004 `docs/privacy-policy-v1.md`를 고친다(plan 결정 8).
  - 2절 "가입할 때" 줄과 4절 "탈퇴한 회원의 남는 기록" 줄: "동의 시각·버전"을 "동의 시각, 동의한 안내문·이용약관 버전"으로 바꾼다.
  - 1절 "부정 이용 방지": "약관을 어긴"을 "이용약관을 어긴"으로 바꾼다.
  - 머리말에 고친 날짜와 이유를 적는다. 버전은 v1 그대로다.
  - **015 프론트가 머지된 뒤, 016 프론트를 시작하기 직전에 push한다.**
    - main의 `Privacy.test.tsx`는 이 문서와 `PrivacyText.tsx`를 대조한다. 먼저 push하면 그 사이 main 테스트가 깨진다.
    - 015 프론트 브랜치에 016 문구가 섞여 들어갈 수도 있다.
- [x] T005 `docs/deploy-checklist.md`를 고친다.
  - 7.1-3 자리표시 확인 대상에 `TermsText.tsx`를 더한다.
  - 6절 배포 뒤 확인에 한 줄을 더한다: "새 가입 회원의 `member.terms_version`이 `v1`이다"(plan 검증 6).
- [x] T006 016 세션을 시작하기 전에 `docs/sessions/backend.md`, `docs/sessions/frontend.md`를 016 지시로 바꾼다.

## Phase 2: US1 가입 때 약관 동의, 백엔드 (P1)

015 백엔드가 머지된 뒤 main에서 `backend/016-terms` 브랜치로 한다.

- [x] T007 [US1] `src/main/resources/db/migration/V7__terms.sql`
  - `ALTER TABLE member ADD COLUMN terms_version VARCHAR(20) NULL`
  - 테스트의 직접 INSERT(`IntegrationTestBase`, `PrivacyIT`)는 열이 NULL 허용이라 고치지 않는다(plan 결정 2).
- [x] T008 [US1] 테스트: `src/test/java/com/camgong/auth/VerifyEmailIT.java`에 약관 동의 검증을 더한다(contracts/verify-change.md).
  - `termsConsent`가 없거나 `false`면 400 `errors[termsConsent]` "이용약관에 동의해야 합니다."다.
    - 토큰은 소진되지 않는다. 같은 토큰으로 두 동의를 다 넣어 다시 보내면 가입된다.
  - `termsVersion`이 없거나, 공백뿐이거나, 21자 이상이면 400 `errors[termsVersion]` "이용약관 버전이 필요합니다."다.
    - 20자는 통과한다.
  - 개인정보 동의만 빠지면 지금과 같다(`errors[consent]`만 나온다).
  - 두 동의가 다 빠지면 `errors`에 `consent`와 `termsConsent`가 둘 다 있다.
  - 둘 다 맞으면 가입된다. `member.terms_version = 'v1'`이고, `consent_at`이 있다.
  - 서버는 버전 값이 지금 약관과 같은지 보지 않는다. `'v0'`도 그대로 기록된다(plan 결정 3).
- [x] T009 [US1] 테스트: `src/test/java/com/camgong/auth/WithdrawIT.java`에 탈퇴 뒤에도 `terms_version`이 남는지 확인을 더한다(FR-009).
- [x] T010 [US1] 구현: plan 결정 2·3.
  - `VerifyRequest`: `termsConsent`, `termsVersion`을 더한다. `toString`도 맞춘다(비밀번호 가림은 그대로).
  - `SignupService.validateSignupInput`: 기존 `consent`·`consentVersion` 검사 바로 뒤에 같은 방식으로 검사한다.
  - `Member`: `termsVersion` 필드를 더하고 생성자에서 받는다.
  - `src/test/java/com/camgong/support/AuthBodies.java`의 verify 본문에 `termsConsent: true`, `termsVersion: "v1"`을 더한다. 기존 테스트가 그대로 통과해야 한다.
- [x] T011 [US1] 기존 테스트가 모두 통과하는지 확인한다. 특히 002 가입·로그인, 009 학교, 010 탈퇴, 012 정리, 015 운영자.

## Phase 3: US2 누구나 약관 읽기 + US1 가입 화면, 프론트 (P1)

015 프론트가 머지되고 T004가 push된 뒤 main에서 `frontend/016-terms` 브랜치로 한다. 백엔드 머지 전에는 목으로 한다.

- [x] T012 [P] [US1] 목과 타입을 계약대로 바꾼다.
  - `frontend/src/features/auth/api.ts`: verify 본문 타입에 `termsConsent: boolean`, `termsVersion: string`을 더한다.
  - `frontend/src/mocks/handlers/auth.ts`의 verify가 두 필드를 계약대로 검사한다(400 `errors[]`, 토큰 유지).
  - verify를 직접 부르는 목 테스트의 본문을 고친다: `frontend/src/mocks/auth.test.ts`, `school.test.ts`, `withdraw.test.ts`.
  - `auth.test.ts`에 약관 동의 오류 두 가지를 더한다.
- [x] T013 [US2] 테스트 → 구현: `/terms` 화면(plan 결정 1).
  - `frontend/src/features/terms/TermsText.tsx`가 `docs/terms-v1.md` 본문을 JSX로 그대로 옮긴다.
  - `frontend/src/pages/TermsPage.tsx`를 만들고, `frontend/src/app/router.tsx`에 `/terms`를 로그인 없이 더한다.
  - `frontend/src/pages/Terms.test.tsx`: 로그인 없이 열린다. 본문 글자가 `docBody('terms-v1.md')`와 같다(`Privacy.test.tsx`와 같은 방식).
  - `frontend/scripts/release-check.ts`의 `FILES`에 `src/features/terms/TermsText.tsx`를 더한다. `[시행일]`이 남아 있으면 1로 끝나는지 테스트한다.
- [x] T014 [US2] 테스트 → 구현: 모든 화면 아래 "이용약관" 링크(plan 결정 5).
  - `frontend/src/app/router.tsx`의 Footer에서 처리방침 링크 앞에 `/terms` 링크를 둔다. 보통 글씨다.
  - 처리방침 링크는 지금처럼 굵고 크게 둔다.
  - 테스트: `/`, `/login`, `/signup`, `/privacy`, `/terms`, 없는 주소에 두 링크가 다 있다. `RootError`도 같다.
- [x] T015 [US1] 테스트 → 구현: 가입 확인 화면(plan 결정 4). 대상은 `frontend/src/pages/VerifyPage.tsx`.
  - 개인정보 동의 아래에 "이용약관에 동의해요.(필수)" 체크박스를 둔다. 처음에는 체크되지 않은 상태다.
  - 그 옆에 "이용약관 보기" 링크를 둔다. `/terms`, `target="_blank"`, `rel="noopener"`, 이름에 "(새 창)"을 넣는다.
  - `TERMS_VERSION = 'v1'`을 `CONSENT_VERSION` 옆에 둔다. `FIELDS`에 `termsConsent`를 더한다.
  - 테스트:
    - 약관 체크 없이 제출하면 요청을 보내지 않는다. 약관 항목에 안내가 나오고, 이름·비밀번호는 그대로다.
    - 서버의 `errors[termsConsent]`도 그 체크박스 아래에 나온다.
    - 제출 본문에 `termsConsent: true`, `termsVersion: 'v1'`이 담긴다.
    - 개인정보 동의도 같은 방식으로 요청 전에 막는다. 안내는 "개인정보 수집·이용에 동의해 주세요."다. 둘 다 빠지면 두 안내가 한 번에 나온다(사용자 결정 2026-12-10 "둘다 승인 추천대로"). 서버의 `errors[consent]`도 지금처럼 그 체크박스 아래에 나온다.
- [x] T016 [US1] `frontend/src/features/privacy/PrivacyText.tsx`를 T004에서 고친 문서와 같게 맞춘다. `Privacy.test.tsx`가 통과해야 한다.
- [x] T017 e2e.
  - 목 e2e(360·430·1280)
    - 가입 확인 화면을 거치는 곳은 두 동의를 다 체크하게 고친다: `frontend/tests/e2e/auth.spec.ts`, `a11y.spec.ts`, `layout.spec.ts`, `withdraw.spec.ts`
    - 아래 링크로 `/terms`가 열리는지 확인을 더한다.
  - 실서버 e2e: verify를 직접 부르는 곳의 본문을 고친다. `frontend/tests/real/flow.spec.ts`, `password-reset.spec.ts`, `withdraw.spec.ts`
    - 백엔드 머지 뒤에 돌린다.

## Phase 4: 열기 전

- [x] T018 015·016을 함께 배포한다. 백엔드와 web 이미지를 같이 올린다(plan 결정 3). 2026-12-13 02:30 main ab986ee 이미지(보안 헤더 #48 포함). V6·V7 적용, 기동 79초, 보안 헤더 5줄·새 번들·`/api/me` 401을 관제탑이 확인했다.
- [x] T019 시행일을 정한다. 2026-12-13(사용자 "그렇게하자"). 문서 4bebb99, 프론트 #50 머지 87bc9bc. 소스로 `build:release` 통과를 관제탑이 확인했다.
  - `docs/privacy-policy-v1.md`, `docs/terms-v1.md`의 `[시행일]`을 같은 날로 채운다(관제탑).
  - `PrivacyText.tsx`, `TermsText.tsx`를 맞춘다(프론트).
  - 재빌드한다. `release-check`가 통과해야 한다.
- [x] T020 배포 뒤 체크리스트 6절대로 새 가입 회원의 `terms_version`을 확인한다. 2026-12-14 처음 표시는 실서버에 `v1` 회원이 없어 되돌렸다(1527e54). 2026-12-15 사용자 요청("DB에서 바로 삭제해보자")으로 016 전 계정(id 1, `NULL`)과 세션을 지우고 다시 가입 → id 2 `v1`(관제탑이 실서버 DB에서 확인).

## 의존 관계

- 관제탑: T002·T003·T005는 바로 할 수 있다. T004는 015 프론트 머지 뒤, T016 직전에 한다. T006은 각 세션을 시작할 때 한다.
- 백엔드: 015 백엔드 머지 → T007 → T008·T009 → T010 → T011
- 프론트: 015 프론트 머지 → T004 push → T012 → T013 → T014 → T015 → T016 → T017
  - T012와 T013은 서로 다른 파일이라 같이 해도 된다.
  - T017의 실서버 e2e는 백엔드 머지 뒤에 한다.
- 열기 전: 015·016 머지 → T018 → T019 → T020

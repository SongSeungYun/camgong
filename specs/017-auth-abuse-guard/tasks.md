# Tasks: 가입·재설정 남용 막기 (메일 하루 상한, IP 한도, 흔한 비밀번호)

**Input**: [spec.md](spec.md), [plan.md](plan.md), [contracts/abuse-guard-change.md](contracts/abuse-guard-change.md)

규칙:
- 테스트를 먼저 쓰고, 실패하는 것을 확인한 뒤 구현한다.
- 작업 세션은 docs/·specs/를 고치지 않는다. 문서는 관제탑이 고친다(Phase 1).
- `(핵심 로직)` 태스크(T010·T011)는 끝나면 멈추고 사용자 승인을 받는다. 설명 체크가 따른다. 나머지는 단계가 끝날 때 묶어서 승인을 받는다.
- 백엔드는 016 백엔드가 머지된 뒤 main에서 시작한다(마이그레이션 V8은 016의 V7 다음). 프론트는 016 프론트가 머지된 뒤 시작한다(plan Summary).

## Phase 1: 관제탑 (문서)

017 구현을 시작하기 직전에 push한다(plan 결정 10).

- [x] T001 [P] `specs/002-login-signup/contracts/auth-api.md`에 `contracts/abuse-guard-change.md`를 반영한다.
  - signup·resend 오류 표에 `DAILY_MAIL_LIMIT`과 IP 한도 `TOO_MANY_REQUESTS` 줄을 더한다.
  - verify 오류 표에 흔한 비밀번호 줄을 더한다. 문구는 "너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요."이고, 토큰은 소진되지 않는다.
- [x] T002 [P] `specs/011-password-reset/contracts/password-reset-api.md`를 고친다.
  - 요청 표에 두 429를 더한다. 하루 상한은 회원이든 아니든 같은 응답이다.
  - 확인 표의 비밀번호 규칙 줄에 흔한 비밀번호를 더한다.
- [x] T003 [P] `specs/008-frontend-web/contracts/ui-api-map.md` 3절에 `DAILY_MAIL_LIMIT` 줄을 더한다. 문구는 "오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요."이고 남은 시간은 없다.
- [x] T004 [P] `specs/002-login-signup/spec.md` Assumptions의 "대량 가입 신청 남용 방어(속도 제한 등)는 MVP에서 다루지 않는다." 뒤에 "→ 017에서 추가(`specs/017-auth-abuse-guard`)"를 붙인다.
- [x] T005 `docs/deploy-checklist.md`를 고친다.
  - 6절 배포 뒤 확인에 한 줄을 더한다. 대학 메일이 아닌 주소(예: gmail)로 가입 신청을 21번 보낸다. 20번은 400이고 21번째는 429다. 메일은 나가지 않는다. 그 뒤 1시간 동안은 같은 망에서 가입 신청이 막힌다는 것도 적는다.
  - 환경변수 절에 상한을 바꿀 때 쓰는 이름 세 개를 적는다. 기본값이면 넣지 않는다.
- [x] T006 017 세션을 시작하기 전에 `docs/sessions/backend.md`, `docs/sessions/frontend.md`를 017 지시로 바꾼다.

## Phase 2: 기반 (백엔드)

016 백엔드가 머지된 뒤 main에서 `backend/017-auth-abuse-guard` 브랜치로 한다.

- [x] T007 `src/main/resources/db/migration/V8__mail_quota.sql`을 만든다(plan 결정 1).
  - `day DATE NOT NULL`, `kind VARCHAR(10) NOT NULL`(`SIGNUP`|`RESET`), `sent INT NOT NULL`, `PRIMARY KEY (day, kind)`
  - `src/test/java/com/camgong/support/IntegrationTestBase.java`의 테스트마다 정리하는 곳에 `DELETE FROM mail_quota`를 더한다.
  - `SchemaIT`가 표 목록을 확인하면 맞춘다.
- [x] T008 설정을 더한다(plan 결정 5).
  - `src/main/java/com/camgong/auth/AuthProperties.java`
    - `Mail`에 `signupDailyCap`, `resetDailyCap`을 더한다.
    - 최상위에 `ipHourlyLimit`를 더한다.
  - `src/main/resources/application.yml` 기본값: `camgong.auth.mail.signup-daily-cap: 250`, `reset-daily-cap: 50`, `camgong.auth.ip-hourly-limit: 20`
  - `src/test/resources/application-test.yml`: `camgong.auth.ip-hourly-limit: 10000`. 기존 테스트가 `127.0.0.1` 하나로 요청을 수백 번 보내기 때문이다.
  - `deploy/.env.example`: 세 값을 덮어쓰는 환경변수 이름을 주석으로만 적는다.

## Phase 3: US1 하루 메일 상한 (P1)

017 테스트는 모두 같은 `@TestPropertySource` 속성을 쓴다. 그래야 컨텍스트가 하나만 늘어난다.
- 속성: `camgong.auth.mail.signup-daily-cap=3`, `camgong.auth.mail.reset-daily-cap=2`, `camgong.auth.ip-hourly-limit=5`
- 문자열과 순서를 똑같이 맞춘다.
- 테스트마다 다른 `X-Forwarded-For`를 줘서 IP 한도(5)에 걸리지 않게 한다.

- [x] T009 [US1] 테스트: `src/test/java/com/camgong/auth/MailDailyCapIT.java`(plan 검증 1~4)
  - 서로 다른 주소로 가입 신청 4번
    - 3번은 202다.
    - 4번째는 429 `DAILY_MAIL_LIMIT`이고, `retryAt`은 다음 날 `00:00:00+09:00`이며, `Retry-After`가 있다.
    - 메일 이벤트는 3번이다. 4번째 주소의 `pending_signup` 행은 없다.
  - 상한이 찬 뒤 이미 신청한 주소로 재발송(1분 뒤)하면 같은 429다. 그 주소의 `sent_count`는 그대로다.
  - 날짜 경계: `MutableClock`을 23:59:59 KST에 두고 상한을 채운다. 00:00:00 KST로 옮기면 다시 202이고, `mail_quota`에 새 날짜 행이 생긴다.
  - 재설정
    - 가입 상한이 찬 날에도 회원 주소의 재설정 요청은 202이고 메일 이벤트가 있다.
    - 재설정 상한(2)이 찬 뒤에는 회원 주소와 회원이 아닌 주소가 같은 응답이다. 상태, title, `retryAt`, 본문 키가 같다.
    - 회원이 아닌 주소의 요청은 `mail_quota`의 `RESET` 수를 늘리지 않는다.
  - WARN 로그(`OutputCaptureExtension`)
    - 종류마다 하루 한 번만 남는다. 같은 날 두 번째로 걸릴 때는 늘지 않는다.
    - 로그에 메일 주소가 없다.
- [x] T010 [US1] (핵심 로직) 테스트: `src/test/java/com/camgong/auth/MailDailyCapConcurrencyIT.java`(plan 검증 5)
  - 상한 3에서 서로 다른 주소 20개로 동시에 가입 신청한다. `ResendIT`·`PasswordResetIT`의 동시 요청 방식을 따른다.
  - 결과
    - 202는 정확히 3개이고, 나머지 17개는 429 `DAILY_MAIL_LIMIT`이다.
    - `mail_quota.sent = 3`이고, `pending_signup`은 3행이다.
    - 메일 이벤트는 3번이다.
  - 같은 방식으로 재설정(회원 주소 5개, 상한 2)도 확인한다.
- [x] T011 [US1] (핵심 로직) 구현: `src/main/java/com/camgong/auth/MailQuota.java`(plan 결정 1~3)
  - `tryConsume(kind, now)`: 조건부 UPSERT 한 문장이다. 영향 행이 1·2면 true, 0이면 false다.
    - SQL: `INSERT INTO mail_quota (day, kind, sent) VALUES (:day, :kind, 1) ON DUPLICATE KEY UPDATE sent = IF(sent < :cap, sent + 1, sent)`
  - `exhausted(kind, now)`: `sent >= cap`인지 읽기만 한다. 회원이 아닌 주소의 재설정에 쓴다.
  - `limitReached(kind, now)`: 429 `DAILY_MAIL_LIMIT`를 만든다.
    - detail은 "오늘은 메일을 더 보낼 수 없습니다. 내일 다시 시도해 주세요."다.
    - `retryAt`은 다음 날 00:00 Asia/Seoul이다.
    - 종류마다 마지막으로 경고한 날짜를 메모리에 둔다. 그날 처음일 때만 `하루 메일 상한 도달: kind=… cap=…` WARN을 남긴다.
  - `SignupService.signup`·`resend`: 주소 한도를 통과한 뒤, 메일 이벤트 직전에 `tryConsume(SIGNUP)`를 부른다. false면 `limitReached`를 던진다. 트랜잭션이 되돌아간다.
  - `PasswordResetService.request`: 주소 한도 다음에 회원 여부로 나뉜다.
    - 회원 주소면 `tryConsume(RESET)`을 부른다.
    - 회원이 아닌 주소면 `exhausted(RESET)`를 본다.
    - 둘 다 걸리면 같은 `limitReached`다.
  - 끝나면 T009·T010을 통과시키고 멈춘다. 사용자 승인과 설명 체크를 기다린다.

## Phase 4: US2 IP 한도 (P1)

- [x] T012 [P] [US2] 테스트: `src/test/java/com/camgong/auth/IpRateLimiterTest.java`(단위, 고정 `Clock`)
  - 창
    - 한도 5에서 5번은 통과하고, 6번째는 429 `TOO_MANY_REQUESTS`다. `retryAt`은 창 시작 + 1시간이다.
    - 1시간 뒤에는 새 창이다.
  - 키
    - 키가 다르면 따로 센다.
    - IPv6는 /64가 같으면 같은 키이고, 다르면 다른 키다.
  - IP 읽기
    - `X-Forwarded-For: a, b`면 `b`다.
    - 헤더가 없으면 `getRemoteAddr()`다.
  - 정리: 지난 창을 지우면 맵이 빈다.
- [x] T013 [US2] 테스트: `src/test/java/com/camgong/auth/IpLimitIT.java`(T009와 같은 속성, 시작할 때 IP 맵을 비운다)
  - 같은 `X-Forwarded-For`로 6번 보낸다. 가입 신청, 재발송, 재설정 요청에 대학 메일이 아닌 주소의 400을 섞는다. 6번째가 429 `TOO_MANY_REQUESTS`다.
  - 다른 `X-Forwarded-For`는 202다.
  - `MutableClock`을 1시간 옮기면 같은 IP도 다시 받는다.
  - 테스트 출력(`OutputCaptureExtension`)에 쓴 IP 문자열이 한 번도 없다(FR-006).
- [x] T014 [US2] 구현: `src/main/java/com/camgong/auth/IpRateLimiter.java`(plan 결정 4)
  - `ConcurrentHashMap<String, Window(start, count)>`를 쓰고, 키마다 `compute`로 처리한다.
  - IP 읽기와 키 만들기(IPv4 그대로, IPv6 /64)를 같은 클래스에 둔다.
  - `@Scheduled`로 1시간마다 지난 창을 지운다.
  - `AuthController`의 `signup`, `resend`, `passwordReset`(요청) 첫 줄에서 `HttpServletRequest`로 확인한다.
  - IP는 로그와 예외 메시지에 넣지 않는다.

## Phase 5: US3 흔한 비밀번호 (P2)

- [x] T015 [P] [US3] 목록 파일 `src/main/resources/auth/common-passwords.txt`(plan 결정 7)
  - SecLists `Passwords/Common-Credentials/10k-most-common.txt`에서 8자 이상이고 72바이트 이하인 줄만 남긴다.
  - 빠져 있으면 다음을 더한다: `qwer1234`, `1q2w3e4r`, `1q2w3e4r5t`, `asdf1234`, `zxcv1234`, `abcd1234`, `a1234567`, `qwer1234!`, `1q2w3e4r!`
  - 맨 위 `#` 줄에 출처 URL, 받은 날짜, SecLists MIT 저작권 고지를 적는다.
- [x] T016 [US3] 테스트
  - `src/test/java/com/camgong/auth/PasswordRulesTest.java`(새 단위 테스트)
    - `passwordProblem`이 `password1`, `Password1`, `QWER1234`를 거부한다. 문구는 "너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요."다.
    - 목록에 없는 8자 이상 값은 통과한다.
    - 7자 값은 기존 8자 문구가 나온다(검사 순서).
  - `VerifyEmailIT`: 흔한 비밀번호면 400 `errors[password]`이고 토큰은 그대로다. 같은 토큰으로 다른 비밀번호를 넣으면 가입된다.
  - `PasswordResetIT`: 확인에 흔한 비밀번호를 넣으면 400 `errors[password]`이고 링크는 그대로다. 다시 하면 바뀐다.
  - 기존 회원(`seedLoginMember`, `password1`)이 로그인되는지는 `LoginLogoutIT`이 이미 본다. 지금도 통과하는지만 확인한다.
- [x] T017 [US3] 구현(plan 결정 6·7)
  - `src/main/java/com/camgong/auth/CommonPasswords.java`
    - 클래스를 처음 쓸 때 목록을 한 번 읽어 소문자 `Set`으로 둔다. `#` 줄과 빈 줄은 건너뛴다.
    - 파일이 없거나 비어 있으면 예외를 던져 앱이 뜨지 않게 한다.
  - `SignupService.passwordProblem`의 마지막 검사로 `CommonPasswords.contains(password.toLowerCase(Locale.ROOT))`를 더한다.
- [x] T018 [US3] 기존 테스트의 비밀번호를 맞춘다(plan 결정 8).
  - `src/test/java/com/camgong/support/AuthBodies.java` verify 기본값 `"password1"`을 목록에 없는 값(예: `"campus-pw-0417"`)으로 바꾼다.
  - 그 값으로 로그인하는 테스트와 재설정 확인 본문에서 목록에 걸리는 값을 바꾼다.
  - `seedLoginMember`처럼 해시를 직접 넣는 곳은 그대로 둔다.

## Phase 6: 백엔드 마무리

- [x] T019 전체 테스트를 돌린다. 특히 002 가입·로그인, 009 학교, 010 탈퇴, 011 재설정, 012 정리, 015 운영자, 016 약관이다. 결과 줄(tests, failures)을 보고한다. 관제탑 독립 실행: files=125 tests=749 failures=0(060e6dd). #51 머지 55eebea.

## Phase 7: 프론트

016 프론트가 머지된 뒤 main에서 `frontend/017-auth-abuse-guard` 브랜치로 한다. 백엔드 머지 전에는 목으로 한다.

- [x] T020 [P] [US1] `frontend/src/shared/lib/errorMessage.ts`에 `DAILY_MAIL_LIMIT`를 더한다.
  - 문구: "오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요."
  - `retryAt`이 있어도 남은 시간은 붙이지 않는다.
  - 테스트는 `errorMessage.test.ts`에 더한다.
- [x] T021 [US1] 목과 화면
  - `frontend/src/mocks/handlers/auth.ts`: 주소가 `daily-limit@snu.ac.kr`이면 signup·resend·password-reset이 429 `DAILY_MAIL_LIMIT`와 다음 날 0시 `retryAt`을 준다.
  - 가입 신청, 재발송, 재설정 요청 화면(`SignupPage.tsx`, `PasswordResetPage.tsx`)이 429를 `errorMessage`로 보여 주는지 확인한다. 아니면 그 화면만 고친다.
  - 화면 테스트: 세 경우 모두 위 문구가 보이고, 입력한 메일은 남는다.
- [x] T022 [US3] 목과 화면
  - 목 verify·password-reset/confirm은 `password1`(대소문자 무시)이면 400 `errors[password]`와 서버 문구를 준다.
  - 화면 테스트(가입 확인은 `frontend/src/features/auth/auth.test.tsx`, 재설정은 `frontend/src/pages/PasswordReset.test.tsx`)
    - 비밀번호 칸 아래에 그 문구가 나온다.
    - 이름과 동의 체크는 그대로다.
    - 다른 비밀번호로 다시 제출하면 된다.
- [x] T023 e2e. 실서버 36/36, 목 105(e4 보고). #49 머지 0ed8363.
  - 목 e2e: 바꿀 것이 없는지 확인한다. 목은 `password1`만 거부하고, 목 e2e는 `password1234`를 쓴다.
  - 실서버 e2e `frontend/tests/real/flow.spec.ts`, `password-reset.spec.ts`, `school.spec.ts`, `withdraw.spec.ts`
    - 가입·재설정에 쓰는 비밀번호(`password1234`, `new-password-1` 등)가 T015 목록에 있으면 바꾼다.
    - 017 백엔드 머지 뒤에 돌린다.
    - 실서버 e2e는 IP 하나로 요청을 많이 보낸다. 로컬 백엔드는 `CAMGONG_AUTH_IPHOURLYLIMIT`를 크게 줘서 띄운다. 그 방법을 실서버 e2e 안내(README 또는 스크립트)에 적는다.

## Phase 8: 열기 전

- [x] T024 015·016과 함께 배포하거나 그 뒤에 배포한다. 마이그레이션은 V6 → V7 → V8 순서다. 2026-12-14 02:35 0ed8363 이미지로 배포(015·016은 12-13에 먼저 배포, V8 적용, 70초 기동). 보안 헤더·번들 index-BFfAB7R_.js·시행일 12-13·mockServiceWorker.js 미배포 확인.
- [x] T025 배포 뒤 체크리스트 6절의 21번 요청을 확인한다(T005). 2026-12-14 02:44 관제탑이 실서버에 보냄: 20번 400, 21번째 429 `TOO_MANY_REQUESTS`, retryAt은 첫 요청 + 1시간.

## 의존 관계

- 관제탑: T001~T005는 017 구현 직전에 push한다. T006은 각 세션을 시작할 때 한다.
- 백엔드: 016 백엔드 머지 → T007·T008 → US1(T009 → T010 → T011, 승인) → US2(T012·T013 → T014) → US3(T015 → T016 → T017 → T018) → T019
  - US2와 US3은 US1 승인 뒤 어느 쪽을 먼저 해도 된다. 서로 다른 파일이다. 다만 `AuthController`·`SignupService`를 같이 건드리므로 한 브랜치에서 차례로 한다.
  - T012와 T015는 다른 파일이라 같이 해도 된다.
- 프론트: 016 프론트 머지 → T020 → T021 → T022 → T023
  - T020은 목과 상관없어 먼저 해도 된다.
  - T023의 실서버 e2e는 017 백엔드 머지 뒤에 한다.
- 열기 전: 015·016·017 머지 → T024 → T025

## 구현 전략

- 가장 중요한 것은 US1이다. 메일 계정 정지를 막는다. US1만 끝나도 열 수 있다.
- US2는 한 사람이 하루 상한을 혼자 다 쓰는 것을 늦춘다.
- US3은 대입 공격의 성공률을 낮춘다.
- 일정이 막히면 US3을 뒤로 미룬다(P2).

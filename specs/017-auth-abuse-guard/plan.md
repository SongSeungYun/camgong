# Implementation Plan: 가입·재설정 남용 막기 (메일 하루 상한, IP 한도, 흔한 비밀번호)

**Branch**: `017-auth-abuse-guard` | **Date**: 2026-12-09 | **Spec**: [spec.md](spec.md)

## Summary

세 가지를 더한다.
- **하루 메일 상한**: 가입 인증 메일 250통, 재설정 메일 50통을 따로 센다.
  - 집계는 DB 표 `mail_quota`에 날짜·종류마다 한 행이다. 조건부 UPSERT 한 문장으로 상한을 판정하고 수를 올린다. 기존 주소 한도(`refreshMailQuota`)와 같은 방식이다.
  - 넘으면 429 `DAILY_MAIL_LIMIT`이고, `retryAt`은 다음 날 0시(KST)다.
- **IP 한도**: 같은 IP에서 가입 신청, 재발송, 재설정 요청을 합쳐 1시간에 20번까지 받는다.
  - 집계는 메모리 맵에만 둔다. IP를 DB나 로그에 남기지 않는다.
  - IP는 Caddy가 넣은 `X-Forwarded-For`에서 읽는다.
  - 넘으면 기존과 같은 429 `TOO_MANY_REQUESTS`다.
- **흔한 비밀번호**: `passwordProblem`에 목록 검사를 더한다. 가입 확인과 재설정 확인이 같이 쓰는 곳이다.

015·016 백엔드와 프론트가 머지된 뒤 시작한다. 같은 파일(`SignupService`, `AuthController`, `mocks/handlers/auth.ts`)을 건드리기 때문이다.

## Technical Context

Java 21, Spring Boot 4.1.2, MySQL 8.4, React/Vite/TS.
- 마이그레이션은 Flyway V8이다(015 V6, 016 V7 다음).
- 기존 코드를 그대로 쓴다.
  - `ApiException.retryAt`: `retryAt` 본문과 `Retry-After` 헤더
  - 운영 DB URL의 `useAffectedRows=true`: 영향 행 0/1/2 판정. `CreateGuard`와 같은 전제다.
  - `SignupService.passwordProblem`: 가입 확인과 재설정 확인이 같이 쓰는 비밀번호 규칙
  - 프론트 `shared/lib/errorMessage.ts`: 코드별 문구표
- 새 라이브러리는 없다. 데이터 파일 하나(흔한 비밀번호 목록)를 더한다. 출처는 SecLists이고 MIT 라이선스다(결정 7).

## Constitution Check

- I. 범위 상한: MVP 밖이다.
  - 바로 전국 공개로 연다. 그러면 누구나 메일 계정을 정지시켜 가입과 재설정을 멈출 수 있다(보안 점검 M1). 010~016과 같은 이유다.
  - 로그인 IP 제한, CAPTCHA, 회원 여부 노출(L1), 보안 헤더(L2)는 뺐다(spec Assumptions).
  - 통과.
- II. 측정: 성능 주장이 없다. 해당 없음.
- III. 설명 가능: 아래 결정마다 대안과 이유를 적었다. 통과.
- IV. 핵심 로직 테스트: 의무 대상(정원 판정, 마감 확정, 동시 참여, 스케줄러)은 아니다.
  - 다만 하루 상한은 "동시에 와도 상한을 넘지 않는다"(spec US1-5)가 핵심이다. 그래서 동시 요청 통합 테스트를 두고 `(핵심 로직)`으로 표시한다.

## 결정 (research)

### 1. 하루 상한 = `mail_quota` 표, 조건부 UPSERT 한 문장 (FR-001~003)

- V8:
  ```sql
  CREATE TABLE mail_quota (
    day  DATE        NOT NULL,   -- 한국 시간 날짜
    kind VARCHAR(10) NOT NULL,   -- SIGNUP | RESET
    sent INT         NOT NULL,
    PRIMARY KEY (day, kind)
  );
  ```
- 판정과 증가를 한 문장으로 한다.
  ```sql
  INSERT INTO mail_quota (day, kind, sent) VALUES (:day, :kind, 1)
  ON DUPLICATE KEY UPDATE sent = IF(sent < :cap, sent + 1, sent)
  ```
  - 영향 행이 1(새 행)이나 2(증가)면 보낸다. 0(그대로)이면 상한이다.
  - 같은 행에 동시에 오면 InnoDB 행 잠금 뒤에 조건을 다시 본다. 그래서 상한을 넘지 않는다.
  - `refreshMailQuota`(주소 한도)와 `CreateGuard`가 이미 쓰는 모양이다.
- 서비스 트랜잭션 안에서 부른다. 뒤에서 예외가 나면 증가도 함께 되돌아간다.
- 개인정보가 없는 행이라 탈퇴·1년 정리(010·012)와 상관없다. 하루 2행씩 쌓이고(1년 730행) 지우지 않는다.
- 대안
  - 메모리 카운터: 서버를 다시 시작하면 0이 된다(FR-003 위반). 배포할 때마다 상한이 풀린다.
  - `pending_signup`·`password_reset`의 `last_sent_at`을 세기: 재발송하면 같은 행을 덮어써서 보낸 수가 남지 않는다. 정리 작업이 행을 지우기도 한다.
  - 메일 서비스 쪽 한도에만 맡기기: 그 한도에 닿을 때가 계정 정지 위험이 생기는 때다.

### 2. 확인 순서와 위치 (FR-001, FR-002, spec Edge Cases)

- 가입 신청과 재발송의 순서
  1. IP 한도(컨트롤러, 결정 4)
  2. 기존 검사(대학 메일, 이미 가입, 주소 한도)
  3. 하루 상한 증가. 트랜잭션의 마지막 쓰기다.
  4. 메일 이벤트
  - 3에서 걸리면 429를 던진다. 같은 트랜잭션의 새 신청 행과 주소 한도 갱신도 되돌아간다. 그래서 메일을 못 보낸 신청이 "보낸 것"으로 남지 않는다.
- 재설정 요청: 주소 한도 다음에 회원 여부에 따라 둘로 나뉜다.
  - 회원 주소: 하루 상한을 증가시킨다.
  - 회원이 아닌 주소: 메일이 나가지 않으니 증가시키지 않는다. 대신 그날 `sent >= cap`인지 읽기만 하고, 다 찼으면 같은 429를 준다. 그래서 상한에 닿은 뒤에는 회원이든 아니든 응답이 같다(011 노출 방지).
- 잠금 순서: `mail_quota` 행은 늘 마지막에 잡는다. 기존 `pending_signup`, `password_reset`, `member`의 잠금 순서에 순환이 생기지 않는다.
- 여러 한도에 함께 걸리면 먼저 확인한 쪽이 답한다(spec Edge Cases 그대로).
- 메일 전송은 커밋 뒤 리스너가 한다. 거기서 실패해도 이미 센 수는 되돌리지 않는다(spec: 더 세는 쪽이 안전).

### 3. 하루의 경계와 429 응답 (FR-001, FR-011)

- 날짜는 `LocalDate.ofInstant(Instant.now(clock), Asia/Seoul)`이다. 테스트는 기존처럼 `Clock`을 바꿔 날짜를 넘긴다.
- 429 `DAILY_MAIL_LIMIT`: detail은 "오늘은 메일을 더 보낼 수 없습니다. 내일 다시 시도해 주세요."다. `retryAt`은 다음 날 00:00 KST이고 `Retry-After`도 준다.
  - 가입 메일과 재설정 메일이 같은 코드를 쓴다. 화면 문구가 같기 때문이다.
- 새 코드를 두는 이유: 기존 `TOO_MANY_REQUESTS` 문구 "잠시 뒤에 다시 시도해 주세요(남은 시간)"로는 몇 시간 남았다고 나온다. 사람들이 몇 번이고 다시 해 볼 것이다. spec FR-011은 "오늘은 더 보낼 수 없다"는 뜻이 드러나야 한다고 정했다.
- 상한에 처음 걸릴 때 종류마다 하루 한 번 WARN을 남긴다(FR-007).
  - 문구: `하루 메일 상한 도달: kind=SIGNUP cap=250`
  - IP와 메일 주소는 넣지 않는다. 같은 날 다시 걸릴 때는 남기지 않아 로그가 넘치지 않는다.
  - 마지막으로 경고한 날짜를 종류마다 메모리에 둔다. 재시작 뒤에는 한 번 더 남을 수 있는데, 그래도 된다.

### 4. IP 한도 = 메모리 맵, 컨트롤러에서 확인 (FR-004~006)

- 대상은 `POST /api/auth/signup`, `/signup/resend`, `/password-reset` 셋이다. 컨트롤러 메서드 첫 줄에서 확인한다.
  - 본문 형식 검증(`@Valid`)에서 400으로 끝난 요청은 세지 않는다. 메일이 나갈 수 없는 요청이라 괜찮다.
- 창은 기존 주소 한도와 같은 모양이다. IP마다 `(windowStart, count)`를 둔다.
  - 창이 1시간 지났으면 `(now, 1)`로 다시 시작한다.
  - 창 안에서 20번이 안 됐으면 1을 더한다.
  - 20번이 찼으면 429 `TOO_MANY_REQUESTS`이고 `retryAt = windowStart + 1시간`이다.
  - `ConcurrentHashMap.compute`로 키마다 원자적으로 처리한다.
- 지난 창은 `@Scheduled`로 1시간마다 지운다. 그래서 맵은 최근 1시간에 온 IP 수만큼만 커진다.
- 키
  - IPv4는 주소 그대로 쓴다.
  - IPv6는 앞 64비트(/64)만 쓴다. 한 사람이 보통 /64 하나를 받아서, 주소를 바꿔 가며 한도를 피하거나 맵을 키우는 것을 막는다.
- 클라이언트 IP는 `X-Forwarded-For`의 마지막 값이다. 헤더가 없으면 `getRemoteAddr()`다(로컬 개발).
  - Caddy 2(2.5 이상)의 `reverse_proxy`는 믿는 프록시(`trusted_proxies`)가 아닌 곳에서 온 `X-Forwarded-*`를 버리고 실제 접속 IP로 다시 쓴다. Caddyfile에는 `trusted_proxies`가 없다. 그래서 요청자가 헤더를 넣어도 바뀌지 않는다(FR-005).
  - 백엔드 포트는 밖에 열려 있지 않다. `compose.yaml`의 `ports`는 web에만 있다. 그래서 Caddy를 건너뛸 수 없다.
- IP는 맵 키로만 쓴다. 로그, 예외 메시지, DB 어디에도 넣지 않는다(FR-006).
  - Caddyfile에 `log` 지시어가 없어서 Caddy도 접속 로그를 남기지 않는다.
    - (2026-12-23 재검수) 오류 로그(`http.log.error`)는 기본으로 켜져 있었다. 백엔드가 내려간 동안 502마다 IP·User-Agent·Referer(인증 토큰 포함)가 남았다. #53에서 Caddyfile 전역 `log default` 필터로 그 필드를 지우고 web·mysql 로그를 돌린다. 실서버 반영은 배포 때.
  - 처리방침 38행은 고치지 않는다.
- 서버를 다시 시작하면 집계가 사라진다(spec Edge Cases).
- 대안
  - `server.forward-headers-strategy=native`: IP뿐 아니라 `getScheme()`·`getServerName()`도 바뀐다. 그러면 `OriginCheckFilter.selfOrigin`과 HSTS 동작이 같이 바뀐다. 필요한 것보다 넓다.
  - Caddy `rate_limit`: 표준 이미지에 없다. 플러그인을 넣은 이미지를 따로 빌드해야 한다.
  - DB 표에 IP 저장: 처리방침을 고쳐야 하고, 정리 작업도 필요하다.
  - Bucket4j·Caffeine: 엔드포인트 셋에 맵 하나면 된다. 새 의존성을 둘 이유가 없다.

### 5. 설정 (FR-008)

- `camgong.auth.mail.signup-daily-cap: 250`, `camgong.auth.mail.reset-daily-cap: 50`은 `AuthProperties.Mail`에 더한다.
- `camgong.auth.ip-hourly-limit: 20`은 `AuthProperties`에 더한다.
- 운영에서는 환경변수로 덮어쓴다(Spring 관대한 바인딩, 예: `CAMGONG_AUTH_IPHOURLYLIMIT`). 기본값으로 둘 거라 `.env.example`에는 주석으로만 적는다.
- 테스트
  - `application-test.yml`의 `ip-hourly-limit`는 크게 둔다(10000). 기존 테스트는 한 JVM에서 `127.0.0.1`로 가입·재설정을 수백 번 보내기 때문이다.
  - 017 테스트는 같은 `@TestPropertySource`(가입 3, 재설정 2, IP 5)를 공유해서 컨텍스트를 하나만 늘린다. 테스트 DB 연결 한도는 d4739eb로 넉넉하다.
  - `IntegrationTestBase`의 정리에 `DELETE FROM mail_quota`를 더한다. IP 맵은 017 테스트가 시작할 때 비운다.

### 6. 흔한 비밀번호 검사 위치와 문구 (FR-009, FR-010)

- `passwordProblem`의 마지막 검사로 둔다. 순서는 비어 있음 → 8자 미만 → 72바이트 초과 → 흔한 비밀번호다.
  - 가입 확인과 재설정 확인이 이미 이 함수를 쓴다. 그래서 두 곳이 같이 바뀐다.
  - 본문 검증 단계라 토큰은 소진되지 않는다(002·011 그대로).
- 비교: `password.toLowerCase(Locale.ROOT)`가 목록에 있으면 거부한다. 목록도 소문자로 읽는다. 앞뒤 공백은 지우지 않는다(지금 규칙처럼 입력 그대로).
- 문구: `errors[password]` "너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요."
  - 다른 비밀번호 문구와 같은 말투다. 화면은 이 서버 문구를 그대로 보여준다(ui-api-map 3절의 필드 오류 규칙).
- 로그인은 검사하지 않는다. 기존 회원은 그대로 로그인한다.
- 대안
  - 강도 추정 라이브러리(zxcvbn 류): 새 의존성이 생기고, 왜 거부됐는지 사용자에게 설명하기 어렵다.
  - 유출 비밀번호 API(HIBP): 외부 호출이라 장애 지점이 하나 더 생기고, 처리방침의 제3자 제공·위탁을 검토해야 한다.
  - 프론트에서도 검사: 목록을 번들에 실어야 한다. 서버 오류가 같은 칸에 이미 나오므로 필요 없다.

### 7. 목록 파일

- 출처: SecLists `Passwords/Common-Credentials/10k-most-common.txt`(MIT).
  - 8자 이상이고 72바이트 이하인 줄만 남긴다.
  - 한국에서 흔한 자판 패턴이 빠져 있으면 더한다: `qwer1234`, `1q2w3e4r`, `1q2w3e4r5t`, `asdf1234`, `zxcv1234`, `abcd1234`, `a1234567`, `qwer1234!`, `1q2w3e4r!`
- 위치: `src/main/resources/auth/common-passwords.txt`
  - 맨 위 `#` 줄에 출처, 받은 날짜, MIT 저작권 고지를 적는다. 읽을 때 `#` 줄과 빈 줄은 건너뛴다.
- 클래스가 처음 쓰일 때 한 번 읽어 `Set<String>`에 둔다. 몇천 줄이라 메모리는 1MB 아래다.
- 파일이 없거나 비어 있으면 앱이 뜨지 않게 한다. 조용히 검사 없이 돌면 안 된다. 테스트가 "`password1`은 거부된다"로 이를 확인한다.

### 8. 기존 테스트와 e2e의 비밀번호

- `src/test/java/com/camgong/support/AuthBodies.java`의 verify 기본 비밀번호 `"password1"`은 목록에 있다. 목록에 없는 값으로 바꾼다(예: `"campus-pw-0417"`).
  - 이 값을 받아 로그인하는 테스트도 함께 맞춘다.
  - `seedLoginMember`처럼 해시를 DB에 직접 넣는 쪽은 검사를 거치지 않으므로 그대로 둔다.
- 재설정 확인 본문과 프론트 실서버 e2e(`frontend/tests/real/*.spec.ts`)의 비밀번호(`password1234` 등)가 목록에 있으면 바꾼다.
- 목 핸들러는 흔한 비밀번호를 하나만(`password1`) 흉내 낸다. 화면 테스트 하나가 서버 문구가 비밀번호 칸 아래 나오는지 확인한다.

### 9. 화면 (FR-011)

- `errorMessage.ts`에 `DAILY_MAIL_LIMIT`를 더한다. 문구는 "오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요."이고 남은 시간은 붙이지 않는다.
- 가입 신청, 재발송, 재설정 요청 화면은 이미 `errorMessage`로 429를 보여준다. 화면 코드는 바꾸지 않는다.
  - 구현할 때 세 화면이 모두 `errorMessage`를 거치는지 확인한다. 아니면 그 화면만 고친다.
- IP 한도는 기존 `TOO_MANY_REQUESTS` 문구 그대로다.
- 목은 특정 주소(예: `daily-limit@snu.ac.kr`)로 `DAILY_MAIL_LIMIT`을 흉내 낸다.

### 10. 문서 (관제탑)

- `specs/002-login-signup/contracts/auth-api.md`
  - signup·resend 오류 표에 `DAILY_MAIL_LIMIT`과 IP 한도 행을 더한다.
  - verify 오류 표에 흔한 비밀번호 문구를 더한다.
- `specs/011-password-reset/contracts/password-reset-api.md`: 요청과 확인 표를 같은 방식으로 고친다.
- `specs/008-frontend-web/contracts/ui-api-map.md` 3절: `DAILY_MAIL_LIMIT` 행을 더한다.
- `specs/002-login-signup/spec.md` Assumptions의 "대량 가입 신청 남용 방어는 MVP에서 다루지 않는다" 뒤에 "→ 017에서 추가"를 붙인다.
- `docs/deploy-checklist.md` 6절(배포 뒤 확인): 대학 메일이 아닌 주소로 가입 신청을 21번 보내 21번째가 429인지 본다. 400으로 끝나는 요청이라 메일은 나가지 않는다.
- 처리방침은 고치지 않는다(결정 4).
- 위 문서는 017 구현을 시작하기 직전에 push한다. main의 문서 대조 테스트는 `docs/*.md`만 읽으니, 위 계약 변경으로 깨지지 않는다.

## 검증

1. 가입 메일 상한(테스트 설정 3): 서로 다른 주소로 4번 신청한다. 3번은 202이고, 4번째는 429 `DAILY_MAIL_LIMIT`이며 `retryAt`이 다음 날 00:00+09:00이다. 메일 이벤트는 3번이고, 4번째 주소의 `pending_signup` 행은 없다.
2. 재발송도 같은 상한에 든다. 상한이 찬 뒤 재발송하면 같은 429이고, 그 주소의 `sent_count`는 그대로다.
3. 날짜를 넘긴다(`Clock`을 KST 0시 뒤로 옮김). 다시 202다.
4. 재설정(테스트 설정 2)
   - 가입 메일 상한이 찬 날에도 회원 주소의 재설정은 202이고 메일이 나간다.
   - 재설정 몫이 다 찬 뒤에는 회원 주소와 회원이 아닌 주소가 둘 다 같은 429다.
   - 회원이 아닌 주소의 요청은 `mail_quota`를 늘리지 않는다.
5. 동시성 `(핵심 로직)`: 상한 3, 서로 다른 주소 20개로 동시에 신청한다. 정확히 3개만 202이고, `mail_quota.sent = 3`이다. 세 동시성 방식과 상관없는 코드라 한 번만 돌린다.
6. IP 한도(테스트 설정 5)
   - 같은 `X-Forwarded-For`로 6번 보내면 6번째가 429 `TOO_MANY_REQUESTS`다. 이때 400 요청도 센다.
   - 다른 값으로 보내면 202다.
   - 1시간 뒤(`Clock`)에는 다시 받는다.
   - IPv6는 /64가 같으면 같이 센다.
7. 흔한 비밀번호
   - 가입 확인에 `Password1`(대소문자만 다름)을 넣으면 400 `errors[password]`이고 토큰은 그대로다. 같은 토큰으로 다른 비밀번호를 넣으면 가입된다.
   - 재설정 확인도 같다.
   - 기존 회원(`seedLoginMember`, `password1`)은 로그인된다.
8. 로그에 IP가 남지 않는다. 6의 테스트 출력에서 쓴 IP 문자열을 찾아도 나오지 않는다. 출력 캡처로 확인한다.
9. 회귀: 백엔드 전체 테스트와 프론트 `npm test`, 목 e2e를 돌린다. 실서버 e2e는 017 백엔드 머지 뒤에 한다.
10. 배포 뒤: 체크리스트 6절의 21번 요청 확인을 한다.

# API Contract: 가입·로그인·로그아웃

> 초안: 추천안 기준(2026-10-26 확정, [research.md](../research.md) 결정 1·3·7·9). 2026-10-28 변경 B2(안 2, 결정 13): 신청은 이메일만, 이름·비밀번호·동의는 `verify`에서 받는다. 오류 코드 이름은 오류 코드 표 정리(cross-check-2 Y3) 때 확정한다.
>
> 이후 변경: 학교 범위는 [009 school-api.md](../../009-school-scope/contracts/school-api.md), 탈퇴는 [010 withdraw-api.md](../../010-withdraw/contracts/withdraw-api.md), 학교 이름(`member.schoolName`)은 [018 school-name-change.md](../../018-school-name/contracts/school-name-change.md)가 기준이다. 비밀번호 재설정은 [011 password-reset-api.md](../../011-password-reset/contracts/password-reset-api.md), 막힌 회원의 로그인 403 `ACCOUNT_BLOCKED`와 `member.operator`는 [015 operator-api.md](../../015-operator-actions/contracts/operator-api.md)의 "다른 계약에 미치는 영향", 이용약관 동의는 [016 verify-change.md](../../016-terms/contracts/verify-change.md), 하루 메일 상한·IP 한도·흔한 비밀번호는 [017 abuse-guard-change.md](../../017-auth-abuse-guard/contracts/abuse-guard-change.md)가 기준이다. 아래에는 바뀐 응답·오류만 옮겨 적었다.

기본 경로 `/api/auth`. 요청·응답은 JSON. 오류 본문은 001과 같은 `ProblemDetail` + `errors[]`. 인증은 쿠키 `camgong_session`(`HttpOnly`, `SameSite=Lax`, 운영에서 `Secure`)이며 이 기능이 적용되면 `X-Member-Id` 헤더는 어떤 요청도 인증하지 않는다(FR-014).

## POST /api/auth/signup — 가입 신청

본문

| 필드 | 규칙 |
|------|------|
| `email` | 필수, 이메일 형식, 대학 메일 도메인(`ac.kr` 또는 운영자 추가 목록, 009)(앞뒤 공백·대소문자 무시) |

본문은 `{ "email": "student@school.ac.kr" }` 하나다. 비밀번호·표시 이름·동의는 신청에서 받지 않는다(받으면 남이 먼저 내 이메일로 신청해 비밀번호를 정해 둘 수 있다).

**성공** `202 Accepted` — 인증 메일 발송을 요청했다. 이 시점에는 로그인할 수 없다.

```json
{ "email": "student@school.ac.kr", "resendAvailableAt": "2026-10-27T10:01:00+09:00" }
```

같은 인증 전 이메일로 다시 제출하면 토큰과 발송 한도만 갱신되고 새 메일이 발송된다(한도 안에서, 옛 토큰은 무효). 신청에 다른 값이 없으므로 유지·덮어쓰기 문제가 없다.

| 상태 | title | 조건 |
|------|-------|------|
| 400 | | 이메일 형식·필수 오류, 허용되지 않은 도메인 (`errors`에 필드). 대학 메일이 아니면 `errors[email]` "대학 메일로만 가입할 수 있습니다."(009) |
| 409 | `ALREADY_REGISTERED` | 이미 인증을 마친 이메일 |
| 429 | `TOO_MANY_REQUESTS` | 메일 한도(1분 간격, 24시간 5회). `Retry-After` 헤더와 `retryAt` 본문 속성 |
| 429 | `TOO_MANY_REQUESTS` | (017) 같은 IP에서 가입 신청·재발송·재설정 요청이 합쳐 1시간에 20번을 넘음. `retryAt`은 그 IP의 창이 시작된 시각 + 1시간. 본문 형식 검증을 통과한 요청은 결과(400·409·404·429)와 관계없이 센다. 다른 검사보다 먼저 본다 |
| 429 | `DAILY_MAIL_LIMIT` | (017) 오늘(KST) 보낸 가입 인증 메일이 하루 상한(기본 250통, 재설정 메일과 따로 센다)에 닿음. `retryAt`은 다음 날 00:00+09:00이고 `Retry-After`를 함께 준다. detail "오늘은 메일을 더 보낼 수 없습니다. 내일 다시 시도해 주세요." 다른 검사를 모두 통과한 뒤 마지막에 본다. 새 신청 행과 주소 한도 갱신은 남지 않아 다음 날 같은 주소로 다시 신청할 수 있다 |

017의 확인 순서와 IP 읽는 법은 `specs/017-auth-abuse-guard/contracts/abuse-guard-change.md`에 있다.

표시 이름은 신청에 없으므로 이름 충돌은 인증 시점에만 판정한다(FR-003).

## POST /api/auth/signup/resend — 인증 메일 재발송

본문 `{ "email": "..." }`. **성공** `202 Accepted`(위와 같은 응답). 실패는 `429 TOO_MANY_REQUESTS`(한도), `404`(신청 내역 없음 — 이미 인증을 마쳤거나 처음부터 없음은 같은 응답으로 숨긴다), `400`(형식). 017의 IP 한도 `429 TOO_MANY_REQUESTS`와 하루 상한 `429 DAILY_MAIL_LIMIT`도 신청과 같다. 하루 상한에 걸리면 그 주소의 발송 횟수는 그대로다.

## POST /api/auth/verify — 인증 링크 확인

메일의 링크는 프론트의 화면 주소(`/verify?token=…`)다. 화면이 열리면 이름·비밀번호·동의 입력 폼을 보여주고, 사용자의 제출 동작에만 이 `POST`를 보낸다(메일 스캐너가 `GET`으로 소진하지 못하게 하려는 설계).

본문 (전부 필수)

```json
{ "token": "...", "displayName": "홍길동", "password": "...", "consent": true, "consentVersion": "2026-10-28", "termsConsent": true, "termsVersion": "v1" }
```

| 필드 | 규칙 |
|------|------|
| `token` | 필수, 메일 링크의 토큰 |
| `displayName` | 필수, 앞뒤 공백(전각·줄바꿈 없는 공백 등 유니코드 공백 포함)을 지운 뒤 2~20자(유니코드 글자 기준, 이모지 1개 = 1자), 공백만 불가, 보이지 않는 글자(폭 없는 공백 등 서식 문자, 탭·개행 등 제어 문자, 한글 채움 문자, 점자 빈칸) 불가 |
| `password` | 필수, 8자 이상, UTF-8 72바이트 이하, 흔한 비밀번호 목록에 없음(017) |
| `consent` | 필수, `true`여야 한다 |
| `consentVersion` | 필수, 안내문 버전 |
| `termsConsent` | 필수, `true`여야 한다. 개인정보 동의(`consent`)와 따로 받는다(016) |
| `termsVersion` | 필수, 화면이 보여 준 이용약관 버전, 1~20자. 서버는 지금 약관과 같은지 보지 않는다(016) |

처리 순서(단, JSON 형식·타입이 틀린 본문 — 예: `password`가 객체, `consent`가 배열 — 은 토큰을 보기 전에 역직렬화 단계에서 `400`이 된다. 단 문자열 `"true"`/`"false"`는 불리언으로 받아들여진다(2026-11-05 실서버 확인, `consent: "true"` → 통과). 필드 누락·값 규칙 위반만 아래 순서를 따른다): ① 토큰 조회(400 `INVALID_TOKEN` / 409 `TOKEN_USED` / 410 `TOKEN_EXPIRED`) → ② 본문 검증 오류면 `400` + `errors[]`이고 **토큰은 소진되지 않는다**(고쳐서 다시 제출) → ③ `used_at` 조건부 `UPDATE`로 선점 → ④ `member` INSERT(비밀번호는 BCrypt 해시, 동의 시각·안내문 버전·이용약관 버전(`terms_version`, 016)도 `member`에 기록). ⑤ 이름 충돌 `409 DISPLAY_NAME_TAKEN`, 이메일 충돌 `409 ALREADY_REGISTERED`이면 같은 트랜잭션 롤백으로 토큰이 유효한 채로 남는다. 비밀번호는 응답·로그·오류 본문 어디에도 나오지 않는다.

**성공** `200 OK` + `Set-Cookie` — 가입이 완료되고 로그인된 상태다.

```json
{ "member": { "id": 12, "displayName": "홍길동", "school": "snu.ac.kr", "schoolName": "서울대" } }
```

`school`은 회원의 학교 키다. 가입을 마칠 때 메일 도메인으로 정해지고 바뀌지 않는다(009).

`schoolName`(`string | null`)은 그 키의 표시 이름이다(줄임 이름, 없으면 정식 이름). 학교 목록에 없는 키면 `null`이고, 필드는 늘 있다. 저장하지 않고 응답을 만들 때 찾는다(018).

| 상태 | title | 조건 |
|------|-------|------|
| 400 | | 본문 검증 오류(표시 이름 2~20자·공백만 불가·보이지 않는 글자 불가, 비밀번호 8자 이상·72바이트 이하, 동의 `true`가 아님, 필수 누락). `errors[]`에 필드. 토큰은 소진되지 않는다 |
| 400 | | 이용약관 동의가 `true`가 아니거나 없음. `errors[termsConsent]` "이용약관에 동의해야 합니다."(016). 개인정보 동의도 빠지면 `errors[consent]`와 함께 나온다. 토큰은 소진되지 않는다 |
| 400 | | 흔한 비밀번호 목록에 있음(대소문자 무시, 017). `errors[password]` "너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요." 비밀번호 검사 순서는 비어 있음 → 8자 미만 → 72바이트 초과 → 흔한 비밀번호이고 하나만 나온다. 토큰은 소진되지 않는다 |
| 400 | | 이용약관 버전이 없거나, 공백뿐이거나, 20자를 넘음. `errors[termsVersion]` "이용약관 버전이 필요합니다."(016). 토큰은 소진되지 않는다 |
| 400 | | 예약어 표시 이름 "탈퇴한 회원"(공백·보이지 않는 글자·결합 표시를 지우면 같아지는 이름 포함, 판정 규칙은 010). `errors[displayName]` "쓸 수 없는 이름입니다."(010). 토큰은 소진되지 않는다 |
| 400 | | 신청 뒤 운영자가 추가 목록에서 그 도메인을 뺌. `errors[token]` "이 메일로는 더 이상 가입할 수 없습니다."(009). 토큰 조회 다음, 본문 검증 전에 판정하고 토큰은 소진되지 않는다 |
| 409 | `DISPLAY_NAME_TAKEN` | 인증 시점에 이름이 이미 쓰이고 있음. 토큰은 유효한 채로 남고 `displayName`을 바꿔 다시 `POST`하면 가입이 완료된다 |
| 409 | `ALREADY_REGISTERED` | 그 사이 같은 이메일이 이미 `member`에 있음(드문 경합). 롤백되어 토큰은 유효한 채로 남는다 |
| 410 | `TOKEN_EXPIRED` | 24시간이 지남 |
| 409 | `TOKEN_USED` | 이미 사용된 링크 |
| 400 | `INVALID_TOKEN` | 알 수 없는 토큰 |

## POST /api/auth/login — 로그인

본문 `{ "email": "...", "password": "..." }`

**성공** `200 OK` + `Set-Cookie`, 본문은 verify와 같은 `{ "member": { ... } }`.

| 상태 | title | 조건 |
|------|-------|------|
| 401 | `INVALID_CREDENTIALS` | 정보가 틀림 (이메일 또는 비밀번호 어느 쪽인지, 계정이 있는지 알려주지 않음) |
| (없음) | | 인증을 마치지 않은 계정은 가입 신청만 있는 상태이므로 `member`에 없다 → 존재하지 않는 계정과 **똑같이 `401 INVALID_CREDENTIALS`**로 답한다(tasks 표 b, 2026-10-27 사용자 확인 대기). `EMAIL_NOT_VERIFIED`는 쓰지 않는다. "인증이 필요하면 가입 때 받은 메일을 확인하라"는 안내는 프론트 로그인 화면의 고정 문구. 탈퇴한 계정도 없는 계정과 똑같이 `401 INVALID_CREDENTIALS`다(010) |
| 429 | `LOGIN_LOCKED` | 연속 5회 실패. `Retry-After`와 `retryAt` 포함. 없는 이메일도 같은 규칙으로 잠긴다 |

## POST /api/auth/logout — 로그아웃

본문 없음. **성공** `204 No Content`, 쿠키 삭제, 서버 세션 즉시 폐기. 다른 기기의 세션은 유지된다. 로그인하지 않았어도 `204`(멱등).

## GET /api/auth/me — 현재 회원

**성공** `200 OK` `{ "member": { "id": 12, "displayName": "홍길동", "school": "snu.ac.kr", "schoolName": "서울대" } }`. 로그인하지 않았으면 `401 UNAUTHENTICATED`. 프론트가 시작할 때 로그인 여부를 아는 용도다.

## POST /api/auth/withdraw — 탈퇴

010에서 더했다. 본문·응답·오류는 [010 withdraw-api.md](../../010-withdraw/contracts/withdraw-api.md)를 따른다.

## CSRF 방어 (2026-10-27 확정)

세션 쿠키는 `SameSite=Lax`이고 프론트와 API는 같은 출처로 배포한다. 상태를 바꾸는 요청(`POST`/`PUT`/`DELETE`)은 서버가 `Origin` 헤더(없으면 `Referer`)가 같은 출처인지 확인하고, 다르면 `403`으로 거부한다. 요청 본문은 `application/json`만 받는다. 별도 CSRF 토큰 헤더는 쓰지 않으므로 프론트는 추가로 보낼 것이 없다. 다른 출처(프론트와 API를 도메인으로 분리)로 배포하게 되면 이 결정을 다시 연다.

## 보호된 모든 엔드포인트

로그인이 필요한 엔드포인트(공구 상세, 개설, 수정, 취소, 참여, 수량 변경, 참여 취소, 내 활동, 알림, 체크표, 탈퇴)는 세션이 없거나 만료되면 `401 UNAUTHENTICATED`를 돌려주고, 프론트가 로그인 화면으로 보낸다. 탈퇴한 회원의 세션도 없는 세션과 같다(010). 공구 목록(`GET /api/groupbuys`)과 학교 검색(`GET /api/schools`)은 공개다. 목록은 세션이 있으면 회원의 학교로 거른다(009).

다른 회원에게 보이는 회원 정보는 `displayName`뿐이다. 이메일과 비밀번호는 어떤 응답에도 없다.

## 설정

| 키 | 기본값 | 뜻 |
|----|--------|-----|
| `camgong.auth.extra-school-domains` | 빈 값 (`EXTRA_SCHOOL_DOMAINS`) | 018부터는 저장소 목록(`school-overrides.tsv`)에 묶음을 더할 때만 쓰고, 겹치면 기동이 실패한다. 형식 `키=도메인,도메인;키=도메인`. `ac.kr` 메일은 설정 없이 받는다. 옛 `allowed-email-domains`를 대신한다(009) |
| `camgong.auth.session-ttl` | `14d` | 슬라이딩 유지 기간 |
| `camgong.auth.session-touch-interval` | `10m` | `last_used_at` 갱신 최소 간격 |
| `camgong.auth.verify-token-ttl` | `24h` | 인증 링크 유효 시간 |
| `camgong.auth.mail.resend-interval` / `daily-limit` | `1m` / `5` | 메일 한도 |
| `camgong.auth.login.max-failures` / `lock-duration` | `5` / `15m` | 로그인 잠금 |
| `camgong.auth.mail.signup-daily-cap` / `reset-daily-cap` | `250` / `50` | 하루(KST) 가입 인증 메일·재설정 메일 상한(017) |
| `camgong.auth.ip-hourly-limit` | `20` | 같은 IP의 가입 신청·재발송·재설정 요청 1시간 한도(017) |
| `camgong.mail.*` | (환경변수) | SMTP 접속 정보. 저장소에 넣지 않는다 |

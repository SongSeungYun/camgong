# API Contract 변경: 가입 확인에 이용약관 동의 (016)

`specs/002-login-signup/contracts/auth-api.md`의 `POST /api/auth/verify`에서 바뀌는 것만 적는다. 나머지(처리 순서, 토큰 오류, 이름·이메일 충돌, 성공 응답)는 그대로다.

## POST /api/auth/verify

본문 (전부 필수)

```json
{ "token": "...", "displayName": "홍길동", "password": "...", "consent": true, "consentVersion": "v1", "termsConsent": true, "termsVersion": "v1" }
```

| 필드 | 규칙 |
|------|------|
| `termsConsent` | 필수, `true`여야 한다. 개인정보 동의(`consent`)와 따로 받는다 |
| `termsVersion` | 필수, 화면이 보여 준 이용약관 버전, 1~20자. 서버는 지금 약관과 같은지 보지 않는다 |

- 검증 위치와 효과는 `consent`·`consentVersion`과 같다. 처리 순서 ②의 본문 검증에서 걸린다. 400 + `errors[]`이고 **토큰은 소진되지 않는다**.
- 성공하면 `member`에 `termsVersion`을 기록한다. 약관 동의 시각은 개인정보 동의 시각과 같다(같은 요청).
- 응답 본문(`member`)은 바뀌지 않는다.

| 상태 | title | 조건 |
|------|-------|------|
| 400 | | `termsConsent`가 `true`가 아니거나 없음. `errors[termsConsent]` "이용약관에 동의해야 합니다." |
| 400 | | `termsVersion`이 없거나, 공백뿐이거나, 20자를 넘음. `errors[termsVersion]` "이용약관 버전이 필요합니다." |

## 화면 (008 ui-api-map에 반영)

- 새 주소 `/terms`: 로그인 없이 열린다. `docs/terms-v1.md` 본문을 그대로 보여준다. API 호출이 없다.
- 모든 화면 아래에 "이용약관" 링크가 생긴다. 처리방침 링크 앞에 둔다.
- `/verify`
  - 개인정보 동의 아래에 "이용약관에 동의해요.(필수)" 체크박스를 둔다.
  - 그 옆에 "이용약관 보기"(새 창) 링크를 둔다.
  - `errors[termsConsent]`는 그 체크박스 아래에 보인다.

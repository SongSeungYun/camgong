# API Contract: 운영자 기능

모든 운영 API에 공통으로 적용된다.
- **인증**: 필요(세션). 운영자(`OPERATOR_EMAIL`의 회원)만 쓸 수 있다.
- Origin 검사 대상이다(002 CSRF 규칙).
- 성공하면 본문 없이 `204 No Content`를 준다.
- 이미 그 상태면(이미 내림, 이미 막힘, 막혀 있지 않음) 아무것도 바꾸지 않고 204를 준다. 운영 기록과 알림도 남기지 않는다.

공통 오류:

| 상태 | title | 조건 |
|------|-------|------|
| 401 | `UNAUTHENTICATED` | 세션 없음·만료 |
| 403 | `OPERATOR_ONLY` | 운영자가 아님. 운영자 설정이 비어 있을 때도 같다 |
| 403 | `FORBIDDEN_ORIGIN` | 002 Origin 검사 |

## POST /api/operator/groupbuys/{id}/remove — 공구 내리기

학교와 상태에 상관없이 그 공구를 `REMOVED`로 바꾼다.
- 모집 중이었으면 끝난 날(`ended_at`)을 지금으로 기록한다.
- 취소된 공구가 아니면, 참여 행이 있는 모든 회원(개설자 포함, 탈퇴 회원 제외)에게 `GROUPBUY_REMOVED` 알림을 한 번 보낸다.

| 상태 | title | 조건 |
|------|-------|------|
| 400 | `Bad Request` | `id`가 정수가 아님 |
| 404 | `Not Found` | 그런 공구가 없음(0·음수 `id`, 1년 정리로 지워진 것 포함) |

## POST /api/operator/groupbuys/{id}/organizer/block — 개설자 막기

그 공구의 개설자를 막는다.
- 개설자의 모든 세션이 끝난다.
- 개설자가 연 모집 중(마감 확정 대기 포함) 공구를 모두 내린다. 공구마다 위의 내리기와 같고, 알림과 기록도 같다.

| 상태 | title | 조건 |
|------|-------|------|
| 400 | `Bad Request` | `id`가 정수가 아님 |
| 404 | `Not Found` | 그런 공구가 없음(0·음수 `id` 포함) |
| 409 | `CANNOT_BLOCK_SELF` | 개설자가 운영자 자신 |
| 409 | `ORGANIZER_WITHDRAWN` | 개설자가 탈퇴함 |

## POST /api/operator/groupbuys/{id}/organizer/unblock — 개설자 풀기

그 공구의 개설자를 푼다. 막을 때 내린 공구는 그대로 남는다. 탈퇴한 개설자는 막혀 있지 않으므로 204다(막힌 회원은 풀린 뒤에만 탈퇴할 수 있다).

| 상태 | title | 조건 |
|------|-------|------|
| 400 | `Bad Request` | `id`가 정수가 아님 |
| 404 | `Not Found` | 그런 공구가 없음(0·음수 `id` 포함) |

## POST /api/operator/members/unblock — 이메일로 회원 풀기

본문:

```json
{ "email": "student@example.ac.kr" }
```

- 이메일은 002 로그인과 같은 정규화(`Keys.normalize`)로 찾는다.

| 상태 | title | 조건 |
|------|-------|------|
| 400 | `Bad Request` | `email` 누락·빈 값 (`errors`에 `email`) |
| 404 | `MEMBER_NOT_FOUND` | 그 이메일로 가입한 회원이 없음(탈퇴 회원 포함) |

## 다른 계약에 미치는 영향

- **002 로그인·회원 정보**:
  - `POST /api/auth/login`: 비밀번호가 맞았지만 막힌 회원이면 `403 ACCOUNT_BLOCKED`를 주고 세션을 만들지 않는다. detail은 "이용이 제한된 계정입니다."다. 비밀번호가 틀리면 지금과 같은 `401 INVALID_CREDENTIALS`다.
  - 막힌 회원의 세션은 다음 요청부터 없는 세션(401 `UNAUTHENTICATED`)이다.
  - `MemberView`(`/api/auth/me`, 로그인, 가입 확인 응답)에 `operator: boolean`을 더한다.
- **003 상세** `GET /api/groupbuys/{id}`:
  - 요청자가 운영자면 학교와 상관없이 취소되거나 내린 공구도 200을 준다.
  - 운영자에게는 `openChatUrl`을 늘 준다. 참여자 명단은 지금처럼 개설자에게만 준다.
  - `status`(표시 상태)에 `CANCELLED`와 `REMOVED`가 더해진다. 이 둘은 운영자에게만 나온다.
  - 새 필드 `organizerStatus`: 운영자에게만 `"ACTIVE" | "BLOCKED" | "WITHDRAWN"`이고, 그 밖에는 `null`이다.
  - 운영자가 아니면 내린 공구는 취소된 공구와 똑같이 404다.
- **003 목록·검색·학교 검색·내 활동**: 내린 공구는 취소된 공구처럼 빠진다. 목록의 `status` 파라미터는 `CANCELLED`·`REMOVED`를 받지 않는다(지금과 같은 400 `errors[status]`).
- **001·004·006 쓰기**: 내린 공구의 수정·취소·참여·수량 변경·참여 취소·체크는 취소된 공구와 같은 404다.
- **007 알림**: 타입 `GROUPBUY_REMOVED`를 더한다. `linkable`은 `false`이고, `groupBuyTitle`은 내린 시점의 제목이다.

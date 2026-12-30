# UI ↔ API 매핑

> 추천안 기준(2026-10-27 확정, [research.md](../research.md)). 서버 계약이 기준이고, 이 표는 화면이 어떤 엔드포인트를 어떻게 쓰고 오류를 어떤 말로 바꾸는지의 기준표다. MSW 핸들러와 화면 테스트는 이 표와 대조한다. 계약이 바뀌면 이 문서를 같이 고친다.

## 1. 화면 → 엔드포인트

| 화면 | 주소(앱 라우트) | 호출 | 인증 | 계약 |
|------|------------------|------|------|------|
| S03 목록 | `/` | `GET /api/groupbuys?status&category&q&sort&school&cursor&size`. `school`은 비로그인일 때만 보낸다(로그인하면 서버가 무시하고 회원 학교로 거른다). 비로그인은 학교 검색 `GET /api/schools?q`(자동완성)로 후보를 골라 `school`을 정하고 주소 쿼리에도 남긴다. 카드의 `school`은 비로그인일 때만 "학교 · snu.ac.kr"로 보인다. 로그인하면 학교 검색을 숨긴다(학교는 헤더 칩이 보여 주고 제목은 "공구 목록" 그대로) | 불필요(세션이 있으면 서버가 쓴다) | 003, 009 |
| S01 가입 | `/signup` | `POST /api/auth/signup` `{ email }`, `POST /api/auth/signup/resend` (이메일만 받는다, 변경 B2) | 불필요 | 002 |
| 인증 확인 | `/verify?token=…` | `POST /api/auth/verify` `{ token, displayName, password, consent, consentVersion, termsConsent, termsVersion }` (화면이 열리면 이름·비밀번호·두 동의 폼을 보여주고 제출 버튼으로만 전송. 이용약관 동의는 개인정보 동의 아래에 따로 두고 "이용약관 보기"(새 창, `/terms`) 링크를 곁에 둔다) | 불필요 | 002, 016 |
| S02 로그인 | `/login` | `POST /api/auth/login`, `POST /api/auth/logout`, 시작 시 `GET /api/auth/me`. "비밀번호를 잊었어요" 링크로 재설정 요청 화면 | — | 002 |
| 재설정 요청 | `/password-reset` | `POST /api/auth/password-reset` `{ email }`. 가입 여부와 상관없이 같은 안내 | 불필요 | 011 |
| 재설정 확인 | `/password-reset/confirm?token=…` | `POST /api/auth/password-reset/confirm` `{ token, password }`. 성공하면 로그인 화면으로 | 불필요 | 011 |
| S04 상세 | `/groupbuys/:id` | `GET /api/groupbuys/{id}`. 운영자(`me.operator`)면 맨 아래 운영자 카드에서 `POST /api/operator/groupbuys/{id}/remove`, `…/organizer/block`, `…/organizer/unblock`. 버튼은 `status`(`REMOVED`가 아니면 내리기)와 `organizerStatus`(`ACTIVE`면 막기, `BLOCKED`면 풀기, 내 공구면 둘 다 없음)로 고른다 | 필수 | 003, 006 확장, 015 |
| S05 개설 | `/groupbuys/new` | `POST /api/groupbuys` | 필수 | 001 |
| S06 수정 | `/groupbuys/:id/edit` | `GET /api/groupbuys/{id}`, `PUT /api/groupbuys/{id}`, `POST /api/groupbuys/{id}/cancel` | 필수(개설자) | 001 |
| S07 참여 | 상세 안 시트/폼 | `POST /api/groupbuys/{id}/participations`, `PUT …/participations/me`, `DELETE …/participations/me` | 필수 | 004 |
| S08 내 활동 | `/me` | `GET /api/me/groupbuys?role=organizer|participant&cursor&size`. 아래 탈퇴 영역과 확인 대화상자에서 `POST /api/auth/withdraw` `{ password }`. 운영자면 회원 풀기 칸에서 `POST /api/operator/members/unblock` `{ email }` | 필수 | 003, 010, 015 |
| S09 체크표 | `/groupbuys/:id/check` | `GET …/check-sheet?filter`, `PUT …/participations/{memberId}/payment`, `PUT …/receipt` | 필수(개설자) | 006 |
| S10 알림함 | `/notifications` | `GET /api/notifications`, `PUT /api/notifications/{id}/read`; 헤더 배지 `GET /api/notifications/unread-count`. `GROUPBUY_REMOVED`(015)는 "운영자가 「{제목}」 공구를 내렸어요. 문의는 {보호책임자 메일}로 보내 주세요."이고 링크가 없다(`linkable=false`) | 필수 | 007, 015 |
| 이용약관·처리방침 | `/terms`, `/privacy` | 없음(본문은 `docs/terms-v1.md`, `docs/privacy-policy-v1.md`를 그대로 보여준다) | 불필요 | 012, 016 |

모든 화면 아래에 "이용약관"(`/terms`)과 "개인정보 처리방침"(`/privacy`) 링크를 둔다. 이용약관이 앞이고 보통 글씨다. 처리방침은 지금처럼 굵고 크게 둔다(016).

비로그인으로 보호 라우트를 열면 로그인(`/login`)으로 보내고 로그인 뒤에는 항상 `/`로 간다(FR-002). 존재하지 않는 앱 라우트는 찾을 수 없음 화면으로 간다.

## 2. 요청 공통

- 모든 요청에 쿠키를 포함한다(`credentials: 'include'`). `X-Member-Id`는 보내지 않는다.
- CSRF: 별도 토큰 헤더 없음(002 계약: `SameSite=Lax` + 서버 `Origin` 검증, 같은 출처 배포). 본문은 `application/json`으로만 보낸다. `Origin` 때문에 거부(403)되면 일반 오류로 취급한다.
- 시각은 오프셋 포함 ISO-8601로 보낸다(`2026-11-01T18:00:00+09:00`).

## 3. 오류 → 안내 문구 (FR-005, FR-006, FR-028)

문구는 초안이며 구현 때 다듬는다. 서버의 `detail`은 노출하지 않는다.

| 상태 | 코드(`title`) / `reason` | 화면 동작·문구 |
|------|---------------------------|----------------|
| 400 | (필드 오류 `errors[]`) | 해당 폼 필드 옆에 모두 표시. 매핑 안 되는 것은 폼 상단. 입력값 유지. 인증 화면의 본문 오류는 토큰을 소진하지 않으므로 고쳐서 다시 제출할 수 있다 |
| 401 | `UNAUTHENTICATED` / (없음) | 세션 비우고 로그인으로. "로그인이 필요해요. 입력하던 내용은 저장되지 않아요." (폼에서 발생한 경우) |
| 401 | `INVALID_CREDENTIALS` | "이메일 또는 비밀번호가 맞지 않아요." (어느 쪽인지 알리지 않음). 인증 전 계정과 탈퇴한 계정(010)의 로그인도 같은 응답이다(002 확정 2026-10-27, `EMAIL_NOT_VERIFIED` 없음). 로그인 화면은 이 문구 아래에 **고정 안내** "가입했는데 아직 인증 전이라면 인증 메일 다시 받기"와 재발송 진입을 항상 둔다 |
| 403 | `ORGANIZER_NOT_ALLOWED` | "개설자는 직접 참여할 수 없어요. 수량은 공구 수정에서 바꿔요." |
| 403 | `ORGANIZER_ONLY` | "개설자만 쓸 수 있어요." 상세로 |
| 403 | `ACCOUNT_BLOCKED` (로그인) | "이용이 제한된 계정이에요. 문의는 {보호책임자 메일}로 보내 주세요." 세션 만료로 처리하지 않는다. 비밀번호가 틀리면 지금처럼 `INVALID_CREDENTIALS`다(015) |
| 403 | `OPERATOR_ONLY` | "운영자만 쓸 수 있어요." `GET /api/auth/me`를 다시 불러 운영자 화면을 숨긴다(운영자 설정이 바뀐 경우, 015) |
| 404 | (공구·참여 없음/취소) | "찾을 수 없는 공구예요." + 목록으로 (FR-023). 다른 학교 공구의 상세·참여도 같은 404다(009). 운영자가 내린 공구도 운영자가 아니면 같은 404다(015) |
| 404 | `PARTICIPATION_NOT_FOUND` | "참여 내역이 없어요." 상세 새로고침 (체크 PUT에서도 같다) |
| 400 | `INVALID_TARGET` | "개설자는 체크 대상이 아니에요." (체크표는 개설자 행을 보여주지 않으므로 정상 흐름에서는 나오지 않음) |
| 409 | `NOT_JOINABLE` / `DEADLINE_PASSED` | "마감 시간이 지나서 참여할 수 없어요." + 최신 상세 다시 불러옴 |
| 409 | `NOT_JOINABLE` / `COMPLETED` | "이미 모집이 끝난 공구예요." + 최신 상세 |
| 409 | `NOT_JOINABLE` / `FAILED` | "모집에 실패한 공구예요." + 최신 상세 |
| 409 | `NOT_MODIFIABLE` / `COMPLETED`·`FAILED`·`DEADLINE_PASSED` | "이미 모집이 끝났거나 마감이 지나서 수정·취소할 수 없어요." + 최신 상세 (알 수 없는 `reason`도 같은 문구) |
| 409 | `INSUFFICIENT_QUANTITY` (+`remainingQuantity`) | "남은 수량이 부족해요. 지금 남은 수량은 N개예요." + 최신 상세 |
| 409 | `PRICE_CHANGED` (+`currentUnitPrice`) | "개당 가격이 바뀌었어요(N원). 금액을 다시 확인해 주세요." 새 가격으로 갱신, 재확인해야 제출 가능 |
| 409 | `ALREADY_JOINED` | "이미 참여했어요. 수량은 '수량 변경'을 써요." |
| 409 | `BUSY` | "요청이 몰렸어요. 잠시 뒤 다시 시도해 주세요." |
| 409 | `DUPLICATE_REQUEST` | "같은 공구가 이미 열려 있어요."라고 안내만 한다(001 409 본문에 기존 공구 id가 없어 상세로 보내지 않는다) |
| 409 | `NOT_CHECKABLE` | "모집이 완료된 공구에서만 체크할 수 있어요." |
| 409 | `CANNOT_BLOCK_SELF` | "내가 연 공구의 개설자는 막을 수 없어요." (내 공구에는 막기 버튼이 없어 정상 흐름에서는 나오지 않음, 015) |
| 409 | `ORGANIZER_WITHDRAWN` | "탈퇴한 회원이라 막을 수 없어요." + 최신 상세 (015) |
| 404 | `MEMBER_NOT_FOUND` | 회원 풀기 칸 아래에 "이 이메일로 가입한 회원이 없어요." 입력값 유지 (015) |
| 409 | `ALREADY_REGISTERED` | "이미 가입된 이메일이에요." + 로그인 안내 (가입 화면 신청 시, 또는 인증 화면 제출 시의 드문 경합) |
| 409 | `DISPLAY_NAME_TAKEN` | "이미 쓰이는 이름이에요. 다른 이름을 입력해 주세요." (인증 화면의 이름 입력란 오류로 표시. 토큰은 유효하므로 이름만 바꿔 다시 제출) |
| 409 / 410 | `TOKEN_USED` / `TOKEN_EXPIRED` | "이미 쓴 링크예요." / "링크가 만료됐어요." + 가입 화면 링크 (만료는 인증 메일을 다시 받을 수 있다는 재발송 안내) |
| 400 | `INVALID_TOKEN` | "올바르지 않은 링크예요." + 가입 화면 링크 |
| 400 | (가입 신청 `errors[email]`) | 이메일 칸 옆에 서버 문구 "대학 메일로만 가입할 수 있습니다." (ac.kr도 추가 목록도 아닌 도메인, 009). 가입 화면에는 "대학 메일(ac.kr 등)로만 가입할 수 있어요." 고정 안내가 있다 |
| 400 | (인증 `errors[token]`) | 토큰 오류 화면처럼 폼을 닫고 서버 문구 "이 메일로는 더 이상 가입할 수 없습니다." + 가입 화면 링크. 재발송 안내는 없다 (신청 뒤 운영자가 추가 목록에서 도메인을 뺌, 009. 다시 제출해도 같은 결과라 폼을 남기지 않는다, 010 T031) |
| 400 | (인증 `errors[displayName]` 예약어) | 이름 칸 옆에 서버 문구 "쓸 수 없는 이름입니다." ("탈퇴한 회원"과 같아 보이는 이름, 010). 토큰은 유효하므로 이름만 바꿔 다시 제출 |
| 400 | `INVALID_PASSWORD` (탈퇴) | 대화상자 비밀번호 칸 옆에 `errors[password]` 문구 "비밀번호가 맞지 않습니다."를 보이고 칸을 비운 뒤 포커스. 로그인 실패 횟수에 들어간다(010). 누락 400도 같은 칸에 표시 |
| 409 | `ACTIVE_GROUPBUY` (+`blockers`) | 대화상자를 닫고 탈퇴 영역에 "진행 중인 공구가 있어 탈퇴할 수 없어요." + `blockers` 목록. 항목마다 제목을 상세(`/groupbuys/{groupBuyId}`)로 링크하고 안내를 붙인다. 위에서부터 먼저 맞는 것: `status=PENDING_CLOSE`면 "확정된 뒤 다시 시도하세요"(개설자여도 이것), `role=ORGANIZER`면 "공구를 취소하세요", `role=PARTICIPANT`면 "참여를 취소하세요", 그 밖은 "공구 상세에서 확인하세요" (010) |
| 429 | `TOO_MANY_REQUESTS` (+`retryAt`, `Retry-After`) | "잠시 뒤에 다시 시도해 주세요." (남은 시간 표시). 017의 IP 한도도 같은 코드라 같은 문구다 |
| 429 | `DAILY_MAIL_LIMIT` (+`retryAt`, `Retry-After`) | "오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요." 남은 시간은 붙이지 않는다. 가입 신청, 재발송, 재설정 요청 화면. 입력한 메일은 남긴다 (017) |
| 429 | `LOGIN_LOCKED` (+`retryAt`) | "로그인 시도가 너무 많아요. 잠시 뒤 다시 시도해 주세요." (남은 시간 표시). 탈퇴에서도 같은 잠금이 걸리며 대화상자 안에 같은 문구를 보인다(010) |
| 5xx / 네트워크 | — | "잠시 문제가 생겼어요. 다시 시도해 주세요." + 다시 시도 버튼. 입력값 유지. 서버 정보 노출 안 함 |
| 그 외 | 알 수 없는 코드 | 상태 코드 기준 일반 문구 (화면이 멈추지 않음) |

## 4. 멱등과 중복 제출 (FR-007, FR-029)

- 제출 버튼은 처리 중 비활성화한다.
- 참여: 재시도에 `200`이 와도 `201`과 같은 성공으로 보인다(공구가 그 사이 `COMPLETED`여도 같은 수량이면 성공, 004 결정). `FAILED` 공구의 옛 참여 재시도는 위 표의 `NOT_JOINABLE`/`FAILED`로 보인다.
- 체크 PUT은 목표 상태를 보내는 멱등 호출이라 연타해도 한 번 반영과 같다. PUT 뒤 체크표(요약 포함)를 통째로 다시 조회해 행과 요약을 함께 갱신한다.

## 5. 쿼리 무효화 (FR-030)

| 변경 성공 | 다시 불러올 것 |
|-----------|----------------|
| 개설 | 목록, 내 활동, (이동할) 상세 |
| 수정·취소 | 상세(취소는 목록·내 활동 포함) |
| 참여·수량 변경·참여 취소 | 상세, 목록, 내 활동 |
| 입금·수령 체크 | 체크표(요약 포함) |
| 알림 읽음 | 알림함, 읽지 않은 수 |
| 운영자 내리기·막기·풀기 | 상세. 내리기·막기는 목록·내 활동 포함(015) |
| 로그아웃·401 | 전부 비움 |
| 화면 세션의 회원이 바뀜(다른 회원 로그인, 다른 탭 로그인 뒤 me 재확인) | 조회 캐시 전부 비움(mutation은 남김). 개인 쿼리 키에 회원 id가 없기 때문이다. 비로그인 401만으로는 비우지 않는다 (010 T028) |
| 탈퇴 | 전부 비움. `/`로 이동해 "탈퇴했어요." 안내를 띄운 뒤 세션 `forget` → `queryClient.clear()` (만료 안내는 켜지 않는다, 010) |

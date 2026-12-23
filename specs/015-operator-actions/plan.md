# Implementation Plan: 운영자 기능 (공구 내리기, 회원 막기)

**Branch**: `015-operator-actions` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

## Summary

서버 설정의 이메일(`OPERATOR_EMAIL`)로 정한 회원 한 명이 운영자다. 운영자는 공구 상세에서 공구를 내리고, 개설자를 막거나 푼다. 내 활동에서는 이메일로 회원을 푼다.
- 내린 공구는 새 상태 `REMOVED`가 된다. 취소된 공구처럼 운영자 말고는 어디에도 보이지 않는다.
- 막힌 회원은 `member.blocked_at`이 찍힌다. 세션이 모두 끊기고, 맞는 비밀번호로 로그인해도 403을 받는다.
- 운영 행동은 `operator_action` 표에 1년 남는다.

## Technical Context

Java 21, Spring Boot 4.1.2, MySQL 8.4(Flyway V6, 012의 V5 다음), React/Vite/TS. 기존 코드를 그대로 쓴다.
- `ActiveMember`(회원 FOR SHARE)
- 001 취소 경로(공구 X → 참여 X → 커밋 뒤 알림)
- 010 탈퇴의 세션 끊기(커밋 뒤 삭제 + `AuthFilter`가 거르기)
- `NotificationWriter`, `RetentionCleanup`

새 외부 의존성은 없다.

## Constitution Check

- I. 범위 상한: MVP 밖이다. 바로 전국 홍보로 연다(2026-12-03 사용자 결정). 그래서 문제 글을 DB를 손으로 고치지 않고 내릴 최소 운영 기능이 필요하다. 010~012와 같은 이유다. 신고 접수 화면, 운영자 여러 명, 통계는 뺐다(spec Assumptions). 통과.
- II. 측정: 성능 주장이 없다. 해당 없음.
- III. 설명 가능: 아래 결정마다 대안과 이유를 적었다. 통과.
- IV. 핵심 로직 테스트: 의무 대상인 정원 판정과 동시 참여 경쟁 코드를 건드린다. 게이트의 숨김 판정이 바뀐다. 그래서 기존 동시성 통합 테스트를 그대로 통과해야 하고, "내리기 대 마지막 수량 참여" 경쟁 테스트를 더한다(검증 5).

## 결정 (research)

### 1. 내린 공구 = 새 상태 `REMOVED` (사용자 선택 2026-12-07)

- `GroupBuyStatus`에 `REMOVED`를 더한다. `status`는 CHECK 제약이 없는 `VARCHAR(20)`이라 DDL이 필요 없다(`V1__init.sql:60`).
- 어느 상태에서든 `REMOVED`로 간다(OPEN·COMPLETED·FAILED·CANCELLED). 이미 `REMOVED`면 아무것도 하지 않는다.
- `ended_at`은 비어 있을 때만 내린 시각으로 채운다. OPEN에서 내릴 때가 그렇다. 이미 끝난 공구는 끝난 날이 그대로다(FR-005). 012의 1년 정리는 `ended_at`만 보므로 내린 공구도 그대로 지워진다.
- 이유:
  - 상태를 바꾸는 쓰기는 모두 "OPEN일 때만"이라는 긍정형 조건이다. 참여 게이트, 수정·취소의 `isModifiable`, 마감 확정의 `status='OPEN'`, 탈퇴 조건이 다 그렇다. 그래서 내린 공구는 이 경로들에서 저절로 막힌다.
  - 숨김은 "취소가 아니면"이라는 부정형 조건 10곳이다. 이것은 결정 2에서 한 규칙으로 모은다.
  - 빠뜨린 곳이 있어도 결과는 "오류 코드가 틀림"이다. 내린 공구가 움직이지는 않는다. `default` 없는 switch 3곳은 컴파일러가 잡는다.
- 잃는 것: 내리기 전 상태(완료·실패·취소)가 남지 않는다. 쓰는 곳이 없어서 받아들인다.
- `docs/domain.md`를 고친다.
  - I7을 "상태 전이는 `OPEN`에서만 일어난다. 단 `→ REMOVED`는 어느 상태에서나(운영자, 015)"로 바꾼다.
  - 전이 표에 `* → REMOVED` 행을 더한다.
- 대안: 상태는 두고 `removed_at` 열로만 숨긴다. 그러면 상태를 보는 12곳 남짓(마감 확정 후보·선점, 세 게이트, 수정·취소, 탈퇴 조건 포함)에 조건을 모두 더해야 한다. 하나라도 빠뜨리면 내린 공구에 참여가 되거나, 마감 확정이 돌아 실패 알림이 나간다. 탈락.

### 2. 숨김 판정을 한 규칙으로

- `GroupBuyStatus.isHidden()`을 두고, CANCELLED와 REMOVED면 참으로 한다. 상수 `HIDDEN = {CANCELLED, REMOVED}`도 둔다.
- Java의 `!= CANCELLED`를 `!isHidden()`으로 바꾼다. 바꿀 곳:
  - `ParticipationCheckService:66`
  - `ParticipationService:154`
  - `PessimisticQuantityGate:32`
  - `OptimisticQuantityGate:26`
  - `NoLockQuantityGate:35`
  - `ConditionalUpdateQuantityGate`의 `diagnose`
  - `GroupBuyService:152`
- JPQL의 `<> CANCELLED`를 `not in :hidden`으로 바꾼다. 바꿀 곳:
  - `GroupBuyRepository:25`(상세)
  - `GroupBuyRepository:46`(학교 검색. 내린 공구의 학교가 남지 않게 한다)
  - `BrowseQueryRepository:26,34`
  - `GroupBuySearchRepository:43`
- `default` 없는 switch 3곳(`DisplayStatus.derive`, 두 `notJoinableReason`)은 아래처럼 처리한다.
  - `DisplayStatus.derive`: CANCELLED와 REMOVED를 표시 상태로 옮긴다(결정 5).
  - 두 `notJoinableReason`: 숨김은 앞에서 걸렀으므로 `case CANCELLED, REMOVED -> throw`로 둔다.
- 운영자가 아닌 사람에게 REMOVED는 CANCELLED와 똑같다. 상세·참여·체크표는 404이고, 목록·검색·내 활동에서는 빠진다. 새 오류 코드는 없다. 이 숨김 범위는 012 FR-003과 같다(FR-004).

### 3. 운영자 = `OPERATOR_EMAIL` (사용자 선택 2026-12-07)

- 설정은 `camgong.operator.email: ${OPERATOR_EMAIL:}`이다.
  - 비어 있으면 운영자가 없다(spec Edge Cases).
  - 기동 때 `Keys.normalize`로 키를 만든다.
  - compose는 `env_file: .env`로 넘기므로 compose를 고칠 필요가 없다. `deploy/.env.example`과 `docs/deploy-checklist.md`의 환경변수 표에 이 값을 더한다.
- 판정:
  - `AuthFilter`는 요청마다 이미 회원 행을 읽는다. 그 행의 `email_key`가 설정 키와 같으면 `CurrentMember.operator = true`로 둔다. 쿼리는 늘지 않는다.
  - 탈퇴하면 `email_key`가 NULL이 되어 자동으로 운영자가 아니게 된다.
  - 설정을 바꾸고 재시작하면 다음 요청부터 바뀐다.
- 운영 API는 `/api/operator/**` 아래에 둔다. 하나의 컨트롤러가 모든 핸들러 첫 줄에서 `operator`를 확인하고, 운영자가 아니면 403 `OPERATOR_ONLY`를 준다.
  - Spring Security 역할을 쓰지 않는 이유: 지금 역할 장치가 없다. 403 본문을 만드는 길도 `ApiException`에 이미 있다.
- `MemberView`에 `operator`(boolean)를 더한다. `/api/auth/me`, 로그인, 가입 확인 응답에 다 들어간다. 화면은 이 값으로 운영자 화면을 보이고, 서버는 이 값과 별개로 매번 다시 확인한다.
- 대안:
  - 회원 번호(`OPERATOR_MEMBER_ID`): 환경마다 번호가 달라서 눈으로 확인하기 어렵다. 탈락.
  - DB 역할 열: 바꾸려면 SQL을 쳐야 해서 spec의 "서버 설정으로"에 맞지 않는다. 탈락.

### 4. 내리기 (FR-004~008)

`POST /api/operator/groupbuys/{id}/remove` → 204

한 트랜잭션에서 아래 순서로 처리한다.
1. 공구 행을 FOR UPDATE로 잡는다. 학교와 숨김에 상관없이 id로 찾고, 없으면 404를 준다.
2. 이미 REMOVED면 끝낸다. 204를 주고 기록·알림은 남기지 않는다.
3. 이전 상태를 기억하고 `status=REMOVED`로 바꾼다. `ended_at`은 비어 있으면 지금 시각으로 채우고, `updated_at`도 바꾼다.
4. 참여 행을 X로 잠그고 받는 사람을 고른다. 받는 사람은 참여 행의 모든 회원이고, 개설자도 들어간다.
5. 이전 상태가 CANCELLED가 아니면 `GroupBuyRemoved` 이벤트를 낸다. 커밋 뒤 알림으로 바뀐다.
6. `operator_action`에 REMOVE 행을 넣는다(결정 7).

- 잠금 순서는 공구 X → 참여 X로, 001 취소와 같다. 바꾸는 열(`status`, `ended_at`)도 취소와 같아서 새 교착 모양이 없다.
  - 개설자 회원 행은 잡지 않는다. 012 정리가 회원 행을 먼저 잡는 것은 공구 행 DELETE가 개설자 인덱스를 잠그기 때문이다. 내리기는 그 인덱스를 바꾸지 않는다.
- 마지막 수량 참여와 경쟁할 때(spec Edge Cases):
  - 운영 게이트(pessimistic)도 같은 공구 행을 FOR UPDATE로 잡으므로 둘이 차례로 처리된다.
  - 참여가 먼저면 공구는 COMPLETED가 됐다가 REMOVED가 된다. 참여자는 완료 알림과 내림 알림을 둘 다 받는다.
  - 내리기가 먼저면 게이트가 `isHidden`으로 404를 준다.
- 마감 확정과 경쟁할 때:
  - 확정은 `status='OPEN' … FOR UPDATE SKIP LOCKED`로 고른다. 그래서 내린 뒤에는 대상이 아니다. 마감이 지났지만 확정 전인 공구를 내려도 실패 알림이 가지 않는다.
  - 확정이 먼저면 FAILED가 된 뒤 REMOVED가 된다.
- 입금 체크와 경쟁할 때(받아들임, 2026-12-10 사용자 "추천대로 ㄱㄱ"):
  - 체크는 공구 행을 잡지 않으므로, 내리기와 겹치면 체크 하나가 내린 뒤에 반영될 수 있다.
  - 결과는 "체크하고 바로 내림"과 같고, 내린 공구는 아무에게도 보이지 않는다. 막으려면 체크 경로마다 공구 행을 잡아야 해서 받아들인다.
- 알림(FR-006, FR-008):
  - `NotificationType.GROUPBUY_REMOVED`를 더한다. `NotificationService`의 `linkable` 조건에 넣어 링크가 없게 한다. 취소 알림과 같다.
    - (2026-12-23 재검수) 이 조건은 새 알림만 다뤘다. 내리기 전에 받은 완료·실패 알림이 상세(404)로 가서 #53에서 `linkable`을 공구 상태로 바꿨다.
  - 탈퇴 회원은 `NotificationWriter`가 걸러 낸다.
  - 화면 문구: "운영자가 「{제목}」 공구를 내렸어요. 문의는 {보호책임자 메일}로 보내 주세요." 메일 주소는 처리방침 화면과 같은 상수를 쓴다.
  - 이미 받은 다른 알림(예: 완료)은 그대로 링크가 있어서, 누르면 없는 공구 화면이 나온다. 취소된 공구의 옛 알림과 같다.
- 운영자 자신이 연 공구도 내릴 수 있다. 막기만 안 된다(결정 6).

### 5. 운영자의 상세 보기 (FR-003)

- `GET /api/groupbuys/{id}`: 요청자가 운영자면 학교와 숨김 조건 없이 id로 찾는다. 운영자가 아니면 지금 그대로다.
  - 신고 메일의 링크(`/groupbuys/:id`)를 그대로 열어야 해서 API를 따로 두지 않는다.
- 운영자에게는 `openChatUrl`을 늘 준다. 참여자 명단과 체크표는 지금처럼 개설자만 본다. 운영자가 개설자일 때만 보인다.
- `DisplayStatus`에 `CANCELLED`와 `REMOVED`를 더한다. 운영자 상세에만 나온다.
  - 목록의 `status` 파라미터는 지금의 넷(OPEN·PENDING_CLOSE·COMPLETED·FAILED)만 받는다. 새 값 둘은 `GroupBuyListQuery`에서 지금과 같은 400 `errors[status]`로 막는다.
- 응답에 `organizerStatus`를 더한다. 운영자에게만 `ACTIVE | BLOCKED | WITHDRAWN`이고, 그 밖에는 `null`이다. 화면이 막기·풀기 버튼을 고르는 데 쓴다.
  - 개설자의 id나 이메일은 운영자에게도 주지 않는다. 막기·풀기는 공구 id로 부른다(결정 6).
- 대안: 운영자 전용 상세 API를 둔다. 그러면 화면이 상세 API를 둘로 나눠 다뤄야 한다. 탈락.

### 6. 회원 막기·풀기 (FR-009~011, 사용자 선택: 이메일 풀기 칸 2026-12-07)

- V6에서 `member.blocked_at DATETIME(6) NULL`을 더한다.

**막기** `POST /api/operator/groupbuys/{id}/organizer/block` → 204
1. 공구를 id로 찾는다. 없으면 404다.
2. 개설자가 운영자 자신이면 409 `CANNOT_BLOCK_SELF`다.
3. 트랜잭션:
   1. 개설자 회원 행을 FOR UPDATE로 잡는다.
   2. 탈퇴했으면 409 `ORGANIZER_WITHDRAWN`이다.
   3. 이미 막혔으면 끝낸다. 204를 주고 기록은 남기지 않는다.
   4. `blocked_at`에 지금 시각을 넣는다.
   5. 그 회원의 OPEN 공구를 FOR UPDATE로 고른다. 마감 확정 대기도 포함하고, 개설자 인덱스를 쓴다.
   6. 공구마다 결정 4의 내리기를 한다. 이벤트와 REMOVE 기록도 같이 남는다.
   7. BLOCK 행을 넣는다.
4. 커밋 뒤 그 회원의 세션을 모두 지운다. 010 탈퇴와 같고, 실패하면 WARN만 남긴다.

- 잠금 순서는 회원 X → 공구 X → 참여 X로, 010 탈퇴와 같다.
- 개설과 경쟁할 때(FR-009):
  - 개설의 첫 문장은 `ActiveMember.lockShared`(회원 FOR SHARE)다. 그 검사에 `blocked_at IS NULL`을 더한다.
  - 막기가 먼저면 개설은 401 `UNAUTHENTICATED`를 받는다. 막힌 회원은 로그인 안 된 것으로 다룬다.
  - 개설이 먼저면 막기는 회원 X를 기다린다. 그다음 5단계의 잠금 읽기가 새 OPEN 공구를 보고 함께 내린다.
  - 그래서 막힌 회원의 모집 중 공구가 남지 않는다. 새 참여도 같은 `lockShared`를 거치므로 같은 경쟁에서 막힌다.

**세션** (FR-010)
- `AuthFilter`는 탈퇴 회원처럼 막힌 회원의 세션도 revoke하고 로그인 안 된 것으로 다룬다(`isWithdrawn() || isBlocked()`).
- 커밋 뒤 세션 삭제가 실패해도, 막은 직후의 다음 요청부터 모든 기기가 끊긴다.

**로그인**
- BCrypt가 맞은 뒤 막혔으면 403 `ACCOUNT_BLOCKED`를 주고 세션을 만들지 않는다.
  - 비밀번호가 틀리면 비교가 먼저라 지금과 같은 401 `INVALID_CREDENTIALS`다. 막힌 사실을 드러내지 않는다.
  - 막힘 응답은 성공이 아니므로 실패 기록(`login_attempt`)을 지우지 않는다.
  - 401이 아니라 403인 이유: 프론트 `api()`는 `INVALID_CREDENTIALS`가 아닌 401을 세션 만료로 처리한다(`client.ts:66-68`).
- 로그인이 막힘 검사를 지난 직후에 막기가 커밋되면 세션이 하나 생길 수 있다. 다음 요청에서 `AuthFilter`가 거르므로 따로 막지 않는다.
  - 011은 시각 비교라서 `INSERT … SELECT` 조건이 필요했다. 여기서는 상태를 비교하므로 필터만으로 충분하다.
- 비밀번호 재설정과 가입은 지금 그대로다(spec Edge Cases).

**풀기** (FR-011)
- `POST /api/operator/groupbuys/{id}/organizer/unblock` → 204. 상세의 "개설자 풀기" 버튼이 쓴다.
- `POST /api/operator/members/unblock` 본문 `{ "email": "…" }` → 204. 내 활동의 칸이 쓴다.
  - `Keys.normalize`로 회원을 찾는다. 없으면 404 `MEMBER_NOT_FOUND`다. 운영자에게만 열린 API라 가입 여부를 알려도 된다. 탈퇴 회원은 `email_key`가 NULL이라 없는 것으로 나온다.
  - 이 길이 필요한 이유: 막힌 회원의 탈퇴 요청은 가입한 주소로 메일이 온다. 공구 링크가 없거나, 근거 공구가 1년 정리로 지워졌을 수 있다(FR-009 마지막 문장).
- 두 API 모두 이렇게 처리한다: 회원 행 FOR UPDATE → 막혀 있지 않으면 끝(204, 기록 없음) → `blocked_at = NULL` → UNBLOCK 행. 내린 공구는 그대로 둔다.

- 대안:
  - 비밀번호를 바꿔 버리기: 비밀번호 재설정으로 풀려 버린다. 탈락.
  - 별도 `member_block` 표: 한 회원에 상태가 하나라 열 하나로 된다. 탈락.
  - 개설에서 막힘을 필터로만 확인하기: 막기가 커밋되기 직전에 필터를 지난 개설 요청이 모집 중 공구를 남긴다(FR-009 위반). 탈락.

### 7. 운영 기록 (FR-012)

- V6 표 `operator_action`:

  | 열 | 정의 |
  |---|---|
  | `id` | BIGINT AUTO_INCREMENT PK |
  | `created_at` | DATETIME(6) NOT NULL, 인덱스 |
  | `operator_id` | BIGINT NOT NULL |
  | `action` | VARCHAR(10): `REMOVE`, `BLOCK`, `UNBLOCK` |
  | `group_buy_id` | BIGINT NULL |
  | `member_id` | BIGINT NULL |

- FK는 두지 않는다. 012 정리가 공구와 탈퇴 회원 행을 지울 때 걸리지 않게 하고, 대상이 지워진 뒤에도 기록이 1년 남게 하려는 것이다.
- 행 모양:
  - REMOVE: `group_buy_id`를 채운다.
  - BLOCK과 상세의 UNBLOCK: `member_id`와 근거 공구 `group_buy_id`를 채운다.
  - 이메일 UNBLOCK: `member_id`만 채운다.
  - 막을 때 함께 내린 공구는 공구마다 REMOVE 행이 생긴다.
- 행동과 같은 트랜잭션에서 넣는다. 그래서 행동과 기록은 같이 남거나 같이 안 남는다.
- 정리: `RetentionCleanup.run()`에 `DELETE FROM operator_action WHERE created_at < :cut LIMIT 1000`을 0이 될 때까지 되풀이하는 단계를 더한다. 기준은 같은 `camgong.retention.ended-for`(365일)다.
- 로그: `operator-action action=… groupBuyId=… memberId=… operatorId=…` INFO. 이메일은 남기지 않는다.
- 대안: 로그로만 남기기. 컨테이너 로그는 크기로만 돌아서 1년 보관도, 1년 뒤 지우기도 지킬 수 없다(012 결정 5). 탈락.

### 8. 화면 (008, design-v2 위에)

- 세션의 `Member`에 `operator`를 더한다.
- 상세(운영자만):
  - 맨 아래에 "운영자" 카드를 둔다. 하단 바에 두지 않는 이유: 하단 바는 참여 흐름용이고, 운영자도 참여자일 수 있다(design-v2 4절 끝).
  - 버튼은 둘이다. 하나는 "공구 내리기"로 REMOVED가 아닐 때 보인다. 다른 하나는 "개설자 막기" 또는 "개설자 풀기"로, `organizerStatus`가 ACTIVE·BLOCKED이고 내 공구가 아닐 때 보인다.
  - 버튼마다 `ConfirmDialog`를 띄운다.
    - 내리기: "운영자 말고는 아무도 볼 수 없게 되고, 참여자에게 알림이 가요. 되돌릴 수 없어요."
    - 막기: "바로 로그아웃되고 로그인할 수 없어요. 이 회원이 연 모집 중 공구도 함께 내려져요."
    - 풀기: "바로 다시 로그인할 수 있어요. 내려진 공구는 그대로예요." (2026-12-09 추가, 프론트 질문)
  - 끝나면 상세를 다시 읽는다. 운영자에게는 계속 보인다.
  - 취소되거나 내린 공구면 위에 "운영자만 보는 공구예요"와 상태를 표시한다.
  - 상태 배지에 '취소됨'과 '내림' 라벨을 더한다. 목록 필터 옵션은 지금의 넷 그대로다.
- 내 활동(운영자만): "회원 풀기" 카드를 둔다.
  - 이메일 칸과 버튼이 있다.
  - 204면 "풀었어요", 404면 "이 이메일로 가입한 회원이 없어요"를 보인다.
- 로그인: 403 `ACCOUNT_BLOCKED`면 "이용이 제한된 계정이에요. 문의는 {보호책임자 메일}로 보내 주세요."를 보인다. `specs/008-frontend-web/contracts/ui-api-map.md` 3절 문구표에 더한다.
- 알림함: `GROUPBUY_REMOVED` 문구를 더한다(결정 4). 링크는 없다.
- 목(MSW):
  - 시드에 운영자 회원 하나를 더한다.
  - 운영 API 4개를 계약대로 만든다.
  - 로그인 막힘 시나리오를 더한다.
  - 내린 공구는 운영자 말고는 404로 다룬다.

### 9. 처리방침·동의문 (사용자 선택: 동의문은 한 줄, v1 유지 2026-12-07)

`docs/privacy-policy-v1.md`와 `PrivacyText.tsx`를 함께 고친다.
- 1 목적:
  - '부정 이용 방지'에 "약관을 어긴 공구를 내리고 회원의 이용을 제한합니다"를 더한다.
  - '알림'에 "운영자가 공구를 내리면"을 더한다.
- 2 항목: '이용하면서 자동으로 생기는 정보'에 "이용 제한 여부, 운영 기록(운영자가 내린 공구·이용을 제한한 회원과 그 시각)"을 더한다.
- 3 보이는 정보: "운영자는 신고를 처리하려고 학교와 상관없이 모든 공구의 글 전체와 개설자 표시 이름을 볼 수 있습니다"를 더한다.
- 4 보유:
  - '공구 글과 참여 기록'의 끝난 날에 "운영자가 내린 날"을 더한다.
  - 새 줄 "이용 제한 여부 | 풀릴 때까지"를 더한다.
  - 새 줄 "운영 기록 | 1년"을 더한다.
  - '로그인 세션' 줄에 "이용을 제한할 때"를 더한다.

`docs/consent-v1.md`와 `ConsentText.tsx`는 보관 기간 문장만 고친다.
- "끝난 공구(완료·실패·취소)"를 "끝난 공구(완료·실패·취소·운영자가 내림)"로 바꾼다.
- 버전은 v1 그대로 둔다. 지금까지 동의한 회원은 운영 서버의 운영자 시험 계정 하나뿐이다(2026-12-05 가입 시험).

"약관"이 무엇인지는 016이 정한다. 알림과 로그인 안내의 문구는 016 뒤에 다시 본다.

처리방침 시행일은 015가 끝나고 정한다(메모: 운영 이미지의 임시 시행일).

### 10. 다른 기능과의 관계

- 010 탈퇴:
  - 막힌 회원은 로그인할 수 없어 탈퇴 API에 닿지 않는다. 풀린 뒤에 탈퇴한다.
  - 탈퇴 조건(`status='OPEN'`)은 REMOVED를 끝난 공구로 본다. 따로 고치지 않아도 FR-005를 지킨다.
  - `erase`는 `blocked_at`을 건드리지 않는다. 풀린 회원만 탈퇴하므로 늘 NULL이다.
- 012 정리: 내린 공구는 `ended_at` 기준으로 1년 뒤 지워진다. 막힌 회원은 탈퇴하지 않았으므로 회원 행 정리 대상이 아니다.
- 백업 복구(`docs/deploy-checklist.md` 7.1-6): 복구하면 백업 시점 뒤의 내리기와 막기가 사라진다. 운영 기록도 같은 덤프에 있어서 같이 사라진다. 복구 절차에 "최근 7일 신고 메일을 다시 보고 내리기·막기를 다시 한다"를 더한다.

## 검증 (quickstart)

1. 운영 API 4개를 운영자가 아닌 회원으로 부르면 403 `OPERATOR_ONLY`, 비로그인으로 부르면 401이다.
2. 다른 학교의 모집 중 공구(참여자 2명)를 운영자가 연다. 오픈채팅 링크까지 보인다. 그 공구를 내린다.
   - 비로그인 목록, 학교 검색, 회원 목록·검색·상세, 내 활동에서 사라진다.
   - 참여·수량 변경·참여 취소·수정·취소가 모두 404다.
   - 알림이 3건(개설자 포함) 쌓이고, 링크는 없다.
   - 다시 내리면 204이고, 알림과 기록은 늘지 않는다.
3. 완료 공구를 내리면 체크표가 404가 되고 알림이 간다. 취소된 공구를 내리면 기록만 남고 알림은 없다. 실패 공구를 내리면 알림이 간다.
4. 마감이 지난 OPEN 공구를 내리고 마감 확정을 돌린다. 상태는 REMOVED 그대로이고 실패 알림은 없다. `ended_at`은 내린 시각이다.
5. 마지막 수량 참여와 내리기를 동시에 여러 번 반복한다. 결과는 둘 중 하나다.
   - 완료된 뒤 내려짐: 완료 알림과 내림 알림이 둘 다 간다.
   - 내려진 뒤 참여: 참여가 404다.
   - 어느 쪽이든 I1·I2를 지키고 500은 없다.
6. 막기를 확인한다.
   - 두 기기에 로그인한 회원을 막는다. 두 기기 모두 다음 요청이 401이다.
   - 그 회원의 모집 중 공구 2개는 내려지고, 완료 공구 1개는 그대로다.
   - 맞는 비밀번호로 로그인하면 403 `ACCOUNT_BLOCKED`, 틀린 비밀번호면 401 `INVALID_CREDENTIALS`다.
   - 운영자 자신을 막으면 409 `CANNOT_BLOCK_SELF`, 탈퇴한 개설자를 막으면 409 `ORGANIZER_WITHDRAWN`이다.
7. 막기와 그 회원의 개설을 동시에 여러 번 반복한다. 막힌 뒤 그 회원의 OPEN 공구는 0건이다.
8. 상세 버튼과 이메일 칸으로 각각 풀어 본다. 바로 로그인되고, 내린 공구는 내린 채로 남는다. 없는 이메일과 탈퇴 회원 이메일은 404 `MEMBER_NOT_FOUND`다.
9. 운영 기록을 확인한다.
   - 행동마다 한 줄이 남는다. 막을 때 함께 내린 공구는 공구마다 REMOVE 줄이 생긴다.
   - 시계를 365일 + 1분 옮기고 정리를 돌리면 지워진다. 1년 정리로 공구가 지워진 뒤에도 기록 행은 남아 있다가 제 날짜에 지워진다.
10. `OPERATOR_EMAIL`을 비운다. 운영 API는 모두 403이고, 나머지 기능은 그대로다. 운영자 회원이 탈퇴해도 같다.

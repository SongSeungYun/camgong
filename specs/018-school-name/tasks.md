# Tasks: 헤더에 학교 이름 표시 (공공데이터 학교 목록, 같은 학교 묶음)

**Input**: [spec.md](spec.md), [plan.md](plan.md), [contracts/school-name-change.md](contracts/school-name-change.md)

> plan 기본값 3개는 사용자가 확인했다(2026-12-18). 대표 키는 홈페이지 키, 줄임 예외 6개 추가, 옛 별칭은 묶지 않는다.

규칙:
- 테스트를 먼저 쓰고, 실패하는 것을 확인한 뒤 구현한다.
- 작업 세션은 docs/·specs/를 고치지 않는다. 문서는 관제탑이 고친다(Phase 1).
- `(핵심 로직)` 태스크(T009·T010)는 끝나면 멈추고 사용자 승인을 받는다. 설명 체크가 따른다. 나머지는 단계가 끝날 때 묶어서 승인을 받는다.
- 백엔드는 `backend/018-school-name`, 프론트는 `frontend/018-school-name` 브랜치로 main에서 시작한다. 계약(`schoolName: string | null`)이 고정돼 있어 둘이 함께 시작할 수 있다.

## Phase 1: 관제탑 (문서)

018 구현을 시작하기 직전에 push한다(plan 결정 8).

- [x] T001 [P] `specs/002-login-signup/contracts/auth-api.md`의 `member` 예시 세 곳(verify, login, me)에 `"schoolName": "서울대"`를 더하고 contracts의 필드 표를 옮긴다.
- [x] T002 [P] `specs/009-school-scope/spec.md` 104행 뒤에 "→ 018에서 헤더 이름 표시(`specs/018-school-name`)"를 붙인다.
- [x] T003 `docs/deploy-checklist.md`와 `deploy/.env.example`을 고친다.
  - 9·41행, `.env.example` 주석: `EXTRA_SCHOOL_DOMAINS`는 저장소 목록(`school-overrides.tsv`)에 묶음을 더할 때만 쓴다. 겹치면 기동이 실패한다.
  - 27행: 018로 해결했다고 적는다.
  - 정기 작업에 "반년마다 학교 목록 다시 만들기(contracts 다시 만들기 절)"를 더한다.
- [x] T004 018 세션을 시작하기 전에 `docs/sessions/backend.md`, `docs/sessions/frontend.md`를 018 지시로 바꾼다.

## Phase 2: 기반 (백엔드, 학교 파일과 학교 키)

- [x] T005 원자료를 정한다(plan 결정 1).
  - KESS "대학 데이터셋 학교별(상반기) 2026"에 학교종류·학교명·본분교·학교상태·홈페이지 열이 있으면 그 파일을, 없으면 "고등교육기관 주소록 2026"을 쓴다.
  - 원본 xlsx는 커밋하지 않는다. 내려받은 주소와 날짜를 스냅샷 머리에 적는다.
- [x] T006 `scripts/schools/build.py import`를 만들고 `scripts/schools/kess-2026-04-01.tsv`를 만든다.
  - Python 3 표준 라이브러리만 쓴다(xlsx는 `zipfile` + `xml.etree`).
  - 고등교육기관 행만 남긴다. 열은 contracts의 여섯 개다. 주소·전화는 넣지 않는다.
- [x] T007 `src/main/resources/school/school-overrides.tsv`를 만든다(contracts 첫 손 관리 목록, 2026-12-24 출처 재확인으로 32줄).
  - 줄마다 출처를 다시 확인한다. 근거가 약한 줄은 빼고 PR에 적는다.
- [x] T008 `scripts/schools/build.py`(기본 동작과 `--check`)를 만들고 `src/main/resources/school/schools.tsv`를 만든다(plan 결정 3).
  - 키 규칙은 `SchoolDomains`와 같은 정규식을 쓴다.
  - 서로 다른 키의 표시 이름이 같으면 실패한다.
  - 경고 목록을 PR에 붙인다.
  - 관제탑 프로토타입 기준: 약 397줄, 운영 중 324곳 모두 이름이 있다.
- [x] T009 (핵심 로직) `src/test/java/com/camgong/auth/SchoolDomainsTest.java`에 저장소 목록 사례를 먼저 쓴다(plan 결정 7의 1). 실패를 확인한다.
  - `g.skku.edu`·`skku.edu` → `skku.edu`
  - `soongsil.ac.kr`·`ssu.ac.kr` → `ssu.ac.kr`
  - `sm.ac.kr` → `sookmyung.ac.kr`
  - `gwnu.ac.kr` → `kangwon.ac.kr` (`kangnung.ac.kr`은 2026-12-24 재확인에서 빠져 따로 된 키)
  - `gs.cwnu.ac.kr` → `changwon.ac.kr`
  - `ewhain.net` → `ewha.ac.kr`
  - `kku.ac.kr` ≠ `konkuk.ac.kr`
  - 운영 설정이 파일과 겹치면(키, 도메인, 하위 도메인) 기동 실패. 안 겹치면 더해진다.
  - 실패 메시지에 파일 줄 번호가 나온다.
- [x] T010 (핵심 로직) `src/main/java/com/camgong/auth/SchoolDomains.java`가 `school/school-overrides.tsv`를 읽어 운영 설정과 합친다(plan 결정 4).
  - 기존 검사를 합친 결과에 그대로 돌린다.
  - 파일이 없거나 형식이 틀리면 기동이 실패한다(열 수, 빈 출처).
  - 테스트용 생성자(`SchoolDomains(String spec)`)는 파일 없이 쓰는 길을 남긴다. 기존 테스트가 그대로 돈다.
  - `src/test/resources/application-test.yml`의 `extra-school-domains`에서 `skku.edu=skku.edu,g.skku.edu`를 뺀다. 파일 묶음과 겹쳐 모든 통합 테스트의 기동이 실패한다. `sogang.ac.kr=sogang.ac.kr,sg.ac.kr`은 남긴다(`SignupDomainIT`, 운영 설정 묶음이 더해지는 사례).
- [x] T011 [P] `src/test/java/com/camgong/auth/SchoolDataTest.java`: 파일 무결성(plan 결정 7의 3).
  - `schools.tsv`의 모든 키 `k`에 대해 `schoolOf("a@" + k)`가 `k`
  - 키 중복 없음, 이름 빈칸·앞뒤 공백 없음, 서로 다른 키의 표시 이름 같지 않음
  - 손 관리 목록 줄마다 출처가 있고 40줄 이하
  - 손 관리 목록 대표 키가 모두 `schools.tsv`에 있음
- [x] T012 [P] `src/main/java/com/camgong/auth/SchoolNames.java`와 `src/test/java/com/camgong/auth/SchoolNamesTest.java`(plan 결정 5, 7의 2).
  - `Optional<String> nameOf(String school)`
  - 헷갈리는 키 짝: `jeju`/`jejunu`/`cju`, `kcu.ac.kr`(이름 없음)/`kcu.ac`, `knu`·`cnu`·`kmu`·`kookmin`
  - `seonam.ac.kr`·`aumc.ac.kr`은 이름 없음
  - 예외표가 규칙보다 먼저: `knsu.ac.kr` → 한체대, `kumoh.ac.kr` → 금오공대

## Phase 3: US1 헤더에 내 학교 이름 (P1)

**독립 확인**: 로컬에서 `@khu.ac.kr`로 가입하면 헤더에 "경희대"가 보인다.

- [x] T013 [US1] `MemberView`에 `schoolName`을 더한다(plan 결정 5).
  - `src/main/java/com/camgong/auth/MemberView.java`, `SignupService`(가입 확인), `LoginService`, `AuthController.me`
  - 통합 테스트: 세 응답에 `schoolName`이 있다. `@school.ac.kr` 테스트 회원은 `null`이고 필드는 있다. `@khu.ac.kr`은 "경희대"다.
- [x] T014 [P] [US1] 프론트 타입과 목(plan 결정 6).
  - `frontend/src/shared/api/types.ts` `Member.schoolName: string | null`
  - `frontend/src/mocks/school.ts`에 작은 이름표, `frontend/src/mocks/handlers/auth.ts` `toMember`
  - `auth.test.ts`·`school.test.ts` 기대값에 `schoolName`을 더한다.
  - 목의 학교 판정을 서버와 맞춘다. 지금 목은 `a@.skku.edu`·`a@x_y.skku.edu`를 `skku.edu`로 받고 서버는 거부한다. 목 묶음에 `sogang.ac.kr`(`sg.ac.kr`)이 없다. `school.test.ts`에 그 경우를 더한다.
- [x] T015 [P] [US1] `frontend/src/app/Header.test.tsx`를 먼저 쓴다(plan 결정 7의 5). 실패를 확인한다.
  - 이름이 있으면 이름, `null`이면 `school`, 비로그인·로그인 확인 실패면 칩 없음, 칩에 말줄임 클래스
  - 로그아웃 뒤 다른 계정으로 로그인하면 칩이 새 학교로 바뀐다(`features/auth/session.test.tsx`).
- [x] T016 [US1] `frontend/src/app/Header.tsx`와 `Shell.module.css`.
  - `schoolName ?? school`
  - 말줄임, 헤더 한 줄 유지. 360px 폭에서 17자 이름으로 확인한다(SC-006).

## Phase 4: US2 여러 도메인 학교 가입 (P1)

**독립 확인**: 로컬에서 `@g.skku.edu`로 가입할 수 있고, 헤더에 "성균관대"가 보인다.

- [x] T017 [US2] `src/test/java/com/camgong/auth/SignupDomainIT.java`
  - `@g.skku.edu` 가입 신청 202, 확인 뒤 `member.school = "skku.edu"`, `schoolName = "성균관대"`
  - `@ewhain.net` 가입 신청 202
- [x] T018 [US2] 공구 학교 범위 통합 테스트(009 테스트 옆)
  - `soongsil.ac.kr` 회원이 연 공구에 `ssu.ac.kr` 회원이 참여할 수 있다.
  - `kku.ac.kr` 회원은 `konkuk.ac.kr` 공구를 목록에서 보지 못하고 참여도 못 한다.

## Phase 5: US3 공공데이터로 다시 만들기 (P2)

- [x] T019 [US3] 다시 만들기 확인(plan 검증 1). 작업 세션이 원본 xlsx로 확인했다. 원본이 저장소 밖이라 관제탑은 `--check`만 다시 돌렸다.
  - 원본 xlsx로 `import`부터 다시 해도 `build.py --check`가 0이다.
  - 스냅샷 한 줄을 바꾸면 `--check`가 0이 아니고 바뀐 키를 출력한다.

## Phase 6: 마무리

- [x] T020 백엔드 전체 테스트, 프론트 `npm test`("Test Files"·"Tests" 줄과 FAIL 파일), 목 e2e
- [x] T021 로컬 확인(plan 검증 4~6). 2026-12-27 실서버 모드 로컬: `g.skku.edu`·`soongsil.ac.kr`·`sm.ac.kr`·`gs.cwnu.ac.kr`·`kdischool.ac.kr`·모르는 키 × 360/430/1280에서 헤더 한 줄, 360에서 17자 말줄임. `khu.ac.kr` "경희대"는 `SchoolNameIT`로 확인했다.
- [x] T022 배포 전 확인: 실서버 학교 키와 손 관리 목록의 대표 아닌 도메인이 겹치지 않는다(contracts 배포 전 확인). 서버 키가 필요해 사용자와 한다. 2026-12-29 통과(실서버 학교 키는 khu.ac.kr 8건뿐, 겹침 없음).
- [x] T023 배포 뒤 사용자 폰에서 헤더 "경희대", `/api/auth/me`에 `schoolName`(plan 검증 7) 2026-12-30 사용자 폰 확인: 헤더 "경희대", `/api/auth/me`에 `schoolName` 있음.

## Dependencies

- Phase 1 → 세션 시작
- 백엔드: T005 → T006 → T007 → T008 → T009 → T010 → (T011, T012) → T013 → T017 → T018 → T019
- 프론트: T014 → T015 → T016. 백엔드와 따로 간다.
- T020~T023은 둘 다 머지된 뒤

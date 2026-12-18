# Implementation Plan: 헤더에 학교 이름 표시 (공공데이터 학교 목록, 같은 학교 묶음)

**Branch**: `018-school-name` | **Date**: 2026-12-17 | **Spec**: [spec.md](spec.md)

## Summary

저장소에 학교 파일 두 개를 두고 백엔드가 기동할 때 읽는다.
- **손 관리 목록 `school-overrides.tsv` (34줄)**: 같은 학교 도메인 묶음과, 공공데이터로 이름을 못 만드는 학교의 표시 이름을 둔다. 줄마다 출처가 있다. `SchoolDomains`가 이 묶음을 `EXTRA_SCHOOL_DOMAINS`와 합쳐 학교 키를 정한다.
- **생성 목록 `schools.tsv` (약 400줄)**: 학교 키 → 표시 이름. 교육통계서비스(KESS) 고등교육기관 자료의 스냅샷과 손 관리 목록으로 `scripts/schools/build.py`가 만든다. 손으로 고치지 않는다.

로그인 본인 정보(`member`)에 `schoolName`을 더하고, 헤더 칩은 `schoolName ?? school`을 보여준다.

관제탑 프로토타입(scratchpad)으로 확인한 수치:
- 운영 중인 4년제·산업대·교대·전문대 324곳 중 321곳은 KESS 홈페이지로 이름을 받는다. 홈페이지가 빈칸인 3곳은 손 관리 목록으로 채워 324곳 모두 이름이 있다.
- 서로 다른 학교인데 표시 이름이 같은 경우는 0건이다.
- 가장 긴 표시 이름은 17자다(한국개발연구원국제정책대학원대학교).

## Technical Context

- 기술: Java 21, Spring Boot 4.1.2, React/Vite/TS.
- 새 라이브러리와 DB 변경은 없다. 학교 이름은 저장하지 않는다(spec Clarifications 3).
- 생성 스크립트는 Python 3 표준 라이브러리만 쓴다. 저장소에 이미 `load/*.py`와 `docs/overnight/checks.py`가 있다. 서비스 실행에는 쓰지 않는다.
- 기존 코드를 쓴다.
  - `SchoolDomains`: 묶음 형식 검사(키 중복, 도메인 중복, 하위 도메인 겹침, `ac.kr` 금지, 253자)
  - `Keys.normalize`
  - `MemberView`, `AuthResponse`
  - 프론트 `Header`, `mocks/school.ts`
- 원자료와 라이선스는 결정 1에 적었다.

## Constitution Check

- **I. 범위 상한**: MVP 밖이다.
  - 009에서 미룬 표시를 마무리하는 일이다.
  - 성균관·이화·한동·상명 학생이 가입하지 못하는 문제를 정식 공개 전에 고친다.
  - 카드 이름, 한글 검색, 캠퍼스 구분, 폐교 차단은 뺐다(spec Assumptions).
  - 통과.
- **II. 측정**: 성능 주장이 없다. 목록은 400줄이고 기동할 때 한 번 읽는다. 해당 없음.
- **III. 설명 가능**: 아래 결정마다 대안과 이유를 적었다. 통과.
- **IV. 핵심 로직 테스트**: 학교 키 판정은 공구 참여 범위(009)를 정하는 규칙이다. 묶음 사례 테스트(결정 7의 1)를 `(핵심 로직)`으로 표시한다.

## 결정 (research)

### 1. 원자료와 라이선스 (spec Assumptions의 열린 항목)

- **원자료**: KESS "고등교육기관 주소록" 2026(조사 기준 2026-04-01, 추출 2026-08-26). 쓰는 열은 학교종류, 학교명, 본분교, 학교상태, 홈페이지다.
  - 같은 기관의 "대학 데이터셋 학교별(상반기) 2026" 파일에 같은 열이 있으면 그 파일을 쓴다. 공공데이터포털에 등록된 데이터셋이기 때문이다. 구현 첫 단계에서 열을 확인한다.
- **라이선스 근거** (조사 2 원문으로 관제탑이 확인)
  - 공공데이터포털 15139277 "교육부_교육통계서비스_대학_데이터셋"
    - "이용허락범위 제한 없음"
    - 제공형태가 "기관자체에서 다운로드(제공데이터URL기재)"이고, URL이 KESS 데이터셋 페이지다.
    - 업데이트 주기는 "수시 (자동 갱신)"다.
    - 그래서 등록일이 2024년이어도 KESS에 올라오는 2026 파일에 같은 조건이 걸린다.
  - KESS "공공데이터 이용정책": "공공데이터법에 따라 누구나 이용가능하고, 영리 목적의 이용을 포함한 자유로운 활용이 보장됩니다."
  - KESS "지적재산보호정책"의 "데이터베이스 구축에 이용하는 것… 금지"는 사이트 게시물(문서·영상) 전반의 일반 조항이다. 공공데이터에는 위의 이용정책이 따로 있어 그쪽을 따른다.
- 파일 머리에 출처 기관, 자료 이름, 기준일, 이용 조건 링크를 적는다.
- **대안**
  - 공공데이터포털 표준데이터(15107736)·대교협 GW API(15158665): 기준연도가 2025라 2026 통합(강원·목포·원광)이 빠진다. 홈페이지 빈칸 보충의 출처로만 쓴다.
  - ROR(CC0): 한국 학교 도메인이 161곳뿐이다. 통합 관계의 근거로 손 관리 목록 출처 칸에만 쓴다.
  - 커리어넷 API: 담당자 승인 키가 필요하고, 내용이 위와 겹친다.
  - 서비스 중 API 호출: spec FR-013이 금지한다. 유니브서트처럼 서비스가 사라지면 같이 멈춘다.

### 2. 파일 세 개와 위치 (FR-004, FR-007, FR-008)

| 파일 | 누가 만드나 | 읽는 곳 |
|---|---|---|
| `scripts/schools/kess-2026-04-01.tsv` | 스크립트(`import`)가 원본 xlsx에서 필요한 열만 뽑는다 | 생성 스크립트 |
| `src/main/resources/school/school-overrides.tsv` | 사람(줄마다 출처) | 백엔드 `SchoolDomains`, 생성 스크립트 |
| `src/main/resources/school/schools.tsv` | 스크립트(`build`) | 백엔드 `SchoolNames` |

- 형식은 [contracts/school-name-change.md](contracts/school-name-change.md)에 있다.
- 스냅샷은 고등교육기관 행만 남긴다(대학원 과정 행 제외). 500행 안팎이다.
- `build.py --check`는 다시 만든 결과가 저장소 파일과 다르면 0이 아닌 값으로 끝난다(US3 수락 1). Gradle 테스트에는 넣지 않는다. 반년마다 갱신할 때와 이 파일을 고친 PR을 검수할 때 돌린다.
- **대안**
  - 손 관리와 생성을 한 파일에 섞기: 다시 만들 때 사람이 쓴 줄을 덮어쓰게 된다.
  - 생성 결과만 커밋하고 원본은 커밋하지 않기: 다시 만들 수 없다(FR-004).
  - 생성기를 Java 테스트로 만들기: xlsx를 읽으려면 POI 같은 의존성이 필요하다. Python 표준 라이브러리(zipfile, xml)로 충분하다.

### 3. 표시 이름 만들기 (FR-001, FR-005, FR-006)

- **대상 행**: 학교상태가 `폐교`가 아닌 것.
  - 포함하는 학교종류: 대학교, 산업대학, 교육대학, 전문대학, 기능대학, 사이버대학, 방송통신대학교, 기술대학, 원격대학, 각종대학, 전공대학, 사내대학.
  - 학교명이 "대학원대학교"로 끝나는 대학원 행도 넣는다.
- **키**: 홈페이지 주소에서 호스트를 꺼낸다(`http(s)://`, `www.`, 경로 제거).
  1. 손 관리 목록의 도메인과 같거나 그 하위 도메인이면 그 행의 학교 키다.
  2. 아니면 `ac.kr` 규칙(`SchoolDomains`와 같은 정규식)을 쓴다.
  3. 둘 다 아니면 경고만 내고 건너뛴다. 예: 사내대학의 `co.kr`, 오타 `hoseo.ac.rk`.
- **같은 키에 여러 행**: 캠퍼스나 본교·분교가 키를 같이 쓰는 경우다. 본교(제1캠퍼스) 행의 이름을 쓴다. 그래서 고려대 세종과 홍익대 세종은 본교 이름이 된다.
- **분교가 본교와 다른 키를 가지면** 경고를 낸다. 손 관리 목록에 표시 이름이 있어야 한다. 지금은 `kku.ac.kr`과 `dongguk.ac.kr` 둘이다.
- **줄임 규칙** (위에서부터 처음 맞는 것)
  1. 예외표 (KESS 정식 이름으로 찾는다)
     - 한국과학기술원 → KAIST, 광주과학기술원 → GIST, 대구경북과학기술원 → DGIST, 울산과학기술원 → UNIST, 포항공과대학교 → 포스텍
     - 한국체육대학교 → 한체대, 한국기술교육대학교 → 코리아텍, 한국예술종합학교 → 한예종, 한국방송통신대학교 → 방송대, 국립금오공과대학교 → 금오공대, 인하공업전문대학 → 인하공전
  2. 이름이 "대학원대학교"로 끝나면 정식 이름을 그대로 쓴다.
  3. 앞의 "국립"을 뗀다. 국립공주대학교 → 공주대. 경상국립대·한경국립대처럼 가운데 있는 국립은 남는다.
  4. 끝말을 바꾼다: 여자대학교 → 여대, 교육대학교 → 교대, 과학기술대학교 → 과기대, 외국어대학교 → 외대, 대학교 → 대
  5. 그 밖에는 정식 이름(한국폴리텍대학, 명지전문대학 등)
  - 예외표는 `build.py` 안에 둔다.
  - 조사 목록과 줄임이 다른 학교는 14개다. 학생들이 다 아는 6개만 예외표에 넣고(사용자 확인 2026-12-18 "2 추천대로"), 나머지 8개는 규칙 결과를 쓴다. 예: 명지전문대학, 사이버한국외대, 과학기술연합대학원대학교.
  - 공사·육사·해사는 사관학교라 KESS에 없어 목록에 들어오지 않는다. 그래서 따로 처리하지 않는다.
- **이름이 없는 키** (FR-006): 폐교(KESS 상태)와 KESS에 없는 기관(병원, 원격교육원, 사관학교)은 목록에 없다. 그래서 따로 빼는 목록이 필요 없다.
- **표시 이름 겹침**: 서로 다른 키가 같은 표시 이름이면 스크립트가 실패한다. 손 관리 목록에서 묶거나 이름을 정해 푼다. 예: 고신대 `kosin`·`kucm`, 상명대 `smu`·`smuc`, 이화여대 `ewha`·`ewhamed`는 묶었다.

### 4. 같은 학교 묶음과 대표 키 (FR-007, FR-009, FR-010, FR-011)

- **대표 키 규칙**
  - 그 학교의 KESS 홈페이지 키다(사용자 확인 2026-12-18 "1 ㅇㅇ"). 예: 성균관 `skku.edu`, 동국 `dongguk.edu`, 숭실 `ssu.ac.kr`, 순천 `sunchon.ac.kr`.
  - 이미 회원이나 공구가 쓰는 키가 있으면 그 키를 쓴다. 지금 실서버는 `khu.ac.kr`뿐이고, 경희대는 묶음이 없어 그대로다.
- **첫 목록 34줄**: [contracts](contracts/school-name-change.md#첫-손-관리-목록)에 있다.
  - ac.kr 밖 7: 성균관, 이화, 한동, 상명, 숭실사이버, 동국, 전주교대
  - 학생 별칭 8: 숭실, 부경, 창원, 순천, 숙명, 영남, 충북, 계명
  - 통합 5: 강원, 경상국립, 경국, 한경국립, 원광
  - 같은 학교 두 홈페이지 8: 전남, 신경주, 나주, 경북과학, 수원여, 영진사이버, 한국전통문화, 고신
  - 이름만 정하는 것 6: 건국대 글로컬, 동국대 WISE, 폴리텍, 목포해양대, 켄텍, 대구공업대
- **분교 전용 키**(`kku.ac.kr`, `dongguk.ac.kr`)는 자기만 든 한 줄로 둔다. 그래서 본교와 다른 학교다.
- **`SchoolDomains` 변경**
  - 기동할 때 classpath의 `school/school-overrides.tsv`를 읽어 묶음을 만든다.
  - `EXTRA_SCHOOL_DOMAINS` 묶음을 같은 맵에 더한다.
  - 기존 검사(키 중복, 도메인 중복, 하위 도메인 겹침, 키가 다른 묶음의 도메인)를 합친 결과에 그대로 돌린다. 겹치면 기동이 실패하고, 메시지에 어느 쪽(파일 줄 번호, 환경변수)인지 적는다.
  - 도메인이 하나뿐이고 그게 키 자신인 `ac.kr` 줄은 규칙과 결과가 같아 묶음에 넣어도 동작이 같다. 따로 빼지 않는다.
- **대안**
  - 묶음을 환경변수에만 두기: 34줄을 한 줄에 넣어야 하고, 리뷰와 테스트가 안 된다. 사용자가 저장소를 골랐다.
  - 환경변수로 파일 묶음 덮어쓰기: 사용자 확인 기본값 1(더하기만, 겹치면 실패)을 따른다.
  - 같은 학교 별칭을 swot/Hipo에서 자동으로 묶기: 학생이 실제로 쓰는지 근거가 없는 옛 도메인이 대부분이다. 묶지 않으면 지금처럼 별도 키로 가입된다(이름 없음). 쓰는 학생이 나오면 손 관리 목록에 더한다(사용자 확인 2026-12-18 "3 그대로").
    - 조사 목록에서 묶지 않은 별칭은 약 70개 학교 몫이다. 예: `kyunghee.ac.kr`, `chonbuk.ac.kr`, `kyungpook.ac.kr`.
    - 별칭이 아닌 것도 섞여 있다. 예: `solbridge.ac.kr`(우송대 안 경영대학), `idas.ac.kr`(홍익대 디자인대학원).

### 5. 백엔드

- **`SchoolNames`** (`com.camgong.auth`, `@Component`)
  - 기동할 때 `school/schools.tsv`를 읽어 `Map<String, String>`(키 → 표시 이름)을 만든다.
  - `Optional<String> nameOf(String school)`
  - 형식이 틀리거나 파일이 없으면 기동이 실패한다. `#` 줄과 빈 줄은 건너뛴다.
- **`MemberView`**: `MemberView(Long id, String displayName, String school, String schoolName, boolean operator)`
  - `of(Member, Operator, SchoolNames)`로 만든다.
  - 쓰는 곳은 세 군데다: `SignupService`(가입 확인), `LoginService`(로그인), `AuthController.me`(`CurrentMember`로 만든다).
- `schoolName`은 이름이 없으면 `null`이다. JSON에 `"schoolName": null`로 나간다. 지금 기본 직렬화처럼 null 필드를 빼지 않는다.
- `CurrentMember`와 세션은 바꾸지 않는다. 이름은 응답을 만들 때 찾는다.

### 6. 프론트

- `shared/api/types.ts` `Member`에 `schoolName: string | null`을 더한다.
- `Header`: `{member?.school && <span className={s.school}>{member.schoolName ?? member.school}</span>}`
- `Shell.module.css` `.school`
  - `white-space: nowrap; overflow: hidden; text-overflow: ellipsis; min-width: 0`
  - 헤더가 줄을 바꾸지 않도록 학교 칩이 남은 폭 안에서 줄어들게 한다. 칩을 `flex: 0 1 auto`인 감싸개 안에 두는 식이다.
  - 360px 폭에 17자 이름을 넣어 로고와 알림 버튼이 한 줄에 남는지 본다(SC-006).
- 화면 읽기 프로그램은 잘린 글자가 아니라 텍스트 전체를 읽는다. 따로 `aria-label`을 둘 필요가 없다.
- **목**
  - `mocks/school.ts`에 작은 이름표를 둔다(`snu.ac.kr` → 서울대, `skku.edu` → 성균관대 등). 없는 키는 `null`이다.
  - `toMember`가 `schoolName`을 넣는다.
  - 기존 `auth.test.ts`·`school.test.ts`의 기대값에 `schoolName`을 더한다. 기존 시드 `school.ac.kr`은 `null`이다.

### 7. 테스트 (FR-015)

1. **`SchoolDomainsTest`** `(핵심 로직)`: 저장소 목록으로 만든 인스턴스로 확인한다.
   - `g.skku.edu`와 `skku.edu` → `skku.edu`
   - `soongsil.ac.kr`과 `ssu.ac.kr` → `ssu.ac.kr`
   - `sm.ac.kr` → `sookmyung.ac.kr`
   - `gwnu.ac.kr`과 `kangnung.ac.kr` → `kangwon.ac.kr`
   - `gs.cwnu.ac.kr` → `changwon.ac.kr`
   - `kku.ac.kr` ≠ `konkuk.ac.kr`
   - `ewhain.net` → `ewha.ac.kr`
   - 환경변수 묶음이 파일과 겹치면 기동 실패, 겹치지 않으면 더해진다.
   - 경계 입력의 현재 동작은 018 전에 따로 고정했다(#52).
2. **`SchoolNamesTest`**
   - 아는 키 → 표시 이름, 모르는 키 → empty.
   - 헷갈리는 키 짝(spec Edge Cases)이 기대한 이름이다.
   - 예외표가 규칙보다 먼저다. `knsu.ac.kr` → 한체대, `kumoh.ac.kr` → 금오공대.
   - `seonam.ac.kr`·`aumc.ac.kr`은 이름이 없다.
3. **`SchoolDataTest`** (파일 무결성)
   - `schools.tsv`의 모든 키 `k`에 대해 `schoolOf("a@" + k)`가 `k`다. 이 하나로 `cs.snu.ac.kr`, `ac.kr`, 묶음 없는 `ac.kr` 밖 키, 묶음의 대표가 아닌 키가 모두 걸린다.
   - 키 중복이 없다. 이름이 비지 않고 앞뒤 공백이 없다. 서로 다른 키의 표시 이름이 같지 않다.
   - 손 관리 목록의 모든 줄에 출처가 있다. 줄 수는 40 이하다.
   - 손 관리 목록의 모든 대표 키가 `schools.tsv`에 있다.
4. **통합 테스트**
   - 가입 확인과 로그인 응답, `/api/auth/me`에 `schoolName`이 들어간다.
     - 테스트 회원 `@school.ac.kr`은 `null`이다.
     - `@khu.ac.kr`로 가입하면 "경희대"다.
   - `@g.skku.edu` 가입 확인 → `member.school = "skku.edu"`
   - `soongsil.ac.kr` 회원이 연 공구에 `ssu.ac.kr` 회원이 참여할 수 있다.
5. **프론트 `Header.test.tsx`**
   - `schoolName`이 있으면 그 이름을 보여준다.
   - `null`이면 `school`을 보여준다.
   - 비로그인이면 칩이 없다.
   - 칩에 말줄임 클래스가 있다.

### 8. 배포 전 확인과 문서 (FR-009, 관제탑)

- **배포 직전**: 실서버에서 회원·공구의 학교 키를 센다. 손 관리 목록에서 대표가 아닌 도메인과 같은 키가 0건이어야 한다. 쿼리는 [contracts](contracts/school-name-change.md#배포-전-확인)에 있다.
- **문서** (구현 시작 직전에 관제탑이 push한다)
  - `docs/deploy-checklist.md` 9·41행: `EXTRA_SCHOOL_DOMAINS`는 저장소 목록에 묶음을 더할 때만 쓴다. 겹치면 기동 실패다.
  - `docs/deploy-checklist.md` 27행: 018로 해결했다고 적는다.
  - `deploy/.env.example` 주석을 같은 내용으로 고친다.
  - `specs/002-login-signup/contracts/auth-api.md`: `member` 응답에 `schoolName`을 더한다.
  - `specs/009-school-scope/spec.md` 104행 뒤에 "→ 018에서 헤더 이름 표시"를 적는다.

## 나눔과 순서

1. **백엔드(3c)**: 결정 1~5와 7의 1~4. 원본 확인 → 스냅샷 → `build.py` → 두 파일 → `SchoolDomains`·`SchoolNames`·`MemberView` → 테스트.
2. **프론트(e4)**: 결정 6과 7의 5. 계약(`schoolName: string | null`)이 고정돼 있어 1과 함께 시작할 수 있다.
3. **관제탑**: 결정 8의 문서. 구현 시작 직전에 push한다.
4. 둘 다 머지하고 배포 전 확인(결정 8)을 한 뒤 배포한다. 실서버 확인은 아래 검증 7이다.

## 검증

1. `python3 scripts/schools/build.py --check`가 0으로 끝난다. 원본 xlsx로 `import`부터 다시 해도 같다.
2. 백엔드 전체 테스트를 돌리고 결정 7의 1~4를 확인한다.
3. 프론트 `npm test`의 "Test Files"·"Tests" 줄과 FAIL 파일을 보고한다. 목 e2e도 돌린다.
4. 로컬에서 `@khu.ac.kr`로 가입하면 헤더에 "경희대"가 보인다.
5. 로컬에서 `@g.skku.edu`로 가입할 수 있고, 헤더에 "성균관대"가 보인다.
6. 360px 폭(브라우저 기기 모드)에서 긴 이름을 넣은 목 회원의 헤더가 한 줄이다.
7. **배포 뒤**
   - 사용자 폰에서 헤더에 "경희대"가 보인다.
   - `/api/auth/me` 응답에 `schoolName`이 있다.

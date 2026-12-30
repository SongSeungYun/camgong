# 변경 계약: 학교 이름과 학교 파일 (018)

바뀌는 것만 적는다. 원본 계약은 `specs/002-login-signup/contracts/auth-api.md`와 `specs/009-school-scope/contracts/school-api.md`다.

## API: `member.schoolName`

`member`를 돌려주는 세 응답에 `schoolName`을 더한다. 나머지 필드와 오류는 그대로다.
- `POST /api/auth/verify` (가입 확인)
- `POST /api/auth/login`
- `GET /api/auth/me`

```json
{ "member": { "id": 12, "displayName": "홍길동", "school": "snu.ac.kr", "schoolName": "서울대", "operator": false } }
```

| 필드 | 타입 | 뜻 |
|------|------|----|
| `schoolName` | `string \| null` | `school` 키의 표시 이름(줄임 이름, 없으면 정식 이름). 학교 목록에 없는 키면 `null`이다. 필드는 늘 있다 |

- `school`은 바뀌지 않는다. 그 값은 지금처럼 학교 키다.
- 이름은 저장하지 않는다. 응답을 만들 때 학교 목록에서 찾는다. 목록이 바뀌면 다음 응답부터 바뀐 이름이 나간다.
- 공구 목록·상세, `GET /api/schools`는 이 변경에서 바뀌지 않았다(카드의 이름은 범위 밖). 검색의 이름은 뒤에 009 계약에서 더했다.

## 화면

| 곳 | 보이는 것 |
|----|-----------|
| 헤더 "캠공" 옆 학교 칩 | `schoolName`, `null`이면 `school`. 비로그인이면 칩이 없다(지금과 같다). 넘치면 말줄임표로 자르고 헤더는 한 줄을 지킨다 |

## 학교 키 규칙의 변경 (009 plan 결정 1)

- 저장소의 손 관리 목록 묶음을 먼저 보고, 아니면 `ac.kr` 규칙을 쓴다. 지금은 운영 설정 묶음만 본다.
- 운영 설정 `EXTRA_SCHOOL_DOMAINS`는 형식이 같고, 저장소 묶음에 **더한다**.
- 기동이 실패하는 경우 (같은 검사를 파일과 운영 설정을 합친 결과에 돌린다)
  - 운영 설정 키가 파일 키와 같다
  - 운영 설정 도메인이 파일 묶음의 도메인과 같다
  - 한쪽이 다른 쪽의 하위 도메인이다
  - 키가 다른 묶음의 도메인이다
- 실패 메시지는 겹친 쪽을 적는다(파일 몇째 줄, 운영 설정).
- 가입 신청에서 "대학 메일이 아니다"로 막히던 아래 도메인이 학교 메일이 된다: `skku.edu`(와 `g.skku.edu`), `ewhain.net`, `handong.edu`, `sangmyung.kr`, `kcu.ac`, `dongguk.edu`, `jnue.kr`.

## 파일

### `src/main/resources/school/school-overrides.tsv` (손 관리)

```
# 손 관리 학교 항목(018). 공공데이터로 못 만드는 것만 둔다. …
skku.edu	skku.edu		KESS 홈페이지 skku.edu, 학생 g.skku.edu(하위 도메인)
kku.ac.kr	kku.ac.kr	건국대 글로컬	KESS 분교 www.kku.ac.kr
```

- UTF-8, 탭 구분, 한 줄에 한 학교. `#`으로 시작하는 줄과 빈 줄은 건너뛴다.
- 열 네 개
  1. **학교 키**: 소문자 도메인 형식
  2. **도메인**: 쉼표로 구분하고 하나 이상. 하위 도메인도 그 학교다.
  3. **표시 이름**: 비우면 생성 목록의 이름을 쓴다.
  4. **출처**: 비우면 안 된다.
- 열 수가 4가 아니거나 출처가 비면 기동이 실패하고, 생성 스크립트도 실패한다.
- 줄은 40개 이하다(spec SC-004). 넘으면 테스트가 실패한다.

### `src/main/resources/school/schools.tsv` (생성)

```
# 생성: scripts/schools/build.py — 손으로 고치지 않는다
# 출처: 교육부·한국교육개발원 교육통계서비스, 고등교육기관 주소록 2026(기준 2026-04-01). 이용 조건: KESS 공공데이터 이용정책 https://kess.kedi.re.kr/post/6662659
# 손 관리: school-overrides.tsv
khu.ac.kr	경희대	경희대학교	대학교
kku.ac.kr	건국대 글로컬	건국대학교	대학교
```

- UTF-8, 탭 구분, 학교 키 순으로 정렬한다.
- 열 네 개
  1. **학교 키**
  2. **표시 이름**
  3. **정식 이름**
  4. **학교종류**: KESS 값이다. 손 관리 이름만 있는 줄은 `손`이다.
- 백엔드는 1·2열만 읽는다. 3·4열은 다시 만들 때 바뀐 부분을 검토하는 데 쓴다.

### `scripts/schools/kess-<기준일>.tsv` (원자료 스냅샷)

- KESS 주소록 xlsx에서 `build.py import`가 뽑는다.
- 고등교육기관 행만 남기고, 열은 조사연도, 학교종류, 학교명, 본분교, 학교상태, 홈페이지 여섯 개다.
- 주소·전화·우편번호는 넣지 않는다.

### 다시 만들기 (반년마다)

```
python3 scripts/schools/build.py import <KESS.xlsx> <내려받은 주소> <내려받은 날>   # 스냅샷 갱신(출처 줄을 머리에 남긴다)
python3 scripts/schools/build.py                             # schools.tsv 다시 쓰기, 경고 출력
python3 scripts/schools/build.py --check                     # 저장소 파일과 같으면 0
```

- 경고가 나오면 손 관리 목록에 줄을 더하거나 그대로 둔다. 경고 대상은 키를 못 만든 홈페이지, 본교와 다른 키의 분교, 홈페이지 빈칸이다.
- 실패하는 경우: 서로 다른 키의 표시 이름이 같거나, 손 관리 목록 형식이 틀리다.
- 바뀐 부분은 PR diff 하나로 검토한다(SC-007).

## 첫 손 관리 목록

32줄(2026-12-24 출처 재확인: 34줄에서 공식 근거가 없는 도메인 6개를 빼 32줄. `jnue.ac.kr`·`cbu.ac.kr`·`kangnung.ac.kr`·`gmu.ac.kr`·`keimyung.ac.kr`·`gntech.ac.kr`은 리다이렉트·DNS·WHOIS·뉴스뿐이었다. 빠진 도메인은 018 전처럼 따로 된 학교 키다). 출처는 파일에 줄마다 적는다. 아래 "같은 학교로 묶는 도메인"에는 키 자신도 들어 있다.

| 무엇 | 학교 키 | 같은 학교로 묶는 도메인 | 표시 이름 |
|------|---------|-------------------------|-----------|
| ac.kr 밖 | `skku.edu` | skku.edu | |
| | `ewha.ac.kr` | ewha.ac.kr, ewhain.net, ewhamed.ac.kr | |
| | `handong.edu` | handong.edu | |
| | `smu.ac.kr` | smu.ac.kr, sangmyung.kr, smuc.ac.kr | |
| | `kcu.ac` | kcu.ac | |
| | `dongguk.edu` | dongguk.edu, dgu.ac.kr | |
| | `jnue.kr` | jnue.kr | |
| 학생 별칭 | `ssu.ac.kr` | ssu.ac.kr, soongsil.ac.kr | |
| | `pknu.ac.kr` | pknu.ac.kr, pukyong.ac.kr | |
| | `changwon.ac.kr` | changwon.ac.kr, cwnu.ac.kr, gc.ac.kr, namhae.ac.kr | |
| | `sunchon.ac.kr` | sunchon.ac.kr, scnu.ac.kr | |
| | `sookmyung.ac.kr` | sookmyung.ac.kr, sm.ac.kr | |
| | `yu.ac.kr` | yu.ac.kr, ynu.ac.kr | |
| | `chungbuk.ac.kr` | chungbuk.ac.kr, cbnu.ac.kr | |
| 통합 | `kangwon.ac.kr` | kangwon.ac.kr, gwnu.ac.kr | |
| | `gknu.ac.kr` | gknu.ac.kr, andong.ac.kr, anu.ac.kr, gpc.ac.kr | |
| | `hknu.ac.kr` | hknu.ac.kr, knuw.ac.kr, pt-hknu.ac.kr | |
| | `wku.ac.kr` | wku.ac.kr, wu.ac.kr | |
| 같은 학교 두 홈페이지 | `jnu.ac.kr` | jnu.ac.kr, chonnam.ac.kr | |
| | `gu.ac.kr` | gu.ac.kr, sgu.ac.kr | |
| | `kgrc.ac.kr` | kgrc.ac.kr, naju.ac.kr | |
| | `kbsc.ac.kr` | kbsc.ac.kr, kbsu.ac.kr | |
| | `swwu.ac.kr` | swwu.ac.kr, swc.ac.kr | |
| | `ycc.ac.kr` | ycc.ac.kr, ycu.ac.kr | |
| | `nuch.ac.kr` | nuch.ac.kr, knuh.ac.kr | |
| | `kosin.ac.kr` | kosin.ac.kr, kucm.ac.kr | |
| 이름만 | `kku.ac.kr` | kku.ac.kr | 건국대 글로컬 |
| | `dongguk.ac.kr` | dongguk.ac.kr | 동국대 WISE |
| | `kopo.ac.kr` | kopo.ac.kr | 폴리텍 |
| | `mmu.ac.kr` | mmu.ac.kr | 목포해양대 |
| | `kentech.ac.kr` | kentech.ac.kr | 켄텍 |
| | `ttc.ac.kr` | ttc.ac.kr | 대구공업대 |

- 구현할 때 줄마다 출처를 다시 확인한다. 근거가 약한 줄은 빼고 PR에 적는다.
  - 출처: 조사 보고서, KESS 행, 공공데이터포털 표준데이터, ROR 통합 관계
  - 빼면 그 도메인은 지금처럼 따로 된 학교 키가 된다.
- 묶음에 든 도메인의 하위 도메인도 그 학교다. 예: `g.skku.edu`, `gs.cwnu.ac.kr`, `s.scnu.ac.kr`.

## 배포 전 확인

학교 키가 이미 회원이나 공구에 들어 있는데, 018 뒤 그 도메인이 다른 대표 키로 묶이면 기존 회원과 새 회원이 다른 학교가 된다. 그래서 배포 직전에 실서버에서 센다.

```
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot camgong -e "SELECT school, COUNT(*) FROM (SELECT school FROM member UNION ALL SELECT school FROM group_buy) s GROUP BY school"'
```

- 아래 목록과 겹치는 키가 없어야 한다. 목록은 손 관리 목록에서 대표가 아닌 도메인이다.
  ```
  grep -v '^#' src/main/resources/school/school-overrides.tsv | awk -F'\t' '{n=split($2,d,","); for(i=1;i<=n;i++) if(d[i]!=$1) print d[i]}'
  ```
- 겹치면 배포를 멈춘다. 그 학교의 대표 키를 사용자가 정한다.
- 실서버 운영 설정 `EXTRA_SCHOOL_DOMAINS`도 본다. 비어 있어야 한다. 값이 있으면 파일과 겹치지 않는지 확인한다.

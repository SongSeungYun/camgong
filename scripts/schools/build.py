#!/usr/bin/env python3
"""학교 이름 목록 만들기(018 plan 결정 1~3). Python 3 표준 라이브러리만 쓴다. 서비스 실행에는 쓰지 않는다.

  build.py import <KESS.xlsx> <내려받은 주소> <내려받은 날>   원본에서 필요한 열만 뽑아 kess-<기준일>.tsv 를 쓴다
  build.py                                                  최신 스냅샷 + 손 관리 목록 → schools.tsv, 경고 출력
  build.py --check                                          다시 만든 결과가 저장소 파일과 같으면 0, 다르면 바뀐 키를 출력하고 1
"""
import re
import sys
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
RESOURCES = HERE.parents[1] / 'src/main/resources/school'
OVERRIDES = RESOURCES / 'school-overrides.tsv'
SCHOOLS = RESOURCES / 'schools.tsv'

# 백엔드 SchoolDomains 와 같은 정규식
DOMAIN = re.compile(r'[a-z0-9-]+(\.[a-z0-9-]+)+')
AC_KR = re.compile(r'(?:[a-z0-9-]+\.)*([a-z0-9-]+)\.ac\.kr')

# 스냅샷 열(contracts). 원본 머리글이 파일마다 달라 이름으로 찾는다.
COLUMNS = {'조사연도': ('조사연도', '연도'), '학교종류': ('학교종류', '학제'), '학교명': ('학교명',),
           '본분교': ('본분교',), '학교상태': ('학교상태',), '홈페이지': ('홈페이지',)}
GRADUATE = {'일반대학원', '특수대학원', '전문대학원'}

# 괄호 앞 학교종류(사이버대학(대학) → 사이버대학)
KINDS = {'대학교', '산업대학', '교육대학', '전문대학', '기능대학', '사이버대학', '방송통신대학교', '기술대학', '원격대학',
         '각종대학', '전공대학', '사내대학'}

# 줄임 예외표(plan 결정 3, 사용자 확인 2026-12-18). KESS 정식 이름으로 찾는다.
SHORT = {'한국과학기술원': 'KAIST', '광주과학기술원': 'GIST', '대구경북과학기술원': 'DGIST', '울산과학기술원': 'UNIST',
         '포항공과대학교': '포스텍', '한국체육대학교': '한체대', '한국기술교육대학교': '코리아텍', '한국예술종합학교': '한예종',
         '한국방송통신대학교': '방송대', '국립금오공과대학교': '금오공대', '인하공업전문대학': '인하공전'}
ENDINGS = [('여자대학교', '여대'), ('교육대학교', '교대'), ('과학기술대학교', '과기대'), ('외국어대학교', '외대'), ('대학교', '대')]


class Fail(Exception):
    pass


def short(name):
    if name in SHORT:
        return SHORT[name]
    if name.endswith('대학원대학교'):
        return name
    s = name.removeprefix('국립')
    for end, to in ENDINGS:
        if s.endswith(end):
            return s[:-len(end)] + to
    return name


def tsv_rows(path):
    """# 줄과 빈 줄을 뺀 (줄 번호, 열 목록). SchoolDomains 처럼 \n 으로만 나눈다."""
    for no, line in enumerate(path.read_text(encoding='utf-8').split('\n'), 1):
        if line.strip() and not line.startswith('#'):
            yield no, line.split('\t')


def read_overrides():
    """학교 키 → (도메인 목록, 표시 이름). 형식 검사는 백엔드 SchoolDomains 가 기동할 때 다시 한다."""
    out = {}
    for no, cols in tsv_rows(OVERRIDES):
        if len(cols) != 4:
            raise Fail(f'{OVERRIDES.name}:{no}: 열이 4개가 아니다({len(cols)})')
        key, domains, name, source = cols
        if not source.strip():
            raise Fail(f'{OVERRIDES.name}:{no}: 출처가 비었다')
        doms = domains.split(',')
        if not DOMAIN.fullmatch(key) or not all(DOMAIN.fullmatch(d) for d in doms):
            raise Fail(f'{OVERRIDES.name}:{no}: 도메인 형식이 아니다')
        if key in out:
            raise Fail(f'{OVERRIDES.name}:{no}: 같은 키가 두 줄에 있다: {key}')
        out[key] = (doms, name)
    return out


def school_key(host, group):
    """SchoolDomains.schoolOf 와 같은 순서: 묶음(점 경계)이 먼저, 아니면 ac.kr 규칙."""
    d = host
    while d is not None:
        if d in group:
            return group[d]
        rest = d.split('.', 1)[1]
        d = rest if '.' in rest else None
    m = AC_KR.fullmatch(host)
    return m.group(1) + '.ac.kr' if m else None


def host_of(url):
    h = url.strip().lower()
    h = re.sub(r'^[a-z]+://', '', h)
    h = re.split(r'[/:?#]', h, maxsplit=1)[0]
    return h.removeprefix('www.')


def latest_snapshot():
    snaps = sorted(HERE.glob('kess-*.tsv'))
    if not snaps:
        raise Fail('scripts/schools/kess-*.tsv 스냅샷이 없다(build.py import 먼저)')
    return snaps[-1]


def build():
    """(schools.tsv 내용, 경고 목록)."""
    overrides = read_overrides()
    group = {d: key for key, (doms, _) in overrides.items() for d in doms}
    snapshot = latest_snapshot()
    rows = list(tsv_rows(snapshot))
    head, rows = rows[0][1], rows[1:]
    col = {name: head.index(name) for name in COLUMNS}
    warnings = []
    picked = {}   # 키 → (순위, 줄 번호, 학교명, 학교종류)
    unkeyed = {}  # 학교명 → 경고. 다른 캠퍼스 행으로 키를 받은 학교는 경고하지 않는다
    for no, r in rows:
        kind, name, campus, status, url = (r[col[c]] for c in ('학교종류', '학교명', '본분교', '학교상태', '홈페이지'))
        if status == '폐교':
            continue
        if kind.split('(')[0] not in KINDS and not name.endswith('대학원대학교'):
            continue
        host = host_of(url)
        key = school_key(host, group) if DOMAIN.fullmatch(host) else None
        if key is None:
            unkeyed.setdefault(name, f'홈페이지 빈칸: {name}' if not host else f'키를 못 만든 홈페이지: {name} {url}')
            continue
        # 같은 키를 여러 행이 쓰면 본교 제1캠퍼스 > 다른 본교 > 분교, 같으면 앞 줄
        rank = 0 if campus == '본교(제1캠퍼스)' else 1 if campus.startswith('본교') else 2
        if key not in picked or (rank, no) < picked[key][:2]:
            picked[key] = (rank, no, name, kind)
    named = {name for _, _, name, _ in picked.values()}
    warnings += [w for name, w in unkeyed.items() if name not in named]
    names = {k: [short(name), name, kind] for k, (rank, no, name, kind) in picked.items()}
    for k, (rank, _, name, _) in sorted(picked.items()):
        if rank == 2:
            warnings.append(f'본교와 다른 키의 분교: {k} {name}')
    for key, (_, name) in overrides.items():
        if name:
            names.setdefault(key, [name, name, '손'])[0] = name
        elif key not in names:
            raise Fail(f'{OVERRIDES.name}: 대표 키 {key} 의 이름이 스냅샷에 없다. 표시 이름을 적는다')
    by_name = {}
    for k in sorted(names):
        by_name.setdefault(names[k][0], []).append(k)
    dups = {n: ks for n, ks in by_name.items() if len(ks) > 1}
    if dups:
        raise Fail('서로 다른 키의 표시 이름이 같다: ' + '; '.join(f'{n} {ks}' for n, ks in dups.items()))
    lines = ['# 생성: scripts/schools/build.py — 손으로 고치지 않는다',
             *[f'# {line[1:].strip()}' for line in snapshot.read_text(encoding='utf-8').splitlines()
               if line.startswith('# 출처') or line.startswith('# 이용 조건')],
             f'# 스냅샷: scripts/schools/{snapshot.name}',
             '# 손 관리: school-overrides.tsv',
             '# 열: 학교 키 / 표시 이름 / 정식 이름 / 학교종류(손 = 손 관리 목록에만 있는 이름)']
    lines += ['\t'.join([k] + names[k]) for k in sorted(names)]
    return '\n'.join(lines) + '\n', warnings


def check():
    new, _ = build()
    old = SCHOOLS.read_text(encoding='utf-8') if SCHOOLS.exists() else ''
    if new == old:
        print('schools.tsv: 같다')
        return 0
    a = {l.split('\t')[0]: l for l in old.splitlines() if not l.startswith('#')}
    b = {l.split('\t')[0]: l for l in new.splitlines() if not l.startswith('#')}
    for k in sorted(a.keys() | b.keys()):
        if a.get(k) != b.get(k):
            print(f'- {a[k]}' if k in a else '', f'+ {b[k]}' if k in b else '', sep='\n' if k in a and k in b else '')
    if all(a.get(k) == b.get(k) for k in a.keys() | b.keys()):
        print('schools.tsv: 머리 주석이 다르다')
    return 1


# --- import: xlsx 첫 시트 → 스냅샷 ---

NS = '{http://schemas.openxmlformats.org/spreadsheetml/2006/main}'


def xlsx_rows(path):
    z = zipfile.ZipFile(path)
    shared = []
    if 'xl/sharedStrings.xml' in z.namelist():
        for si in ET.fromstring(z.read('xl/sharedStrings.xml')).iter(NS + 'si'):
            shared.append(''.join(t.text or '' for t in si.iter(NS + 't')))
    for row in ET.fromstring(z.read('xl/worksheets/sheet1.xml')).iter(NS + 'row'):
        cells = {}
        for c in row.iter(NS + 'c'):
            letters = re.match(r'[A-Z]+', c.get('r')).group()
            idx = 0
            for ch in letters:
                idx = idx * 26 + ord(ch) - 64
            v = c.find(NS + 'v')
            if c.get('t') == 'inlineStr':
                val = ''.join(t.text or '' for t in c.iter(NS + 't'))
            elif v is None:
                val = ''
            elif c.get('t') == 's':
                val = shared[int(v.text)]
            else:
                val = v.text
            cells[idx - 1] = re.sub(r'\s+', ' ', val).strip()
        yield [cells.get(i, '') for i in range(max(cells) + 1)] if cells else []


def import_xlsx(src, url, downloaded):
    rows = list(xlsx_rows(src))
    notes, col = [], None
    for i, r in enumerate(rows):
        names = [c.strip() for c in r]
        found = {k: next((names.index(a) for a in aliases if a in names), None) for k, aliases in COLUMNS.items()}
        if all(v is not None for v in found.values()):
            col, body = found, rows[i + 1:]
            break
        notes += [c for c in r if c]
    if col is None:
        raise Fail('머리글(' + ', '.join(COLUMNS) + ')을 찾지 못했다')
    date = next((m for n in notes for m in [re.search(r'기준일\s*:\s*(\d{4})\.\s*(\d+)\.\s*(\d+)', n)] if m), None)
    if date is None:
        raise Fail('조사기준일을 찾지 못했다')
    day = f'{date[1]}-{int(date[2]):02d}-{int(date[3]):02d}'
    out = [f'# 출처: 교육부·한국교육개발원 교육통계서비스(KESS) {Path(src).name}(기준 {day})',
           f'# 내려받은 곳: {url} ({downloaded})',
           '# 이용 조건: 공공데이터포털 15139277 "이용허락범위 제한 없음", KESS 공공데이터 이용정책 https://kess.kedi.re.kr/post/6662659',
           *[f'# 원본 머리: {n}' for n in notes],
           '# 고등교육기관 행만 남긴다(대학원 과정 행은 대학원대학교만). 주소·전화는 넣지 않는다.',
           '\t'.join(COLUMNS)]
    kept = 0
    for r in body:
        r = r + [''] * (max(col.values()) + 1 - len(r))
        vals = [r[col[k]].replace('\t', ' ') for k in COLUMNS]
        if not vals[2]:
            continue
        if vals[1] in GRADUATE and not vals[2].endswith('대학원대학교'):
            continue
        out.append('\t'.join(vals))
        kept += 1
    dst = HERE / f'kess-{day}.tsv'
    dst.write_text('\n'.join(out) + '\n', encoding='utf-8')
    print(f'{dst.name}: {kept}행')


def main(args):
    try:
        if args[:1] == ['import'] and len(args) == 4:
            import_xlsx(*args[1:])
            return 0
        if args == ['--check']:
            return check()
        if not args:
            text, warnings = build()
            SCHOOLS.write_text(text, encoding='utf-8')
            for w in warnings:
                print('경고:', w)
            print(f'schools.tsv: {sum(1 for l in text.splitlines() if not l.startswith("#"))}줄, 경고 {len(warnings)}')
            return 0
        print(__doc__)
        return 2
    except Fail as e:
        print('실패:', e, file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))

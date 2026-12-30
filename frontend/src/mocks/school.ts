// 009 가입 도메인 → 학교 키(plan 결정 1). 서버 SchoolDomains.schoolOf와 같은 순서로 판정한다(018 T014).
// 목의 묶음은 서버 저장소 목록(school-overrides.tsv)·테스트 설정에서 고른 고정 예시다(운영은 저장소 목록 + EXTRA_SCHOOL_DOMAINS).
const GROUPS: Record<string, string> = { 'skku.edu': 'skku.edu', 'g.skku.edu': 'skku.edu', 'sogang.ac.kr': 'sogang.ac.kr', 'sg.ac.kr': 'sogang.ac.kr' }
const DOMAIN = /^[a-z0-9-]+(\.[a-z0-9-]+)+$/
const AC_KR = /^(?:[a-z0-9-]+\.)*([a-z0-9-]+)\.ac\.kr$/

/** 왼쪽 라벨을 뗀 상위 도메인. 점이 없는 마지막 라벨이면 null */
const parent = (d: string) => {
  const p = d.slice(d.indexOf('.') + 1)
  return p.indexOf('.') > 0 ? p : null
}

/** 받지 않는 도메인이면 null. @가 정확히 하나이고 도메인 형식이어야 한다 */
export function schoolOf(email: string): string | null {
  const key = email.trim().toLowerCase()
  const at = key.indexOf('@')
  if (at <= 0 || key.lastIndexOf('@') !== at) return null
  const domain = key.slice(at + 1)
  if (!DOMAIN.test(domain)) return null
  for (let d: string | null = domain; d; d = parent(d)) if (GROUPS[d]) return GROUPS[d]
  const m = AC_KR.exec(domain)
  return m ? `${m[1]}.ac.kr` : null
}

// 018 학교 표시 이름(서버 schools.tsv의 작은 예시). 없는 키는 null이다(시드 school.ac.kr 포함)
const NAMES: Record<string, string> = {
  'snu.ac.kr': '서울대',
  'snue.ac.kr': '서울교대',
  'khu.ac.kr': '경희대',
  'skku.edu': '성균관대',
  'sogang.ac.kr': '서강대',
  'kdis.ac.kr': '한국개발연구원국제정책대학원대학교', // 17자, 헤더 한 줄 확인용(SC-006)
}
export const namedSchools = (): string[] => Object.keys(NAMES)
export const schoolNameOf = (school: string): string | null => NAMES[school] ?? null

export const NOT_UNIVERSITY = '대학 메일로만 가입할 수 있습니다.'

import { beforeEach, expect, test } from 'vitest'
import { ApiError, get, post } from '../shared/api/client'
import { mockState } from './state'

beforeEach(() => mockState.reset())

const err = async (p: Promise<unknown>): Promise<ApiError> => {
  try {
    await p
  } catch (e) {
    return e as ApiError
  }
  throw new Error('거부될 것으로 기대했지만 성공했다')
}

test('목 인증이 계약 모양으로 응답한다', async () => {
  expect(await err(get('/api/auth/me'))).toMatchObject({ status: 401, code: 'UNAUTHENTICATED' })
  expect(await err(post('/api/auth/login', { email: 'organizer@school.ac.kr', password: 'x' }))).toMatchObject({ status: 401, code: 'INVALID_CREDENTIALS' })
  expect(await post('/api/auth/login', { email: 'organizer@school.ac.kr', password: 'password1234' })).toEqual({ member: { id: 1, displayName: '개설자', school: 'school.ac.kr', schoolName: null, operator: false } })
  expect(await get('/api/auth/me')).toEqual({ member: { id: 1, displayName: '개설자', school: 'school.ac.kr', schoolName: null, operator: false } })
  expect(await post('/api/auth/logout')).toBeUndefined()
  expect(await err(get('/api/auth/me'))).toMatchObject({ status: 401 })
})

test('5회 실패하면 LOGIN_LOCKED + retryAt', async () => {
  for (let i = 0; i < 5; i++) await err(post('/api/auth/login', { email: 'a@school.ac.kr', password: 'x' }))
  const e = await err(post('/api/auth/login', { email: 'organizer@school.ac.kr', password: 'password1234' }))
  expect(e).toMatchObject({ status: 429, code: 'LOGIN_LOCKED' })
  expect(typeof e.extra.retryAt).toBe('string')
})

test('가입(이메일만) → 재발송 한도 → 인증 폼 검증(토큰 미소진) → 로그인된 상태', async () => {
  const email = 'new@school.ac.kr'
  const v = { displayName: '새내기', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  expect(await err(post('/api/auth/signup', { email: 'x@gmail.com' }))).toMatchObject({ status: 400, fieldErrors: [{ field: 'email' }] })
  expect(await post('/api/auth/signup', { email })).toMatchObject({ email })
  expect(mockState.pending[0]).not.toHaveProperty('password') // 신청에서는 이름·비밀번호를 받지 않는다
  expect(await err(post('/api/auth/signup/resend', { email }))).toMatchObject({ status: 429, code: 'TOO_MANY_REQUESTS' })
  expect(await err(post('/api/auth/login', { email, password: v.password }))).toMatchObject({ status: 401, code: 'INVALID_CREDENTIALS' })
  const token = mockState.pending[0]!.token
  // 토큰 오류가 본문 검증보다 먼저
  expect(await err(post('/api/auth/verify', { token: 'nope', ...v }))).toMatchObject({ status: 400, code: 'INVALID_TOKEN' })
  expect(await err(post('/api/auth/verify', { token: 'expired-token', ...v }))).toMatchObject({ status: 410, code: 'TOKEN_EXPIRED' })
  expect(await err(post('/api/auth/verify', { token: 'used-token', ...v }))).toMatchObject({ status: 409, code: 'TOKEN_USED' })
  // 본문 오류는 한 번에 모두, 토큰은 소진되지 않는다
  const bad = await err(post('/api/auth/verify', { token, displayName: 'a', password: 'short', consent: false }))
  expect(bad).toMatchObject({ status: 400 })
  expect(bad.fieldErrors.map((f) => f.field).sort()).toEqual(['consent', 'consentVersion', 'displayName', 'password', 'termsConsent', 'termsVersion'])
  expect(mockState.pending).toHaveLength(1)
  expect(await err(post('/api/auth/verify', { token, ...v, password: 'ㄱ'.repeat(25) }))).toMatchObject({ fieldErrors: [{ field: 'password' }] }) // 75바이트
  expect(await post('/api/auth/verify', { token, ...v })).toEqual({ member: { id: 6, displayName: '새내기', school: 'school.ac.kr', schoolName: null, operator: false } })
  expect(mockState.pending).toHaveLength(0)
  expect(await get('/api/auth/me')).toEqual({ member: { id: 6, displayName: '새내기', school: 'school.ac.kr', schoolName: null, operator: false } })
  expect(await post('/api/auth/logout')).toBeUndefined()
  expect(await post('/api/auth/login', { email, password: v.password })).toEqual({ member: { id: 6, displayName: '새내기', school: 'school.ac.kr', schoolName: null, operator: false } })
})

test('인증 시 이름 충돌이면 DISPLAY_NAME_TAKEN이고 토큰은 유효, 새 이름으로 재제출하면 성공', async () => {
  await post('/api/auth/signup', { email: 'n2@school.ac.kr' })
  const token = mockState.pending[0]!.token
  const v = { token, displayName: '개설자', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  expect(await err(post('/api/auth/verify', v))).toMatchObject({ status: 409, code: 'DISPLAY_NAME_TAKEN' })
  expect(mockState.pending).toHaveLength(1)
  expect(await post('/api/auth/verify', { ...v, displayName: '다른이름' })).toMatchObject({ member: { displayName: '다른이름' } })
})

test('016 약관 동의: termsConsent가 true가 아니면, termsVersion이 없거나 공백뿐이거나 20자를 넘으면 400이고 토큰은 남는다', async () => {
  await post('/api/auth/signup', { email: 'tc@school.ac.kr' })
  const token = mockState.pending[0]!.token
  const v = { token, displayName: '새내기', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  const fields = async (b: object) => (await err(post('/api/auth/verify', b))).fieldErrors
  for (const termsConsent of [false, undefined, 'false', 'yes']) {
    expect(await fields({ ...v, termsConsent })).toEqual([{ field: 'termsConsent', message: '이용약관에 동의해야 합니다.' }])
  }
  for (const termsVersion of [undefined, '', '   ', 'v'.repeat(21), 1]) {
    expect(await fields({ ...v, termsVersion })).toEqual([{ field: 'termsVersion', message: '이용약관 버전이 필요합니다.' }])
  }
  expect(mockState.pending).toHaveLength(1)
  expect(await post('/api/auth/verify', { ...v, termsConsent: 'true', termsVersion: 'v'.repeat(20) })).toMatchObject({ member: { displayName: '새내기' } })
})

test('017 하루 상한: daily-limit@snu.ac.kr의 신청·재발송은 429 DAILY_MAIL_LIMIT + 다음 날 0시(KST) retryAt, 신청 행은 남지 않는다', async () => {
  const email = 'daily-limit@snu.ac.kr'
  const nextKstMidnight = (e: ApiError) => {
    const at = Date.parse(e.extra.retryAt as string)
    expect(at).toBeGreaterThan(Date.now())
    expect(at - Date.now()).toBeLessThanOrEqual(86_400_000)
    expect(new Date(at + 9 * 3_600_000).toISOString().slice(11)).toBe('00:00:00.000Z')
  }
  const s = await err(post('/api/auth/signup', { email }))
  expect([s.status, s.code]).toEqual([429, 'DAILY_MAIL_LIMIT'])
  nextKstMidnight(s)
  expect(mockState.pending).toHaveLength(0)
  mockState.pending.push({ email, token: 'tok-d', lastSentAt: 0 }) // 상한 전에 신청해 둔 주소의 재발송
  const r = await err(post('/api/auth/signup/resend', { email }))
  expect([r.status, r.code]).toEqual([429, 'DAILY_MAIL_LIMIT'])
  nextKstMidnight(r)
  expect(mockState.pending[0]!.token).toBe('tok-d')
})

test('017 흔한 비밀번호: verify에 password1(대소문자 무시)이면 400 errors[password]이고 토큰은 남는다', async () => {
  await post('/api/auth/signup', { email: 'cp@school.ac.kr' })
  const token = mockState.pending[0]!.token
  const v = { token, displayName: '새내기', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  for (const password of ['password1', 'PassWord1']) {
    expect((await err(post('/api/auth/verify', { ...v, password }))).fieldErrors).toEqual([
      { field: 'password', message: '너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요.' },
    ])
  }
  expect(mockState.pending).toHaveLength(1)
  expect(await post('/api/auth/verify', v)).toMatchObject({ member: { displayName: '새내기' } })
})

test('시드: 공구 25개 이상, 상태 4종·카테고리 6종, 마감 임박 포함', () => {
  const g = mockState.groupBuys
  expect(g.length).toBeGreaterThanOrEqual(25)
  expect(new Set(g.map((x) => x.status)).size).toBe(4)
  expect(new Set(g.map((x) => x.category)).size).toBe(6)
  expect(g.some((x) => x.status === 'OPEN' && Date.parse(x.deadline) - Date.now() < 24 * 3_600_000)).toBe(true)
})

test('인증 표시 이름: 앞뒤 유니코드 공백 제거, 보이지 않는 글자 거부, 길이는 글자 수, consent 문자열 허용(002 dd044dd)', async () => {
  const v = { password: 'password1234', consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  const pend = async (email: string) => {
    await post('/api/auth/signup', { email })
    return mockState.pending.find((p) => p.email === email)!.token
  }
  const t1 = await pend('a1@school.ac.kr')
  for (const bad of ['새\u200b내기', '\u3164\u3164', '가\u115f나', '가\u1160나', '가\uffa0나', '가\u2800나', '😀'.repeat(21)]) {
    expect(await err(post('/api/auth/verify', { token: t1, displayName: bad, consent: true, ...v }))).toMatchObject({ status: 400, fieldErrors: [{ field: 'displayName' }] })
  }
  expect(await err(post('/api/auth/verify', { token: t1, displayName: '새내기', consent: 'false', ...v }))).toMatchObject({ status: 400, fieldErrors: [{ field: 'consent' }] })
  expect(await post('/api/auth/verify', { token: t1, displayName: '\u3000새내기\u00a0', consent: 'true', ...v })).toMatchObject({ member: { displayName: '새내기' } })
  await post('/api/auth/logout')
  const t2 = await pend('a2@school.ac.kr')
  expect(await post('/api/auth/verify', { token: t2, displayName: '😀'.repeat(20), consent: true, ...v })).toMatchObject({ member: { displayName: '😀'.repeat(20) } })
})

test('인증 표시 이름: 가운데 제어 문자(탭·개행 포함)는 400, 앞뒤 탭·개행은 지운다', async () => {
  const v = { password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  await post('/api/auth/signup', { email: 'cc@school.ac.kr' })
  const token = mockState.pending.find((p) => p.email === 'cc@school.ac.kr')!.token
  for (const bad of ['가\t나', '가\n나', '가\u0000나', '가\u007f나']) {
    expect(await err(post('/api/auth/verify', { token, displayName: bad, ...v }))).toMatchObject({ status: 400, fieldErrors: [{ field: 'displayName' }] })
  }
  expect(await post('/api/auth/verify', { token, displayName: '\t새내기\n', ...v })).toMatchObject({ member: { displayName: '새내기' } })
})

test('인증 전 재신청·재발송은 새 토큰을 발급하고 옛 토큰은 무효(002)', async () => {
  const email = 'rt@school.ac.kr'
  const v = { displayName: '새내기', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }
  await post('/api/auth/signup', { email })
  const t1 = mockState.pending[0]!.token
  mockState.pending[0]!.lastSentAt = 0
  await post('/api/auth/signup', { email })
  const t2 = mockState.pending[0]!.token
  expect(t2).not.toBe(t1)
  mockState.pending[0]!.lastSentAt = 0
  await post('/api/auth/signup/resend', { email })
  const t3 = mockState.pending[0]!.token
  expect(t3).not.toBe(t2)
  for (const old of [t1, t2]) expect(await err(post('/api/auth/verify', { token: old, ...v }))).toMatchObject({ status: 400, code: 'INVALID_TOKEN' })
  expect(await post('/api/auth/verify', { token: t3, ...v })).toMatchObject({ member: { displayName: '새내기' } })
})

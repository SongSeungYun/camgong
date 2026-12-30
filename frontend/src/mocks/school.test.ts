import { beforeEach, expect, test } from 'vitest'
import { ApiError, del, get, post, put } from '../shared/api/client'
import type { GroupBuyCard, Page } from '../shared/api/types'
import { makeGroupBuy } from '../test/factories'
import { mockState } from './state'

// 009 계약(specs/009-school-scope/contracts/school-api.md)대로 목이 응답하는지
beforeEach(() => mockState.reset())

const err = (p: Promise<unknown>) => p.then(() => { throw new Error('거부될 것으로 기대했지만 성공했다') }, (e: ApiError) => e)
const list = (qs = '') => get<Page<GroupBuyCard>>(`/api/groupbuys${qs}`)
const v = { displayName: '새내기', password: 'password1234', consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' }

async function join(email: string, displayName: string) {
  await post('/api/auth/signup', { email })
  const token = mockState.pending.find((p) => p.email === email)!.token
  return post<{ member: { school: string } }>('/api/auth/verify', { token, ...v, displayName })
}

test('가입 도메인: ac.kr(하위 도메인 포함)과 추가 묶음은 받고, 나머지는 email 필드 400', async () => {
  for (const email of ['new1@snu.ac.kr', 'lee@cs.snu.ac.kr', 'a@skku.edu', 'b@g.skku.edu', 'c@mail.skku.edu', 'D@SNU.AC.KR']) {
    await post('/api/auth/signup', { email })
  }
  // 018: 서버 SchoolDomains처럼 도메인 형식(라벨은 [a-z0-9-]+, 빈 라벨 없음)이 아니면 묶음도 ac.kr 규칙도 보지 않는다
  for (const email of ['a@stanford.edu', 'a@gmail.com', 'a@ac.kr', 'a@fakeac.kr', 'a@snu.ac.kr.evil.com', 'a@.skku.edu', 'a@x_y.skku.edu', 'a@.snu.ac.kr', 'a@b@snu.ac.kr']) {
    expect(await err(post('/api/auth/signup', { email }))).toMatchObject({
      status: 400,
      fieldErrors: [{ field: 'email', message: '대학 메일로만 가입할 수 있습니다.' }],
    })
  }
})

test('018: 목 묶음은 서버 테스트 설정과 같다(skku.edu·g.skku.edu, sogang.ac.kr·sg.ac.kr)', async () => {
  expect((await join('s@sg.ac.kr', '서학생')).member.school).toBe('sogang.ac.kr')
  await post('/api/auth/logout')
  expect((await join('t@mail.sg.ac.kr', '서학생2')).member.school).toBe('sogang.ac.kr')
})

test('018: member 응답(verify·me·login)에 schoolName, 이름표에 없는 키는 null이고 필드는 늘 있다', async () => {
  expect((await join('k@khu.ac.kr', '경학생')).member).toMatchObject({ school: 'khu.ac.kr', schoolName: '경희대' })
  expect(await get('/api/auth/me')).toMatchObject({ member: { school: 'khu.ac.kr', schoolName: '경희대' } })
  await post('/api/auth/logout')
  expect((await join('g@g.skku.edu', '성학생')).member).toMatchObject({ school: 'skku.edu', schoolName: '성균관대' })
  await post('/api/auth/logout')
  expect((await join('n@nowhere.ac.kr', '없학생')).member).toEqual(expect.objectContaining({ school: 'nowhere.ac.kr', schoolName: null }))
  await post('/api/auth/logout')
  expect(await post('/api/auth/login', { email: 'kim@snu.ac.kr', password: 'password1234' })).toMatchObject({ member: { school: 'snu.ac.kr', schoolName: '서울대' } })
})

test('인증을 마치면 학교가 정해지고 member 응답(verify·me·login)에 school이 있다', async () => {
  expect((await join('lee@cs.snu.ac.kr', '이학생')).member.school).toBe('snu.ac.kr')
  expect(await get('/api/auth/me')).toMatchObject({ member: { displayName: '이학생', school: 'snu.ac.kr' } })
  await post('/api/auth/logout')
  expect((await join('b@g.skku.edu', '성학생')).member.school).toBe('skku.edu') // 묶음의 첫 도메인
  await post('/api/auth/logout')
  expect(await post('/api/auth/login', { email: 'organizer@school.ac.kr', password: 'password1234' })).toEqual({ member: { id: 1, displayName: '개설자', school: 'school.ac.kr', schoolName: null, operator: false } })
})

test('비로그인 목록은 전국이고 카드에 school, school 파라미터로 그 학교만', async () => {
  const all = await list('?status=OPEN')
  expect(new Set(all.items.map((i) => i.school)).size).toBeGreaterThan(1)
  const snu = await list('?school=snu.ac.kr')
  expect(snu.items.length).toBeGreaterThan(0)
  expect(snu.items.every((i) => i.school === 'snu.ac.kr')).toBe(true)
  expect(await err(list(`?school=${'a'.repeat(254)}`))).toMatchObject({ status: 400, fieldErrors: [{ field: 'school' }] })
})

test('로그인하면 school 파라미터를 무시하고 회원 학교로 거른다', async () => {
  mockState.sessionMemberId = 1
  const page = await list('?school=snu.ac.kr')
  expect(page.items.length).toBeGreaterThan(0)
  expect(page.items.every((i) => i.school === 'school.ac.kr')).toBe(true)
})

test('커서는 학교와 묶지 않는다(계약 93ba8f9): 다른 school 커서도 400이 아니다', async () => {
  const anon = await list('?school=school.ac.kr')
  expect(anon.nextCursor).toBeTruthy()
  await list(`?school=snu.ac.kr&cursor=${encodeURIComponent(anon.nextCursor!)}`)
})

test('학교 검색어의 %·_는 글자 그대로 비교한다', async () => {
  mockState.groupBuys = [makeGroupBuy({ school: 'a_b.ac.kr' }), makeGroupBuy({ id: 2, school: 'axb.ac.kr' })]
  expect(await get(`/api/schools?q=${encodeURIComponent('a_b')}`)).toEqual({ items: [{ school: 'a_b.ac.kr', name: null }] })
  expect(await get(`/api/schools?q=${encodeURIComponent('%')}`)).toEqual({ items: [] })
})

test('다른 학교 공구의 상세·참여·수량 변경·참여 취소는 없는 공구와 같은 404', async () => {
  mockState.groupBuys = [makeGroupBuy({ school: 'snu.ac.kr' })]
  mockState.sessionMemberId = 2 // school.ac.kr, 이 공구 참여자로 들어 있어도 학교가 다르면 404
  const body = { quantity: 1, expectedUnitPrice: 1200 }
  for (const p of [get('/api/groupbuys/1'), post('/api/groupbuys/1/participations', body), put('/api/groupbuys/1/participations/me', body), del('/api/groupbuys/1/participations/me')]) {
    expect(await err(p)).toMatchObject({ status: 404, code: 'Not Found' })
  }
  mockState.groupBuys = [makeGroupBuy()]
  expect(await get('/api/groupbuys/1')).toMatchObject({ school: 'school.ac.kr' })
})

test('개설한 공구의 학교는 개설자 학교', async () => {
  mockState.sessionMemberId = 1
  const r = await post<{ id: number }>('/api/groupbuys', {
    title: '햇반', itemName: '햇반', unitPrice: 1200, totalQuantity: 24, organizerQuantity: 9, category: 'FOOD',
    itemUrl: 'https://example.com/a', openChatUrl: 'https://open.kakao.com/o/x', deadline: new Date(Date.now() + 86_400_000).toISOString(),
  })
  expect(mockState.groupBuys.find((g) => g.id === r.id)!.school).toBe('school.ac.kr')
})

test('학교 검색 /api/schools: 키나 이름에 q가 들어간 학교(이름 목록 + 공구가 있는 학교), 일치 순·키 순 최대 10개', async () => {
  const snu = [{ school: 'snu.ac.kr', name: '서울대' }, { school: 'snue.ac.kr', name: '서울교대' }]
  expect(await get('/api/schools?q=snu')).toEqual({ items: snu })
  expect(await get(`/api/schools?q=${encodeURIComponent('서울')}`)).toEqual({ items: snu }) // 표시 이름으로도 찾는다
  expect((await get<{ items: { school: string }[] }>(`/api/schools?q=${encodeURIComponent('서울대')}`)).items.map((i) => i.school)).toEqual(['snu.ac.kr'])
  expect(await get(`/api/schools?q=${encodeURIComponent('  SNU ')}`)).toEqual({ items: snu })
  expect(await get('/api/schools?q=zzz')).toEqual({ items: [] })
  mockState.groupBuys = Array.from({ length: 12 }, (_, i) => makeGroupBuy({ id: i + 1, school: `u${String(i).padStart(2, '0')}.ac.kr` }))
  expect((await get<{ items: { school: string }[] }>('/api/schools?q=u')).items.map((i) => i.school)).toEqual(Array.from({ length: 10 }, (_, i) => `u${String(i).padStart(2, '0')}.ac.kr`))
  mockState.groupBuys = [] // 공구가 없어도 이름 목록의 학교는 나온다, 목록에 없는 학교는 공구가 있을 때만
  expect(await get(`/api/schools?q=${encodeURIComponent('서울대')}`)).toEqual({ items: [{ school: 'snu.ac.kr', name: '서울대' }] })
  expect(await get('/api/schools?q=u00')).toEqual({ items: [] })
  for (const q of ['', '%20%20', 'a'.repeat(51)]) expect(await err(get(`/api/schools?q=${q}`))).toMatchObject({ status: 400, fieldErrors: [{ field: 'q' }] })
  expect(await err(get('/api/schools'))).toMatchObject({ status: 400, fieldErrors: [{ field: 'q' }] })
})

test('검수 3: 내 활동 항목에는 school이 없다(계약 fc49fdd)', async () => {
  mockState.sessionMemberId = 1
  const r = await get<Page<GroupBuyCard>>('/api/me/groupbuys?role=organizer')
  expect(r.items.length).toBeGreaterThan(0)
  expect(r.items.every((i) => !('school' in i))).toBe(true)
})

test('검수 9: 목록 school은 trim·소문자로 다루고 빈 값은 필터 없음, 길이는 글자 수', async () => {
  const one = await list(`?school=${encodeURIComponent('  SNU.ac.kr ')}`)
  expect(one.items.map((i) => i.school)).toEqual(['snu.ac.kr'])
  const empty = await list(`?school=${encodeURIComponent('   ')}`)
  expect(new Set(empty.items.map((i) => i.school)).size).toBeGreaterThan(1)
})

test('검수 10: 커서는 sort만 본다(다른 status·category·q·school 커서도 400 아님)', async () => {
  const first = await list('?size=5')
  for (const qs of ['?status=FAILED', '?category=ETC', '?q=x', '?school=snu.ac.kr']) {
    await list(`${qs}&size=5&cursor=${encodeURIComponent(first.nextCursor!)}`)
  }
  expect(await err(list(`?sort=deadline&cursor=${encodeURIComponent(first.nextCursor!)}`))).toMatchObject({ status: 400 })
})

test('검수 11: verify의 학교 재판정은 토큰 검사 바로 다음, 본문 검증보다 먼저', async () => {
  await post('/api/auth/signup', { email: 'x@snu.ac.kr' })
  const p = mockState.pending.find((x) => x.email === 'x@snu.ac.kr')!
  p.email = 'x@gmail.com' // 그 사이 받을 수 없는 도메인이 됐다고 가정
  const e = await err(post('/api/auth/verify', { token: p.token, displayName: '', password: '', consent: false }))
  expect(e).toMatchObject({ status: 400, fieldErrors: [{ field: 'token', message: '이 메일로는 더 이상 가입할 수 없습니다.' }] })
})

import { beforeEach, expect, test } from 'vitest'
import { ApiError, get, post, put } from '../shared/api/client'
import { makeGroupBuy } from '../test/factories'
import { mockState } from './state'

// 015 계약(specs/015-operator-actions/contracts/operator-api.md)대로 목이 응답하는지
beforeEach(() => mockState.reset())

const OP = 90 // 시드의 운영자(school.ac.kr)
const err = (p: Promise<unknown>) => p.then(() => { throw new Error('거부될 것으로 기대했지만 성공했다') }, (e: ApiError) => e)
const login = (email: string, password = 'password1234') => post<{ member: { operator: boolean } }>('/api/auth/login', { email, password })
const detail = (id: number) => get<{ status: string; openChatUrl: string | null; participants: unknown; organizerStatus: string | null }>(`/api/groupbuys/${id}`)
const remove = (id: number | string) => post(`/api/operator/groupbuys/${id}/remove`)
const block = (id: number | string) => post(`/api/operator/groupbuys/${id}/organizer/block`)
const unblock = (id: number | string) => post(`/api/operator/groupbuys/${id}/organizer/unblock`)
const unblockEmail = (email?: unknown) => post('/api/operator/members/unblock', email === undefined ? {} : { email })
const removedNotes = () => mockState.notifications.filter((n) => n.type === 'GROUPBUY_REMOVED')

test('운영 API 4개: 비로그인 401, 일반 회원 403 OPERATOR_ONLY, 운영자 설정이 비면 운영자도 403', async () => {
  const calls = () => [remove(1), block(1), unblock(1), unblockEmail('kim@snu.ac.kr')]
  for (const e of await Promise.all(calls().map(err))) expect(e).toMatchObject({ status: 401, code: 'UNAUTHENTICATED' })
  mockState.sessionMemberId = 1
  for (const e of await Promise.all(calls().map(err))) expect(e).toMatchObject({ status: 403, code: 'OPERATOR_ONLY' })
  mockState.sessionMemberId = OP
  mockState.operatorEmail = ''
  for (const e of await Promise.all(calls().map(err))) expect(e).toMatchObject({ status: 403, code: 'OPERATOR_ONLY' })
})

test('me·로그인 응답에 operator가 있다', async () => {
  expect((await login('operator@school.ac.kr')).member.operator).toBe(true)
  expect((await get<{ member: { operator: boolean } }>('/api/auth/me')).member.operator).toBe(true)
  expect((await login('organizer@school.ac.kr')).member.operator).toBe(false)
})

test('운영자 상세: 다른 학교·취소된 공구도 200, 오픈채팅 늘 있음, 명단은 개설자만, organizerStatus', async () => {
  mockState.groupBuys = [
    makeGroupBuy({ id: 1, organizerId: 4, school: 'snu.ac.kr', openChatUrl: 'https://open.kakao.com/o/a', participations: [{ memberId: 4, quantity: 1 }] }),
    makeGroupBuy({ id: 2, status: 'CANCELLED', openChatUrl: 'https://open.kakao.com/o/b' }),
    makeGroupBuy({ id: 3, organizerId: OP, participations: [{ memberId: OP, quantity: 1 }] }),
  ]
  mockState.sessionMemberId = OP
  expect(await detail(1)).toMatchObject({ status: 'OPEN', openChatUrl: 'https://open.kakao.com/o/a', participants: null, organizerStatus: 'ACTIVE' })
  expect(await detail(2)).toMatchObject({ status: 'CANCELLED', openChatUrl: 'https://open.kakao.com/o/b', organizerStatus: 'ACTIVE' })
  expect((await detail(3)).participants).not.toBeNull()
  mockState.sessionMemberId = 2
  expect((await detail(3)).organizerStatus).toBeNull()
  expect(await err(detail(2))).toMatchObject({ status: 404 })
})

test('취소는 공구를 지우지 않고 CANCELLED로 둔다(운영자만 본다)', async () => {
  mockState.groupBuys = [makeGroupBuy({ id: 1 })]
  mockState.sessionMemberId = 1
  await post('/api/groupbuys/1/cancel')
  expect(mockState.groupBuys[0]!.status).toBe('CANCELLED')
  expect(await err(detail(1))).toMatchObject({ status: 404 })
})

test('내리기: 204, 참여자 모두(개설자 포함, 탈퇴 제외)에게 알림 한 번(링크 없음), 다시 내리면 그대로', async () => {
  mockState.members.find((m) => m.id === 3)!.withdrawn = true
  mockState.groupBuys = [makeGroupBuy({ id: 1, title: '내릴 공구', participations: [{ memberId: 1, quantity: 1 }, { memberId: 2, quantity: 1 }, { memberId: 3, quantity: 1 }] })]
  mockState.notifications = []
  mockState.sessionMemberId = OP
  expect(await remove(1)).toBeUndefined()
  expect(mockState.groupBuys[0]!.status).toBe('REMOVED')
  expect(removedNotes().map((n) => [n.memberId, n.groupBuyTitle, n.linkable])).toEqual([[1, '내릴 공구', false], [2, '내릴 공구', false]])
  expect(await remove(1)).toBeUndefined()
  expect(removedNotes()).toHaveLength(2)
  expect((await detail(1)).status).toBe('REMOVED')
  expect(await err(remove(9999))).toMatchObject({ status: 404 })
  expect(await err(remove('abc'))).toMatchObject({ status: 400 })
  // 015 계약: 0·음수는 없는 공구와 같은 404, 정수가 아닐 때만 400(서버 @PathVariable Long)
  for (const id of [0, -1]) for (const call of [remove, block, unblock]) expect(await err(call(id))).toMatchObject({ status: 404 })
  expect(await err(block('1.5'))).toMatchObject({ status: 400 })
})

test('내리기 전에 받은 완료 알림도 내린 뒤엔 링크가 없다(서버처럼 지금 공구 상태로 정한다)', async () => {
  mockState.groupBuys = [makeGroupBuy({ id: 1, status: 'COMPLETED', participations: [{ memberId: 2, quantity: 1 }] })]
  mockState.notifications = [{ id: 1, memberId: 2, type: 'GROUPBUY_COMPLETED', groupBuyId: 1, groupBuyTitle: '공구', changedFields: null, createdAt: new Date().toISOString(), read: false, linkable: true }]
  const linkable = async () => (await get<{ items: { id: number; linkable: boolean }[] }>('/api/notifications')).items.find((n) => n.id === 1)!.linkable
  mockState.sessionMemberId = 2
  expect(await linkable()).toBe(true)
  mockState.sessionMemberId = OP
  await remove(1)
  mockState.sessionMemberId = 2
  expect(await linkable()).toBe(false)
  expect((await put<{ linkable: boolean }>('/api/notifications/1/read')).linkable).toBe(false)
})

test('취소된 공구를 내리면 알림이 없다', async () => {
  mockState.groupBuys = [makeGroupBuy({ id: 1, status: 'CANCELLED' })]
  mockState.notifications = []
  mockState.sessionMemberId = OP
  await remove(1)
  expect(mockState.groupBuys[0]!.status).toBe('REMOVED')
  expect(removedNotes()).toEqual([])
})

test('내린 공구는 운영자가 아니면 어디서도 없는 공구다', async () => {
  mockState.groupBuys = [
    makeGroupBuy({ id: 1, status: 'REMOVED' }),
    makeGroupBuy({ id: 2, status: 'REMOVED', organizerId: 4, school: 'snu.ac.kr', participations: [{ memberId: 4, quantity: 1 }] }),
  ]
  mockState.sessionMemberId = 1
  expect(await err(detail(1))).toMatchObject({ status: 404 })
  expect(await err(post('/api/groupbuys/1/cancel'))).toMatchObject({ status: 404 })
  expect(await err(get('/api/groupbuys/1/check-sheet'))).toMatchObject({ status: 404 })
  expect((await get<{ items: unknown[] }>('/api/me/groupbuys?role=organizer')).items).toEqual([])
  mockState.sessionMemberId = 2
  expect(await err(post('/api/groupbuys/1/participations', { quantity: 1, expectedUnitPrice: 1200 }))).toMatchObject({ status: 404 })
  expect((await get<{ items: unknown[] }>('/api/me/groupbuys?role=participant')).items).toEqual([])
  mockState.sessionMemberId = null
  expect((await get<{ items: unknown[] }>('/api/schools?q=snu')).items).toEqual([])
  expect(await err(get('/api/groupbuys?status=REMOVED'))).toMatchObject({ status: 400, fieldErrors: [{ field: 'status' }] })
  expect(await err(get('/api/groupbuys?status=CANCELLED'))).toMatchObject({ status: 400, fieldErrors: [{ field: 'status' }] })
})

test('막기: 개설자의 모집 중(마감 대기 포함) 공구를 내리고 완료 공구는 그대로, 세션이 끝나고 로그인은 403', async () => {
  const past = new Date(Date.now() - 60_000).toISOString()
  mockState.groupBuys = [
    makeGroupBuy({ id: 1, organizerId: 4, school: 'snu.ac.kr', participations: [{ memberId: 4, quantity: 1 }] }),
    makeGroupBuy({ id: 2, organizerId: 4, school: 'snu.ac.kr', deadline: past, participations: [{ memberId: 4, quantity: 1 }] }),
    makeGroupBuy({ id: 3, organizerId: 4, school: 'snu.ac.kr', status: 'COMPLETED', participations: [{ memberId: 4, quantity: 24 }] }),
    // 시드처럼 원값을 PENDING_CLOSE로 저장한 마감 확정 대기 공구(seed.ts)
    makeGroupBuy({ id: 4, organizerId: 4, school: 'snu.ac.kr', status: 'PENDING_CLOSE', deadline: past, participations: [{ memberId: 4, quantity: 1 }] }),
  ]
  mockState.notifications = []
  mockState.sessionMemberId = OP
  expect(await block(3)).toBeUndefined()
  expect(mockState.groupBuys.map((g) => g.status)).toEqual(['REMOVED', 'REMOVED', 'COMPLETED', 'REMOVED'])
  expect(removedNotes()).toHaveLength(3)
  expect((await detail(3)).organizerStatus).toBe('BLOCKED')
  expect(await block(3)).toBeUndefined() // 이미 막힘: 그대로
  expect(removedNotes()).toHaveLength(3)

  // 막힌 회원의 세션은 다음 요청부터 401, 맞는 비밀번호는 403(세션 없음), 틀리면 401 INVALID_CREDENTIALS
  mockState.sessionMemberId = 4
  expect(await err(get('/api/auth/me'))).toMatchObject({ status: 401 })
  mockState.sessionMemberId = null
  expect(await err(login('kim@snu.ac.kr'))).toMatchObject({ status: 403, code: 'ACCOUNT_BLOCKED' })
  expect(mockState.sessionMemberId).toBeNull()
  expect(await err(login('kim@snu.ac.kr', 'wrong-password'))).toMatchObject({ status: 401, code: 'INVALID_CREDENTIALS' })
})

test('막기 409: 운영자 자신, 탈퇴한 개설자', async () => {
  mockState.groupBuys = [
    makeGroupBuy({ id: 1, organizerId: OP, participations: [{ memberId: OP, quantity: 1 }] }),
    makeGroupBuy({ id: 2, organizerId: 3, participations: [{ memberId: 3, quantity: 1 }] }),
  ]
  mockState.members.find((m) => m.id === 3)!.withdrawn = true
  mockState.sessionMemberId = OP
  expect(await err(block(1))).toMatchObject({ status: 409, code: 'CANNOT_BLOCK_SELF' })
  expect(await err(block(2))).toMatchObject({ status: 409, code: 'ORGANIZER_WITHDRAWN' })
  expect((await detail(2)).organizerStatus).toBe('WITHDRAWN')
  expect(await unblock(2)).toBeUndefined() // 탈퇴한 개설자는 막혀 있지 않다
})

test('풀기: 상세 경로와 이메일 경로(정규화), 풀면 바로 로그인, 내린 공구는 그대로', async () => {
  mockState.groupBuys = [makeGroupBuy({ id: 1, organizerId: 4, school: 'snu.ac.kr', participations: [{ memberId: 4, quantity: 1 }] })]
  mockState.sessionMemberId = OP
  await block(1)
  expect(await unblock(1)).toBeUndefined()
  expect(mockState.groupBuys[0]!.status).toBe('REMOVED')
  await block(1)
  expect(await unblockEmail('  KIM@snu.ac.kr ')).toBeUndefined()
  expect((await login('kim@snu.ac.kr')).member.operator).toBe(false)
})

test('이메일 풀기: 빈 값 400 errors[email], 없는·탈퇴 회원 404 MEMBER_NOT_FOUND, 막혀 있지 않으면 204', async () => {
  mockState.sessionMemberId = OP
  for (const e of [undefined, '', '   ']) expect(await err(unblockEmail(e))).toMatchObject({ status: 400, fieldErrors: [{ field: 'email' }] })
  expect(await err(unblockEmail('nobody@school.ac.kr'))).toMatchObject({ status: 404, code: 'MEMBER_NOT_FOUND' })
  const gone = mockState.members.find((m) => m.id === 3)!
  const email = gone.email
  Object.assign(gone, { withdrawn: true, email: '' })
  expect(await err(unblockEmail(email))).toMatchObject({ status: 404, code: 'MEMBER_NOT_FOUND' })
  expect(await unblockEmail('participant@school.ac.kr')).toBeUndefined()
})

test('시드 그대로: 개설자 1을 막으면 모집 중·마감 확정 대기 공구가 하나도 남지 않는다', async () => {
  mockState.sessionMemberId = OP
  const g = mockState.groupBuys.find((x) => x.organizerId === 1)!
  expect(mockState.groupBuys.some((x) => x.organizerId === 1 && x.status === 'PENDING_CLOSE')).toBe(true)
  await block(g.id)
  expect(mockState.groupBuys.filter((x) => x.organizerId === 1 && ['OPEN', 'PENDING_CLOSE'].includes(x.status))).toEqual([])
})

test('시드의 막힌 회원은 맞는 비밀번호로 403 ACCOUNT_BLOCKED', async () => {
  expect(await err(login('blocked@school.ac.kr'))).toMatchObject({ status: 403, code: 'ACCOUNT_BLOCKED' })
})

import { http, HttpResponse } from 'msw'
import type { SeedGroupBuy } from '../data/seed'
import { currentMember, isOperator, mockState } from '../state'
import { shownStatus } from './groupbuys'

// 015 운영 API(contracts/operator-api.md). 성공과 "이미 그 상태"는 모두 204. Origin 검사는 목에서 하지 않는다.
const problem = (status: number, title: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ title, status, ...extra }, { status })
const noContent = () => new HttpResponse(null, { status: 204 })

/** 401 → 403 OPERATOR_ONLY */
function guard() {
  const me = currentMember()
  if (!me) return { res: problem(401, 'UNAUTHENTICATED') }
  if (!isOperator(me)) return { res: problem(403, 'OPERATOR_ONLY') }
  return { me }
}

/** 공통 검사 뒤 400(정수 아님) → 404(0·음수 포함, 서버 @PathVariable Long 과 같다) */
function guardGroupBuy(id: string) {
  const { me, res } = guard()
  if (!me) return { res }
  if (!/^-?\d+$/.test(id)) return { res: problem(400, 'Bad Request') }
  const g = mockState.groupBuys.find((x) => x.id === Number(id))
  if (!g) return { res: problem(404, 'Not Found') }
  return { me, g }
}

/** 내리기: 취소된 공구가 아니면 참여 기록이 있는 회원(개설자 포함, 탈퇴 제외)에게 알림 한 번 */
function removeGroupBuy(g: SeedGroupBuy) {
  if (g.status === 'REMOVED') return
  const prev = g.status
  g.status = 'REMOVED'
  if (prev === 'CANCELLED') return
  for (const p of g.participations) {
    if (mockState.members.find((m) => m.id === p.memberId)?.withdrawn) continue
    mockState.notifications.push({
      id: Math.max(0, ...mockState.notifications.map((n) => n.id)) + 1,
      memberId: p.memberId,
      type: 'GROUPBUY_REMOVED',
      groupBuyId: g.id,
      groupBuyTitle: g.title,
      changedFields: null,
      createdAt: new Date().toISOString(),
      read: false,
      linkable: false,
    })
  }
}

function setBlocked(memberId: number, blocked: boolean) {
  const m = mockState.members.find((x) => x.id === memberId)
  if (!m || m.withdrawn || !!m.blocked === blocked) return
  m.blocked = blocked
  if (blocked) {
    // 막을 때 그 회원이 연 모집 중(마감 확정 대기 포함) 공구를 함께 내리고 세션을 끝낸다
    for (const g of mockState.groupBuys) if (g.organizerId === m.id && ['OPEN', 'PENDING_CLOSE'].includes(shownStatus(g))) removeGroupBuy(g) // 시드는 PENDING_CLOSE를 원값으로도 둔다
    if (mockState.sessionMemberId === m.id) mockState.sessionMemberId = null
  }
}

export const operatorHandlers = [
  http.post('/api/operator/groupbuys/:id/remove', ({ params }) => {
    const { g, res } = guardGroupBuy(params.id as string)
    if (!g) return res
    removeGroupBuy(g)
    return noContent()
  }),

  http.post('/api/operator/groupbuys/:id/organizer/block', ({ params }) => {
    const { me, g, res } = guardGroupBuy(params.id as string)
    if (!g) return res
    if (g.organizerId === me.id) return problem(409, 'CANNOT_BLOCK_SELF')
    if (mockState.members.find((m) => m.id === g.organizerId)?.withdrawn) return problem(409, 'ORGANIZER_WITHDRAWN')
    setBlocked(g.organizerId, true)
    return noContent()
  }),

  http.post('/api/operator/groupbuys/:id/organizer/unblock', ({ params }) => {
    const { g, res } = guardGroupBuy(params.id as string)
    if (!g) return res
    setBlocked(g.organizerId, false)
    return noContent()
  }),

  http.post('/api/operator/members/unblock', async ({ request }) => {
    const { me, res } = guard()
    if (!me) return res
    const b = (await request.json().catch(() => ({}))) as { email?: unknown }
    const email = typeof b.email === 'string' ? b.email.trim().toLowerCase() : ''
    if (!email) return problem(400, 'Bad Request', { errors: [{ field: 'email', message: '이메일을 입력해 주세요' }] })
    const m = mockState.members.find((x) => !x.withdrawn && x.email === email) // 탈퇴 회원은 이메일이 비어 없는 회원과 같다
    if (!m) return problem(404, 'MEMBER_NOT_FOUND')
    setBlocked(m.id, false)
    return noContent()
  }),
]

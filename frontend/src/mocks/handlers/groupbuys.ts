import { http, HttpResponse } from 'msw'
import { isKnownCategory, isKnownStatus } from '../../shared/api/types'
import type { SeedGroupBuy } from '../data/seed'
import { namedSchools, schoolNameOf } from '../school'
import { currentMember, isOperator, mockState } from '../state'
import { chars, isBlank, strip } from '../text'

const problem = (status: number, title: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ title, status, ...extra }, { status })
const badRequest = (field: string, message: string) => problem(400, 'Bad Request', { errors: [{ field, message }] })

const secured = (g: SeedGroupBuy) => g.participations.reduce((n, p) => n + p.quantity, 0)
/** 015: 취소·내린 공구는 운영자 상세 말고는 어디서도 없는 공구다(서버 isHidden) */
export const isHidden = (g: SeedGroupBuy) => g.status === 'CANCELLED' || g.status === 'REMOVED'
/** 003 표시 상태: 모집 중인데 마감이 지났으면 PENDING_CLOSE */
export const shownStatus = (g: SeedGroupBuy) => (g.status === 'OPEN' && Date.parse(g.deadline) <= Date.now() ? 'PENDING_CLOSE' : g.status)

/** 003 목록 카드 모양. 개설자·구매처는 넣지 않는다. */
export const toCard = (g: SeedGroupBuy) => ({
  id: g.id,
  title: g.title,
  itemName: g.itemName,
  category: g.category,
  unitPrice: g.unitPrice,
  securedQuantity: secured(g),
  totalQuantity: g.totalQuantity,
  deadline: g.deadline,
  status: shownStatus(g),
  school: g.school,
})

// 불투명 커서: 서명 + 오프셋. 목록은 sort만 서명에 넣는다(계약: sort가 다르거나 형식이 잘못된 커서만 400). 내 활동은 회원·역할을 넣는다.
export const encodeCursor = (sig: string, offset: number) => btoa(JSON.stringify({ sig, offset }))
export const decodeCursor = (c: string, sig: string): number | null => {
  try {
    const v = JSON.parse(atob(c)) as { sig: string; offset: number }
    return v.sig === sig && Number.isInteger(v.offset) && v.offset >= 0 ? v.offset : null
  } catch {
    return null
  }
}


const DAY = 86_400_000
const isHttps = (v: unknown) => typeof v === 'string' && v.length <= 500 && /^https:\/\/[^\s]+$/.test(v)
const isInt = (v: unknown, min: number, max = Infinity): v is number => Number.isInteger(v) && (v as number) >= min && (v as number) <= max

interface Body {
  title?: unknown; description?: unknown; itemName?: unknown; unitPrice?: unknown; totalQuantity?: unknown
  deadline?: unknown; organizerQuantity?: unknown; category?: unknown; itemUrl?: unknown; openChatUrl?: unknown; pickupPlace?: unknown
}

/** 001 계약 '공통 요청 본문' 검증. 개설과 수정의 차이는 마감·수량 규칙. */
function validate(b: Body, ctx: { existing?: SeedGroupBuy; others?: number }): { field: string; message: string }[] {
  const errors: { field: string; message: string }[] = []
  const add = (field: string, message: string) => errors.push({ field, message })
  const title = typeof b.title === 'string' ? strip(b.title) : ''
  if (isBlank(title)) add('title', '제목을 입력해 주세요')
  else if (chars(title) > 100) add('title', '제목은 100자 이하여야 해요')
  if (b.description != null && (typeof b.description !== 'string' || chars(b.description) > 2000)) add('description', '설명은 2000자 이하여야 해요')
  const itemName = typeof b.itemName === 'string' ? strip(b.itemName) : ''
  if (isBlank(itemName)) add('itemName', '상품명을 입력해 주세요')
  else if (chars(itemName) > 100) add('itemName', '상품명은 100자 이하여야 해요')
  if (!isInt(b.unitPrice, 1, 1_000_000)) add('unitPrice', '개당 가격은 1~1,000,000원이어야 해요')
  if (!isInt(b.totalQuantity, 2, 1000)) add('totalQuantity', '총 수량은 2~1,000개여야 해요')
  if (typeof b.category !== 'string' || !isKnownCategory(b.category)) add('category', '카테고리를 선택해 주세요')
  if (!isHttps(b.itemUrl)) add('itemUrl', '구매처 링크는 https 주소여야 해요')
  if (!isHttps(b.openChatUrl)) add('openChatUrl', '오픈채팅 링크는 https 주소여야 해요')
  if (b.pickupPlace != null && (typeof b.pickupPlace !== 'string' || chars(strip(b.pickupPlace)) > 50)) add('pickupPlace', '수령 장소는 50자 이하여야 해요')

  const deadline = typeof b.deadline === 'string' ? Date.parse(b.deadline) : NaN
  const base = ctx.existing ? Date.parse(ctx.existing.createdAt) : Date.now()
  if (Number.isNaN(deadline)) add('deadline', '마감 시각을 입력해 주세요')
  else if (deadline > base + 30 * DAY) add('deadline', '마감은 개설 시점부터 30일 이내여야 해요')
  else if (!ctx.existing && deadline <= Date.now()) add('deadline', '마감 시각은 현재보다 미래여야 해요')
  else if (ctx.existing && deadline < Date.parse(ctx.existing.deadline)) add('deadline', '마감은 늘리기만 할 수 있어요')

  if (!isInt(b.organizerQuantity, 1)) add('organizerQuantity', '내 수량은 1 이상이어야 해요')
  else if (isInt(b.totalQuantity, 2, 1000)) {
    if (!ctx.existing && b.organizerQuantity >= b.totalQuantity) add('organizerQuantity', '내 수량은 총 수량보다 적어야 해요')
    if (ctx.existing && (ctx.others ?? 0) + b.organizerQuantity > b.totalQuantity) add('totalQuantity', '총 수량은 확보 수량 이상이어야 해요')
  }
  return errors
}

const body001 = (g: SeedGroupBuy) => ({
  id: g.id, title: g.title, itemName: g.itemName, unitPrice: g.unitPrice, totalQuantity: g.totalQuantity,
  securedQuantity: secured(g), remainingQuantity: g.totalQuantity - secured(g), deadline: g.deadline, status: g.status,
  organizerId: g.organizerId, organizerQuantity: g.participations.find((p) => p.memberId === g.organizerId)?.quantity ?? 0,
  category: g.category, itemUrl: g.itemUrl, openChatUrl: g.openChatUrl, pickupPlace: g.pickupPlace ?? null, description: g.description, createdAt: g.createdAt,
})

function applyBody(g: SeedGroupBuy, b: Body) {
  g.title = strip(b.title as string)
  g.description = typeof b.description === 'string' && b.description ? b.description : null
  g.itemName = strip(b.itemName as string)
  g.category = b.category as string
  g.itemUrl = b.itemUrl as string
  g.openChatUrl = b.openChatUrl as string
  g.pickupPlace = typeof b.pickupPlace === 'string' && !isBlank(strip(b.pickupPlace)) ? strip(b.pickupPlace) : null // 비면 저장하지 않는다(서버와 같다)
  g.unitPrice = b.unitPrice as number
  g.totalQuantity = b.totalQuantity as number
  g.deadline = new Date(Date.parse(b.deadline as string)).toISOString()
  const mine = g.participations.find((p) => p.memberId === g.organizerId)
  if (mine) mine.quantity = b.organizerQuantity as number
  else g.participations.push({ memberId: g.organizerId, quantity: b.organizerQuantity as number })
  if (secured(g) === g.totalQuantity) g.status = 'COMPLETED'
}

/** 수정·취소 공통 사전 검사: 401 → 404 → 403 → 409 */
function guardOrganizer(id: string) {
  const me = currentMember()
  if (!me) return { res: problem(401, 'UNAUTHENTICATED') }
  const g = mockState.groupBuys.find((x) => x.id === Number(id))
  if (!g || isHidden(g)) return { res: problem(404, 'Not Found') }
  if (g.organizerId !== me.id) return { res: problem(403, 'ORGANIZER_ONLY') }
  if (g.status !== 'OPEN' || Date.parse(g.deadline) <= Date.now()) {
    return { res: problem(409, 'NOT_MODIFIABLE', { reason: g.status === 'COMPLETED' || g.status === 'FAILED' ? g.status : 'DEADLINE_PASSED' }) }
  }
  return { g }
}

const organizerStatus = (g: SeedGroupBuy) => {
  const m = mockState.members.find((x) => x.id === g.organizerId)
  return !m || m.withdrawn ? 'WITHDRAWN' : m.blocked ? 'BLOCKED' : 'ACTIVE'
}

export const groupBuyHandlers = [
  http.get('/api/groupbuys', ({ request }) => {
    const sp = new URL(request.url).searchParams
    const status = sp.get('status') ?? 'OPEN'
    const category = sp.get('category')
    const sort = sp.get('sort') ?? 'latest'
    const q = (sp.get('q') ?? '').trim()
    const sizeRaw = sp.get('size')
    const size = sizeRaw === null ? 20 : Number(sizeRaw)

    if (!isKnownStatus(status)) return badRequest('status', '지원하지 않는 상태예요')
    if (category !== null && !isKnownCategory(category)) return badRequest('category', '지원하지 않는 카테고리예요')
    if (sort !== 'latest' && sort !== 'deadline') return badRequest('sort', '지원하지 않는 정렬이에요')
    if (!Number.isInteger(size) || size < 1 || size > 50) return badRequest('size', '1~50 사이여야 해요')
    if (chars(q) > 50) return badRequest('q', '50자 이하여야 해요')
    // 009: 로그인했으면 회원 학교로 거르고 school 파라미터는 무시한다. 비로그인은 school이 있으면 그 학교만
    const schoolParam = strip(sp.get('school') ?? '').toLowerCase() || null // 서버처럼 trim·소문자, 빈 값은 필터 없음
    if (schoolParam !== null && chars(schoolParam) > 253) return badRequest('school', '253자 이하여야 해요')
    const school = currentMember()?.school ?? schoolParam

    const words = q.split(/\s+/).filter(Boolean).slice(0, 5).map((w) => w.toLowerCase())
    const rows = mockState.groupBuys
      .filter((g) => shownStatus(g) === status)
      .filter((g) => !school || g.school === school)
      .filter((g) => !category || g.category === category)
      .filter((g) => words.every((w) => g.title.toLowerCase().includes(w) || g.itemName.toLowerCase().includes(w)))
      .sort((a, b) =>
        sort === 'deadline'
          ? Date.parse(a.deadline) - Date.parse(b.deadline) || a.id - b.id
          : Date.parse(b.createdAt) - Date.parse(a.createdAt) || b.id - a.id,
      )

    const sig = sort // 계약: 커서는 sort만 본다(상태·카테고리·검색어·학교와 묶지 않는다)
    const cursor = sp.get('cursor')
    const offset = cursor === null ? 0 : decodeCursor(cursor, sig)
    if (offset === null) return badRequest('cursor', '올바르지 않은 커서예요')

    const slice = rows.slice(offset, offset + size)
    const next = offset + size < rows.length ? encodeCursor(sig, offset + size) : null
    return HttpResponse.json({ items: slice.map(toCard), nextCursor: next })
  }),

  // 003 상세: 로그인 필수. 역할별로 myParticipation·openChatUrl·participants가 달라진다.
  http.get('/api/groupbuys/:id', ({ params }) => {
    const me = currentMember()
    if (!me) return problem(401, 'UNAUTHENTICATED')
    const g = mockState.groupBuys.find((x) => x.id === Number(params.id))
    const op = isOperator(me)
    // 009: 다른 학교 공구는 없는 공구와 같다. 015: 운영자는 학교·숨김과 상관없이 본다
    if (!g || (!op && (g.school !== me.school || isHidden(g)))) return problem(404, 'Not Found')
    const mine = g.participations.find((p) => p.memberId === me.id)
    const isOrganizer = g.organizerId === me.id
    const total = secured(g)
    const nameOf = (id: number) => mockState.members.find((m) => m.id === id)?.displayName ?? '알 수 없음'
    return HttpResponse.json({
      id: g.id,
      title: g.title,
      description: g.description,
      itemName: g.itemName,
      category: g.category,
      itemUrl: g.itemUrl,
      unitPrice: g.unitPrice,
      totalQuantity: g.totalQuantity,
      securedQuantity: total,
      remainingQuantity: g.totalQuantity - total,
      deadline: g.deadline,
      status: shownStatus(g),
      organizerName: nameOf(g.organizerId),
      isOrganizer,
      participantCount: g.participations.length,
      myParticipation: mine
        ? {
            quantity: mine.quantity,
            amount: g.unitPrice * mine.quantity,
            // 006 확장: 개설자의 myParticipation에는 확인 필드가 없다
            ...(isOrganizer ? {} : { paidConfirmedAt: mine.paidConfirmedAt ?? null, receivedConfirmedAt: mine.receivedConfirmedAt ?? null }),
          }
        : null,
      // 공개 규칙(003 data-model): 개설자는 OPEN·PENDING_CLOSE·COMPLETED에서 항상, 참여자는 COMPLETED일 때만
      openChatUrl: op || (isOrganizer && ['OPEN', 'PENDING_CLOSE', 'COMPLETED'].includes(shownStatus(g))) || (mine && g.status === 'COMPLETED') ? g.openChatUrl : null,
      pickupPlace: g.pickupPlace ?? null,
      school: g.school,
      participants: isOrganizer ? g.participations.map((p) => ({ memberId: p.memberId, name: nameOf(p.memberId), quantity: p.quantity })) : null,
      createdAt: g.createdAt,
      organizerStatus: op ? organizerStatus(g) : null,
    })
  }),

  http.post('/api/groupbuys', async ({ request }) => {
    const me = currentMember()
    if (!me) return problem(401, 'UNAUTHENTICATED')
    const b = (await request.json()) as Body
    const key = `${me.id}:${JSON.stringify(b)}`
    const now = Date.now()
    mockState.recentCreates = mockState.recentCreates.filter((r) => now - r.at < 10_000)
    if (mockState.recentCreates.some((r) => r.key === key)) return problem(409, 'DUPLICATE_REQUEST')
    const errors = validate(b, {})
    if (errors.length) return problem(400, 'Bad Request', { errors })
    mockState.recentCreates.push({ key, at: now })
    const g = {
      id: Math.max(0, ...mockState.groupBuys.map((x) => x.id)) + 1,
      status: 'OPEN', organizerId: me.id, school: me.school, createdAt: new Date(now).toISOString(), participations: [],
    } as unknown as SeedGroupBuy
    applyBody(g, b)
    mockState.groupBuys.unshift(g)
    return HttpResponse.json(body001(g), { status: 201, headers: { Location: `/api/groupbuys/${g.id}` } })
  }),

  http.put('/api/groupbuys/:id', async ({ params, request }) => {
    const { g, res } = guardOrganizer(params.id as string)
    if (!g) return res
    const b = (await request.json()) as Body
    const others = g.participations.filter((p) => p.memberId !== g.organizerId).reduce((n, p) => n + p.quantity, 0)
    const errors = validate(b, { existing: g, others })
    if (errors.length) return problem(400, 'Bad Request', { errors })
    applyBody(g, b)
    return HttpResponse.json(body001(g))
  }),

  http.post('/api/groupbuys/:id/cancel', ({ params }) => {
    const { g, res } = guardOrganizer(params.id as string)
    if (!g) return res
    g.status = 'CANCELLED' // 지우지 않는다: 운영자는 취소된 공구도 본다(015)
    return new HttpResponse(null, { status: 204 })
  }),

  // 009 학교 검색(비로그인 목록용): 키나 표시 이름에 q가 들어간 학교(이름 목록 + 공구가 있는 학교), 일치 순·키 순 최대 10개(서버는 정식 이름도 본다)
  http.get('/api/schools', ({ request }) => {
    const q = strip(new URL(request.url).searchParams.get('q') ?? '').toLowerCase()
    if (!q || chars(q) > 50) return badRequest('q', '1~50자로 입력해 주세요')
    // 이름 목록의 학교는 공구가 없어도 나오고, 목록에 없는 학교는 공구가 있을 때만 나온다(서버와 같다)
    const rank = (s: string) => [s, schoolNameOf(s) ?? ''].reduce((r, c) => Math.min(r, c === q ? 0 : c.toLowerCase().startsWith(q) ? 1 : 2), 2)
    const items = [...new Set([...namedSchools(), ...mockState.groupBuys.filter((g) => !isHidden(g)).map((g) => g.school)])]
      .filter((s) => s.includes(q) || (schoolNameOf(s) ?? '').toLowerCase().includes(q))
      .sort().sort((a, b) => rank(a) - rank(b)).slice(0, 10)
      .map((school) => ({ school, name: schoolNameOf(school) }))
    return HttpResponse.json({ items })
  }),
]

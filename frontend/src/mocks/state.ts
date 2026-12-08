import { SEED_MEMBERS, makeSeedGroupBuys, makeSeedNotifications, type SeedGroupBuy, type SeedMember } from './data/seed'

export interface MockNotification {
  id: number
  /** 받는 회원. 응답에는 내려가지 않는다 */
  memberId: number
  type: string
  groupBuyId: number
  groupBuyTitle: string
  changedFields: string[] | null
  createdAt: string
  read: boolean
  linkable: boolean
}

interface Pending {
  email: string
  token: string
  lastSentAt: number
}

/** 011 재설정 요청 기록: 주소당 한 줄, 가입 여부와 무관하게 만든다(한도를 같게 세려고). 회원이 아니면 token이 null */
interface PasswordReset {
  email: string
  token: string | null
  memberId: number | null
  expiresAt: number
  usedAt: number | null
  lastSentAt: number
  windowStartedAt: number
  sentCount: number
}

/** 목 서버의 메모리 상태. 테스트는 reset()으로 초기화하고, 시나리오 스위치로 오류를 만든다. */
export const mockState = {
  members: [] as SeedMember[],
  groupBuys: [] as SeedGroupBuy[],
  pending: [] as Pending[],
  passwordResets: [] as PasswordReset[],
  notifications: [] as MockNotification[],
  /** 개설 중복 감지(10초) */
  recentCreates: [] as { key: string; at: number }[],
  sessionMemberId: null as number | null,
  loginFailures: 0,
  nextMemberId: 6,
  /** 015 OPERATOR_EMAIL. 비우면 운영자가 없다 */
  operatorEmail: 'operator@school.ac.kr',
  nextToken: 1,
  /** 시나리오: true면 다음 인증 요청부터 세션이 만료된 것처럼 401 */
  sessionExpired: false,
  /** 시나리오: true면 로그인이 잠금(429) */
  loginLocked: false,
  /** 시나리오: 다음 참여 요청 직전에 개당 가격이 이 값으로 바뀐 것처럼 동작(PRICE_CHANGED) */
  priceChangeTo: null as number | null,
  /** 시나리오: 다음 참여 요청을 이 응답으로 거부 */
  forceNext: null as { status: number; body: Record<string, unknown> } | null,
  reset() {
    this.members = SEED_MEMBERS.map((m) => ({ ...m }))
    this.groupBuys = makeSeedGroupBuys(Date.now())
    this.pending = []
    this.passwordResets = []
    this.notifications = makeSeedNotifications(Date.now())
    this.recentCreates = []
    this.sessionMemberId = null
    this.loginFailures = 0
    this.nextMemberId = 6
    this.operatorEmail = 'operator@school.ac.kr'
    this.nextToken = 1
    this.sessionExpired = false
    this.loginLocked = false
    this.priceChangeTo = null
    this.forceNext = null
  },
}
mockState.reset()

export const currentMember = () => {
  if (mockState.sessionExpired) mockState.sessionMemberId = null
  // 015: 막힌 회원의 세션은 없는 세션이다
  return mockState.members.find((m) => m.id === mockState.sessionMemberId && !m.withdrawn && !m.blocked) ?? null
}

/** 015: 탈퇴하면 이메일이 비어 운영자가 아니게 된다 */
export const isOperator = (m: SeedMember) => !!mockState.operatorEmail && m.email === mockState.operatorEmail

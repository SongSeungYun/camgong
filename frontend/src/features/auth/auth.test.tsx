import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, onTestFinished, test } from 'vitest'
import { server } from '../../mocks/server'
import { mockState } from '../../mocks/state'
import { post } from '../../shared/api/client'
import { seedGroupBuy } from '../../test/factories'
import { renderApp } from '../../test/utils'

const EMAIL = 'new@school.ac.kr'
const TERMS_BOX = '이용약관에 동의해요.(필수)'
const CONSENT_BOX = '개인정보 수집·이용에 동의해요.'
/** aria-describedby의 모든 id(오류, 칸 안내) 글자 */
const described = (el: HTMLElement) => (el.getAttribute('aria-describedby') ?? '').split(' ').map((id) => document.getElementById(id)?.textContent).join(' ')

async function fillLogin(email: string, password: string) {
  await userEvent.type(screen.getByLabelText('이메일'), email)
  await userEvent.type(screen.getByLabelText('비밀번호'), password)
  await userEvent.click(screen.getByRole('button', { name: '로그인' }))
}

describe('로그인·보호 라우트', () => {
  test('7. 비로그인으로 보호 라우트 → 로그인, 로그인 뒤에는 항상 /', async () => {
    seedGroupBuy()
    const { router } = renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '로그인' })
    expect(router.state.location.pathname).toBe('/login')
    await fillLogin('organizer@school.ac.kr', 'password1234')
    await screen.findByRole('link', { name: /^알림/ })
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })

  test('10. 로그인 실패는 어느 쪽이 틀렸는지 알리지 않는다', async () => {
    renderApp('/login')
    await screen.findByRole('heading', { name: '로그인' })
    await fillLogin('organizer@school.ac.kr', 'wrong-password')
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toBe('이메일 또는 비밀번호가 맞지 않아요.')
  })

  test('10. 연속 실패 잠금은 잠시 뒤 다시 시도하라고 안내', async () => {
    mockState.loginLocked = true
    renderApp('/login')
    await screen.findByRole('heading', { name: '로그인' })
    await fillLogin('organizer@school.ac.kr', 'password1234')
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toContain('로그인 시도가 너무 많아요')
    expect(alert.textContent).toContain('남음')
  })

  test('015: 막힌 회원은 막힘 안내와 문의 메일을 보고, 세션 만료로 처리되지 않는다', async () => {
    const { router, client } = renderApp('/login')
    await screen.findByRole('heading', { name: '로그인' })
    client.setQueryData(['probe'], 1) // 401처럼 처리되면 세션 비우기(queryClient.clear)로 사라진다
    await fillLogin('blocked@school.ac.kr', 'password1234')
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toBe('이용이 제한된 계정이에요. 문의는 sundakgukbab1234@gmail.com로 보내 주세요.')
    expect(screen.queryByText('로그인이 필요해요. 입력하던 내용은 저장되지 않아요.')).toBeNull()
    expect(router.state.location.pathname).toBe('/login')
    expect(client.getQueryData(['probe'])).toBe(1)
    // 틀린 비밀번호면 지금과 같은 실패 문구(막힌 사실을 드러내지 않는다)
    await userEvent.clear(screen.getByLabelText('비밀번호'))
    await userEvent.type(screen.getByLabelText('비밀번호'), 'wrong-password')
    await userEvent.click(screen.getByRole('button', { name: '로그인' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('이메일 또는 비밀번호가 맞지 않아요.'))
  })

  test('18. 인증 전 안내와 재발송 진입이 항상 보이고, 인증 전 로그인도 같은 실패 문구', async () => {
    await post('/api/auth/signup', { email: EMAIL })
    renderApp('/login')
    await screen.findByText(/아직 인증 전이라면 인증 메일 다시 받기/)
    await fillLogin(EMAIL, 'password1234')
    expect((await screen.findByRole('alert')).textContent).toBe('이메일 또는 비밀번호가 맞지 않아요.')
    // 로그인 화면의 재발송 진입: 방금 보냈으니 한도 안내가 나온다
    expect((screen.getByLabelText('인증 메일 받을 이메일') as HTMLInputElement).value).toBe(EMAIL) // 로그인 화면에 입력한 이메일이 따라온다
    await userEvent.click(screen.getByRole('button', { name: '인증 메일 다시 받기' }))
    await screen.findByText(/잠시 뒤에 다시 시도해 주세요/)
  })

  test('017: 로그인 화면의 재발송이 하루 상한이면 남은 시간 없는 안내, 입력한 메일은 남는다', async () => {
    mockState.pending.push({ email: 'daily-limit@snu.ac.kr', token: 'tok-d', lastSentAt: 0 })
    renderApp('/login')
    const input = (await screen.findByLabelText('인증 메일 받을 이메일')) as HTMLInputElement
    await userEvent.type(input, 'daily-limit@snu.ac.kr')
    await userEvent.click(screen.getByRole('button', { name: '인증 메일 다시 받기' }))
    expect((await screen.findByRole('alert')).textContent).toBe('오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요.')
    expect(input.value).toBe('daily-limit@snu.ac.kr')
  })

  test('재발송 400의 이메일 필드 문구를 버리지 않고 보여준다', async () => {
    server.use(http.post('/api/auth/signup/resend', () => HttpResponse.json({ title: 'Bad Request', status: 400, errors: [{ field: 'email', message: '이메일 형식이 아니에요' }] }, { status: 400 })))
    renderApp('/login')
    await userEvent.type(await screen.findByLabelText('인증 메일 받을 이메일'), 'x@y')
    await userEvent.click(screen.getByRole('button', { name: '인증 메일 다시 받기' }))
    await screen.findByText('이메일 형식이 아니에요')
  })

  test('19. 비밀번호는 가려지고 어디에도 저장되지 않는다', async () => {
    const { router } = renderApp('/login')
    const pw = await screen.findByLabelText('비밀번호')
    expect(pw.getAttribute('type')).toBe('password')
    await fillLogin('organizer@school.ac.kr', 'password1234')
    await screen.findByRole('link', { name: /^알림/ })
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
    expect(router.state.location.search + router.state.location.pathname).not.toContain('password')
  })

  test('13. 로그아웃 후 뒤로 가도 이전 내용이 안 보이고 로그인을 요구한다', async () => {
    seedGroupBuy()
    mockState.sessionMemberId = 1
    const { router, client } = renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    await router.navigate('/me') // 로그아웃은 내 활동 아래(design-v2 3.1), 상세엔 하단 탭이 없다(3.3)
    await userEvent.click(await screen.findByRole('button', { name: '로그아웃' }))
    await screen.findByRole('heading', { name: '로그인' })
    expect(client.getQueryCache().getAll()).toHaveLength(0)
    await router.navigate(-2) // /me를 건너 상세 기록으로
    await screen.findByRole('heading', { name: '로그인' })
    expect(screen.queryByText('햇반 24개 공구')).toBeNull()
  })

  test('31. 사용 중 세션이 만료(401)되면 로그인으로 가고 입력 소실을 안내한다', async () => {
    seedGroupBuy()
    mockState.sessionMemberId = 1
    const { client } = renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    mockState.sessionExpired = true
    await client.invalidateQueries({ queryKey: ['groupbuy'] })
    await screen.findByRole('heading', { name: '로그인' })
    screen.getByText('로그인이 필요해요. 입력하던 내용은 저장되지 않아요.')
  })
})

describe('가입·인증 (변경 B2: 가입은 이메일만, 이름·비밀번호·동의는 인증 화면)', () => {
  async function signupAs(email = EMAIL) {
    await userEvent.type(screen.getByLabelText('이메일'), email)
    await userEvent.click(screen.getByRole('button', { name: '가입하기' }))
  }
  const newToken = async () => {
    await post('/api/auth/signup', { email: EMAIL })
    return mockState.pending[0]!.token
  }
  async function fillVerify(over: Partial<{ name: string; pw: string; consent: boolean; terms: boolean }> = {}) {
    const o = { name: '새내기', pw: 'password1234', consent: true, terms: true, ...over }
    if (o.name) await userEvent.type(screen.getByLabelText('표시 이름'), o.name)
    if (o.pw) await userEvent.type(screen.getByLabelText('비밀번호'), o.pw)
    if (o.consent) await userEvent.click(screen.getByRole('checkbox', { name: CONSENT_BOX }))
    if (o.terms) await userEvent.click(screen.getByRole('checkbox', { name: TERMS_BOX }))
    await userEvent.click(screen.getByRole('button', { name: '인증 완료하기' }))
  }

  test('8. 가입 화면은 이메일 하나만 받고, 제출하면 인증 메일 안내와 재발송 대기 안내가 나온다', async () => {
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    expect(screen.queryByLabelText('표시 이름')).toBeNull()
    expect(screen.queryByLabelText('비밀번호')).toBeNull()
    expect(screen.queryByRole('checkbox')).toBeNull()
    screen.getByText('대학 메일(ac.kr 등)로만 가입할 수 있어요.')
    await signupAs()
    await screen.findByRole('heading', { name: /인증 메일을 보냈어요/ })
    const resend = screen.getByRole('button', { name: /인증 메일 다시 보내기/ }) as HTMLButtonElement
    expect(resend.getAttribute('aria-disabled')).toBe('true') // Button은 포커스 유지를 위해 네이티브 disabled 대신 aria-disabled
    screen.getByText(/다시 보낼 수 있어요/)
  })

  test('8. 학교 이메일이 아니면 이메일 옆에 오류', async () => {
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    await signupAs('x@gmail.com')
    const input = screen.getByLabelText('이메일')
    await waitFor(() => expect(input.getAttribute('aria-invalid')).toBe('true'))
    expect(document.getElementById(input.getAttribute('aria-describedby')!)!.textContent).toBe('대학 메일로만 가입할 수 있습니다.')
  })

  const DAILY = '오늘은 메일을 더 보낼 수 없어요. 내일 다시 시도해 주세요.'
  test('017: 가입 신청이 하루 상한(429 DAILY_MAIL_LIMIT)이면 남은 시간 없는 안내, 입력한 메일은 남는다', async () => {
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    await signupAs('daily-limit@snu.ac.kr')
    expect((await screen.findByRole('alert')).textContent).toBe(DAILY)
    expect((screen.getByLabelText('이메일') as HTMLInputElement).value).toBe('daily-limit@snu.ac.kr')
  })

  test('017: 가입 뒤 재발송이 하루 상한이면 같은 안내, 보낸 주소는 그대로', async () => {
    server.use(http.post('/api/auth/signup', () => HttpResponse.json({ email: 'daily-limit@snu.ac.kr', resendAvailableAt: '2020-01-01T00:00:00+09:00' }, { status: 202 })))
    mockState.pending.push({ email: 'daily-limit@snu.ac.kr', token: 'tok-d', lastSentAt: 0 })
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    await signupAs('daily-limit@snu.ac.kr')
    await userEvent.click(await screen.findByRole('button', { name: /인증 메일 다시 보내기/ }))
    expect((await screen.findByRole('alert')).textContent).toBe(DAILY)
    screen.getByText(/daily-limit@snu\.ac\.kr로 인증 메일을 보냈어요/)
  })

  test('가입 뒤 재발송이 404면 신청 내역 없음/이미 인증 완료 문구 (공구 문구가 아님)', async () => {
    server.use(
      http.post('/api/auth/signup', () => HttpResponse.json({ email: EMAIL, resendAvailableAt: '2020-01-01T00:00:00+09:00' }, { status: 202 })),
      http.post('/api/auth/signup/resend', () => HttpResponse.json({ title: 'NOT_FOUND', status: 404 }, { status: 404 })),
    )
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    await signupAs()
    await userEvent.click(await screen.findByRole('button', { name: /인증 메일 다시 보내기/ }))
    await screen.findByText('신청 내역이 없거나 이미 인증을 마쳤어요. 로그인하거나 가입해 주세요.')
    expect(screen.queryByText('찾을 수 없는 공구예요.')).toBeNull()
  })

  test('로그인한 채 인증 링크를 열면 안내와 로그아웃 버튼, 로그아웃하면 인증 폼', async () => {
    mockState.sessionMemberId = 1
    const { router } = renderApp('/verify?token=abc')
    await screen.findByText('이미 로그인돼 있어요. 다른 계정으로 가입을 마치려면 로그아웃해 주세요.')
    expect(router.state.location.pathname).toBe('/verify')
    await userEvent.click(within(screen.getByRole('main')).getByRole('button', { name: '로그아웃' }))
    await screen.findByLabelText('표시 이름')
    expect(router.state.location.pathname).toBe('/verify')
  })

  test('009: 인증 때 학교 판정이 실패하면(errors[token]) 그 문구를 보여준다', async () => {
    const token = await newToken()
    server.use(http.post('/api/auth/verify', () => HttpResponse.json({ title: 'Bad Request', status: 400, errors: [{ field: 'token', message: '이 메일로는 더 이상 가입할 수 없습니다.' }] }, { status: 400 })))
    renderApp(`/verify?token=${token}`)
    await screen.findByLabelText('표시 이름')
    await fillVerify()
    await screen.findByText('이 메일로는 더 이상 가입할 수 없습니다.')
  })

  test('이미 가입된 이메일이면 안내와 로그인 링크', async () => {
    renderApp('/signup')
    await screen.findByRole('heading', { name: '가입' })
    await signupAs('organizer@school.ac.kr')
    await screen.findByText('이미 가입된 이메일이에요. 로그인해 주세요.')
  })

  test('9. 링크를 열기만 하면 요청이 가지 않고 폼이 보인다. 제출하면 로그인 상태로 /', async () => {
    const token = await newToken()
    const { router } = renderApp(`/verify?token=${token}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    screen.getByLabelText('표시 이름')
    expect(screen.getByLabelText('비밀번호').getAttribute('type')).toBe('password')
    expect(mockState.pending).toHaveLength(1) // 열기만으로는 소진되지 않는다
    expect(mockState.members.some((m) => m.email === EMAIL)).toBe(false)
    await fillVerify()
    await screen.findByRole('link', { name: /^알림/ })
    expect(router.state.location.pathname).toBe('/')
    expect(mockState.pending).toHaveLength(0)
  })

  test('9. 동의 안내문을 볼 수 있다', async () => {
    renderApp(`/verify?token=${await newToken()}`)
    await userEvent.click(await screen.findByText('자세히 보기')) // 010: docs/consent-v1.md 본문
    screen.getByText('캠공은 같은 학교 학생끼리 공동구매를 하기 위해 아래 정보를 받습니다.')
  })

  test('9. 필드 오류는 각 입력란 옆에 한 번에 보이고 입력값이 유지되며, 같은 링크로 고쳐 다시 제출하면 성공한다', async () => {
    const token = await newToken()
    renderApp(`/verify?token=${token}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ name: '가', pw: 'short' })
    const name = screen.getByLabelText('표시 이름') as HTMLInputElement
    const pw = screen.getByLabelText('비밀번호') as HTMLInputElement
    await waitFor(() => expect(name.getAttribute('aria-invalid')).toBe('true'))
    expect(pw.getAttribute('aria-invalid')).toBe('true')
    expect(described(pw)).toContain('비밀번호는 8자 이상이어야 합니다.')
    expect(name.value).toBe('가')
    expect(pw.value).toBe('short')
    expect(mockState.pending).toHaveLength(1) // 400에서는 토큰이 소진되지 않는다
    await userEvent.clear(name)
    await userEvent.type(name, '새내기')
    await userEvent.clear(pw)
    await userEvent.type(pw, 'password1234')
    await userEvent.click(screen.getByRole('button', { name: '인증 완료하기' }))
    await screen.findByRole('link', { name: /^알림/ })
  })

  /** 체크박스 아래 안내(aria-invalid·aria-describedby로 연결) */
  const boxError = (name: string) => {
    const box = screen.getByRole('checkbox', { name })
    expect(box.getAttribute('aria-invalid')).toBe('true')
    return document.getElementById(box.getAttribute('aria-describedby')!)!.textContent
  }
  const countVerify = () => {
    const sent = { n: 0 }
    server.events.on('request:start', ({ request }) => void (request.url.endsWith('/api/auth/verify') && sent.n++))
    onTestFinished(() => server.events.removeAllListeners())
    return sent
  }

  test('9. 개인정보 동의 없이 제출하면 요청을 보내지 않고 그 체크박스 아래 안내, 이름·비밀번호는 그대로(016 T015 d7428f9)', async () => {
    const sent = countVerify()
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ consent: false })
    await screen.findByText('개인정보 수집·이용에 동의해 주세요.')
    expect(boxError(CONSENT_BOX)).toBe('개인정보 수집·이용에 동의해 주세요.')
    expect(sent.n).toBe(0)
    expect((screen.getByLabelText('표시 이름') as HTMLInputElement).value).toBe('새내기')
    expect((screen.getByLabelText('비밀번호') as HTMLInputElement).value).toBe('password1234')
  })

  test('016: 두 동의가 다 빠지면 안내 두 개가 한 번에, 요청은 안 간다', async () => {
    const sent = countVerify()
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ consent: false, terms: false })
    await screen.findByText('개인정보 수집·이용에 동의해 주세요.')
    expect(boxError(CONSENT_BOX)).toBe('개인정보 수집·이용에 동의해 주세요.')
    expect(boxError(TERMS_BOX)).toBe('이용약관에 동의해 주세요.')
    expect(sent.n).toBe(0)
  })

  test('9. 서버의 errors[consent]도 개인정보 동의 체크박스 아래에', async () => {
    server.use(http.post('/api/auth/verify', () => HttpResponse.json({ title: 'Bad Request', status: 400, errors: [{ field: 'consent', message: '동의가 필요해요' }] }, { status: 400 })))
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify()
    await waitFor(() => expect(boxError(CONSENT_BOX)).toBe('동의가 필요해요'))
    expect(screen.queryByRole('link', { name: /^알림/ })).toBeNull()
  })

  test('016: 약관 체크 없이 제출하면 요청을 보내지 않고 약관 항목에 안내, 이름·비밀번호는 그대로', async () => {
    const sent = countVerify()
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    const box = screen.getByRole('checkbox', { name: TERMS_BOX })
    expect((box as HTMLInputElement).checked).toBe(false) // 처음엔 꺼져 있다
    await fillVerify({ terms: false })
    await screen.findByText('이용약관에 동의해 주세요.')
    expect(box.getAttribute('aria-invalid')).toBe('true')
    expect(document.getElementById(box.getAttribute('aria-describedby')!)!.textContent).toBe('이용약관에 동의해 주세요.')
    expect(sent.n).toBe(0)
    expect((screen.getByLabelText('표시 이름') as HTMLInputElement).value).toBe('새내기')
    expect((screen.getByLabelText('비밀번호') as HTMLInputElement).value).toBe('password1234')
  })

  test('016: 서버의 errors[termsConsent]도 약관 체크박스 아래에', async () => {
    server.use(http.post('/api/auth/verify', () => HttpResponse.json({ title: 'Bad Request', status: 400, errors: [{ field: 'termsConsent', message: '이용약관에 동의해야 합니다.' }] }, { status: 400 })))
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify()
    const box = screen.getByRole('checkbox', { name: TERMS_BOX })
    await waitFor(() => expect(box.getAttribute('aria-invalid')).toBe('true'))
    expect(document.getElementById(box.getAttribute('aria-describedby')!)!.textContent).toBe('이용약관에 동의해야 합니다.')
  })

  test('016: 제출 본문에 termsConsent: true, termsVersion: v1', async () => {
    let body: unknown
    server.events.on('request:start', async ({ request }) => void (request.url.endsWith('/api/auth/verify') && (body = await request.clone().json())))
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify()
    await screen.findByRole('link', { name: /^알림/ })
    expect(body).toMatchObject({ consent: true, consentVersion: 'v1', termsConsent: true, termsVersion: 'v1' })
    server.events.removeAllListeners()
  })

  test('016: "이용약관 보기"는 /terms를 새 창으로 여는 링크다(약관 체크박스 곁)', async () => {
    renderApp(`/verify?token=${await newToken()}`)
    const link = await screen.findByRole('link', { name: '이용약관 보기 (새 창)' })
    expect([link.getAttribute('href'), link.getAttribute('target'), link.getAttribute('rel')]).toEqual(['/terms', '_blank', 'noopener'])
    const box = screen.getByRole('checkbox', { name: TERMS_BOX })
    const consent = screen.getByRole('checkbox', { name: '개인정보 수집·이용에 동의해요.' })
    expect(consent.compareDocumentPosition(box) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy() // 개인정보 동의 아래
  })

  test('017: 흔한 비밀번호면 비밀번호 칸 아래 서버 문구, 이름·동의 체크는 그대로, 다른 비밀번호로 다시 내면 된다', async () => {
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ pw: 'Password1' })
    const pw = screen.getByLabelText('비밀번호') as HTMLInputElement
    await waitFor(() => expect(pw.getAttribute('aria-invalid')).toBe('true'))
    expect(described(pw)).toContain('너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요.')
    expect((screen.getByLabelText('표시 이름') as HTMLInputElement).value).toBe('새내기')
    expect((screen.getByRole('checkbox', { name: CONSENT_BOX }) as HTMLInputElement).checked).toBe(true)
    expect((screen.getByRole('checkbox', { name: TERMS_BOX }) as HTMLInputElement).checked).toBe(true)
    await userEvent.clear(pw)
    await userEvent.type(pw, 'password1234')
    await userEvent.click(screen.getByRole('button', { name: '인증 완료하기' }))
    await screen.findByRole('link', { name: /^알림/ })
  })

  test('9. 이름이 이미 쓰이면 이름 입력란 오류이고, 이름만 바꿔 다시 제출하면 성공한다', async () => {
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ name: '개설자' })
    const name = screen.getByLabelText('표시 이름') as HTMLInputElement
    await waitFor(() => expect(name.getAttribute('aria-invalid')).toBe('true'))
    expect(described(name)).toContain('이미 쓰이는 이름이에요. 다른 이름을 입력해 주세요.')
    expect((screen.getByLabelText('비밀번호') as HTMLInputElement).value).toBe('password1234')
    await userEvent.clear(name)
    await userEvent.type(name, '다른이름')
    await userEvent.click(screen.getByRole('button', { name: '인증 완료하기' }))
    await screen.findByRole('link', { name: /^알림/ })
  })

  test.each([
    ['expired-token', '링크가 만료됐어요.', true],
    ['used-token', '이미 쓴 링크예요.', false],
    ['garbage', '올바르지 않은 링크예요.', false],
  ])('9. 인증 링크 %s → 이유 + 가입 화면 링크 (만료는 재발송 안내)', async (token, message, canResend) => {
    renderApp(`/verify?token=${token}`)
    await screen.findByLabelText('표시 이름')
    await fillVerify()
    const alert = await screen.findByText(message)
    await waitFor(() => expect(document.activeElement).toBe(alert)) // 검수: 폼이 사라져도 포커스가 body로 빠지지 않는다
    expect(screen.getByRole('link', { name: '가입 화면으로' }).getAttribute('href')).toBe('/signup')
    expect(!!screen.queryByRole('button', { name: '인증 메일 다시 받기' })).toBe(canResend)
  })

  test('검수: 이름·비밀번호 규칙 안내가 각 칸에 aria-describedby로 연결된다', async () => {
    renderApp(`/verify?token=${await newToken()}`)
    expect(described(await screen.findByLabelText('표시 이름'))).toBe('2~20자. 다른 사람에게 보이는 이름이에요.')
    expect(described(screen.getByLabelText('비밀번호'))).toBe('8자 이상(72바이트 이하).')
  })

  test('T031: 인증 때 학교 판정이 실패(400 errors[token])하면 폼을 닫고 그 문구와 가입 화면 링크를 보인다', async () => {
    server.use(http.post('/api/auth/verify', () => HttpResponse.json({ type: 'about:blank', title: 'Bad Request', status: 400, errors: [{ field: 'token', message: '이 메일로는 더 이상 가입할 수 없습니다.' }] }, { status: 400 })))
    renderApp(`/verify?token=${await newToken()}`)
    await screen.findByLabelText('표시 이름')
    await fillVerify()
    expect((await screen.findByRole('alert')).textContent).toBe('이 메일로는 더 이상 가입할 수 없습니다.')
    expect(screen.getByRole('link', { name: '가입 화면으로' }).getAttribute('href')).toBe('/signup')
    expect(screen.queryByLabelText('표시 이름')).toBeNull() // 다시 눌러도 계속 실패할 폼을 남기지 않는다
    expect(screen.queryByRole('button', { name: '인증 메일 다시 받기' })).toBeNull()
  })

  test('9. token 쿼리가 없으면 올바르지 않은 링크와 같은 안내', async () => {
    renderApp('/verify')
    await screen.findByText('올바르지 않은 링크예요.')
    screen.getByRole('link', { name: '가입 화면으로' })
  })

  test('19. 인증 화면의 비밀번호도 주소·저장소에 남지 않는다', async () => {
    const { router } = renderApp(`/verify?token=${await newToken()}`)
    await screen.findByRole('heading', { name: '이메일 인증' })
    await fillVerify({ pw: 'secret-pass-99' })
    await screen.findByRole('link', { name: /^알림/ })
    expect(router.state.location.search + router.state.location.pathname).not.toContain('secret-pass-99')
    expect(JSON.stringify({ ...localStorage })).not.toContain('secret-pass-99')
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('secret-pass-99')
  })
})

test('design-v2 3.5: 로그인 화면의 인증 메일 다시 받기는 처음엔 접혀 있다', async () => {
  renderApp('/login')
  const summary = await screen.findByText('가입했는데 아직 인증 전이라면 인증 메일 다시 받기')
  const details = summary.closest('details')!
  expect(details.open).toBe(false)
  await userEvent.click(summary)
  expect(details.open).toBe(true)
  screen.getByRole('button', { name: '인증 메일 다시 받기' })
})

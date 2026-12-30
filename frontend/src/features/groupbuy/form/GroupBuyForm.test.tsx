import { onlineManager } from '@tanstack/react-query'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { describe, expect, onTestFinished, test, vi } from 'vitest'
import { mockState } from '../../../mocks/state'
import { server } from '../../../mocks/server'
import { toKstLocalInput } from '../../../shared/lib/time'
import { seedGroupBuy } from '../../../test/factories'
import { renderApp } from '../../../test/utils'

const inDays = (n: number) => toKstLocalInput(new Date(Date.now() + n * 86_400_000).toISOString())

async function fillForm(over: Record<string, string> = {}) {
  const v = { title: '햇반 24개 공구', itemName: '햇반 210g', itemUrl: 'https://example.com/a', unitPrice: '1200', totalQuantity: '24', organizerQuantity: '9', deadline: inDays(2), openChatUrl: 'https://open.kakao.com/o/x', ...over }
  await userEvent.type(screen.getByLabelText('제목'), v.title)
  await userEvent.click(screen.getByRole('radio', { name: '식품' })) // 카테고리는 라디오(design-v2 3.4)
  await userEvent.type(screen.getByLabelText('상품명'), v.itemName)
  await userEvent.type(screen.getByLabelText('구매처 링크'), v.itemUrl)
  await userEvent.type(screen.getByLabelText('총 가격'), String(Number(v.unitPrice) * Number(v.totalQuantity))) // 개당 가격은 총 가격 ÷ 총 수량
  await userEvent.type(screen.getByLabelText('총 수량'), v.totalQuantity)
  await userEvent.type(screen.getByLabelText('내 수량'), v.organizerQuantity)
  fireEvent.change(screen.getByLabelText('마감'), { target: { value: v.deadline } })
  await userEvent.type(screen.getByLabelText('오픈채팅 링크'), v.openChatUrl)
}

const description = (el: HTMLElement) => (el.getAttribute('aria-describedby') ?? '').split(' ').map((id) => document.getElementById(id)?.textContent ?? '').join(' ')
const HINT = '전화번호·계좌번호는 적지 마세요. 입금 안내는 오픈채팅에서 해요.'

const asOrganizer = () => {
  mockState.sessionMemberId = 1
}

describe('개설 폼 (US3)', () => {
  test('구매처·오픈채팅 링크는 필수임을 안내한다(001 계약: 필수)', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    screen.getByText('필수예요. https 주소만 쓸 수 있어요.')
    screen.getByText('필수예요. https 주소만 쓸 수 있어요. 모집이 끝나면 참여자에게만 보여요.')
  })

  test('T018: 설명 칸에 연락처·계좌를 적지 말라는 안내가 aria-describedby로 연결된다', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    expect(description(await screen.findByRole('textbox', { name: '설명' }))).toBe(HINT)
  })

  test('14. 내 부담 금액을 미리 보여준다(1,200 × 9 = 10,800원)', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await userEvent.type(screen.getByLabelText('총 가격'), '28800')
    await userEvent.type(screen.getByLabelText('총 수량'), '24')
    await userEvent.type(screen.getByLabelText('내 수량'), '9')
    screen.getByText('개당 가격 1,200원')
    screen.getByText('내 부담 금액 10,800원')
  })

  test('15. 마감은 KST로 입력해 +09:00 오프셋 ISO로 전송된다(기기 시간대 UTC)', async () => {
    asOrganizer()
    let body: Record<string, unknown> = {}
    server.use(
      http.post('/api/groupbuys', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>
        return HttpResponse.json({ id: 77 }, { status: 201 })
      }),
    )
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ deadline: '2099-11-01T18:00' })
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await waitFor(() => expect(body.deadline).toBe('2099-11-01T18:00:00+09:00'))
    expect(body).toMatchObject({ unitPrice: 1200, totalQuantity: 24, organizerQuantity: 9, category: 'FOOD' })
  })

  test('16. 서버 400 errors[]가 해당 필드 옆에 한 번에 보이고 입력값은 유지된다', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ unitPrice: '2000000', totalQuantity: '1', organizerQuantity: '0', itemUrl: 'http://insecure.example.com', deadline: inDays(-1) })
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    const err = (label: string) => {
      const el = screen.getByLabelText(label)
      return document.getElementById(el.getAttribute('aria-describedby') ?? '')?.textContent
    }
    await waitFor(() => expect(err('총 가격')).toBeTruthy())
    expect(err('총 수량')).toBeTruthy()
    expect(err('내 수량')).toBeTruthy()
    expect(err('구매처 링크')).toBeTruthy()
    expect(err('마감')).toBeTruthy()
    expect(err('제목')).toBeUndefined() // 맞는 필드에는 오류가 없다
    expect((screen.getByLabelText('총 가격') as HTMLInputElement).value).toBe('2000000') // 입력값 유지
    expect((screen.getByLabelText('제목') as HTMLInputElement).value).toBe('햇반 24개 공구')
    // 처리 중 비활성화된 제출 버튼에서 포커스가 사라지지 않게, 화면 순서상 첫 오류 필드로 옮긴다
    expect(document.activeElement).toBe(screen.getByLabelText('구매처 링크'))
  })

  test('16b. 폼에 없는 필드 오류는 폼 상단에 모인다', async () => {
    asOrganizer()
    server.use(
      http.post('/api/groupbuys', () =>
        HttpResponse.json({ title: 'Bad Request', status: 400, errors: [{ field: 'title', message: '제목이 이상해요' }, { field: 'mystery', message: '알 수 없는 필드 오류' }] }, { status: 400 }),
      ),
    )
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByText('알 수 없는 필드 오류')
    const title = screen.getByLabelText('제목')
    expect(document.getElementById(title.getAttribute('aria-describedby')!)!.textContent).toBe('제목이 이상해요')
  })

  test('17. 개설에 성공하면 새 상세로 이동한다', async () => {
    asOrganizer()
    const { router } = renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ title: '새로 연 공구' })
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByRole('heading', { name: '새로 연 공구' })
    expect(router.state.location.pathname).toMatch(/^\/groupbuys\/\d+$/)
  })

  test('수령 장소(선택)는 적으면 상세에 보이고, 비우면 항목이 없다', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ title: '장소 있는 공구' })
    await userEvent.type(screen.getByLabelText('수령 장소 (선택)'), ' 행복기숙사 1층 로비 ')
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByRole('heading', { name: '장소 있는 공구' })
    screen.getByText('행복기숙사 1층 로비')
    expect(screen.getByText('수령 장소').tagName).toBe('DT')
  })

  test('수령 장소를 비운 공구의 상세에는 수령 장소 항목이 없다', async () => {
    seedGroupBuy({ pickupPlace: null })
    asOrganizer()
    renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    expect(screen.queryByText('수령 장소')).toBeNull()
  })

  test('수령 장소 51자는 서버 오류가 그 칸 옆에 붙는다', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    await userEvent.type(screen.getByLabelText('수령 장소 (선택)'), '가'.repeat(51))
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText('수령 장소 (선택)')))
    expect(screen.getByLabelText('수령 장소 (선택)').getAttribute('aria-invalid')).toBe('true')
  })

  test('수정 화면에는 저장된 수령 장소가 채워진다', async () => {
    seedGroupBuy({ openChatUrl: 'https://open.kakao.com/o/abc', pickupPlace: 'B동 로비' })
    asOrganizer()
    renderApp('/groupbuys/1/edit')
    await waitFor(() => expect((screen.getByLabelText('수령 장소 (선택)') as HTMLInputElement).value).toBe('B동 로비'))
  })

  test('제출 중에는 버튼이 비활성화되어 한 번만 전송된다', async () => {
    asOrganizer()
    let calls = 0
    server.use(
      http.post('/api/groupbuys', async () => {
        calls++
        await delay(100)
        return HttpResponse.json({ id: 77 }, { status: 201 })
      }),
    )
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    const btn = screen.getByRole('button', { name: '공구 열기' }) as HTMLButtonElement
    await userEvent.click(btn)
    await userEvent.click(btn)
    expect(btn.getAttribute('aria-disabled')).toBe('true') // Button은 포커스 유지를 위해 네이티브 disabled 대신 aria-disabled
    await waitFor(() => expect(calls).toBe(1))
  })

  test('중복 요청(409 DUPLICATE_REQUEST)은 안내한다', async () => {
    asOrganizer()
    server.use(http.post('/api/groupbuys', () => HttpResponse.json({ title: 'DUPLICATE_REQUEST', status: 409 }, { status: 409 })))
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByText('같은 공구가 이미 열려 있어요.')
  })
})

describe('수정 폼', () => {
  test('18. 현재 값이 채워지고 마감 연장만/총 수량 ≥ 확보 안내가 보인다', async () => {
    const g = seedGroupBuy({ participations: [{ memberId: 1, quantity: 3 }, { memberId: 2, quantity: 6 }] })
    asOrganizer()
    renderApp('/groupbuys/1/edit')
    await screen.findByRole('heading', { name: '공구 수정' })
    await waitFor(() => expect((screen.getByLabelText('제목') as HTMLInputElement).value).toBe('햇반 24개 공구'))
    expect((screen.getByLabelText('내 수량') as HTMLInputElement).value).toBe('3')
    expect((screen.getByLabelText('마감') as HTMLInputElement).value).toBe(toKstLocalInput(g.deadline))
    expect((screen.getByLabelText('오픈채팅 링크') as HTMLInputElement).value).toBe('')
    screen.getByText(/마감은 늘리기만 할 수 있어요/)
    screen.getByText(/총 수량은 확보 수량\(9개\) 이상이어야 해요/)
  })

  test('T018: 수정 폼 설명 칸에도 같은 안내가 연결되고, 오류가 나면 오류와 안내가 함께 연결된다', async () => {
    seedGroupBuy()
    asOrganizer()
    server.use(http.put('/api/groupbuys/:id', () => HttpResponse.json({ type: 'about:blank', title: 'Bad Request', status: 400, errors: [{ field: 'description', message: '설명이 너무 길어요' }] }, { status: 400 })))
    renderApp('/groupbuys/1/edit')
    await screen.findByRole('heading', { name: '공구 수정' })
    const desc = await screen.findByRole('textbox', { name: '설명' })
    expect(description(desc)).toBe(HINT)
    await userEvent.click(screen.getByRole('button', { name: '수정 저장' }))
    await waitFor(() => expect(description(desc)).toBe(`설명이 너무 길어요 ${HINT}`))
  })

  test('수정에 성공하면 상세로 돌아간다(총 수량 < 확보는 필드 오류)', async () => {
    seedGroupBuy({ openChatUrl: 'https://open.kakao.com/o/abc' })
    asOrganizer()
    const { router } = renderApp('/groupbuys/1/edit')
    await waitFor(() => expect((screen.getByLabelText('제목') as HTMLInputElement).value).toBe('햇반 24개 공구'))
    const total = screen.getByLabelText('총 수량')
    await userEvent.clear(total)
    await userEvent.type(total, '5')
    await userEvent.click(screen.getByRole('button', { name: '수정 저장' }))
    await waitFor(() => expect(document.getElementById(total.getAttribute('aria-describedby') ?? '')?.textContent).toBeTruthy())
    await userEvent.clear(total)
    await userEvent.type(total, '30')
    await userEvent.click(screen.getByRole('button', { name: '수정 저장' }))
    await screen.findByText(/총 30개/)
    expect(router.state.location.pathname).toBe('/groupbuys/1')
  })

  test('수정 저장이 네트워크 오류이고 상세 재조회도 실패해도 폼과 입력값이 남는다', async () => {
    seedGroupBuy()
    asOrganizer()
    renderApp('/groupbuys/1/edit')
    const title = await screen.findByDisplayValue('햇반 24개 공구')
    await userEvent.type(title, ' 수정')
    let gets = 0
    server.use(
      http.put('/api/groupbuys/1', () => HttpResponse.error()),
      http.get('/api/groupbuys/1', () => { gets++; return HttpResponse.error() }),
    )
    await userEvent.click(screen.getByRole('button', { name: '수정 저장' }))
    await waitFor(() => expect(gets).toBeGreaterThan(0))
    await new Promise((r) => setTimeout(r, 50))
    expect((screen.getByLabelText('제목') as HTMLInputElement).value).toBe('햇반 24개 공구 수정')
  })

  test('개설자가 아니면 수정 화면을 거부한다', async () => {
    seedGroupBuy()
    mockState.sessionMemberId = 2
    renderApp('/groupbuys/1/edit')
    await screen.findByText('개설자만 쓸 수 있어요.')
    expect(screen.queryByRole('button', { name: '수정 저장' })).toBeNull()
  })
})

describe('취소·권한', () => {
  test('19. 취소는 확인 대화상자를 거친 뒤에만 실행되고 목록으로 이동한다', async () => {
    seedGroupBuy()
    asOrganizer()
    let cancelled = 0
    server.events.on('request:start', ({ request }) => {
      if (request.url.endsWith('/cancel')) cancelled++
    })
    const { router } = renderApp('/groupbuys/1')
    await userEvent.click(await screen.findByRole('button', { name: '공구 취소' }))
    const dialog = screen.getByRole('dialog')
    expect(cancelled).toBe(0)
    await userEvent.click(within(dialog).getByRole('button', { name: '돌아가기' }))
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(cancelled).toBe(0)
    await userEvent.click(screen.getByRole('button', { name: '공구 취소' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '공구 취소하기' }))
    await screen.findByText('공구를 취소했어요. 목록에서 사라졌어요.')
    expect(router.state.location.pathname).toBe('/')
    expect(cancelled).toBe(1)
    expect(mockState.groupBuys.map((g) => g.status)).toEqual(['CANCELLED']) // 015: 목도 지우지 않고 취소 상태로 둔다(운영자만 본다)
    server.events.removeAllListeners()
  })

  test('검수 5·6: 포커스 없이 연 대화상자를 닫으면 본문으로, 취소 성공 안내는 포커스를 받고 기록에 남지 않는다', async () => {
    seedGroupBuy()
    asOrganizer()
    const { router } = renderApp('/groupbuys/1')
    fireEvent.click(await screen.findByRole('button', { name: '공구 취소' })) // 버튼에 포커스가 가지 않는 경우
    await userEvent.keyboard('{Escape}')
    expect(document.activeElement).toBe(screen.getByRole('main'))
    fireEvent.click(screen.getByRole('button', { name: '공구 취소' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '공구 취소하기' }))
    const notice = await screen.findByText('공구를 취소했어요. 목록에서 사라졌어요.')
    await waitFor(() => expect(document.activeElement).toBe(notice))
    await waitFor(() => expect(router.state.location.state).toBeNull())
  })

  test('검수: 오프라인이어도 공구 취소 대화상자에 갇히지 않는다(요청을 바로 보내고 실패면 안내)', async () => {
    seedGroupBuy()
    asOrganizer()
    renderApp('/groupbuys/1')
    await userEvent.click(await screen.findByRole('button', { name: '공구 취소' }))
    onlineManager.setOnline(false)
    try {
      server.use(http.post('/api/groupbuys/1/cancel', () => HttpResponse.error()))
      await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '공구 취소하기' }))
      await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')
      expect(screen.queryByRole('dialog')).toBeNull()
    } finally {
      onlineManager.setOnline(true)
    }
  })

  test('취소가 NOT_MODIFIABLE로 거부되면 사유 문구를 보인다', async () => {
    seedGroupBuy()
    asOrganizer()
    server.use(http.post('/api/groupbuys/1/cancel', () => HttpResponse.json({ title: 'NOT_MODIFIABLE', status: 409, reason: 'DEADLINE_PASSED' }, { status: 409 })))
    renderApp('/groupbuys/1')
    await userEvent.click(await screen.findByRole('button', { name: '공구 취소' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '공구 취소하기' }))
    await screen.findByText('이미 모집이 끝났거나 마감이 지나서 수정·취소할 수 없어요.')
  })

  test('취소 거부 뒤 상세가 마감됨으로 바뀌어 취소 버튼이 사라져도 사유 문구는 남는다', async () => {
    seedGroupBuy()
    asOrganizer()
    server.use(http.post('/api/groupbuys/1/cancel', () => HttpResponse.json({ title: 'NOT_MODIFIABLE', status: 409, reason: 'DEADLINE_PASSED' }, { status: 409 })))
    renderApp('/groupbuys/1')
    await userEvent.click(await screen.findByRole('button', { name: '공구 취소' }))
    mockState.groupBuys[0]!.deadline = new Date(Date.now() - 60_000).toISOString() // 그 사이 마감이 지났다
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '공구 취소하기' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: '공구 취소' })).toBeNull())
    screen.getByText('이미 모집이 끝났거나 마감이 지나서 수정·취소할 수 없어요.')
  })

  test.each([[2], [3]])('20. 개설자가 아닌 회원(%i)에게는 수정·취소 버튼이 없다', async (id) => {
    seedGroupBuy()
    mockState.sessionMemberId = id
    renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    expect(screen.queryByRole('link', { name: '수정' })).toBeNull()
    expect(screen.queryByRole('button', { name: '공구 취소' })).toBeNull()
  })
})

describe('뒤로 가기는 다 쓴 폼으로 돌아가지 않는다 (design-v2 4단계 검수 2)', () => {
  test('목록 → 공구 열기 → 만들기 → 상세에서 뒤로 = 목록', async () => {
    asOrganizer()
    const { router } = renderApp('/')
    await screen.findByRole('heading', { name: '공구 목록' })
    await router.navigate('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    await userEvent.click(screen.getByRole('link', { name: '뒤로' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })

  test('목록 → 상세 → 수정 → 저장 → 상세에서 뒤로 = 목록', async () => {
    seedGroupBuy({ openChatUrl: 'https://open.kakao.com/o/abc' })
    asOrganizer()
    const { router } = renderApp('/')
    await screen.findByRole('heading', { name: '공구 목록' })
    await router.navigate('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    await router.navigate('/groupbuys/1/edit')
    const title = await screen.findByLabelText('제목')
    await waitFor(() => expect((title as HTMLInputElement).value).toBe('햇반 24개 공구'))
    await userEvent.clear(title)
    await userEvent.type(title, '햇반 고친 공구')
    await userEvent.click(screen.getByRole('button', { name: '수정 저장' }))
    await screen.findByRole('heading', { name: '햇반 고친 공구' })
    expect(router.state.location.pathname).toBe('/groupbuys/1')
    await userEvent.click(screen.getByRole('link', { name: '뒤로' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })

  test('새 탭에서 연 공구 열기(첫 기록) → 만들기 → 뒤로 = 목록 (replace는 idx를 그대로 두고 key만 바꾼다)', async () => {
    asOrganizer()
    vi.spyOn(window.history, 'state', 'get').mockReturnValue({ idx: 0 }) // 브라우저의 첫 기록
    onTestFinished(() => { vi.restoreAllMocks() })
    const { router } = renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm()
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    await userEvent.click(screen.getByRole('link', { name: '뒤로' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })

  test('주소로 바로 연 상세의 뒤로는 목록으로 간다', async () => {
    seedGroupBuy()
    asOrganizer()
    const { router } = renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    expect(screen.getByRole('link', { name: '뒤로' }).getAttribute('href')).toBe('/')
    await userEvent.click(screen.getByRole('link', { name: '뒤로' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })
})

describe('공구 열기 화면 (design-v2 3.4)', () => {
  test('총 가격이 총 수량으로 나누어떨어지지 않으면 안내하고, 제출하면 요청 없이 총 가격 칸에서 멈춘다', async () => {
    asOrganizer()
    let posted = false
    server.use(http.post('/api/groupbuys', () => { posted = true; return HttpResponse.json({}, { status: 500 }) }))
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ unitPrice: '1000', totalQuantity: '3' })
    await userEvent.clear(screen.getByLabelText('총 가격'))
    await userEvent.type(screen.getByLabelText('총 가격'), '1000') // 1,000 ÷ 3
    screen.getByText('총 가격이 총 수량으로 나누어떨어지지 않아요')
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText('총 가격')))
    expect(document.getElementById(screen.getByLabelText('총 가격').getAttribute('aria-describedby') ?? '')?.textContent).toBe('총 가격이 총 수량으로 나누어떨어져야 해요')
    expect(posted).toBe(false)
    await userEvent.clear(screen.getByLabelText('총 가격'))
    await userEvent.type(screen.getByLabelText('총 가격'), '1200')
    screen.getByText('개당 가격 400원')
  })

  test('서버의 개당 가격 오류는 총 가격 칸에 붙고, 고치면 다시 제출된다', async () => {
    asOrganizer()
    const { router } = renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await fillForm({ unitPrice: '2000000', totalQuantity: '2', organizerQuantity: '1' }) // 개당 2,000,000원 > 1,000,000원
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText('총 가격')))
    expect(screen.getByLabelText('총 가격').getAttribute('aria-invalid')).toBe('true')
    await userEvent.clear(screen.getByLabelText('총 가격'))
    await userEvent.type(screen.getByLabelText('총 가격'), '2400')
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await waitFor(() => expect(router.state.location.pathname).toMatch(/^\/groupbuys\/\d+$/))
  })

  test('수정 화면의 총 가격은 개당 가격 × 총 수량으로 채워진다', async () => {
    seedGroupBuy({ openChatUrl: 'https://open.kakao.com/o/abc' }) // 개당 1,200원 × 24개
    asOrganizer()
    renderApp('/groupbuys/1/edit')
    await waitFor(() => expect((screen.getByLabelText('총 가격') as HTMLInputElement).value).toBe('28800'))
    screen.getByText('개당 가격 1,200원')
  })

  const split = () => screen.queryByText(/를 다른 사람과 나눠요/)
  async function setNumbers(price: string, total: string, mine: string) {
    for (const [label, v] of [['총 가격', price], ['총 수량', total], ['내 수량', mine]] as const) {
      const el = screen.getByLabelText(label)
      await userEvent.clear(el)
      if (v) await userEvent.type(el, v)
    }
  }

  test('계산 안내는 셋 다 1 이상 정수이고 내 수량 < 총 수량일 때만 보인다', async () => {
    asOrganizer()
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    expect(split()).toBeNull()
    await setNumbers('25200', '24', '')
    expect(split()).toBeNull() // 비었음
    await setNumbers('25200', '24', '1.5')
    expect(split()).toBeNull() // 정수 아님
    await setNumbers('0', '24', '6')
    expect(split()).toBeNull() // 1 미만
    await setNumbers('25200', '24', '24')
    expect(split()).toBeNull() // 내 수량 = 총 수량
    await setNumbers('25200', '24', '23')
    screen.getByText('나머지 1개를 다른 사람과 나눠요.')
    await setNumbers('25200', '24', '6')
    screen.getByText('나머지 18개를 다른 사람과 나눠요.')
  })

  test('카테고리는 "카테고리" 라디오 묶음이고 하단 탭 대신 닫기가 있다', async () => {
    asOrganizer()
    const { router } = renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    const group = screen.getByRole('radiogroup', { name: '카테고리' })
    expect(within(group).getAllByRole('radio')).toHaveLength(6)
    await userEvent.click(within(group).getByRole('radio', { name: '주방' }))
    expect((within(group).getByRole('radio', { name: '주방' }) as HTMLInputElement).checked).toBe(true)
    expect(screen.queryByRole('navigation', { name: '주 메뉴' })).toBeNull()
    await userEvent.click(screen.getByRole('link', { name: '닫기' })) // 주소로 바로 열었으면 목록으로
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
    await screen.findByRole('navigation', { name: '주 메뉴' })
  })

  test('수정 화면의 닫기: 주소로 바로 열었으면 상세로, 하단 탭 없음', async () => {
    seedGroupBuy({ openChatUrl: 'https://open.kakao.com/o/abc' })
    asOrganizer()
    const { router } = renderApp('/groupbuys/1/edit')
    await screen.findByRole('heading', { name: '공구 수정' })
    expect(screen.queryByRole('navigation', { name: '주 메뉴' })).toBeNull()
    await waitFor(() => expect((screen.getByRole('radio', { name: '식품' }) as HTMLInputElement).checked).toBe(true))
    await userEvent.click(screen.getByRole('link', { name: '닫기' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/groupbuys/1'))
  })

  test('카테고리가 첫 서버 오류면 포커스가 첫 라디오로 간다(라디오는 setError의 shouldFocus로 안 간다)', async () => {
    asOrganizer()
    server.use(http.post('/api/groupbuys', () => HttpResponse.json({ type: 'about:blank', title: 'Bad Request', status: 400, errors: [{ field: 'category', message: '카테고리를 선택해 주세요' }] }, { status: 400 })))
    renderApp('/groupbuys/new')
    await screen.findByRole('heading', { name: '공구 열기' })
    await userEvent.type(screen.getByLabelText('제목'), '카테고리 없음')
    fireEvent.change(screen.getByLabelText('마감'), { target: { value: inDays(2) } }) // 마감이 비면 요청 전에 막힌다
    await userEvent.click(screen.getByRole('button', { name: '공구 열기' }))
    await screen.findByText('카테고리를 선택해 주세요')
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('radio', { name: '식품' })))
  })
})

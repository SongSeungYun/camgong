import { onlineManager } from '@tanstack/react-query'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, test, vi } from 'vitest'
import { server } from '../../mocks/server'
import { mockState } from '../../mocks/state'
import { seedGroupBuy } from '../../test/factories'
import { renderApp } from '../../test/utils'

// 015 상세의 "운영자" 카드(plan 결정 8)
const OP = 90
const other = () => seedGroupBuy({ organizerId: 4, school: 'snu.ac.kr', participations: [{ memberId: 4, quantity: 1 }] })
let app: ReturnType<typeof renderApp>
const open = async () => {
  app = renderApp('/groupbuys/1')
  await screen.findByRole('heading', { name: '햇반 24개 공구' })
  return screen.findByRole('region', { name: '운영자' })
}
const cardHeading = () => within(screen.getByRole('region', { name: '운영자' })).getByRole('heading', { name: '운영자' })
/** 배지가 글 사이에 있어 문단 글자 전체로 찾는다 */
const notice = (text: string) => screen.findByText((_, el) => el?.tagName === 'P' && el.textContent === text)
const confirm = async (title: string) => {
  const dialog = await screen.findByRole('dialog', { name: title })
  await userEvent.click(within(dialog).getAllByRole('button').at(-1)!)
}

describe('운영자 카드', () => {
  test('운영자가 아니면 없다', async () => {
    seedGroupBuy()
    mockState.sessionMemberId = 2
    renderApp('/groupbuys/1')
    await screen.findByRole('heading', { name: '햇반 24개 공구' })
    expect(screen.queryByRole('region', { name: '운영자' })).toBeNull()
  })

  test('다른 학교 공구 내리기: 확인 문구 → 다시 읽어 내림 표시, 내리기 버튼이 사라진다', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    expect(screen.queryByRole('button', { name: '참여하기' })).toBeNull() // 운영자도 참여는 자기 학교만(FR-003)
    await userEvent.click(within(card).getByRole('button', { name: '공구 내리기' }))
    const dialog = screen.getByRole('dialog', { name: '공구를 내릴까요?' })
    within(dialog).getByText('운영자 말고는 아무도 볼 수 없게 되고, 참여자에게 알림이 가요. 되돌릴 수 없어요.')
    await confirm('공구를 내릴까요?')
    await notice('운영자만 보는 공구예요. 상태: 내림')
    expect(within(screen.getByRole('region', { name: '운영자' })).queryByRole('button', { name: '공구 내리기' })).toBeNull()
    expect(mockState.groupBuys[0]!.status).toBe('REMOVED')
    await waitFor(() => expect(document.activeElement).toBe(cardHeading())) // 누른 버튼이 사라져도 포커스가 body로 빠지지 않는다
  })

  test('막기 → 풀기 버튼으로 바뀌고, 풀면 다시 막기', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    await userEvent.click(within(card).getByRole('button', { name: '개설자 막기' }))
    within(screen.getByRole('dialog', { name: '개설자를 막을까요?' })).getByText('바로 로그아웃되고 로그인할 수 없어요. 이 회원이 연 모집 중 공구도 함께 내려져요.')
    await confirm('개설자를 막을까요?')
    await userEvent.click(await within(card).findByRole('button', { name: '개설자 풀기' }))
    within(screen.getByRole('dialog', { name: '개설자를 풀까요?' })).getByText('바로 다시 로그인할 수 있어요. 내려진 공구는 그대로예요.')
    await confirm('개설자를 풀까요?')
    await within(card).findByRole('button', { name: '개설자 막기' })
    expect(mockState.members.find((m) => m.id === 4)!.blocked).toBe(false)
  })

  test('검수: 오프라인이어도 확인 대화상자에 갇히지 않는다(요청을 바로 보내고 실패면 안내, 다시 연결될 때 확인 없이 실행되지 않게)', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    await userEvent.click(within(card).getByRole('button', { name: '공구 내리기' }))
    onlineManager.setOnline(false)
    try {
      server.use(http.post('/api/operator/groupbuys/1/remove', () => HttpResponse.error()))
      await confirm('공구를 내릴까요?')
      await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')
      expect(screen.queryByRole('dialog')).toBeNull()
    } finally {
      onlineManager.setOnline(true)
    }
  })

  test('내 공구에는 막기·풀기가 없고 내리기는 있다', async () => {
    seedGroupBuy({ organizerId: OP, participations: [{ memberId: OP, quantity: 1 }] })
    mockState.sessionMemberId = OP
    const card = await open()
    within(card).getByRole('button', { name: '공구 내리기' })
    expect(within(card).queryByRole('button', { name: /개설자/ })).toBeNull()
  })

  test('409 ORGANIZER_WITHDRAWN: 안내를 보이고 최신 상세로 막기 버튼이 사라진다', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    mockState.members.find((m) => m.id === 4)!.withdrawn = true
    await userEvent.click(within(card).getByRole('button', { name: '개설자 막기' }))
    await confirm('개설자를 막을까요?')
    await screen.findByText('탈퇴한 회원이라 막을 수 없어요.')
    await waitFor(() => expect(within(card).queryByRole('button', { name: '개설자 막기' })).toBeNull())
  })

  test('409 CANNOT_BLOCK_SELF 안내', async () => {
    other()
    mockState.sessionMemberId = OP
    server.use(http.post('/api/operator/groupbuys/1/organizer/block', () => HttpResponse.json({ title: 'CANNOT_BLOCK_SELF', status: 409 }, { status: 409 })))
    const card = await open()
    await userEvent.click(within(card).getByRole('button', { name: '개설자 막기' }))
    await confirm('개설자를 막을까요?')
    await screen.findByText('내가 연 공구의 개설자는 막을 수 없어요.')
  })

  test('403 OPERATOR_ONLY: 안내를 보이고 me를 다시 읽어 운영자 카드를 숨긴다', async () => {
    other() // 다른 학교 공구: 상세를 다시 읽으면 404라 안내가 사라진다. 그래서 이 오류에선 다시 읽지 않는다
    mockState.sessionMemberId = OP
    const card = await open()
    mockState.operatorEmail = ''
    await userEvent.click(within(card).getByRole('button', { name: '공구 내리기' }))
    await confirm('공구를 내릴까요?')
    const alert = await screen.findByText('운영자만 쓸 수 있어요.')
    await waitFor(() => expect(screen.queryByRole('region', { name: '운영자' })).toBeNull())
    screen.getByRole('heading', { name: '햇반 24개 공구' })
    await waitFor(() => expect(document.activeElement).toBe(alert)) // 카드가 사라져도 포커스는 안내로
  })

  test('내리기·막기에 성공하면 목록과 내 활동도 다시 읽는다', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    const spy = vi.spyOn(app.client, 'invalidateQueries')
    await userEvent.click(within(card).getByRole('button', { name: '개설자 막기' }))
    await confirm('개설자를 막을까요?')
    await within(card).findByRole('button', { name: '개설자 풀기' })
    const keys = spy.mock.calls.map(([f]) => JSON.stringify(f?.queryKey))
    expect(keys).toEqual(expect.arrayContaining(['["groupbuy",1]', '["groupbuys"]', '["myGroupbuys"]']))
  })

  test('다시 읽는 동안에도 대화상자를 다시 열고 돌아가기로 닫을 수 있다(요청이 끝나면 pending이 풀린다)', async () => {
    other()
    mockState.sessionMemberId = OP
    const card = await open()
    let release: () => void = () => {}
    let hold = true
    server.use(http.get('/api/groupbuys/:id', async () => { if (hold) await new Promise<void>((r) => (release = r)) }))
    await userEvent.click(within(card).getByRole('button', { name: '공구 내리기' }))
    await confirm('공구를 내릴까요?')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await userEvent.click(within(card).getByRole('button', { name: '개설자 막기' })) // 상세는 아직 다시 읽는 중
    const back = within(screen.getByRole('dialog', { name: '개설자를 막을까요?' })).getByRole('button', { name: '돌아가기' })
    expect(back.getAttribute('aria-disabled')).not.toBe('true')
    await userEvent.click(back)
    expect(screen.queryByRole('dialog')).toBeNull()
    hold = false
    release()
  })

  test('운영자도 같은 학교의 남의 모집 중 공구에서는 참여하기가 보인다(c64cd19 반대쪽)', async () => {
    seedGroupBuy()
    mockState.sessionMemberId = OP
    await open()
    screen.getByRole('button', { name: '참여하기' })
  })

  test('취소된 공구: 위에 운영자만 보는 공구 안내, 배지는 취소됨', async () => {
    seedGroupBuy({ status: 'CANCELLED' })
    mockState.sessionMemberId = OP
    await open()
    await notice('운영자만 보는 공구예요. 상태: 취소됨')
    expect(screen.getAllByText('취소됨').length).toBeGreaterThan(0)
  })
})

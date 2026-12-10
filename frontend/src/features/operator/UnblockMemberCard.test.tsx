import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test } from 'vitest'
import { mockState } from '../../mocks/state'
import { renderApp } from '../../test/utils'

// 015 내 활동의 "회원 풀기" 카드(운영자만)
const open = async () => {
  mockState.sessionMemberId = 90
  renderApp('/me')
  return screen.findByRole('region', { name: '회원 풀기' })
}
const submit = async (card: HTMLElement, email: string) => {
  const field = within(card).getByLabelText('이메일')
  await userEvent.clear(field)
  if (email) await userEvent.type(field, email)
  await userEvent.click(within(card).getByRole('button', { name: '회원 풀기' }))
}

describe('회원 풀기 카드', () => {
  test('운영자가 아니면 없다', async () => {
    mockState.sessionMemberId = 1
    renderApp('/me')
    await screen.findByRole('region', { name: '탈퇴' })
    expect(screen.queryByRole('region', { name: '회원 풀기' })).toBeNull()
  })

  test('204면 풀었어요, 그 회원은 다시 로그인할 수 있다', async () => {
    const card = await open()
    await submit(card, 'Blocked@school.ac.kr')
    await within(card).findByText('풀었어요.')
    expect(mockState.members.find((m) => m.id === 91)!.blocked).toBe(false)
  })

  test('404면 칸 아래에 안내, 입력값은 그대로', async () => {
    const card = await open()
    await submit(card, 'nobody@school.ac.kr')
    await within(card).findByText('이 이메일로 가입한 회원이 없어요.')
    expect(within(card).getByLabelText('이메일')).toHaveProperty('value', 'nobody@school.ac.kr')
    await submit(card, 'blocked@school.ac.kr') // 다시 보내면 옛 안내는 사라진다
    await within(card).findByText('풀었어요.')
    expect(within(card).queryByText('이 이메일로 가입한 회원이 없어요.')).toBeNull()
  })

  test('400이면 칸 옆에 서버 오류', async () => {
    const card = await open()
    await submit(card, '')
    await within(card).findByText('이메일을 입력해 주세요')
    expect(within(card).getByLabelText('이메일').getAttribute('aria-invalid')).toBe('true')
  })

  test('403 OPERATOR_ONLY: 안내를 남기고 카드는 숨긴다', async () => {
    const card = await open()
    mockState.operatorEmail = ''
    await submit(card, 'blocked@school.ac.kr')
    await screen.findByText('운영자만 쓸 수 있어요.')
    await waitFor(() => expect(screen.queryByRole('region', { name: '회원 풀기' })).toBeNull())
    await waitFor(() => expect(document.activeElement).toBe(screen.getByText('운영자만 쓸 수 있어요.'))) // 카드가 사라져도 포커스는 안내로
  })
})

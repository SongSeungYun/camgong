import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { expect, test } from 'vitest'
import { server } from '../mocks/server'
import { mockState } from '../mocks/state'
import { renderApp } from '../test/utils'

// 018 plan 결정 7의 5: 헤더 학교 칩은 schoolName, null이면 school 키
const LONG = '한국개발연구원국제정책대학원대학교'
const banner = async () => {
  const h = await screen.findByRole('banner')
  await within(h).findByRole('link', { name: /^알림/ })
  return h
}

test('schoolName이 있으면 그 이름, 칩에 말줄임 클래스', async () => {
  const id = mockState.nextMemberId++
  mockState.members.push({ id, displayName: '긴학교', email: 'l@kdis.ac.kr', password: 'password1234', school: 'kdis.ac.kr' }) // 목 이름표의 17자 이름
  mockState.sessionMemberId = id
  renderApp('/')
  const chip = within(await banner()).getByText(LONG)
  expect(chip.className).toContain('school')
  expect(chip.className).not.toContain('kdis')
  expect(within(await banner()).queryByText('kdis.ac.kr')).toBeNull()
})

test('schoolName이 null이면 school 키', async () => {
  mockState.sessionMemberId = 1 // 시드 school.ac.kr은 이름표에 없다
  renderApp('/')
  within(await banner()).getByText('school.ac.kr')
})

test('비로그인이면 칩이 없다', async () => {
  renderApp('/')
  const h = await screen.findByRole('banner')
  await within(h).findByRole('link', { name: '로그인' })
  expect(within(h).queryByText('school.ac.kr')).toBeNull()
  expect(h.querySelector('[class*="school"]')).toBeNull()
})

test('로그인 확인이 실패(5xx)하면 칩이 없다', async () => {
  server.use(http.get('/api/auth/me', () => HttpResponse.json({ title: 'x', status: 500 }, { status: 500 })))
  renderApp('/')
  const h = await screen.findByRole('banner')
  await within(h).findByRole('button', { name: '로그인 다시 확인' })
  await waitFor(() => expect(h.querySelector('[class*="school"]')).toBeNull())
})

import { expect, test, type Page } from '@playwright/test'

// 목 모드 기준. 015 운영자 기능: 내리기, 막기·풀기(상세와 이메일), 막힌 회원의 로그인 안내.
// 목 상태는 메모리라 로그인 뒤에는 앱 안에서(popstate) 이동한다. 시드: 운영자 operator@school.ac.kr, 막힌 회원 blocked@school.ac.kr,
// 48번은 snu.ac.kr 회원(4)이 연 모집 중 공구, 49번은 snue.ac.kr 회원(5)이 연 모집 중 공구다.
const clientNavigate = (page: Page, url: string) =>
  page.evaluate((u) => {
    history.pushState({}, '', u)
    dispatchEvent(new PopStateEvent('popstate'))
  }, url)

async function login(page: Page, email: string) {
  await page.goto('/login')
  await page.getByLabel('이메일', { exact: true }).fill(email)
  await page.getByLabel('비밀번호').fill('password1234')
  await page.getByRole('button', { name: '로그인', exact: true }).click()
}

const noSideScroll = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)

async function confirm(page: Page, title: string, label: string) {
  const dialog = page.getByRole('dialog', { name: title })
  await expect(dialog.getByRole('button', { name: '돌아가기' })).toBeFocused() // 되돌릴 수 없는 확인은 Enter 한 번으로 실행되지 않는다
  await dialog.getByRole('button', { name: label }).click()
  await expect(dialog).toHaveCount(0)
}

test('운영자가 다른 학교 공구를 열어 내린다', async ({ page }) => {
  await login(page, 'operator@school.ac.kr')
  await expect(page).toHaveURL(/\/$/)
  await clientNavigate(page, '/groupbuys/48')
  const card = page.getByRole('region', { name: '운영자' })
  await card.getByRole('button', { name: '공구 내리기' }).click()
  await expect(page.getByRole('dialog', { name: '공구를 내릴까요?' })).toContainText('되돌릴 수 없어요.')
  await confirm(page, '공구를 내릴까요?', '공구 내리기')
  await expect(page.getByText('운영자만 보는 공구예요. 상태: 내림')).toBeVisible()
  await expect(card.getByRole('button', { name: '공구 내리기' })).toHaveCount(0)
  await noSideScroll(page)
})

test('상세에서 개설자를 막고 풀고, 이메일로도 푼다', async ({ page }) => {
  await login(page, 'operator@school.ac.kr')
  await expect(page).toHaveURL(/\/$/)
  await clientNavigate(page, '/groupbuys/49')
  const card = page.getByRole('region', { name: '운영자' })
  await card.getByRole('button', { name: '개설자 막기' }).click()
  await confirm(page, '개설자를 막을까요?', '개설자 막기')
  await expect(page.getByText('운영자만 보는 공구예요. 상태: 내림')).toBeVisible() // 막으면 모집 중 공구도 함께 내려진다
  await card.getByRole('button', { name: '개설자 풀기' }).click()
  await confirm(page, '개설자를 풀까요?', '개설자 풀기')
  await expect(card.getByRole('button', { name: '개설자 막기' })).toBeVisible()

  await clientNavigate(page, '/me')
  const unblock = page.getByRole('region', { name: '회원 풀기' })
  await unblock.getByLabel('이메일').fill('nobody@school.ac.kr')
  await unblock.getByRole('button', { name: '회원 풀기' }).click()
  await expect(unblock.getByText('이 이메일로 가입한 회원이 없어요.')).toBeVisible()
  await unblock.getByLabel('이메일').fill('blocked@school.ac.kr')
  await unblock.getByRole('button', { name: '회원 풀기' }).click()
  await expect(unblock.getByRole('status')).toHaveText('풀었어요.')
  await noSideScroll(page)

  // 푼 회원은 바로 로그인된다
  await page.getByRole('button', { name: '로그아웃' }).click()
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('이메일', { exact: true }).fill('blocked@school.ac.kr')
  await page.getByLabel('비밀번호').fill('password1234')
  await page.getByRole('button', { name: '로그인', exact: true }).click()
  await expect(page).toHaveURL(/\/$/)
})

test('막힌 회원은 로그인 화면에 막힘 안내와 문의 메일이 나온다', async ({ page }) => {
  await login(page, 'blocked@school.ac.kr')
  await expect(page.getByRole('alert')).toHaveText('이용이 제한된 계정이에요. 문의는 sundakgukbab1234@gmail.com로 보내 주세요.')
  await expect(page).toHaveURL(/\/login$/)
  await noSideScroll(page)
})

test('운영자가 아니면 운영자 카드와 회원 풀기가 없다', async ({ page }) => {
  await login(page, 'organizer@school.ac.kr')
  await expect(page).toHaveURL(/\/$/)
  await clientNavigate(page, '/groupbuys/1')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page.getByRole('region', { name: '운영자' })).toHaveCount(0)
  await clientNavigate(page, '/me')
  await expect(page.getByRole('region', { name: '탈퇴' })).toBeVisible()
  await expect(page.getByRole('region', { name: '회원 풀기' })).toHaveCount(0)
})

import { expect, test, type Browser, type BrowserContext, type Page, type TestInfo } from '@playwright/test'
import { readFileSync } from 'node:fs'
import { ORIGIN } from '../../playwright.real.config'

// 015 T023 후반: 실제 백엔드(OPERATOR_EMAIL=op-e2e@school.ac.kr)에서 운영자 기능.
const LOG = process.env.BACKEND_LOG!
const OP = process.env.OPERATOR_EMAIL ?? 'op-e2e@school.ac.kr'
const PW = 'password1234'
const tag = Date.now().toString().slice(-6)
const links = () => readFileSync(LOG, 'utf8').split('\n').filter((l) => l.includes('verification link='))
async function newToken(before: number): Promise<string> {
  for (let i = 0; i < 50; i++) {
    const all = links()
    if (all.length > before) return /token=([^\s&]+)/.exec(all[all.length - 1]!)![1]!
    await new Promise((r) => setTimeout(r, 200))
  }
  throw new Error('인증 링크가 로그에 나오지 않았다')
}
const newCtx = (browser: Browser, info: TestInfo) => browser.newContext({ viewport: info.project.use.viewport, extraHTTPHeaders: { Origin: ORIGIN } })

async function register(page: Page, email: string, name: string) {
  await page.goto('/signup')
  await page.getByLabel('이메일', { exact: true }).fill(email)
  const before = links().length
  await page.getByRole('button', { name: '가입하기' }).click()
  await expect(page.getByRole('heading', { name: '인증 메일을 보냈어요' })).toBeVisible()
  await page.goto(`/verify?token=${await newToken(before)}`)
  await page.getByLabel('표시 이름', { exact: true }).fill(name)
  await page.getByLabel('비밀번호').fill(PW)
  await page.getByRole('checkbox', { name: '개인정보 수집·이용에 동의해요.' }).check()
  await page.getByRole('checkbox', { name: '이용약관에 동의해요.(필수)' }).check() // 016
  await page.getByRole('button', { name: '인증 완료하기' }).click()
  await expect(page).toHaveURL(/\/$/)
}
async function member(browser: Browser, info: TestInfo, email: string, name: string) {
  const ctx = await newCtx(browser, info)
  const page = await ctx.newPage()
  await register(page, email, name)
  return { ctx, page }
}
async function uiLogin(page: Page, email: string) {
  await page.goto('/login')
  await page.getByLabel('이메일', { exact: true }).fill(email)
  await page.getByLabel('비밀번호').fill(PW)
  await page.getByRole('button', { name: '로그인', exact: true }).click()
}
/** 운영자 계정은 실행마다 하나라 처음 프로젝트에서만 가입하고 다음부터는 로그인한다 */
async function operator(browser: Browser, info: TestInfo) {
  const ctx = await newCtx(browser, info)
  const page = await ctx.newPage()
  const r = await ctx.request.post('/api/auth/login', { data: { email: OP, password: PW } })
  if (r.ok()) await page.goto('/')
  else await register(page, OP, `운영${tag}`)
  return { ctx, page }
}

const deadline = () => new Date(Date.now() + 3 * 86_400_000 + 9 * 3_600_000).toISOString().slice(0, 10) + 'T18:00:00+09:00'
async function open(ctx: BrowserContext, title: string) {
  const r = await ctx.request.post('/api/groupbuys', {
    data: { title, description: null, category: 'FOOD', itemName: '햇반', itemUrl: 'https://example.com/i', unitPrice: 1200, totalQuantity: 10, organizerQuantity: 3, deadline: deadline(), openChatUrl: 'https://open.kakao.com/o/x' },
  })
  expect(r.status()).toBe(201)
  return ((await r.json()) as { id: number }).id
}
async function confirm(page: Page, title: string, label: string) {
  const dialog = page.getByRole('dialog', { name: title })
  await dialog.getByRole('button', { name: label }).click()
  await expect(dialog).toHaveCount(0)
}
const noHScroll = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)

test('실서버 015: 내리기 → 404·알림, 막기 → 401·403 안내, 풀기(상세·이메일), 운영자 아님 403', async ({ browser }, info) => {
  const v = info.project.name.slice(-3)
  const school = `uo${tag}${v}.ac.kr` // 운영자(school.ac.kr)와 다른 학교
  const op = await operator(browser, info)
  const org = await member(browser, info, `o${tag}${v}@${school}`, `개설${tag}${v}`)
  const par = await member(browser, info, `p${tag}${v}@${school}`, `참여${tag}${v}`)
  const title1 = `내릴공구${tag}${v}`
  const id1 = await open(org.ctx, title1)
  expect((await par.ctx.request.post(`/api/groupbuys/${id1}/participations`, { data: { quantity: 1, expectedUnitPrice: 1200 } })).status()).toBe(201)

  // 운영자 아님: 카드가 없고 API는 403 OPERATOR_ONLY
  await par.page.goto(`/groupbuys/${id1}`)
  await expect(par.page.getByRole('heading', { name: title1 })).toBeVisible()
  await expect(par.page.getByRole('region', { name: '운영자' })).toHaveCount(0)
  const forbidden = await par.ctx.request.post(`/api/operator/groupbuys/${id1}/remove`)
  expect(forbidden.status()).toBe(403)
  expect(((await forbidden.json()) as { title: string }).title).toBe('OPERATOR_ONLY')

  // 운영자: 다른 학교 공구 상세가 보이고 참여는 없다(FR-003). 내리기
  await op.page.goto(`/groupbuys/${id1}`)
  await expect(op.page.getByRole('heading', { name: title1 })).toBeVisible()
  await expect(op.page.getByRole('button', { name: '참여하기' })).toHaveCount(0)
  const card = op.page.getByRole('region', { name: '운영자' })
  await card.getByRole('button', { name: '공구 내리기' }).click()
  await confirm(op.page, '공구를 내릴까요?', '공구 내리기')
  await expect(op.page.getByText('운영자만 보는 공구예요. 상태: 내림')).toBeVisible()
  await expect(card.getByRole('button', { name: '공구 내리기' })).toHaveCount(0)
  await noHScroll(op.page)

  // 다른 회원에게는 404, 참여자에게 링크 없는 알림
  expect((await par.ctx.request.get(`/api/groupbuys/${id1}`)).status()).toBe(404)
  await par.page.goto('/notifications')
  const msg = `운영자가 「${title1}」 공구를 내렸어요. 문의는 sundakgukbab1234@gmail.com로 보내 주세요.`
  await par.page.getByText(msg).click()
  await expect(par.page).toHaveURL(/\/notifications$/) // 링크 없음: 상세로 가지 않는다
  await noHScroll(par.page)

  // 막기: 개설자의 모집 중 공구도 함께 내려지고, 개설자 기기는 401, 로그인은 403 안내
  const title2 = `막힐공구${tag}${v}`
  const id2 = await open(org.ctx, title2)
  await op.page.goto(`/groupbuys/${id2}`)
  await card.getByRole('button', { name: '개설자 막기' }).click()
  await confirm(op.page, '개설자를 막을까요?', '개설자 막기')
  await expect(op.page.getByText('운영자만 보는 공구예요. 상태: 내림')).toBeVisible()
  await expect(card.getByRole('button', { name: '개설자 풀기' })).toBeVisible()
  const opDetail = (await (await op.ctx.request.get(`/api/groupbuys/${id2}`)).json()) as { organizerStatus: string }
  expect(opDetail.organizerStatus).toBe('BLOCKED')
  expect((await org.ctx.request.get('/api/auth/me')).status()).toBe(401)
  const loginPage = await (await newCtx(browser, info)).newPage()
  await uiLogin(loginPage, `o${tag}${v}@${school}`)
  await expect(loginPage.getByRole('alert')).toHaveText('이용이 제한된 계정이에요. 문의는 sundakgukbab1234@gmail.com로 보내 주세요.')
  await expect(loginPage).toHaveURL(/\/login$/)
  await noHScroll(loginPage)

  // 상세에서 풀기 → 다시 로그인된다
  await card.getByRole('button', { name: '개설자 풀기' }).click()
  await confirm(op.page, '개설자를 풀까요?', '개설자 풀기')
  await expect(card.getByRole('button', { name: '개설자 막기' })).toBeVisible()
  await uiLogin(loginPage, `o${tag}${v}@${school}`)
  await expect(loginPage).toHaveURL(/\/$/)
  await expect(op.page.getByText('운영자만 보는 공구예요. 상태: 내림')).toBeVisible() // 내려진 공구는 그대로

  // 다시 막고 이메일로 풀기. 없는 이메일은 404 안내
  await card.getByRole('button', { name: '개설자 막기' }).click()
  await confirm(op.page, '개설자를 막을까요?', '개설자 막기')
  await expect(card.getByRole('button', { name: '개설자 풀기' })).toBeVisible()
  await op.page.goto('/me')
  const unblock = op.page.getByRole('region', { name: '회원 풀기' })
  await unblock.getByLabel('이메일').fill(`nobody${tag}@${school}`)
  await unblock.getByRole('button', { name: '회원 풀기' }).click()
  await expect(unblock.getByText('이 이메일로 가입한 회원이 없어요.')).toBeVisible()
  await unblock.getByLabel('이메일').fill(` O${tag}${v}@${school.toUpperCase()} `) // 대소문자·공백 정규화
  await unblock.getByRole('button', { name: '회원 풀기' }).click()
  await expect(unblock.getByRole('status')).toHaveText('풀었어요.')
  await noHScroll(op.page)
  const again = await (await newCtx(browser, info)).newPage()
  await uiLogin(again, `o${tag}${v}@${school}`)
  await expect(again).toHaveURL(/\/$/)

  // 참여자 화면의 운영자 카드 없음은 위에서, 회원 풀기 카드 없음은 여기서
  await par.page.goto('/me')
  await expect(par.page.getByRole('region', { name: '탈퇴' })).toBeVisible()
  await expect(par.page.getByRole('region', { name: '회원 풀기' })).toHaveCount(0)
})

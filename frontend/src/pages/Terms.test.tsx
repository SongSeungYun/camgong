import { screen, within } from '@testing-library/react'
import { spawnSync } from 'node:child_process'
import { cpSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { expect, onTestFinished, test } from 'vitest'
import { docBody, plain } from '../test/docText'
import { renderApp } from '../test/utils'

// 016 T013: 이용약관(docs/terms-v1.md 두 구분선 사이)을 /terms에 그대로 보여준다
test('로그인 없이 /terms에서 문서 본문을 그대로 보여준다', async () => {
  renderApp('/terms')
  const h1 = await screen.findByRole('heading', { name: '캠공 이용약관', level: 1 })
  expect(h1.closest('article')!.textContent!.replace(/\s+/g, '')).toBe(plain(docBody('terms-v1.md')))
  screen.getByRole('heading', { name: '4. 운영자의 조치', level: 2 })
})

test('release-check: 지금 본문은 통과하고, 사본의 TermsText.tsx에 [시행일]이 남아 있으면 1로 끝난다', () => {
  const root = resolve(__dirname, '../..')
  const run = (dir: string) => spawnSync(process.execPath, [join(dir, 'scripts/release-check.ts')], { encoding: 'utf8' })
  expect(run(root).status).toBe(0)
  const tmp = mkdtempSync(join(tmpdir(), 'release-check-'))
  onTestFinished(() => rmSync(tmp, { recursive: true, force: true }))
  for (const d of ['scripts', 'src/features']) cpSync(join(root, d), join(tmp, d), { recursive: true })
  writeFileSync(join(tmp, 'src/features/terms/TermsText.tsx'), '<p>이 약관(v1)은 [시행일]부터 시행합니다.</p>')
  const r = run(tmp)
  expect(r.status).toBe(1)
  expect(r.stderr).toContain('src/features/terms/TermsText.tsx: [시행일]')
})

test('release-check --dist: 빌드 결과에 mockServiceWorker.js가 있으면 1, 없으면 0으로 끝난다', () => {
  const cwd = mkdtempSync(join(tmpdir(), 'dist-check-'))
  onTestFinished(() => rmSync(cwd, { recursive: true, force: true }))
  const run = () => spawnSync(process.execPath, [resolve(__dirname, '../../scripts/release-check.ts'), '--dist'], { cwd, encoding: 'utf8' })
  mkdirSync(join(cwd, 'dist'))
  expect(run().status).toBe(0)
  writeFileSync(join(cwd, 'dist/mockServiceWorker.js'), '')
  const r = run()
  expect(r.status).toBe(1)
  expect(r.stderr).toContain('dist/mockServiceWorker.js')
})

// T014: 모든 화면 아래 "이용약관"을 처리방침 앞에 보통 글씨로(plan 결정 5)
const footerLinks = () =>
  within(screen.getByRole('contentinfo')).getAllByRole('link').map((a) => [a.textContent, a.getAttribute('href'), a.className.includes('privacy')])
const BOTH = [['이용약관', '/terms', false], ['개인정보 처리방침', '/privacy', true]]

test.each(['/', '/login', '/signup', '/privacy', '/terms', '/없는-주소'])('모든 화면 아래(%s)에 이용약관·처리방침 링크가 차례로 있다', async (path) => {
  renderApp(path)
  await screen.findByRole('contentinfo')
  expect(footerLinks()).toEqual(BOTH)
})

test('오류 화면(최상위 오류 경계)에도 있다', async () => {
  const { routes } = await import('../app/router')
  routes[0]!.children!.push({ path: '/boom', loader: () => { throw new Error('boom') } })
  onTestFinished(() => void routes[0]!.children!.pop())
  renderApp('/boom')
  await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')
  expect(footerLinks()).toEqual(BOTH)
})

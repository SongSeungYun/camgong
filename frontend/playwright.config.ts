import { defineConfig } from '@playwright/test'

// 목 모드 e2e. 실행: [E2E_PORT=5183] npm run e2e
// 다른 앱이 그 포트를 쓰고 있으면 붙지 않고 실패하게 reuseExistingServer는 끈다(켜 두면 그 앱에 대고 돌아 전부 실패한다).
const ORIGIN = `http://localhost:${process.env.E2E_PORT ?? '5173'}`
const port = new URL(ORIGIN).port

export default defineConfig({
  testDir: 'tests/e2e',
  webServer: {
    command: `VITE_USE_MOCK=true npm run dev -- --port ${port} --strictPort`,
    url: ORIGIN,
    reuseExistingServer: false,
  },
  use: { baseURL: ORIGIN },
  projects: [
    { name: 'mobile-360', use: { viewport: { width: 360, height: 800 } } },
    { name: 'mobile-430', use: { viewport: { width: 430, height: 900 } } },
    { name: 'desktop-1280', use: { viewport: { width: 1280, height: 800 } } },
  ],
})

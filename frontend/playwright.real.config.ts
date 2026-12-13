import { defineConfig } from '@playwright/test'

// 실제 백엔드(local 프로필, :8080)에 붙여 도는 통합 확인. 목은 켜지 않는다.
// 실행: BACKEND_LOG=<백엔드 bootrun.log 경로> [E2E_PORT=5182] npx playwright test -c playwright.real.config.ts
// MySQL 컨테이너 이름이 다르면 E2E_MYSQL_CONTAINER로 준다(기본 camgong-mysql-local). 운영자 spec은 백엔드를 OPERATOR_EMAIL=op-e2e@school.ac.kr로 띄운다.
// 017: 한 번 돌 때 IP 하나(127.0.0.1)로 가입·재설정 메일을 60번 넘게 보낸다. 기본 IP 한도(1시간 20번)와 하루 상한에 막히지 않게 백엔드를 이렇게 띄운다.
//   CAMGONG_AUTH_IPHOURLYLIMIT=100000 CAMGONG_AUTH_MAIL_SIGNUPDAILYCAP=100000 CAMGONG_AUTH_MAIL_RESETDAILYCAP=100000 OPERATOR_EMAIL=op-e2e@school.ac.kr \
//     ./gradlew bootRun --args='--spring.profiles.active=local' > bootrun.log 2>&1
// 포트는 바꿔도 된다: Vite 프록시가 changeOrigin:false라 Host가 브라우저 주소와 같아 Origin 검사(같은 출처)를 통과한다.
// 다른 앱이 그 포트를 쓰고 있으면 붙지 않고 실패하게 reuseExistingServer는 끈다.
export const ORIGIN = `http://localhost:${process.env.E2E_PORT ?? '5173'}`
const port = new URL(ORIGIN).port
/** 마감 경과 등을 DB에서 직접 만드는 spec이 docker exec로 쓰는 컨테이너 */
export const MYSQL_CONTAINER = process.env.E2E_MYSQL_CONTAINER ?? 'camgong-mysql-local'

export default defineConfig({
  testDir: 'tests/real',
  workers: 1,
  timeout: 120_000,
  webServer: { command: `VITE_USE_MOCK=false npm run dev -- --port ${port} --strictPort`, url: ORIGIN, reuseExistingServer: false },
  use: { baseURL: ORIGIN, extraHTTPHeaders: { Origin: ORIGIN } },
  projects: [
    { name: 'mobile-360', use: { viewport: { width: 360, height: 800 } } },
    { name: 'mobile-430', use: { viewport: { width: 430, height: 900 } } },
    { name: 'desktop-1280', use: { viewport: { width: 1280, height: 800 } } },
  ],
})

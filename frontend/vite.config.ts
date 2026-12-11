import react from '@vitejs/plugin-react'
import { rmSync } from 'node:fs'
import { resolve } from 'node:path'
import { defineConfig, loadEnv } from 'vite'
import { VitePWA } from 'vite-plugin-pwa'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', 'VITE_')
  return {
    plugins: [
      react(),
      {
        // public/의 MSW 워커는 목 빌드에만 둔다. 목이 아니면 빌드 결과에서 지운다(release-check --dist가 확인)
        name: 'drop-msw-worker',
        apply: 'build',
        closeBundle() {
          if (env.VITE_USE_MOCK !== 'true') rmSync(resolve('dist/mockServiceWorker.js'), { force: true })
        },
      },
      VitePWA({
        registerType: 'autoUpdate',
        // 오프라인 캐시 없음(낡은 화면 방지): precache·runtime 캐시를 모두 끈다.
        workbox: { globPatterns: [], runtimeCaching: [], navigateFallback: null, manifestTransforms: [() => ({ manifest: [], warnings: [] })] },
        manifest: {
          name: '캠공',
          short_name: '캠공',
          lang: 'ko',
          display: 'standalone',
          start_url: '/',
          theme_color: '#2563eb',
          background_color: '#ffffff',
          icons: [
            { src: '/icon-192.png', sizes: '192x192', type: 'image/png' },
            { src: '/icon-512.png', sizes: '512x512', type: 'image/png' },
          ],
        },
      }),
    ],
    server: {
      // 같은 출처를 만들어 SameSite=Lax 세션 쿠키가 동작하게 한다(research 결정 10).
      // changeOrigin을 끈다: 브라우저의 Origin(localhost:5173)과 서버가 보는 Host가 같아야 백엔드 Origin 검사를 통과한다.
      // 켜면 Host가 백엔드 주소로 바뀌어 모든 쓰기 요청이 403 FORBIDDEN_ORIGIN이 된다. 다른 출처로 직접 호출하지도 않는다.
      proxy: { '/api': { target: env.VITE_API_TARGET || 'http://localhost:8080', changeOrigin: false } },
    },
  }
})

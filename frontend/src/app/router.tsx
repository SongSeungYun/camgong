import type { ComponentType } from 'react'
import { Link, Outlet, ScrollRestoration, useMatch, useRouteError, type RouteObject } from 'react-router'
import { Layout, StateView } from '../shared/ui'
import { BottomNav, Header } from './Header'
import { RequireAuth } from './RequireAuth'
import s from './Footer.module.css'

const page = (load: () => Promise<{ default: ComponentType }>): RouteObject['lazy'] => async () => ({ Component: (await load()).default })

function Root() {
  // 상세는 자기 하단 바(design-v2 3.3), 공구 열기·수정은 위 닫기 버튼을 써서 하단 탭을 숨긴다
  const detailOrNew = useMatch('/groupbuys/:id')
  const edit = useMatch('/groupbuys/:id/edit')
  const nav = !detailOrNew && !edit
  return (
    <>
      <Header />
      <Outlet />
      <Footer withNav={nav} />
      {nav && <BottomNav />}
      <ScrollRestoration />
    </>
  )
}

/** 모든 화면 아래. 이용약관은 보통 글씨로 앞에(016 결정 5), 처리방침 링크는 다른 고지와 구분되게 굵게 둔다(시행령 제31조 제2항, 작성지침) */
function Footer({ withNav }: { withNav?: boolean }) {
  return (
    <footer className={withNav ? `${s.footer} ${s.withNav}` : s.footer}>
      <Link to="/terms" className={s.terms}>이용약관</Link>
      <Link to="/privacy" className={s.privacy}>개인정보 처리방침</Link>
    </footer>
  )
}

/** 최상위 에러 경계: 화면이 멈추지 않고 일반 문구만 보인다(서버·스택 정보 비노출). */
function RootError() {
  console.error(useRouteError())
  return (
    <>
      <Layout>
        <StateView state="error" onRetry={() => location.reload()} />
      </Layout>
      <Footer />
    </>
  )
}

// 주소는 contracts/ui-api-map.md 1절. 
export const routes: RouteObject[] = [
  {
    element: <Root />,
    errorElement: <RootError />,
    children: [
      { path: '/', lazy: page(() => import('../pages/ListPage')) },
      { path: '/signup', lazy: page(() => import('../pages/SignupPage')) },
      { path: '/login', lazy: page(() => import('../pages/LoginPage')) },
      { path: '/verify', lazy: page(() => import('../pages/VerifyPage')) },
      { path: '/password-reset', lazy: page(() => import('../pages/PasswordResetPage')) },
      { path: '/password-reset/confirm', lazy: page(() => import('../pages/PasswordResetConfirmPage')) },
      { path: '/privacy', lazy: page(() => import('../pages/PrivacyPage')) },
      { path: '/terms', lazy: page(() => import('../pages/TermsPage')) },
      {
        element: <RequireAuth />,
        children: [
          { path: '/groupbuys/new', lazy: page(() => import('../pages/CreatePage')) },
          { path: '/groupbuys/:id', lazy: page(() => import('../pages/DetailPage')) },
          { path: '/groupbuys/:id/edit', lazy: page(() => import('../pages/EditPage')) },
          { path: '/groupbuys/:id/check', lazy: page(() => import('../pages/CheckPage')) },
          { path: '/me', lazy: page(() => import('../pages/MyPage')) },
          { path: '/notifications', lazy: page(() => import('../pages/NotificationsPage')) },
        ],
      },
      { path: '*', lazy: page(() => import('../pages/NotFoundPage')) },
    ],
  },
]

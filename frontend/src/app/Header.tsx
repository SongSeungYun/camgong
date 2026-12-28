import { Link, NavLink } from 'react-router'
import { useSession } from '../features/auth/session'
import { useUnreadCount } from '../features/notification/hooks'
import { Button } from '../shared/ui'
import s from './Shell.module.css'

const svg = { width: 20, height: 20, viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', strokeWidth: 1.9, strokeLinecap: 'round', strokeLinejoin: 'round', 'aria-hidden': true } as const

/** 로그인했을 때만 마운트돼 로그아웃·401 뒤에는 쿼리도 남지 않는다. 오류·로딩이면 0과 같이 배지를 숨긴다. */
function NotificationBell() {
  const unread = useUnreadCount().data?.unreadCount ?? 0
  return (
    <Link to="/notifications" className={s.bell}>
      <svg {...svg}><path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" /><path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" /></svg>
      <span className={s.sr}>알림</span>
      {unread > 0 && <span className={s.badge} aria-label={`읽지 않은 알림 ${unread}개`}>{unread}</span>}
    </Link>
  )
}

export function Header() {
  const { status, member, retry } = useSession()
  return (
    <header className={s.header}>
      <Link to="/" className={s.logo}>
        <span className={s.logoMark}>
          <svg {...svg} width={18} height={18} strokeWidth={2}><path d="M5 8h14l-1 12H6z" /><path d="M9 8V6a3 3 0 0 1 6 0v2" /></svg>
        </span>
        캠공
      </Link>
      {status === 'authenticated' ? (
        <>
          {member?.school && <span className={s.school}>{member.schoolName ?? member.school}</span>}
          <NotificationBell />
        </>
      ) : status === 'anonymous' ? (
        <Link to="/login" className={s.login}>로그인</Link>
      ) : status === 'error' ? (
        // 로그인 상태를 확인하지 못했다(5xx·네트워크). 새로고침 없이 다시 확인할 길을 준다
        <Button variant="secondary" className={s.end} onClick={retry}>로그인 다시 확인</Button>
      ) : null}
    </header>
  )
}

/** 하단 탭. 비로그인이 공구 열기·내 활동을 누르면 RequireAuth가 로그인으로 보낸다 */
export function BottomNav() {
  return (
    <nav aria-label="주 메뉴" className={s.nav}>
      <div className={s.navInner}>
        <NavLink to="/" end className={s.tab}>
          <svg {...svg} width={22} height={22}><path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z" /></svg>
          목록
        </NavLink>
        <NavLink to="/groupbuys/new" className={`${s.tab} ${s.create}`}>
          <span className={s.plus}>
            <svg {...svg} width={24} height={24} strokeWidth={2.2}><path d="M12 5v14" /><path d="M5 12h14" /></svg>
          </span>
          공구 열기
        </NavLink>
        <NavLink to="/me" className={s.tab}>
          <svg {...svg} width={22} height={22}><circle cx="12" cy="8" r="4" /><path d="M4 21a8 8 0 0 1 16 0" /></svg>
          내 활동
        </NavLink>
      </div>
    </nav>
  )
}

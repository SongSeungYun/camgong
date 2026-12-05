import { useLocation } from 'react-router'

/**
 * 이 화면 앞에 앱 안의 기록이 있는가(뒤로 가기 = navigate(-1)이 앱 안에 머무는가).
 * 첫 화면의 location.key는 'default'다. 다만 브라우저 기록은 replace하면 idx는 그대로 두고 key만 새로 만들어서,
 * 첫 기록(idx 0)을 replace한 화면도 걸러야 한다. 메모리 라우터(테스트)는 window.history.state가 없어 key로만 판단한다.
 */
export function useCameFromApp(): boolean {
  const { key } = useLocation()
  return key !== 'default' && (window.history.state as { idx?: number } | null)?.idx !== 0
}

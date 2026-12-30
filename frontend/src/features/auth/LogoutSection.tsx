import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Button } from '../../shared/ui'
import { useSession } from './session'

/** 내 활동 아래의 로그아웃(design-v2 3.1). 실패 안내는 화면을 옮기면(언마운트) 사라진다 */
export function LogoutSection() {
  const { logout } = useSession()
  const navigate = useNavigate()
  const [failed, setFailed] = useState(false)
  const [pending, setPending] = useState(false)
  const onLogout = async () => {
    setPending(true)
    setFailed(false)
    try {
      await logout()
      navigate('/login')
    } catch {
      setFailed(true) // 서버가 확인하지 못했으니 로그인 상태를 유지하고 다시 시도하게 한다
    } finally {
      setPending(false)
    }
  }
  return (
    <section style={{ margin: 'var(--space-6) 0 var(--space-4)' }}>
      <Button variant="soft" pending={pending} onClick={() => void onLogout()}>로그아웃</Button>
      {failed && <p role="alert">로그아웃을 서버에 알리지 못했어요. 다시 시도해 주세요.</p>}
    </section>
  )
}

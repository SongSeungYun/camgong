import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { ApiError } from '../../shared/api/client'
import type { GroupBuyDetail } from '../../shared/api/types'
import { errorMessage } from '../../shared/lib/errorMessage'
import { useFocusIfLost } from '../../shared/lib/useFocusIfLost'
import { Button, ConfirmDialog } from '../../shared/ui'
import { useSession } from '../auth/session'
import s from '../groupbuy/detail/GroupBuyDetail.module.css'
import { blockOrganizer, removeGroupBuy, unblockOrganizer } from './api'

type Action = 'remove' | 'block' | 'unblock'
const ACTIONS: Record<Action, { button: string; title: string; message: string; run: (id: number) => Promise<void>; lists: boolean }> = {
  remove: { button: '공구 내리기', title: '공구를 내릴까요?', message: '운영자 말고는 아무도 볼 수 없게 되고, 참여자에게 알림이 가요. 되돌릴 수 없어요.', run: removeGroupBuy, lists: true },
  block: { button: '개설자 막기', title: '개설자를 막을까요?', message: '바로 로그아웃되고 로그인할 수 없어요. 이 회원이 연 모집 중 공구도 함께 내려져요.', run: blockOrganizer, lists: true },
  unblock: { button: '개설자 풀기', title: '개설자를 풀까요?', message: '바로 다시 로그인할 수 있어요. 내려진 공구는 그대로예요.', run: unblockOrganizer, lists: false },
}

/**
 * 상세 맨 아래의 운영자 카드(015 plan 결정 8). 하단 바는 참여 흐름용이라 따로 둔다.
 * 안내는 onMessage로 부모에 올린다: 운영자가 아니게 되면(403) 이 카드가 사라져도 문구는 남아야 한다.
 */
export function OperatorCard({ d, onMessage }: { d: GroupBuyDetail; onMessage: (m: string | null) => void }) {
  const [asking, setAsking] = useState<Action | null>(null)
  const [acted, setActed] = useState(false)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const queryClient = useQueryClient()
  const { refresh } = useSession()
  const invalidate = (key: unknown[]) => void queryClient.invalidateQueries({ queryKey: key })
  // 다시 읽기는 기다리지 않는다(promise를 돌려주면 그동안 isPending이라 다음 대화상자가 닫히지 않는다)
  const m = useMutation({
    mutationFn: (a: Action) => ACTIONS[a].run(d.id),
    networkMode: 'always', // 오프라인이어도 멈춰 있지 않고 바로 실패로 안내한다(다시 연결될 때 확인 없이 실행되지 않게)
    onSuccess: (_, a) => {
      invalidate(['groupbuy', d.id])
      if (ACTIONS[a].lists) {
        invalidate(['groupbuys']) // 내린 공구가 목록·내 활동에서 빠진다(ui-api-map 5절)
        invalidate(['myGroupbuys'])
      }
    },
    onError: (e) => {
      const err = e instanceof ApiError ? e : new ApiError(0)
      onMessage(errorMessage(err))
      // 운영자 설정이 바뀌었다: me를 다시 읽어 운영자 화면을 숨긴다. 상세는 다시 읽지 않는다(다른 학교·숨긴 공구는 404라 안내가 사라진다)
      if (err.code === 'OPERATOR_ONLY') refresh()
      else invalidate(['groupbuy', d.id]) // 탈퇴한 개설자 등 최신 상세로
    },
  })
  const shown: Action[] = [
    ...(d.status !== 'REMOVED' ? (['remove'] as const) : []),
    ...(d.isOrganizer ? [] : d.organizerStatus === 'ACTIVE' ? (['block'] as const) : d.organizerStatus === 'BLOCKED' ? (['unblock'] as const) : []),
  ]
  // 다시 읽어 누른 버튼이 사라지거나 바뀌면 카드 제목으로
  useFocusIfLost(headingRef, acted, [shown.join()])
  const a = asking && ACTIONS[asking]

  return (
    <section aria-label="운영자" className={s.card}>
      <h2 ref={headingRef} tabIndex={-1}>운영자</h2>
      {shown.length > 0 && (
        <div className={s.opActions}>
          {shown.map((k) => (
            <Button key={k} variant="secondary" onClick={() => { onMessage(null); setAsking(k) }}>{ACTIONS[k].button}</Button>
          ))}
        </div>
      )}
      <ConfirmDialog
        open={!!a}
        title={a ? a.title : ''}
        message={a?.message}
        confirmLabel={a ? a.button : ''}
        cancelLabel="돌아가기"
        pending={m.isPending}
        onCancel={() => setAsking(null)}
        onConfirm={() => asking && m.mutate(asking, { onSettled: () => { setActed(true); setAsking(null) } })}
      />
    </section>
  )
}

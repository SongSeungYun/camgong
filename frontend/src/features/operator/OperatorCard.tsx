import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { ApiError } from '../../shared/api/client'
import type { GroupBuyDetail } from '../../shared/api/types'
import { errorMessage } from '../../shared/lib/errorMessage'
import { Button, ConfirmDialog } from '../../shared/ui'
import { useSession } from '../auth/session'
import s from '../groupbuy/detail/GroupBuyDetail.module.css'
import { blockOrganizer, removeGroupBuy, unblockOrganizer } from './api'

type Action = 'remove' | 'block' | 'unblock'
const ACTIONS: Record<Action, { button: string; title: string; message?: string; run: (id: number) => Promise<void> }> = {
  remove: { button: '공구 내리기', title: '공구를 내릴까요?', message: '운영자 말고는 아무도 볼 수 없게 되고, 참여자에게 알림이 가요. 되돌릴 수 없어요.', run: removeGroupBuy },
  block: { button: '개설자 막기', title: '개설자를 막을까요?', message: '바로 로그아웃되고 로그인할 수 없어요. 이 회원이 연 모집 중 공구도 함께 내려져요.', run: blockOrganizer },
  unblock: { button: '개설자 풀기', title: '개설자를 풀까요?', run: unblockOrganizer },
}

/**
 * 상세 맨 아래의 운영자 카드(015 plan 결정 8). 하단 바는 참여 흐름용이라 따로 둔다.
 * 안내는 onMessage로 부모에 올린다: 운영자가 아니게 되면(403) 이 카드가 사라져도 문구는 남아야 한다.
 */
export function OperatorCard({ d, onMessage }: { d: GroupBuyDetail; onMessage: (m: string | null) => void }) {
  const [asking, setAsking] = useState<Action | null>(null)
  const queryClient = useQueryClient()
  const { refresh } = useSession()
  const m = useMutation({
    mutationFn: (a: Action) => ACTIONS[a].run(d.id),
    onError: (e) => {
      const err = e instanceof ApiError ? e : new ApiError(0)
      onMessage(errorMessage(err))
      if (err.code === 'OPERATOR_ONLY') refresh() // 운영자 설정이 바뀌었다: me를 다시 읽어 운영자 화면을 숨긴다
    },
    // 성공해도 실패해도 최신 상세로(내림 표시, 막기·풀기 버튼, 탈퇴한 개설자)
    onSettled: () => {
      setAsking(null)
      return queryClient.invalidateQueries({ queryKey: ['groupbuy', d.id] })
    },
  })
  const shown: Action[] = [
    ...(d.status !== 'REMOVED' ? (['remove'] as const) : []),
    ...(d.isOrganizer ? [] : d.organizerStatus === 'ACTIVE' ? (['block'] as const) : d.organizerStatus === 'BLOCKED' ? (['unblock'] as const) : []),
  ]
  const a = asking && ACTIONS[asking]

  return (
    <section aria-label="운영자" className={s.card}>
      <h2>운영자</h2>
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
        onConfirm={() => asking && m.mutate(asking)}
      />
    </section>
  )
}

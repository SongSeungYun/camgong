import { useEffect, useRef, useState } from 'react'
import { ApiError } from '../../shared/api/client'
import type { GroupBuyDetail } from '../../shared/api/types'
import { errorMessage } from '../../shared/lib/errorMessage'
import { amount, formatWon } from '../../shared/lib/money'
import { Button, ConfirmDialog, TextField } from '../../shared/ui'
import { visibleActions } from '../groupbuy/detail/visibleActions'
import s from './Participation.module.css'
import { useChangeQuantity, useJoin, useLeave } from './useParticipation'

type Mode = 'join' | 'change'

/** 참여하기 / 수량 변경 / 참여 취소. 노출은 visibleActions(편의), 최종 허용은 서버 응답. */
export function ParticipationPanel({ d }: { d: GroupBuyDetail }) {
  const v = visibleActions(d)
  const [mode, setMode] = useState<Mode | null>(null)
  const [leaving, setLeaving] = useState(false)
  // 안내는 여기에 둔다: 거부로 상세가 바뀌어 폼이 사라져도 문구는 남아야 한다
  const [message, setMessage] = useState<string | null>(null)
  const leave = useLeave(d.id)
  // 폼은 그 모드가 지금 허용될 때만 둔다(참여 취소 뒤 변경 폼, ALREADY_JOINED 뒤 참여 폼이 남지 않게, data-model 3)
  const allowed = mode === 'join' ? v.join : mode === 'change' ? v.changeParticipation : false
  useEffect(() => {
    if (mode && !allowed) setMode(null)
  }, [mode, allowed])

  const open = (m: Mode) => {
    setMessage(null)
    setMode(m)
  }
  return (
    <>
      {/* "남은"이 아니라 "남음": 상세 현황의 "남은 N개"와 글자가 겹치지 않게 */}
      {v.join && mode !== 'join' && <p className={s.summary}>{`개당 ${formatWon(d.unitPrice)} · ${d.remainingQuantity}개 남음`}</p>}
      {v.join && mode !== 'join' && <Button onClick={() => open('join')}>참여하기</Button>}
      {v.changeParticipation && mode !== 'change' && <Button variant="secondary" onClick={() => open('change')}>수량 변경</Button>}
      {v.changeParticipation && <Button variant="secondary" onClick={() => { setMessage(null); setLeaving(true) }}>참여 취소</Button>}
      {mode && allowed && <QuantityForm key={mode} mode={mode} d={d} onDone={() => setMode(null)} onMessage={setMessage} />}
      {message && <p role="alert" style={{ flexBasis: '100%' }}>{message}</p>}
      <ConfirmDialog
        open={leaving}
        title="참여를 취소할까요?"
        message="취소하면 되돌릴 수 없어요."
        confirmLabel="참여 취소하기"
        cancelLabel="돌아가기"
        pending={leave.isPending}
        onCancel={() => setLeaving(false)}
        onConfirm={() =>
          leave.mutate(undefined, {
            onError: (e) => setMessage(errorMessage(e instanceof ApiError ? e : new ApiError(0))),
            onSettled: () => setLeaving(false),
          })
        }
      />
    </>
  )
}

function QuantityForm({ mode, d, onDone, onMessage }: { mode: Mode; d: GroupBuyDetail; onDone: () => void; onMessage: (m: string | null) => void }) {
  const mine = d.myParticipation?.quantity ?? 0
  const [text, setText] = useState(mode === 'change' ? String(mine) : '')
  // 사용자가 화면에서 확인한 개당 가격. PRICE_CHANGED면 새 가격으로 바꾸고 다시 확인받는다.
  const [price, setPrice] = useState(d.unitPrice)
  const [needsReconfirm, setNeedsReconfirm] = useState(false)
  const submitRef = useRef<HTMLButtonElement>(null)
  const join = useJoin(d.id)
  const change = useChangeQuantity(d.id)
  const m = mode === 'join' ? join : change

  const max = mode === 'join' ? d.remainingQuantity : d.remainingQuantity + mine
  const q = Number(text)
  const valid = text.trim() !== '' && Number.isInteger(q) && q >= 1 && q <= max
  // −/+: 수량 칸 검사와 같은 범위(1~max)를 넘지 않는다. 비었거나 정수가 아니면 0에서 시작
  const base = text.trim() !== '' && Number.isInteger(q) ? q : 0
  const step = (delta: number) => setText(String(Math.min(max, Math.max(1, base + delta))))
  const submitLabel = mode === 'join' ? '참여 신청' : '수량 변경 저장'

  const submit = () => {
    onMessage(null)
    m.mutate(
      { quantity: q, expectedUnitPrice: price },
      {
        onSuccess: onDone,
        onError: (e) => {
          const err = e instanceof ApiError ? e : new ApiError(0)
          if (err.code === 'PRICE_CHANGED' && typeof err.extra.currentUnitPrice === 'number') {
            setPrice(err.extra.currentUnitPrice)
            setNeedsReconfirm(true)
          }
          onMessage(errorMessage(err))
        },
      },
    )
  }

  return (
    <form noValidate className={s.form} onSubmit={(e) => { e.preventDefault(); if (valid && !needsReconfirm && !m.isPending) submit() }}>
      <div className={s.stepper}>
        <Button variant="secondary" aria-label="1개 줄이기" disabled={base <= 1} onClick={() => step(-1)}>−</Button>
        <TextField label="수량" autoFocus type="number" inputMode="numeric" min={1} max={max} value={text} onChange={(e) => setText(e.target.value)} />
        <Button variant="secondary" aria-label="1개 늘리기" disabled={base >= max} onClick={() => step(1)}>+</Button>
      </div>
      {text.trim() !== '' && !valid && <p>{mode === 'join' ? `남은 수량(${max}개) 이하로 입력해 주세요.` : `최대 ${max}개까지 입력할 수 있어요.`}</p>}
      <p>개당 {formatWon(price)}</p>
      <p>{`내 부담 금액 ${valid ? formatWon(amount(price, q)) : '-'}`}</p>
      {/* 재확인 버튼은 누르면 사라지므로 포커스를 제출 버튼으로 옮긴다 */}
      {needsReconfirm && <Button variant="secondary" onClick={() => { setNeedsReconfirm(false); submitRef.current?.focus() }}>바뀐 가격 확인했어요</Button>}
      <Button ref={submitRef} type="submit" pending={m.isPending} disabled={!valid || needsReconfirm}>{submitLabel}</Button>
      <Button variant="secondary" disabled={m.isPending} onClick={onDone}>닫기</Button>
    </form>
  )
}

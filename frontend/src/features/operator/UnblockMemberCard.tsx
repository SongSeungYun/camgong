import { useMutation } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { ApiError } from '../../shared/api/client'
import { applyServerErrors } from '../../shared/lib/formErrors'
import { errorMessage } from '../../shared/lib/errorMessage'
import { useFocusIfLost } from '../../shared/lib/useFocusIfLost'
import { Button, Card, TextField } from '../../shared/ui'
import { useSession } from '../auth/session'
import { unblockMember } from './api'

/**
 * 015 내 활동의 "회원 풀기"(운영자만). 막힌 회원의 탈퇴 요청은 가입한 주소로 메일이 오므로 이메일로 푼다(plan 결정 6).
 * 운영자가 아니게 되면(403) 카드는 숨기고 안내만 남긴다.
 */
export function UnblockMemberCard() {
  const { member, refresh } = useSession()
  const { register, handleSubmit, setError, formState } = useForm<{ email: string }>()
  const [done, setDone] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const lostRef = useRef<HTMLParagraphElement>(null)
  const operator = member?.operator === true
  useFocusIfLost(lostRef, formError !== null, [operator]) // 403으로 카드가 사라지면 포커스를 안내로
  const m = useMutation({
    mutationFn: (email: string) => unblockMember(email),
    onSuccess: () => setDone(true),
    onError: (e) => {
      const err = e instanceof ApiError ? e : new ApiError(0)
      if (err.code === 'MEMBER_NOT_FOUND') return setError('email', { type: 'server', message: errorMessage(err) }, { shouldFocus: true })
      setFormError(applyServerErrors(err, setError, ['email']).join(' ') || null)
      if (err.code === 'OPERATOR_ONLY') refresh()
    },
  })

  if (!operator) return formError ? <p role="alert" tabIndex={-1} ref={lostRef}>{formError}</p> : null
  return (
    <Card aria-label="회원 풀기">
      <h2>회원 풀기</h2>
      <form
        noValidate
        onSubmit={handleSubmit((f) => {
          setDone(false)
          setFormError(null)
          m.mutate(f.email)
        })}
      >
        <TextField label="이메일" type="email" autoComplete="off" error={formState.errors.email?.message} {...register('email')} />
        {formError && <p role="alert">{formError}</p>}
        {done && <p role="status">풀었어요.</p>}
        <Button type="submit" variant="secondary" pending={m.isPending}>회원 풀기</Button>
      </form>
    </Card>
  )
}

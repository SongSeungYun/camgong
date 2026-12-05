import { useMutation } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, Navigate } from 'react-router'
import { login } from '../features/auth/api'
import { ResendBox } from '../features/auth/ResendBox'
import { useSession } from '../features/auth/session'
import { ApiError } from '../shared/api/client'
import { errorMessage } from '../shared/lib/errorMessage'
import { useArrivalNotice } from '../shared/lib/useArrivalNotice'
import { Button, Card, Layout, TextField } from '../shared/ui'

interface Form {
  email: string
  password: string
}

export default function LoginPage() {
  const { status, expired: expiredNow, ackExpired, setMember } = useSession()
  const [expired] = useState(expiredNow) // 이 방문에서만 보여주고 바로 해제한다
  useEffect(() => { if (expiredNow) ackExpired() }, [expiredNow, ackExpired])
  const { notice, ref: noticeRef } = useArrivalNotice() // 011 재설정 뒤 안내
  const { register, handleSubmit, watch } = useForm<Form>()
  const m = useMutation({ mutationFn: (f: Form) => login(f.email.trim(), f.password), onSuccess: (r) => setMember(r.member), gcTime: 0 }) // 비밀번호(variables)가 캐시에 남지 않게

  if (status === 'authenticated') return <Navigate to="/" replace />
  const failText = m.error instanceof ApiError ? errorMessage(m.error) : m.error ? errorMessage(new ApiError(0)) : null

  return (
    <Layout>
      <h1>로그인</h1>
      {notice && <p role="status" tabIndex={-1} ref={noticeRef}>{notice}</p>}
      {expired && <p role="status">로그인이 필요해요. 입력하던 내용은 저장되지 않아요.</p>}
      <Card>
        <form noValidate onSubmit={handleSubmit((f) => m.mutate(f))}>
          <TextField label="이메일" type="email" autoComplete="email" {...register('email')} />
          <TextField label="비밀번호" type="password" autoComplete="current-password" {...register('password')} />
          {failText && <p role="alert">{failText}</p>}
          <Button type="submit" pending={m.isPending}>로그인</Button>
        </form>
      </Card>
      <p>
        <Link to="/password-reset">비밀번호를 잊었어요</Link>
      </p>
      <p>
        <Link to="/signup">가입하기</Link>
      </p>
      {/* 자주 쓰지 않아 접어 둔다(design-v2 3.5) */}
      <Card aria-label="인증 메일">
        <details>
          <summary>가입했는데 아직 인증 전이라면 인증 메일 다시 받기</summary>
          <ResendBox initialEmail={watch('email')} />
        </details>
      </Card>
    </Layout>
  )
}

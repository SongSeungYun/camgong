import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, Navigate, useSearchParams } from 'react-router'
import { verify } from '../features/auth/api'
import { ConsentText } from '../features/auth/ConsentText'
import { ResendBox } from '../features/auth/ResendBox'
import { useSession } from '../features/auth/session'
import { useId, useRef, useState } from 'react'
import { ApiError } from '../shared/api/client'
import { errorMessage } from '../shared/lib/errorMessage'
import { applyServerErrors } from '../shared/lib/formErrors'
import { useFocusIfLost } from '../shared/lib/useFocusIfLost'
import { Button, Card, Layout, TextField } from '../shared/ui'

// 개인정보 수집·이용 안내문 버전. 안내문이 바뀌면 같이 올린다. (안내문 문구와 버전은 초안: 사용자가 확정한다)
const CONSENT_VERSION = 'v1'
// 016 이용약관 버전(docs/terms-v1.md). 약관 문구를 바꾸면 같이 올린다
const TERMS_VERSION = 'v1'
const TOKEN_CODES = ['TOKEN_USED', 'TOKEN_EXPIRED', 'INVALID_TOKEN']
const FIELDS = ['displayName', 'password', 'consent', 'termsConsent']

interface Form {
  displayName: string
  password: string
  consent: boolean
  termsConsent: boolean
}

/**
 * 링크를 여는 것만으로는 토큰이 소진되지 않는다(메일 스캐너 대비). 이름·비밀번호·동의를 받고 제출 버튼으로만 POST한다(변경 B2).
 * 비밀번호는 폼 상태에만 있고 주소·저장소·로그에 남기지 않는다.
 */
export default function VerifyPage() {
  const token = useSearchParams()[0].get('token') ?? ''
  const { status, setMember, logout } = useSession()
  const [logoutFailed, setLogoutFailed] = useState(false)
  const { register, handleSubmit, setError, formState: { errors } } = useForm<Form>({ defaultValues: { consent: false, termsConsent: false } })
  const consentErrorId = useId()
  const termsErrorId = useId()
  const [topErrors, setTopErrors] = useState<string[]>([])
  const [already, setAlready] = useState(false)
  const [tokenError, setTokenError] = useState<ApiError | null>(token ? null : new ApiError(400, 'INVALID_TOKEN'))
  const tokenErrorRef = useRef<HTMLParagraphElement>(null)
  // 제출 뒤 토큰 오류로 폼이 사라지면 포커스를 이유 문구로(token이 없어 처음부터 보이는 경우는 뺏지 않는다)
  useFocusIfLost(tokenErrorRef, !!token && !!tokenError, [tokenError])

  const m = useMutation({
    mutationFn: (f: Form) => verify({ token, displayName: f.displayName.trim(), password: f.password, consent: f.consent, consentVersion: CONSENT_VERSION, termsConsent: f.termsConsent, termsVersion: TERMS_VERSION }),
    gcTime: 0, // 비밀번호(variables)가 캐시에 남지 않게
    onSuccess: (r) => setMember(r.member),
    onError: (e) => {
      if (!(e instanceof ApiError)) return setTopErrors([errorMessage(new ApiError(0))])
      // 토큰 코드, 또는 인증 때 학교 판정 실패(400 errors[token], 009): 다시 눌러도 같은 결과라 폼을 닫는다
      if ((e.code && TOKEN_CODES.includes(e.code)) || e.fieldErrors.some((f) => f.field === 'token')) return setTokenError(e)
      setAlready(e.code === 'ALREADY_REGISTERED')
      if (e.code === 'DISPLAY_NAME_TAKEN') return setError('displayName', { type: 'server', message: errorMessage(e) })
      setTopErrors(applyServerErrors(e, setError, FIELDS))
    },
  })

  // 로그인한 채 링크를 열면 말없이 옮기지 않고 안내한다. 로그아웃하면 이 화면에서 바로 인증을 이어 간다
  if (status === 'authenticated' && !m.isSuccess) {
    return (
      <Layout>
        <h1>이메일 인증</h1>
        <p>이미 로그인돼 있어요. 다른 계정으로 가입을 마치려면 로그아웃해 주세요.</p>
        <Button variant="secondary" onClick={() => logout().then(() => setLogoutFailed(false), () => setLogoutFailed(true))}>로그아웃</Button>
        {logoutFailed && <p role="alert">로그아웃을 서버에 알리지 못했어요. 다시 시도해 주세요.</p>}
        <p><Link to="/">목록으로</Link></p>
      </Layout>
    )
  }
  if (status === 'authenticated') return <Navigate to="/" replace />

  if (tokenError) {
    return (
      <Layout>
        <h1>이메일 인증</h1>
        <p ref={tokenErrorRef} tabIndex={-1} role="alert">{tokenError.fieldErrors.find((f) => f.field === 'token')?.message ?? errorMessage(tokenError)}</p>
        <p><Link to="/signup">가입 화면으로</Link></p>
        {tokenError.code === 'TOKEN_EXPIRED' && <ResendBox />}
      </Layout>
    )
  }

  return (
    <Layout>
      <h1>이메일 인증</h1>
      <p>사용할 이름과 비밀번호를 정해 가입을 마쳐요.</p>
      <Card>
        <form noValidate onSubmit={handleSubmit((f) => { setTopErrors([]); setAlready(false); m.mutate(f) })}>
          <TextField label="표시 이름" autoComplete="nickname" hint="2~20자. 다른 사람에게 보이는 이름이에요." error={errors.displayName?.message} {...register('displayName')} />
          <TextField label="비밀번호" type="password" autoComplete="new-password" hint="8자 이상(72바이트 이하)." error={errors.password?.message} {...register('password')} />
          <details>
            <summary>자세히 보기</summary>
            <ConsentText />
          </details>
          {/* 두 동의 모두 체크 없이는 요청을 보내지 않는다(016 T015). 서버 errors[consent]·[termsConsent]도 같은 자리에 */}
          <label>
            <input
              type="checkbox"
              aria-invalid={errors.consent ? true : undefined}
              aria-describedby={errors.consent ? consentErrorId : undefined}
              {...register('consent', { validate: (v) => v || '개인정보 수집·이용에 동의해 주세요.' })}
            /> 개인정보 수집·이용에 동의해요.
          </label>
          {errors.consent?.message && <p id={consentErrorId} role="alert">{errors.consent.message}</p>}
          {/* 016 plan 결정 4: 약관은 개인정보 동의와 따로. 약관은 새 창(입력한 이름·비밀번호를 지키려고) */}
          <label>
            <input
              type="checkbox"
              aria-invalid={errors.termsConsent ? true : undefined}
              aria-describedby={errors.termsConsent ? termsErrorId : undefined}
              {...register('termsConsent', { validate: (v) => v || '이용약관에 동의해 주세요.' })}
            /> 이용약관에 동의해요.(필수)
          </label>{' '}
          <Link to="/terms" target="_blank" rel="noopener" aria-label="이용약관 보기 (새 창)">이용약관 보기</Link>
          {errors.termsConsent?.message && <p id={termsErrorId} role="alert">{errors.termsConsent.message}</p>}
          {topErrors.map((t) => <p key={t} role="alert">{t}</p>)}
          {already && <p><Link to="/login">로그인하러 가기</Link></p>}
          <Button type="submit" pending={m.isPending}>인증 완료하기</Button>
        </form>
      </Card>
    </Layout>
  )
}

import { useEffect, useId, useRef, type ComponentProps, type ReactNode, type RefObject } from 'react'
import { Link, useNavigate } from 'react-router'
import { useCameFromApp } from '../lib/useCameFromApp'
import { isKnownCategory, isKnownStatus, type KnownCategory, type KnownStatus } from '../api/types'
import s from './ui.module.css'

export function Layout({ children }: { children: ReactNode }) {
  return <main className={s.page} tabIndex={-1}>{children}</main> // tabIndex: 대화상자가 닫힌 뒤 포커스를 받을 수 있게
}

type ButtonProps = ComponentProps<'button'> & { variant?: 'primary' | 'secondary' | 'soft' | 'danger'; pending?: boolean }

/**
 * pending·disabled 동안 클릭(제출 포함)을 무시해 중복 제출을 막는다(FR-007).
 * 네이티브 disabled는 포커스를 잃게 해(키보드 사용자가 body로 튕김) aria-disabled로 표시한다.
 */
export function Button({ variant = 'primary', pending = false, disabled, className, onClick, ...rest }: ButtonProps) {
  const cls = [s.button, variant === 'primary' && s.primary, variant === 'soft' && s.soft, variant === 'danger' && s.danger, className].filter(Boolean).join(' ')
  const off = disabled || pending
  return (
    <button
      type="button"
      {...rest}
      className={cls}
      aria-disabled={off || undefined}
      aria-busy={pending || undefined}
      onClick={(e) => {
        if (off) return e.preventDefault() // type=submit의 제출(Enter 암묵 제출 포함)도 막힌다
        onClick?.(e)
      }}
    />
  )
}

interface FieldProps {
  label: string
  /** 필드 옆에 보이는 오류(서버 errors[].message 포함) */
  error?: string
}

function Field({ label, error, hint, children, id }: FieldProps & { hint?: string; children: (a: { id: string; 'aria-invalid': boolean; 'aria-describedby'?: string }) => ReactNode; id: string }) {
  const errId = `${id}-err`
  const hintId = `${id}-hint`
  const describedBy = [error && errId, hint && hintId].filter(Boolean).join(' ') || undefined
  return (
    <div className={s.field}>
      <label htmlFor={id}>{label}</label>
      {children({ id, 'aria-invalid': !!error, 'aria-describedby': describedBy })}
      {hint && <p id={hintId}>{hint}</p>}
      {error && (
        <p id={errId} className={s.error} role="alert">
          {error}
        </p>
      )}
    </div>
  )
}

/** hint: 필드 아래 늘 보이는 안내. aria-describedby로 연결된다 */
export function TextField({ label, error, hint, ...rest }: FieldProps & { hint?: string } & ComponentProps<'input'>) {
  const id = useId()
  return <Field id={id} label={label} error={error} hint={hint}>{(a) => <input {...rest} {...a} />}</Field>
}

export function SelectField({ label, error, children, ...rest }: FieldProps & ComponentProps<'select'>) {
  const id = useId()
  return <Field id={id} label={label} error={error}>{(a) => <select {...rest} {...a}>{children}</select>}</Field>
}

/** hint: 필드 아래 늘 보이는 안내. aria-describedby로 연결된다 */
export function TextAreaField({ label, error, hint, ...rest }: FieldProps & { hint?: string } & ComponentProps<'textarea'>) {
  const id = useId()
  return <Field id={id} label={label} error={error} hint={hint}>{(a) => <textarea {...rest} {...a} />}</Field>
}

const STATUS_LABELS: Record<KnownStatus, string> = {
  OPEN: '모집 중',
  PENDING_CLOSE: '마감됨(확정 대기)',
  COMPLETED: '모집 완료',
  FAILED: '모집 실패',
}

/** 작은 둥근 표시. warm: 마감까지 여유, soon: 곧 마감(24시간 안), green: 모집 중·내 수량 */
export function Pill({ tone = 'neutral', children }: { tone?: 'neutral' | 'warm' | 'soon' | 'green'; children: ReactNode }) {
  return <span className={[s.pill, tone !== 'neutral' && s[tone]].filter(Boolean).join(' ')}>{children}</span>
}

/** 015: 운영자 상세에만 오는 상태. 목록 필터 옵션(STATUSES)에는 넣지 않는다 */
const HIDDEN_LABELS: Record<string, string> = { CANCELLED: '취소됨', REMOVED: '내림' }

/** 서버 status를 그대로 뱃지로. 알 수 없는 값은 일반 표시(FR-008). */
export function Badge({ status }: { status: string }) {
  return <Pill tone={status === 'OPEN' ? 'green' : 'neutral'}>{isKnownStatus(status) ? STATUS_LABELS[status] : (HIDDEN_LABELS[status] ?? '알 수 없음')}</Pill>
}

// 시안 B의 선 아이콘. 알 수 없는 카테고리는 기타 모양
const CATEGORY_ICONS: Record<KnownCategory | 'ALL', ReactNode> = {
  ALL: <g strokeLinejoin="round"><rect x="4" y="4" width="7" height="7" rx="2" /><rect x="13" y="4" width="7" height="7" rx="2" /><rect x="4" y="13" width="7" height="7" rx="2" /><rect x="13" y="13" width="7" height="7" rx="2" /></g>,
  FOOD: <g strokeLinecap="round" strokeLinejoin="round"><path d="M3 11h18a9 9 0 0 1-18 0z" /><path d="M9 7c0-1.5 1-2 1-3.5" /><path d="M14 7c0-1.5 1-2 1-3.5" /></g>,
  DAILY: <g strokeLinejoin="round"><rect x="5" y="4" width="14" height="16" rx="4" /><circle cx="12" cy="12" r="3" /></g>,
  KITCHEN: <g strokeLinecap="round" strokeLinejoin="round"><path d="M7 3v7a2 2 0 0 0 4 0V3" /><path d="M9 12v9" /><path d="M17 3c-2 0-3 3-3 6s1 4 3 4v8" /></g>,
  HEALTH_BEAUTY: <path strokeLinejoin="round" d="M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z" />,
  STATIONERY: <g strokeLinecap="round" strokeLinejoin="round"><path d="M4 20l4-1 11-11-3-3L5 16z" /><path d="m14 6 3 3" /></g>,
  ETC: <g fill="currentColor" stroke="none"><circle cx="6" cy="12" r="1.6" /><circle cx="12" cy="12" r="1.6" /><circle cx="18" cy="12" r="1.6" /></g>,
}

/** 카테고리 아이콘 타일(장식). 이름은 옆 글자가 맡는다. category='ALL'은 목록 필터의 "전체" */
export function CategoryIcon({ category, selected, size = 48 }: { category: string; selected?: boolean; size?: number }) {
  const key = category === 'ALL' || isKnownCategory(category) ? category : 'ETC'
  return (
    <span className={[s.cat, s[key], selected && s.selected].filter(Boolean).join(' ')} style={{ width: size, height: size }} aria-hidden="true">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">{CATEGORY_ICONS[key]}</svg>
    </span>
  )
}

export function ProgressBar({ value, max }: { value: number; max: number }) {
  const pct = max > 0 ? Math.min(100, Math.round((value / max) * 100)) : 0
  return (
    <div className={s.progress} role="progressbar" aria-label={`확보 ${value}개 / 총 ${max}개`} aria-valuenow={value} aria-valuemin={0} aria-valuemax={max}>
      <div style={{ width: `${pct}%` }} />
    </div>
  )
}

interface StateViewProps {
  state: 'loading' | 'empty' | 'error' | 'ready'
  children?: ReactNode
  emptyText?: string
  errorText?: string
  onRetry?: () => void
}

/** 로딩·빈 상태·오류(다시 시도)·정상을 구분해 보여준다(FR-007). */
export function StateView({ state, children, emptyText = '표시할 내용이 없어요.', errorText = '잠시 문제가 생겼어요. 다시 시도해 주세요.', onRetry }: StateViewProps) {
  if (state === 'ready') return <>{children}</>
  if (state === 'loading') return <p className={s.state} role="status">불러오는 중…</p>
  if (state === 'empty') return <p className={s.state}>{emptyText}</p>
  return (
    <div className={s.state} role="alert">
      <p>{errorText}</p>
      {onRetry && <Button onClick={onRetry}>다시 시도</Button>}
    </div>
  )
}

interface ConfirmDialogProps {
  open: boolean
  title: string
  /** 설명(aria-describedby). 글이면 문단 하나, 여러 문단이면 노드로 */
  message?: ReactNode
  confirmLabel?: string
  cancelLabel?: string
  pending?: boolean
  onConfirm: () => void
  onCancel: () => void
  /** 안내와 버튼 사이에 넣을 내용(예: 비밀번호 입력). 첫 포커스는 그 안의 첫 입력으로 간다 */
  children?: ReactNode
  /** 닫힌 뒤 포커스를 돌려줄 요소. 없으면 열 때 포커스가 있던 요소(Safari처럼 클릭해도 버튼에 포커스가 안 가면 본문) */
  returnFocus?: RefObject<HTMLElement | null>
}

const FOCUSABLE = 'button:not([disabled]), [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'

/** 열리면 포커스가 안으로 가고, Tab은 안에서만 돌며, Esc는 취소, 닫으면 열기 전 요소로 포커스가 돌아온다. */
export function ConfirmDialog({ open, title, message, confirmLabel = '확인', cancelLabel = '취소', pending, onConfirm, onCancel, children, returnFocus }: ConfirmDialogProps) {
  const ref = useRef<HTMLDivElement>(null)
  const descId = useId()
  const returnRef = useRef(returnFocus)
  returnRef.current = returnFocus
  const cancelRef = useRef(onCancel)
  cancelRef.current = onCancel
  const pendingRef = useRef(pending)
  pendingRef.current = pending

  useEffect(() => {
    if (!open) return
    const active = document.activeElement as HTMLElement | null
    // 클릭해도 버튼에 포커스가 가지 않는 브라우저(Safari·iOS)에선 activeElement가 body다. 그건 돌아갈 곳이 아니다
    const opener = returnRef.current?.current ?? (active && active !== document.body ? active : null)
    const node = ref.current!
    const items = () => Array.from(node.querySelectorAll<HTMLElement>(FOCUSABLE))
    // 취소(첫 버튼)에 먼저 포커스: 실수로 Enter를 눌러도 되돌릴 수 없는 확인이 실행되지 않는다
    ;(items()[0] ?? node).focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault()
        if (!pendingRef.current) cancelRef.current() // 요청이 진행 중이면 닫지 않는다(결과를 못 보고 이동하는 것을 막는다)
      } else if (e.key === 'Tab') {
        const list = items()
        if (list.length === 0) return e.preventDefault()
        const first = list[0]!
        const last = list[list.length - 1]!
        if (e.shiftKey && (document.activeElement === first || !node.contains(document.activeElement))) {
          e.preventDefault()
          last.focus()
        } else if (!e.shiftKey && (document.activeElement === last || !node.contains(document.activeElement))) {
          e.preventDefault()
          first.focus()
        }
      }
    }
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      // 열었던 버튼으로 돌려보낸다. 성공해서 화면이 바뀌며 그 버튼이 사라지는 경우(예: 참여 취소)는
      // 다음 화면 갱신이 끝난 뒤 확인해 사라졌으면 본문으로 보내, 포커스가 문서 처음으로 날아가지 않게 한다.
      const restore = () => {
        if (opener && document.contains(opener)) opener.focus()
        else document.querySelector<HTMLElement>('main')?.focus()
      }
      restore()
      setTimeout(() => {
        if (document.activeElement === document.body || !document.contains(document.activeElement)) restore()
      }, 0)
    }
  }, [open])

  if (!open) return null
  return (
    <div className={s.backdrop}>
      <div ref={ref} className={s.dialog} role="dialog" aria-modal="true" aria-label={title} aria-describedby={message ? descId : undefined} tabIndex={-1}>
        <h2>{title}</h2>
        {message && <div id={descId}>{typeof message === 'string' ? <p>{message}</p> : message}</div>}
        {children}
        <div className={s.actions}>
          <Button variant="secondary" onClick={onCancel} disabled={pending}>{cancelLabel}</Button>
          <Button onClick={onConfirm} pending={pending}>{confirmLabel}</Button>
        </div>
      </div>
    </div>
  )
}

const ICONS = {
  back: <path d="m15 18-6-6 6-6" />,
  close: <><path d="M6 6l12 12" /><path d="M18 6 6 18" /></>,
}

/** 위 왼쪽 뒤로·닫기. 앱 안에서 왔으면 뒤로(온 화면의 조건·위치 유지), 주소로 바로 열었으면 to로 */
export function BackLink({ to, label, icon }: { to: string; label: string; icon: keyof typeof ICONS }) {
  const navigate = useNavigate()
  const inApp = useCameFromApp()
  return (
    <Link
      to={to}
      aria-label={label}
      className={s.iconLink}
      onClick={(e) => {
        if (inApp) {
          e.preventDefault()
          navigate(-1)
        }
      }}
    >
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{ICONS[icon]}</svg>
    </Link>
  )
}

/** 화면 제목 줄: 위 왼쪽 버튼 + h1 */
export function TitleRow({ back, children }: { back: ReactNode; children: ReactNode }) {
  return <div className={s.titleRow}>{back}<h1>{children}</h1></div>
}

/** 흰 카드(design-v2 3.5): 폼·안내 묶음. 안의 역할 없는 글(안내)은 작은 보조 글자로 보인다 */
export function Card({ children, className, ...rest }: ComponentProps<'section'>) {
  return <section {...rest} className={[s.card, className].filter(Boolean).join(' ')}>{children}</section>
}

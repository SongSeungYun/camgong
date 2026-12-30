import { useId, useState, type ReactNode } from 'react'
import { useForm, type FieldPath } from 'react-hook-form'
import { ApiError } from '../../../shared/api/client'
import { CATEGORY_LABELS, type KnownCategory } from '../../../shared/api/types'
import { applyServerErrors } from '../../../shared/lib/formErrors'
import { errorMessage } from '../../../shared/lib/errorMessage'
import { amount, formatWon } from '../../../shared/lib/money'
import { toKstLocalInput } from '../../../shared/lib/time'
import { Button, CategoryIcon, TextAreaField, TextField } from '../../../shared/ui'
import s from './GroupBuyForm.module.css'
import { EMPTY_VALUES, FORM_FIELDS, toRequestBody, type FormValues, type GroupBuyRequest } from './fieldMap'

interface Props {
  submitLabel: string
  defaultValues?: FormValues
  /** 수정 폼의 안내 문구 */
  notes?: ReactNode
  /** 수정 폼: 마감을 건드리지 않았으면 초까지 있는 원래 값을 그대로 보낸다 */
  originalDeadline?: string
  onSubmit: (body: GroupBuyRequest) => Promise<unknown>
}

/** 개설·수정 공용 폼. 범위는 안내용이고 최종 판단은 서버 응답이다(FR-024). */
export function GroupBuyForm({ submitLabel, defaultValues = EMPTY_VALUES, notes, originalDeadline, onSubmit }: Props) {
  // 총 가격은 화면 전용 칸이다. 서버에는 개당 가격(총 가격 ÷ 총 수량)만 보낸다(001 계약 그대로).
  const totalPriceOf = (v: FormValues) => (Number(v.unitPrice) >= 1 && Number(v.totalQuantity) >= 1 ? String(Number(v.unitPrice) * Number(v.totalQuantity)) : '')
  const { register, handleSubmit, setError, setFocus, watch, formState: { errors, isSubmitting } } = useForm<FormValues & { totalPrice: string }>({ defaultValues: { ...defaultValues, totalPrice: totalPriceOf(defaultValues) } })
  const [topErrors, setTopErrors] = useState<string[]>([])

  const totalPrice = Number(watch('totalPrice'))
  const qty = Number(watch('organizerQuantity'))
  const total = Number(watch('totalQuantity'))
  const positive = (n: number) => Number.isInteger(n) && n >= 1 // 빈 칸은 0이라 걸러진다
  const price = totalPrice / total // 개당 가격. 나누어떨어지지 않으면 정수가 아니라 아래에서 걸러진다
  const unit = positive(totalPrice) && positive(total) && Number.isInteger(price) ? price : null
  const uneven = positive(totalPrice) && positive(total) && unit === null
  const preview = unit !== null && positive(qty) ? formatWon(amount(unit, qty)) : '-'
  // 계산 안내: 화면 표시일 뿐 서버로 보내지 않는다. 내 수량 < 총 수량은 서버 규칙(공구 열기)과 같다
  const split = positive(price) && positive(qty) && positive(total) && qty < total
  const category = watch('category')
  const catId = useId()

  // 개당 가격 칸은 화면에 없다(등록 안 된 칸의 오류는 다음 제출을 막는다). 서버의 unitPrice 오류는 총 가격 칸에 붙인다.
  const onForm = (f: string) => (f === 'unitPrice' ? 'totalPrice' : f) as FieldPath<FormValues & { totalPrice: string }>
  const submit = handleSubmit(async (v) => {
    setTopErrors([])
    // 클라이언트에서 막는 오류는 한 번에 보이고, 화면 순서상 첫 칸으로 포커스를 옮긴다(총 가격이 마감보다 위)
    if (uneven) setError('totalPrice', { type: 'validate', message: '총 가격이 총 수량으로 나누어떨어져야 해요' })
    if (!v.deadline) setError('deadline', { type: 'required', message: '마감 시각을 입력해 주세요' })
    if (uneven || !v.deadline) return setFocus(uneven ? 'totalPrice' : 'deadline')
    try {
      // 빈 칸·잘못된 수량이면 개당 가격을 비워 보내 서버가 칸별 오류를 돌려주게 한다
      const body = toRequestBody({ ...v, unitPrice: unit === null ? '' : String(unit) })
      // datetime-local은 분 단위라, 값이 처음 그대로면 초가 잘리지 않게 원래 ISO를 쓴다
      if (originalDeadline && v.deadline === toKstLocalInput(originalDeadline)) body.deadline = originalDeadline
      await onSubmit(body)
    } catch (e) {
      setTopErrors(e instanceof ApiError ? applyServerErrors(e, (f, err, o) => setError(onForm(f), err, o), FORM_FIELDS, (f) => setFocus(onForm(f))) : [errorMessage(new ApiError(0))])
    }
  })

  return (
    <form noValidate onSubmit={submit} className={s.form}>
      <fieldset className={s.group}>
        <legend>무엇을 사나요</legend>
        <TextField label="제목" error={errors.title?.message} {...register('title')} />
        <p className={s.hint}>100자 이하</p>
        <div className={s.cats} role="radiogroup" aria-labelledby={`${catId}-l`} aria-describedby={errors.category ? `${catId}-e` : undefined} aria-invalid={!!errors.category}>
          <span id={`${catId}-l`} className={s.label}>카테고리</span>
          <div className={s.pills}>
            {(Object.keys(CATEGORY_LABELS) as KnownCategory[]).map((c) => (
              <label key={c} className={s.pill} data-checked={category === c}>
                <input type="radio" value={c} {...register('category')} />
                <CategoryIcon category={c} size={28} selected={category === c} />
                {CATEGORY_LABELS[c]}
              </label>
            ))}
          </div>
          {errors.category && <p id={`${catId}-e`} className={s.error} role="alert">{errors.category.message}</p>}
        </div>
        <TextField label="상품명" error={errors.itemName?.message} {...register('itemName')} />
        <TextField label="구매처 링크" type="url" inputMode="url" error={errors.itemUrl?.message} {...register('itemUrl')} />
        <p className={s.hint}>필수예요. https 주소만 쓸 수 있어요.</p>
      </fieldset>

      <fieldset className={s.group}>
        <legend>어떻게 나누나요</legend>
        <TextField label="총 가격" type="number" inputMode="numeric" error={errors.totalPrice?.message} {...register('totalPrice')} />
        <p className={s.hint}>사는 전체 금액이에요. 개당 가격은 총 수량으로 나눠 정해져요(개당 1~1,000,000원).</p>
        <div className={s.pair}>
          <TextField label="총 수량" type="number" inputMode="numeric" error={errors.totalQuantity?.message} {...register('totalQuantity')} />
          <TextField label="내 수량" type="number" inputMode="numeric" error={errors.organizerQuantity?.message} {...register('organizerQuantity')} />
        </div>
        <p className={s.hint}>1 이상, 총 수량보다 적게(2~1,000개 중)</p>
        <p>{uneven ? '총 가격이 총 수량으로 나누어떨어지지 않아요' : `개당 가격 ${unit === null ? '-' : formatWon(unit)}`}</p>
        <p>{`내 부담 금액 ${preview}`}</p>
        {/* 금액은 바로 위 "내 부담 금액" 줄에 있어 안내에는 넣지 않는다 */}
        {split && <p className={s.split}>{`나머지 ${total - qty}개를 다른 사람과 나눠요.`}</p>}
      </fieldset>

      <fieldset className={s.group}>
        <legend>언제까지</legend>
        <TextField label="마감" type="datetime-local" error={errors.deadline?.message} {...register('deadline')} />
        <p className={s.hint}>지금부터 30일 이내</p>
      </fieldset>

      <fieldset className={s.group}>
        <legend>연락과 설명</legend>
        <TextField label="수령 장소 (선택)" error={errors.pickupPlace?.message} {...register('pickupPlace')} />
        <p className={s.hint}>물건을 나눌 곳이에요. 예: 행복기숙사 1층 로비 (50자 이하)</p>
        <TextField label="오픈채팅 링크" type="url" inputMode="url" error={errors.openChatUrl?.message} {...register('openChatUrl')} />
        <p className={s.hint}>필수예요. https 주소만 쓸 수 있어요. 모집이 끝나면 참여자에게만 보여요.</p>
        <TextAreaField label="설명" rows={4} hint="전화번호·계좌번호는 적지 마세요. 입금 안내는 오픈채팅에서 해요." error={errors.description?.message} {...register('description')} />
      </fieldset>
      {notes && <div className={s.notes}>{notes}</div>}
      {topErrors.map((t) => <p key={t} role="alert" className={s.error}>{t}</p>)}
      <Button type="submit" pending={isSubmitting}>{submitLabel}</Button>
    </form>
  )
}

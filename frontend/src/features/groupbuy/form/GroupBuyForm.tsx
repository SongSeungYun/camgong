import { useId, useState, type ReactNode } from 'react'
import { useForm } from 'react-hook-form'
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
  const { register, handleSubmit, setError, setFocus, watch, formState: { errors, isSubmitting } } = useForm<FormValues>({ defaultValues })
  const [topErrors, setTopErrors] = useState<string[]>([])

  const price = Number(watch('unitPrice'))
  const qty = Number(watch('organizerQuantity'))
  const total = Number(watch('totalQuantity'))
  const positive = (n: number) => Number.isInteger(n) && n >= 1 // 빈 칸은 0이라 걸러진다
  const preview = positive(price) && positive(qty) ? formatWon(amount(price, qty)) : '-'
  // 계산 안내: 화면 표시일 뿐 서버로 보내지 않는다. 내 수량 < 총 수량은 서버 규칙(공구 열기)과 같다
  const split = positive(price) && positive(qty) && positive(total) && qty < total
  const category = watch('category')
  const catId = useId()

  const submit = handleSubmit(async (v) => {
    setTopErrors([])
    if (!v.deadline) return setError('deadline', { type: 'required', message: '마감 시각을 입력해 주세요' })
    try {
      const body = toRequestBody(v)
      // datetime-local은 분 단위라, 값이 처음 그대로면 초가 잘리지 않게 원래 ISO를 쓴다
      if (originalDeadline && v.deadline === toKstLocalInput(originalDeadline)) body.deadline = originalDeadline
      await onSubmit(body)
    } catch (e) {
      setTopErrors(e instanceof ApiError ? applyServerErrors(e, setError, FORM_FIELDS, setFocus) : [errorMessage(new ApiError(0))])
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
        <TextField label="개당 가격" type="number" inputMode="numeric" error={errors.unitPrice?.message} {...register('unitPrice')} />
        <p className={s.hint}>1~1,000,000원</p>
        <div className={s.pair}>
          <TextField label="총 수량" type="number" inputMode="numeric" error={errors.totalQuantity?.message} {...register('totalQuantity')} />
          <TextField label="내 수량" type="number" inputMode="numeric" error={errors.organizerQuantity?.message} {...register('organizerQuantity')} />
        </div>
        <p className={s.hint}>1 이상, 총 수량보다 적게(2~1,000개 중)</p>
        <p>{`내 부담 금액 ${preview}`}</p>
        {/* 금액은 바로 위 "내 부담 금액" 줄에 있어 안내에는 넣지 않는다 */}
        {split && <p className={s.split}>{`나머지 ${total - qty}개를 다른 사람과 나눠요.`}</p>}
      </fieldset>

      <fieldset className={s.group}>
        <legend>언제까지</legend>
        <TextField label="마감 (한국 시각)" type="datetime-local" error={errors.deadline?.message} {...register('deadline')} />
        <p className={s.hint}>지금부터 30일 이내</p>
      </fieldset>

      <fieldset className={s.group}>
        <legend>연락과 설명</legend>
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

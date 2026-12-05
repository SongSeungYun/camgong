import { useState, type ReactNode } from 'react'
import { CATEGORY_LABELS, STATUSES, type KnownCategory } from '../../../shared/api/types'
import { CategoryIcon, SelectField } from '../../../shared/ui'
import s from './GroupBuyCard.module.css'
import type { ListParams } from './listParams'

const STATUS_OPTIONS: Record<(typeof STATUSES)[number], string> = {
  OPEN: '모집 중',
  PENDING_CLOSE: '마감됨(확정 대기)',
  COMPLETED: '모집 완료',
  FAILED: '모집 실패',
}
const SORT_OPTIONS: Record<ListParams['sort'], string> = { latest: '최신순', deadline: '마감 임박순' }

interface Props {
  params: ListParams
  qInput: string
  onQ: (q: string) => void
  onChange: (patch: Partial<ListParams>) => void
  /** 검색 칸 바로 아래에 둘 것(비로그인의 학교 검색) */
  children?: ReactNode
}

/** 검색 칸 + 접힌 정렬·상태 필터(버튼 이름에 지금 값) + 카테고리 타일(design-v2 3.2) */
export function ListFilters({ params, qInput, onQ, onChange, children }: Props) {
  const [open, setOpen] = useState(false)
  const statusLabel = STATUS_OPTIONS[params.status as keyof typeof STATUS_OPTIONS] ?? params.status
  return (
    <section aria-label="조건">
      <div className={s.searchRow}>
        <label className={s.search}>
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true"><circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" /></svg>
          <span className={s.sr}>검색</span>
          <input type="search" value={qInput} placeholder="무엇을 같이 살까요?" onChange={(e) => onQ(e.target.value)} />
        </label>
        <button
          type="button"
          className={s.filterButton}
          aria-expanded={open}
          aria-controls="list-filter-panel"
          aria-label={`정렬·상태 필터 (${SORT_OPTIONS[params.sort]}, ${statusLabel})`}
          onClick={() => setOpen((o) => !o)}
        >
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true"><path d="M4 7h10" /><path d="M18 7h2" /><path d="M4 17h4" /><path d="M12 17h8" /><circle cx="16" cy="7" r="2" /><circle cx="10" cy="17" r="2" /></svg>
        </button>
      </div>
      {children}
      {open && (
        <div id="list-filter-panel" className={s.row}>
          <SelectField label="정렬" value={params.sort} onChange={(e) => onChange({ sort: e.target.value as ListParams['sort'] })}>
            {Object.entries(SORT_OPTIONS).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </SelectField>
          <SelectField label="상태" value={params.status} onChange={(e) => onChange({ status: e.target.value })}>
            {STATUSES.map((st) => (
              <option key={st} value={st}>{STATUS_OPTIONS[st]}</option>
            ))}
          </SelectField>
        </div>
      )}
      <div className={s.cats} role="group" aria-label="카테고리">
        <button type="button" className={s.cat} aria-pressed={params.category === null} onClick={() => onChange({ category: null })}>
          <CategoryIcon category="ALL" size={52} selected={params.category === null} />
          전체
        </button>
        {(Object.keys(CATEGORY_LABELS) as KnownCategory[]).map((c) => (
          <button key={c} type="button" className={s.cat} aria-pressed={params.category === c} onClick={() => onChange({ category: c })}>
            <CategoryIcon category={c} size={52} selected={params.category === c} />
            {CATEGORY_LABELS[c]}
          </button>
        ))}
      </div>
      {/* 필터를 접어도 지금 조건이 보이게(params에서 만들어 바꾸면 따라 바뀐다) */}
      <p className={s.current}>{statusLabel} · {SORT_OPTIONS[params.sort]}</p>
    </section>
  )
}

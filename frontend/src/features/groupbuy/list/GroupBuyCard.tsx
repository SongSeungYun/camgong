import { Link } from 'react-router'
import { categoryLabel, type GroupBuyCard as Card } from '../../../shared/api/types'
import { formatWon } from '../../../shared/lib/money'
import { formatKst, remainingText } from '../../../shared/lib/time'
import { Badge, CategoryIcon, Pill, ProgressBar } from '../../../shared/ui'
import s from './GroupBuyCard.module.css'

const DAY = 86_400_000

/** 마감 알약 색: 24시간 안이면 곧 마감, 지났으면 일반 */
export const deadlineTone = (deadlineIso: string, nowMs: number) => {
  const diff = Date.parse(deadlineIso) - nowMs
  return !(diff > 0) ? 'neutral' : diff < DAY ? 'soon' : 'warm'
}

/** nowMs는 목록을 불러온 시점이다(실시간 갱신 없음). 서버 텍스트는 JSX 텍스트로만 렌더링한다(FR-010). */
/** showSchool(009): 비로그인 목록에서만 공구의 학교를 보인다(로그인하면 늘 내 학교라 넣지 않는다) */
export function GroupBuyCard({ item, nowMs, showSchool = false }: { item: Card; nowMs: number; showSchool?: boolean }) {
  return (
    <Link to={`/groupbuys/${item.id}`} className={s.card}>
      <CategoryIcon category={item.category} />
      <span className={s.body}>
        <span className={s.pills}>
          <span className={s.sr}>{categoryLabel(item.category)}</span>
          <Badge status={item.status} />
          <Pill tone={deadlineTone(item.deadline, nowMs)}>{remainingText(item.deadline, nowMs)}</Pill>
          {item.myQuantity !== undefined && <Pill tone="green">{`내 수량 ${item.myQuantity}개`}</Pill>}
        </span>
        <h2 className={s.title}>{item.title}</h2>
        <span className={s.meta}>
          <span>{item.itemName}</span> · <span>개당 {formatWon(item.unitPrice)}</span>
        </span>
        {showSchool && item.school && <span className={s.meta}>학교 · {item.school}</span>}
        <ProgressBar value={item.securedQuantity} max={item.totalQuantity} />
        <span className={s.count}>
          <strong>남은 {Math.max(0, item.totalQuantity - item.securedQuantity)}개</strong>
          <span className={s.meta}> · <span>{item.securedQuantity}/{item.totalQuantity}</span></span>
        </span>
        <span className={s.meta}><span>{formatKst(item.deadline)}</span> 마감</span>
      </span>
    </Link>
  )
}

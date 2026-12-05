import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { categoryLabel, type GroupBuyDetail as Detail } from '../../../shared/api/types'
import { formatWon } from '../../../shared/lib/money'
import { useCameFromApp } from '../../../shared/lib/useCameFromApp'
import { externalLinkProps, safeHttpsUrl } from '../../../shared/lib/safeLink'
import { formatKst, remainingText } from '../../../shared/lib/time'
import { Badge, CategoryIcon, Pill, ProgressBar } from '../../../shared/ui'
import { deadlineTone } from '../list/GroupBuyCard'
import s from './GroupBuyDetail.module.css'
import { ParticipationPanel } from '../../participation/ParticipationPanel'
import { OrganizerActions } from './OrganizerActions'
import { visibleActions } from './visibleActions'

/** 앱 안에서 왔으면 뒤로(목록 조건·위치 유지), 주소로 바로 열었으면 목록으로 */
function BackLink() {
  const navigate = useNavigate()
  const inApp = useCameFromApp()
  return (
    <Link
      to="/"
      aria-label="뒤로"
      className={s.back}
      onClick={(e) => {
        if (inApp) {
          e.preventDefault()
          navigate(-1)
        }
      }}
    >
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m15 18-6-6 6-6" /></svg>
    </Link>
  )
}

/** 서버 텍스트는 JSX 텍스트로만 렌더링한다(FR-010). nowMs는 불러온 시점. */
export function GroupBuyDetail({ d, nowMs }: { d: Detail; nowMs: number }) {
  const v = visibleActions(d)
  const itemUrl = safeHttpsUrl(d.itemUrl)
  const chatUrl = safeHttpsUrl(d.openChatUrl)
  const my = d.myParticipation
  const [orgMessage, setOrgMessage] = useState<string | null>(null)
  return (
    <article className={s.page}>
      <BackLink />
      <div className={s.head}>
        <p className={s.kind}>
          <CategoryIcon category={d.category} size={44} />
          <span>{categoryLabel(d.category)}</span>
          <Badge status={d.status} />
        </p>
        <h1 className={s.title}>{d.title}</h1>
        <p className={s.who}>개설자 <span>{d.organizerName}</span> · 참여 인원 {d.participantCount}명</p>
      </div>

      <section aria-label="모집 현황" className={s.card}>
        <p className={s.big}>
          <strong>남은 {d.remainingQuantity}개</strong> <span className={s.muted}>/ 총 {d.totalQuantity}개 · 확보 {d.securedQuantity}개</span>
        </p>
        <ProgressBar value={d.securedQuantity} max={d.totalQuantity} />
        <p className={s.deadline}>
          <span>마감 {formatKst(d.deadline)}</span>
          <Pill tone={deadlineTone(d.deadline, nowMs)}>{remainingText(d.deadline, nowMs)}</Pill>
        </p>
        <p className={s.mine}>{my ? `내 참여: ${my.quantity}개 · ${formatWon(my.amount)}` : '참여 안 함'}</p>
        {v.myConfirm && my && (
          <p className={s.mine}>
            {my.paidConfirmedAt ? `입금 확인됨 (${formatKst(my.paidConfirmedAt)})` : '입금 확인 전'} ·{' '}
            {my.receivedConfirmedAt ? `수령 확인됨 (${formatKst(my.receivedConfirmedAt)})` : '수령 확인 전'}
          </p>
        )}
      </section>

      <section aria-label="상품 정보" className={s.card}>
        <dl className={s.facts}>
          <div><dt>상품명</dt><dd>{d.itemName}</dd></div>
          <div><dt>가격</dt><dd className={s.strong}>개당 {formatWon(d.unitPrice)}</dd></div>
          {d.itemUrl && (
            <div>
              <dt>구매처</dt>
              <dd>
                {itemUrl ? (
                  <a href={itemUrl} {...externalLinkProps} className={s.external}>구매처 보기 (새 창, 서비스 밖)</a>
                ) : (
                  d.itemUrl // https가 아니면 링크로 만들지 않고 글자로만 보여준다(FR-009)
                )}
              </dd>
            </div>
          )}
        </dl>
      </section>

      {d.description && (
        <section className={`${s.card} ${s.note}`}>
          <h2>개설자의 한마디</h2>
          <p className={s.desc}>{d.description}</p>
        </section>
      )}

      {v.participants && d.participants && (
        <section className={s.card}>
          <h2>참여자 명단</h2>
          <ul className={s.people} aria-label="참여자">
            {d.participants.map((p) => (
              <li key={p.memberId}><span>{p.name}</span> {p.quantity}개</li>
            ))}
          </ul>
        </section>
      )}

      {/* 하단 고정 바: 노출 규칙(visibleActions)대로 상태마다 다르다. 폼·안내·오류는 바 위로 펼친다. 보일 것이 없으면 CSS(:empty)로 숨는다 */}
      <div className={s.bar}>
        {v.edit && <OrganizerActions d={d} onMessage={setOrgMessage} />}
        {orgMessage && <p role="alert">{orgMessage}</p>}
        <ParticipationPanel d={d} />
        {v.checkSheet && <Link className={s.linkButton} to={`/groupbuys/${d.id}/check`}>참여자 체크</Link>}
        {v.openChat && chatUrl && <a className={s.linkButton} href={chatUrl} {...externalLinkProps}>오픈채팅 입장 (새 창, 서비스 밖)</a>}
      </div>
    </article>
  )
}

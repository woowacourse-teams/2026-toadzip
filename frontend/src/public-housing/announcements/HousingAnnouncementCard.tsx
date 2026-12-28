import styles from './HousingAnnouncementCard.module.css'
import { AgencyLogo } from '../agency/AgencyLogo'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import type { AnnouncementCountdown } from '../../housing/announcementCountdown.ts'
import { agencyLabelBesideLogo } from '../../housing/agencyLabel'
import { CorrectionBadge } from './CorrectionBadge'
import { StatusMark } from '../../user/conditions/conditionIcons'
import { markOfType } from '../../user/conditions/conditionMarks'
import type { TypeStatus } from '../../user/conditions/conditionsModel'

export interface HousingAnnouncementCardData {
  readonly announcementId: string
  /** 기관이 붙인 정정·날짜 표기를 뗀 이름 */
  readonly title: string
  readonly corrected: boolean
  readonly agencyCode: string | null
  /** 상태를 모르면 null */
  readonly status: {
    readonly label: string
    readonly tone: 'applying' | 'upcoming' | 'closed'
    readonly countdown: AnnouncementCountdown | null
  } | null
  /** 없는 값은 null로 두고 화면에서 그 줄을 그리지 않는다. */
  readonly rentalTypeLabel: string | null
  readonly recruitmentLabel: string | null
  readonly regionLabel: string | null
  readonly applicationPeriod: string | null
  /** 달력에서 고른 날짜에 놓인 일정. 있으면 접수 기간 대신 보인다. */
  readonly schedules?: readonly { readonly name: string; readonly period: string }[]
  /** 접수가 끝난 공고에서 기다리는 당첨 발표일 */
  readonly winnerAnnouncement: string | null
  readonly publishedAt: string | null
  readonly viewCount: number
}

export interface HousingAnnouncementCardProps {
  readonly announcement: HousingAnnouncementCardData
  readonly cardRef?: (node: HTMLElement | null) => void
  readonly selected?: boolean
  readonly onSelect: (announcementId: string) => void
  /** 내 조건 비교 결과 한 줄 */
  readonly conditionLine?: { readonly status: TypeStatus; readonly text: string } | null
}

export function HousingAnnouncementCard({
  announcement,
  cardRef,
  selected = false,
  onSelect,
  conditionLine = null,
}: HousingAnnouncementCardProps) {
  const { title, corrected, schedules, applicationPeriod, winnerAnnouncement, viewCount, regionLabel, rentalTypeLabel, recruitmentLabel, status } = announcement
  const place = [regionLabel, rentalTypeLabel, agencyLabelBesideLogo(announcement.agencyCode)].filter(Boolean).join(' · ')
  const publishedToday = announcement.publishedAt === seoulToday()

  return (
    <article
      ref={cardRef}
      className={styles.card}
      data-selected={selected || undefined}
      aria-current={selected ? 'true' : undefined}
      aria-label={title}
    >
      <div className={styles.top}>
        <p className={styles.tags}>
          {status && <AnnouncementStatusBadge label={status.label} tone={status.tone} countdown={status.countdown} />}
          {corrected && <CorrectionBadge />}
          {publishedToday && <span className={styles.newAnnouncement}>오늘 공고</span>}
        </p>
        <AgencyLogo code={announcement.agencyCode} />
      </div>
      <h4 className={styles.title}>
        <button
          className={styles.primaryAction} data-covers-card
          type="button"
          aria-label={`${title} 상세 보기`}
          data-announcement-detail-trigger={announcement.announcementId}
          onClick={() => onSelect(announcement.announcementId)}
        >
          {title}
        </button>
      </h4>
      {place && <p className={styles.place}>{place}</p>}
      {schedules ? <dl className={styles.schedules}>
        {schedules.map(({ name, period }) => <div key={`${name}:${period}`}><dt>{name}</dt><dd>{period}</dd></div>)}
      </dl> : <dl className={styles.dates}>
        {winnerAnnouncement && <div><dt>당첨 발표</dt><dd>{winnerAnnouncement}</dd></div>}
        <div><dt>접수 기간</dt><dd>{applicationPeriod ?? '공고문에서 확인'}</dd></div>
      </dl>}
      <p className={styles.foot}>
        <span>{recruitmentLabel ?? '모집 규모는 공고문에서 확인'}</span>
        <small>조회 {viewCount.toLocaleString('ko-KR')}</small>
      </p>
      {conditionLine && <p className={styles.conditionLine} data-condition-status={conditionLine.status}>
        {conditionLine.status !== 'NOT_EVALUATED' && <StatusMark status={markOfType(conditionLine.status)} size={16} className={styles.conditionMark} />}{conditionLine.text}
      </p>}
    </article>
  )
}

function seoulToday() {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
  }).format(new Date())
}

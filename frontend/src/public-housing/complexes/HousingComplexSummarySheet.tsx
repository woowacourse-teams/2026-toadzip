import { useCallback, useEffect, useRef } from 'react'
import { leaveAsSheet } from '../../design-system/exitMotion'
import { riseDetailFrom } from '../detail/detailRise'
import { useVerticalDrag } from '../../design-system/useVerticalDrag'
import { AgencyLogo } from '../agency/AgencyLogo'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import { Button } from '../../design-system/components/Button'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { BookmarkButton, BookmarkError } from '../../user/bookmarks/BookmarkButton'
import type { ComplexDetail } from '../../housing/publicHousing'
import { mixedRentLabel } from '../../housing/housingMoney'
import { agencyLabelBesideLogo } from '../../housing/agencyLabel'
import { hasMonthlyRent, rentalTypeLabel } from '../../housing/rentalTypeLabel'
import type { RecentComplex } from '../navigation/recentComplexes'
import { AmountCell } from '../detail/AmountCell'
import { DetailCloseButton } from '../detail/DetailPrimitives'
import type { DetailStatus } from '../detail/HousingDetailStatePanel'
import { splitComplexName } from '../../housing/complexName'
import { shortRegionName } from '../../housing/regionLabel'
import { areaRangeLabel, currentRecruitment, showsPastAmounts } from './complexPresentation'
import styles from './HousingComplexSummarySheet.module.css'

/** 위로 끌 때 카드가 늘어나는 한계. 상세는 손을 떼야 나오므로, 손가락을 다 따라가면 아래가 빈칸으로만 길어진다. */
const STRETCH_LIMIT_PX = 80

interface Props {
  readonly complexId: string | null
  readonly recent: RecentComplex | undefined
  readonly detail: ComplexDetail | null
  readonly status: DetailStatus
  readonly onExpand: () => void
  readonly onClose: () => void
  readonly onRetry: () => void
  readonly returnToMyPage?: boolean
}

/** 지도에서 고른 단지를 아래쪽 카드로 짧게 보인다. 위로 끌면 상세가 열리고 아래로 끌면 닫힌다. 다른 단지를 고르면 카드는 그대로 두고 내용만 바꾼다. */
export function HousingComplexSummarySheet({ complexId, recent, detail, status, onExpand, onClose, onRetry, returnToMyPage = false }: Props) {
  const sheet = useRef<HTMLElement>(null)
  const expanding = useRef(false)
  const attachSheet = useCallback((element: HTMLElement) => {
    sheet.current = element
    const leave = leaveAsSheet(element)
    return () => {
      sheet.current = null
      // 상세가 그 위로 올라올 때는 카드가 내려가지 않는다.
      if (!expanding.current) leave?.()
    }
  }, [])
  const ready = detail !== null && status === 'ready'
  const fullName = detail?.name ?? recent?.name ?? '선택한 단지'
  const { name } = splitComplexName(fullName)
  const address = detail?.address?.roadAddress ?? detail?.address?.regionName ?? recent?.address
  const context = [
    address && shortRegionName(address).split(' ').slice(0, 2).join(' '),
    rentalTypeLabel(detail?.rentalType ?? recent?.rentalType ?? null),
    agencyLabelBesideLogo(detail?.agency?.code ?? recent?.agencyCode, detail?.agency?.name ?? recent?.agencyName),
  ].filter(Boolean).join(' · ')
  const recruitment = ready ? currentRecruitment(detail.currentAnnouncements) : null
  const past = ready && showsPastAmounts(detail)

  useEffect(() => {
    sheet.current?.focus({ preventScroll: true })
  }, [complexId])

  function expand() {
    expanding.current = true
    if (sheet.current) riseDetailFrom(sheet.current.getBoundingClientRect().top)
    onExpand()
  }

  const dragHandlers = useVerticalDrag({
    canStart: () => true,
    follow: (distance) => distance > 0 ? distance : STRETCH_LIMIT_PX * (Math.exp(distance / STRETCH_LIMIT_PX) - 1),
    onRelease: (direction) => {
      if (direction === 'down') onClose()
      else expand()
      // 펼칠 때도 놓은 자리에 두어, 상세가 그 자리에서 이어 올라오게 한다.
      return true
    },
  })

  return <section ref={attachSheet} className={styles.sheet} data-complex-summary data-loading={status === 'loading' || undefined} aria-label="단지 요약" tabIndex={-1}
    {...dragHandlers}
    onKeyDown={(event) => {
      if (event.key === 'Escape') { event.stopPropagation(); onClose() }
    }}>
    <span className={styles.grip} aria-hidden="true" />
    <header className={styles.header}>
      <div>
        {ready && <p className={styles.badges}>{recruitment
          ? <><AnnouncementStatusBadge label={recruitment.label} tone={recruitment.tone} countdown={recruitment.countdown} />{recruitment.besideBadge}</>
          : <AnnouncementStatusBadge label="모집 없음" tone="closed" countdown={null} />}</p>}
        <h2>{name}</h2>
        <p className={styles.context}><AgencyLogo code={detail?.agency?.code ?? recent?.agencyCode} />{context && <span>{context}</span>}</p>
      </div>
      {detail && <BookmarkButton key={detail.complexId} type="COMPLEX" targetId={detail.complexId} name={fullName} iconOnly size="md" />}
      <DetailCloseButton label="단지 요약 닫기" onClose={onClose} returnToMyPage={returnToMyPage} />
    </header>
    {detail && <BookmarkError className={styles.error} />}
    {ready && <>
      <dl className={styles.facts} data-past={past || undefined}>
        <div data-amount><dt>{past ? '지난 보증금' : '보증금'}</dt><dd><AmountCell kind="deposit" values={[detail.depositMin]} />{isRange(detail.depositMin, detail.depositMax) && <small>부터</small>}</dd></div>
        {hasMonthlyRent(rentalTypeLabel(detail.rentalType)) && <div data-amount><dt>{past ? '지난 월세' : '월세'}</dt><dd>{mixedRentLabel(detail.monthlyRentMin, detail.monthlyRentMax)
          ?? <><AmountCell kind="rent" values={[detail.monthlyRentMin]} />{isRange(detail.monthlyRentMin, detail.monthlyRentMax) && <small>부터</small>}</>}</dd></div>}
        {areaLabel(detail) && <div><dt>전용면적</dt><dd>{areaLabel(detail)}</dd></div>}
      </dl>
      <div className={styles.actions}>
        <Button size="lg" onClick={expand}>단지 자세히 보기</Button>
        <NotificationInterestButton key={detail.complexId} target={{ type: 'COMPLEX', id: detail.complexId, name: fullName }}
          source="COMPLEX_DETAIL" appearance="secondary" />
      </div>
    </>}
    {status === 'loading' && <p className={styles.status} role="status">단지 정보를 불러오고 있어요.</p>}
    {(status === 'error' || status === 'not-found') && <div className={styles.status} role="alert">
      <p>{status === 'not-found' ? '단지를 찾을 수 없어요.' : '단지 정보를 불러오지 못했어요.'}</p>
      {status === 'error' && <Button size="sm" variant="secondary" onClick={onRetry}>다시 시도</Button>}
    </div>}
  </section>
}

function areaLabel(detail: ComplexDetail) {
  const areas = detail.housingTypes.map(({ exclusiveArea }) => exclusiveArea).filter((area): area is number => area !== null)
  return areas.length === 0 ? null : areaRangeLabel(Math.min(...areas), Math.max(...areas))?.replace(/\(.*/, '')
}

function isRange(minimum: number | null, maximum: number | null) {
  return minimum !== null && maximum !== null && minimum !== maximum
}

import { useRef, type FocusEvent } from 'react'
import { AgencyLogo } from '../agency/AgencyLogo'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import type { ApplicationNotice } from '../../housing/applicationNotice.ts'
import { depositLabel, formatHousingMoneyWon, mixedRentLabel } from '../../housing/housingMoney'
import styles from './HousingComplexCard.module.css'

export interface HousingComplexCardData {
  readonly complexId: string
  readonly name: string
  /** 로고로 보일 기관. 남겨 두지 않았으면 null */
  readonly agencyCode: string | null
  /** 이름 아래 놓는 '홍은동 · 50년 공공임대' */
  readonly context: string
  /** '38~53㎡(11~16평)'. 모르면 null */
  readonly area: string | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  /** 모집 중이지만 이번 공고의 금액을 몰라 예전 금액을 보이는지 */
  readonly pastAmounts?: boolean
  /** 지금 모집하는 공고. 없으면 상태를 붙이지 않는다. */
  readonly recruitment: Omit<ApplicationNotice, 'label' | 'besideBadge'> & {
    /** 지금 상태를 확실히 모르면 null이고 날짜만 보인다. */
    readonly label: ApplicationNotice['label'] | null
  } | null
}

export interface HousingComplexCardProps {
  readonly complex: HousingComplexCardData
  readonly selected?: boolean
  readonly hovered?: boolean
  readonly cardRef?: (node: HTMLElement | null) => void
  readonly onSelect: (complexId: string) => void
  readonly onHover?: (complexId: string | null) => void
}

/** 모집 상태, 이름, 동네와 유형, 금액, 접수 날짜와 면적 순서로 읽히는 단지 한 줄 */
export function HousingComplexCard({ complex, selected = false, hovered = false, cardRef, onSelect, onHover }: HousingComplexCardProps) {
  const titleId = `housing-complex-card-title-${complex.complexId}`
  const focusInside = useRef(false)
  const pointerInside = useRef(false)
  const mixedRent = mixedRentLabel(complex.monthlyRentMin, complex.monthlyRentMax)

  function updateHover() {
    onHover?.(focusInside.current || pointerInside.current ? complex.complexId : null)
  }

  return (
    <article
      ref={cardRef}
      className={styles.card}
      aria-current={selected ? 'true' : undefined}
      aria-labelledby={titleId}
      data-selected={selected || undefined}
      data-hovered={hovered || undefined}
      onMouseEnter={() => { pointerInside.current = true; updateHover() }}
      onMouseLeave={() => { pointerInside.current = false; updateHover() }}
      onFocus={(event) => {
        // 상세를 마우스로 닫고 돌아온 초점은 강조하지 않는다. 키보드로 옮겨 온 초점만 지도에서 짚어 준다.
        focusInside.current = event.target.closest('[data-focus-input="pointer"]') === null
        updateHover()
      }}
      onBlur={(event: FocusEvent<HTMLElement>) => {
        if (event.currentTarget.contains(event.relatedTarget)) return
        focusInside.current = false
        updateHover()
      }}
    >
      <div className={styles.top}>
        <div>
          {complex.recruitment?.label && <AnnouncementStatusBadge label={complex.recruitment.label} tone={complex.recruitment.tone} countdown={complex.recruitment.countdown} />}
          <h3 id={titleId} className={styles.title}>
            <button type="button" className={styles.primaryAction} data-covers-card aria-label={`${complex.name} 단지 상세 보기`}
              data-complex-detail-trigger={complex.complexId} onClick={() => onSelect(complex.complexId)}>{complex.name}</button>
          </h3>
          {complex.context && <p className={styles.place}>{complex.context}</p>}
        </div>
        <AgencyLogo code={complex.agencyCode} />
      </div>
      <dl className={styles.amounts} data-past={complex.pastAmounts || undefined}>
        <Amount label={complex.pastAmounts ? '지난 보증금' : '보증금'} minimum={complex.depositMin} maximum={complex.depositMax} format={depositLabel} />
        {mixedRent
          ? <div><dt>{complex.pastAmounts ? '지난 월세' : '월세'}</dt><dd>{mixedRent}</dd></div>
          : <Amount label={complex.pastAmounts ? '지난 월세' : '월세'} minimum={complex.monthlyRentMin} maximum={complex.monthlyRentMax} format={formatHousingMoneyWon} />}
      </dl>
      {(complex.area || complex.recruitment?.schedule) && <p className={styles.foot}>
        {complex.recruitment?.schedule && <strong data-urgent={complex.recruitment.urgent || undefined}>{complex.recruitment.schedule}</strong>}
        {complex.area && <span>전용 {complex.area}</span>}
      </p>}
    </article>
  )
}

function Amount({ label, minimum, maximum, format }: {
  readonly label: string
  readonly minimum: number | null
  readonly maximum: number | null
  readonly format: (value: number) => string
}) {
  const known = [minimum, maximum].filter((value): value is number => value !== null && Number.isFinite(value) && value >= 0)
  if (known.length === 0) return null
  return <div>
    <dt>{label}</dt>
    <dd>{format(known[0])}{known.length === 2 && known[0] !== known[1] && <small>부터</small>}</dd>
  </div>
}

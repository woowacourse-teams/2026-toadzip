import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { DetailFeedbackLink } from '../../feedback/DetailFeedbackLink'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { detailVisitId, useDetailScrollAnalytics } from '../detail/detailAnalytics'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import {
  type KeyboardEvent,
  type ReactNode,
  useEffect,
  useId,
  useRef,
  useState,
} from 'react'
import {
  DetailCloseButton,
  DetailFact,
  DetailFacts,
  DetailSection,
  DetailTable,
} from '../detail/DetailPrimitives'
import { formatHousingMoneyReadable } from '../../housing/housingMoney'
import { formatHousingArea as formatArea, type AreaUnit } from '../../housing/housingArea'
import { useAreaUnit } from '../detail/useAreaUnit'
import { AreaUnitToggle } from '../detail/AreaUnitToggle'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import styles from './HousingComplexDetailPanel.module.css'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { StreetViewEntry } from '../../street-view/StreetViewEntry'
import type { StreetViewController } from '../../street-view/useStreetView'
import type { ComplexBasicRentalCondition, ComplexCurrentHomes } from '../../housing/publicHousing'
import { homeName, homeNote } from '../../housing/recruitedHome'
import {
  formatRentalConditionCollectedDate,
  formatRentalConditionUpdatedDate,
  housingTypeLabels,
} from './complexDetailPresentation'

export interface HousingComplexDetailSupplyCondition {
  readonly target: string | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  readonly postedDate: string | null
  /** 공고문으로 확정한 공고의 조건인지. 공고문 확인 전 공고는 공급정보가 없어 조건이 오지 않는다. */
  readonly supplyConfirmed?: boolean
}

export interface HousingComplexDetailHousingType {
  readonly housingTypeId: string
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
  readonly floorPlanImageUrl: string | null
  readonly floorPlan3dImageUrl: string | null
  readonly isDuplex: boolean | null
  readonly maintenanceFee: number | null
  readonly basicRentalCondition: ComplexBasicRentalCondition | null
  readonly currentSupplyConditions: readonly HousingComplexDetailSupplyCondition[]
}

export interface HousingComplexDetailAnnouncement {
  readonly announcementId: string
  readonly title: string | null
  readonly publicationTypeLabel: string | null
  readonly applicationStatus: string | null
  readonly targets: readonly string[]
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly actualCompetitionRate: number | null
  /** false면 공고문 확인 전이라 이 공고의 공급정보가 없다. 없으면 확인된 것으로 본다. */
  readonly supplyConfirmed?: boolean
}

export interface HousingComplexDetailData {
  readonly complexId: string
  readonly name: string
  readonly rentalTypeLabel: string
  readonly agencyCode?: string | null
  readonly agencyName: string
  readonly regionName: string | null
  readonly roadAddress: string | null
  readonly completionDate: string | null
  readonly buildingTypeLabel: string
  readonly hasElevator: boolean | null
  readonly heatingTypeLabel: string
  readonly corridorTypeLabel: string
  readonly moveOutCountLastYear: number | null
  readonly totalHouseholdCount: number | null
  readonly totalParkingCount: number | null
  readonly images: readonly string[]
  readonly overviewImageUrl: string | null
  readonly housingTypes: readonly HousingComplexDetailHousingType[]
  readonly currentAnnouncements: readonly HousingComplexDetailAnnouncement[]
  /** 주택형이 없는 매입임대 건물에서 지금 모집하는 집. */
  readonly currentHomes?: readonly ComplexCurrentHomes[]
}

export interface HousingComplexDetailPanelProps {
  readonly returnToMyPage?: boolean
  readonly detail: HousingComplexDetailData
  readonly onClose: () => void
  readonly backButton?: ReactNode
  readonly headerActions?: ReactNode
  readonly onOpenAnnouncement?: (announcementId: string) => void
  readonly streetView?: StreetViewController
  readonly onEscape?: () => void
  readonly preview?: boolean
  readonly mobile?: boolean
}

interface HousingTypeSelection {
  readonly complexId: string
  readonly housingTypeId: string | null
}

export function HousingComplexDetailPanel({
  returnToMyPage,
  detail,
  onClose,
  onOpenAnnouncement,
  backButton,
  headerActions,
  streetView,
  onEscape,
  preview = false,
  mobile = false,
}: HousingComplexDetailPanelProps) {
  const scrollAnalytics = useDetailScrollAnalytics('COMPLEX', detail.complexId)
  const { areaUnit, toggleAreaUnit } = useAreaUnit()
  const typeLabels = housingTypeLabels(detail.housingTypes, areaUnit)
  const initialHousingTypeId = detail.housingTypes[0]?.housingTypeId ?? null
  const [selection, setSelection] = useState<HousingTypeSelection>({
    complexId: detail.complexId,
    housingTypeId: initialHousingTypeId,
  })
  const selectedHousingTypeId = selection.complexId === detail.complexId
    ? selection.housingTypeId
    : initialHousingTypeId
  const selectedHousingType = detail.housingTypes.find(
    (housingType) => housingType.housingTypeId === selectedHousingTypeId,
  ) ?? detail.housingTypes[0]
  const activeHousingTypeId = selectedHousingType?.housingTypeId
  const choiceRefs = useRef(new Map<string, HTMLButtonElement>())
  const scrollRef = useRef<HTMLDivElement>(null)
  const housingTypeIdPrefix = useId()
  const headingRef = useRef<HTMLHeadingElement>(null)
  const validImages = detail.images.filter(isSafeHttpUrl)
  const validOverviewImage = toHttpUrl(detail.overviewImageUrl)
  const usesOverviewAsCover = validImages.length === 0 && validOverviewImage !== null
  const coverImages = validImages.length > 0
    ? validImages
    : validOverviewImage === null ? [] : [validOverviewImage]
  const agencyCode = detail.agencyCode?.trim().toUpperCase() || null
  const titleId = `complex-detail-title-${detail.complexId}`
  const identityType = <p className={styles.identityType}>
    {(agencyCode || detail.agencyName) && (
      <strong data-agency={agencyCode} title={detail.agencyName}>{agencyCode ?? detail.agencyName}</strong>
    )}
    <span>{detail.rentalTypeLabel}</span>
  </p>
  const images = coverImages.length > 0
    ? <ComplexImages name={detail.name} urls={coverImages} overview={usesOverviewAsCover} />
    : null

  useEffect(() => {
    if (!preview) headingRef.current?.focus({ preventScroll: true })
  }, [detail.complexId, preview])

  useEffect(() => {
    const activeTab = activeHousingTypeId === undefined ? undefined : choiceRefs.current.get(activeHousingTypeId)
    if (activeTab === document.activeElement) {
      revealTab(scrollRef.current, activeTab)
    }
  }, [detail.complexId, activeHousingTypeId])

  function selectHousingType(housingTypeId: string) {
    if (housingTypeId !== activeHousingTypeId) captureProductEvent('housing_type_selected', {
      complex_id: detail.complexId, housing_type_id: housingTypeId,
      detail_visit_id: detailVisitId(headingRef.current),
    })
    setSelection({ complexId: detail.complexId, housingTypeId })
    revealHousingType(housingTypeId)
  }

  function revealHousingType(housingTypeId: string) {
    revealTab(scrollRef.current, choiceRefs.current.get(housingTypeId))
  }

  function handleHousingTypeKeyDown(
    event: KeyboardEvent<HTMLButtonElement>,
    index: number,
  ) {
    const target = keyboardTarget(detail.housingTypes, index, event.key)
    if (target === null) {
      return
    }
    event.preventDefault()
    selectHousingType(target.housingTypeId)
    choiceRefs.current.get(target.housingTypeId)?.focus({ preventScroll: true })
  }

  function handlePanelKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key !== 'Escape' || event.defaultPrevented) {
      return
    }
    event.stopPropagation()
    event.preventDefault()
    const closeCurrentView = onEscape ?? onClose
    closeCurrentView()
  }

  return (
    <aside
      className={styles.panel}
      data-preview={preview || undefined}
      data-mobile={mobile || undefined}
      aria-label={`${detail.name} 단지 상세 정보`}
      onKeyDown={handlePanelKeyDown}
    >
      {/* 단지명만 고정하고 공급기관·주소는 본문과 함께 스크롤한다. */}
      <header className={styles.header}>
        {backButton}
        <div className={styles.headerMain}>
          <h2 ref={headingRef} id={titleId} tabIndex={-1}>{detail.name}</h2>
        </div>
        {headerActions}
        <DetailCloseButton label={preview ? '단지 요약 닫기' : '단지 상세 닫기'} onClose={onClose} returnToMyPage={returnToMyPage} />
      </header>

      <div
        ref={scrollRef}
        className={styles.scroll}
        {...(preview ? {} : scrollAnalytics)}
        role={preview ? undefined : 'region'}
        aria-label={preview ? undefined : `${detail.name} 단지 상세 내용`}
        tabIndex={preview ? undefined : 0}
        inert={preview || undefined}
        aria-hidden={preview || undefined}
      >
        <section className={styles.identity} aria-labelledby={titleId}>
          {!mobile && images}
          <div className={styles.identitySummary}>
            <div className={styles.identityDescription}>
              {identityType}
              <p className={styles.address}>{displayAddress(detail)}</p>
            </div>
            <BookmarkButton type="COMPLEX" targetId={detail.complexId} name={detail.name} iconOnly size="md" />
          </div>
          {mobile && images}
          {/* 단지 단위 행동(알림·거리뷰)은 같은 모양·높이의 보조 버튼 한 쌍으로 둔다. */}
          <div className={styles.identityActions}>
            <NotificationInterestButton
              target={{ type: 'COMPLEX', id: detail.complexId, name: detail.name }}
              source="COMPLEX_DETAIL"
            />
            {streetView && <StreetViewEntry controller={streetView} name={detail.name} appearance="action" />}
          </div>
        </section>

        <CurrentAnnouncements
          announcements={detail.currentAnnouncements}
          onOpenAnnouncement={onOpenAnnouncement}
        />

        <BasicInformation detail={detail} />

        {detail.currentHomes && <CurrentHomes detail={detail} current={detail.currentHomes} areaUnit={areaUnit} onToggleAreaUnit={toggleAreaUnit} />}

        {selectedHousingType && (
          <>
            <DetailSection appearance="block" title="주택형별 임대조건"
              actions={<AreaUnitToggle unit={areaUnit} onToggle={toggleAreaUnit} />}>
              <div className={styles.comparison}>
                <DetailTable caption="주택형별 임대조건 비교" minWidth={340}>
                  {/* 값 열은 내용 폭에 맞추고 남는 폭은 전용면적·공급 대상 열에 준다. */}
                  <colgroup>
                    <col style={{ width: '3em' }} />
                    <col />
                    <col style={{ width: '5em' }} />
                    <col style={{ width: '6.4em' }} />
                    <col style={{ width: '4.6em' }} />
                  </colgroup>
                  <thead>
                    <tr>
                      <th scope="col">주택형</th>
                      <th scope="col">전용면적<span className={styles.conditionTarget}>조건 / 공급 대상</span></th>
                      <th scope="col">보증금</th>
                      <th scope="col">월 임대료</th>
                      <th scope="col">업데이트일</th>
                    </tr>
                  </thead>
                  {detail.housingTypes.map((housingType) => {
                    const conditions = rentalComparisonConditions(housingType)
                    return (
                      <tbody key={housingType.housingTypeId}>
                        {conditions.map((condition, conditionIndex) => (
                          <tr key={conditionIndex}>
                            {conditionIndex === 0 && (
                              <th scope="rowgroup" rowSpan={conditions.length}>
                                {typeLabels.get(housingType.housingTypeId) || '-'}
                              </th>
                            )}
                            <td>
                              {formatArea(housingType.exclusiveArea, areaUnit, '-')}
                              {condition?.label && <span className={styles.conditionTarget}>{condition.label}</span>}
                              {condition?.target && <span className={styles.conditionTarget}>{condition.target}</span>}
                            </td>
                            <td data-numeric data-emphasis={Number.isFinite(condition?.deposit) || undefined}>
                              <DetailMoney value={condition?.deposit} />
                            </td>
                            <td data-numeric data-emphasis={Number.isFinite(condition?.monthlyRent) || undefined}>
                              <DetailMoney value={condition?.monthlyRent} />
                            </td>
                            <td className={styles.updatedDate}>
                              <ConditionUpdatedDate value={condition?.updatedAt ?? null} />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    )
                  })}
                </DetailTable>
              </div>
              <p className={styles.comparisonNote}>
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"
                  strokeLinejoin="round" aria-hidden="true" focusable="false">
                  <circle cx="12" cy="12" r="9" />
                  <path d="M12 11v5" />
                  <path d="M12 8h.01" />
                </svg>
                <span>마이홈·LH·SH·GH 공식 정보에서 가져온 업데이트일 기준 금액이에요. 공고마다 달라질 수 있어요.</span>
              </p>
            </DetailSection>
            <DetailSection appearance="block" title="주택형 정보">
              <div
                className={styles.housingTypeTabs}
                role="tablist"
                aria-label="주택형 선택"
              >
                {detail.housingTypes.map((housingType, index) => {
                  const selected = housingType.housingTypeId === selectedHousingType.housingTypeId
                  const id = `${housingTypeIdPrefix}-${housingType.housingTypeId}`
                  return (
                    <button
                      key={housingType.housingTypeId}
                      ref={(node) => setChoiceRef(choiceRefs.current, housingType.housingTypeId, node)}
                      id={`${id}-tab`}
                      className={styles.housingTypeTab}
                      type="button"
                      role="tab"
                      aria-selected={selected}
                      aria-controls={`${id}-panel`}
                      tabIndex={selected ? 0 : -1}
                      onClick={() => selectHousingType(housingType.housingTypeId)}
                      onFocus={() => revealHousingType(housingType.housingTypeId)}
                      onKeyDown={(event) => handleHousingTypeKeyDown(event, index)}
                    >
                      {typeLabels.get(housingType.housingTypeId) || '-'}
                    </button>
                  )
                })}
              </div>
              {detail.housingTypes.map((housingType) => {
                const selected = housingType.housingTypeId === selectedHousingType.housingTypeId
                const id = `${housingTypeIdPrefix}-${housingType.housingTypeId}`
                return (
                  <div
                    key={housingType.housingTypeId}
                    id={`${id}-panel`}
                    className={styles.housingTypePanel}
                    role="tabpanel"
                    aria-labelledby={`${id}-tab`}
                    tabIndex={0}
                    hidden={!selected}
                  >
                    {selected && <HousingTypePanel housingType={housingType} name={typeLabels.get(housingType.housingTypeId) ?? ''} areaUnit={areaUnit} onToggleAreaUnit={toggleAreaUnit} />}
                  </div>
                )
              })}
            </DetailSection>
          </>
        )}

        {validOverviewImage && !usesOverviewAsCover && (
          <DetailSection appearance="block" title="단지 조감도">
            <img
              className={styles.overviewImage}
              src={validOverviewImage}
              alt={`${detail.name} 단지 조감도`}
              loading="lazy"
            />
          </DetailSection>
        )}
        {!preview && <DetailFeedbackLink target={{ resource: 'COMPLEX', id: Number(detail.complexId), name: detail.name }} />}
      </div>
    </aside>
  )
}

/** 매입임대 건물에서 지금 모집하는 집. 집마다 면적과 금액이 달라 주택형 표 대신 집마다 보인다. */
function CurrentHomes({ detail, current, areaUnit, onToggleAreaUnit }: {
  detail: HousingComplexDetailData
  current: readonly ComplexCurrentHomes[]
  areaUnit: AreaUnit
  onToggleAreaUnit: () => void
}) {
  const titles = new Map(detail.currentAnnouncements.map((announcement) => [announcement.announcementId, announcement.title]))
  return (
    <DetailSection appearance="block" title="모집 중인 집" actions={<AreaUnitToggle unit={areaUnit} onToggle={onToggleAreaUnit} />}>
      {current.map(({ announcementId, homes }) => (
        <div key={announcementId} className={styles.comparison}>
          {current.length > 1 && <p className={styles.conditionTarget}>{titles.get(announcementId)}</p>}
          <DetailTable caption={`${titles.get(announcementId) ?? ''} 집별 면적과 금액`} minWidth={340}>
            <thead>
              <tr>
                <th scope="col">집</th>
                <th scope="col">공급 대상</th>
                <th scope="col">보증금</th>
                <th scope="col">월 임대료</th>
              </tr>
            </thead>
            {homes.map((home) => {
              const leases = home.leases.length > 0 ? home.leases : [null]
              return (
                <tbody key={`${home.buildingDong ?? ''}-${home.unitNumber}`}>
                  {leases.map((lease, index) => (
                    <tr key={lease?.supplyTargetId ?? index}>
                      {index === 0 && (
                        <th scope="rowgroup" rowSpan={leases.length}>
                          {homeName(home)}
                          <span className={styles.conditionTarget}>{formatArea(home.exclusiveArea, areaUnit, '-')}</span>
                          <span className={styles.conditionTarget}>{homeNote(home)}</span>
                        </th>
                      )}
                      <td>{lease?.target ?? '-'}</td>
                      <td data-numeric data-emphasis={lease?.deposit != null || undefined}><DetailMoney value={lease?.deposit} /></td>
                      <td data-numeric data-emphasis={lease?.monthlyRent != null || undefined}><DetailMoney value={lease?.monthlyRent} /></td>
                    </tr>
                  ))}
                </tbody>
              )
            })}
          </DetailTable>
        </div>
      ))}
    </DetailSection>
  )
}

function ComplexImages({
  name,
  urls,
  overview,
}: {
  name: string
  urls: readonly string[]
  overview: boolean
}) {
  return (
    <section
      className={styles.imageGallery}
      aria-label={overview ? '단지 조감도' : '단지 사진'}
      data-overview={overview || undefined}
    >
      {urls.map((url, index) => (
        <img
          key={`${url}-${index}`}
          src={url}
          alt={overview
            ? `${name} 단지 조감도`
            : urls.length === 1 ? `${name} 단지 사진` : `${name} 단지 사진 ${index + 1}`}
          loading={index === 0 ? 'eager' : 'lazy'}
        />
      ))}
    </section>
  )
}

function CurrentAnnouncements({
  announcements,
  onOpenAnnouncement,
}: {
  announcements: readonly HousingComplexDetailAnnouncement[]
  onOpenAnnouncement?: (announcementId: string) => void
}) {
  return (
    <DetailSection
      appearance="block"
      title="현재 모집 공고"
    >
      {announcements.length === 0 && (
        <>
          <p className={styles.empty}>지금 모집 중인 공고가 없어요.</p>
          <p className={styles.emptyHint}>알림을 켜 두면 새 공고가 올라올 때 알려드려요.</p>
        </>
      )}
      {announcements.length > 0 && (
        <ul className={styles.announcementList}>
          {announcements.map((announcement) => (
            <li key={announcement.announcementId}>
              <AnnouncementCard
                announcement={announcement}
                onOpenAnnouncement={onOpenAnnouncement}
              />
            </li>
          ))}
        </ul>
      )}
    </DetailSection>
  )
}

function AnnouncementCard({
  announcement,
  onOpenAnnouncement,
}: {
  announcement: HousingComplexDetailAnnouncement
  onOpenAnnouncement?: (announcementId: string) => void
}) {
  const title = announcement.title ?? ''
  const hasCountdown = announcement.applicationStatus !== 'CLOSED'
    && announcement.dDay !== null
    && Number.isInteger(announcement.dDay)
    && announcement.dDay >= 0
  const deadlineTone = isUrgent(announcement) ? 'urgent' : hasCountdown ? 'countdown' : 'neutral'

  return (
    <article
      className={styles.announcementCard}
      data-urgency={isUrgent(announcement) ? 'urgent' : undefined}
    >
      <header className={styles.announcementHeading}>
        <div className={styles.announcementStatusRow}>
          <AnnouncementStatusBadge
            label={applicationStatusLabel(announcement.applicationStatus)}
            tone={applicationStatusTone(announcement.applicationStatus)}
            countdown={null}
          />
          {/* 원공고는 따로 표시하지 않고, 정정공고만 빨간 딱지로 알린다. */}
          {announcement.publicationTypeLabel === '정정공고' && <span className={styles.correctionBadge}>정정</span>}
          {announcementDDay(announcement) && <p className={styles.announcementDeadline} data-tone={deadlineTone}>
            {announcement.applicationStatus !== 'BEFORE_APPLICATION' && (
              <span className={styles.visuallyHidden}>마감까지 </span>
            )}
            <span>{announcementDDay(announcement)}</span>
          </p>}
        </div>
        <h4>{title}</h4>
        {announcement.supplyConfirmed === false && <small>공급정보<UnconfirmedMark /></small>}
      </header>
      <div className={styles.announcementBody}>
        <DetailFacts columns={2} appearance="list">
          <DetailFact missingLabel="-" term="접수 시작" value={displayDate(announcement.applicationStartAt)} />
          <DetailFact missingLabel="-" term="접수 마감" value={displayDate(announcement.applicationEndAt)} />
          {announcement.actualCompetitionRate !== null && (
            <DetailFact missingLabel="-"
              term="실제 경쟁률"
              value={`${formatNumber(announcement.actualCompetitionRate)} : 1`}
            />
          )}
          {announcement.targets.length > 0 && (
            <DetailFact missingLabel="-" term="공고 대상" value={announcement.targets.join(' · ')} wide />
          )}
        </DetailFacts>
        {onOpenAnnouncement && (
          <button
            type="button"
            className={styles.announcementAction}
            data-detail-return-focus={`announcement:${announcement.announcementId}`}
            aria-label={`${title} 상세 보기`}
            onClick={() => onOpenAnnouncement(announcement.announcementId)}
          >
            공고 상세 보기
          </button>
        )}
      </div>
    </article>
  )
}

function BasicInformation({ detail }: { detail: HousingComplexDetailData }) {
  return (
    <DetailSection
      appearance="block"
      title="단지 기본 정보"
    >
      <DetailFacts columns={2} appearance="list">
        <DetailFact missingLabel="-" term="공급기관" value={detail.agencyName} />
        <DetailFact missingLabel="-" term="임대종류" value={detail.rentalTypeLabel} />
        <DetailFact missingLabel="-" term="준공일자" value={displayDate(detail.completionDate)} />
        <DetailFact missingLabel="-" term="건물형태" value={detail.buildingTypeLabel} />
        <DetailFact missingLabel="-" term="엘리베이터" value={availability(detail.hasElevator)} />
        <DetailFact missingLabel="-" term="난방종류" value={detail.heatingTypeLabel} />
        <DetailFact missingLabel="-" term="복도유형" value={detail.corridorTypeLabel} />
        <DetailFact missingLabel="-"
          term="1년 퇴거 세대수"
          value={formatNullableCount(detail.moveOutCountLastYear, '세대')}
        />
        <DetailFact missingLabel="-"
          term="총세대수"
          value={formatNullableCount(detail.totalHouseholdCount, '세대')}
        />
        {/* 입주 전 단지는 주차대수를 모를 수 있어 비어 있으면 미확인으로 보여 준다. */}
        <DetailFact missingLabel="미확인"
          term="총주차대수(세대당)"
          value={parkingSummary(detail.totalParkingCount, detail.totalHouseholdCount)}
        />
      </DetailFacts>
    </DetailSection>
  )
}

function HousingTypePanel({
  housingType,
  name,
  areaUnit,
  onToggleAreaUnit,
}: {
  housingType: HousingComplexDetailHousingType
  name: string
  areaUnit: AreaUnit
  onToggleAreaUnit: () => void
}) {
  const floorPlanImages = floorPlanUrls(housingType)

  return (
    <>
      {floorPlanImages.length > 0 && (
        <div className={styles.floorPlans}>
          {floorPlanImages.map(({ label, url }) => (
            <figure key={label}>
              <img src={url} alt={`${name} ${label}`} loading="lazy" />
              <figcaption>{label}</figcaption>
            </figure>
          ))}
        </div>
      )}

      <div className={styles.housingTypeDetailHeading}>
        <h4>선택 주택형 상세</h4>
        <AreaUnitToggle unit={areaUnit} onToggle={onToggleAreaUnit} />
      </div>
      <DetailFacts columns={2}>
        {/* 바로 옆에 면적을 표시하므로 구분 라벨이 아닌 원래 이름을 쓴다. */}
        <DetailFact missingLabel="-" term="주택형" value={housingType.name ?? ''} />
        <DetailFact missingLabel="-" term="전용 면적" value={formatArea(housingType.exclusiveArea, areaUnit, '-')} />
        <DetailFact missingLabel="-" term="공급 면적" value={formatArea(housingType.supplyArea, areaUnit, '')} />
        <DetailFact missingLabel="-" term="복층여부" value={duplexLabel(housingType.isDuplex)} />
        <DetailFact missingLabel="-"
          term="관리비"
          value={formatDetailMoney(housingType.maintenanceFee)}
          emphasis={Number.isFinite(housingType.maintenanceFee)}
        />
      </DetailFacts>

      {showsBasicRentalCondition(housingType) ? (
        <BasicRentalCondition condition={housingType.basicRentalCondition} />
      ) : (
        <>
          <h4>현재 공급 조건</h4>
          <ul className={styles.supplyList}>
            {housingType.currentSupplyConditions.map((condition, index) => (
              <li key={`${condition.target ?? 'unknown'}-${index}`}>
                <strong>{condition.target || '-'}</strong>
                <SupplyConditionTable housingTypeName={name} condition={condition} />
              </li>
            ))}
          </ul>
        </>
      )}
    </>
  )
}

/** 공고문 확인 전이라 공급정보가 없는 공고임을 작은 표시로 붙인다. */
function UnconfirmedMark() {
  return <small className={styles.unconfirmed}> · 공고문 확인 전</small>
}

function BasicRentalCondition({ condition }: { condition: ComplexBasicRentalCondition | null }) {
  const sourceUrl = toHttpUrl(condition?.sourceUrl ?? null)
  // PDF 보정이 공고 값으로 바꾼 조건은 출처가 공고문이고 날짜는 공고일이다.
  const announcement = condition?.source === 'ANNOUNCEMENT'
  const sourceLabel = condition?.source === 'MYHOME' ? '마이홈' : announcement ? '공고문' : condition?.source
  const collectedAt = condition?.collectedAt ?? null
  const collectedDateLabel = formatRentalConditionCollectedDate(collectedAt)

  return (
    <>
      <h4>기본 임대조건</h4>
      <DetailFacts columns={1}>
        <DetailFact missingLabel="-" term="기본 보증금" value={formatDetailMoney(condition?.deposit ?? null)} emphasis={Number.isFinite(condition?.deposit)} />
        <DetailFact missingLabel="-" term="기본 월 임대료" value={formatDetailMoney(condition?.monthlyRent ?? null)} emphasis={Number.isFinite(condition?.monthlyRent)} />
      </DetailFacts>
      {(sourceLabel || collectedDateLabel) && (
        <p className={styles.rentalConditionSource}>
          {sourceLabel && <>출처: {sourceUrl
            ? <a href={sourceUrl} target="_blank" rel="noopener noreferrer">{sourceLabel}</a>
            : <span>{sourceLabel}</span>}</>}
          {sourceLabel && collectedDateLabel && ' · '}
          {collectedDateLabel && <>{announcement ? '공고일' : '수집일'}: <time dateTime={collectedAt ?? undefined}>{collectedDateLabel}</time></>}
        </p>
      )}
    </>
  )
}

/**
 * 현재 공급 조건이 있으면 그 공고 금액이 지금 금액이다. 기본 임대조건은 같은 공고에서 온 중복이거나 그 전의 기준값이라 보이지 않고,
 * 현재 공급이 없는 주택형에서만 보인다. 목록·지도의 금액 범위와 금액 필터도 서버에서 같은 기준을 쓴다.
 */
function showsBasicRentalCondition(housingType: HousingComplexDetailHousingType) {
  return housingType.currentSupplyConditions.length === 0
}

function rentalComparisonConditions(housingType: HousingComplexDetailHousingType) {
  const basic = housingType.basicRentalCondition
  if (showsBasicRentalCondition(housingType)) {
    return [basic === null ? null : {
      label: '기본 임대조건', target: null, deposit: basic.deposit, monthlyRent: basic.monthlyRent,
      updatedAt: basic.collectedAt,
    }]
  }
  return housingType.currentSupplyConditions.map((condition) => ({
    ...condition, label: null, updatedAt: condition.postedDate,
  }))
}

/** 기본 조건은 수집 시각(공고 보정이면 공고일), 현재 공급은 공고 게시일을 기준일로 보여 준다. */
function ConditionUpdatedDate({ value }: { readonly value: string | null }) {
  const label = formatRentalConditionUpdatedDate(value)
  return label === null ? <>-</> : <time dateTime={value ?? undefined}>{label}</time>
}

function SupplyConditionTable({
  housingTypeName,
  condition,
}: {
  housingTypeName: string
  condition: HousingComplexDetailSupplyCondition
}) {
  const id = useId()
  return (
    <DetailTable caption={`${housingTypeName} ${condition.target ?? ''} 현재 공급 조건`}>
      <colgroup>
        <col style={{ width: '22%' }} />
        <col style={{ width: '28%' }} />
        <col style={{ width: '22%' }} />
        <col style={{ width: '28%' }} />
      </colgroup>
      <tbody>
        <tr>
          <th id={`${id}-deposit`} scope="row">임대보증금</th>
          <td headers={`${id}-deposit`} data-numeric data-emphasis={Number.isFinite(condition.deposit) || undefined}>
            <DetailMoney value={condition.deposit} />
          </td>
          <th id={`${id}-rent`} scope="row">월 임대료</th>
          <td headers={`${id}-rent`} data-numeric data-emphasis={Number.isFinite(condition.monthlyRent) || undefined}>
            <DetailMoney value={condition.monthlyRent} />
          </td>
        </tr>
        <tr>
          <th id={`${id}-convertible`} scope="row">전환 가능 보증금</th>
          <td
            headers={`${id}-convertible`}
            colSpan={3}
            data-numeric
            data-emphasis={Number.isFinite(condition.convertibleDeposit) || undefined}
          >
            <DetailMoney value={condition.convertibleDeposit} />
          </td>
        </tr>
      </tbody>
    </DetailTable>
  )
}

function revealTab(scrollContainer: HTMLDivElement | null, tab: HTMLButtonElement | undefined) {
  if (!scrollContainer || !tab) return
  const viewport = scrollContainer.getBoundingClientRect()
  const choice = tab.getBoundingClientRect()
  const tabList = tab.parentElement
  if (tabList) {
    const bounds = tabList.getBoundingClientRect()
    if (choice.left < bounds.left) tabList.scrollLeft += choice.left - bounds.left
    else if (choice.right > bounds.right) tabList.scrollLeft += choice.right - bounds.right
  }
  if (choice.top < viewport.top) {
    scrollContainer.scrollTop += choice.top - viewport.top
  } else if (choice.bottom > viewport.bottom) {
    scrollContainer.scrollTop += choice.bottom - viewport.bottom
  }
}

function keyboardTarget(
  housingTypes: readonly HousingComplexDetailHousingType[],
  index: number,
  key: string,
) {
  if (key === 'Home') {
    return housingTypes[0] ?? null
  }
  if (key === 'End') {
    return housingTypes.at(-1) ?? null
  }
  if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(key)) {
    return null
  }
  const offset = key === 'ArrowRight' || key === 'ArrowDown' ? 1 : -1
  const targetIndex = (index + offset + housingTypes.length) % housingTypes.length
  return housingTypes[targetIndex] ?? null
}

function setChoiceRef(
  refs: Map<string, HTMLButtonElement>,
  housingTypeId: string,
  node: HTMLButtonElement | null,
) {
  if (node === null) {
    refs.delete(housingTypeId)
    return
  }
  refs.set(housingTypeId, node)
}

function floorPlanUrls(housingType: HousingComplexDetailHousingType) {
  return [
    { label: '평면도', url: toHttpUrl(housingType.floorPlanImageUrl) },
    { label: '3D 평면도', url: toHttpUrl(housingType.floorPlan3dImageUrl) },
  ].filter((image): image is { label: string; url: string } => image.url !== null)
}

function isSafeHttpUrl(value: string) {
  return toHttpUrl(value) !== null
}

function displayAddress(detail: HousingComplexDetailData) {
  return detail.roadAddress || detail.regionName || ''
}

function displayDate(value: string | null) {
  return formattedDate(value) ?? ''
}

function formattedDate(value: string | null) {
  if (value === null || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return null
  }
  return value.replaceAll('-', '.')
}

function availability(value: boolean | null) {
  if (value === null) {
    return ''
  }
  return value ? '있음' : '없음'
}

function duplexLabel(value: boolean | null) {
  if (value === null) {
    return ''
  }
  return value ? '복층' : '해당 없음'
}

function formatNullableCount(value: number | null, suffix: string) {
  if (value === null || !Number.isFinite(value)) {
    return ''
  }
  return `${formatNumber(value)}${suffix}`
}

function parkingSummary(parkingCount: number | null, householdCount: number | null) {
  if (parkingCount === null || !Number.isFinite(parkingCount)) {
    return ''
  }
  const total = `${formatNumber(parkingCount)}대`
  if (householdCount === null || householdCount <= 0 || !Number.isFinite(householdCount)) {
    return total
  }
  const perHousehold = parkingCount / householdCount
  return `${total} (세대당 ${perHousehold.toLocaleString('ko-KR', {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  })}대)`
}

function formatNumber(value: number) {
  return value.toLocaleString('ko-KR', { maximumFractionDigits: 2 })
}

function applicationStatusLabel(status: string | null) {
  if (status === 'BEFORE_APPLICATION') {
    return '공고중'
  }
  if (status === 'APPLYING') {
    return '접수중'
  }
  if (status === 'CLOSED') {
    return '접수마감'
  }
  return ''
}

function applicationStatusTone(status: string | null) {
  if (status === 'BEFORE_APPLICATION') {
    return 'upcoming'
  }
  if (status === 'APPLYING') {
    return 'applying'
  }
  if (status === 'CLOSED') {
    return 'closed'
  }
  return 'unknown'
}

function announcementDDay(announcement: HousingComplexDetailAnnouncement) {
  if (announcement.applicationStatus === 'CLOSED') {
    return '종료'
  }
  if (announcement.dDay === null || !Number.isInteger(announcement.dDay)) {
    return ''
  }
  if (announcement.dDay < 0) {
    return ''
  }
  return announcement.applicationStatus === 'BEFORE_APPLICATION'
    ? `접수 시작 D-${announcement.dDay}`
    : `D-${announcement.dDay}`
}

function isUrgent(announcement: HousingComplexDetailAnnouncement) {
  if (announcement.applicationStatus !== 'APPLYING' || announcement.dDay === null) {
    return false
  }
  return Number.isInteger(announcement.dDay)
    && announcement.dDay >= 0
    && announcement.dDay <= 3
}

/** 단지의 누락된 금액은 하이픈으로 표시한다. */
function DetailMoney({ value }: { readonly value: number | null | undefined }) {
  return <>{formatDetailMoney(value)}</>
}

/** 단지 상세 금액은 억·만 단위로 읽는 순서대로 표시하고 버리지 않는다. */
function formatDetailMoney(value: number | null | undefined) {
  return value == null || !Number.isFinite(value) || value < 0 ? '-' : formatHousingMoneyReadable(value)
}

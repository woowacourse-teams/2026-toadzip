import { type KeyboardEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { DetailFeedbackLink } from '../../feedback/DetailFeedbackLink'
import { useDetailScrollAnalytics } from '../detail/detailAnalytics'
import { DetailCloseButton } from '../detail/DetailPrimitives'
import { DetailPanelHeader } from '../detail/DetailPanelHeader'
import { AmountCell } from '../detail/AmountCell'
import { MonthlyCostBar, MonthlyCostRow } from '../budget/MonthlyCost'
import { HomeAmountTable, HomeLeaseDisclosure } from '../detail/HomeAmounts'
import { AmountDisclosure, HousingAreaLabel, TargetAmounts } from '../detail/HousingAmountTable'
import { typeNameBesideArea } from '../detail/housingTypeName.ts'
import { ActionRow } from '../../design-system/components/ActionRow'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import { Button } from '../../design-system/components/Button'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { StreetViewEntry } from '../../street-view/StreetViewEntry'
import type { StreetViewController } from '../../street-view/useStreetView'
import { FloorPlanButton } from '../floor-plans/FloorPlanButton'
import { useFloorPlans, type HousingTypeFloorPlans } from '../floor-plans/useFloorPlans'
import { MaintenanceFees } from '../maintenance/MaintenanceFees'
import type { ComplexBasicRentalCondition, ComplexCurrentHomes } from '../../housing/publicHousing'
import { readableAnnouncementTitle } from '../../housing/announcementTitle'
import { formatHousingArea } from '../../housing/housingArea'
import { agencyLabelBesideLogo } from '../../housing/agencyLabel'
import { hasMonthlyRent } from '../../housing/rentalTypeLabel'
import { formatHousingMoneyReadable } from '../../housing/housingMoney'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { isCalculable, leaseAmounts } from '../../housing/monthlyCost'
import { homeName, recruitmentUnitNote } from '../../housing/recruitedHome'
import { shortRegionName } from '../../housing/regionLabel'
import { CorrectionBadge } from '../announcements/CorrectionBadge'
import { applicationHeadline } from '../announcements/schedulePhrases'
import { EVERY_TARGET } from '../announcements/supplyEligibility'
import { splitComplexName } from '../../housing/complexName'
import { complexRecruitment, formatRentalConditionDate } from './complexDetailPresentation'
import { showsPastAmounts } from './complexPresentation'
import panelStyles from '../detail/DetailPanel.module.css'
import tableStyles from '../detail/HousingAmountTable.module.css'
import styles from './HousingComplexDetailPanel.module.css'

export interface HousingComplexDetailSupplyCondition {
  readonly target: string | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  /** 공고문으로 확정한 공고의 조건인지. 공고문 확인 전 공고는 공급정보가 없어 조건이 오지 않는다. */
  readonly supplyConfirmed?: boolean
}

export interface HousingComplexDetailHousingType {
  readonly housingTypeId: string
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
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
  readonly housingTypes: readonly HousingComplexDetailHousingType[]
  readonly currentAnnouncements: readonly HousingComplexDetailAnnouncement[]
  /** 공고마다 이 건물에서 모집하는 집. 집마다 금액이 다른 매입임대에만 있다. */
  readonly currentHomes?: readonly ComplexCurrentHomes[]
}

interface ChosenTarget {
  readonly announcementId: string
  /** null이면 고르지 않았다. */
  readonly target: string | null
}

export interface HousingComplexDetailPanelProps {
  readonly returnToMyPage?: boolean
  readonly detail: HousingComplexDetailData
  readonly onClose: () => void
  readonly backButton?: ReactNode
  /** 공고 상세에서 고르고 온 신청 대상. 그 공고의 집은 같은 대상의 금액으로 보인다. */
  readonly chosenTarget?: ChosenTarget | null
  readonly onOpenAnnouncement?: (announcementId: string) => void
  readonly streetView?: StreetViewController
  readonly onEscape?: () => void
  /** 한 화면을 다 쓰는 모바일에서 지도로 돌아가 위치를 볼 때 */
  readonly onShowMap?: () => void
}

/** 모집 중이면 공고를, 이어서 주택형 금액과 단지 정보를 보인다. 아래에는 지금 할 수 있는 행동을 둔다. */
export function HousingComplexDetailPanel({
  returnToMyPage,
  detail,
  onClose,
  onOpenAnnouncement,
  backButton,
  streetView,
  onEscape,
  onShowMap,
  chosenTarget = null,
}: HousingComplexDetailPanelProps) {
  const scrollAnalytics = useDetailScrollAnalytics('COMPLEX', detail.complexId)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const scrollRef = useRef<HTMLDivElement>(null)
  const titleId = `complex-detail-title-${detail.complexId}`
  const { name, alias } = splitComplexName(detail.name)
  const recruitment = complexRecruitment(detail.currentAnnouncements)
  const address = detail.roadAddress || detail.regionName
  const photos = detail.images.filter((url) => toHttpUrl(url) !== null)
  const firstAnnouncement = detail.currentAnnouncements[0]

  useEffect(() => {
    if (scrollRef.current) scrollRef.current.scrollTop = 0
    headingRef.current?.focus({ preventScroll: true })
  }, [detail.complexId])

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
    <aside className={panelStyles.panel} aria-label={`${detail.name} 단지 상세 정보`} onKeyDown={handlePanelKeyDown}>
      <DetailPanelHeader
        agencyCode={detail.agencyCode ?? null}
        context={[detail.rentalTypeLabel, agencyLabelBesideLogo(detail.agencyCode, detail.agencyName)].filter(Boolean).join(' · ')}
        badges={<AnnouncementStatusBadge label={recruitment.label} tone={recruitment.tone} countdown={null} />}
        titleId={titleId} title={name} alias={alias} address={address ? shortRegionName(address) : null}
        headingRef={headingRef} backButton={backButton}
        actions={<>
          <BookmarkButton type="COMPLEX" targetId={detail.complexId} name={detail.name} iconOnly size="md" />
          <DetailCloseButton label="단지 상세 닫기" onClose={onClose} returnToMyPage={returnToMyPage} />
        </>} />

      <div ref={scrollRef} className={panelStyles.scroll} {...scrollAnalytics} role="region"
        aria-label={`${detail.name} 단지 상세 내용`} tabIndex={0}>
        {photos.length > 0 && <section className={styles.photos} aria-label="단지 사진">
          {photos.map((url, index) => (
            <img key={`${url}-${index}`} src={url} loading={index === 0 ? 'eager' : 'lazy'}
              alt={`${detail.name} 단지 사진${photos.length > 1 ? ` ${index + 1}` : ''}`} />
          ))}
        </section>}
        {detail.currentAnnouncements.length > 0 && <section className={styles.announcements} aria-label="모집 공고">
          {detail.currentAnnouncements.map((announcement) => (
            <AnnouncementRow key={announcement.announcementId} announcement={announcement} onOpen={onOpenAnnouncement} />
          ))}
        </section>}
        <RecruitedHomes detail={detail} chosenTarget={chosenTarget} />
        <HousingAmounts complexId={detail.complexId} complexName={detail.name} housingTypes={detail.housingTypes} rentalTypeLabel={detail.rentalTypeLabel} pastOnly={showsPastAmounts(detail)}
          recruitsHomes={(detail.currentHomes ?? []).length > 0} asksBudget={!hasCalculableHome(detail)} />
        <MaintenanceFees housingTypes={detail.housingTypes} />
        <ComplexFacts detail={detail} />
        {onShowMap && address && <ActionRow description={shortRegionName(address)} onClick={onShowMap}>지도에서 보기</ActionRow>}
        <DetailFeedbackLink target={{ resource: 'COMPLEX', id: Number(detail.complexId), name: detail.name }} />
      </div>

      <footer className={`${panelStyles.actions} ${styles.actions}`}>
        {firstAnnouncement && onOpenAnnouncement && <Button size="lg" onClick={() => onOpenAnnouncement(firstAnnouncement.announcementId)}>모집 공고 보기</Button>}
        <NotificationInterestButton target={{ type: 'COMPLEX', id: detail.complexId, name: detail.name }}
          source="COMPLEX_DETAIL" appearance={firstAnnouncement && onOpenAnnouncement ? 'secondary' : 'primary'} />
        {streetView && <StreetViewEntry controller={streetView} name={detail.name} appearance="action" />}
      </footer>
    </aside>
  )
}

function AnnouncementRow({ announcement, onOpen }: {
  announcement: HousingComplexDetailAnnouncement
  onOpen?: (announcementId: string) => void
}) {
  const headline = applicationHeadline({ ...announcement, schedules: [] })
  const title = announcement.title ? readableAnnouncementTitle(announcement.title) : '제목 확인 필요'
  return (
    <button type="button" className={styles.announcement} data-status={announcement.applicationStatus ?? undefined}
      data-detail-return-focus={`announcement:${announcement.announcementId}`} disabled={!onOpen}
      aria-label={`${headline.title}, ${title} 공고 보기`}
      onClick={() => onOpen?.(announcement.announcementId)}>
      <span className={styles.announcementText}>
        <span className={styles.headline}>{headline.title}</span>
        <span className={styles.announcementTitle}>{title}{announcement.publicationTypeLabel === '정정공고' && <> <CorrectionBadge /></>}</span>
        {announcement.supplyConfirmed === false && <span className={styles.announcementTitle}>이번 공고 임대 조건 확인 중</span>}
      </span>
      {headline.countdown && <strong className={styles.countdown} aria-label={headline.countdown.accessible}>{headline.countdown.visible}</strong>}
      <Icon name="right" size={20} className={styles.arrow} />
    </button>
  )
}

function hasCalculableHome({ currentHomes }: HousingComplexDetailData) {
  return (currentHomes ?? []).some(({ homes }) => homes.some(({ leases }) => leases.some(isCalculable)))
}

/** 이번 공고가 이 건물에서 모집하는 집. 공고가 여럿이면 공고마다 나눠 보인다. */
function RecruitedHomes({ detail, chosenTarget }: { detail: HousingComplexDetailData, chosenTarget: ChosenTarget | null }) {
  const current = detail.currentHomes ?? []
  if (current.length === 0) return null
  return <section className={tableStyles.section}>
    <h3>공급 호수</h3>
    {hasCalculableHome(detail) && <MonthlyCostBar paysRent />}
    {current.map(({ announcementId, groups, homes }) => {
      const title = detail.currentAnnouncements.find((announcement) => announcement.announcementId === announcementId)?.title
      const name = title ? readableAnnouncementTitle(title) : '모집 공고'
      const chosen = chosenTarget?.announcementId === announcementId && chosenTarget.target !== null
        && homes.every(({ leases }) => leases.some(({ target }) => target === chosenTarget.target)) ? chosenTarget.target : null
      const varies = homes.some(({ leases }) => (['deposit', 'monthlyRent'] as const).some((field) => new Set(leases.map((lease) => lease[field])).size > 1))
      const unitNote = recruitmentUnitNote(groups.map((group) => group.name))
      const notes = [groups.length === 1 && (groups[0].waitlistCount === null ? '모집 규모는 공고문에서 확인' : `예비입주자 ${groups[0].waitlistCount.toLocaleString('ko-KR')}명`),
        varies && (chosen === null ? '신청 대상별 최저 금액' : `${chosen} 기준`)].filter(Boolean).join(' · ')
      return <div key={announcementId}>
        {current.length > 1 && <h4 className={styles.homesTitle}>{name}</h4>}
        {(unitNote || notes) && <p className={tableStyles.note}>{unitNote}{unitNote && notes && <br />}{notes}</p>}
        <HomeAmountTable caption={`${current.length > 1 ? `${name} ` : ''}호수별 임대 조건`}
          targetSettled={chosen !== null} homes={homes.map((home) => ({ key: homeName(home), home, leases: chosen === null ? home.leases : home.leases.filter(({ target }) => target === chosen) }))} />
        <HomeLeaseDisclosure buildingName={current.length > 1 ? name : detail.name} homes={homes} chosen={chosen} />
      </div>
    })}
  </section>
}

/** 이전 임대 조건이 많으면 이만큼만 먼저 보인다. 이번 모집과 단지 정보가 멀어지지 않게 한다. */
const PAST_ROWS = 5

function HousingAmounts({ complexId, complexName, housingTypes, rentalTypeLabel, pastOnly, recruitsHomes, asksBudget }: {
  complexId: string
  complexName: string
  housingTypes: readonly HousingComplexDetailHousingType[]
  rentalTypeLabel: string | null
  /** 모집 중이지만 이번 공고의 금액이 하나도 없는지 */
  pastOnly: boolean
  /** 이번에 모집하는 집을 위에 따로 보였는지. 여기 금액은 모두 이전 임대 조건이다. */
  recruitsHomes: boolean
  /** 월 부담을 계산하는 줄을 여기에 둘지. 위의 공급 호수에 이미 두었으면 되풀이하지 않는다. */
  asksBudget: boolean
}) {
  const known = housingTypes.some((type) => amountConditions(type).some(({ deposit, monthlyRent }) => deposit !== null || monthlyRent !== null))
  const showsRent = known && hasMonthlyRent(rentalTypeLabel)
  // 이번에 모집하는 주택형을 먼저 보이고, 이번 공고의 금액이 없는 주택형은 이전 임대 조건으로 따로 묶는다.
  // 공고가 대표 면적만 적고 세부 타입은 추첨하기도 해서, 모집에서 빠졌다고 말할 수 없다.
  const recruiting = housingTypes.filter((type) => type.currentSupplyConditions.length > 0)
  const recruitingSome = recruiting.length > 0
  const separatesPast = recruitingSome || ((pastOnly || recruitsHomes) && known)
  const others = separatesPast ? housingTypes.filter((type) => type.currentSupplyConditions.length === 0) : []
  const [showsAllPast, setShowsAllPast] = useState(false)
  const shownPast = showsAllPast || others.length <= PAST_ROWS + 1 ? others : others.slice(0, PAST_ROWS)
  const recruitingAreas = new Set(recruiting.map(({ exclusiveArea }) => exclusiveArea).filter((area) => area !== null))
  const sharesArea = others.some(({ exclusiveArea }) => exclusiveArea !== null && recruitingAreas.has(exclusiveArea))
  const lowestOnly = housingTypes.some(variesByTarget)
  const explainable = housingTypes.filter(hasMoreToTell)
  const source = basicConditionSource(housingTypes)
  const rows = recruitingSome ? recruiting : housingTypes
  const [rechecked, setRechecked] = useState(false)
  const floorPlans = useFloorPlans({ complexId, complexName, housingTypes: separatesPast ? [...recruiting, ...others] : housingTypes })
  if (housingTypes.length === 0) return floorPlans.open
    ? <div><ActionRow onClick={floorPlans.open}>평면도 보기</ActionRow>{floorPlans.viewer}</div> : null
  return (
    <section className={tableStyles.section}>
      <div className={tableStyles.heading}>
        <h3>주택형</h3>
        {floorPlans.open && <FloorPlanButton placement="heading" autoFocus={rechecked} onOpen={floorPlans.open} />}
      </div>
      {asksBudget && housingTypes.some((type) => leaseAmounts(amountConditions(type), showsRent).some(isCalculable)) && <MonthlyCostBar paysRent={showsRent} />}
      <table className={tableStyles.table}>
        <caption className={tableStyles.visuallyHidden}>주택형별 임대 조건</caption>
        <thead><tr><th scope="col">전용면적</th>{known && <th scope="col">보증금</th>}{showsRent && <th scope="col">월세</th>}</tr></thead>
        {(!separatesPast || recruitingSome) && <tbody className={styles.rows}>
          {rows.map((type) => <AmountRow key={type.housingTypeId} type={type} known={known} showsRent={showsRent} floorPlans={floorPlans.ofType(type.housingTypeId)} />)}
        </tbody>}
        {others.length > 0 && <tbody className={styles.rows} data-past>
          <tr><th scope="rowgroup" colSpan={1 + Number(known) + Number(showsRent)} className={styles.past}>
            <strong>이전 임대 조건</strong>
            <span>{recruitingSome ? '이번 공고에 임대 조건이 없는 주택형이에요.' : recruitsHomes ? '이번 공급 호수의 임대 조건과 달라요.' : '이번 임대 조건은 공고문에서 확인해 주세요.'}{sharesArea && ' 같은 면적의 주택형은 공고문에서 구분되지 않을 수 있어요.'}</span>
          </th></tr>
          {shownPast.map((type) => <AmountRow key={type.housingTypeId} type={type} known={known} showsRent={showsRent} floorPlans={floorPlans.ofType(type.housingTypeId)} />)}
          {shownPast.length < others.length && <tr><td colSpan={1 + Number(known) + Number(showsRent)} className={tableStyles.moreCell}>
            <button type="button" className={tableStyles.more} onClick={() => setShowsAllPast(true)}>
              이전 임대 조건 {others.length - shownPast.length}개 더 보기<Icon name="down" size={16} />
            </button>
          </td></tr>}
        </tbody>}
      </table>
      {!known && <p className={tableStyles.note}>확인된 임대 조건이 없어요.</p>}
      {lowestOnly && <p className={tableStyles.note}>신청 대상별 최저 금액</p>}
      {recruitingSome && known && <p className={tableStyles.note}>공급 주택형은 이번 공고 기준</p>}
      {source && <p className={tableStyles.note}>
        {separatesPast && '이전 임대 조건은 '}
        {source.url ? <a href={source.url} target="_blank" rel="noopener noreferrer">{source.label}</a> : source.label} 기준이에요. 공고에 따라 달라질 수 있어요.
      </p>}
      {explainable.length > 0 && <AmountDisclosure label={lowestOnly ? '대상별 임대 조건·주택형 정보' : '주택형 정보'} accessibleLabel={lowestOnly ? '대상별 임대 조건·주택형 정보' : '주택형 정보'}>
        {explainable.map((type) => <HousingTypeDetail key={type.housingTypeId} housingType={type} showsRent={showsRent} />)}
      </AmountDisclosure>}
      {floorPlans.retry && <p className={tableStyles.note} aria-live="polite">
        {floorPlans.retrying ? '평면도 확인 중' : '평면도 제공 여부를 확인하지 못했어요.'}{' '}
        <button type="button" className={styles.retry} onClick={() => { setRechecked(true); floorPlans.retry?.() }}>다시 확인</button>
      </p>}
      {floorPlans.viewer}
    </section>
  )
}

function AmountRow({ type, known, showsRent, floorPlans }: {
  type: HousingComplexDetailHousingType
  known: boolean
  showsRent: boolean
  floorPlans?: HousingTypeFloorPlans
}) {
  const conditions = amountConditions(type)
  return (
    <>
      <tr className={tableStyles.row}>
        <th scope="row"><HousingAreaLabel area={type.exclusiveArea} type={type.name || MISSING_DATA_LABEL} floorPlans={floorPlans} /></th>
        {known && <td><AmountCell kind="deposit" values={conditions.map((condition) => condition.deposit)} /></td>}
        {showsRent && <td><AmountCell kind="rent" values={conditions.map((condition) => condition.monthlyRent)} /></td>}
      </tr>
      <MonthlyCostRow name={type.name || MISSING_DATA_LABEL} columns={1 + Number(known) + Number(showsRent)}
        leases={leaseAmounts(conditions.map((condition) => ({ ...condition, target: 'target' in condition && condition.target !== EVERY_TARGET ? condition.target : null })), showsRent)} />
    </>
  )
}

function HousingTypeDetail({ housingType, showsRent }: { housingType: HousingComplexDetailHousingType, showsRent: boolean }) {
  const area = housingType.exclusiveArea === null ? null : formatHousingArea(housingType.exclusiveArea)
  return (
    <article className={tableStyles.housingType}>
      <h4>{[area, typeNameBesideArea(housingType.name ?? '', housingType.exclusiveArea)].filter(Boolean).join(' ') || MISSING_DATA_LABEL}</h4>
      <p>{housingTypeFacts(housingType).join(' · ')}</p>
      {housingType.currentSupplyConditions.length > 0 && <TargetAmounts showsRent={showsRent}
        targets={distinctConditions(housingType.currentSupplyConditions).map((condition, index) => ({
          key: `${condition.target ?? 'unknown'}-${index}`, name: condition.target || MISSING_DATA_LABEL,
          deposit: condition.deposit, monthlyRent: condition.monthlyRent,
          note: condition.convertibleDeposit !== null && `전환 가능 보증금 ${formatHousingMoneyReadable(condition.convertibleDeposit)}`,
        }))} />}
    </article>
  )
}

/** 모르는 항목은 빈칸으로 남기지 않고 뺀다. */
function ComplexFacts({ detail }: { detail: HousingComplexDetailData }) {
  const households = detail.totalHouseholdCount
  const facts = [
    ['총 세대수', households === null ? null : `${households.toLocaleString('ko-KR')}세대`],
    ['준공', formatYearMonth(detail.completionDate)],
    ['주차', parkingLabel(detail.totalParkingCount, households)],
    ['난방', detail.heatingTypeLabel],
    ['구조', [detail.buildingTypeLabel, detail.corridorTypeLabel].filter(Boolean).join(' · ')],
    ['엘리베이터', detail.hasElevator === null ? null : detail.hasElevator ? '있음' : '없음'],
    ['최근 1년 퇴거', detail.moveOutCountLastYear === null ? null : `${detail.moveOutCountLastYear.toLocaleString('ko-KR')}세대`],
  ].filter((fact): fact is [string, string] => Boolean(fact[1]))
  if (facts.length === 0) return null
  return (
    <section className={tableStyles.section}>
      <h3>{detail.rentalTypeLabel === '매입임대' ? '건물 정보' : '단지 정보'}</h3>
      <dl className={styles.facts}>
        {facts.map(([term, value]) => <div key={term}><dt>{term}</dt><dd>{value}</dd></div>)}
      </dl>
    </section>
  )
}

/**
 * 현재 공급 조건이 있으면 그 공고 금액이 지금 금액이다. 기본 임대조건은 같은 공고에서 온 중복이거나 그 전의 기준값이라
 * 현재 공급이 없는 주택형에서만 보인다. 목록·지도의 금액 범위와 금액 필터도 서버에서 같은 기준을 쓴다.
 */
function amountConditions(housingType: HousingComplexDetailHousingType) {
  if (housingType.currentSupplyConditions.length > 0) return housingType.currentSupplyConditions
  return housingType.basicRentalCondition ? [housingType.basicRentalCondition] : []
}

/** 공고 두 건이 같은 대상에 같은 금액을 내면 한 번만 보인다. */
function distinctConditions(conditions: readonly HousingComplexDetailSupplyCondition[]) {
  const key = ({ target, deposit, monthlyRent, convertibleDeposit }: HousingComplexDetailSupplyCondition) =>
    JSON.stringify([target, deposit, monthlyRent, convertibleDeposit])
  return conditions.filter((condition, index) => conditions.findIndex((other) => key(other) === key(condition)) === index)
}

function variesByTarget(housingType: HousingComplexDetailHousingType) {
  const conditions = housingType.currentSupplyConditions
  return new Set(conditions.map(({ deposit }) => deposit)).size > 1 || new Set(conditions.map(({ monthlyRent }) => monthlyRent)).size > 1
}

function hasMoreToTell(housingType: HousingComplexDetailHousingType) {
  return housingType.currentSupplyConditions.length > 0 || housingTypeFacts(housingType).length > 0
}

function housingTypeFacts(housingType: HousingComplexDetailHousingType) {
  return [
    housingType.supplyArea !== null && `공급면적 ${formatHousingArea(housingType.supplyArea)}`,
    housingType.isDuplex && '복층',
  ].filter((fact): fact is string => Boolean(fact))
}

/** 기본 임대조건을 어디서 언제 가져왔는지. 여러 날짜면 가장 최근 것을 보인다. */
function basicConditionSource(housingTypes: readonly HousingComplexDetailHousingType[]) {
  const latest = housingTypes
    .filter((type) => type.currentSupplyConditions.length === 0)
    .map((type) => type.basicRentalCondition)
    .filter((condition): condition is ComplexBasicRentalCondition => condition !== null)
    .sort((left, right) => (right.collectedAt ?? '').localeCompare(left.collectedAt ?? ''))[0]
  if (!latest) return null
  // PDF 보정이 공고 값으로 바꾼 조건은 출처가 공고문이고 날짜는 공고일이다.
  const name = latest.source === 'MYHOME' ? '마이홈포털' : latest.source === 'ANNOUNCEMENT' ? '공고문' : latest.source
  const date = formatRentalConditionDate(latest.collectedAt)
  const label = [name, date].filter(Boolean).join(', ')
  return label ? { label, url: toHttpUrl(latest.sourceUrl) } : null
}

function parkingLabel(parking: number | null, households: number | null) {
  // 원천은 주차 대수를 모를 때 0을 준다. 천 세대가 넘는 단지도 0대로 온다.
  if (!parking) return null
  const total = `${parking.toLocaleString('ko-KR')}대`
  // 세대당 5대가 넘으면 세대수나 주차 대수 한쪽이 다른 범위를 센 값이라 비율을 보이지 않는다.
  const ratio = households ? parking / households : null
  return ratio !== null && ratio <= 5 ? `${total} (세대당 ${ratio.toFixed(1)}대)` : total
}

/** '1111-11-11'이나 '9999-12-31'처럼 빈칸을 채우려고 넣은 날짜는 모르는 값이다. 첫 공공 아파트는 1960년대에 지었고, 짓는 중인 집도 10년 안에는 준공한다. */
function formatYearMonth(value: string | null) {
  const match = /^(\d{4})-(\d{2})/.exec(value ?? '')
  const year = Number(match?.[1])
  return match && year >= 1960 && year <= new Date().getFullYear() + 10 && `${match[1]}년 ${Number(match[2])}월`
}

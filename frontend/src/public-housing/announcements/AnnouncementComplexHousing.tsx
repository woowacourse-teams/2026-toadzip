import { useId, useState } from 'react'
import { AmountCell } from '../detail/AmountCell'
import { HomeAmountTable, HomeLeaseDisclosure } from '../detail/HomeAmounts'
import { AmountDisclosure, HousingAreaLabel, TargetAmounts } from '../detail/HousingAmountTable'
import tableStyles from '../detail/HousingAmountTable.module.css'
import type { AnnouncementHome, AnnouncementSupplyTarget, SharedTargetCount } from '../../housing/publicHousing.ts'
import type { HousingAnnouncementSupplyComplexGroup, HousingAnnouncementSupplyUnit } from './announcementDetailPresentation.ts'
import { formatHousingArea as formatArea } from '../../housing/housingArea'
import { withJosa } from '../../user/conditions/conditionFormat'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { districtOfAddress, shortRegionName } from '../../housing/regionLabel'
import { hasMonthlyRent, rentalTypeDescription } from '../../housing/rentalTypeLabel'
import { recruitmentUnitNote } from '../../housing/recruitedHome'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import type { HousingAnnouncementDetailSupplyRow } from './HousingAnnouncementDetailPanel.tsx'
import { anyCaseQualifies, conditionClauses, incomeRatioBasis, incomeSuffix } from './applicationCondition'
import { complexRecruitmentCount, recruitmentCount, recruitsOnlyWaitlist, type RecruitmentCount } from './recruitmentCount'
import { supplyCountLabel } from './supplyCountLabel'
import { EVERY_TARGET, hasUnknownTarget, hasUnreadTargets, sharedCondition } from './supplyEligibility'
import styles from './AnnouncementComplexHousing.module.css'

interface AnnouncementComplexHousingProps {
  readonly groups: readonly HousingAnnouncementSupplyComplexGroup[]
  readonly rentalTypeLabel: string
  /** 예비입주자만 모집하는 공고. 모집수가 곧 예비입주자 수라 '세대' 대신 '명'으로 센다. */
  readonly waitlistOnly?: boolean
  /** false면 공고문 확인 전이라 공급정보가 없다. 단지·주택형 대신 확인 중 안내를 보인다. */
  readonly supplyConfirmed?: boolean
  /** 공고에 연결된 단지 수. 공고문 확인 전에는 주택형이 없어 이 수만 보인다. */
  readonly linkedComplexCount: number
  /** 고른 신청 대상. null이면 전체 */
  readonly target: string | null
  readonly onTargetChange: (target: string | null) => void
  /** 고른 시·군·구. null이면 전체 */
  readonly district: string | null
  readonly onDistrictChange: (district: string | null, complexIds: readonly string[] | null) => void
  /** 단지가 많은 공고에서 지역을 고르지 않고 모든 단지를 펼쳤는지 */
  readonly showsAll: boolean
  readonly onShowAll: () => void
  /** 순위마다 접수일이 다른 공고 */
  readonly ranked?: boolean
  /** 공고문을 바로 여는 버튼. 열 파일이 없으면 두지 않는다. */
  readonly onOpenDocument?: () => void
  readonly onComplexHover?: (complexId: string | null) => void
  readonly onOpenComplex?: (complexId: string) => void
}

/** 단지마다 주택형 금액을(매입임대는 건물마다 집별 금액을) 바로 보이고, 신청 대상을 고르면 모든 단지의 금액을 그 대상 기준으로 바꾼다. */
export function AnnouncementComplexHousing({ groups, rentalTypeLabel, waitlistOnly = false, supplyConfirmed = true, linkedComplexCount,
  target, onTargetChange, district: districtChoice, onDistrictChange, showsAll, onShowAll, ranked = false, onOpenDocument, onComplexHover, onOpenComplex }: AnnouncementComplexHousingProps) {
  // 단지 대부분의 신청 대상을 읽지 못했으면, 읽은 몇 곳의 대상이 공고 전체의 대상처럼 보이지 않게 고르기를 두지 않는다.
  const targetsUnread = hasUnreadTargets(groups)
  const targetNames = targetsUnread ? [] : distinctTargetNames(groups)
  const chosen = targetNames.length > 1 && target !== null && targetNames.includes(target) ? target : null
  const picked = groups.map((group) => {
    const rows = pickRows(group, chosen)
    return { group, rows, uncertain: chosen !== null && (rows.length > 0
      ? rows.every(({ targets }) => targets.every(hasUnknownTarget))
      : recruitsSiblingTarget(group, chosen)) }
  })
  // 모집하지 않는 단지도 자리를 옮기지 않는다. 대상을 바꿔 가며 같은 자리의 금액을 비교할 수 있어야 한다.
  // 고른 대상을 모집하는지 공고에서 읽지 못한 단지만, 모집하는 단지가 묻히지 않게 뒤로 보내 접어 둔다.
  const uncertainCount = picked.filter(({ uncertain }) => uncertain).length
  const [uncertainOpenFor, setUncertainOpenFor] = useState<string | null>(null)
  const recruitsHomes = groups.some(isHomeGroup)
  const place = recruitsHomes ? '건물' : '단지'
  // 접어 둔 단지는 지역별 수에도 넣지 않아, 고른 대상과 숫자가 맞게 한다.
  const hidesUncertain = uncertainCount > 0 && uncertainCount < picked.length && uncertainOpenFor !== chosen
  const countedGroups = (hidesUncertain ? picked.filter(({ uncertain }) => !uncertain) : picked).map(({ group }) => group)
  // 대상을 바꿔도 고른 지역이 말없이 풀리지 않게, 지역은 공고의 모든 단지로 정하고 수만 지금 보이는 단지로 센다.
  const districts = listSections(groups).map((section) => ({ ...section, count: countedGroups.filter((group) => districtName(group) === section.name).length }))
  const district = districts.some(({ name }) => name === districtChoice) ? districtChoice : null
  const nearby = picked.filter(({ group }) => district === null || districtName(group) === district)
  const certain = nearby.filter(({ uncertain }) => !uncertain)
  const uncertain = nearby.filter((card) => card.uncertain)
  const showsUncertain = uncertain.length > 0 && !hidesUncertain
  const cards = showsUncertain ? [...certain, ...uncertain] : certain
  const recruitingCount = picked.filter(({ rows, uncertain }) => rows.length > 0 && !uncertain).length

  if (groups.length === 0) {
    const pending = !supplyConfirmed
    return <section className={tableStyles.section}>
      <h3>단지·주택형</h3>
      <div className={styles.unconfirmed}>
        <strong>{pending ? '금액을 정리하고 있어요' : '단지와 금액은 공고문에서 확인해 주세요'}</strong>
        {pending && <p>{linkedComplexCount > 0 && `단지 ${linkedComplexCount.toLocaleString('ko-KR')}곳을 모집해요. `}정리되기 전에는 공고문에서 금액을 볼 수 있어요.</p>}
      </div>
    </section>
  }

  const showsCount = groups.some((group) => group.rows.some((row) => row.sharedRecruitment || recruitmentCount(row, row.targets) !== null))
  const showsRent = hasMonthlyRent(rentalTypeLabel)
  const typeDescription = rentalTypeDescription(rentalTypeLabel)
  const commonCondition = sharedCondition(groups)
  const lowestOnly = cards.some(({ rows }) => rows.some(({ targets }) => variesByTarget(targets)))
  const truncated = cards.some(({ rows }) => rows.some(({ targets }) => targets.some(({ deposit }) => (deposit ?? 0) >= 10_000 && deposit! % 10_000 !== 0)))
  const countsWaitlist = showsCount && cards.some(({ rows }) => rows.some(({ row }) => waitlistOnly || recruitsOnlyWaitlist([row])))
  const waitsForHome = groups.some(({ unit }) => unit?.waitlistOnly)
  const mixesTargets = cards.some(({ rows }) => rows.some(({ row, targets }) => row.sharedRecruitment || recruitmentCount(row, targets)?.shared))
  // 표를 읽기 전에 누구의 금액인지 알 수 있게, 대상을 고를 수 있으면 그 자리에 적는다.
  const explainsLowest = lowestOnly && chosen === null && targetNames.length > 1
  const units = districts.flatMap(({ unit }) => unit ? [unit.name] : [])
  const unitNote = units.length > 1 ? "집 하나가 아니라 '신청할 곳' 하나를 골라 신청해요." : recruitmentUnitNote(units)
  const notes = [countsWaitlist && '예비는 빈집이 나면 순번대로 입주해요.', !showsCount && !recruitsHomes && '모집 수는 공고문에서 확인해 주세요.', waitsForHome && '예비입주자는 빈집이 나면 순번대로 입주해요.', mixesTargets && "'공통'은 다른 신청 대상이나 주택형과 합쳐서 뽑는 수예요.", lowestOnly && !explainsLowest && LOWEST_NOTE, truncated && '보증금은 만원 아래를 뺐어요.'].filter(Boolean).join(' ')
  function chooseDistrict(name: string | null) {
    onDistrictChange(name, name === null ? null : countedGroups.flatMap((group) => districtName(group) === name && group.complexId !== null ? [group.complexId] : []))
  }
  const pools = new Map<number, Set<string>>()
  for (const group of groups) for (const { sharedRecruitment } of group.rows) {
    if (sharedRecruitment) pools.set(sharedRecruitment.id, (pools.get(sharedRecruitment.id) ?? new Set()).add(group.key))
  }
  // 여러 단지를 묶어 뽑는 수는 단지마다 몇 명인지 정해지지 않아 단지 수로 보이지 않는다.
  const spansComplexes = (group: HousingAnnouncementSupplyComplexGroup) =>
    group.rows.some(({ sharedRecruitment }) => sharedRecruitment != null && pools.get(sharedRecruitment.id)!.size > 1)
  // 단지가 많으면 몇 곳만 먼저 보여, 아래의 내 조건 비교와 신청 방법까지 멀지 않게 한다.
  const ordered = byDistrict(certain, districts).flatMap((group) => group.cards)
  const previews = districts.length > 0 && district === null && !showsAll && ordered.length > PREVIEW_COUNT
  const complexCards = (shown: typeof picked, total = shown) => byDistrict(shown, districts).map(({ name, unit, cards: inDistrict }) => (
    <div key={name ?? 'all'}>
      {name !== null && <h4 className={styles.district}>{name} <small>{unit ? unitSummary(unit) : `${total.filter(({ group }) => districtName(group) === name).length}곳`}</small></h4>}
      <ul className={styles.cards} aria-label={name === null ? `모집 ${place}` : `${name} 모집 ${place}`}>
        {inDistrict.map(({ group, rows, uncertain: unread }) => (
          <ComplexCard key={group.key} group={group} rows={rows} uncertain={unread} chosen={chosen} waitlistOnly={waitlistOnly}
            count={spansComplexes(group) ? null : complexRecruitmentCount(rows, group.rows)}
            showsCount={showsCount} showsRent={showsRent} commonCondition={commonCondition} onOpenComplex={onOpenComplex} onHover={onComplexHover} />
        ))}
      </ul>
    </div>
  ))
  return (
    <section className={tableStyles.section}>
        <h3>{recruitsHomes ? '모집하는 집' : '단지·주택형'}</h3>
        {typeDescription && <p className={tableStyles.note}>{typeDescription}</p>}
        {unitNote && <p className={tableStyles.note}>{unitNote}</p>}
        {targetsUnread && commonCondition === null && <div className={styles.targets}>
          <h4>신청 대상</h4>
          <p className={tableStyles.note}>누가 신청할 수 있는지는 아직 정리하지 못했어요. {ranked && '순위마다 접수일이 다르니 '}신청하기 전에 공고문에서 {ranked ? '자격과 순위 기준을' : '자격을'} 확인해 주세요.</p>
          {onOpenDocument && <Button size="sm" variant="secondary" className={styles.document} onClick={onOpenDocument}>공고문에서 자격 확인하기</Button>}
        </div>}
        {targetNames.length > 1 && <TargetChips rentalTypeLabel={rentalTypeLabel} names={targetNames} chosen={chosen} onChoose={onTargetChange}
          note={chosen !== null && picked.length > 1 ? uncertainCount > 0
            ? `${place} ${picked.length}곳 중 ${recruitingCount}곳은 모집이 확인됐어요. ${uncertainCount}곳은 모집 대상을 공고문에서 확인해 주세요.`
            : `${place} ${picked.length}곳 중 ${recruitingCount}곳에서 모집해요.` : explainsLowest ? LOWEST_NOTE : null}
          condition={commonCondition === null && chosen !== null ? targetCondition(groups, chosen) : null} explains={commonCondition === null && targetNames.some((name) => targetCondition(groups, name) !== null)}
          unread={chosen !== null && lacksCondition(groups, chosen)} onOpenDocument={onOpenDocument} />}
        {commonCondition && <Eligibility title="신청 자격" condition={commonCondition} rentalTypeLabel={rentalTypeLabel} onOpenDocument={onOpenDocument} />}
        {districts.length > 1 && <label className={styles.districtPicker}>
          <span>{districts.some(({ unit }) => unit) ? '신청할 곳' : '지역'}</span>
          <select value={district ?? ''} onChange={(event) => chooseDistrict(event.currentTarget.value || null)}>
            <option value="">전체{districts.some(({ unit }) => unit) ? ` ${districts.length}곳` : ` ${countedGroups.length}곳`}</option>
            {districts.filter(({ name, count }) => count > 0 || name === district).map(({ name, count, unit }) => <option key={name} value={name}>{name}{unit ? ` · 집 ${unit.homeCount}채` : ` ${count}곳`}</option>)}
          </select>
          <Icon name="down" size={18} />
        </label>}
        {complexCards(previews ? ordered.slice(0, PREVIEW_COUNT) : certain, certain)}
        {previews && <Button size="lg" variant="secondary" className={styles.showAll} onClick={onShowAll}>{place} {ordered.length.toLocaleString('ko-KR')}곳 모두 보기</Button>}
        {nearby.length > 0 && cards.length === 0 && <p className={tableStyles.note}>{district}에는 {chosen} 대상 모집이 확인된 {place}{recruitsHomes ? '이' : '가'} 없어요</p>}
        {uncertain.length > 0 && uncertainCount < picked.length && <button type="button" className={tableStyles.more} aria-expanded={showsUncertain}
          onClick={() => setUncertainOpenFor(showsUncertain ? null : chosen)}>
          {showsUncertain ? `대상을 확인해야 하는 ${place} 접기` : `대상을 확인해야 하는 ${place} ${uncertain.length}곳 보기`}<Icon name="down" size={16} />
        </button>}
        {showsUncertain && complexCards(uncertain)}
        {notes && <p className={tableStyles.note}>{notes}</p>}
    </section>
  )
}

const LOWEST_NOTE = '신청 대상별 금액 중 가장 낮은 금액이에요.'
/** 이보다 단지가 많으면 내가 살 지역을 찾기 어려워 시·군·구로 묶는다. */
const LONG_LIST = 10
/** 단지가 많은 공고에서 먼저 보이는 단지 수 */
const PREVIEW_COUNT = 5
const UNKNOWN_DISTRICT = '지역 확인 필요'

/** 목록을 나누는 이름. 건물 여러 곳을 묶어 신청받는 공고는 그 묶음, 아니면 시·군·구다. */
function districtName(group: HousingAnnouncementSupplyComplexGroup) {
  return group.unit?.name ?? districtOfAddress(group.address) ?? UNKNOWN_DISTRICT
}

interface ListSection {
  readonly name: string
  readonly unit?: HousingAnnouncementSupplyUnit
}

/** 신청 단위가 있으면 공고 순서대로 그 단위, 없으면 단지가 많은 공고의 시·군·구를 가나다순으로. 묶을 필요가 없으면 비어 있다. */
function listSections(groups: readonly HousingAnnouncementSupplyComplexGroup[]): readonly ListSection[] {
  const units = new Map(groups.flatMap(({ unit }) => unit ? [[unit.name, unit] as const] : []))
  if (units.size > 0) return [...units.values()].map((unit) => ({ name: unit.name, unit }))
  if (groups.length <= LONG_LIST) return []
  const counts = new Map<string, number>()
  for (const group of groups) counts.set(districtName(group), (counts.get(districtName(group)) ?? 0) + 1)
  if (counts.size < 2) return []
  return [...counts.keys()].map((name) => ({ name })).sort((left, right) =>
    Number(left.name === UNKNOWN_DISTRICT) - Number(right.name === UNKNOWN_DISTRICT) || left.name.localeCompare(right.name, 'ko'))
}

/** 묶지 않는 공고는 원래 순서 그대로 한 묶음이다. */
function byDistrict<Card extends { readonly group: HousingAnnouncementSupplyComplexGroup }>(cards: readonly Card[], districts: readonly ListSection[]) {
  if (districts.length === 0) return [{ name: null, unit: undefined, cards }]
  return districts.map(({ name, unit }) => ({ name, unit, cards: cards.filter(({ group }) => districtName(group) === name) })).filter((district) => district.cards.length > 0)
}

function unitSummary({ homeCount, recruitmentCount: count, waitlistOnly }: HousingAnnouncementSupplyUnit) {
  return [`집 ${homeCount.toLocaleString('ko-KR')}채`, count === null ? '모집 수는 공고문에서 확인' : supplyCountLabel(count, waitlistOnly)].join(' · ')
}

function isHomeGroup(group: HousingAnnouncementSupplyComplexGroup) {
  return group.rows.some(({ home }) => home !== undefined)
}

function TargetChips({ rentalTypeLabel, names, chosen, note, condition, explains, unread, onOpenDocument, onChoose }: {
  /** 고른 대상의 신청 자격을 어느 주택형에서도 읽지 못했는지 */
  unread: boolean
  onOpenDocument?: () => void
  /** 고른 대상의 신청 자격. 주택형마다 다르거나 읽지 못했으면 null */
  condition: string | null
  /** 고르면 자격을 볼 수 있는 대상이 있는지 */
  explains: boolean
  /** 고른 대상을 모집하는 단지 수. 고르지 않았으면 보이는 금액의 기준 */
  note: string | null
  rentalTypeLabel: string
  names: readonly string[]
  chosen: string | null
  onChoose: (name: string | null) => void
}) {
  const labelId = useId()
  return (
    <div className={styles.targets}>
      <h4 id={labelId}>신청 대상</h4>
      <p className={styles.hint}>{explains ? '고르면 신청 자격과 그 대상의 금액을 볼 수 있어요.' : '고르면 아래 금액이 그 대상 기준으로 바뀌어요.'}</p>
      <div className={styles.chips} role="group" aria-labelledby={labelId}>
        {[null, ...names].map((name) => (
          <button key={name ?? '__all'} type="button" aria-pressed={name === chosen}
            onClick={() => onChoose(name)}>
            {name ?? '전체'}
          </button>
        ))}
      </div>
      <p className={styles.picked} aria-live="polite">{note}</p>
      {explains && chosen !== null && (condition || unread) && <Eligibility title={`${chosen} 신청 자격`} condition={condition} rentalTypeLabel={rentalTypeLabel} onOpenDocument={onOpenDocument} />}
    </div>
  )
}

function ComplexCard({ group, rows, uncertain, count, chosen, waitlistOnly, showsCount, showsRent, commonCondition, onOpenComplex, onHover }: {
  readonly onHover?: (complexId: string | null) => void
  readonly commonCondition: string | null
  readonly group: HousingAnnouncementSupplyComplexGroup
  readonly rows: readonly PickedRow[]
  /** 고른 대상을 모집하는지 공고에서 읽지 못한 단지 */
  readonly uncertain: boolean
  /** 이 단지에서 모집하는 수. 모르면 null */
  readonly count: RecruitmentCount | null
  readonly chosen: string | null
  readonly waitlistOnly: boolean
  readonly showsCount: boolean
  readonly showsRent: boolean
  readonly onOpenComplex?: (complexId: string) => void
}) {
  const unavailable = chosen !== null && rows.length === 0 && !uncertain
  const homes = group.rows.flatMap(({ home }) => home ?? [])
  const canExplain = homes.length === 0 && !unavailable && group.rows.some((row) => visibleTargets(row).length > 0 || row.housingType !== null)
  const waitlistRows = waitlistOnly ? rows.length : rows.filter(({ row }) => recruitsOnlyWaitlist([row])).length
  const countLabel = count?.shared ? '함께 모집' : waitlistRows === 0 ? '모집 세대' : waitlistRows === rows.length ? '예비입주자' : '예비 포함'
  const facts = [group.totalHouseholdCount && `총 ${group.totalHouseholdCount.toLocaleString('ko-KR')}세대`, elevatorLabel(homes)].filter(Boolean)
  const heading = <>
    <span className={styles.countTile} data-unknown={(homes.length === 0 && count === null) || undefined}>
      {homes.length > 0 ? <>
        <b>{homes.length.toLocaleString('ko-KR')}</b>
        <small>모집하는 집</small>
      </> : count === null ? <Icon name="building" size={26} /> : <>
        <b>{count.count.toLocaleString('ko-KR')}</b>
        <small>{countLabel}</small>
      </>}
    </span>
    <span className={styles.complexText}>
      <strong>{group.name}</strong>
      {group.address && <span><Icon name="pin" size={16} />{shortRegionName(group.address)}</span>}
      {facts.length > 0 && <span><Icon name="building" size={16} />{facts.join(' · ')}</span>}
    </span>
  </>

  return <li className={styles.card} data-unavailable={unavailable || undefined}
    onPointerEnter={(event) => { if (event.pointerType === 'mouse') onHover?.(group.complexId) }}
    onPointerLeave={(event) => { if (event.pointerType === 'mouse') onHover?.(null) }}>
    {group.complexId !== null && onOpenComplex
      ? <button type="button" className={styles.complexName} data-detail-return-focus={`complex:${group.complexId}`}
        aria-label={`${group.name} ${homes.length > 0 ? '건물' : '단지'} 상세 보기`} onClick={() => onOpenComplex(group.complexId!)}>
        {heading}<Icon name="right" size={20} className={styles.arrow} />
      </button>
      : <div className={styles.complexName}>{heading}</div>}
    {unavailable && <p className={styles.unavailable}>{chosen} 대상은 모집하지 않아요</p>}
    {uncertain && <p className={styles.unavailable}>{chosen} 대상을 모집하는지는 공고문에서 확인해 주세요</p>}
    {homes.length > 0 && rows.length > 0 && <HomeAmountTable caption={`${group.name} 집별 금액${chosen ? ` (${chosen})` : ''}`}
      homes={rows.flatMap(({ row, targets }) => row.home ? [{ key: row.supplyRowId, home: row.home, amounts: targets }] : [])} />}
    {homes.length > 0 && <HomeLeaseDisclosure buildingName={group.name} homes={homes} chosen={chosen} />}
    {homes.length === 0 && rows.length > 0 && <table className={tableStyles.table}>
      <caption className={tableStyles.visuallyHidden}>{group.name} 주택형별 금액{chosen ? ` (${chosen})` : ''}</caption>
      <thead>
        <tr>
          <th scope="col">전용면적</th>
          {showsCount && <th scope="col">{waitlistOnly ? '예비' : '모집'}</th>}
          <th scope="col">보증금</th>
          {showsRent && <th scope="col">월세</th>}
        </tr>
      </thead>
      <tbody>
        {rows.map(({ row, targets }) => (
          <tr key={row.supplyRowId} className={tableStyles.row}>
            <th scope="row"><HousingAreaLabel area={exclusiveArea(row)} type={housingTypeLabel(row)} /></th>
            {showsCount && <CountCell row={row} targets={chosen === null ? row.targets : targets} waitlistOnly={waitlistOnly} />}
            <td><AmountCell kind="deposit" values={targets.map((target) => target.deposit)} /></td>
            {showsRent && <td><AmountCell kind="rent" values={targets.map((target) => target.monthlyRent)} /></td>}
          </tr>
        ))}
      </tbody>
    </table>}
    {canExplain && <AmountDisclosure label="대상별 금액과 모집 수" accessibleLabel={`${group.name} 대상별 금액과 모집 수`}>
      {group.rows.map((row) => <HousingTypeDetail key={row.supplyRowId} complexName={group.name} row={row} chosen={chosen} waitlistOnly={waitlistOnly} showsRent={showsRent} commonCondition={commonCondition} />)}
    </AmountDisclosure>}
  </li>
}

/** 건물의 모든 집이 같을 때만 건물의 값으로 적는다. */
function elevatorLabel(homes: readonly AnnouncementHome[]) {
  const [installed, ...others] = new Set(homes.map(({ elevatorInstalled }) => elevatorInstalled))
  return installed == null || others.length > 0 ? null : `엘리베이터 ${installed ? '있음' : '없음'}`
}

function CountCell({ row, targets, waitlistOnly }: { row: HousingAnnouncementDetailSupplyRow, targets: readonly AnnouncementSupplyTarget[], waitlistOnly: boolean }) {
  // 새 집과 예비입주자를 함께 뽑는 공고에서는 줄마다 어느 쪽인지 밝힌다.
  const waitlistRow = !waitlistOnly && recruitsOnlyWaitlist([row])
  const unit = waitlistOnly || waitlistRow ? '명' : '세대'
  const total = recruitmentCount(row, targets)
  const shared = total?.shared || Boolean(row.sharedRecruitment)
  const title = !shared ? undefined
    : row.sharedRecruitment ? '여러 주택형을 묶어 모집해서 주택형별 수는 정해지지 않았어요' : '다른 신청 대상과 함께 모집하는 수예요'
  return <td className={tableStyles.count} title={title}>
    {(shared || waitlistRow) && <small>{[waitlistRow && '예비', shared && '공통'].filter(Boolean).join(' ')}{total && ' '}</small>}
    {total ? `${total.count.toLocaleString('ko-KR')}${unit}` : !shared && '-'}
  </td>
}

function HousingTypeDetail({ complexName, row, chosen, waitlistOnly, showsRent, commonCondition }: {
  /** 표 위에 이미 보인 공통 자격. 있으면 대상마다 되풀이하지 않는다. */
  commonCondition: string | null
  showsRent: boolean
  complexName: string
  waitlistOnly: boolean
  row: HousingAnnouncementDetailSupplyRow
  chosen: string | null
}) {
  const name = housingTypeLabel(row)
  const area = exclusiveArea(row)
  // 공고가 공급면적을 명시적으로 비운 경우(null)는 단지 기본값으로 채우지 않는다.
  const supplyArea = row.supplyArea === undefined ? row.housingType?.supplyArea ?? null : row.supplyArea
  const facts = [
    row.sharedRecruitment ? '여러 주택형을 묶어 모집' : row.totalSupplyHouseholdCount === null ? null : supplyCountLabel(row.totalSupplyHouseholdCount, waitlistOnly || recruitsOnlyWaitlist([row])),
    supplyArea !== null && `공급면적 ${formatArea(supplyArea)}`,
    row.occupancyExpectedYearMonth && `첫 입주 ${formatYearMonth(row.occupancyExpectedYearMonth)}`,
  ].filter(Boolean)
  const targets = visibleTargets(row)

  return (
    <article className={tableStyles.housingType} aria-label={`${complexName} ${name} 주택형`}>
      <h4>{area === null ? name : `${formatArea(area)} ${name}`}</h4>
      {facts.length > 0 && <p>{facts.join(' · ')}</p>}
      {targets.length > 0 && <TargetAmounts showsRent={showsRent} targets={targets.map((target) => ({
        key: target.supplyTargetId, name: [targetName(target), target.priority].filter(hasText).join(' · '),
        deposit: target.deposit, monthlyRent: target.monthlyRent, chosen: chosen !== null && includesTarget(target, chosen),
        note: <>
          <TargetMeta target={target} waitlistOnly={waitlistOnly} />
          {commonCondition === null && hasText(target.applicationCondition) && <ConditionList condition={target.applicationCondition} />}
        </>,
      }))} />}
    </article>
  )
}

/** 공고문을 요약한 신청 자격. 요약만 보고 포기하거나 넣지 않게, 빠지기 쉬운 기준을 밝히고 공고문을 바로 연다. */
function Eligibility({ title, condition, rentalTypeLabel, onOpenDocument }: {
  title: string
  rentalTypeLabel: string
  /** 읽지 못했으면 null */
  condition: string | null
  onOpenDocument?: () => void
}) {
  const basis = condition && incomeRatioBasis(condition, rentalTypeLabel)
  return <div className={styles.condition}>
    <strong>{title}</strong>
    {condition && <ConditionList condition={condition} />}
    {basis && <p>{basis}</p>}
    <p className={tableStyles.note}>{condition
      ? '공고문을 요약한 내용이라 빠지거나 다를 수 있어요. 가구원 수와 맞벌이에 따른 소득 기준, 당첨 순위는 공고문에서 확인해 주세요.'
      : '아직 정리하지 못했어요. 공고문에서 확인해 주세요.'}</p>
    {onOpenDocument && <Button size="sm" variant="secondary" className={styles.document} onClick={onOpenDocument}>공고문에서 자격 확인하기</Button>}
  </div>
}

function ConditionList({ condition }: { condition: string }) {
  const clauses = conditionClauses(condition)
  return <div className={styles.clauses}>
    {anyCaseQualifies(clauses) && <em>아래 {clauses.length}가지 경우 중 하나에 해당하면 돼요.</em>}
    {clauses.map(({ who, limits }) => (
      <p key={`${who}:${limits.join()}`}><b>{who}</b>{limits.map((limit) => <span key={limit}>{limit}</span>)}</p>
    ))}
  </div>
}

/**
 * 고른 대상이 신청할 수 있는 모집인지. '신혼부부'를 고르면 '신혼부부 한부모가족'처럼 함께 묶어 뽑는 모집도 보인다.
 * 반대로 묶음을 고르면 그 묶음만 보인다.
 */
function includesTarget(target: AnnouncementSupplyTarget, chosen: string) {
  const name = target.target?.trim() ?? ''
  return name === EVERY_TARGET || targetName(target) === chosen || name.split(/[\s·,/()]+/).includes(chosen)
}

/**
 * '청년(소득 없음)'을 골랐는데 이 단지에는 '청년(소득 있음)'만 적혀 있는지. 공고문 본문에서 다른 대상의 조건을
 * 따르게 하는 일이 있어, 모집하지 않는다고 단정하지 않는다. '신혼부부 한부모가족'을 골랐는데 '신혼부부'만 적힌 단지도 같다.
 */
function recruitsSiblingTarget(group: HousingAnnouncementSupplyComplexGroup, chosen: string) {
  const base = (name: string) => name.replace(/\s*\(.*\)$/, '')
  const merged = chosen.split(/[\s·,/]+/)
  return group.rows.some((row) => visibleTargets(row).some(({ target }) => {
    const name = target?.trim()
    return name !== undefined && ((base(chosen) !== chosen && base(name) === base(chosen)) || (merged.length > 1 && merged.includes(name)))
  }))
}

/** 그 대상의 신청 자격이 어느 단지와 주택형에서나 같으면 그 문장 */
function targetCondition(groups: readonly HousingAnnouncementSupplyComplexGroup[], name: string) {
  const conditions = new Set(groups.flatMap((group) => group.rows.flatMap((row) => visibleTargets(row)
    .filter(({ target }) => target?.trim() === name).map(({ applicationCondition }) => applicationCondition?.trim() || null))))
  return conditions.size === 1 ? [...conditions][0] ?? null : null
}

function lacksCondition(groups: readonly HousingAnnouncementSupplyComplexGroup[], name: string) {
  return groups.every((group) => group.rows.every((row) => visibleTargets(row)
    .every(({ target, applicationCondition }) => target?.trim() !== name || !hasText(applicationCondition))))
}

function distinctTargetNames(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  const names: string[] = []
  for (const group of groups) {
    for (const row of group.rows) {
      for (const target of visibleTargets(row)) {
        const name = target.target?.trim()
        // '전체'는 누구에게나 같은 금액이라 고를 대상이 아니다. 어떤 대상을 골라도 함께 보인다.
        if (name && name !== EVERY_TARGET && !names.includes(name)) names.push(name)
      }
    }
  }
  return names
}

interface PickedRow {
  readonly row: HousingAnnouncementDetailSupplyRow
  readonly targets: readonly AnnouncementSupplyTarget[]
}

/** 고른 대상이 없는 주택형 행은 빼고, 남은 행마다 표에 쓸 대상을 고른다. */
function pickRows(group: HousingAnnouncementSupplyComplexGroup, chosen: string | null): readonly PickedRow[] {
  return group.rows
    .map((row) => ({ row, targets: chosenTargets(row, chosen) }))
    .filter(({ targets }) => chosen === null || targets.length > 0)
}

function chosenTargets(row: HousingAnnouncementDetailSupplyRow, chosen: string | null) {
  const targets = visibleTargets(row)
  return chosen === null ? targets : targets.filter((target) => includesTarget(target, chosen))
}

function visibleTargets(row: HousingAnnouncementDetailSupplyRow) {
  return row.targets.filter((target) => (
    [target.target, target.priority].some(hasText)
    || [target.supplyHouseholdCount, target.waitlistCount, target.deposit, target.monthlyRent].some(isFiniteNumber)
    || target.sharedSupplyHouseholdCount != null || target.sharedWaitlistCount != null
  ))
}

/** 대상별 수. 예비입주자만 모집하는 공고는 모집수와 예비입주자 수가 같은 수라 예비입주자 수 하나만 보인다. */
function TargetMeta({ target, waitlistOnly }: { target: AnnouncementSupplyTarget, waitlistOnly: boolean }) {
  const reserve = target.waitlistCount != null || target.sharedWaitlistCount != null
    ? labeledCount('예비입주자', target.waitlistCount, target.sharedWaitlistCount, '명', target.target)
    : null
  const parts = (waitlistOnly
    ? [reserve ?? labeledCount('예비입주자', target.supplyHouseholdCount, target.sharedSupplyHouseholdCount, '명', target.target)]
    : [sameAsReserve(target) ? null : labeledCount('모집', target.supplyHouseholdCount, target.sharedSupplyHouseholdCount, '세대', target.target), reserve]
  ).filter((part) => part !== null)
  return parts.length > 0 ? <span>{parts.join(' · ')}</span> : null
}

/** 다른 대상과 함께 쓰는 수는 대상마다 나누지 않고 '예비입주자 공통 20명 · 청년(소득 있음)과 함께'로 보인다. */
function labeledCount(label: string, own: number | null, shared: SharedTargetCount | null | undefined, unit: string, self: string | null) {
  if (shared) {
    const others = [...new Set(shared.targets)].filter((name) => name !== self)
    return `${label} 공통 ${shared.count.toLocaleString('ko-KR')}${unit}${others.length > 0 ? ` · ${withJosa(others.join('·'), '과/와')} 함께` : ''}`
  }
  return isFiniteNumber(own) ? `${label} ${own.toLocaleString('ko-KR')}${unit}` : null
}

/** 모집 수와 예비입주자 수가 같으면 같은 사람들을 두 번 센 것이라 예비입주자 수만 보인다. */
function sameAsReserve({ supplyHouseholdCount, waitlistCount }: AnnouncementSupplyTarget) {
  return waitlistCount !== null && supplyHouseholdCount === waitlistCount
}

function targetName(target: AnnouncementSupplyTarget) {
  const name = target.target?.trim()
  // '전체'는 누구나 신청할 수 있다는 뜻이 아니라, 대상을 나눠 뽑지 않거나 나눈 기준을 모른다는 뜻이다.
  if (name === EVERY_TARGET) return hasUnknownTarget(target) ? '신청 자격은 공고문에서 확인' : '대상 구분 없음'
  if (!name) return MISSING_DATA_LABEL
  return name.includes('소득') ? name : `${name}${incomeSuffix(target.applicationCondition)}`
}

function exclusiveArea(row: HousingAnnouncementDetailSupplyRow) {
  return row.exclusiveArea === undefined ? row.housingType?.exclusiveArea ?? null : row.exclusiveArea
}

function housingTypeLabel(row: HousingAnnouncementDetailSupplyRow) {
  // 공고 표시명 → 단지 주택형명 → 원천 순서는 서버가 정한다.
  return row.displayHousingTypeName ?? row.housingType?.name ?? row.sourceHousingTypeName ?? MISSING_DATA_LABEL
}

function variesByTarget(targets: readonly AnnouncementSupplyTarget[]) {
  return (['deposit', 'monthlyRent'] as const).some((field) => new Set(targets.map((target) => target[field]).filter(isFiniteNumber)).size > 1)
}

function formatYearMonth(value: string) {
  const match = /^(\d{4})-?(\d{2})/.exec(value)
  return match ? `${match[1]}년 ${Number(match[2])}월` : MISSING_DATA_LABEL
}

function isFiniteNumber(value: number | null): value is number {
  return value !== null && Number.isFinite(value)
}

function hasText(value: string | null): value is string {
  return value !== null && value.trim().length > 0
}

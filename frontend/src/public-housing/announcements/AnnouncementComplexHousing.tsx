import { useId, useState, type MouseEvent } from 'react'
import type { AnnouncementHome, AnnouncementSupplyTarget, SharedTargetCount } from '../../housing/publicHousing.ts'
import { announcedComplexCount, type HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation.ts'
import { formatHousingArea as formatArea, type AreaUnit } from '../../housing/housingArea'
import { formatHousingMoney, formatHousingMoneyReadable } from '../../housing/housingMoney'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { homeName, homeNote } from '../../housing/recruitedHome'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import { AreaUnitToggle } from '../detail/AreaUnitToggle'
import { DetailSection } from '../detail/DetailPrimitives.tsx'
import { Icon } from '../../design-system/components/Icon'
import type { HousingAnnouncementDetailSupplyRow } from './HousingAnnouncementDetailPanel.tsx'
import { supplyCountLabel } from './supplyCountLabel'
import styles from './AnnouncementComplexHousing.module.css'

export interface FloorPlanSelection {
  readonly complexName: string
  readonly housingTypeName: string
  readonly twoDimensionalUrl: string | null
  readonly threeDimensionalUrl: string | null
}

interface AnnouncementComplexHousingProps {
  readonly areaUnit: AreaUnit
  readonly onToggleAreaUnit: () => void
  readonly groups: readonly HousingAnnouncementSupplyComplexGroup[]
  readonly supplyHouseholdCount: number | null
  /** 예비입주자만 모집하는 공고. 모집수가 곧 예비입주자 수라 '공급 N세대' 대신 '예비입주자 N명'만 보인다. */
  readonly waitlistOnly?: boolean
  /** false면 공고문 확인 전이라 공급정보가 없다. 단지·주택형 대신 확인 중 안내를 보인다. */
  readonly supplyConfirmed?: boolean
  /** 공고에 연결된 단지 수. 공고문 확인 전에는 주택형이 없어 이 수만 보인다. */
  readonly linkedComplexCount: number
  /** 공고 원문 주소. 공고문 확인 전 안내에서 원문을 여는 데 쓴다. */
  readonly documentLinkUrl: string | null
  /** 안내의 원문 링크를 눌렀을 때. 원문 이동 집계를 화면 아래 링크와 같이 남기는 데 쓴다. */
  readonly onDocumentLinkClick: (event: MouseEvent<HTMLAnchorElement>) => void
  readonly onOpenComplex?: (complexId: string) => void
  readonly onOpenFloorPlan: (selection: FloorPlanSelection) => void
}

/** 단지마다 주택형 표를 보이고, 신청 대상을 고르면 표를 그 대상의 금액으로 바꾼다. */
export function AnnouncementComplexHousing({
  areaUnit,
  onToggleAreaUnit,
  groups,
  supplyHouseholdCount,
  waitlistOnly = false,
  supplyConfirmed = true,
  linkedComplexCount,
  documentLinkUrl,
  onDocumentLinkClick,
  onOpenComplex,
  onOpenFloorPlan,
}: AnnouncementComplexHousingProps) {
  const [target, setTarget] = useState<string | null>(null)
  const targetNames = distinctTargetNames(groups)
  const chosen = targetNames.length > 1 && target !== null && targetNames.includes(target) ? target : null
  const cards = groups.map((group) => ({ group, rows: pickRows(group, chosen) }))
  const available = cards.filter(({ rows }) => chosen === null || rows.length > 0)
  // 대상을 고르면 신청할 수 있는 단지를 먼저 보이고, 각 묶음 안에서는 공고 순서를 지킨다.
  const ordered = chosen === null ? cards : [...available, ...cards.filter((card) => !available.includes(card))]
  const pending = !supplyConfirmed && groups.length === 0
  const documentUrl = toHttpUrl(documentLinkUrl)

  return (
    <DetailSection appearance="block"
      title="단지·주택형"
      actions={groups.length > 0 ? <AreaUnitToggle unit={areaUnit} onToggle={onToggleAreaUnit} /> : undefined}
      aside={pending
        ? linkedComplexCount > 0 ? `${linkedComplexCount.toLocaleString('ko-KR')}개 단지` : undefined
        : `${announcedComplexCount(groups).toLocaleString('ko-KR')}개 단지 · ${supplyHouseholdSummary(supplyHouseholdCount, waitlistOnly)}`}
    >
      {pending && (
        <p className={styles.unconfirmed}>
          <strong>공고문을 확인하고 있어요</strong>
          <span>세대수·주택형·임대조건은 공고문 확인이 끝나면 보여 드려요. 그 전에는 공고문에서 확인해 주세요.</span>
          {documentUrl && (
            <a href={documentUrl} target="_blank" rel="noreferrer" onClick={onDocumentLinkClick}>공고 사이트로 이동</a>
          )}
        </p>
      )}
      {!pending && groups.length === 0 && <p className={styles.empty}>단지 정보: {MISSING_DATA_LABEL}</p>}
      {targetNames.length > 1 && (
        <TargetChips names={targetNames} chosen={chosen} onChoose={setTarget} />
      )}
      {groups.length > 0 && (
        <ul className={styles.cards}>
          {ordered.map(({ group, rows }) => (
            <ComplexCard key={group.key} group={group} rows={rows} areaUnit={areaUnit} chosen={chosen} waitlistOnly={waitlistOnly}
              initiallyOpen={groups.length === 1} onOpenComplex={onOpenComplex} onOpenFloorPlan={onOpenFloorPlan} />
          ))}
        </ul>
      )}
    </DetailSection>
  )
}

function TargetChips({ names, chosen, onChoose }: {
  names: readonly string[]
  chosen: string | null
  onChoose: (name: string | null) => void
}) {
  const labelId = useId()
  return (
    <div className={styles.chips}>
      <p id={labelId}>신청 대상을 고르면 그 금액으로 보여요</p>
      <div role="group" aria-labelledby={labelId}>
        {[null, ...names].map((name) => (
          <button key={name ?? '__all'} type="button" aria-pressed={name === chosen}
            onClick={() => onChoose(name)}>
            {name ?? '전체'}
          </button>
        ))}
      </div>
    </div>
  )
}

function ComplexCard({ group, rows, areaUnit, chosen, waitlistOnly, initiallyOpen, onOpenComplex, onOpenFloorPlan }: {
  group: HousingAnnouncementSupplyComplexGroup
  waitlistOnly: boolean
  rows: readonly PickedRow[]
  areaUnit: AreaUnit
  chosen: string | null
  initiallyOpen: boolean
  onOpenComplex?: (complexId: string) => void
  onOpenFloorPlan: (selection: FloorPlanSelection) => void
}) {
  const [open, setOpen] = useState(initiallyOpen)
  const detailId = useId()
  const imageUrl = toHttpUrl(group.overviewImageUrl)
  const unavailable = chosen !== null && rows.length === 0
  const canOpenComplex = group.complexId !== null && onOpenComplex !== undefined
  const together = group.togetherComplexes

  return (
    <li className={styles.card} data-unavailable={unavailable || undefined}>
      <article aria-label={`${group.name} 단지`}>
        {imageUrl && (
          <img className={styles.image} src={imageUrl} alt={`${group.name} 단지 조감도`} loading="lazy" />
        )}
        <header className={styles.cardHeading}>
          {group.supplyHouseholdCount !== null && (
            <span className={styles.countTile}>
              <b>{group.supplyHouseholdCount.toLocaleString('ko-KR')}</b>
              <span>{waitlistOnly ? '예비입주자' : '공급 세대'}</span>
            </span>
          )}
          <h4>{group.name}</h4>
        </header>
        <p className={styles.address} data-missing={group.address === null && together.length === 0 || undefined}>
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true" focusable="false">
            <path d="M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5C19 14.8 12 21 12 21z" />
            <circle cx="12" cy="9.5" r="2.5" />
          </svg>
          <span>{together.length > 0 ? `${together.length.toLocaleString('ko-KR')}개 단지에서 함께 모집` : group.address ?? `주소: ${MISSING_DATA_LABEL}`}</span>
        </p>

        {unavailable ? (
          <p className={styles.unavailable}>‘{chosen}’은(는) 이 단지에 신청할 수 없어요</p>
        ) : (
          <table className={styles.table}
            data-wide-count={waitlistOnly || rows.some(({ row }) => !row.sharedRecruitment && row.totalSupplyHouseholdCount === null) || undefined}>
            <caption>{group.name} 주택형별 금액</caption>
            <thead>
              <tr>
                <th scope="col">면적</th>
                <th scope="col">{waitlistOnly ? '예비입주자' : '공급'}</th>
                <th scope="col">보증금</th>
                <th scope="col">월 임대료</th>
              </tr>
            </thead>
            <tbody>
              {rows.map(({ row, targets }) => (
                <tr key={row.supplyRowId}>
                  <th scope="row">
                    <b className={styles.area}>{areaLabel(row, areaUnit)}</b>
                    <span title={housingTypeLabel(row)}>{housingTypeLabel(row)}</span>
                  </th>
                  <td title={row.sharedRecruitment ? '여러 주택형의 공통 모집 · 개별 세대수 미확정' : undefined}>
                    {row.sharedRecruitment ? '공통' : formatCount(row.totalSupplyHouseholdCount, '')}
                  </td>
                  <MoneyCell values={moneyValues(row, targets, 'deposit')} field="deposit" />
                  <MoneyCell values={moneyValues(row, targets, 'monthlyRent')} field="monthlyRent" />
                </tr>
              ))}
            </tbody>
          </table>
        )}

        <div className={styles.actions} data-single={!canOpenComplex || undefined}>
          {canOpenComplex && (
            <button type="button" className={styles.complexButton}
              data-detail-return-focus={`complex:${group.complexId}`}
              aria-label={`${group.name} 단지 상세 보기`}
              onClick={() => onOpenComplex(group.complexId!)}>
              단지 상세 보기 <ChevronIcon direction="right" />
            </button>
          )}
          <button type="button" className={styles.toggleButton} aria-expanded={open} aria-controls={detailId}
            onClick={() => setOpen((value) => !value)}>
            {open ? '접기' : '전체 대상 보기'} <ChevronIcon direction={open ? 'up' : 'down'} />
          </button>
        </div>

        <div id={detailId} className={styles.detail} hidden={!open}>
          {open && together.length > 0 && (
            <ul className={styles.together} aria-label={`${group.name} 단지 목록`}>
              {together.map((complex) => (
                <li key={complex.complexId}>
                  {onOpenComplex ? (
                    <button type="button" data-detail-return-focus={`complex:${complex.complexId}`}
                      onClick={() => onOpenComplex(complex.complexId)}>
                      {complex.name ?? MISSING_DATA_LABEL} <ChevronIcon direction="right" />
                    </button>
                  ) : complex.name ?? MISSING_DATA_LABEL}
                </li>
              ))}
            </ul>
          )}
          {open && group.rows.map((row) => (
            <HousingTypeDetail key={row.supplyRowId} complexName={group.name} row={row} areaUnit={areaUnit}
              chosen={chosen} waitlistOnly={waitlistOnly} onOpenFloorPlan={onOpenFloorPlan} />
          ))}
        </div>
      </article>
    </li>
  )
}

type MoneyField = 'deposit' | 'monthlyRent'

/** 그 대상들의 금액. 집마다 금액이 다른 주택형은 대상에 금액이 없고 집의 금액을 모은다. */
function moneyValues(row: HousingAnnouncementDetailSupplyRow, targets: readonly AnnouncementSupplyTarget[], field: MoneyField) {
  const ids = new Set(targets.map((target) => target.supplyTargetId))
  return [...targets.map((target) => target[field]), ...(row.homes ?? []).flatMap((home) => homeLeases(home, ids).map((lease) => lease[field]))]
    .filter(isFiniteNumber)
}

const homeLeases = (home: AnnouncementHome, targetIds: ReadonlySet<string>) => home.leases.filter((lease) => targetIds.has(lease.supplyTargetId))

function MoneyCell({ values, field }: { values: readonly number[]; field: MoneyField }) {
  if (values.length === 0) {
    return <td data-missing="true">{MISSING_DATA_LABEL}</td>
  }
  const lowest = Math.min(...values)
  // 비교 표는 한 줄에 들도록 만원·억 소수 표기를 쓰고, 원 단위 금액은 펼친 상세와 title에서 보인다.
  // 단어 결합자(U+2060)로 '~'가 금액과 떨어져 혼자 줄을 바꾸지 않게 한다.
  return (
    <td title={formatHousingMoneyReadable(lowest)}>
      {field === 'monthlyRent' ? formatRentInTable(lowest) : formatHousingMoney(lowest)}
      {values.some((value) => value !== lowest) ? '\u2060~' : ''}
    </td>
  )
}

/** 월 임대료는 비교 표에서 만원 소수 첫째 자리까지 반올림해 보인다. 예: 226,670원 → 22.7만원 */
function formatRentInTable(value: number) {
  if (value < 10_000) return formatHousingMoney(value)
  return `${(value / 10_000).toLocaleString('ko-KR', { maximumFractionDigits: 1 })}만원`
}

function HousingTypeDetail({ complexName, row, areaUnit, chosen, waitlistOnly, onOpenFloorPlan }: {
  complexName: string
  waitlistOnly: boolean
  row: HousingAnnouncementDetailSupplyRow
  areaUnit: AreaUnit
  chosen: string | null
  onOpenFloorPlan: (selection: FloorPlanSelection) => void
}) {
  const name = housingTypeLabel(row)
  const twoDimensionalUrl = toHttpUrl(row.housingType?.floorPlanImageUrl ?? null)
  const threeDimensionalUrl = toHttpUrl(row.housingType?.floorPlan3dImageUrl ?? null)
  // 공고가 공급면적을 명시적으로 비운 경우(null)도 '공고문 확인'으로 보이고 단지 기본값으로 채우지 않는다.
  const supplyArea = row.supplyArea === undefined ? row.housingType?.supplyArea ?? null : row.supplyArea
  const homes = row.homes ?? []
  // 집마다 면적이 다른 모집단위에는 공급면적이 하나로 정해지지 않는다.
  const showsSupplyArea = homes.length === 0 && (row.supplyArea !== undefined || row.housingType?.supplyArea != null)
  const targets = visibleTargets(row)

  return (
    <article className={styles.housingType} aria-label={`${complexName} ${name} 주택형`}>
      <header>
        <div>
          <strong>{areaLabel(row, areaUnit)} <span>{name} · {row.supplyTypeLabel}</span></strong>
          <span>{row.sharedRecruitment ? '공통 합계 · 개별 미확정' : countLabel(row.totalSupplyHouseholdCount, waitlistOnly)}</span>
        </div>
        {(twoDimensionalUrl || threeDimensionalUrl) && (
          <button type="button" aria-label={`${complexName} ${name} 평면도 보기`}
            onClick={() => onOpenFloorPlan({ complexName, housingTypeName: name, twoDimensionalUrl, threeDimensionalUrl })}>
            평면도 보기
          </button>
        )}
      </header>
      {(showsSupplyArea || row.occupancyExpectedYearMonth) && (
        <dl className={styles.housingFacts}>
          {showsSupplyArea && <div><dt>공급면적</dt><dd>{formatArea(supplyArea, areaUnit)}</dd></div>}
          {row.occupancyExpectedYearMonth && (
            <div><dt>최초 입주 연월</dt><dd>{formatYearMonth(row.occupancyExpectedYearMonth)}</dd></div>
          )}
        </dl>
      )}
      {row.occupancyExpectedYearMonth && (
        <p className={styles.note}>최초 입주 연월은 원문 기준이며, 이번 모집의 입주 일정과 다를 수 있어요.</p>
      )}
      {homes.length > 0 && <Homes complexName={complexName} row={row} homes={homes} areaUnit={areaUnit} chosen={chosen} />}
      {homes.length === 0 && targets.length > 0 && (
        <>
        <div className={styles.targetHead} aria-hidden="true"><span>대상</span><span>보증금</span><span>월 임대료</span></div>
        <ul className={styles.targets} aria-label="대상별 공급 조건">
          {targets.map((target) => (
            <li key={target.supplyTargetId} data-chosen={targetName(target) === chosen || undefined}>
              <div className={styles.targetMain}>
                <strong>{targetName(target)}{hasText(target.priority) && <span> · {target.priority}</span>}</strong>
                <span aria-label={`보증금 ${formatHousingMoneyReadable(target.deposit)}`}>{formatHousingMoneyReadable(target.deposit)}</span>
                <span aria-label={`월 임대료 ${formatHousingMoneyReadable(target.monthlyRent)}`}>{formatHousingMoneyReadable(target.monthlyRent)}</span>
              </div>
              <TargetMeta target={target} waitlistOnly={waitlistOnly} />
            </li>
          ))}
        </ul>
        </>
      )}
    </article>
  )
}

/** 집마다 면적과 금액. 고른 대상이 있으면 그 대상의 금액을, 없으면 가장 낮은 금액을 보인다. */
function Homes({ complexName, row, homes, areaUnit, chosen }: {
  complexName: string
  row: HousingAnnouncementDetailSupplyRow
  homes: readonly AnnouncementHome[]
  areaUnit: AreaUnit
  chosen: string | null
}) {
  const buildings = new Map((row.complexes ?? []).map((complex) => [complex.complexId, complex.name]))
  const targets = chosenTargets(row, chosen)
  const counts = visibleTargets(row).filter((target) => hasText(target.target) && [target.supplyHouseholdCount, target.waitlistCount].some(isFiniteNumber))
  return (
    <>
      {counts.length > 1 && (
        <ul className={styles.targets} aria-label="대상별 모집 인원">
          {counts.map((target) => (
            <li key={target.supplyTargetId} data-chosen={targetName(target) === chosen || undefined}>
              <div className={styles.targetMain}>
                <strong>{targetName(target)}</strong>
              </div>
              <TargetMeta target={target} waitlistOnly={false} />
            </li>
          ))}
        </ul>
      )}
      <table className={`${styles.table} ${styles.homes}`}>
        <caption>{complexName} 집별 면적과 금액</caption>
        <thead>
          <tr><th scope="col">집</th><th scope="col">보증금</th><th scope="col">월 임대료</th></tr>
        </thead>
        <tbody>
          {homes.map((home) => (
            <tr key={`${home.complexId}-${home.buildingDong ?? ''}-${home.unitNumber}`}>
              <th scope="row">
                <b>{homeName(home)}</b>
                <span>{formatArea(home.exclusiveArea, areaUnit)}</span>
                <span>{homeNote(home, buildings.get(home.complexId) ?? null)}</span>
              </th>
              <MoneyCell values={homeMoney(home, targets, 'deposit')} field="deposit" />
              <MoneyCell values={homeMoney(home, targets, 'monthlyRent')} field="monthlyRent" />
            </tr>
          ))}
        </tbody>
      </table>
    </>
  )
}

function homeMoney(home: AnnouncementHome, targets: readonly AnnouncementSupplyTarget[], field: MoneyField) {
  return homeLeases(home, new Set(targets.map((target) => target.supplyTargetId))).map((lease) => lease[field]).filter(isFiniteNumber)
}

function ChevronIcon({ direction }: { direction: 'right' | 'down' | 'up' }) {
  return <Icon name={direction} />
}

function distinctTargetNames(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  const names: string[] = []
  for (const group of groups) {
    for (const row of group.rows) {
      for (const target of visibleTargets(row)) {
        const name = target.target?.trim()
        if (name && !names.includes(name)) names.push(name)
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
  return chosen === null ? targets : targets.filter((target) => targetName(target) === chosen)
}

function visibleTargets(row: HousingAnnouncementDetailSupplyRow) {
  return row.targets.filter((target) => (
    [target.target, target.priority].some(hasText)
    || [target.supplyHouseholdCount, target.waitlistCount, target.deposit, target.monthlyRent].some(isFiniteNumber)
    || target.sharedSupplyHouseholdCount != null || target.sharedWaitlistCount != null
    || (row.homes ?? []).some((home) => home.leases.some((lease) => lease.supplyTargetId === target.supplyTargetId))
  ))
}

/** 대상별 수. 예비입주자만 모집하는 공고는 모집수와 예비입주자 수가 같은 수라 예비입주자 수 하나만 보인다. */
function TargetMeta({ target, waitlistOnly }: { target: AnnouncementSupplyTarget, waitlistOnly: boolean }) {
  const reserve = target.waitlistCount != null || target.sharedWaitlistCount != null
    ? labeledCount('예비입주자', target.waitlistCount, target.sharedWaitlistCount, '명', target.target)
    : null
  const parts = (waitlistOnly
    ? [reserve ?? labeledCount('예비입주자', target.supplyHouseholdCount, target.sharedSupplyHouseholdCount, '명', target.target)]
    : [labeledCount('공급', target.supplyHouseholdCount, target.sharedSupplyHouseholdCount, '세대', target.target), reserve]
  ).filter((part) => part !== null)
  return parts.length > 0 ? <p className={styles.targetMeta}>{parts.join(' · ')}</p> : null
}

/** 다른 대상과 함께 쓰는 수는 대상마다 나누지 않고 '예비입주자 공통 20명 · 청년(소득 있음)과 함께'로 보인다. */
function labeledCount(label: string, own: number | null, shared: SharedTargetCount | null | undefined, unit: string, self: string | null) {
  if (shared) {
    const others = shared.targets.filter((name) => name !== self)
    return `${label} 공통 ${shared.count.toLocaleString('ko-KR')}${unit}${others.length > 0 ? ` · ${others.join('·')}과 함께` : ''}`
  }
  return isFiniteNumber(own) ? `${label} ${own.toLocaleString('ko-KR')}${unit}` : null
}

function targetName(target: AnnouncementSupplyTarget) {
  return target.target?.trim() || MISSING_DATA_LABEL
}

function exclusiveArea(row: HousingAnnouncementDetailSupplyRow) {
  return row.exclusiveArea === undefined ? row.housingType?.exclusiveArea ?? null : row.exclusiveArea
}

/** 집마다 면적이 다르면 가장 작은 면적에 '~'를 붙인다. */
function areaLabel(row: HousingAnnouncementDetailSupplyRow, unit: AreaUnit) {
  const homes = (row.homes ?? []).map((home) => home.exclusiveArea).filter(isFiniteNumber)
  if (homes.length === 0) return formatArea(exclusiveArea(row), unit)
  const smallest = Math.min(...homes)
  return `${formatArea(smallest, unit)}${homes.some((area) => area !== smallest) ? '\u2060~' : ''}`
}

function housingTypeLabel(row: HousingAnnouncementDetailSupplyRow) {
  // 공고 표시명 → 단지 주택형명 → 원천 순서는 서버가 정한다.
  return row.displayHousingTypeName ?? row.housingType?.name ?? row.sourceHousingTypeName ?? MISSING_DATA_LABEL
}

function formatCount(value: number | null, unit: string) {
  return value === null ? MISSING_DATA_LABEL : `${value.toLocaleString('ko-KR')}${unit}`
}

function countLabel(value: number | null, waitlistOnly: boolean) {
  return value === null ? MISSING_DATA_LABEL : supplyCountLabel(value, waitlistOnly)
}

function supplyHouseholdSummary(value: number | null, waitlistOnly: boolean) {
  if (value === null) return `${waitlistOnly ? '예비입주자 수' : '공급 세대수'}: ${MISSING_DATA_LABEL}`
  return supplyCountLabel(value, waitlistOnly)
}

function formatYearMonth(value: string) {
  const match = /^(\d{4})-?(\d{2})/.exec(value)
  return match ? `${match[1]}.${match[2]}` : MISSING_DATA_LABEL
}

function isFiniteNumber(value: number | null): value is number {
  return value !== null && Number.isFinite(value)
}

function hasText(value: string | null): value is string {
  return value !== null && value.trim().length > 0
}

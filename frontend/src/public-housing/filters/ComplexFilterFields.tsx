import type { PublicHousingRegionRepository } from '../../housing/publicHousingRegionRepository.ts'
import type { ComplexSearchFilters } from '../../housing/publicHousingRepository.ts'
import { formatHousingMoney } from '../../housing/housingMoney.ts'
import { DualRangeFilter, type DualRangeFilterPreset } from './DualRangeFilter.tsx'
import { AGENCY_OPTIONS, RECRUITMENT_TYPE_OPTIONS, RENTAL_TYPE_OPTIONS } from '../../housing/searchFilterOptions.ts'
import { ALL_FILTER_TOPICS, DETAIL_FILTER_TOPICS, type FilterTopic } from './complexFilterTopics.ts'
import { AREA_SLIDER_MAXIMUM, formatArea, formatAreaTick, formatDepositTick, formatMonthlyRentTick } from './complexFilterPresentation.ts'
import { RegionFilterFields } from './RegionFilterFields.tsx'
import styles from './ComplexFilterToolbar.module.css'

const DEPOSIT_PRESETS = [
  { label: '1억 이하', minimum: null, maximum: 100_000_000 },
  { label: '1~2억', minimum: 100_000_000, maximum: 200_000_000 },
  { label: '2~3억', minimum: 200_000_000, maximum: 300_000_000 },
  { label: '3~5억', minimum: 300_000_000, maximum: 490_000_000 },
  { label: '5억 이상', minimum: 500_000_000, maximum: null },
] as const satisfies readonly DualRangeFilterPreset[]

const MONTHLY_RENT_PRESETS = [
  { label: '10만원 이하', minimum: null, maximum: 100_000 },
  { label: '10~20만원', minimum: 100_000, maximum: 200_000 },
  { label: '20~30만원', minimum: 200_000, maximum: 300_000 },
  { label: '30~40만원', minimum: 300_000, maximum: 400_000 },
  { label: '40~60만원', minimum: 400_000, maximum: 590_000 },
] as const satisfies readonly DualRangeFilterPreset[]

const AREA_PRESETS = [
  { label: '10평 미만', minimum: null, maximum: 29.7 },
  { label: '10평대', minimum: 33, maximum: 62.7 },
  { label: '20평대', minimum: 66, maximum: 95.7 },
  { label: '30평대', minimum: 99, maximum: 128.7 },
  { label: '40평대', minimum: 132, maximum: 161.7 },
  { label: '50평대', minimum: 165, maximum: 194.7 },
  { label: `${formatArea(AREA_SLIDER_MAXIMUM)} 이상`, minimum: AREA_SLIDER_MAXIMUM, maximum: null },
] as const satisfies readonly DualRangeFilterPreset[]

export function DetailFilterFields({
  filters,
  regionRepository,
}: {
  readonly filters: ComplexSearchFilters
  readonly regionRepository: PublicHousingRegionRepository
}) {
  return (
    <div className={styles.detailFields}>
      {DETAIL_FILTER_TOPICS.map(([topic, label]) => (
        <section className={styles.detailTopic} key={topic}>
          {topic === 'region' && <h3>{label}</h3>}
          <ComplexFilterFields
            filters={filters}
            regionRepository={regionRepository}
            topic={topic}
          />
        </section>
      ))}
    </div>
  )
}

export function AllFilterFields({ filters, regionRepository, onRangeChange, onRegionReset }: {
  readonly filters: ComplexSearchFilters
  readonly regionRepository: PublicHousingRegionRepository
  readonly onRangeChange: (topic: FilterTopic, values: Readonly<Record<string, number | null>>) => void
  readonly onRegionReset: (regionCode: string) => void
}) {
  return (
    <div className={styles.detailFields}>
      {ALL_FILTER_TOPICS.map(([topic, label]) => (
        <section className={styles.detailTopic} key={topic}>
          {(topic === 'region' || topic === 'price') && <h3>{label}</h3>}
          <ComplexFilterFields filters={filters} regionRepository={regionRepository} topic={topic}
            onRegionReset={onRegionReset}
            onRangeChange={(values) => onRangeChange(topic, values)} />
        </section>
      ))}
    </div>
  )
}

export function ComplexFilterFields({
  filters,
  regionRepository,
  topic,
  onRangeChange,
  onRegionReset,
}: {
  readonly filters: ComplexSearchFilters
  readonly regionRepository: PublicHousingRegionRepository
  readonly topic: FilterTopic
  readonly onRangeChange?: (values: Readonly<Record<string, number | null>>) => void
  readonly onRegionReset?: (regionCode: string) => void
}) {
  switch (topic) {
    case 'region':
      return (
        <RegionFilterFields
          grid
          onRegionReset={onRegionReset}
          initialRegionCode={filters.regionCode ?? ''}
          messageId="complex-region-load-error"
          loadingMessage="시·군·구를 불러오는 중이에요."
          styles={{
            regionFields: styles.regionFields,
            field: styles.field,
            regionError: styles.regionError,
          }}
          repository={regionRepository}
        />
      )
    case 'rentalType':
      return <ChoiceGroup label="임대유형" name="rentalTypes" values={filters.rentalTypes} options={RENTAL_TYPE_OPTIONS} appearance="grid" />
    case 'agency':
      return <ChoiceGroup label="공급기관" name="agencyCodes" values={filters.agencyCodes} options={AGENCY_OPTIONS} appearance="grid" />
    case 'recruitmentType':
      return <ChoiceGroup label="모집유형" name="recruitmentTypes" values={filters.recruitmentTypes} options={RECRUITMENT_TYPE_OPTIONS} />
    case 'price':
      return (
        <div className={styles.rangeStack}>
          <DualRangeFilter
            legend="임대보증금"
            maximumName="maxDeposit"
            minimumName="minDeposit"
            minimum={0}
            maximum={500_000_000}
            step={10_000_000}
            majorStep={100_000_000}
            initialMinimum={filters.minDeposit ?? null}
            initialMaximum={filters.maxDeposit ?? null}
            formatValue={formatHousingMoney}
            formatTick={formatDepositTick}
            presets={DEPOSIT_PRESETS}
            onChange={onRangeChange && ((minimum, maximum) => onRangeChange({
              minDeposit: minimum, maxDeposit: maximum,
            }))}
            preserveInitialValuesUntilChange
          />
          <DualRangeFilter
            legend="월 임대료"
            maximumName="maxMonthlyRent"
            minimumName="minMonthlyRent"
            minimum={0}
            maximum={600_000}
            step={10_000}
            majorStep={100_000}
            initialMinimum={filters.minMonthlyRent ?? null}
            initialMaximum={filters.maxMonthlyRent ?? null}
            formatValue={formatHousingMoney}
            formatTick={formatMonthlyRentTick}
            presets={MONTHLY_RENT_PRESETS}
            onChange={onRangeChange && ((minimum, maximum) => onRangeChange({
              minMonthlyRent: minimum, maxMonthlyRent: maximum,
            }))}
            preserveInitialValuesUntilChange
          />
        </div>
      )
    case 'exclusiveArea':
      return (
        <DualRangeFilter
          legend="전용면적"
          maximumName="maxExclusiveArea"
          minimumName="minExclusiveArea"
          minimum={0}
          maximum={AREA_SLIDER_MAXIMUM}
          step={3.3}
          majorStep={66}
          initialMinimum={filters.minExclusiveArea ?? null}
          initialMaximum={filters.maxExclusiveArea ?? null}
          formatValue={formatArea}
          formatTick={formatAreaTick}
          presets={AREA_PRESETS}
          onChange={onRangeChange && ((minimum, maximum) => onRangeChange({
            minExclusiveArea: minimum, maxExclusiveArea: maximum,
          }))}
          preserveInitialValuesUntilChange
        />
      )
    case 'builtYear':
      return <BuiltYearFields filters={filters} />
  }
}

function ChoiceGroup({
  label,
  name,
  options,
  values = [],
  appearance = 'pill',
}: {
  readonly label: string
  readonly name: string
  readonly options: readonly (readonly [string, string])[]
  readonly values?: readonly string[]
  /** grid: 임대유형처럼 칸을 맞춘 회색 칸, pill: 나머지 선택지는 알약 칩 */
  readonly appearance?: 'grid' | 'pill'
}) {
  const selected = new Set(values)
  return (
    <fieldset className={styles.choiceGroup}>
      <legend>{label}</legend>
      <div className={styles.choices} data-appearance={appearance}>
        {options.map(([value, optionLabel]) => (
          <label key={value} className={styles.choice}>
            <input
              type="checkbox"
              name={name}
              value={value}
              defaultChecked={selected.has(value)}
            />
            <span>{optionLabel}</span>
          </label>
        ))}
      </div>
    </fieldset>
  )
}

function BuiltYearFields({ filters }: {
  readonly filters: ComplexSearchFilters
}) {
  const years = builtYearOptions(
    filters.builtYearFrom,
    filters.builtYearTo,
  )
  return (
    <fieldset className={styles.yearRange}>
      <legend>준공년도</legend>
      <label>
        <span>최소 준공년도</span>
        <select
          name="builtYearFrom"
          aria-label="최소 준공년도"
          defaultValue={filters.builtYearFrom ?? ''}
        >
          <option value="">제한 없음</option>
          {years.map((year) => (
            <option key={year} value={year}>{year}년</option>
          ))}
        </select>
      </label>
      <span aria-hidden="true">~</span>
      <label>
        <span>최대 준공년도</span>
        <select
          name="builtYearTo"
          aria-label="최대 준공년도"
          defaultValue={filters.builtYearTo ?? ''}
        >
          <option value="">제한 없음</option>
          {years.map((year) => (
            <option key={year} value={year}>{year}년</option>
          ))}
        </select>
      </label>
    </fieldset>
  )
}

function builtYearOptions(
  ...selectedYears: readonly (number | null | undefined)[]
) {
  const latestYear = new Date().getFullYear() + 5
  const years = new Set(Array.from(
    { length: latestYear - 1980 + 1 },
    (_, index) => latestYear - index,
  ))
  selectedYears.forEach((year) => {
    if (
      year != null
      && Number.isInteger(year)
      && year >= 1
      && year <= 9999
    ) {
      years.add(year)
    }
  })
  return [...years].sort((left, right) => right - left)
}

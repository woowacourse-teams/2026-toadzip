import { depositLabel, formatHousingMoneyWon, mixedRentLabel } from '../housing/housingMoney.ts'
import { MISSING_DATA_LABEL } from '../housing/missingData.ts'
import { compactMarkerAmountParts, type MapMarkerAmountParts } from './mapMarkerAmount.ts'
import type { HousingAgency, MapComplex } from '../housing/publicHousing.ts'

export interface MapMarkerAmount extends MapMarkerAmountParts {
  readonly exactLabel: string
  /** '0~246,900원'처럼 이미 범위인 값. '부터'를 붙이지 않는다. */
  readonly isRange?: true
  /** 모든 주택형의 값이 같은 금액. '부터'를 붙이지 않는다. */
  readonly isSingle?: true
}

export interface MapMarkerPresentation {
  readonly applicationStatus?: 'BEFORE_APPLICATION' | 'APPLYING' | null
  readonly exclusiveAreaLabel?: string
  readonly agencyLabel: string
  readonly agencyName: string
  readonly rentalTypeLabel: string
  readonly rentalTypeName: string
  readonly deposit: MapMarkerAmount | null
  readonly monthlyRent: MapMarkerAmount | null
}

interface MarkerName {
  readonly label: string
  readonly name: string
}

const AGENCIES: readonly MarkerName[] = [
  { label: 'LH', name: '한국토지주택공사' },
  { label: 'SH', name: '서울주택도시공사' },
  { label: 'GH', name: '경기주택도시공사' },
  { label: '기타', name: '기타' },
]
const RENTAL_TYPES = new Map<string, MarkerName>([
  ['HAPPY_HOUSING', { label: '행복', name: '행복주택' }],
  ['NATIONAL_RENTAL', { label: '국민', name: '국민임대' }],
  ['PERMANENT_RENTAL', { label: '영구', name: '영구임대' }],
  ['PUBLIC_RENTAL', { label: '분양전환', name: '분양전환 공공임대' }],
  ['PUBLIC_RENTAL_50Y', { label: '50년', name: '50년 공공임대' }],
  ['INTEGRATED_PUBLIC_RENTAL', { label: '통합', name: '통합공공임대' }],
  ['REDEVELOPMENT_RENTAL', { label: '재개발', name: '재개발임대' }],
  ['LONG_TERM_JEONSE', { label: '전세', name: '장기전세' }],
  ['PURCHASED_RENTAL', { label: '매입', name: '매입임대' }],
  ['ETC', { label: '기타', name: '기타 공공임대' }],
])

export function presentMapComplexMarker(
  complex: Omit<MapComplex, 'raw'>,
): MapMarkerPresentation {
  return presentMarker(
    complex.agency,
    complex.rentalType,
    complex.depositMin,
    complex.depositMax,
    complex.monthlyRentMin,
    complex.monthlyRentMax,
    complex.exclusiveAreaMin,
    complex.exclusiveAreaMax,
    complex.applicationStatus,
  )
}

export function presentComplexDetailMarker(
  detail: DetailMarkerSource,
): MapMarkerPresentation {
  const areas = detail.housingTypes?.map(({ exclusiveArea }) => exclusiveArea)
    .filter(isValidArea) ?? []
  return presentMarker(
    detail.agency,
    detail.rentalType,
    detail.depositMin,
    detail.depositMax ?? null,
    detail.monthlyRentMin,
    detail.monthlyRentMax,
    areas.length > 0 ? Math.min(...areas) : null,
    areas.length > 0 ? Math.max(...areas) : null,
    // Detail currentAnnouncements excludes closed announcements, so it cannot identify the map representative.
    null,
  )
}

interface DetailMarkerSource {
  readonly housingTypes?: readonly { readonly exclusiveArea: number | null }[]
  readonly agency: HousingAgency | null
  readonly depositMin: number | null
  readonly depositMax?: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly rentalType: string | null
}

function presentMarker(
  agency: HousingAgency | null,
  rentalType: string | null,
  deposit: number | null,
  depositMax: number | null,
  monthlyRent: number | null,
  monthlyRentMax: number | null,
  areaMin: number | null,
  areaMax: number | null,
  applicationStatus: string | null | undefined,
): MapMarkerPresentation {
  const agencyPresentation = presentAgency(agency)
  const rentalTypePresentation = presentRentalType(rentalType)
  return {
    applicationStatus: applicationStatus === 'APPLYING' || applicationStatus === 'BEFORE_APPLICATION'
      ? applicationStatus : null,
    exclusiveAreaLabel: presentAreaRange(areaMin, areaMax),
    agencyLabel: agencyPresentation.label,
    agencyName: agencyPresentation.name,
    rentalTypeLabel: rentalTypePresentation.label,
    rentalTypeName: rentalTypePresentation.name,
    deposit: presentAmount(deposit, depositMax, depositLabel),
    monthlyRent: presentMixedRent(monthlyRent, monthlyRentMax) ?? presentAmount(monthlyRent, monthlyRentMax, formatHousingMoneyWon),
  }
}

function isValidArea(value: number | null): value is number {
  return value !== null && Number.isFinite(value) && value >= 0
}

function presentAreaRange(minimum: number | null, maximum: number | null) {
  const values = [minimum, maximum].filter(isValidArea)
  if (values.length === 0) return MISSING_DATA_LABEL
  const labels = values.map(value => value.toLocaleString('ko-KR', { maximumFractionDigits: 2 }))
  return values.length === 1 || values[0] === values[1]
    ? `${labels[0]}㎡` : `${labels[0]} ~ ${labels[1]}㎡`
}

function presentAgency(agency: HousingAgency | null): MarkerName {
  const code = nonBlank(agency?.code)
  const name = nonBlank(agency?.name)
  const known = AGENCIES.find((candidate) => candidate.label === code
    || candidate.name === code)
    ?? AGENCIES.find((candidate) => candidate.name === name)
  const label = code === 'ETC' ? '기타' : known?.label ?? code ?? name ?? MISSING_DATA_LABEL
  return {
    label,
    name: name ?? (code === 'ETC' ? '기타' : known?.name) ?? code ?? MISSING_DATA_LABEL,
  }
}

function presentRentalType(rentalType: string | null): MarkerName {
  const code = nonBlank(rentalType)
  if (code === null) {
    return { label: MISSING_DATA_LABEL, name: MISSING_DATA_LABEL }
  }
  return RENTAL_TYPES.get(code) ?? { label: MISSING_DATA_LABEL, name: code }
}

function nonBlank(value: string | null | undefined): string | null {
  const trimmed = value?.trim()
  return trimmed ? trimmed : null
}

/** exactLabel은 목록·상세와 같은 표기를 쓴다. 보증금 '6억 8,250만원', 월세 '205,500원' */
function presentAmount(value: number | null, maximum: number | null, format: (value: number) => string): MapMarkerAmount | null {
  const parts = compactMarkerAmountParts(value)
  if (parts === null || value === null) return null
  return { ...parts, exactLabel: format(value), ...(value === maximum ? { isSingle: true } : {}) }
}

function presentMixedRent(minimum: number | null, maximum: number | null): MapMarkerAmount | null {
  const exactLabel = mixedRentLabel(minimum, maximum)
  const parts = compactMarkerAmountParts(maximum)
  return exactLabel === null || parts === null ? null : { digits: `0~${parts.digits}`, unit: parts.unit, exactLabel, isRange: true }
}

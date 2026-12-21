import type { ComplexSearchFilters } from '../../housing/publicHousingRepository.ts'

export type FilterTopic =
  | 'region'
  | 'rentalType'
  | 'agency'
  | 'recruitmentType'
  | 'price'
  | 'exclusiveArea'
  | 'builtYear'

export type DesktopFilterTopic = FilterTopic | 'all'
export type ToolbarTopic = DesktopFilterTopic | 'recruiting'

export const RECRUITING_APPLICATION_STATUSES = ['BEFORE_APPLICATION', 'APPLYING'] as const

export const TOPICS = [
  ['region', '지역'], ['rentalType', '임대유형'],
  ['price', '가격'],
  ['exclusiveArea', '전용면적'], ['builtYear', '준공년도'],
  ['agency', '공급기관'], ['recruitmentType', '모집유형'],
] as const satisfies readonly (readonly [FilterTopic, string])[]
export const DESKTOP_TOPICS = [['all', '전체'], ...TOPICS] as const
export const ALL_FILTER_TOPICS = TOPICS.filter(([topic]) => topic !== 'recruitmentType')
export const DESKTOP_PRIMARY_TOPICS = [
  ['region', '지역'], ['rentalType', '임대유형'],
  ['price', '가격'], ['exclusiveArea', '전용면적'], ['all', '전체'], ['recruiting', '모집중'],
] as const satisfies readonly (readonly [ToolbarTopic, string])[]

export const DETAIL_FILTER_TOPICS = [
  ['region', '지역'],
  ['agency', '공급기관'],
  ['recruitmentType', '모집유형'],
] as const satisfies readonly (readonly [FilterTopic, string])[]

export const MOBILE_PRIMARY_TOPICS = [
  ['all', '전체'], ['region', '지역'], ['rentalType', '임대유형'],
  ['price', '가격'], ['exclusiveArea', '전용면적'], ['recruiting', '모집중'],
] as const satisfies readonly (readonly [ToolbarTopic, string])[]
export const MOBILE_SHEET_TOPICS = TOPICS

export const POPOVER_WIDTHS = {
  all: 320,
  region: 320,
  rentalType: 320,
  agency: 320,
  recruitmentType: 320,
  price: 320,
  exclusiveArea: 320,
  builtYear: 320,
} as const satisfies Record<DesktopFilterTopic, number>

export const TOPIC_KEYS = {
  region: ['regionCode'],
  rentalType: ['rentalTypes'],
  agency: ['agencyCodes'],
  recruitmentType: ['recruitmentTypes'],
  price: [
    'minDeposit',
    'maxDeposit',
    'minMonthlyRent',
    'maxMonthlyRent',
  ],
  exclusiveArea: ['minExclusiveArea', 'maxExclusiveArea'],
  builtYear: ['builtYearFrom', 'builtYearTo'],
} as const satisfies Record<
  FilterTopic,
  readonly (keyof ComplexSearchFilters)[]
>

export function desktopTopicLabel(topic: DesktopFilterTopic | null) {
  return DESKTOP_TOPICS.find(([candidate]) => candidate === topic)?.[1] ?? null
}

export function desktopTopicFor(topic: DesktopFilterTopic | null): DesktopFilterTopic {
  return topic ?? 'all'
}

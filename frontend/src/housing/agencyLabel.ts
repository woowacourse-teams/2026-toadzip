import type { HousingAgency } from './publicHousing.ts'

/** 검색 결과처럼 코드 없이 정식 이름만 오는 곳에서도 같은 약칭을 쓴다. */
const SHORT_NAMES = new Map([
  ['한국토지주택공사', 'LH'],
  ['서울주택도시공사', 'SH'],
  ['경기주택도시공사', 'GH'],
])

/** 기관 표시 이름. 'LH'처럼 익숙한 약칭을 쓰고, 어느 기관인지 모르는 '기타'(ETC)는 알려 주는 것이 없어 숨긴다. */
export function agencyLabel(code: HousingAgency['code'] | null | undefined, name?: string | null): string | null {
  const label = code?.trim().toUpperCase()
  if (label && label !== 'ETC') return label
  const fullName = name?.trim()
  return fullName && fullName !== '기타' ? SHORT_NAMES.get(fullName) ?? fullName : null
}

export interface AgencySymbol {
  readonly src: string
  readonly width: number
  readonly height: number
}

/** 기관이 내려받게 한 공식 심볼. 출처와 사용 기준은 docs/development/frontend/brand-assets.md */
const SYMBOLS = new Map<string, AgencySymbol>([
  ['LH', { src: '/agency/lh.png', width: 217, height: 144 }],
  ['SH', { src: '/agency/sh.svg', width: 100, height: 81 }],
  ['GH', { src: '/agency/gh.svg', width: 88, height: 100 }],
])

export function agencySymbol(code: HousingAgency['code'] | null | undefined): AgencySymbol | null {
  return SYMBOLS.get(code?.trim().toUpperCase() ?? '') ?? null
}

/** 로고와 나란히 놓는 기관 이름. 로고가 이미 약칭을 보여 주면 되풀이하지 않는다. */
export function agencyLabelBesideLogo(code: HousingAgency['code'] | null | undefined, name?: string | null): string | null {
  return agencySymbol(code) ? null : agencyLabel(code, name)
}

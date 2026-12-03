import type { AnnouncementComplex, SourceReference } from './supplyCorrectionApi'
import { housingTypeCount, sharedQuotas, type SheetHousingType, type SupplySheet } from './supplySheet'

/** 공고 단지 하나와 그 단지에 속한 주택형. complex가 null이면 어느 공고 단지에도 속하지 않는 주택형(단지 미지정)이다. */
export type SupplyGroup = { complex: AnnouncementComplex | null; types: SheetHousingType[]; sourceCount: number }

const same = (left: string | null, right: string | null) => Boolean(left?.trim()) && left!.trim() === right?.trim()

/**
 * 공급표 주택형을 공고 단지별로 묶는다. 주택형은 announcementComplexId로 속하고, 아직 id가 없는 새 행은 공고의 단지명이 같은 단지에 속한다.
 * 어디에도 속하지 않는 주택형은 마지막 '단지 미지정' 묶음에 모아 빠뜨리지 않는다.
 * sourceCount는 기관 원천 줄 가운데 그 공고 단지의 이름(또는 연결 단지 이름)을 단지명으로 가진 줄 수다. 줄 단위로 공급표와 맞추지 않는다.
 */
export function groupSupply(sheet: SupplySheet, complexes: AnnouncementComplex[], source: SourceReference[]): SupplyGroup[] {
  const types = [...sheet.housingTypes].sort((a, b) => a.displayOrder - b.displayOrder)
  const ownerOf = (type: SheetHousingType) => type.announcementComplexId !== null ? complexes.find(item => item.id === type.announcementComplexId)
    : complexes.find(item => same(item.name, type.complexName))
  const groups: SupplyGroup[] = complexes.map(complex => ({ complex, sourceCount: source.filter(line => same(line.complexLabel, complex.name) || same(line.complexLabel, complex.housingComplexName)).length,
    types: types.filter(type => ownerOf(type)?.id === complex.id) }))
  const unassigned = types.filter(type => !ownerOf(type))
  return unassigned.length ? [...groups, { complex: null, types: unassigned, sourceCount: 0 }] : groups
}

/** 공급표에 주택형이 하나도 없는 공고 단지. */
export const emptyGroups = (groups: SupplyGroup[]) => groups.filter(group => group.complex !== null && group.types.length === 0)

/**
 * 기관 원천의 공급 세대수 합과 공급표 당첨(모집) 수 합. 어느 쪽이든 계산할 값이 없으면 null이다. 어느 쪽이 맞는지는 알 수 없어 비교하지 않는다.
 * unknown은 모집수를 알 수 없어 공급표 합계에 들어가지 않은 주택형 수다.
 */
export function supplyTotals(sheet: SupplySheet, source: SourceReference[]): { source: number; sheet: number; unknown: number } | null {
  const counts = source.map(line => line.householdCount).filter((value): value is number => value !== null)
  const winners = sheet.quotas.filter(quota => quota.kind === 'WINNER')
  if (!counts.length || !winners.length) return null
  const unknown = sheet.housingTypes.filter(type => housingTypeCount(sheet, type.key) === null
    && !sharedQuotas(sheet, type.key).some(item => item.acrossTypes && item.quota.kind === 'WINNER')).length
  return { source: counts.reduce((sum, value) => sum + value, 0), sheet: winners.reduce((sum, quota) => sum + quota.count, 0), unknown }
}

import type { AnnouncementComplex } from './supplyCorrectionApi'
import type { SheetHousingType, SupplySheet } from './supplySheet'

/** 공고 단지 하나와 그 단지에 속한 주택형. complex가 null이면 어느 공고 단지에도 속하지 않는 주택형(단지 미지정)이다. */
export type SupplyGroup = { complex: AnnouncementComplex | null; types: SheetHousingType[] }

const same = (left: string | null, right: string | null) => Boolean(left?.trim()) && left!.trim() === right?.trim()

/**
 * 공급표 주택형을 공고 단지별로 묶는다. 주택형은 announcementComplexId로 속하고, 아직 id가 없는 새 행은 공고의 단지명이 같은 단지에 속한다.
 * 어디에도 속하지 않는 주택형은 마지막 '단지 미지정' 묶음에 모아 빠뜨리지 않는다.
 */
export function groupSupply(sheet: SupplySheet, complexes: AnnouncementComplex[]): SupplyGroup[] {
  const types = [...sheet.housingTypes].sort((a, b) => a.displayOrder - b.displayOrder)
  const ownerOf = (type: SheetHousingType) => type.announcementComplexId !== null ? complexes.find(item => item.id === type.announcementComplexId)
    : complexes.find(item => same(item.name, type.complexName))
  const groups: SupplyGroup[] = complexes.map(complex => ({ complex, types: types.filter(type => ownerOf(type)?.id === complex.id) }))
  const unassigned = types.filter(type => !ownerOf(type))
  return unassigned.length ? [...groups, { complex: null, types: unassigned }] : groups
}

/** 공급표에 주택형이 하나도 없는 공고 단지. */
export const emptyGroups = (groups: SupplyGroup[]) => groups.filter(group => group.complex !== null && group.types.length === 0)

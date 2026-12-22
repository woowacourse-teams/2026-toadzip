import type { AddressCandidate, RegisteredComplex } from '../announcement-pdf/addressLookupApi'
import { storedCoordinate } from '../announcement-pdf/storedCoordinate'
import type { HomeListBuilding, HomeListPreview, HomesSave, SupplyRowOption, SupplyTargetKey } from './homesApi'

/** 목록의 건물 하나를 어느 단지로 저장할지. new는 이 주소로 새 단지를 만든다. choose는 관리자가 골라야 한다. */
export type BuildingChoice =
  | { kind: 'existing'; complex: RegisteredComplex }
  | { kind: 'new'; address: AddressCandidate }
  | { kind: 'choose' }
/** problem은 주소를 검색하지 못한 까닭이다. */
export type BuildingDecision = { choice: BuildingChoice; registered: RegisteredComplex[]; addresses: AddressCandidate[]; problem?: string }

/**
 * 같은 주소에 같은 공급유형 단지가 하나면 그 단지다. 공급유형이 다른 단지만 있으면 같은 건물을 두 번 만들지 않게 관리자가 고른다. 아무 단지도 없고
 * 주소 검색이 같은 주소 하나를 찾았으면 새 건물이다. addresses가 null이면 아직 주소를 검색하지 않은 것이고, 검색해야 정할 수 있으면 null을 돌려준다.
 */
export function decideBuilding(rental: string, registered: RegisteredComplex[], addresses: AddressCandidate[] | null): BuildingDecision | null {
  const matching = (addresses ?? []).filter(address => address.matchesKeyword)
  const known = new Map([...registered, ...matching.flatMap(address => address.registeredComplexes)].map(complex => [complex.housingComplexId, complex]))
  const all = [...known.values()]
  const same = all.filter(complex => complex.rentalType === rental)
  if (same.length === 1) return { choice: { kind: 'existing', complex: same[0] }, registered: all, addresses: (addresses ?? []).filter(hasCoordinate) }
  if (addresses === null) return null
  const usable = addresses.filter(hasCoordinate)
  const only = matching.filter(hasCoordinate)
  return { choice: all.length === 0 && only.length === 1 ? { kind: 'new', address: only[0] } : { kind: 'choose' }, registered: all, addresses: usable }
}

const hasCoordinate = (address: AddressCandidate) => address.latitude !== null && address.longitude !== null

export function buildingRequest(building: HomeListBuilding, choice: BuildingChoice): HomesSave['buildings'][number] | null {
  if (choice.kind === 'existing') return { housingComplexId: choice.complex.housingComplexId }
  if (choice.kind === 'choose' || choice.address.latitude === null || choice.address.longitude === null) return null
  const { roadAddress, pnu, legalDongCode, provinceCode, cityCountyDistrictCode, latitude, longitude } = choice.address
  return { name: building.name, buildingType: building.buildingType, hasElevator: building.hasElevator,
    address: { roadAddress, pnu, legalDongCode, provinceCode, cityCountyDistrictCode, latitude: storedCoordinate(latitude), longitude: storedCoordinate(longitude) } }
}

const compact = (value: string) => value.replace(/\s+/g, '')
export const targetKey = (target: SupplyTargetKey) => `${target.label}\n${target.applicationCondition}`

/** 공급표에 붙일 때의 처음 값. 주택군은 이름이 같은 주택형을, 금액 열은 이름이 같은 공급대상을 고른다. 금액이 한 벌이면 모든 공급대상의 금액이다. */
export function attachDefaults(preview: HomeListPreview) {
  const targets = supplyTargets(preview.supplyRows)
  return {
    rows: preview.groups.map(group => {
      const named = preview.supplyRows.filter(row => compact(row.complexName) === compact(group))
      return named.length === 1 ? named[0].supplyRowId : null
    }),
    targets: preview.leaseColumns.map(column => (column === '' ? targets
      : targets.filter(target => compact(target.label) === compact(column))).map(targetKey)),
  }
}

export function supplyTargets(rows: SupplyRowOption[]): SupplyTargetKey[] {
  return [...new Map(rows.flatMap(row => row.targets).map(target => [targetKey(target), target])).values()]
}

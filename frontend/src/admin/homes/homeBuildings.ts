import type { AddressCandidate, RegisteredComplex } from '../announcement-pdf/addressLookupApi'
import { savedCoordinate } from '../announcement-pdf/savedCoordinate'
import type { BuildingMatch, BuildingSave, HomeListBuilding } from './homesApi'

/** 목록의 건물 하나를 어느 단지로 저장할지. new는 이 주소로 새 단지를 만든다. choose는 관리자가 골라야 한다. */
export type BuildingChoice =
  | { kind: 'existing'; complex: RegisteredComplex }
  | { kind: 'new'; address: AddressCandidate }
  | { kind: 'choose' }
/** problem은 관리자가 골라야 하는 까닭이다. */
export type BuildingDecision = { choice: BuildingChoice; registered: RegisteredComplex[]; addresses: AddressCandidate[]; problem?: string }

/**
 * 같은 주소에 같은 공급유형 단지가 하나면 그 단지다. 공급유형이 다른 단지만 있으면 같은 건물을 두 번 만들지 않게 관리자가 고른다. 아무 단지도 없고
 * 주소 검색이 같은 주소 하나를 찾았으면 새 건물이다. 같은 주소가 여럿이면 마이홈이 알려 준 필지의 주소를 고른다. addresses가 null이면 아직 주소를
 * 검색하지 않은 것이고, 검색해야 정할 수 있으면 null을 돌려준다.
 */
export function decideBuilding(rental: string, building: Pick<BuildingMatch, 'registered' | 'pnu'>, addresses: AddressCandidate[] | null): BuildingDecision | null {
  const matching = (addresses ?? []).filter(address => address.matchesKeyword)
  const known = new Map([...building.registered, ...matching.flatMap(address => address.registeredComplexes)].map(complex => [complex.housingComplexId, complex]))
  const all = [...known.values()]
  const same = all.filter(complex => complex.rentalType === rental)
  const usable = (addresses ?? []).filter(hasCoordinate)
  if (same.length === 1) return { choice: { kind: 'existing', complex: same[0] }, registered: all, addresses: usable }
  if (addresses === null) return null
  if (all.length > 0) return { choice: { kind: 'choose' }, registered: all, addresses: usable,
    problem: same.length > 1 ? '같은 주소에 매입임대 단지가 둘 이상 있습니다.' : '같은 주소에 공급유형이 다른 단지가 있습니다.' }
  const only = onlyPlace(matching.filter(hasCoordinate), building.pnu)
  if (only) return { choice: { kind: 'new', address: only }, registered: all, addresses: usable }
  return { choice: { kind: 'choose' }, registered: all, addresses: usable,
    problem: usable.length ? '목록의 주소와 똑같은 주소를 하나로 정하지 못했습니다.' : '위치를 아는 주소를 찾지 못했습니다.' }
}

function onlyPlace(matching: AddressCandidate[], pnu: string | null) {
  const found = matching.length > 1 && pnu ? matching.filter(address => address.pnu === pnu) : matching
  return found.length === 1 ? found[0] : null
}

const hasCoordinate = (address: AddressCandidate) => address.latitude !== null && address.longitude !== null

export function buildingRequest(building: HomeListBuilding & Pick<BuildingMatch, 'totalHouseholdCount'>, choice: BuildingChoice): BuildingSave | null {
  if (choice.kind === 'existing') return { housingComplexId: choice.complex.housingComplexId }
  if (choice.kind === 'choose' || choice.address.latitude === null || choice.address.longitude === null) return null
  const { roadAddress, pnu, legalDongCode, provinceCode, cityCountyDistrictCode, latitude, longitude } = choice.address
  return { name: building.name, buildingType: building.buildingType, hasElevator: building.hasElevator, totalHouseholdCount: building.totalHouseholdCount,
    address: { roadAddress, pnu, legalDongCode, provinceCode, cityCountyDistrictCode, latitude: savedCoordinate(latitude), longitude: savedCoordinate(longitude) } }
}

import { requestManagementApi } from '../management/api'
import { isRecord } from '../management/managementContract'
import type { RegisteredComplex } from '../announcement-pdf/addressLookupApi'

/** 저장된 주택목록의 크기. 집이 없으면 0이다. */
export type HomesSummary = { version: number; published: boolean; homeCount: number; buildingCount: number }
export type HomeListBuilding = { address: string; name: string; buildingType: string | null; hasElevator: boolean | null }
export type SupplyTargetKey = { label: string; applicationCondition: string }
export type SupplyRowOption = { supplyRowId: number; complexName: string; housingTypeName: string; targets: SupplyTargetKey[] }
export type HomeListPreview = {
  version: number
  /** 서버가 엑셀에서 읽은 목록. 저장할 때 그대로 돌려보낸다. */
  list: unknown
  groups: string[]
  /** 금액 열 이름. 금액이 한 벌이면 빈 글자다. */
  leaseColumns: string[]
  buildings: HomeListBuilding[]
  homes: { group: string | null; building: number; hasLease: boolean }[]
  /** buildings와 같은 순서로, 같은 도로명주소에 이미 등록된 단지. */
  registered: RegisteredComplex[][]
  supplyRows: SupplyRowOption[]
}
export type NewBuildingAddress = { roadAddress: string; pnu: string | null; legalDongCode: string; provinceCode: string
  cityCountyDistrictCode: string; latitude: number; longitude: number }
export type HomesSave = {
  version: number
  list: unknown
  buildings: ({ housingComplexId: number } | { name: string; buildingType: string | null; hasElevator: boolean | null; address: NewBuildingAddress })[]
  /** 지금 공급표에 붙일 때만 넣는다. 없으면 공급표를 이 목록으로 새로 만든다. */
  supplyRowIds?: number[]
  leaseTargets?: SupplyTargetKey[][]
  publish: boolean
}

const root = (id: string) => `/api/admin/announcements/${id}/homes`

export async function getHomesSummary(id: string, signal?: AbortSignal) {
  return summary(await requestManagementApi(root(id), 'GET', undefined, signal))
}

export async function previewHomes(id: string, file: File): Promise<HomeListPreview> {
  const body = new FormData()
  body.append('file', file)
  const result = await requestManagementApi(`${root(id)}/preview`, 'POST', body)
  if (!isRecord(result) || typeof result.version !== 'number' || !isRecord(result.list) || !Array.isArray(result.registered)
    || !Array.isArray(result.supplyRows)) throw new Error('주택목록 응답 형식이 올바르지 않습니다.')
  const { groups, leaseColumns, buildings, homes } = result.list
  return {
    version: result.version, list: result.list, groups: groups as string[], leaseColumns: leaseColumns as string[],
    buildings: buildings as HomeListBuilding[],
    homes: (homes as { group: string | null; building: number; leases: unknown[] }[])
      .map(home => ({ group: home.group, building: home.building, hasLease: home.leases.length > 0 })),
    registered: result.registered as RegisteredComplex[][], supplyRows: result.supplyRows as SupplyRowOption[],
  }
}

export async function saveHomes(id: string, request: HomesSave) {
  return summary(await requestManagementApi(root(id), 'PUT', request))
}

export async function clearHomes(id: string, version: number) {
  return summary(await requestManagementApi(`${root(id)}?version=${version}`, 'DELETE'))
}

function summary(value: unknown): HomesSummary {
  if (!isRecord(value) || typeof value.version !== 'number' || typeof value.homeCount !== 'number'
    || typeof value.buildingCount !== 'number') throw new Error('주택목록 응답 형식이 올바르지 않습니다.')
  return { version: value.version, published: value.published === true, homeCount: value.homeCount, buildingCount: value.buildingCount }
}

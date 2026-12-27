import type { RegisteredComplex } from '../announcement-pdf/addressLookupApi'
import { requestManagementApi } from '../management/api'
import { isRecord } from '../management/managementContract'

/** 저장된 주택목록의 크기. 집이 없으면 0이다. */
export type HomesSummary = { version: number; published: boolean; homeCount: number; buildingCount: number }
export type HomeListBuilding = { address: string; name: string; buildingType: string | null; hasElevator: boolean | null }
/** 건물을 단지로 정할 근거. pnu와 totalHouseholdCount는 마이홈의 같은 주소에서 찾은 필지와 임대 세대수이고 없으면 null이다. */
export type BuildingMatch = { registered: RegisteredComplex[]; pnu: string | null; totalHouseholdCount: number | null }
/** agencyHomeCount는 LH가 따로 알려 준 공급호수, reserveCount는 두 집 수가 같을 때만 LH가 알려 준 예비입주자 모집인원, savedReserveCount는 앞서 저장한 모집인원이다. */
export type GroupMatch = { homeCount: number; agencyHomeCount: number | null; reserveCount: number | null; savedReserveCount: number | null }
export type HomeListPreview = {
  version: number
  /** 서버가 엑셀에서 읽은 목록. 저장할 때 그대로 돌려보낸다. */
  list: unknown
  groups: (GroupMatch & { name: string })[]
  buildings: (HomeListBuilding & BuildingMatch)[]
  homes: { building: number; hasLease: boolean }[]
  /** LH가 알려 준 이 공고의 집 수. 모르면 null이다. */
  agencyHomeCount: number | null
}
export type NewBuildingAddress = { roadAddress: string; pnu: string | null; legalDongCode: string; provinceCode: string
  cityCountyDistrictCode: string; latitude: number; longitude: number }
export type BuildingSave = { housingComplexId: number }
  | { name: string; buildingType: string | null; hasElevator: boolean | null; totalHouseholdCount: number | null; address: NewBuildingAddress }
/** reserveCounts는 주택군 순서의 예비입주자 모집인원이고 모르면 null이다. */
export type HomesSave = { version: number; list: unknown; buildings: BuildingSave[]; reserveCounts: (number | null)[]; publish: boolean }

const root = (id: string) => `/api/admin/announcements/${id}/homes`

export async function getHomesSummary(id: string, signal?: AbortSignal) {
  return summary(await requestManagementApi(root(id), 'GET', undefined, signal))
}

/** 수집이 받아 둔 첨부를 서버가 읽는다. */
export async function readCollectedHomes(id: string, attachmentId: number, signal?: AbortSignal) {
  return preview(await requestManagementApi(`${root(id)}/attachments/${attachmentId}/preview`, 'GET', undefined, signal))
}

export async function readUploadedHomes(id: string, file: File, signal?: AbortSignal) {
  const body = new FormData()
  body.append('file', file)
  return preview(await requestManagementApi(`${root(id)}/preview`, 'POST', body, signal))
}

export async function saveHomes(id: string, request: HomesSave) {
  return summary(await requestManagementApi(root(id), 'PUT', request))
}

export async function clearHomes(id: string, version: number) {
  return summary(await requestManagementApi(`${root(id)}?version=${version}`, 'DELETE'))
}

function preview(value: unknown): HomeListPreview {
  if (!isRecord(value) || typeof value.version !== 'number' || !isRecord(value.list) || !Array.isArray(value.buildings)
    || !Array.isArray(value.groups)) throw new Error('주택목록 응답 형식이 올바르지 않습니다.')
  const list = value.list as { groups: string[]; buildings: HomeListBuilding[]; homes: { building: number; leases: unknown[] }[] }
  const matches = value.buildings as BuildingMatch[], groups = value.groups as GroupMatch[]
  if (matches.length !== list.buildings.length || groups.length !== list.groups.length) throw new Error('주택목록 응답 형식이 올바르지 않습니다.')
  return {
    version: value.version, list: value.list,
    groups: list.groups.map((name, index) => ({ name, ...groups[index] })),
    buildings: list.buildings.map((building, index) => ({ ...building, ...matches[index] })),
    homes: list.homes.map(home => ({ building: home.building, hasLease: home.leases.length > 0 })),
    agencyHomeCount: typeof value.agencyHomeCount === 'number' ? value.agencyHomeCount : null,
  }
}

function summary(value: unknown): HomesSummary {
  if (!isRecord(value) || typeof value.version !== 'number' || typeof value.homeCount !== 'number'
    || typeof value.buildingCount !== 'number') throw new Error('주택목록 응답 형식이 올바르지 않습니다.')
  return { version: value.version, published: value.published === true, homeCount: value.homeCount, buildingCount: value.buildingCount }
}

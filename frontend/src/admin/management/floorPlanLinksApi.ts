import type { ComplexFloorPlan } from '../../housing/publicHousing'
import { decodeComplexFloorPlansEnvelope } from '../../housing/publicHousingContract'
import { managementResourcePath, requestManagementApi } from './api'
import { isRecord } from './managementContract'

/** 단지 평면도와, 그것을 이을 주택형. 평면도의 `housingTypeIds`가 지금 이어진 결과다. */
export interface FloorPlanLinks {
  readonly version: number
  readonly floorPlans: readonly ComplexFloorPlan[]
  /** 작은 집부터 */
  readonly housingTypes: readonly LinkedHousingType[]
}

export interface LinkedHousingType {
  readonly id: string
  readonly name: string
  readonly exclusiveArea: number
  /** 관리자가 평면도를 정했으면 true, 이름과 면적으로 자동으로 이으면 false */
  readonly decidedByAdmin: boolean
}

export async function loadFloorPlanLinks(complexId: string, signal?: AbortSignal): Promise<FloorPlanLinks> {
  return parseLinks(await requestManagementApi(`${managementResourcePath('complexes')}/${complexId}/floor-plans`, 'GET', undefined, signal))
}

/** 주택형의 평면도를 정한다. 그림이 하나도 없으면 맞는 평면도가 없는 것으로 정한다. */
export async function decideFloorPlans(complexId: string, housingTypeId: string, version: number, imageUrls: readonly string[]) {
  return parseLinks(await requestManagementApi(decisionPath(complexId, housingTypeId), 'PUT', { version, imageUrls }))
}

/** 정한 것을 없애고 자동 연결에 다시 맡긴다. */
export async function followFloorPlanRule(complexId: string, housingTypeId: string, version: number) {
  return parseLinks(await requestManagementApi(`${decisionPath(complexId, housingTypeId)}?version=${version}`, 'DELETE'))
}

function decisionPath(complexId: string, housingTypeId: string) {
  return `${managementResourcePath('complexes')}/${complexId}/housing-types/${housingTypeId}/floor-plans`
}

function parseLinks(value: unknown): FloorPlanLinks {
  if (!isRecord(value) || typeof value.version !== 'number' || !Array.isArray(value.housingTypes)) {
    throw new Error('평면도 응답이 올바르지 않습니다.')
  }
  return {
    version: value.version,
    floorPlans: decodeComplexFloorPlansEnvelope({ data: value }),
    housingTypes: value.housingTypes.map(parseHousingType),
  }
}

function parseHousingType(value: unknown): LinkedHousingType {
  if (!isRecord(value) || typeof value.id !== 'number' || typeof value.name !== 'string'
    || typeof value.exclusiveArea !== 'number' || typeof value.decidedByAdmin !== 'boolean') {
    throw new Error('평면도 응답이 올바르지 않습니다.')
  }
  return { id: String(value.id), name: value.name, exclusiveArea: value.exclusiveArea, decidedByAdmin: value.decidedByAdmin }
}

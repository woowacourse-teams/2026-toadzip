import { getApiBaseUrl } from '../api/apiBaseUrl'
import { toHttpUrl } from './httpUrl.ts'
import type { ComplexFloorPlan } from './publicHousing.ts'
import { decodeComplexFloorPlansEnvelope } from './publicHousingContract.ts'
import { requestPublicHousingJson } from './publicHousingRepository.ts'

export type FindComplexFloorPlans = (complexId: string, signal: AbortSignal) => Promise<readonly ComplexFloorPlan[]>

/** 서비스가 직접 내보내는 평면도의 자리 */
const OWN_IMAGES = '/floor-plans/'

/** 단지 평면도를 받는다. 웹 주소가 아닌 그림은 화면에 걸 수 없으므로 뺀다. */
export const findComplexFloorPlans: FindComplexFloorPlans = async (complexId, signal) => {
  const payload = await requestPublicHousingJson(
    globalThis.fetch,
    `${getApiBaseUrl()}/api/v1/complexes/${encodeURIComponent(complexId)}/floor-plans`,
    signal,
  )
  return decodeComplexFloorPlansEnvelope(payload)
    .filter(({ imageUrl }) => toImageUrl(imageUrl) !== null)
    .map((plan) => ({ ...plan, perspectiveImageUrl: toImageUrl(plan.perspectiveImageUrl) }))
}

function toImageUrl(url: string | null) {
  return url?.startsWith(OWN_IMAGES) ? url : toHttpUrl(url)
}

import { createContext } from 'react'
import type { FindComplexFloorPlans } from '../../housing/complexFloorPlans.ts'
import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'

/** 단지마다 한 번만 받는다. 공고 상세에서 받은 평면도를 단지 상세에서 다시 쓴다. */
export interface ComplexFloorPlanStore {
  readonly loaded: (complexId: string) => readonly ComplexFloorPlan[] | undefined
  readonly load: FindComplexFloorPlans
}

/** 없으면 평면도를 찾지 않는다. 서버 없이 보는 로컬 화면이 그렇다. */
export const ComplexFloorPlansContext = createContext<ComplexFloorPlanStore | null>(null)

export function createComplexFloorPlanStore(find: FindComplexFloorPlans): ComplexFloorPlanStore {
  const received = new Map<string, readonly ComplexFloorPlan[]>()
  return {
    loaded: (complexId) => received.get(complexId),
    load: async (complexId, signal) => {
      const plans = await find(complexId, signal)
      received.set(complexId, plans)
      return plans
    },
  }
}

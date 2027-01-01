import { useState, type ReactNode } from 'react'
import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'
import { FloorPlanViewer, type FloorPlanHousingType } from './FloorPlanViewer.tsx'
import { hasOtherLetters } from './unitLetters.ts'
import { useComplexFloorPlans } from './useComplexFloorPlans.ts'

/** 주택형 하나의 평면도를 여는 단추에 필요한 것 */
export interface HousingTypeFloorPlans {
  readonly count: number
  readonly open: () => void
}

export interface FloorPlans {
  /** 보이는 주택형과 이어진 첫 평면도를, 없으면 목록의 첫 평면도를 연다. 평면도가 없는 단지에는 없다. */
  readonly open?: () => void
  /** 어느 평면도인지 확인되지 않은 주택형에는 없다. */
  readonly ofType: (housingTypeId: string | undefined, noticeName?: string) => HousingTypeFloorPlans | undefined
  /** 평면도가 있는지 확인하지 못했을 때만 있다. */
  readonly retry?: () => void
  readonly retrying: boolean
  readonly viewer: ReactNode
}

/** 이 주택형의 평면도인지. 서버는 단지의 이름으로 이어 주므로, 공고가 적은 형 글자가 다르면 다른 집이다. */
export function drawsHousingType({ housingTypeIds, typeName }: ComplexFloorPlan, { housingTypeId, noticeName }: Pick<FloorPlanHousingType, 'housingTypeId' | 'noticeName'>) {
  return housingTypeIds.includes(housingTypeId) && (noticeName === undefined || !hasOtherLetters(typeName, noticeName))
}

/** 단지 하나의 평면도를 찾아, 화면의 어느 자리에서 열든 같은 창으로 보인다. */
export function useFloorPlans({ complexId, complexName, housingTypes, belongs, target = null }: {
  /** null이면 아직 찾지 않는다. */
  readonly complexId: string | null
  readonly complexName: string
  /** 화면에 보이는 순서대로 */
  readonly housingTypes: readonly FloorPlanHousingType[]
  /** 단지의 평면도 가운데 이 화면에서 보일 것. 없으면 모두 보인다. */
  readonly belongs?: (plan: ComplexFloorPlan) => boolean
  /** 고른 신청 대상. 후보가 여럿이면 이름에 이 대상이 적힌 평면도를 먼저 연다. */
  readonly target?: string | null
}): FloorPlans {
  const { plans: all, retry, retrying } = useComplexFloorPlans(complexId)
  const [opened, setOpened] = useState<number | null>(null)
  const plans = belongs ? all.filter(belongs) : all
  const plansOf = (type: Pick<FloorPlanHousingType, 'housingTypeId' | 'noticeName'>) => plans.flatMap((plan, index) => drawsHousingType(plan, type) ? [index] : [])
  const namedTarget = (indexes: readonly number[]) => target === null ? undefined : indexes.find((index) => plans[index]!.typeName.includes(target))
  const linked = housingTypes.flatMap(plansOf)
  return {
    open: plans.length > 0 ? () => setOpened(namedTarget(linked) ?? namedTarget([...plans.keys()]) ?? linked[0] ?? 0) : undefined,
    ofType: (housingTypeId, noticeName) => {
      const candidates = housingTypeId === undefined ? [] : plansOf({ housingTypeId, noticeName })
      if (candidates.length === 0) return undefined
      return { count: candidates.length, open: () => setOpened(namedTarget(candidates) ?? candidates[0]!) }
    },
    retry,
    retrying,
    viewer: opened !== null && opened < plans.length && <FloorPlanViewer plans={plans} initialIndex={opened}
      complexName={complexName} housingTypes={housingTypes} onClose={() => setOpened(null)} />,
  }
}

import { useCallback, useContext, useEffect, useState } from 'react'
import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'
import { ComplexFloorPlansContext } from './ComplexFloorPlansContext.ts'

interface ComplexFloorPlansState {
  /** 받는 중이거나 받지 못했거나 평면도가 없으면 비어 있다. */
  readonly plans: readonly ComplexFloorPlan[]
  /** 받지 못했을 때만 있다. 다시 받는 동안에도 남아 있다. */
  readonly retry?: () => void
  readonly retrying: boolean
}

const NONE: readonly ComplexFloorPlan[] = []

/** 단지의 평면도를 받는다. `complexId`가 null이면 아직 받지 않는다. */
export function useComplexFloorPlans(complexId: string | null): ComplexFloorPlansState {
  const store = useContext(ComplexFloorPlansContext)
  const [attempt, setAttempt] = useState(0)
  const [settled, setSettled] = useState<{ readonly complexId: string; readonly attempt: number; readonly failed: boolean } | null>(null)
  const retry = useCallback(() => setAttempt((count) => count + 1), [])

  useEffect(() => {
    if (complexId === null || store === null || store.loaded(complexId)) return
    const controller = new AbortController()
    const settle = (failed: boolean) => {
      if (!controller.signal.aborted) setSettled({ complexId, attempt, failed })
    }
    store.load(complexId, controller.signal).then(() => settle(false), () => settle(true))
    return () => controller.abort()
  }, [attempt, complexId, store])

  if (complexId === null) return { plans: NONE, retrying: false }
  if (settled?.complexId === complexId && settled.failed) return { plans: NONE, retry, retrying: settled.attempt !== attempt }
  return { plans: store?.loaded(complexId) ?? NONE, retrying: false }
}

import { useCallback, useEffect, useState } from 'react'
import { useConditions } from '../../user/conditions/ConditionsContext'
import type { AnnouncementRef, ComparisonView } from '../../user/conditions/conditionsModel'

interface ComparisonState {
  readonly key: string
  readonly revision: number
  readonly view: ComparisonView | null
  readonly status: 'loading' | 'ready' | 'error'
}

/**
 * 지금 회원·정보 버전·공고에 대한 응답만 보인다.
 * 정보를 저장하면 버전이 바뀌어 이전 판정을 바로 치우고, 재판정이 끝나 갱신 번호만 오르면 같은 정보의 판정이므로 새 응답이 올 때까지 둔다.
 */
export function useConditionComparison(ref: AnnouncementRef | null) {
  const { repository, revision, mode, sessionKey, stored } = useConditions()
  const active = ref !== null && mode === 'member'
  const key = `${sessionKey ?? ''}:${ref?.announcementId ?? ''}:${ref?.region ?? ''}:${stored?.version ?? 0}`
  const [state, setState] = useState<ComparisonState | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    if (!active || !ref) return
    const controller = new AbortController()
    let timer: ReturnType<typeof setTimeout>
    setState((current) => current?.key === key && current.view ? current : { key, revision, view: null, status: 'loading' })
    const refresh = async () => {
      try {
        const view = await repository.loadComparison(ref, controller.signal)
        if (controller.signal.aborted) return
        // A corrected announcement may have a different ID. The request key owns this response.
        setState({ key, revision, view, status: 'ready' })
        timer = setTimeout(() => { void refresh() }, view.freshness === 'RECHECKING' ? 1500 : 30_000)
      } catch {
        if (!controller.signal.aborted) setState({ key, revision, view: null, status: 'error' })
      }
    }
    void refresh()
    return () => { controller.abort(); clearTimeout(timer) }
  }, [active, ref, repository, revision, key, attempt])

  const retry = useCallback(() => setAttempt((value) => value + 1), [])
  const current = active && state?.key === key ? state : null
  return { status: current?.status ?? 'loading', view: current?.view ?? null, loadedRevision: current?.revision ?? 0, retry }
}

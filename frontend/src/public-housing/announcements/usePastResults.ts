import { useEffect, useState } from 'react'
import { fetchPastResults, type PastResults } from './pastResults.ts'

/** 매입임대 공고의 지난 모집 결과. 받는 중이면 undefined, 받지 못했거나 견줄 모집이 없으면 null이다. */
export function usePastResults(announcementId: string, recruitsHomes: boolean): PastResults | null | undefined {
  const [loaded, setLoaded] = useState<{ readonly announcementId: string, readonly results: PastResults | null } | null>(null)
  useEffect(() => {
    if (!recruitsHomes) return
    const controller = new AbortController()
    const settle = (results: PastResults | null) => { if (!controller.signal.aborted) setLoaded({ announcementId, results }) }
    fetchPastResults(announcementId, controller.signal).then(settle, () => settle(null))
    return () => controller.abort()
  }, [announcementId, recruitsHomes])
  if (!recruitsHomes) return null
  return loaded?.announcementId === announcementId ? loaded.results : undefined
}

import { useEffect, useState } from 'react'
import { fetchEligibilityGuide, type EligibilityGuide } from './eligibilityGuide'

/** 공고의 신청자격 안내. 아직 받는 중이거나 받지 못했으면 null이고, 그동안 화면은 공급표에 적힌 자격 문장을 보인다. */
export function useEligibilityGuide(announcementId: string) {
  const [loaded, setLoaded] = useState<{ announcementId: string, guide: EligibilityGuide | null } | null>(null)
  useEffect(() => {
    const controller = new AbortController()
    fetchEligibilityGuide(announcementId, controller.signal).then(
      (guide) => { if (!controller.signal.aborted) setLoaded({ announcementId, guide }) },
      () => { if (!controller.signal.aborted) setLoaded({ announcementId, guide: null }) })
    return () => controller.abort()
  }, [announcementId])
  return loaded?.announcementId === announcementId ? loaded.guide : null
}

import { useEffect, useState } from 'react'
import { fetchEligibilityGuide, type EligibilityGuide } from './eligibilityGuide'

/**
 * 공고의 신청자격 안내. 정리한 자격이 없는 공고면 guide가 null이고, 받는 중이거나 받지 못해 있는지 모르면 undefined다.
 * 받지 못했으면 failed가 참이다.
 */
export function useEligibilityGuide(announcementId: string): { readonly guide: EligibilityGuide | null | undefined, readonly failed: boolean } {
  const [loaded, setLoaded] = useState<{ readonly announcementId: string, readonly guide: EligibilityGuide | null | undefined } | null>(null)
  useEffect(() => {
    const controller = new AbortController()
    const settle = (guide: EligibilityGuide | null | undefined) => { if (!controller.signal.aborted) setLoaded({ announcementId, guide }) }
    fetchEligibilityGuide(announcementId, controller.signal).then(settle, () => settle(undefined))
    return () => controller.abort()
  }, [announcementId])
  const settled = loaded?.announcementId === announcementId
  return { guide: settled ? loaded.guide : undefined, failed: settled && loaded.guide === undefined }
}

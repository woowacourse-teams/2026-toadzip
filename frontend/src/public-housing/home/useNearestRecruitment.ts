import { useEffect, useState } from 'react'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import type { PublicHousingRepository } from '../../housing/publicHousingRepository.ts'

interface NearestRecruitment {
  readonly nearest: AnnouncementListItem | null
  readonly totalCount: number
  /** 그중 지금 접수를 받는 공고 수 */
  readonly applyingCount: number
}

/**
 * 모집중인 공고 수와 날짜가 가장 가까운 공고. 목록은 접수중을 먼저 두므로, 상태마다 첫 공고를 받아 남은 날을 견준다.
 * 실패해도 지도는 쓸 수 있으므로 오류를 따로 보이지 않고 공고 안내만 뺀다.
 */
export function useNearestRecruitment(repository: PublicHousingRepository) {
  const [result, setResult] = useState<NearestRecruitment>({ nearest: null, totalCount: 0, applyingCount: 0 })
  useEffect(() => {
    const controller = new AbortController()
    Promise.all((['APPLYING', 'BEFORE_APPLICATION'] as const).map((status) =>
      repository.findAnnouncementPage(null, 1, controller.signal, { applicationStatuses: [status] })))
      .then((pages) => {
        if (controller.signal.aborted) return
        const firsts = pages.flatMap(({ items }) => items.slice(0, 1))
        setResult({
          nearest: firsts.toSorted((left, right) => (left.dDay ?? Infinity) - (right.dDay ?? Infinity))[0] ?? null,
          totalCount: pages.reduce((sum, page) => sum + (page.totalCount ?? 0), 0),
          applyingCount: pages[0].totalCount ?? 0,
        })
      })
      .catch(() => undefined)
    return () => controller.abort()
  }, [repository])
  return result
}

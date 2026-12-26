import { useEffect, useState } from 'react'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import type { AnnouncementSearchFilters, PublicHousingRepository } from '../../housing/publicHousingRepository.ts'
import { findEveryAnnouncement } from './findEveryAnnouncement.ts'

const NONE: readonly AnnouncementListItem[] = []
/** 덧붙일 소식 때문에 원래 목록을 이보다 오래 붙잡지 않는다. */
const SETTLE_LIMIT_MS = 1_000

/**
 * 조건에 맞는 모집중 공고를 모두 받는다. 목록을 보이는 것이 아니라 단지 목록과 검색 결과에 모집 소식을 덧붙이는 데 쓴다.
 * 조건이 null이면 묻지 않는다. 실패해도 원래 화면은 쓸 수 있으므로 오류를 따로 보이지 않는다.
 * `settled`는 더 기다릴 것이 없다는 뜻이다. 목록이 뜬 뒤 소식이 끼어들어 밀리지 않도록 이때 함께 그린다.
 */
export function useRecruitingAnnouncements(repository: PublicHousingRepository, filters: AnnouncementSearchFilters | null) {
  const key = filters === null ? null : JSON.stringify(filters)
  const [result, setResult] = useState<{ readonly key: string; readonly items: readonly AnnouncementListItem[] } | null>(null)
  const [settledKey, setSettledKey] = useState<string | null>(null)
  useEffect(() => {
    if (key === null) return
    const controller = new AbortController()
    const limit = window.setTimeout(() => setSettledKey(key), SETTLE_LIMIT_MS)
    findEveryAnnouncement(repository, controller.signal, {
      ...JSON.parse(key) as AnnouncementSearchFilters, applicationStatuses: ['APPLYING', 'BEFORE_APPLICATION'],
    }).then((items) => {
      if (!controller.signal.aborted) setResult({ key, items })
    }).catch(() => undefined).finally(() => {
      window.clearTimeout(limit)
      if (!controller.signal.aborted) setSettledKey(key)
    })
    return () => {
      window.clearTimeout(limit)
      controller.abort()
    }
  }, [repository, key])
  return {
    items: result !== null && result.key === key ? result.items : NONE,
    settled: key === null || settledKey === key || result?.key === key,
  }
}

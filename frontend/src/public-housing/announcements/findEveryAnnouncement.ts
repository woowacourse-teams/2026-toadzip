import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import type { AnnouncementSearchFilters, PublicHousingRepository } from '../../housing/publicHousingRepository.ts'

/** 서버가 한 번에 주는 가장 많은 공고 수 */
export const LARGEST_PAGE_SIZE = 50

/** 조건에 맞는 공고를 끝까지 받는다. 수십 건인 모집중 공고에만 쓴다. */
export async function findEveryAnnouncement(
  repository: PublicHousingRepository, signal: AbortSignal, filters: AnnouncementSearchFilters,
): Promise<readonly AnnouncementListItem[]> {
  const found = new Map<string, AnnouncementListItem>()
  let cursor: string | null = null
  do {
    const known = found.size
    const page = await repository.findAnnouncementPage(cursor, LARGEST_PAGE_SIZE, signal, filters)
    page.items.forEach((item) => found.set(item.announcementId, item))
    // 새 공고가 없는데 다음 쪽이 있다고 하면 끝없이 묻게 되므로 멈춘다.
    cursor = page.hasNext && found.size > known ? page.nextCursor : null
  } while (cursor !== null)
  return [...found.values()]
}

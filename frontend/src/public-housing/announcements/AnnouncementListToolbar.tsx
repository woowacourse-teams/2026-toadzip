import type { AnnouncementSearchFilters } from '../../housing/publicHousingRepository.ts'
import styles from './AnnouncementListToolbar.module.css'
import { AnnouncementSortOptions } from './AnnouncementSortOptions'

/** 목록과 달력을 바꾸고, 목록일 때는 순서를 고른다. 달력은 날짜 순서뿐이라 정렬을 두지 않는다. */
export function AnnouncementListToolbar({ calendar, sort, onCalendarChange, onSortChange }: {
  readonly calendar: boolean
  readonly sort: AnnouncementSearchFilters['sort']
  readonly onCalendarChange: (calendar: boolean) => void
  readonly onSortChange: (sort: AnnouncementSearchFilters['sort']) => void
}) {
  return (
    <div className={styles.toolbar}>
      <div className={styles.views} role="group" aria-label="공고 보기 방식">
        <button type="button" className={styles.view} aria-pressed={!calendar} onClick={() => onCalendarChange(false)}>목록</button>
        <button type="button" className={styles.view} aria-pressed={calendar} onClick={() => onCalendarChange(true)}>달력</button>
      </div>
      {!calendar && <AnnouncementSortOptions sort={sort} onChange={onSortChange} />}
    </div>
  )
}

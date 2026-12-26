import type { ReactNode } from 'react'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { type AnnouncementGrouping, groupAnnouncementsByDate } from './announcementDateGroups'
import styles from './AnnouncementDateGroupList.module.css'

/** 공고를 날짜 제목 아래에 묶어 보인다. 제목은 스크롤하는 동안 위에 붙어 지금 보는 날짜를 알려 준다. */
export function AnnouncementDateGroupList({ items, grouping, renderItem }: {
  readonly items: readonly AnnouncementListItem[]
  /** null이면 묶지 않고 한 목록으로 보인다. */
  readonly grouping: AnnouncementGrouping | null
  readonly renderItem: (announcement: AnnouncementListItem) => ReactNode
}) {
  const list = (announcements: readonly AnnouncementListItem[]) => <ul className={styles.items}>
    {announcements.map((announcement) => <li key={announcement.announcementId}>{renderItem(announcement)}</li>)}
  </ul>
  if (grouping === null) return <div data-flush>{list(items)}</div>

  return <div data-flush>{groupAnnouncementsByDate(items, grouping).map((group) => (
    <section key={group.key} className={styles.group} aria-label={group.title}>
      <h3 className={styles.heading} data-urgent={group.urgent || undefined}>
        <span className={styles.date}>{group.title}</span>
        {group.note && <span className={styles.note}>{group.note}</span>}
      </h3>
      {list(group.items)}
    </section>
  ))}</div>
}

import type { ReactNode } from 'react'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { type AnnouncementDateGroup, type AnnouncementGrouping, groupAnnouncementsByDate } from './announcementDateGroups'
import styles from './AnnouncementDateGroupList.module.css'

/** 공고를 날짜 제목 아래에 묶어 보인다. 제목은 스크롤하는 동안 위에 붙어 지금 보는 날짜를 알려 준다. */
export function AnnouncementDateGroupList({ items, grouping, renderItem }: {
  readonly items: readonly AnnouncementListItem[]
  /** null이면 묶지 않고 한 목록으로 보인다. */
  readonly grouping: AnnouncementGrouping | null
  readonly renderItem: (announcement: AnnouncementListItem) => ReactNode
}) {
  return <div data-flush>
    {grouping === null ? <Items items={items} renderItem={renderItem} />
      : groupAnnouncementsByDate(items, grouping).map((group) => <AnnouncementDateSection key={group.key} group={group} renderItem={renderItem} />)}
  </div>
}

/** 날짜 제목과 그 아래 공고 */
export function AnnouncementDateSection({ group, renderItem }: {
  readonly group: AnnouncementDateGroup
  readonly renderItem: (announcement: AnnouncementListItem) => ReactNode
}) {
  return (
    <section className={styles.group} aria-label={group.title}>
      <h3 className={styles.heading} data-urgent={group.urgent || undefined}>
        <span className={styles.date}>{group.title}</span>
        {group.note && <span className={styles.note}>{group.note}</span>}
      </h3>
      <Items items={group.items} renderItem={renderItem} />
    </section>
  )
}

function Items({ items, renderItem }: {
  readonly items: readonly AnnouncementListItem[]
  readonly renderItem: (announcement: AnnouncementListItem) => ReactNode
}) {
  return <ul className={styles.items}>
    {items.map((announcement) => <li key={announcement.announcementId}>{renderItem(announcement)}</li>)}
  </ul>
}

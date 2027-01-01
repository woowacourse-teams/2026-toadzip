import { daysUntil, isoDate } from '../../housing/applicationNotice.ts'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { yearPrefix } from '../../housing/yearPrefix.ts'

export interface AnnouncementDateGroup {
  readonly key: string
  readonly title: string
  /** '12월 23일 수요일'처럼 제목 옆에 붙는 말 */
  readonly note: string | null
  /** 오늘·내일 마감 */
  readonly urgent: boolean
  readonly items: readonly AnnouncementListItem[]
}

/**
 * 목록 정렬에 맞는 묶음 기준.
 * schedule: 마감 임박순이라 마감일로 묶는다. published: 최신순이라 공고일로 묶는다.
 */
export type AnnouncementGrouping = 'schedule' | 'published'

/** 마감일이 빠른 순서. 같은 날이면 지금 신청할 수 있는 공고, 접수가 먼저 시작하는 공고부터 둔다. */
export function sortByDeadline(items: readonly AnnouncementListItem[]) {
  const order = (item: AnnouncementListItem) => [
    item.applicationEndAt?.slice(0, 10) ?? UNKNOWN_DATE,
    item.applicationStatus === 'APPLYING' ? '0' : '1',
    item.applicationStartAt?.slice(0, 10) ?? UNKNOWN_DATE,
  ].join()
  return items.toSorted((left, right) => order(left).localeCompare(order(right)))
}

/** 날짜를 모르는 공고는 맨 뒤에 둔다. */
const UNKNOWN_DATE = '9999-12-31'

/** 받은 순서를 바꾸지 않고, 제목이 같은 이웃 공고를 묶는다. */
export function groupAnnouncementsByDate(
  items: readonly AnnouncementListItem[],
  grouping: AnnouncementGrouping,
): AnnouncementDateGroup[] {
  const groups: { key: string; items: AnnouncementListItem[] }[] = []
  for (const item of items) {
    const key = grouping === 'published' ? item.publishedAt ?? '' : item.applicationEndAt?.slice(0, 10) ?? ''
    const last = groups.at(-1)
    if (last?.key === key) last.items.push(item)
    else groups.push({ key, items: [item] })
  }
  return groups.map((group, index) => ({
    ...(grouping === 'published' ? publishedHeading(group.items[0]) : scheduleHeading(group.items[0])),
    // 기준 날짜가 같은 묶음이 떨어져 다시 나와도 key가 겹치지 않게 한다.
    key: `${index}:${group.key}`,
    items: group.items,
  }))
}

type DateHeading = Omit<AnnouncementDateGroup, 'key' | 'items'>

/** 접수가 시작됐는지와 상관없이 마감일이 제목이다. 접수 시작은 공고마다 배지로 알린다. */
function scheduleHeading({ applicationEndAt }: AnnouncementListItem): DateHeading {
  const heading = dayHeading(applicationEndAt, '마감')
  return heading ? { ...heading, urgent: heading.note !== null } : { urgent: false, title: '마감일은 공고문에서 확인', note: null }
}

/** 오늘과 내일은 말로 적고 날짜를 옆에 붙인다. 날짜를 모르면 null */
export function dayHeading(value: string | null, what: string): Omit<DateHeading, 'urgent'> | null {
  const date = parseLocalDate(value)
  if (value === null || date === null) return null
  const days = daysUntil(value)
  return days === 0 || days === 1
    ? { title: `${days === 0 ? '오늘' : '내일'} ${what}`, note: dayLabel(date, true) }
    : { title: `${dayLabel(date)} ${what}`, note: null }
}

function publishedHeading(item: AnnouncementListItem): DateHeading {
  const date = parseLocalDate(item.publishedAt)
  return { urgent: false, title: date ? `${dayLabel(date)} 게시` : '게시일은 공고문에서 확인', note: date && weekday(date) }
}

export function parseLocalDate(value: string | null) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value ?? '')
  if (!match) return null
  const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]))
  return date.getMonth() === Number(match[2]) - 1 ? date : null
}

export function weekday(date: Date) {
  return `${'일월화수목금토'[date.getDay()]}요일`
}

export function dayLabel(date: Date, withWeekday = false) {
  const day = `${yearPrefix(isoDate(date))}${date.getMonth() + 1}월 ${date.getDate()}일`
  return withWeekday ? `${day} ${weekday(date)}` : day
}

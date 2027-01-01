import { isoDate } from '../../housing/applicationNotice.ts'
import type { AnnouncementCalendarEvent, AnnouncementListItem } from '../../housing/publicHousing.ts'
import { type AnnouncementDateGroup, dayHeading, parseLocalDate, weekday } from './announcementDateGroups.ts'

/** 하루에 여럿이면 놓치면 안 되는 것부터 이 순서로 적는다. short는 좁은 날짜 칸에 적는 말이다. */
const MARKS = [
  { mark: 'end', short: '마감', label: '마감' },
  { mark: 'start', short: '시작', label: '접수 시작' },
  { mark: 'submission', short: '제출', label: '서류 제출 마감' },
  { mark: 'target', short: '발표', label: '서류 대상자 발표' },
  { mark: 'winner', short: '당첨', label: '당첨 발표' },
] as const

type Mark = (typeof MARKS)[number]['mark']

export interface CalendarDayMark {
  readonly mark: Mark
  readonly short: string
  readonly label: string
  readonly items: readonly AnnouncementListItem[]
  /** 공고마다 이날에 놓인 까닭이 된 일정 */
  readonly events: ReadonlyMap<string, readonly AnnouncementCalendarEvent[]>
}

export interface AnnouncementCalendar {
  /** 일정이 있는 날짜('2026-12-30')만 빠른 순서로 담는다. */
  readonly days: ReadonlyMap<string, readonly CalendarDayMark[]>
  /** 앞으로 남은 날짜를 하나도 몰라 달력에 놓지 못한 공고 */
  readonly undated: readonly AnnouncementListItem[]
}

export interface CalendarDayGroup extends AnnouncementDateGroup {
  readonly events: CalendarDayMark['events']
}

/** 접수는 시작일과 마감일에, 서류 제출은 내야 하는 마지막 날에 놓는다. 하루만 받는 접수는 마감에만 둔다. */
function placesOf({ kind, startAt, endAt }: AnnouncementCalendarEvent): readonly (readonly [Mark, string])[] {
  switch (kind) {
    case 'APPLICATION': return startAt.slice(0, 10) === endAt.slice(0, 10) ? [['end', endAt]] : [['start', startAt], ['end', endAt]]
    case 'DOCUMENT_TARGET_ANNOUNCEMENT': return [['target', startAt]]
    case 'DOCUMENT_SUBMISSION': return [['submission', endAt]]
    case 'WINNER_ANNOUNCEMENT': return [['winner', startAt]]
    default: return []
  }
}

/** 하루 안에서 먼저 오는 것부터. 자정은 시각을 모르는 날짜라 뒤에 둔다. */
const clockOf = (at: string) => at.slice(11).startsWith('00:00') ? '24:00' : at.slice(11)

/** 오늘부터의 일정을 날짜에 놓는다. 단지나 순위마다 접수일이 다른 공고는 그 날짜마다 놓는다. */
export function announcementCalendar(items: readonly AnnouncementListItem[], today = isoDate(new Date())): AnnouncementCalendar {
  const places = items.flatMap((item) => item.calendarEvents.flatMap((event) =>
    placesOf(event).map(([mark, at]) => ({ item, event, mark, day: at.slice(0, 10), clock: clockOf(at) }))))
    .filter(({ day }) => parseLocalDate(day) !== null && day >= today)
    .toSorted((left, right) => left.day.localeCompare(right.day) || left.clock.localeCompare(right.clock))
  const days = new Map<string, CalendarDayMark[]>()
  for (const day of new Set(places.map((place) => place.day))) {
    days.set(day, MARKS.flatMap((mark) => {
      const events = new Map<AnnouncementListItem, AnnouncementCalendarEvent[]>()
      for (const { item, event } of places.filter((place) => place.day === day && place.mark === mark.mark)) {
        events.set(item, [...events.get(item) ?? [], event])
      }
      return events.size === 0 ? [] : [{ ...mark, items: [...events.keys()], events: new Map([...events].map(([item, found]) => [item.announcementId, found])) }]
    }))
  }
  const dated = new Set(places.map(({ item }) => item))
  return { days, undated: items.filter((item) => !dated.has(item)) }
}

/** 고른 날짜의 공고를 일정 종류마다 묶는다. */
export function calendarDayGroups(day: string, marks: readonly CalendarDayMark[]): CalendarDayGroup[] {
  return marks.map(({ mark, label, items, events }) => {
    const { title, note } = dayHeading(day, label)!
    return {
      key: `${day}:${mark}`, title: `${title} ${items.length}건`, note: note ?? weekday(parseLocalDate(day)!),
      urgent: mark === 'end' && note !== null, items, events,
    }
  })
}

/** 일요일부터 시작하는 한 달의 줄. 앞뒤 달의 날짜로 줄을 채우고, 다 지난 주는 놓을 일정이 없어 뺀다. */
export function calendarWeeks(month: string, today = isoDate(new Date())): string[][] {
  const first = parseLocalDate(`${month}-01`)!
  const weeks = Math.ceil((first.getDay() + new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate()) / 7)
  return Array.from({ length: weeks }, (_, week) => Array.from({ length: 7 }, (_, weekday) =>
    isoDate(new Date(first.getFullYear(), first.getMonth(), 1 - first.getDay() + week * 7 + weekday))))
    .filter((week) => week.at(-1)! >= today)
}

/** '2026-12'에서 한 달 뒤는 '2027-01' */
export function shiftMonth(month: string, step: number): string {
  const first = parseLocalDate(`${month}-01`)!
  return isoDate(new Date(first.getFullYear(), first.getMonth() + step, 1)).slice(0, 7)
}

import { type ReactNode, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { IconButton } from '../../design-system/components/IconButton'
import { isoDate } from '../../housing/applicationNotice.ts'
import type { AnnouncementCalendarEvent, AnnouncementListItem } from '../../housing/publicHousing.ts'
import { announcementCalendar, type CalendarDayMark, calendarDayGroups, calendarWeeks, shiftMonth } from './announcementCalendar.ts'
import { AnnouncementDateSection } from './AnnouncementDateGroupList'
import { dayLabel, parseLocalDate } from './announcementDateGroups.ts'
import { heightKeepingScroll, revealResults } from './calendarScroll.ts'
import styles from './AnnouncementCalendarView.module.css'

const WEEKDAYS = [...'일월화수목금토']

/** 보고 있는 달과 고른 날짜. 날짜를 고르지 않고 달만 넘겼으면 day가 null이다. */
export interface CalendarPosition {
  readonly month: string
  readonly day: string | null
}

/** 공고를 한 달 달력에 놓고, 고른 날짜의 공고를 아래에 보인다. 처음에는 가장 가까운 일정이 골라져 있다. */
export function AnnouncementCalendarView({ items, position, onMove, renderItem }: {
  readonly items: readonly AnnouncementListItem[]
  /** 아직 고르지 않았으면 null */
  readonly position: CalendarPosition | null
  readonly onMove: (position: CalendarPosition) => void
  /** events는 고른 날짜에 놓인 까닭이 된 일정이다. */
  readonly renderItem: (announcement: AnnouncementListItem, events?: readonly AnnouncementCalendarEvent[]) => ReactNode
}) {
  const { days, undated } = useMemo(() => announcementCalendar(items), [items])
  const rootRef = useRef<HTMLDivElement>(null)
  const monthRef = useRef<HTMLHeadingElement>(null)
  const dayPressedRef = useRef(false)
  const [height, setHeight] = useState(0)

  const dates = [...days.keys()]
  const firstMonth = dates[0]?.slice(0, 7)
  const lastMonth = dates.at(-1)?.slice(0, 7)
  const today = isoDate(new Date())

  useLayoutEffect(() => {
    if (dayPressedRef.current && rootRef.current) revealResults(rootRef.current)
    dayPressedRef.current = false
  })

  // 날짜가 적은 날로 옮겨 목록이 짧아져도 보던 자리가 위로 튀지 않게 한다.
  const move = (next: CalendarPosition) => {
    if (rootRef.current) setHeight(heightKeepingScroll(rootRef.current))
    onMove(next)
  }

  let calendar: ReactNode = null
  if (firstMonth !== undefined && lastMonth !== undefined) {
    // 필터를 바꿔 보던 달이 일정이 있는 기간을 벗어나면 가장 가까운 달로 옮긴다.
    const month = [firstMonth, position?.month ?? firstMonth, lastMonth].toSorted()[1]!
    const monthDates = dates.filter((day) => day.startsWith(month))
    const selected = monthDates.find((day) => day >= (position?.day ?? '')) ?? monthDates.at(-1)
    const turn = (step: number) => {
      const next = shiftMonth(month, step)
      move({ month: next, day: null })
      // 끝 달에서는 누른 단추가 꺼지므로 포커스를 달 이름에 남긴다.
      if (next === firstMonth || next === lastMonth) monthRef.current?.focus()
    }
    calendar = <>
      <div className={styles.calendar}>
        <div className={styles.header}>
          <IconButton label="이전 달" disabled={month === firstMonth} onClick={() => turn(-1)}><Icon name="left" /></IconButton>
          <h3 ref={monthRef} tabIndex={-1} className={styles.month} aria-live="polite">{`${Number(month.slice(0, 4))}년 ${Number(month.slice(5))}월`}</h3>
          <IconButton label="다음 달" disabled={month === lastMonth} onClick={() => turn(1)}><Icon name="right" /></IconButton>
        </div>
        <table className={styles.table}>
          <thead><tr>{WEEKDAYS.map((weekday) => <th key={weekday} scope="col">{weekday}</th>)}</tr></thead>
          <tbody key={month}>{calendarWeeks(month).map((week) => (
            <tr key={week[0]}>{week.map((day) => (
              <td key={day}><Day day={day} marks={days.get(day)} today={day === today} muted={day < today || !day.startsWith(month)}
                selected={day === selected} onSelect={() => { dayPressedRef.current = true; move({ month: day.slice(0, 7), day }) }} /></td>
            ))}</tr>
          ))}</tbody>
        </table>
      </div>
      <div key={selected ?? month} className={styles.results}>
        {selected === undefined ? <p className={styles.none}>{Number(month.slice(5))}월에는 일정이 없어요</p>
          : calendarDayGroups(selected, days.get(selected) ?? []).map((group) => <AnnouncementDateSection key={group.key} group={group}
            renderItem={(announcement) => renderItem(announcement, group.events.get(announcement.announcementId))} />)}
      </div>
    </>
  }

  return (
    <div ref={rootRef} data-flush style={{ minHeight: height }}>
      {calendar}
      {undated.length > 0 && <AnnouncementDateSection renderItem={(announcement) => renderItem(announcement)}
        group={{ key: 'undated', title: '일정은 공고문에서 확인', note: null, urgent: false, items: undated }} />}
    </div>
  )
}

function Day({ day, marks, today, muted, selected, onSelect }: {
  readonly day: string
  readonly marks: readonly CalendarDayMark[] | undefined
  readonly today: boolean
  /** 지난 날짜와 앞뒤 달의 날짜 */
  readonly muted: boolean
  readonly selected: boolean
  readonly onSelect: () => void
}) {
  const number = <span className={styles.number} data-today={today || undefined}>{Number(day.slice(8))}</span>
  if (marks === undefined) return <span className={styles.empty} data-muted={muted || undefined}>{number}</span>
  const summary = marks.map(({ label, items }) => `${label} ${items.length}건`).join(', ')
  return (
    <button type="button" className={styles.day} data-muted={muted || undefined} aria-pressed={selected} aria-current={today ? 'date' : undefined}
      aria-label={`${dayLabel(parseLocalDate(day)!, true)}, ${summary}`} onClick={onSelect}>
      {number}
      {marks.map(({ mark, short, items }) => <span key={mark} className={styles.event} data-mark={mark}>{short} {items.length}</span>)}
    </button>
  )
}

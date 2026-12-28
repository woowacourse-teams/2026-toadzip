import { fireEvent, render, screen, within } from '@testing-library/react'
import { useState } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AnnouncementCalendarEvent, AnnouncementListItem } from '../../housing/publicHousing.ts'
import { AnnouncementCalendarView, type CalendarPosition } from './AnnouncementCalendarView'

const event = (kind: string, name: string, startAt: string, endAt = startAt): AnnouncementCalendarEvent => ({ kind, name, startAt: `${startAt}T00:00:00`, endAt: `${endAt}T00:00:00` })
const item = (announcementId: string, ...calendarEvents: readonly AnnouncementCalendarEvent[]) => ({ announcementId, calendarEvents }) as unknown as AnnouncementListItem
const WINNER = event('WINNER_ANNOUNCEMENT', '당첨 발표', '2027-03-15')
const ITEMS = [item('1', event('APPLICATION', '접수', '2026-12-20', '2026-12-30'), WINNER), item('2', event('APPLICATION', '접수', '2026-12-30', '2027-01-06'), WINNER)]

function Calendar({ items, shown = true }: { readonly items: readonly AnnouncementListItem[]; readonly shown?: boolean }) {
  const [position, setPosition] = useState<CalendarPosition | null>(null)
  return shown && <AnnouncementCalendarView items={items} position={position} onMove={setPosition}
    renderItem={({ announcementId }, events) => `공고 ${announcementId} ${events?.map(({ name }) => name).join() ?? ''}`.trim()} />
}
const listed = () => screen.getAllByRole('heading', { level: 3 }).slice(1)
  .map((heading) => [heading.textContent, within(heading.closest('section')!).getAllByRole('listitem').map((entry) => entry.textContent)])

beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 11, 28) }) })
afterEach(() => { vi.useRealTimers() })

describe('AnnouncementCalendarView', () => {
  it('가장 가까운 일정을 골라 두고, 고른 날짜의 공고를 종류마다 묶어 그날의 일정과 함께 보인다', () => {
    render(<Calendar items={ITEMS} />)
    expect(screen.getByRole('heading', { name: '2026년 12월' })).toBeVisible()
    expect(screen.getByRole('button', { name: '12월 30일 수요일, 마감 1건, 접수 시작 1건' })).toHaveAttribute('aria-pressed', 'true')
    expect(listed()).toEqual([['12월 30일 마감 1건수요일', ['공고 1 접수']], ['12월 30일 접수 시작 1건수요일', ['공고 2 접수']]])
    expect(screen.queryByRole('button', { name: /12월 31일/ })).not.toBeInTheDocument()
  })

  it('일정이 없는 달도 건너뛰지 않고, 끝 달에서는 포커스를 달 이름에 남긴다', () => {
    render(<Calendar items={ITEMS} />)
    expect(screen.getByRole('button', { name: '이전 달' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: '다음 달' }))
    expect(listed()).toEqual([['내년 1월 6일 마감 1건수요일', ['공고 2 접수']]])
    fireEvent.click(screen.getByRole('button', { name: '다음 달' }))
    expect(screen.getByRole('heading', { name: '2027년 2월' })).toBeVisible()
    expect(screen.getByText('2월에는 일정이 없어요')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '다음 달' }))
    expect(listed()).toEqual([['내년 3월 15일 당첨 발표 2건월요일', ['공고 1 당첨 발표', '공고 2 당첨 발표']]])
    expect(screen.getByRole('button', { name: '다음 달' })).toBeDisabled()
    expect(screen.getByRole('heading', { name: '2027년 3월' })).toHaveFocus()
  })

  it('이번 달 마지막 줄에 이어진 다음 달 날짜를 누르면 그 달로 넘어간다', () => {
    render(<Calendar items={[ITEMS[0]!, item('3', event('APPLICATION', '접수', '2027-01-02'))]} />)
    fireEvent.click(screen.getByRole('button', { name: '내년 1월 2일 토요일, 마감 1건' }))
    expect(screen.getByRole('heading', { name: '2027년 1월' })).toBeVisible()
    expect(listed()).toEqual([['내년 1월 2일 마감 1건토요일', ['공고 3 접수']]])
  })

  it('달력을 닫았다 다시 열어도 보던 달과 날짜를 지킨다', () => {
    const { rerender } = render(<Calendar items={ITEMS} />)
    fireEvent.click(screen.getByRole('button', { name: '다음 달' }))
    rerender(<Calendar items={ITEMS} shown={false} />)
    rerender(<Calendar items={ITEMS} />)
    expect(screen.getByRole('button', { name: /1월 6일/ })).toHaveAttribute('aria-pressed', 'true')
  })

  it('필터를 바꿔 보던 달이 남은 일정보다 뒤면 가장 가까운 달로 옮긴다', () => {
    const { rerender } = render(<Calendar items={ITEMS} />)
    for (let month = 0; month < 3; month += 1) fireEvent.click(screen.getByRole('button', { name: '다음 달' }))
    rerender(<Calendar items={[item('1', event('APPLICATION', '접수', '2026-12-20', '2026-12-30'))]} />)
    expect(listed()).toEqual([['12월 30일 마감 1건수요일', ['공고 1 접수']]])
  })

  it('날짜를 모르는 공고는 달력 아래에 따로 남긴다', () => {
    render(<Calendar items={[ITEMS[0]!, item('3')]} />)
    expect(listed().at(-1)).toEqual(['일정은 공고문에서 확인', ['공고 3']])
  })
})

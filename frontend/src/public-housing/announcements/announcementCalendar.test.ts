import { describe, expect, it } from 'vitest'
import type { AnnouncementCalendarEvent, AnnouncementListItem } from '../../housing/publicHousing.ts'
import { announcementCalendar, calendarWeeks, shiftMonth } from './announcementCalendar.ts'

const TODAY = '2026-12-28'
const event = (kind: string, name: string, startAt: string, endAt = startAt): AnnouncementCalendarEvent => ({ kind, name, startAt: `${startAt}T00:00:00`, endAt: `${endAt}T00:00:00` })
const apply = (startAt: string, endAt?: string, name = '접수') => event('APPLICATION', name, startAt, endAt)
const item = (announcementId: string, ...calendarEvents: readonly AnnouncementCalendarEvent[]) => ({ announcementId, calendarEvents }) as unknown as AnnouncementListItem
const placed = (items: readonly AnnouncementListItem[]) => [...announcementCalendar(items, TODAY).days]
  .map(([day, marks]) => [day, marks.map(({ short, events }) => `${short} ${[...events].map(([id, found]) => `${id}(${found.map(({ name }) => name).join()})`).join()}`)])

describe('announcementCalendar', () => {
  it('일정을 빠른 날짜부터 놓고, 같은 날에는 마감·시작·제출·발표·당첨 순서로 적는다', () => {
    expect(placed([
      item('1', apply('2026-12-30', '2027-01-06'), event('WINNER_ANNOUNCEMENT', '당첨 발표', '2027-05-31')),
      item('2', apply('2026-12-28', '2026-12-30'), event('DOCUMENT_TARGET_ANNOUNCEMENT', '서류 제출 대상자 발표', '2027-01-06')),
    ])).toEqual([
      ['2026-12-28', ['시작 2(접수)']], ['2026-12-30', ['마감 2(접수)', '시작 1(접수)']],
      ['2027-01-06', ['마감 1(접수)', '발표 2(서류 제출 대상자 발표)']], ['2027-05-31', ['당첨 1(당첨 발표)']],
    ])
  })

  it('순위나 단지마다 접수일이 다르면 그 날짜마다 놓고, 하루만 받는 접수는 마감에만 둔다', () => {
    expect(placed([item('1', apply('2027-01-14', '2027-01-15', '1순위 접수기간'), apply('2027-01-18', '2027-01-18', '2순위 접수기간'))])).toEqual([
      ['2027-01-14', ['시작 1(1순위 접수기간)']], ['2027-01-15', ['마감 1(1순위 접수기간)']], ['2027-01-18', ['마감 1(2순위 접수기간)']],
    ])
  })

  it('한 공고의 일정 둘이 같은 날 끝나면 공고는 한 번만 세고 일정은 모두 남긴다', () => {
    expect(placed([item('1', apply('2026-12-20', '2026-12-30', '인터넷 접수'), apply('2026-12-30', '2026-12-30', '현장 접수'))]))
      .toEqual([['2026-12-30', ['마감 1(인터넷 접수,현장 접수)']]])
  })

  it('같은 날 마감하면 먼저 끝나는 공고부터 놓고, 시각을 모르는 공고는 뒤에 둔다', () => {
    const until = (time: string) => ({ kind: 'APPLICATION', name: '접수', startAt: '2026-12-29T10:00:00', endAt: `2026-12-30T${time}:00` })
    const [end] = announcementCalendar([item('미정', until('00:00')), item('저녁', until('18:00')), item('오후', until('16:00'))], TODAY).days.get('2026-12-30')!
    expect(end!.items.map(({ announcementId }) => announcementId)).toEqual(['오후', '저녁', '미정'])
  })

  it('서류 제출은 내야 하는 마지막 날에 놓고, 확인만 하는 대상자 발표와 섞지 않는다', () => {
    expect(placed([
      item('1', event('DOCUMENT_SUBMISSION', '서류 제출', '2027-01-05', '2027-01-08')),
      item('2', event('DOCUMENT_TARGET_ANNOUNCEMENT', '서류 제출 대상자 발표', '2027-01-08')),
    ])).toEqual([['2027-01-08', ['제출 1(서류 제출)', '발표 2(서류 제출 대상자 발표)']]])
  })

  it('지난 날짜는 놓지 않고, 놓을 날짜가 없는 공고는 따로 모은다', () => {
    const calendar = announcementCalendar([item('1'), item('2', apply('2026-12-15', '2026-12-27')), item('3', apply('2026-12-15', '2026-12-29'))], TODAY)
    expect(calendar.undated.map((entry) => entry.announcementId)).toEqual(['1', '2'])
    expect([...calendar.days.keys()]).toEqual(['2026-12-29'])
  })
})

describe('calendarWeeks', () => {
  it('일요일부터 줄을 나누고 앞뒤 달의 날짜로 줄을 채운다', () => {
    const weeks = calendarWeeks('2027-02', TODAY)
    expect(weeks).toHaveLength(5)
    expect(weeks[0]).toEqual(['2027-01-31', '2027-02-01', '2027-02-02', '2027-02-03', '2027-02-04', '2027-02-05', '2027-02-06'])
    expect(weeks[4]!.at(-1)).toBe('2027-03-06')
  })

  it('다 지난 주는 빼고 오늘이 든 주부터 보인다', () => {
    expect(calendarWeeks('2026-12', '2026-12-16').map((week) => week[0])).toEqual(['2026-12-13', '2026-12-20', '2026-12-27'])
    expect(calendarWeeks('2026-12', TODAY)).toEqual([['2026-12-27', '2026-12-28', '2026-12-29', '2026-12-30', '2026-12-31', '2027-01-01', '2027-01-02']])
  })
})

it('달은 해를 넘어 앞뒤로 옮긴다', () => {
  expect([shiftMonth('2026-12', 1), shiftMonth('2027-01', -1)]).toEqual(['2027-01', '2026-12'])
})

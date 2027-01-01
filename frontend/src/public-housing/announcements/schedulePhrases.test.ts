import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { applicationHeadline, momentLabel, periodLabel, schedulePhase } from './schedulePhrases.ts'
import { yearPrefix } from '../../housing/yearPrefix.ts'

describe('날짜와 기간을 말하는 순서로 적기', () => {
  it.each([
    ['2027-01-05T10:00:00', '1월 5일 오전 10시'],
    ['2027-04-29T16:10:00', '4월 29일 오후 4시 10분'],
    ['2027-04-29T12:00:00', '4월 29일 오후 12시'],
    ['2027-04-29T00:00:00', '4월 29일'],
    ['2027-04-29', '4월 29일'],
    ['2027-04-29T23:59:59', '4월 29일'],
    ['2027-04-29T23:59:00', '4월 29일 오후 11시 59분'],
    ['추후 안내', null],
    [null, null],
  ])('%s은 %s', (value, expected) => expect(momentLabel(value)).toBe(expected))

  it.each([
    ['같은 달', '2027-01-05T10:00:00', '2027-01-08T16:00:00', '1월 5일 오전 10시 ~ 8일 오후 4시'],
    ['같은 날', '2027-01-05T10:00:00', '2027-01-05T16:00:00', '1월 5일 오전 10시 ~ 오후 4시'],
    ['다른 달', '2027-01-30', '2027-02-02', '1월 30일 ~ 2월 2일'],
    ['다른 해의 같은 달', '2026-01-30', '2027-01-30', '1월 30일 ~ 내년 1월 30일'],
    ['해를 넘김', '2026-12-28', '2027-01-08', '12월 28일 ~ 내년 1월 8일'],
    ['끝을 모름', '2027-01-05', null, '1월 5일'],
    ['시작을 모름', null, '2027-01-08', '1월 8일'],
    ['끝 시각을 모르는 같은 날', '2027-01-05T10:00:00', '2027-01-05', '1월 5일 오전 10시'],
  ])('%s', (_, start, end, expected) => expect(periodLabel(start, end, new Date(2026, 11, 23))).toBe(expected))

  it.each([
    ['2027-01-05', '내년 '], ['2026-01-05', ''], ['2025-01-05', '작년 '], ['2029-01-05', '2029년 '], [null, ''],
  ])('%s 앞에는 %s', (value, expected) => {
    expect(yearPrefix(value, new Date(2026, 11, 23))).toBe(expected)
  })
})

describe('applicationHeadline', () => {
  // 올해가 아닌 날짜에는 '작년'이나 '내년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-01T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers() })

  const base = { applicationStatus: 'APPLYING', applicationStartAt: '2026-12-20', applicationEndAt: '2026-12-23', dDay: 0, schedules: [], applicationSchedules: [] }

  it('마감일과 날짜가 같은 접수 일정에서 가장 늦은 마감 시각을 찾는다', () => {
    const schedule = (scheduleId: string, endAt: string) => ({ scheduleId, type: 'APPLICATION', typeLabel: '접수', name: null, startAt: null, endAt })
    expect(applicationHeadline({ ...base, schedules: [
      schedule('a', '2026-12-23T12:00:00'), schedule('b', '2026-12-23T15:00:00'), schedule('c', '2026-12-22T18:00:00'),
    ] })).toEqual({ title: '오늘 오후 3시 접수 마감', countdown: { visible: 'D-DAY', accessible: '오늘 접수 마감' } })
  })

  it('그날 끝으로 채운 마감은 시각 없이 말하고 D-day는 그대로 둔다', () => {
    const schedules = [{ scheduleId: 'a', type: 'APPLICATION', typeLabel: '접수', name: null, startAt: null, endAt: '2026-12-23T23:59:59' }]
    expect(applicationHeadline({ ...base, schedules, dDay: 3 })).toMatchObject({ title: '12월 23일 접수 마감', countdown: { visible: 'D-3' } })
  })

  it('오늘 끝난 공고는 마감 시각을 함께 말하고, 지난 공고는 끝났다고만 한다', () => {
    const closed = { ...base, applicationStatus: 'CLOSED', dDay: null,
      schedules: [{ scheduleId: 'a', type: 'APPLICATION', typeLabel: '접수', name: null, startAt: null, endAt: '2026-12-23T15:00:00' }] }
    expect(applicationHeadline(closed, new Date('2026-12-23T06:30:00Z')).title).toBe('오늘 오후 3시 접수 마감')
    expect(applicationHeadline(closed, new Date('2026-12-23T15:30:00Z')).title).toBe('접수 마감')
  })

  it.each([
    [{ dDay: 1 }, '내일 접수 마감', 'D-1'],
    [{ dDay: 23 }, '12월 23일 접수 마감', 'D-23'],
    [{ dDay: null }, '12월 23일 접수 마감', null],
    [{ dDay: -1 }, '12월 23일 접수 마감', null],
    [{ applicationEndAt: null }, '접수중', null],
    [{ applicationStatus: 'BEFORE_APPLICATION', dDay: 0 }, '오늘 접수 시작', 'D-DAY'],
    [{ applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: null }, '접수 예정', null],
    [{ applicationStatus: 'CANCELLED' }, '공고취소', null],
    [{ applicationStatus: null }, '접수 일정은 공고문에서 확인', null],
  ])('%o은 %s', (changes, title, countdown) => {
    const headline = applicationHeadline({ ...base, ...changes })
    expect([headline.title, headline.countdown?.visible ?? null]).toEqual([title, countdown])
  })
})

describe('schedulePhase', () => {
  // 서울 12월 23일 오후 3시
  const now = new Date('2026-12-23T06:00:00Z')
  it.each([
    ['시작 전', '2026-12-23T15:01:00', '2026-12-24T17:00:00', 'upcoming'],
    ['기간 안', '2026-12-22T10:00:00', '2026-12-23T17:00:00', 'now'],
    ['마감 시각이 지남', '2026-12-22T10:00:00', '2026-12-23T14:59:00', 'past'],
    ['시각을 모르는 마지막 날', '2026-12-22', '2026-12-23', 'now'],
    ['그날 끝으로 채운 마지막 날', '2026-12-22', '2026-12-23T23:59:59', 'now'],
    ['그날 끝으로 채운 어제', '2026-12-21', '2026-12-22T23:59:59', 'past'],
    ['하루짜리 일정의 당일', '2026-12-23', null, 'now'],
    ['어제 하루', '2026-12-22', null, 'past'],
    ['끝나는 날만 앎', null, '2026-12-30', 'upcoming'],
    ['날짜를 모름', null, null, 'unknown'],
    ['날짜가 아닌 글', '추후 안내', null, 'unknown'],
  ])('%s', (_, startAt, endAt, expected) => expect(schedulePhase(startAt, endAt, now)).toBe(expected))
})

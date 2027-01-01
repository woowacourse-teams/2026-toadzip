import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { applicationNotice, daysUntil } from './applicationNotice.ts'

// 올해가 아닌 날짜에는 '내년'이 붙는다.
beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 11, 23) }) })
afterEach(() => { vi.useRealTimers() })

it.each([
  ['APPLYING', '2026-12-23', 0, '오늘 접수 마감', true, 'D-DAY'],
  ['APPLYING', '2026-12-24', 1, '내일 접수 마감', true, 'D-1'],
  ['APPLYING', '2026-12-25', 2, '12월 25일 접수 마감', false, 'D-2'],
  ['APPLYING', null, null, null, false, undefined],
  ['BEFORE_APPLICATION', '2026-12-24', 1, '내일 접수 시작', false, 'D-1'],
  ['BEFORE_APPLICATION', '2027-01-05', 13, '내년 1월 5일 접수 시작', false, 'D-13'],
] as const)('%s 공고의 다음 날짜 %s는 급한 마감만 급하다고 알린다', (status, date, days, schedule, urgent, countdown) => {
  const notice = applicationNotice(status, date, days)
  expect(notice).toMatchObject({ schedule, urgent })
  expect(notice?.countdown?.visible).toBe(countdown)
})

it('배지 옆에는 배지에 이미 있는 접수 시작을 되풀이하지 않는다', () => {
  expect(applicationNotice('BEFORE_APPLICATION', '2027-01-05').besideBadge).toBe('내년 1월 5일')
  expect(applicationNotice('APPLYING', '2026-12-25').besideBadge).toBe('12월 25일 접수 마감')
  // 남은 날을 몰라 배지에 상태만 있으면 무슨 날짜인지 적는다.
  expect(applicationNotice('BEFORE_APPLICATION', '2027-01-05', null).besideBadge).toBe('내년 1월 5일 접수 시작')
})

it('해가 바뀌어도 남은 날수를 날짜로만 센다', () => {
  expect(daysUntil('2027-01-01T09:00:00', '2026-12-31')).toBe(1)
  expect(daysUntil('2026-12-30', '2026-12-31')).toBe(-1)
})

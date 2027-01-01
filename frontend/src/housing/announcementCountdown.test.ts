import { expect, it } from 'vitest'
import { announcementCountdown } from './announcementCountdown.ts'

it.each([
  ['APPLYING', 23, 'D-23', '접수 마감까지 23일'],
  ['BEFORE_APPLICATION', 5, 'D-5', '접수 시작까지 5일'],
  ['APPLYING', 0, 'D-DAY', '오늘 접수 마감'],
  ['BEFORE_APPLICATION', 0, 'D-DAY', '오늘 접수 시작'],
])('%s %s일 전은 %s로 보인다', (status, days, visible, accessible) => {
  expect(announcementCountdown(status, days)).toEqual({ visible, accessible })
})

it.each([
  ['APPLYING', null], ['APPLYING', -1], ['APPLYING', 1.5], ['CLOSED', 3], ['CONDITIONAL', 3], [null, 3],
])('%s 공고의 남은 날 %s은 지어내지 않는다', (status, days) => {
  expect(announcementCountdown(status, days)).toBeNull()
})

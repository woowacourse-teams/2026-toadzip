import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { groupAnnouncementsByDate, sortByDeadline } from './announcementDateGroups.ts'

const item = (announcementId: string, changes: Partial<AnnouncementListItem> = {}) => ({
  announcementId, applicationStatus: 'APPLYING', applicationStartAt: '2026-12-20', applicationEndAt: '2026-12-23', dDay: 0, publishedAt: '2026-12-15', ...changes,
}) as AnnouncementListItem
const upcoming = { applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: '2026-12-28', dDay: 5 }

beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 11, 23) }) })
afterEach(() => { vi.useRealTimers() })

describe('groupAnnouncementsByDate', () => {
  it('접수 전 공고도 접수 시작일이 아니라 마감일로 묶고 받은 순서를 지킨다', () => {
    const groups = groupAnnouncementsByDate([
      item('1'), item('2', { ...upcoming, applicationEndAt: '2026-12-24' }), item('3', { ...upcoming, applicationEndAt: '2026-12-30' }),
      item('4', { ...upcoming, applicationStartAt: '2026-12-29', dDay: 6, applicationEndAt: '2026-12-30' }), item('5', { applicationEndAt: '2027-01-15', dDay: 23 }),
    ], 'schedule')
    expect(groups.map((group) => [group.title, group.note, group.urgent, group.items.map((entry) => entry.announcementId)])).toEqual([
      ['오늘 마감', '12월 23일 수요일', true, ['1']],
      ['내일 마감', '12월 24일 목요일', true, ['2']],
      ['12월 30일 마감', null, false, ['3', '4']],
      ['내년 1월 15일 마감', null, false, ['5']],
    ])
  })

  it('마감일이 같으면 접수중과 공고중을 한 묶음에 둔다', () => {
    const groups = groupAnnouncementsByDate([item('1', { applicationEndAt: '2026-12-30', dDay: 7 }), item('2', { ...upcoming, applicationEndAt: '2026-12-30' })], 'schedule')
    expect(groups.map((group) => [group.title, group.items.length])).toEqual([['12월 30일 마감', 2]])
  })

  it('떨어져 다시 나온 날짜도 key가 겹치지 않는다', () => {
    const groups = groupAnnouncementsByDate([item('1'), item('2', { applicationEndAt: '2026-12-30' }), item('3')], 'schedule')
    expect(new Set(groups.map((group) => group.key)).size).toBe(3)
  })

  it('최신순은 공고일로 묶고 날짜를 모르거나 틀리면 지어내지 않는다', () => {
    expect(groupAnnouncementsByDate([item('1'), item('2', { publishedAt: null })], 'published').map((group) => [group.title, group.note]))
      .toEqual([['12월 15일 공고', '화요일'], ['공고일은 공고문에서 확인', null]])
    expect(groupAnnouncementsByDate([item('1', { applicationEndAt: '2026-02-30', dDay: null })], 'schedule')[0].title).toBe('마감일은 공고문에서 확인')
  })
})

describe('sortByDeadline', () => {
  it('마감일, 접수중, 접수 시작일 순으로 두고 마감일을 모르면 맨 뒤에 둔다', () => {
    const end = { applicationEndAt: '2026-12-30' }
    expect(sortByDeadline([
      item('모름', { applicationEndAt: null }), item('늦은 시작', { ...upcoming, ...end, applicationStartAt: '2026-12-29' }), item('늦은 마감', { applicationEndAt: '2027-01-15' }),
      item('이른 시작', { ...upcoming, ...end }), item('접수중', end), item('이른 마감', { ...upcoming, applicationEndAt: '2026-12-29' }),
    ]).map((entry) => entry.announcementId)).toEqual(['이른 마감', '접수중', '이른 시작', '늦은 시작', '늦은 마감', '모름'])
  })
})

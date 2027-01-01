import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import type { PublicHousingRepository } from '../../housing/publicHousingRepository.ts'
import { RecruitingSummaryCard } from './RecruitingSummaryCard'

const announcement = (announcementId: string, changes: Partial<AnnouncementListItem> = {}) => ({
  announcementId, title: `${announcementId}번 공고`, applicationStatus: 'APPLYING', applicationStartAt: '2026-12-20', applicationEndAt: '2026-12-23',
  dDay: 0, publishedAt: '2026-12-15', publicationType: 'ORIGINAL', recruitmentType: 'NEW', rentalType: 'HAPPY_HOUSING', regionNames: ['경기도 부천시'],
  supplyHouseholdCount: 17, ...changes,
}) as AnnouncementListItem

type Page = { items: AnnouncementListItem[]; totalCount?: number | null }

function repositoryWith(pageOf: (status: string) => Promise<Page>) {
  return { findAnnouncementPage: vi.fn((_cursor, _size, _signal, filters) => pageOf(filters.applicationStatuses[0])) } as unknown as PublicHousingRepository
}

describe('RecruitingSummaryCard', () => {
  // 해가 바뀌면 날짜 앞에 '내년', '작년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-23T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers() })

  it('모집중인 공고 수를 알리고 공고 목록을 연다', async () => {
    const onBrowse = vi.fn()
    render(<RecruitingSummaryCard onBrowse={onBrowse} repository={repositoryWith(async (status) => status === 'APPLYING'
      ? { items: [announcement('1')], totalCount: 5 } : { items: [], totalCount: 0 })} />)
    const card = await screen.findByRole('button')
    expect(card).toHaveTextContent('모집중인 공고 5건 보기접수중 5건, 첫 마감은 오늘이에요')
    fireEvent.click(card)
    expect(onBrowse).toHaveBeenCalledOnce()
  })

  it('접수 시작이 더 가까워도 지금 신청할 수 있는 공고가 있다는 것을 함께 알린다', async () => {
    render(<RecruitingSummaryCard onBrowse={vi.fn()} repository={repositoryWith(async (status) => status === 'APPLYING'
      ? { items: [announcement('1', { applicationEndAt: '2027-01-15', dDay: 23 })], totalCount: 1 }
      : { items: [announcement('2', { applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: '2026-12-28', applicationEndAt: '2026-12-29', dDay: 5 })], totalCount: 20 })} />)
    expect(await screen.findByRole('button')).toHaveTextContent('모집중인 공고 21건 보기접수중 1건, 다음 접수는 12월 28일이에요')
  })

  it('접수중인 공고가 없으면 가장 빠른 접수 시작을 알린다', async () => {
    render(<RecruitingSummaryCard onBrowse={vi.fn()} repository={repositoryWith(async (status) => status === 'APPLYING' ? { items: [], totalCount: 0 }
      : { items: [announcement('2', { applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: '2026-12-28', applicationEndAt: '2026-12-29', dDay: 5 })], totalCount: 3 })} />)
    expect(await screen.findByRole('button')).toHaveTextContent('가장 빠른 일정은 12월 28일 접수 시작이에요')
  })

  it.each([
    ['모집중인 공고가 없음', () => Promise.resolve({ items: [], totalCount: 0 })],
    ['불러오지 못함', () => Promise.reject(new Error('x'))],
  ])('%s: 자리를 차지하지 않는다', async (_, page) => {
    const { container } = render(<RecruitingSummaryCard repository={repositoryWith(page)} onBrowse={vi.fn()} />)
    await act(async () => {})
    expect(container).toBeEmptyDOMElement()
  })
})

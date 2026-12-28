import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { HousingAnnouncementCard, type HousingAnnouncementCardData } from './HousingAnnouncementCard'

const BASE: HousingAnnouncementCardData = {
  announcementId: '201',
  title: '성남 청년 행복주택 예비입주자 모집 공고',
  corrected: false,
  agencyCode: 'LH',
  status: null,
  rentalTypeLabel: '행복주택',
  recruitmentLabel: '예비입주자 75명',
  regionLabel: '경기 성남시',
  applicationPeriod: '8월 28일 ~ 30일',
  winnerAnnouncement: null,
  publishedAt: '2026-08-01',
  viewCount: 1234,
}

const APPLYING: HousingAnnouncementCardData['status'] = {
  label: '접수중', tone: 'applying', countdown: { visible: 'D-23', accessible: '접수 마감까지 23일' },
}

function renderCard(changes: Partial<HousingAnnouncementCardData> = {}, props: Partial<Parameters<typeof HousingAnnouncementCard>[0]> = {}) {
  const onSelect = vi.fn()
  render(<HousingAnnouncementCard announcement={{ ...BASE, ...changes }} onSelect={onSelect} {...props} />)
  return { card: screen.getByRole('article'), onSelect }
}

afterEach(() => vi.useRealTimers())

describe('HousingAnnouncementCard', () => {
  it('상태와 남은 날, 이름, 지역과 유형, 접수 기간, 모집 수와 조회수 순서로 읽힌다', () => {
    const { card } = renderCard({ status: APPLYING })
    expect(card).toHaveTextContent(/^접수중\|D-23성남 청년 행복주택 예비입주자 모집 공고경기 성남시 · 행복주택접수 기간8월 28일 ~ 30일예비입주자 75명조회 1,234$/)
    expect(within(card).getByLabelText('접수 마감까지 23일')).toHaveTextContent('D-23')
    expect(within(card).getByRole('img', { name: 'LH' })).toBeVisible()
  })

  it('접수 전 공고의 배지는 남은 날이 시작까지임을 함께 적는다', () => {
    const { card } = renderCard({ status: { label: '공고중', tone: 'upcoming', countdown: { visible: 'D-5', accessible: '접수 시작까지 5일' } } })
    expect(within(card).getByLabelText('접수 시작까지 5일')).toHaveTextContent(/^접수 시작 D-5$/)
  })

  it('로고가 없는 기관은 빈 그림을 두지 않고 이름을 지역·유형 뒤에 적는다', () => {
    const { card } = renderCard({ agencyCode: 'ETC', regionLabel: null })
    expect(within(card).queryByRole('img')).not.toBeInTheDocument()
    expect(within(card).getByText(/^행복주택/)).toBeVisible()
  })

  it('접수가 끝난 공고는 기다리는 당첨 발표일을 접수 기간보다 먼저 보인다', () => {
    const { card } = renderCard({ winnerAnnouncement: '10월 22일', status: { label: '접수 마감', tone: 'closed', countdown: null } })
    expect(within(card).getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling?.textContent]))
      .toEqual([['당첨 발표', '10월 22일'], ['접수 기간', '8월 28일 ~ 30일']])
  })

  it.each([
    [{ regionLabel: null }, '행복주택'],
    [{ rentalTypeLabel: null }, '경기 성남시'],
  ])('모르는 값 %o은 구분점 없이 아는 값만 보인다', (changes, place) => {
    expect(within(renderCard(changes).card).getByText(place)).toBeVisible()
  })

  it('접수 기간과 모집 수를 모르면 숨기지 않고 공고문에서 확인하라고 알린다', () => {
    const { card } = renderCard({ applicationPeriod: null, recruitmentLabel: null })
    expect(within(card).getByRole('definition')).toHaveTextContent(/^공고문에서 확인$/)
    expect(within(card).getByText('모집 규모는 공고문에서 확인')).toBeVisible()
  })

  it('정정공고에만 표지를 붙이고 누르는 이름에는 섞지 않는다', () => {
    const { card } = renderCard({ corrected: true })
    expect(within(card).getByText('정정공고')).toBeVisible()
    expect(within(card).getByRole('heading')).toHaveTextContent(new RegExp(`^${BASE.title}$`))
    expect(within(card).getByRole('button')).toHaveAccessibleName(`${BASE.title} 상세 보기`)
  })

  it('서울 날짜로 오늘 올라온 공고에 오늘 공고를 붙인다', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-10-21T15:30:00Z'))
    const { card } = renderCard({ publishedAt: '2026-10-22' })
    expect(card).toHaveTextContent('오늘 공고')
  })

  it('어제 올라온 공고에는 오늘 공고를 붙이지 않는다', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-10-21T15:30:00Z'))
    expect(renderCard({ publishedAt: '2026-10-21' }).card).not.toHaveTextContent('오늘 공고')
  })

  it('내 조건 비교 결과를 맨 아래 한 줄로 보인다', () => {
    const { card } = renderCard({}, { conditionLine: { status: 'ELIGIBLE', text: '청년 지원 가능' } })
    const line = card.lastElementChild
    expect(line).toHaveTextContent(/^청년 지원 가능$/)
    expect(line).toHaveAttribute('data-condition-status', 'ELIGIBLE')
  })

  it('누르면 공고 ID를 알리고, 돌아올 때 포커스를 찾을 표시를 단추에 둔다', () => {
    const { card, onSelect } = renderCard()
    const button = within(card).getByRole('button')
    expect(button).toHaveAttribute('data-announcement-detail-trigger', '201')
    fireEvent.click(button)
    expect(onSelect).toHaveBeenCalledExactlyOnceWith('201')
  })

  it('지금 상세를 보고 있는 공고를 알린다', () => {
    expect(renderCard({}, { selected: true }).card).toHaveAttribute('aria-current', 'true')
  })
})

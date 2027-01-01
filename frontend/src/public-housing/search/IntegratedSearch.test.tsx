import type { NotificationInterestRepository } from '../../notifications/interest/notificationInterestRepository'
import { MemoryRouter } from 'react-router'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { IntegratedSearch } from './IntegratedSearch.tsx'
import { NotificationInterestProvider } from '../../notifications/interest/NotificationInterest'
import { createIntegratedSearchRepository } from './integratedSearchRepository'
import type {
  IntegratedSearchRepository,
  IntegratedSearchResponse,
  SearchResultItem,
} from './integratedSearchRepository.ts'

vi.mock('../../housing/regionBoundaryCatalog.ts', () => ({
  findRegionBounds: (code: string) => ['41110', '41111'].includes(code) ? {} : null,
}))

describe('IntegratedSearch', () => {
  // 올해가 아닌 날짜에는 '작년'이나 '내년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-01T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers() })

  it('지하철역은 더보기로 다음 페이지를 이어 붙이고 고른 역의 좌표를 지도 선택으로 전달한다', async () => {
    const onSelect = vi.fn()
    const fetcher = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/locations/search' && url.searchParams.get('type') === 'SUBWAY_STATION') {
        const page = Number(url.searchParams.get('page'))
        return new Response(JSON.stringify({ data: {
          items: Array.from({ length: page === 0 ? 5 : 2 }, (_, index) => ({
            type: 'SUBWAY_STATION', id: `I1104-${page}-${index}`, title: `서울역 ${page * 5 + index + 1}`,
            subtitle: '서울특별시 중구 · 1호선', latitude: 37.5547, longitude: 126.9707,
          })), page, size: 5, hasNext: page === 0, totalCount: 7,
        } }))
      }
      return new Response(JSON.stringify({ data: {
        ...response([], [], []), query: '서울역',
        totalCount: url.searchParams.get('type') === 'REGION' ? 1 : 0,
        regions: url.searchParams.get('type') === 'REGION' ? [item('REGION', '11', '서울특별시')] : [],
      } }))
    })
    render(<IntegratedSearch repository={createIntegratedSearchRepository(fetcher)} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울역' } })

    const subwayStations = await screen.findByRole('region', { name: '지하철역' })
    expect(await within(subwayStations).findByRole('button', { name: /서울역 5/ })).toBeEnabled()
    expect(within(subwayStations).getAllByRole('listitem')).toHaveLength(5)
    fireEvent.click(within(subwayStations).getByRole('button', { name: /더보기/ }))
    expect(await within(subwayStations).findByRole('button', { name: /서울역 7/ })).toBeEnabled()
    expect(within(subwayStations).getAllByRole('listitem')).toHaveLength(7)
    expect(within(subwayStations).queryByRole('button', { name: /더보기/ })).not.toBeInTheDocument()
    fireEvent.click(within(subwayStations).getByRole('button', { name: /서울역 1/ }))
    expect(onSelect).toHaveBeenCalledWith(expect.objectContaining({
      type: 'SUBWAY_STATION', latitude: 37.5547, longitude: 126.9707, regionCode: null,
    }))
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByRole('searchbox')).toHaveFocus()
  })

  it('지금 신청할 수 있는 공고를 끝난 공고보다 먼저 두고, D-day와 접수 기간을 함께 보인다', async () => {
    const closed = { ...item('ANNOUNCEMENT', '1', '구미 마감 공고'), subtitle: '한국토지주택공사', publishedAt: '2026-12-04', applicationStatus: 'CLOSED' }
    const open = { ...closed, id: '2', title: '구미 행복주택 모집', applicationStatus: 'BEFORE_APPLICATION' }
    const recruiting = {
      announcementId: '2', title: open.title, applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: '2026-12-28', applicationEndAt: '2026-12-30',
      dDay: 5, publishedAt: '2026-12-15', publicationType: 'ORIGINAL', recruitmentType: 'WAITLIST', rentalType: 'HAPPY_HOUSING',
      regionNames: ['경상북도 구미시'], supplyHouseholdCount: 77, viewCount: 0,
    } as unknown as AnnouncementListItem
    render(<IntegratedSearch repository={repositoryWith(response([closed, open], [], []))} recruitingAnnouncements={[recruiting]} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '구미' } })
    const [first, second] = within(await screen.findByRole('region', { name: '공고' })).getAllByRole('listitem')
    expect(first).toHaveTextContent('구미 행복주택 모집경북 구미시 · 행복주택 · LH접수 기간 12월 28일 ~ 30일')
    expect(first).toHaveTextContent('D-5')
    expect(second).toHaveTextContent('접수 마감구미 마감 공고LH12월 4일 게시')
  })

  it('지하철역의 이름과 주소를 표시하고 선택한 지하철역을 전달한다', async () => {
    const station = { ...item('SUBWAY_STATION', '123', '서울역'), subtitle: '서울특별시 중구 · 1호선, 4호선' }
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repositoryWith({ ...response([], [], []), subwayStations: [station] })} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울역' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울역.*서울 중구 · 1호선, 4호선/ }))

    expect(onSelect).toHaveBeenCalledWith(station)
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByRole('searchbox')).toHaveFocus()
  })

  it('공고 결과의 접수 상태와 게시일을 목록·상세와 같은 표기로 보여 준다', async () => {
    const closed = { ...item('ANNOUNCEMENT', '2', '마감된 공고'), applicationStatus: 'CLOSED', subtitle: '한국토지주택공사' }
    render(<IntegratedSearch repository={repositoryWith(response([item('ANNOUNCEMENT', '1', '서울 공고'), closed], [], []))} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const announcements = await screen.findByRole('region', { name: '공고' })
    const applying = await within(announcements).findByRole('button', { name: /서울 공고/ })
    expect(within(applying).getByText('접수중')).toBeVisible()
    expect(within(applying).getByText('9월 1일 게시')).toHaveAttribute('dateTime', '2026-09-01')
    expect(within(within(announcements).getByRole('button', { name: /마감된 공고/ })).getByText('접수 마감')).toBeVisible()
    expect(within(announcements).getByText('LH')).toBeVisible()
  })

  it('접수마감 목록에서 내려간 공고는 과거 공고로 구분해 보여 준다', async () => {
    const past = { ...item('ANNOUNCEMENT', '3', '작년 공고'), applicationStatus: 'CLOSED', pastAnnouncement: true }
    render(<IntegratedSearch repository={repositoryWith(response([past], [], []))} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const result = await screen.findByRole('button', { name: /작년 공고/ })
    expect(within(result).getByText('과거 공고')).toBeVisible()
    expect(within(result).queryByText('접수마감')).not.toBeInTheDocument()
  })

  it('결과가 없는 유형은 그룹을 숨기고 결과 아래에 한 줄로 모아 안내한다', async () => {
    render(<IntegratedSearch repository={repositoryWith(response([item('ANNOUNCEMENT', '1', '서울 공고')], [], []))} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const announcements = await screen.findByRole('region', { name: '공고' })
    const summary = screen.getByText('지역·지하철역·단지 검색 결과가 없어요.')
    expect(within(announcements).getByRole('button', { name: /서울 공고/ })).toBeVisible()
    expect(screen.queryByRole('region', { name: '지역' })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '단지' })).not.toBeInTheDocument()
    expect(announcements.compareDocumentPosition(summary) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('공고 결과의 접수 상태를 목록과 같은 배지로 표시한다', async () => {
    const upcoming = { ...item('ANNOUNCEMENT', '2', '공고중 공고'), applicationStatus: 'BEFORE_APPLICATION' }
    render(<IntegratedSearch repository={repositoryWith(response([upcoming], [], []))} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const result = await screen.findByRole('button', { name: /공고중 공고/ })
    expect(result.querySelector('[data-status-badge]')).toHaveAttribute('data-tone', 'upcoming')
    expect(result).toHaveAccessibleName(/^공고중\s*공고중 공고/)
  })

  it('외부 읍면동은 좌표로 선택할 수 있고 내부 지역 알림을 제공하지 않는다', async () => {
    const region = { ...item('REGION', 'local-region:역삼동', '서울 강남구 역삼동'), regionCode: null }
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repositoryWith(response([], [], [region]))} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '역삼동' } })
    const result = await screen.findByRole('button', { name: /서울 강남구 역삼동/ })
    expect(result).toBeEnabled()
    expect(screen.queryByRole('button', { name: /알림 받기/ })).not.toBeInTheDocument()
    fireEvent.click(result)
    expect(onSelect).toHaveBeenCalledWith(region)
  })
  it('지역 종 버튼은 지역 이동 없이 알림 의사만 묻는다', async () => {
    localStorage.clear()
    const record = vi.fn<NotificationInterestRepository['record']>().mockImplementation(async event => ({ ...event, outcome: 'ACTIVATED', occurredAt: '2026-10-09T00:00:00Z', settingsRevision: 1, currentTarget: { active: true, expiresAt: '2027-04-07T00:00:00Z', noticeVersion: 'notification-2026-10-09-v1', requestedAt: '2026-10-09T00:00:00Z' } }))
    const onSelect = vi.fn()
    render(
      <MemoryRouter><NotificationInterestProvider repository={{ record, loadStatus: async () => ({ userId: '1', settingsRevision: 0, targets: [] }) }}>
        <IntegratedSearch repository={repositoryWith(response([], [], [item('REGION', '11', '서울특별시')]))} onSelect={onSelect} />
      </NotificationInterestProvider></MemoryRouter>,
    )
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const bell = await screen.findByRole('button', { name: '서울특별시 알림 받기' })
    expect(bell.querySelector('svg')).toHaveAttribute('data-state', 'idle')
    fireEvent.click(bell)
    expect(record).not.toHaveBeenCalled()
    fireEvent.click(await screen.findByRole('button', { name: '신청하기' }))
    expect(await screen.findByRole('dialog', { name: '알림을 설정했어요' })).toBeVisible()
    expect(screen.getByRole('heading', { name: '검색 결과' })).toBeVisible()
    expect(onSelect).not.toHaveBeenCalled()
    expect(record).toHaveBeenCalledWith(expect.objectContaining({
      eventType: 'CONFIRMED', source: 'REGION_SEARCH', targetType: 'REGION', targetId: '11',
    }))
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
    await waitFor(() => expect(bell).toHaveAccessibleName('서울특별시 알림 취소'))
    expect(bell.querySelector('svg')).toHaveAttribute('data-state', 'requested')
  })

  it('입력 중 제안된 결과를 방향키와 Enter로 선택하며 한글 조합 중에는 선택하지 않는다', async () => {
    const onSelect = vi.fn()
    const region = item('REGION', '11', '서울특별시 전체')
    render(<IntegratedSearch onSelect={onSelect} repository={repositoryWith(response([], [], [region]))} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '서울' } })
    const suggestion = await screen.findByRole('button', { name: /서울 전체/ })
    fireEvent.keyDown(input, { key: 'Enter', isComposing: true })
    expect(onSelect).not.toHaveBeenCalled()
    fireEvent.keyDown(input, { key: 'ArrowDown' })
    expect(suggestion).toHaveFocus()
    fireEvent.keyDown(suggestion, { key: 'ArrowUp' })
    expect(input).toHaveFocus()
    fireEvent.keyDown(input, { key: 'Enter' })
    expect(onSelect).toHaveBeenCalledExactlyOnceWith(region)
    expect(input).toHaveValue('')
  })

  it('검색창만 표시하다 공백을 제외한 두 글자부터 검색하고 닫기를 누르면 목록을 닫는다', async () => {
    vi.useFakeTimers()
    try {
      const repository = repositoryWith(response([], [], []))
      render(<IntegratedSearch repository={repository} onSelect={vi.fn()} />)
      const input = screen.getByRole('searchbox', { name: '지역, 지하철역, 단지, 공고 검색' })
      const searchRegion = screen.getByRole('region', { name: '통합 검색' })

      expect(input).toHaveAttribute('placeholder', '지역, 지하철역, 단지, 공고 검색')
      expect(searchRegion.querySelector('.integrated-search__body')).toBeNull()
      expect(screen.queryByText('두 글자 이상 입력해 주세요.')).not.toBeInTheDocument()
      fireEvent.change(input, { target: { value: ' 서  ' } })
      await act(async () => vi.advanceTimersByTime(200))
      expect(repository.search).not.toHaveBeenCalled()
      expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()

      fireEvent.change(input, { target: { value: ' 서 울 ' } })
      await act(async () => vi.advanceTimersByTime(199))
      expect(repository.search).not.toHaveBeenCalled()
      await act(async () => vi.advanceTimersByTime(1))
      expect(repository.search).toHaveBeenCalledTimes(4)
      expect(repository.search).toHaveBeenCalledWith('서 울', false, 0, expect.any(AbortSignal), 'REGION')
      expect(screen.getByRole('heading', { name: '검색 결과' })).toBeVisible()

      fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))
      expect(searchRegion.querySelector('.integrated-search__body')).toBeNull()
      expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })

  it('지역 조작부는 입력 다음과 검색 결과 앞에 남고 결과 스크롤과 검색 닫기에 영향받지 않는다', async () => {
    const regions = Array.from({ length: 20 }, (_, index) => item('REGION', String(index), `서울 지역 ${index}`))
    render(<IntegratedSearch
      repository={repositoryWith(response([], [], regions))}
      onSelect={vi.fn()}
      selectionControl={<section aria-label="검색 지역 표시"><button type="button">전체 보기</button></section>}
    />)
    const control = screen.getByRole('region', { name: '검색 지역 표시' })
    const input = screen.getByRole('searchbox')
    expect(input.compareDocumentPosition(control) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    fireEvent.change(input, { target: { value: '서울' } })
    await screen.findByRole('button', { name: /서울 지역 19/ })
    const heading = screen.getByRole('heading', { name: '검색 결과' })
    expect(control.compareDocumentPosition(heading) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    const body = screen.getByRole('region', { name: '통합 검색' }).querySelector('.integrated-search__body')
    if (!(body instanceof HTMLElement)) throw new Error('검색 결과 스크롤 영역 없음')
    expect(body).not.toContainElement(control)
    body.scrollTop = 800
    fireEvent.scroll(body)
    expect(screen.getByRole('region', { name: '검색 지역 표시' })).toBe(control)
    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))
    expect(screen.getByRole('region', { name: '검색 지역 표시' })).toBe(control)
    expect(screen.getByRole('button', { name: '전체 보기' })).toBeVisible()
  })

  it('로딩과 오류, 빈 결과 사이에 본문 컨테이너를 유지하고 유형별로 다시 시도한다', async () => {
    let regionAttempts = 0
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(
      async (_query, _preview, _page, _signal, type) => {
        if (type === 'REGION' && regionAttempts++ === 0) {
          throw new Error('검색 실패')
        }
        return response([], [], [])
      },
    )
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const body = screen.getByRole('region', { name: '통합 검색' })
      .querySelector('.integrated-search__body')
    expect(body).not.toBeNull()

    expect(body).toContainElement(screen.getByText('검색 중이에요.'))
    expect(body).toContainElement(await screen.findByRole('alert'))
    expect(screen.queryByText(/Harness API|\/api\/v1\/regions/)).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '지역 다시 시도' }))
    expect(body).toContainElement(await screen.findByText('검색 결과가 없어요.'))
    expect(search).toHaveBeenCalledTimes(5)
  })

  it('검색 결과 제목과 지역 공고 단지 순서를 표시하고 유형별 첫 페이지를 요청한다', async () => {
    const announcement = item('ANNOUNCEMENT', '1', '서울 행복주택 공고')
    const complex = item('COMPLEX', '2', '서울 행복주택 단지')
    const region = item('REGION', '11', '서울특별시 전체')
    const repository = repositoryWith(response([announcement], [complex], [region]))
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repository} onSelect={onSelect} />)

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '  서울  ' } })
    await screen.findByRole('region', { name: '공고' })
    expect(screen.getByText('지하철역 검색 결과가 없어요.')).toBeVisible()

    expect(screen.getAllByRole('heading').map((heading) => heading.textContent)).toEqual([
      '검색 결과', '지역', '공고', '단지',
    ])
    expect(screen.getByRole('button', { name: '검색 결과 닫기' })).toBeVisible()
    for (const type of ['REGION', 'SUBWAY_STATION', 'ANNOUNCEMENT', 'COMPLEX']) {
      expect(repository.search).toHaveBeenCalledWith('서울', false, 0, expect.any(AbortSignal), type)
    }
    expect(screen.queryByRole('button', { name: '전체 결과 보기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: '검색 결과 페이지' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /서울 행복주택 공고/ }))
    expect(onSelect).toHaveBeenCalledWith(announcement)
  })

  it('검색 결과 닫기는 검색어와 결과만 지우고 선택 콜백을 호출하지 않는다', async () => {
    const onSelect = vi.fn()
    const onActiveChange = vi.fn()
    render(<IntegratedSearch
      repository={repositoryWith(response([], [item('COMPLEX', '1', '서울 단지')], []))}
      onSelect={onSelect}
      onActiveChange={onActiveChange}
    />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    await screen.findByText('서울 단지')

    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))

    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByRole('searchbox')).toHaveFocus()
    expect(screen.queryByText('서울 단지')).not.toBeInTheDocument()
    expect(onActiveChange).toHaveBeenLastCalledWith(false)
    expect(onSelect).not.toHaveBeenCalled()
  })

  it.each(['COMPLEX', 'ANNOUNCEMENT'] as const)('%s 결과를 열면 결과를 그대로 두고 고른 줄을 표시한다', async (type) => {
    const selected = item(type, '11', '서울 선택 결과')
    const repository = repositoryWith(response(type === 'ANNOUNCEMENT' ? [selected] : [], type === 'COMPLEX' ? [selected] : [], []))
    const onActiveChange = vi.fn()
    const props = { repository, onSelect: vi.fn(), onActiveChange }
    const { rerender } = render(<IntegratedSearch {...props} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const row = await screen.findByRole('button', { name: /서울 선택 결과/ })
    fireEvent.click(row)
    rerender(<IntegratedSearch {...props} openedResult={{ type, id: '11' }} />)

    expect(props.onSelect).toHaveBeenCalledExactlyOnceWith(selected)
    expect(screen.getByRole('searchbox')).toHaveValue('서울')
    expect(row).toBeVisible()
    expect(row).toHaveAttribute('aria-current', 'true')
    expect(onActiveChange).toHaveBeenLastCalledWith(true)
  })

  it('고른 지역의 목록이 준비될 때까지 결과를 두었다가 닫는다', async () => {
    const repository = repositoryWith(response([], [], [item('REGION', '11', '서울 선택 결과')]))
    const props = { repository, onSelect: vi.fn(), onActiveChange: vi.fn() }
    const { rerender } = render(<IntegratedSearch {...props} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const row = await screen.findByRole('button', { name: /서울 선택 결과/ })
    props.onSelect.mockImplementation(() => rerender(<IntegratedSearch {...props} awaitingRegion />))
    fireEvent.click(row)
    expect(row).toBeVisible()
    expect(props.onActiveChange).toHaveBeenLastCalledWith(true)

    rerender(<IntegratedSearch {...props} />)
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.queryByRole('button', { name: /서울 선택 결과/ })).not.toBeInTheDocument()
    expect(props.onActiveChange).toHaveBeenLastCalledWith(false)
  })

  it('지역 결과를 선택하면 검색을 닫고 다시 검색할 수 있다', async () => {
    const selected = item('REGION', '11', '서울 선택 결과')
    const repository = repositoryWith(response([], [], [selected]))
    const onActiveChange = vi.fn()
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repository} onSelect={onSelect} onActiveChange={onActiveChange} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '서울' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울 선택 결과/ }))

    expect(onSelect).toHaveBeenCalledExactlyOnceWith(selected)
    expect(input).toHaveValue('')
    expect(input).toHaveFocus()
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /서울 선택 결과/ })).not.toBeInTheDocument()
    expect(onActiveChange).toHaveBeenLastCalledWith(false)

    fireEvent.change(input, { target: { value: '서울' } })
    expect(vi.mocked(repository.search).mock.calls.slice(0, 4).every((call) => call[3].aborted)).toBe(true)
    expect(await screen.findByRole('button', { name: /서울 선택 결과/ })).toBeVisible()
    expect(onActiveChange).toHaveBeenLastCalledWith(true)
    expect(repository.search).toHaveBeenCalledTimes(8)
  })

  it('지역을 골라 떠났다가 뒤로 오면 다시 묻지 않고 보던 결과를 이어 보인다', async () => {
    const repository = repositoryWith(response([], [], [item('REGION', '11', '서울 선택 결과')]))
    const { rerender } = render(<IntegratedSearch repository={repository} onSelect={vi.fn()} returns={0} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '서울' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울 선택 결과/ }))
    expect(screen.queryByRole('button', { name: /서울 선택 결과/ })).not.toBeInTheDocument()
    // 숨겨 둔 결과가 키보드에 걸리면 빈 검색창에서 Enter로 지역이 바뀐다.
    fireEvent.keyDown(input, { key: 'Enter' })
    expect(input).toHaveValue('')

    rerender(<IntegratedSearch repository={repository} onSelect={vi.fn()} returns={1} />)
    expect(input).toHaveValue('서울')
    expect(screen.getByRole('button', { name: /서울 선택 결과/ })).toBeVisible()
    expect(repository.search).toHaveBeenCalledTimes(4)
  })

  it('지역은 서버가 정한 순서 그대로 보이고 Enter로 맨 앞 지역에 간다', async () => {
    const regions = [
      item('REGION', '41110', '경기도 수원시'), item('REGION', '41111', '경기도 수원시 장안구'),
      item('REGION', '3017011400', '대전광역시 서구 가수원동'),
    ]
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repositoryWith(response([], [], regions))} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    const list = await screen.findByRole('region', { name: '지역' })
    await waitFor(() => expect(within(list).getAllByRole('listitem').map(({ textContent }) => textContent)).toEqual([
      expect.stringMatching(/수원시$/), expect.stringContaining('장안구'), expect.stringContaining('가수원동'),
    ]))
    fireEvent.keyDown(screen.getByRole('searchbox'), { key: 'Enter' })
    expect(onSelect).toHaveBeenCalledExactlyOnceWith(regions[0])
  })

  it('지역 선택은 검색 결과를 닫고 좌표 없는 지역도 선택할 수 있다', async () => {
    const region = item('REGION', '41110', '수원시')
    const unavailable = { ...item('REGION', '99999', '미지원 지역'), latitude: null }
    const onSelect = vi.fn()
    render(<IntegratedSearch
      repository={repositoryWith(response([], [], [region, unavailable]))}
      onSelect={onSelect}
    />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await screen.findByRole('button', { name: /^수원시/ }))

    expect(onSelect).toHaveBeenCalledExactlyOnceWith(region)
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    const unavailableButton = await screen.findByRole('button', { name: /미지원 지역/ })
    expect(unavailableButton).toBeEnabled()
    expect(within(unavailableButton).getByText('위치 정보 준비 중')).toBeVisible()
    fireEvent.click(unavailableButton)
    expect(onSelect).toHaveBeenLastCalledWith(unavailable)
  })

  it('경계가 있는 지역은 대표 좌표 없이 선택할 수 있다', async () => {
    const region = { ...item('REGION', '41111', '수원시 장안구'), regionCode: '41111', latitude: null, longitude: null }
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repositoryWith(response([], [], [region]))} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '장안' } })
    const button = await screen.findByRole('button', { name: /수원시 장안구/ })
    expect(button).toBeEnabled()
    fireEvent.click(button)
    expect(onSelect).toHaveBeenCalledWith(region)
  })

  it('더보기는 현재 수와 유형별 전체 수를 갱신하고 마지막 페이지에서 사라진다', async () => {
    const next = deferred<IntegratedSearchResponse>()
    const firstPage = Array.from({ length: 5 }, (_, index) => (
      item('COMPLEX', String(index), `서울 단지 ${index + 1}`)
    ))
    const secondPage = Array.from({ length: 5 }, (_, index) => (
      item('COMPLEX', String(index + 5), `서울 단지 ${index + 6}`)
    ))
    const initial = response([], firstPage, [item('REGION', '11', '서울특별시')])
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(
      async (_query, _preview, page, _signal, type) => {
        if (page === 1) {
          return next.promise
        }
        if (page === 2) {
          return { ...response([], [item('COMPLEX', '10', '서울 단지 11')], []), totalCount: 11 }
        }
        return { ...initial, hasNext: type === 'COMPLEX', totalCount: type === 'COMPLEX' ? 11 : 1 }
      },
    )
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const more = await screen.findByRole('button', { name: /^단지 더보기/ })
    expect(more).toHaveTextContent(/더보기\s*\(5 \| 11\)/)
    fireEvent.click(more)
    const complexGroup = within(screen.getByRole('region', { name: '단지' }))

    await waitFor(() => expect(search).toHaveBeenCalledTimes(5))
    expect(search).toHaveBeenLastCalledWith('서울', false, 1, expect.any(AbortSignal), 'COMPLEX')
    expect(complexGroup.getAllByRole('listitem')).toHaveLength(5)
    expect(screen.getByRole('button', { name: '서울' })).toBeVisible()
    expect(screen.getByRole('button', { name: /^단지 더보기/ })).toBeDisabled()
    next.resolve({ ...response([], secondPage, []), hasNext: true, totalCount: 11 })

    expect(await screen.findByText('서울 단지 10')).toBeVisible()
    expect(screen.getByText('서울 단지 1')).toBeVisible()
    expect(complexGroup.getAllByRole('listitem')).toHaveLength(10)
    expect(screen.getByRole('button', { name: /^단지 더보기/ })).toHaveTextContent(/더보기\s*\(10 \| 11\)/)
    fireEvent.click(screen.getByRole('button', { name: /^단지 더보기/ }))
    expect(await screen.findByText('서울 단지 11')).toBeVisible()
    expect(complexGroup.getAllByRole('listitem')).toHaveLength(11)
    expect(screen.queryByRole('button', { name: /^단지 더보기/ })).not.toBeInTheDocument()
  })

  it('전체 건수가 없는 구버전 응답도 더보기를 유지하고 알 수 없는 수는 대시로 표시한다', async () => {
    const repository = repositoryWith({
      ...response([], [item('COMPLEX', '1', '서울 단지')], []), hasNext: true,
    })
    render(<IntegratedSearch repository={repository} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const more = await screen.findByRole('button', { name: '단지 더보기, 현재 1개, 전체 확인 중' })
    expect(more).toHaveTextContent('(1 | —)')
    expect(more).toBeEnabled()
  })

  it('추가 조회가 실패하면 기존 결과를 유지하며 실패한 페이지를 재시도한다', async () => {
    let nextAttempts = 0
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(
      async (_query, _preview, page, _signal, type) => {
        if (page === 1 && nextAttempts++ === 0) {
          throw new Error('일시적 오류')
        }
        return {
          ...response([], [item('COMPLEX', String(page), `서울 단지 ${page}`)], []),
          hasNext: type === 'COMPLEX' && page === 0,
        }
      },
    )
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    fireEvent.click(await screen.findByRole('button', { name: /^단지 더보기/ }))
    fireEvent.click(await screen.findByRole('button', { name: '단지 다시 시도' }))

    expect(screen.getByText('서울 단지 0')).toBeVisible()
    expect(await screen.findByText('서울 단지 1')).toBeVisible()
    expect(search).toHaveBeenLastCalledWith('서울', false, 1, expect.any(AbortSignal), 'COMPLEX')
    expect(search).toHaveBeenCalledTimes(6)
  })

  it('늦게 끝난 이전 검색과 추가 조회를 취소하고 최신 검색 첫 페이지를 유지한다', async () => {
    const previousPage = deferred<IntegratedSearchResponse>()
    const signals: AbortSignal[] = []
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(
      async (query, _preview, page, signal, type) => {
        if (query === '서울') {
          signals.push(signal)
        }
        if (page === 1) {
          return previousPage.promise
        }
        return {
          ...response([], [item('COMPLEX', query, `${query} 단지`)], []),
          hasNext: type === 'COMPLEX',
        }
      },
    )
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    fireEvent.click(await screen.findByRole('button', { name: /^단지 더보기/ }))
    await waitFor(() => expect(search).toHaveBeenCalledTimes(5))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '부산' } })
    expect(await screen.findByRole('button', { name: /부산 단지/ })).toBeVisible()

    await act(async () => previousPage.resolve(response([], [item('COMPLEX', 'old', '서울 추가 단지')], [])))

    expect(signals.every((signal) => signal.aborted)).toBe(true)
    expect(screen.queryByText('서울 단지')).not.toBeInTheDocument()
    expect(screen.queryByText('서울 추가 단지')).not.toBeInTheDocument()
    expect(screen.getByText('부산 단지')).toBeVisible()
    expect(search).toHaveBeenCalledWith('부산', false, 0, expect.any(AbortSignal), 'COMPLEX')
  })

  it('검색어를 고치는 동안 앞 결과를 두었다가 새 결과가 모두 오면 한 번에 바꾸고, 그사이 Enter로 앞 결과를 고르지 않는다', async () => {
    const lateRegion = deferred<IntegratedSearchResponse>()
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(async (query, _preview, _page, _signal, type) =>
      query === '강남구' && type === 'REGION' ? lateRegion.promise : response([], [item('COMPLEX', query, `${query} 단지`)], []))
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={{ search }} onSelect={onSelect} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '강남' } })
    expect(await screen.findByRole('button', { name: /강남 단지/ })).toBeVisible()

    fireEvent.change(input, { target: { value: '강남구' } })
    await waitFor(() => expect(search).toHaveBeenCalledTimes(8))
    await act(async () => {})
    // 단지는 벌써 왔지만 지역이 아직이다.
    expect(screen.getByRole('button', { name: /강남 단지/ })).toBeVisible()
    expect(screen.queryByRole('button', { name: /강남구 단지/ })).not.toBeInTheDocument()
    expect(screen.queryByText('검색 중이에요.')).not.toBeInTheDocument()
    fireEvent.keyDown(input, { key: 'Enter' })
    expect(onSelect).not.toHaveBeenCalled()

    await act(async () => lateRegion.resolve(response([], [], [])))
    expect(screen.getByRole('button', { name: /강남구 단지/ })).toBeVisible()
    expect(screen.queryByText('강남 단지')).not.toBeInTheDocument()
    fireEvent.keyDown(input, { key: 'Enter' })
    expect(onSelect).toHaveBeenCalledWith(expect.objectContaining({ id: '강남구' }))
  })

  it('고치느라 한 글자만 남거나 자음만 친 동안에는 앞 검색을 그대로 둔다', async () => {
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(async (query) =>
      response([], [item('COMPLEX', query, `${query} 단지`)], []))
    const onSelect = vi.fn()
    const onActiveChange = vi.fn()
    render(<IntegratedSearch repository={{ search }} onSelect={onSelect} onActiveChange={onActiveChange} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '강남' } })
    expect(await screen.findByRole('button', { name: /강남 단지/ })).toBeVisible()
    onActiveChange.mockClear()

    for (const value of ['강', '강ㅅ']) {
      fireEvent.change(input, { target: { value } })
      expect(screen.getByRole('button', { name: /강남 단지/ })).toBeVisible()
      // 입력 칸의 글자와 다른 결과이므로 Enter로 고르지 않는다.
      fireEvent.keyDown(input, { key: 'Enter' })
    }
    expect(onSelect).not.toHaveBeenCalled()
    expect(onActiveChange).not.toHaveBeenCalled()

    fireEvent.change(input, { target: { value: '강서' } })
    expect(await screen.findByRole('button', { name: /강서 단지/ })).toBeVisible()
    fireEvent.change(input, { target: { value: '강서ㄱ' } })
    expect(screen.getByRole('button', { name: /강서 단지/ })).toBeVisible()
    expect(new Set(search.mock.calls.map(([query]) => query))).toEqual(new Set(['강남', '강서']))
  })

  it('검색어를 다 지우고 다시 쓰는 동안 앞 결과를 두고, 지운 채 검색창을 떠나거나 Esc를 누르면 닫는다', async () => {
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(async (query) =>
      response([], [item('COMPLEX', query, `${query} 단지`)], []))
    const onActiveChange = vi.fn()
    render(<><IntegratedSearch repository={{ search }} onSelect={vi.fn()} onActiveChange={onActiveChange} /><button>지도</button></>)
    const input = screen.getByRole('searchbox')
    const clear = async (query: string) => {
      act(() => input.focus())
      fireEvent.change(input, { target: { value: query } })
      await screen.findByRole('button', { name: new RegExp(`${query} 단지`) })
      onActiveChange.mockClear()
      fireEvent.change(input, { target: { value: '' } })
      expect(screen.getByRole('button', { name: new RegExp(`${query} 단지`) })).toBeVisible()
    }
    await clear('강남')
    fireEvent.change(input, { target: { value: '과' } })
    expect(screen.getByRole('button', { name: /강남 단지/ })).toBeVisible()
    fireEvent.change(input, { target: { value: '과천' } })
    expect(await screen.findByRole('button', { name: /과천 단지/ })).toBeVisible()
    expect(onActiveChange).not.toHaveBeenCalled()

    // 남은 결과를 누르러 가는 것은 떠난 것이 아니다. Safari는 이때 초점이 갈 곳을 알려 주지 않는다.
    await clear('과천')
    fireEvent.pointerDown(screen.getByRole('button', { name: /과천 단지/ }))
    act(() => input.blur())
    expect(screen.getByRole('button', { name: /과천 단지/ })).toBeVisible()

    await clear('수원')
    act(() => screen.getByRole('button', { name: '지도' }).focus())
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()

    await clear('안양')
    fireEvent.keyDown(input, { key: 'Escape' })
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
  })

  it('한 묶음이 1초 넘게 늦으면 온 결과부터 보인다', async () => {
    const search = vi.fn<IntegratedSearchRepository['search']>().mockImplementation(async (query, _preview, _page, _signal, type) =>
      type === 'SUBWAY_STATION' ? new Promise(() => {}) : response([], [item('COMPLEX', query, `${query} 단지`)], []))
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '강남' } })
    expect(await screen.findByRole('button', { name: /강남 단지/ }, { timeout: 2000 })).toBeVisible()
    expect(screen.getByText('지하철역 검색 중이에요.')).toBeVisible()
  })

  it('검색 결과를 닫은 뒤 늦게 끝난 요청 결과를 표시하지 않는다', async () => {
    const pending = deferred<IntegratedSearchResponse>()
    const search = vi.fn().mockReturnValue(pending.promise)
    render(<IntegratedSearch repository={{ search }} onSelect={vi.fn()} />)

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    await waitFor(() => expect(search).toHaveBeenCalledTimes(4))
    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))
    await act(async () => pending.resolve(response([], [item('COMPLEX', '1', '서울 단지')], [])))

    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    expect(screen.queryByText('서울 단지')).not.toBeInTheDocument()
  })

  it('일부 유형 실패 시 내부 원문 없이 성공 결과와 해당 유형 재시도를 함께 표시한다', async () => {
    const successful = response([], [item('COMPLEX', '1', '서울 단지')], [], [{
      message: 'Harness API fixture missing: /api/v1/regions',
      type: 'REGION',
    }])
    const repository = repositoryWith(successful)
    render(<IntegratedSearch repository={repository} onSelect={vi.fn()} />)

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    expect(await screen.findByRole('button', { name: /서울 단지/ })).toBeVisible()
    expect(screen.queryByText(/Harness API|\/api\/v1\/regions/)).not.toBeInTheDocument()
    // 불러오지 못한 묶음은 찾은 결과 뒤에 둔다.
    expect(screen.getAllByRole('heading', { level: 3 }).map(({ textContent }) => textContent)).toEqual(['단지', '지역'])
    fireEvent.click(screen.getByRole('button', { name: '지역 다시 시도' }))
    await waitFor(() => expect(repository.search).toHaveBeenCalledTimes(5))
    expect(repository.search).toHaveBeenLastCalledWith('서울', false, 0, expect.any(AbortSignal), 'REGION')
    expect(screen.getByText('서울 단지')).toBeVisible()
  })
})

function repositoryWith(result: IntegratedSearchResponse): IntegratedSearchRepository {
  return { search: vi.fn().mockResolvedValue(result) }
}

function response(
  announcements: readonly SearchResultItem[],
  complexes: readonly SearchResultItem[],
  regions: readonly SearchResultItem[],
  failures: IntegratedSearchResponse['failures'] = [],
): IntegratedSearchResponse {
  return { announcements, complexes, failures, hasNext: false, page: 0, query: '서울', regions, size: 5, totalCount: null }
}

function item(
  type: SearchResultItem['type'],
  id: string,
  title: string,
): SearchResultItem {
  return {
    applicationStatus: type === 'ANNOUNCEMENT' ? 'APPLYING' : null,
    id,
    latitude: type === 'ANNOUNCEMENT' ? null : 37.5,
    longitude: type === 'ANNOUNCEMENT' ? null : 127,
    publishedAt: type === 'ANNOUNCEMENT' ? '2026-09-01' : null,
    regionCode: type === 'REGION' ? id : null,
    subtitle: '서울특별시 중구',
    title,
    type,
  }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((resolvePromise) => {
    resolve = resolvePromise
  })
  return { promise, resolve }
}

vi.mock('../../privacy/usePrivacy', () => {
  const notices = [{ key: 'NOTIFICATION_NOTICE', version: 'notification-2026-10-09-v1' }]
  return { usePrivacyNotices: () => ({ notices, error: false, retry: vi.fn() }) }
})

import type { NotificationInterestRepository } from '../../notifications/interest/notificationInterestRepository'
import { MemoryRouter } from 'react-router'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { IntegratedSearch } from './IntegratedSearch.tsx'
import { NotificationInterestProvider } from '../../notifications/interest/NotificationInterest'
import { createIntegratedSearchRepository } from './integratedSearchRepository'
import type {
  IntegratedSearchRepository,
  IntegratedSearchResponse,
  SearchResultItem,
} from './integratedSearchRepository.ts'

vi.mock('../../housing/regionBoundaryCatalog.ts', () => ({
  findRegionBoundaryMetadata: (code: string) => code === '41111' ? { regionCode: code } : null,
}))

describe('IntegratedSearch', () => {
  it('네이버 위치 응답을 해석해 최대 5개 지하철역을 표시하고 더보기 없이 지도 선택으로 전달한다', async () => {
    const onSelect = vi.fn()
    const fetcher = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/locations/search' && url.searchParams.get('type') === 'SUBWAY_STATION') {
        return new Response(JSON.stringify({ data: {
          items: Array.from({ length: 5 }, (_, index) => ({
            type: 'SUBWAY_STATION', id: `naver-subway:${index}`, title: `서울역 ${index + 1}`,
            subtitle: '지하철역 · 서울 중구', latitude: 37.5547, longitude: 126.9707,
          })), page: 0, size: 5, hasNext: false, totalCount: 5,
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

    const subwayStations = screen.getByRole('region', { name: '지하철역' })
    expect(await within(subwayStations).findByRole('button', { name: /서울역 5/ })).toBeEnabled()
    expect(within(subwayStations).getAllByRole('listitem')).toHaveLength(5)
    expect(within(subwayStations).queryByRole('button', { name: /더보기/ })).not.toBeInTheDocument()
    fireEvent.click(within(subwayStations).getByRole('button', { name: /서울역 1/ }))
    expect(onSelect).toHaveBeenCalledWith(expect.objectContaining({
      type: 'SUBWAY_STATION', latitude: 37.5547, longitude: 126.9707, regionCode: null,
    }))
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByRole('searchbox')).toHaveFocus()
  })

  it('지하철역의 이름과 주소를 표시하고 선택한 지하철역을 전달한다', async () => {
    const station = { ...item('SUBWAY_STATION', '123', '서울역'), subtitle: '지하철역 · 서울 중구' }
    const onSelect = vi.fn()
    render(<IntegratedSearch repository={repositoryWith({ ...response([], [], []), subwayStations: [station] })} onSelect={onSelect} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울역' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울역.*지하철역.*서울 중구/ }))

    expect(onSelect).toHaveBeenCalledWith(station)
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByRole('searchbox')).toHaveFocus()
  })

  it('공고 결과의 접수 상태와 게시일을 목록·상세와 같은 표기로 보여 준다', async () => {
    const closed = { ...item('ANNOUNCEMENT', '2', '마감된 공고'), applicationStatus: 'CLOSED' }
    render(<IntegratedSearch repository={repositoryWith(response([item('ANNOUNCEMENT', '1', '서울 공고'), closed], [], []))} onSelect={vi.fn()} />)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    const announcements = await screen.findByRole('region', { name: '공고' })
    const applying = await within(announcements).findByRole('button', { name: /서울 공고/ })
    expect(within(applying).getByText('접수중')).toBeVisible()
    expect(within(applying).getByText('2026.09.01')).toHaveAttribute('dateTime', '2026-09-01')
    expect(within(within(announcements).getByRole('button', { name: /마감된 공고/ })).getByText('접수마감')).toBeVisible()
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

    const summary = await screen.findByText('지역·지하철역·단지 검색 결과가 없어요.')
    const announcements = screen.getByRole('region', { name: '공고' })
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
    const suggestion = await screen.findByRole('button', { name: /서울특별시 전체/ })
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

  it('검색창만 표시하다 공백을 제외한 두 글자부터 검색하고 지우면 목록을 닫는다', async () => {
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

      fireEvent.change(input, { target: { value: '' } })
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

    expect(body).toContainElement(screen.getByText('지역 검색 중이에요.'))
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
    await screen.findByText('서울 행복주택 공고')
    expect(await screen.findByText('지하철역 검색 결과가 없어요.')).toBeVisible()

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

  it.each(['REGION', 'COMPLEX', 'ANNOUNCEMENT'] as const)('%s 결과를 선택하면 검색을 닫고 다시 검색할 수 있다', async (type) => {
    const selected = item(type, '11', '서울 선택 결과')
    const repository = repositoryWith(response(
      type === 'ANNOUNCEMENT' ? [selected] : [],
      type === 'COMPLEX' ? [selected] : [],
      type === 'REGION' ? [selected] : [],
    ))
    const onActiveChange = vi.fn()
    let activeAtSelection: unknown
    const onSelect = vi.fn(() => { activeAtSelection = onActiveChange.mock.lastCall?.[0] })
    render(<IntegratedSearch repository={repository} onSelect={onSelect} onActiveChange={onActiveChange} />)
    const input = screen.getByRole('searchbox')
    fireEvent.change(input, { target: { value: '서울' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울 선택 결과.*서울특별시/ }))

    expect(onSelect).toHaveBeenCalledExactlyOnceWith(selected)
    expect(activeAtSelection).toBe(false)
    expect(input).toHaveValue('')
    expect(input).toHaveFocus()
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /서울 선택 결과.*서울특별시/ })).not.toBeInTheDocument()
    expect(onActiveChange).toHaveBeenLastCalledWith(false)
    expect(vi.mocked(repository.search).mock.calls.every((call) => call[3].aborted)).toBe(true)

    fireEvent.change(input, { target: { value: '서울' } })
    expect(await screen.findByRole('button', { name: /서울 선택 결과.*서울특별시/ })).toBeVisible()
    expect(onActiveChange).toHaveBeenLastCalledWith(true)
    expect(repository.search).toHaveBeenCalledTimes(8)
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
    fireEvent.click(await screen.findByRole('button', { name: /^수원시\s*서울/ }))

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
    expect(screen.getByText('서울특별시')).toBeVisible()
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
    expect(await screen.findByText('부산 단지')).toBeVisible()

    await act(async () => previousPage.resolve(response([], [item('COMPLEX', 'old', '서울 추가 단지')], [])))

    expect(signals.every((signal) => signal.aborted)).toBe(true)
    expect(screen.queryByText('서울 단지')).not.toBeInTheDocument()
    expect(screen.queryByText('서울 추가 단지')).not.toBeInTheDocument()
    expect(screen.getByText('부산 단지')).toBeVisible()
    expect(search).toHaveBeenCalledWith('부산', false, 0, expect.any(AbortSignal), 'COMPLEX')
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

    expect(await screen.findByText('서울 단지')).toBeVisible()
    expect(screen.queryByText(/Harness API|\/api\/v1\/regions/)).not.toBeInTheDocument()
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

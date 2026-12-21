import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { SourceDataPage } from './SourceDataPage'
import { getSourceData, type SourcePage } from './sourceApi'
import { newWindowName } from '../../test/newWindowName'

vi.mock('./sourceApi', async original => ({
  ...(await original<typeof import('./sourceApi')>()), getSourceData: vi.fn(),
}))
const fetchSources = vi.mocked(getSourceData)
const fixture: SourcePage = {
  items: [{ id: 7, sourceKey: 'A:7', name: '두꺼비 단지',
    sourceUrl: 'https://apis.data.go.kr/1613000/HWSPR04/rentalHouseGwList',
    originalUrl: 'https://www.myhome.go.kr/announcement/7',
    collectedAt: '2026-10-03T03:00:00Z', sourceUpdatedAt: null,
    raw: { hsmp_nm: '두꺼비 단지', bass_cnvrs_gtn_lmt: '20000000', bass_mt_rntchrg: '170800',
      household_count: 0, nested: { available: false } } }],
  page: 0, totalElements: 21, totalPages: 2, hasNext: true,
}
beforeEach(() => {
  fetchSources.mockReset().mockResolvedValue(fixture)
})

it('SH 원천은 공식 게시판과 키 없는 수집으로 안내하고 HTML을 텍스트로 표시한다', async () => {
  fetchSources.mockResolvedValue({ ...fixture, items: [{ ...fixture.items[0], name: 'SH 공고',
    raw: { title: 'SH 공고', body_text: '<script>window.shUnsafe = true</script>' } }] })
  renderPage('/admin/sources?category=SH_ANNOUNCEMENT')
  const table = await screen.findByRole('table', { name: 'SH 공고 원천 목록 · 1페이지' })
  expect(screen.getByRole('link', { name: newWindowName('공식 게시판') })).toHaveAttribute('href',
    'https://www.i-sh.co.kr/main/lay2/program/S1T294C295/www/brd/m_241/list.do?multi_itm_seqs=2')
  expect(screen.getByRole('link', { name: '공고 수집으로 이동' })).toHaveAttribute('href', '/admin/ingest/announcements')
  expect(screen.queryByRole('link', { name: newWindowName('API 설명·키 발급') })).not.toBeInTheDocument()
  expect(table).toHaveTextContent('<script>window.shUnsafe = true</script>')
  expect(table).toHaveTextContent('본문 텍스트')
  expect(table.querySelector('script')).toBeNull()
})
const ghRaw = {
  title: 'GH 공고', supply_type: '국민임대', notice: '안내',
  districts: [
    { name: '다산 센트럴파크6단지', address: '남양주시 다산동 1-1', heatingType: '개별난방',
      schedules: [{ label: '접수', value: '11.10' }], housingTypes: [
      { name: '33A', exclusiveArea: '33.1', supplyCount: '120', rentalDeposit: '1,000,000', monthlyRent: '90,000',
        recruitmentRound: '1', applicationStatus: '접수중', detail: { supplyArea: '45.2', contractArea: '60.1' } },
      { name: '46B', exclusiveArea: '46.0', supplyCount: '30', rentalDeposit: '2,000,000', monthlyRent: '150,000' },
    ] },
    { name: '의정부 장암', address: '의정부시 장암동 2', housingTypes: [] },
  ],
}
it('GH 원천은 GH주택청약센터 게시판과 키 없는 수집으로 안내한다', async () => {
  fetchSources.mockResolvedValue({ ...fixture, items: [{ ...fixture.items[0], name: 'GH 공고', raw: ghRaw }] })
  renderPage('/admin/sources?category=GH_ANNOUNCEMENT')
  const table = await screen.findByRole('table', { name: 'GH 공고 원천 목록 · 1페이지' })
  expect(screen.getByRole('link', { name: newWindowName('공식 게시판') })).toHaveAttribute('href',
    'https://apply.gh.or.kr/sb/sr/sr7150/selectPbancRentHouseList.do')
  expect(screen.getByRole('link', { name: '공고 수집으로 이동' })).toHaveAttribute('href', '/admin/ingest/announcements')
  expect(within(table).getByRole('columnheader', { name: '공급유형 (supply_type)' })).toBeVisible()
  expect(table.querySelector('[data-field="districts[0].housingTypes[0].supplyCount"]')).toBeNull()
  expect(table.querySelector('[data-field="districts[0].name"]')).toBeNull()
  // 공급 표에 없는 지구 항목은 공고 표에 남아 정보가 사라지지 않는다.
  expect(within(table).getByRole('columnheader', { name: '공급일정 (districts[0].schedules[0].label)'.replace('공급일정', '일정 이름') })).toBeVisible()
})
it('GH 공급 표는 주택형당 한 행으로 펼치고 팝업을 못 받은 주택형은 빈칸과 구별해 표시한다', async () => {
  fetchSources.mockResolvedValue({ ...fixture, items: [{ ...fixture.items[0], name: 'GH 공고', raw: ghRaw }] })
  renderPage('/admin/sources?category=GH_ANNOUNCEMENT')
  const supply = await screen.findByRole('table', { name: 'GH 주택형별 공급 정보' })
  const rows = within(supply).getAllByRole('row').slice(1)
  expect(rows).toHaveLength(3)
  const headers = within(supply).getAllByRole('columnheader').map(header => header.textContent)
  const values = (row: HTMLElement) => Object.fromEntries(
    [...row.children].map((cell, index) => [headers[index], cell.textContent]))
  expect(headers.slice(0, 9)).toEqual(['공고', '지구', '지번 주소', '주택형', '전용면적', '금회공급', '보증금', '월임대료', '인터넷청약 상태'])
  expect(values(rows[0])).toMatchObject({ 공고: 'GH 공고', 지구: '다산 센트럴파크6단지', '지번 주소': '남양주시 다산동 1-1',
    주택형: '33A', 전용면적: '33.1', 금회공급: '120', 보증금: '1,000,000', 월임대료: '90,000',
    '모집 회차': '1', 난방방식: '개별난방', '팝업 공급면적': '45.2', '팝업 계약면적': '60.1', '상세 수집 상태': '수집됨' })
  expect(values(rows[1])).toMatchObject({ 주택형: '46B', 금회공급: '30', '팝업 공급면적': '기록 없음', '상세 수집 상태': '미수집' })
  expect(values(rows[2])).toMatchObject({ 지구: '의정부 장암', '지번 주소': '의정부시 장암동 2', '상세 수집 상태': '주택형 없음' })
  expect(rows[0]).not.toHaveTextContent('미수집')
})
it('GH 공고에 주택형이 없거나 공급정보가 없으면 그 사실을 한 행으로 표시한다', async () => {
  fetchSources.mockResolvedValue({ ...fixture, items: [
    { ...fixture.items[0], sourceKey: 'gh:1', name: '주택형 없음', raw: { title: 'a', districts: [{ name: '지구', housingTypes: [] }] } },
    { ...fixture.items[0], sourceKey: 'gh:2', name: '지구 없음', raw: { title: 'b' } },
  ] })
  renderPage('/admin/sources?category=GH_ANNOUNCEMENT')
  const supply = await screen.findByRole('table', { name: 'GH 주택형별 공급 정보' })
  const rows = within(supply).getAllByRole('row').slice(1)
  expect(rows).toHaveLength(2)
  expect(rows[0]).toHaveTextContent('지구')
  expect(rows[0]).toHaveTextContent('주택형 없음')
  expect(rows[1]).toHaveTextContent('공급정보 없음')
})
it('GH가 아닌 원천에는 주택형별 공급 표를 두지 않는다', async () => {
  renderPage('/admin/sources?category=SH_ANNOUNCEMENT')
  await screen.findByRole('table', { name: /SH 공고 원천 목록/ })
  expect(screen.queryByRole('table', { name: 'GH 주택형별 공급 정보' })).not.toBeInTheDocument()
})

function renderPage(entry = '/admin/sources') {
  return render(<MemoryRouter initialEntries={[entry]}><SourceDataPage /></MemoryRouter>)
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>(complete => { resolve = complete })
  return { promise, resolve }
}

it('모든 저장 항목을 펼침 없이 한 행에 표시하고 항목 뜻과 원천 키를 함께 보여준다', async () => {
  renderPage()
  expect(await screen.findByText('두꺼비 단지')).toBeVisible()
  const table = screen.getByRole('table', { name: '마이홈 단지 원천 목록 · 1페이지' })
  // 수집 API 주소는 메뉴 아래에 따로 보이지 않는다(원천 안내 링크가 같은 곳을 가리킨다).
  expect(screen.queryByText('수집 API URL')).not.toBeInTheDocument()
  expect(within(table).getByRole('link', { name: newWindowName(fixture.items[0].originalUrl!) })).toHaveAttribute('href', fixture.items[0].originalUrl)
  expect(screen.getByText('21건')).toBeVisible()
  expect(within(table).getByRole('columnheader', { name: '기본 전환보증금 (bass_cnvrs_gtn_lmt)' })).toBeVisible()
  expect(within(table).getByRole('columnheader', { name: '기본 월임대료 (bass_mt_rntchrg)' })).toBeVisible()
  expect(within(table).getByRole('columnheader', { name: '의미 확인 필요 (household_count)' })).toBeVisible()
  expect(within(table).getByRole('cell', { name: '20000000' })).toBeVisible()
  expect(within(table).getByRole('cell', { name: '0' })).toBeVisible()
  expect(within(table).getByRole('cell', { name: 'false' })).toBeVisible()
  expect(within(table).getAllByRole('row')).toHaveLength(2)
  expect(screen.queryByRole('button', { name: /저장 항목/ })).not.toBeInTheDocument()
  expect(document.querySelector('pre')).toBeNull()
  expect(screen.getByRole('link', { name: newWindowName('API 설명·키 발급') })).toHaveAttribute('href', 'https://www.data.go.kr/data/15110581/openapi.do')
})

it('검색·분류를 URL에 보존하고 페이지 이동 후 새 조회에서 첫 페이지로 돌아간다', async () => {
  renderPage('/admin/sources?category=MYHOME_ANNOUNCEMENT&keyword=두꺼비')
  await screen.findByText('두꺼비 단지')
  expect(fetchSources).toHaveBeenLastCalledWith('MYHOME_ANNOUNCEMENT', '두꺼비', 0, expect.any(AbortSignal))
  fireEvent.click(screen.getByRole('button', { name: /^다음$/ }))
  await waitFor(() => expect(fetchSources).toHaveBeenLastCalledWith('MYHOME_ANNOUNCEMENT', '두꺼비', 1, expect.any(AbortSignal)))
  expect(screen.queryByRole('tab', { name: 'LH 공고 공급' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('tab', { name: 'LH 공고 상세' }))
  fireEvent.change(screen.getByLabelText('이름·원천 식별자'), { target: { value: '  상세  ' } })
  fireEvent.click(screen.getByRole('button', { name: /^조회$/ }))
  await waitFor(() => expect(fetchSources).toHaveBeenLastCalledWith('LH_ANNOUNCEMENT_DETAIL', '상세', 0, expect.any(AbortSignal)))
})

it.each(['페이지 이동', '새로고침'])('%s 중 표와 스크롤 위치를 유지하고 새 결과로 바꾼다', async action => {
  const pending = deferred<SourcePage>()
  fetchSources.mockResolvedValueOnce(fixture).mockReturnValueOnce(pending.promise)
  renderPage()
  const table = await screen.findByRole('table', { name: '마이홈 단지 원천 목록 · 1페이지' })
  const region = screen.getByRole('region', { name: '원천 데이터 목록 가로 스크롤' })
  const pagination = screen.getByRole('navigation', { name: '목록 페이지' })
  region.scrollLeft = 360
  region.scrollTop = 240

  fireEvent.click(screen.getByRole('button', { name: action === '페이지 이동' ? /^다음$/ : '목록 새로고침' }))
  await waitFor(() => expect(fetchSources).toHaveBeenCalledTimes(2))
  expect(screen.getByRole('status')).toHaveTextContent('원천 데이터를 불러오는 중')
  expect(region.closest('[aria-busy]')).toHaveAttribute('aria-busy', 'true')
  expect(screen.getByRole('table', { name: '마이홈 단지 원천 목록 · 1페이지' })).toBe(table)
  expect(screen.getByRole('region', { name: '원천 데이터 목록 가로 스크롤' })).toBe(region)
  expect(screen.getByRole('navigation', { name: '목록 페이지' })).toBe(pagination)
  expect(table).toHaveTextContent('두꺼비 단지')
  expect(region.scrollLeft).toBe(360)
  expect(region.scrollTop).toBe(240)
  expect(within(pagination).getByRole('button', { name: '2페이지' })).toBeDisabled()
  expect(within(pagination).getByRole('button', { name: '다음' })).toBeDisabled()
  expect(within(pagination).getByRole('button', { name: '이동' })).toBeDisabled()

  const nextPage = action === '페이지 이동' ? 1 : 0
  await act(async () => pending.resolve({ ...fixture, page: nextPage, hasNext: nextPage === 0,
    items: [{ ...fixture.items[0], id: 8, sourceKey: 'A:8', raw: { ...fixture.items[0].raw, hsmp_nm: '새로 받은 단지' } }] }))
  expect(screen.getByRole('table', { name: `마이홈 단지 원천 목록 · ${nextPage + 1}페이지` })).toBe(table)
  expect(screen.getByRole('region', { name: '원천 데이터 목록 가로 스크롤' })).toBe(region)
  expect(screen.getByRole('navigation', { name: '목록 페이지' })).toBe(pagination)
  expect(table).toHaveTextContent('새로 받은 단지')
  expect(table).not.toHaveTextContent('두꺼비 단지')
  expect(region.scrollLeft).toBe(360)
  expect(region.scrollTop).toBe(240)
  expect(region.closest('[aria-busy]')).toHaveAttribute('aria-busy', 'false')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  expect(within(pagination).getByRole('button', { name: `${nextPage + 1}페이지` })).toHaveAttribute('aria-current', 'page')
  expect(within(pagination).getByRole('button', { name: '이동' })).toBeEnabled()
})

it.each(['분류', '검색어'])('%s 변경 후 새 조회 중에는 이전 원천 데이터를 표시하지 않는다', async change => {
  const pending = deferred<SourcePage>()
  fetchSources.mockResolvedValueOnce(fixture).mockReturnValueOnce(pending.promise)
  renderPage()
  await screen.findByRole('table', { name: '마이홈 단지 원천 목록 · 1페이지' })
  if (change === '분류') {
    fireEvent.click(screen.getByRole('tab', { name: 'LH 임대 단지' }))
  } else {
    fireEvent.change(screen.getByLabelText('이름·원천 식별자'), { target: { value: '새 조회' } })
    fireEvent.click(screen.getByRole('button', { name: '조회' }))
  }
  await waitFor(() => expect(fetchSources).toHaveBeenCalledTimes(2))
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.queryByText('두꺼비 단지')).not.toBeInTheDocument()
  expect(screen.getByRole('status')).toHaveTextContent('원천 데이터를 불러오는 중')

  await act(async () => pending.resolve({ ...fixture, items: [{ ...fixture.items[0], raw: { hsmp_nm: '새 조회 단지' } }] }))
  expect(screen.getByRole('table', { name: `${change === '분류' ? 'LH 임대 단지' : '마이홈 단지'} 원천 목록 · 1페이지` })).toHaveTextContent('새 조회 단지')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

it('원천별 탭을 키보드로 이동하고 선택한 분류를 조회한다', async () => {
  renderPage()
  await screen.findByText('두꺼비 단지')
  expect(screen.getAllByRole('tab')).toHaveLength(7)
  const first = screen.getByRole('tab', { name: '마이홈 단지' })
  expect(first).toHaveAttribute('aria-selected', 'true')
  fireEvent.keyDown(first, { key: 'ArrowRight' })
  await waitFor(() => expect(fetchSources).toHaveBeenLastCalledWith('LH_LEASE_CATALOG', '', 0, expect.any(AbortSignal)))
  const next = screen.getByRole('tab', { name: 'LH 임대 단지' })
  expect(next).toHaveAttribute('aria-selected', 'true')
  expect(next).toHaveFocus()
  // 수집을 멈춘 마이홈 공고는 과거 원천 확인용이라 탭 맨 뒤에 있다.
  expect(screen.getAllByRole('tab').at(-1)).toHaveAccessibleName('마이홈 공고(수집 중단)')
  fireEvent.keyDown(next, { key: 'End' })
  await waitFor(() => expect(fetchSources).toHaveBeenLastCalledWith('MYHOME_ANNOUNCEMENT', '', 0, expect.any(AbortSignal)))
})

it('수집 링크는 분류에 맞는 수집 화면으로 보내고 수집을 멈춘 마이홈 공고에는 두지 않는다', async () => {
  renderPage('/admin/sources?category=LH_LEASE_CATALOG&failureReturnTo=%2Fadmin%2Ffailures')
  await screen.findByText('두꺼비 단지')
  expect(screen.getByRole('link', { name: '단지 수집으로 이동' }))
    .toHaveAttribute('href', '/admin/ingest/complexes?failureReturnTo=%2Fadmin%2Ffailures')
  expect(screen.queryByText(/API 키 입력/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('tab', { name: 'LH 공고 목록' }))
  expect(await screen.findByRole('link', { name: '공고 수집으로 이동' }))
    .toHaveAttribute('href', '/admin/ingest/announcements?failureReturnTo=%2Fadmin%2Ffailures')
  fireEvent.click(screen.getByRole('tab', { name: '마이홈 공고(수집 중단)' }))
  await waitFor(() => expect(screen.queryByRole('link', { name: /수집으로 이동/ })).not.toBeInTheDocument())
})

it('마이홈 공고의 최소 월임대료를 단지의 기본 월임대료와 구분한다', async () => {
  fetchSources.mockResolvedValueOnce({ ...fixture, items: [{ ...fixture.items[0], raw: { pblanc_nm: '두꺼비 공고', mt_rntchrg: '12300' } }] })
  renderPage('/admin/sources?category=MYHOME_ANNOUNCEMENT')
  const table = await screen.findByRole('table', { name: '마이홈 공고(수집 중단) 원천 목록 · 1페이지' })
  expect(within(table).getByRole('columnheader', { name: '최소 월임대료 (mt_rntchrg)' })).toBeVisible()
  expect(within(table).getByRole('cell', { name: '12300' })).toBeVisible()
})

it('행마다 다른 저장 항목을 같은 열에 맞추고 null·누락·큰 숫자를 보존한다', async () => {
  fetchSources.mockResolvedValueOnce({ ...fixture, items: [
    { ...fixture.items[0], raw: { hsmp_nm: '첫 단지', bass_rent_gtn: '9007199254740993123', unknown: null,
      extra: '첫 행에만 있는 항목', serviceKey: 'test-only-secret' } },
    { ...fixture.items[0], id: 8, sourceKey: 'A:8', raw: { hsmp_nm: '둘째 단지', bass_rent_gtn: '0', unknown: '' } },
  ] })
  renderPage()
  const table = await screen.findByRole('table', { name: '마이홈 단지 원천 목록 · 1페이지' })
  expect(within(table).getAllByRole('row')).toHaveLength(3)
  expect(table).toHaveTextContent('9007199254740993123')
  expect(table).toHaveTextContent('값 없음 (null)')
  expect(table).toHaveTextContent('빈 문자열')
  expect(table).toHaveTextContent('기록 없음')
  expect(table).toHaveTextContent('비공개')
  expect(table).not.toHaveTextContent('test-only-secret')
})

it('조회 실패를 빈 결과로 표시하지 않고 재시도한다', async () => {
  fetchSources.mockRejectedValueOnce(new Error('접속 실패'))
  renderPage()
  expect(await screen.findByRole('alert')).toHaveTextContent('접속 실패')
  expect(screen.queryByText('표시할 원천 데이터가 없습니다.')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '다시 불러오기' }))
  expect(await screen.findByText('두꺼비 단지')).toBeVisible()
})

it('빈 목록과 수집 시각·공식 원문 미기록을 구분해 표시한다', async () => {
  fetchSources.mockResolvedValueOnce({ ...fixture, items: [{ ...fixture.items[0], originalUrl: null, collectedAt: null }] })
  renderPage()
  await screen.findByText('두꺼비 단지')
  expect(screen.getAllByText('기록 없음')).toHaveLength(2)
  fetchSources.mockResolvedValueOnce({ items: [], page: 0, totalElements: 0, totalPages: 0, hasNext: false })
  fireEvent.click(screen.getByRole('button', { name: '목록 새로고침' }))
  expect(await screen.findByText('표시할 원천 데이터가 없습니다.')).toBeVisible()
  expect(screen.getByRole('button', { name: /^다음$/ })).toBeDisabled()
})

it.each(['category=UNSUPPORTED', 'page=-1', 'page=0.5', 'page=2147483648'])('잘못된 조회 주소 %s를 요청 전에 안내한다', async query => {
  renderPage(`/admin/sources?${query}`)
  expect(screen.getByRole('alert')).toHaveTextContent('조회 주소')
  expect(fetchSources).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: '검색 초기화' }))
  expect(await screen.findByText('두꺼비 단지')).toBeVisible()
})

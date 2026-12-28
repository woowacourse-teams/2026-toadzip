import { MemoryRouter } from 'react-router'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { IngestFailurePanel } from './IngestFailurePanel'
import { retryLhRefinement, getFailureReview, getFailureReviews, type FailureReview, type FailureReviewPageData } from './failureReviewApi'
import { newWindowName } from '../../test/newWindowName'

vi.mock('./failureReviewApi', () => ({retryLhRefinement:vi.fn(), getFailureReviews:vi.fn(), getFailureReview:vi.fn()}))
const fetchFailures = vi.mocked(getFailureReviews)
const row: FailureReview = {
  id:1,category:'refinement',target:'공고 A',sourceKey:'SH:A',source:'SH_ANNOUNCEMENT',
  reason:'SOURCE_REFINEMENT_FAILED',detail:'원천 정제를 완료하지 못했습니다.',status:'PENDING',
  occurredAt:'2026-09-26T03:00:00Z',occurrenceCount:2,recurrenceCount:0,lastResolvedAt:null,
  executionId:'run-1',raw:{},productLinkStatus:'UNKNOWN',product:null,name:'공고 A',identifier:'SH:A',
}
const page = (items:FailureReview[] = [row], number = 0):FailureReviewPageData =>
  ({items,page:number,totalElements:41,totalPages:3,hasNext:number<2})
beforeEach(() => {
  fetchFailures.mockReset()
  vi.mocked(getFailureReview).mockReset().mockImplementation(async (category, id) => {
    const data = await fetchFailures.mock.results.at(-1)?.value as FailureReviewPageData
    return data.items.find(item => item.category === category && item.id === id) ?? row
  })
  Object.defineProperty(HTMLDialogElement.prototype,'showModal',{configurable:true,value:function(this:HTMLDialogElement){this.setAttribute('open','')}})
  Object.defineProperty(HTMLDialogElement.prototype,'close',{configurable:true,value:function(this:HTMLDialogElement){this.removeAttribute('open');this.dispatchEvent(new Event('close'))}})
})

it('목록에서 대상·원인과 행을 가르는 세부 원인·발생 시각을 보여 주고 확인·처리 창에서 같은 기록을 연다', async () => {
  fetchFailures.mockResolvedValue(page())
  render(<IngestFailurePanel initialCategory="refinement" executionId="run-1" />, {wrapper:MemoryRouter})
  expect(await screen.findByText('공고 A')).toBeVisible()
  expect(screen.getAllByRole('columnheader').map(header => header.textContent)).toEqual(['대상','원인','세부 원인','발생 시각','상태','확인·처리'])
  const cells = within(screen.getAllByRole('row')[1]).getAllByRole('cell').map(cell => cell.textContent)
  expect(cells.slice(0,3)).toEqual(['원천을 공고로 만들지 못함', row.detail, '2026. 09. 26. 12:00'])
  expect(screen.getByRole('rowheader')).toHaveTextContent('공고 A기관 공고 정제')
  expect(screen.getByText('총 41건 · 최근 발생순 · 실행 필터 적용')).toBeVisible()
  fireEvent.click(screen.getByRole('button',{name:`확인·처리: ${row.target}`}))
  expect(within(screen.getByRole('dialog')).getByText(text => text.includes(row.detail))).toBeVisible()
  expect(fetchFailures).toHaveBeenCalledWith('announcement','refinement','PENDING',0,expect.any(AbortSignal), {keyword:'',executionId:'run-1'})
})

it('조회 실패를 빈 목록으로 표시하지 않고 재시도한다', async () => {
  fetchFailures.mockRejectedValueOnce(new Error('접속 실패')).mockResolvedValueOnce(page())
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  expect(await screen.findByRole('alert')).toHaveTextContent('접속 실패')
  expect(screen.queryByText('해당 상태의 오류가 없습니다.')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'다시 조회'}))
  expect(await screen.findByText('공고 A')).toBeVisible()
})

it('확인·처리 안에서 원문을 중첩 경로와 값의 표로 표시한다', async () => {
  fetchFailures.mockResolvedValue(page([{...row,raw:{request:{page:0,completed:false},originalUrl:'https://example.com/notice'}}]))
  const {container}=render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:`확인·처리: ${row.target}`}))
  const dialog=screen.getByRole('dialog',{name:'문제 확인·처리'})
  fireEvent.click(within(dialog).getByText('서비스 데이터·실패 기록 원문'))
  const table=within(dialog).getByRole('table',{name:'실패 기록 원문'})
  expect(table).toHaveTextContent('request.page0')
  expect(table).toHaveTextContent('request.completedfalse')
  expect(within(dialog).getByRole('link',{name:newWindowName('https://example.com/notice')})).toBeVisible()
  expect(container.querySelector('pre')).toBeNull()
  fireEvent.click(within(dialog).getByRole('button',{name:'닫기'}))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('페이지와 해결 이력을 조회하고 단계·상태를 바꾸면 첫 페이지로 돌아간다', async () => {
  fetchFailures.mockImplementation(async (_domain,_category,_status,number) => page([row],number))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  await screen.findByText('공고 A')
  fireEvent.click(screen.getByRole('button',{name:'다음'}))
  await waitFor(() => expect(fetchFailures.mock.lastCall?.slice(0,4)).toEqual(['announcement','refinement','PENDING',1]))
  fireEvent.change(screen.getByLabelText('문제 단계'),{target:{value:'collection'}})
  await waitFor(() => expect(fetchFailures.mock.lastCall?.slice(0,4)).toEqual(['announcement','collection','PENDING',0]))
  fireEvent.change(screen.getByLabelText('처리 상태'),{target:{value:'RESOLVED'}})
  await waitFor(() => expect(fetchFailures.mock.lastCall?.slice(0,4)).toEqual(['announcement','collection','RESOLVED',0]))
})

it('수집 요청은 지역과 조치로 표시하고 원문은 상세에 보존한다', async () => {
  const request='brtcCode=47&signguCode=130&pageNo=1&numOfRows=500'
  fetchFailures.mockResolvedValue(page([{...row,category:'collection',target:request,sourceKey:request,source:'MYHOME_COMPLEX',
    reason:'ExternalDataRequestException',detail:'HTTP 429, resultCode=23, 초당 서비스 요청제한 횟수 초과 에러',
    executionId:'old-run',raw:{requestDescription:request}}]))
  render(<IngestFailurePanel domain="complex" initialCategory="collection" executionId="run-1" />, {wrapper:MemoryRouter})
  expect(await screen.findByText('경상북도 경주시')).toBeVisible()
  expect(screen.getByText(/요청 1페이지 · 페이지당 500건/)).toBeVisible()
  expect(screen.getByText('요청 속도 제한')).toBeVisible()
  expect(screen.getByText('총 41건 · 최근 발생순 · 실행 필터 적용')).toBeVisible()
  fireEvent.click(screen.getByRole('button',{name:'확인·처리: 경상북도 경주시'}))
  expectReturnLink(within(screen.getByRole('dialog')).getByRole('link',{name:'API 키 입력·원천 수집'}), '/admin/ingest/complexes#complex-pipelines', 'collection:1')
})

it('공고 오류 상세는 고치기 전에 정제 재실행을 권하지 않는다', async () => {
  fetchFailures.mockResolvedValue(page())
  render(<IngestFailurePanel domain="announcement" executionId="run-1"/>, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:`확인·처리: ${row.target}`}))
  expect(within(screen.getByRole('dialog')).queryByRole('button',{name:'공고 정제 다시 실행'})).not.toBeInTheDocument()
})

it.each(['다음','새로고침'])('%s 응답 중 표와 가로·세로 스크롤 위치를 유지한다', async action => {
  let complete:(result:FailureReviewPageData)=>void=()=>{}
  const pending=new Promise<FailureReviewPageData>(resolve=>{complete=resolve})
  fetchFailures.mockResolvedValueOnce(page()).mockReturnValueOnce(pending)
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  const table=await screen.findByRole('table',{name:'공고 오류 목록 · 1페이지'})
  const region=screen.getByRole('region',{name:'실패 목록 가로 스크롤'})
  region.scrollLeft=280;region.scrollTop=200
  fireEvent.click(screen.getByRole('button',{name:action}))
  await waitFor(()=>expect(fetchFailures).toHaveBeenCalledTimes(2))
  expect(screen.getByRole('table')).toBe(table)
  expect(screen.getByRole('region',{name:'실패 목록 가로 스크롤'})).toBe(region)
  expect(screen.getByRole('status')).toHaveTextContent('오류 목록을 불러오는 중')
  expect(screen.getByRole('button',{name:'다음'})).toBeDisabled()
  const number=action==='다음'?1:0
  await act(async()=>complete(page([{...row,name:'새 공고'}],number)))
  expect(screen.getByRole('table',{name:`공고 오류 목록 · ${number+1}페이지`})).toBe(table)
  expect(table).toHaveTextContent('새 공고')
  expect(region.scrollLeft).toBe(280);expect(region.scrollTop).toBe(200)
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

it('빈 페이지에서도 표 영역과 이전 페이지 이동을 유지한다', async () => {
  fetchFailures.mockResolvedValueOnce(page()).mockResolvedValueOnce(page([],1))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  await screen.findByText('공고 A')
  const region=screen.getByRole('region',{name:'실패 목록 가로 스크롤'})
  fireEvent.click(screen.getByRole('button',{name:'다음'}))
  expect(await screen.findByText('이 페이지에 오류가 없습니다.')).toBeVisible()
  expect(screen.getByRole('region',{name:'실패 목록 가로 스크롤'})).toBe(region)
  expect(screen.getByRole('button',{name:'이전'})).toBeEnabled()
})

it('해결되어 미해결 목록에서 사라져도 처리창에서 개별 오류의 결과를 확인한다', async () => {
  fetchFailures.mockResolvedValueOnce(page()).mockResolvedValue({...page([],0),totalElements:0,totalPages:0,hasNext:false})
  vi.mocked(getFailureReview).mockResolvedValueOnce(row).mockResolvedValue({...row,status:'RESOLVED',lastResolvedAt:'2026-10-18T07:00:00Z'})
  const {rerender}=render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:`확인·처리: ${row.target}`}))
  expect(screen.getByRole('dialog')).toBeVisible()
  await waitFor(() => expect(screen.getByRole('button',{name:'다시 확인'})).toBeEnabled())
  rerender(<IngestFailurePanel initialCategory="refinement" executionId={null} refreshToken={1}/>)
  await waitFor(()=>expect(within(screen.getByRole('dialog')).getAllByText('해결됨')).toHaveLength(2))
  expect(getFailureReview).toHaveBeenLastCalledWith('refinement',1,expect.any(AbortSignal))
  fireEvent.click(screen.getByRole('button',{name:'닫기'}))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('기관 공고 정제 실패는 분류·원인과 다시 수집할 안내를 보이고 그 기관 원천으로 잇는다', async () => {
  const sh:FailureReview = {...row,id:5,category:'refinement',source:'SH_ANNOUNCEMENT',sourceKey:'SH:101',
    reason:'SOURCE_REFINEMENT_FAILED',detail:'원천 정제를 완료하지 못했습니다. 원인: IllegalStateException',
    raw:{sourceAnnouncementIdentifier:'SH:101'}}
  const lh:FailureReview = {...row,id:6,category:'refinement',source:'LH_ANNOUNCEMENT',sourceKey:'01:06:10:2026000123',
    target:'LH 공고',reason:'SOURCE_REFINEMENT_FAILED',raw:{panId:'2026000123'}}
  fetchFailures.mockResolvedValue(page([sh, lh]))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  expect(await screen.findAllByText('원천을 공고로 만들지 못함')).toHaveLength(2)
  expect(fetchFailures).toHaveBeenCalledWith('announcement','refinement','PENDING',0,expect.any(AbortSignal), {keyword:'',executionId:null})
  fireEvent.click(screen.getByRole('button',{name:`확인·처리: ${sh.target}`}))
  const dialog=within(screen.getByRole('dialog'))
  expect(dialog.getByText(text => text.includes('기관 공고 정제'))).toBeVisible()
  expect(dialog.getByText(text => text.includes('원인: IllegalStateException') && text.includes('공고 수집을 다시 실행하세요'))).toBeVisible()
  expectReturnLink(dialog.getByRole('link',{name:'원천 데이터'}), '/admin/sources?category=SH_ANNOUNCEMENT&keyword=SH%3A101', 'refinement:5')
  fireEvent.click(dialog.getByRole('button',{name:'닫기'}))
  fireEvent.click(screen.getByRole('button',{name:`확인·처리: ${lh.target}`}))
  expectReturnLink(dialog.getByRole('link',{name:'상세 원천'}),
    '/admin/sources?category=LH_ANNOUNCEMENT_DETAIL&keyword=2026000123', 'refinement:6')
  expectReturnLink(dialog.getByRole('link',{name:'목록 원천'}),
    '/admin/sources?category=LH_ANNOUNCEMENT_CATALOG&keyword=2026000123', 'refinement:6')
})

it('원천 데이터 화면이 다루지 않는 출처의 수집 실패에는 원천 링크를 두지 않는다', async () => {
  fetchFailures.mockResolvedValue(page([{...row, category:'collection', source:'LH_ANNOUNCEMENT_PAGE', raw:{requestDescription:'PAN_ID=2026000123'}}]))
  render(<IngestFailurePanel initialCategory="collection" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:/^확인·처리: /}))
  const dialog=within(screen.getByRole('dialog'))
  expect(dialog.getByRole('link',{name:'API 키 입력·원천 수집'})).toBeVisible()
  expect(dialog.queryByRole('link',{name:'원천 데이터'})).not.toBeInTheDocument()
})

const lhFailure: FailureReview = {...row, source:'LH_ANNOUNCEMENT', raw:{panId:'2026000123'},
  sourceKey:'03:06:10:2026000123', detail:'접수 시작 형식이 올바르지 않습니다. 원천 값 20261301'}

it('예외 이름만 남은 LH 오류는 실패 단계를 구분하고 재정제 결과로 세부 원인을 갱신한다', async () => {
  const previous = {...lhFailure, detail:'원천 정제를 완료하지 못했습니다. 원인: LhAnnouncementEnrichmentRejectedException'}
  fetchFailures.mockResolvedValue(page([previous]))
  vi.mocked(retryLhRefinement).mockResolvedValueOnce(lhFailure)
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  expect(await screen.findByText(/LH 상세 값을 해석하지 못했습니다/)).toBeVisible()
  fireEvent.click(screen.getByRole('button',{name:'확인·처리: 공고 A'}))
  const dialog = within(screen.getByRole('dialog'))
  const refine = dialog.getByRole('button',{name:'저장 원천으로 다시 정제'})
  await waitFor(() => expect(refine).toBeEnabled())
  fetchFailures.mockResolvedValue(page([lhFailure]))
  fireEvent.click(refine)
  expect(await dialog.findByRole('alert')).toHaveTextContent('다시 정제했지만 실패')
  expect(await dialog.findByText(/접수 시작.*20261301/)).toBeVisible()
})

it('저장 원천 재정제 중에는 중복 실행을 막고 성공하면 오류 목록과 상세를 갱신한다', async () => {
  fetchFailures.mockResolvedValue(page([lhFailure]))
  let finish!: (row: FailureReview) => void
  vi.mocked(retryLhRefinement).mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:'확인·처리: 공고 A'}))
  const dialog = within(screen.getByRole('dialog'))
  const refine = dialog.getByRole('button',{name:'저장 원천으로 다시 정제'})
  await waitFor(() => expect(refine).toBeEnabled())
  fireEvent.click(refine)
  expect(retryLhRefinement).toHaveBeenCalledWith(1,'REFINE')
  expect(dialog.getByRole('button',{name:'상세 다시 수집·정제'})).toBeDisabled()
  const resolved = {...lhFailure, status:'RESOLVED'}
  fetchFailures.mockResolvedValue(page([]))
  vi.mocked(getFailureReview).mockResolvedValue(resolved)
  await act(async () => finish(resolved))
  expect(dialog.queryByRole('button',{name:'저장 원천으로 다시 정제'})).toBeNull()
  expect(dialog.getByRole('heading',{name:/오류 기록 해결됨/})).toBeVisible()
  expect(screen.queryByRole('button',{name:'확인·처리: 공고 A'})).toBeNull()
})

it('재정제 성공 후 추가 조회가 실패해도 처리 응답의 해결 상태를 유지한다', async () => {
  fetchFailures.mockResolvedValue(page([lhFailure]))
  vi.mocked(retryLhRefinement).mockResolvedValueOnce({...lhFailure, status:'RESOLVED'})
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:'확인·처리: 공고 A'}))
  const dialog = within(screen.getByRole('dialog'))
  const refine = dialog.getByRole('button',{name:'저장 원천으로 다시 정제'})
  await waitFor(() => expect(refine).toBeEnabled())
  vi.mocked(getFailureReview).mockRejectedValueOnce(new Error('추가 조회 실패'))
  fetchFailures.mockResolvedValue(page([]))
  fireEvent.click(refine)
  expect(await dialog.findByText('추가 조회 실패')).toBeVisible()
  expect(dialog.getByRole('heading',{name:/오류 기록/})).toHaveTextContent('해결됨')
  expect(dialog.queryByText('미해결')).toBeNull()
})

it('상세 재수집 실패 사유를 보여 주고 미해결 건을 다시 시도할 수 있다', async () => {
  fetchFailures.mockResolvedValue(page([lhFailure]))
  vi.mocked(retryLhRefinement).mockRejectedValueOnce(new Error('상세 수집 실패'))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:'확인·처리: 공고 A'}))
  const dialog = within(screen.getByRole('dialog'))
  const retry = dialog.getByRole('button',{name:'상세 다시 수집·정제'})
  await waitFor(() => expect(retry).toBeEnabled())
  fireEvent.click(retry)
  expect(retryLhRefinement).toHaveBeenCalledWith(1,'RECOLLECT')
  expect(await dialog.findByRole('alert')).toHaveTextContent('상세 수집 실패')
  await waitFor(() => expect(retry).toBeEnabled())
})

function expectReturnLink(link: HTMLElement, destination: string, failure: string) {
  const url = new URL(link.getAttribute('href')!, 'https://test.invalid')
  const back = new URL(url.searchParams.get('failureReturnTo')!, 'https://test.invalid')
  expect(back.pathname).toBe('/admin/failures')
  expect(back.searchParams.get('failure')).toBe(failure)
  expect(back.searchParams.get('result')).toBe('1')
  url.searchParams.delete('failureReturnTo')
  expect(url.href).toBe(new URL(destination, 'https://test.invalid').href.replaceAll('%20', '+'))
}

it('검색 조건과 페이지를 서버에 전달하고 직접 접근한 오류를 목록과 별개로 연다', async () => {
  fetchFailures.mockResolvedValue({...page([],2), totalElements:0,totalPages:0,hasNext:false})
  vi.mocked(getFailureReview).mockResolvedValue({...row, status:'RESOLVED'})
  render(<MemoryRouter initialEntries={['/admin/failures?domain=announcement&keyword=한스빌&page=2&failure=refinement:1&result=1']}>
    <IngestFailurePanel domain="announcement" executionId={null}/></MemoryRouter>)
  // 제목이 먼저 보이고 포커스는 상세 조회 뒤 effect에서 옮겨지므로 포커스가 옮겨질 때까지 기다린다.
  const resultHeading = await screen.findByRole('heading', {name:/오류 기록/})
  await waitFor(() => expect(resultHeading).toHaveFocus())
  expect(fetchFailures).toHaveBeenCalledWith('announcement','all','PENDING',2,expect.any(AbortSignal),{keyword:'한스빌',executionId:null})
  fireEvent.click(screen.getByRole('button',{name:'닫기'}))
  fireEvent.change(screen.getByLabelText('이름·원천 식별자'), {target:{value:'A-26'}})
  fireEvent.click(screen.getByRole('button',{name:'검색'}))
  await waitFor(() => expect(fetchFailures).toHaveBeenLastCalledWith('announcement','all','PENDING',0,expect.any(AbortSignal),{keyword:'A-26',executionId:null}))
})

it('결과 재조회 실패 시 이전 상태를 최신으로 단정하지 않고 재처리를 막는다', async () => {
  fetchFailures.mockResolvedValue(page())
  vi.mocked(getFailureReview).mockResolvedValueOnce(row).mockRejectedValueOnce(new Error('상세 조회 실패')).mockResolvedValue({...row,status:'RESOLVED'})
  render(<MemoryRouter><IngestFailurePanel domain="announcement" executionId={null}/></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button',{name:`확인·처리: ${row.target}`}))
  await waitFor(() => expect(screen.getByRole('button',{name:'다시 확인'})).toBeEnabled())
  fireEvent.click(screen.getByRole('button',{name:'다시 확인'}))
  expect(await screen.findByRole('alert')).toHaveTextContent('이전 표시값을 최신 처리 결과로 판단하지 마세요.')
  fireEvent.click(screen.getByRole('button',{name:'상세 다시 조회'}))
  await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  expect(within(screen.getByRole('dialog')).getAllByText('해결됨')).toHaveLength(2)
})

it.each([['complex','refinement'],['announcement','announcement'],['complex','complex']] as const)('%s 도메인에 없는 %s 오류 주소에서는 잘못된 정제 조치를 제공하지 않는다', async (domain, category) => {
  fetchFailures.mockResolvedValue(page([]))
  render(<MemoryRouter initialEntries={[`/admin/failures?domain=${domain}&failure=${category}:1`]}>
    <IngestFailurePanel domain={domain} executionId={null}/></MemoryRouter>)
  expect(await screen.findByRole('alert')).toHaveTextContent('오류 상세 주소가 올바르지 않습니다.')
  expect(getFailureReview).not.toHaveBeenCalled()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('단계가 바뀌면 이전 행을 숨기고 취소한 응답을 버린다', async () => {
  let complete:(result:FailureReviewPageData)=>void=()=>{}
  const pending=new Promise<FailureReviewPageData>(resolve=>{complete=resolve})
  fetchFailures.mockResolvedValueOnce(page()).mockReturnValueOnce(pending).mockResolvedValueOnce(page([{...row,name:'최종 공고'}]))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  await screen.findByRole('table')
  fireEvent.change(screen.getByLabelText('문제 단계'),{target:{value:'collection'}})
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.queryByText(row.target)).not.toBeInTheDocument()
  await waitFor(()=>expect(fetchFailures).toHaveBeenCalledTimes(2))
  fireEvent.change(screen.getByLabelText('문제 단계'),{target:{value:'all'}})
  expect(await screen.findByText('최종 공고')).toBeVisible()
  await act(async()=>complete(page([{...row,name:'취소된 이전 응답'}])))
  expect(screen.queryByText('취소된 이전 응답')).not.toBeInTheDocument()
})

it('연결된 공고가 있으면 공고 관리와 사용자 상세로 잇고 공급행·연결 단지 수를 보여 준다', async () => {
  const product: NonNullable<FailureReview['product']> = { id:29,name:'한스빌',resourceType:'announcements',deleted:false,
    linkedComplexCount:1,supplyRowCount:3,applicationScheduleCount:0,attachmentCount:2,
    applicationStartDate:null,applicationEndDate:null,applicationScheduleReviewed:false,
    publicDetailAvailable:true,publicListEligible:true,listExclusionReasons:[] }
  const linked = {...row,productLinkStatus:'EXISTS' as const,product,name:'한스빌',target:'한스빌'}
  fetchFailures.mockResolvedValue(page([linked]))
  render(<MemoryRouter initialEntries={['/admin/failures?domain=announcement&keyword=한스빌']}><IngestFailurePanel domain="announcement" executionId={null}/></MemoryRouter>)
  expectReturnLink(await screen.findByRole('link', {name:'한스빌'}), '/admin/announcements/29', 'refinement:1')
  fireEvent.click(screen.getByRole('button',{name:'확인·처리: 한스빌'}))
  const dialog=within(screen.getByRole('dialog'))
  expectReturnLink(dialog.getByRole('link',{name:'공고 확인·수정'}), '/admin/announcements/29', 'refinement:1')
  expect(dialog.getByRole('link',{name:newWindowName('사용자 상세')})).toHaveAttribute('href', '/?announcementId=29')
  expect(dialog.getByText('공급행 3개 · 연결 단지 1개')).toBeInTheDocument()
  expect(dialog.queryByRole('link',{name:/PDF로 보정/})).not.toBeInTheDocument()
})

it('기관 공고 정제 오류 상세는 원천 데이터만 잇고 정제 재실행이나 지원을 종료한 복구 링크를 주지 않는다', async () => {
  fetchFailures.mockResolvedValue(page([{...row, raw:{sourceAnnouncementIdentifier:'SH:A'}}]))
  render(<IngestFailurePanel initialCategory="refinement" executionId={null} />, {wrapper:MemoryRouter})
  fireEvent.click(await screen.findByRole('button',{name:`확인·처리: ${row.target}`}))
  const dialog=within(screen.getByRole('dialog'))
  expect(within(dialog.getByLabelText('처리 방법')).getAllByRole('link').map(link => link.textContent)).toEqual(['원천 데이터'])
  expect(dialog.getAllByRole('button').map(button => button.textContent)).toEqual(['닫기','다시 확인'])
})

it('같은 대상이 이어지면 이름을 첫 줄에만 쓰고 세부 원인으로 행을 가른다', async () => {
  const named = {...row,name:'두꺼비 공고',target:'두꺼비 공고'}
  fetchFailures.mockResolvedValue(page([
    {...named,id:1,detail:'공고명 값이 없습니다.'}, {...named,id:2,detail:'공고일 값이 없습니다.'},
    {...named,id:3,name:'맹꽁이 공고',target:'맹꽁이 공고',detail:'공고명 값이 없습니다.'}]))
  render(<IngestFailurePanel domain="announcement" executionId={null}/>, {wrapper:MemoryRouter})
  await screen.findByText('맹꽁이 공고')
  const headers = screen.getAllByRole('rowheader')
  // 이어지는 행은 화면에서 이름과 단계를 되풀이하지 않고, 보조 기술용 이름만 남긴다.
  expect(headers.map(header => header.querySelector(':scope > :not(.sr-only)')?.textContent ?? ''))
    .toEqual(['두꺼비 공고','','맹꽁이 공고'])
  expect(headers[1]).toHaveTextContent(/^두꺼비 공고$/)
  expect(headers.map(header => header.closest('tr')!.hasAttribute('data-continues'))).toEqual([true,false,false])
  expect(screen.getByText('공고일 값이 없습니다.')).toBeVisible()
  expect(screen.getAllByRole('button',{name:'확인·처리: 두꺼비 공고'})).toHaveLength(2)
})

it('서비스 데이터에 연결되지 않은 기록은 이름이 같아도 원천이 다르면 합치거나 묶지 않는다', async () => {
  const unlinked = {...row, product:null, name:'같은 제목 공고', identifier:'source-1', target:'같은 제목 공고'}
  fetchFailures.mockResolvedValue(page([unlinked, {...unlinked,id:2,identifier:'source-2'}]))
  render(<IngestFailurePanel domain="announcement" executionId={null}/>, {wrapper:MemoryRouter})
  await screen.findByRole('table')
  expect(screen.getAllByRole('row')).toHaveLength(3)
  expect(screen.queryByText(/같은 내용 외/)).not.toBeInTheDocument()
  expect(screen.getAllByText('같은 제목 공고').filter(element => !element.classList.contains('sr-only'))).toHaveLength(2)
})

it('대상·원인·세부 원인이 모두 같은 기록은 한 줄로 합쳐 남은 건수를 알리고 다른 기록은 합치지 않는다', async () => {
  fetchFailures.mockResolvedValue(page([row, {...row,id:2}, {...row,id:3,detail:'다른 세부 원인입니다.'}, {...row,id:4}]))
  render(<IngestFailurePanel domain="announcement" executionId={null}/>, {wrapper:MemoryRouter})
  await screen.findByRole('table')
  expect(screen.getAllByRole('row')).toHaveLength(3)
  expect(within(screen.getAllByRole('row')[1]).getByText('같은 내용 외 2건')).toBeVisible()
  expect(within(screen.getAllByRole('row')[2]).queryByText(/같은 내용 외/)).not.toBeInTheDocument()
  expect(screen.getByText('총 41건 · 최근 발생순')).toBeVisible()
  fireEvent.click(screen.getAllByRole('button',{name:`확인·처리: ${row.target}`})[0])
  await waitFor(() => expect(getFailureReview).toHaveBeenLastCalledWith('refinement',1,expect.any(AbortSignal)))
})

it('이름이 없는 대상은 원천 식별자를 이름 자리에 쓰지 않고 보조 글자로 내린다', async () => {
  const identifier = '03:06:07:2015122300021066'
  fetchFailures.mockResolvedValue(page([{...row,name:null,identifier,target:identifier}]))
  render(<IngestFailurePanel domain="announcement" executionId={null}/>, {wrapper:MemoryRouter})
  const header = await screen.findByRole('rowheader')
  expect(header.firstElementChild).toHaveTextContent(/^이름 없음$/)
  expect(header.querySelector('small')).toHaveTextContent(`기관 공고 정제 · ${identifier}`)
  expect(screen.getByRole('button',{name:`확인·처리: ${identifier}`})).toBeVisible()
})

it('조건을 걸지 않은 미해결 목록일 때만 전체 건수를 알린다', async () => {
  fetchFailures.mockResolvedValue(page())
  const onPendingCount = vi.fn()
  render(<IngestFailurePanel domain="announcement" executionId={null} onPendingCount={onPendingCount}/>, {wrapper:MemoryRouter})
  await waitFor(() => expect(onPendingCount).toHaveBeenLastCalledWith(41))
  fireEvent.change(screen.getByLabelText('처리 상태'),{target:{value:'RESOLVED'}})
  await waitFor(() => expect(fetchFailures.mock.lastCall?.[2]).toBe('RESOLVED'))
  await screen.findByText('공고 A')
  expect(onPendingCount).toHaveBeenLastCalledWith(null)
})

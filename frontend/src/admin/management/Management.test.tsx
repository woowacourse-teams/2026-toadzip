import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { ManagementList } from './ManagementList'
import { ManagementDetail } from './ManagementDetail'
import { ComplexPicker } from './ComplexPicker'
import { ManagementError } from './api'
import { type ManagementDetailData } from './managementContract'
import { FailureReturnLink } from '../ingest/FailureReturnLink'
import { newWindowName } from '../../test/newWindowName'
const mocks = vi.hoisted(() => ({getManagementPage:vi.fn(),getManagementDetail:vi.fn(),requestManagementApi:vi.fn(),getManagementHistory:vi.fn()}))
vi.mock('./api',async original => ({...(await original<typeof import('./api')>()),...mocks}))
const summary = {id:7,name:'두꺼비 단지',subtitle:'서울 중구 세종대로',provider:'LH',rental:'HAPPY_HOUSING',deleted:false,modified:false,reviewRequired:false,updatedAt:null}
function fixture(): ManagementDetailData { return {summary,sourceIdentifier:'TEST-7',data:{version:2,name:'두꺼비 단지',rentalType:'HAPPY_HOUSING',agencyCode:'LH',address:{roadAddress:summary.subtitle,pnu:'1114010100100010000',legalDongCode:'1114010100',provinceCode:'11',cityCountyDistrictCode:'11140',latitude:37.5,longitude:127},totalHouseholdCount:10,totalParkingCount:5},housingTypes:[],announcements:[],supplySheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] },scheduleReviewed:false,schedules:[]} }
beforeEach(() => {
  Object.defineProperty(HTMLDialogElement.prototype,'showModal',{configurable:true,value:function(this:HTMLDialogElement){this.setAttribute('open','')}})
  Object.defineProperty(HTMLDialogElement.prototype,'close',{configurable:true,value:function(this:HTMLDialogElement){this.removeAttribute('open')}})
  vi.clearAllMocks();mocks.getManagementPage.mockResolvedValue({items:[summary],page:0,hasNext:false,totalElements:1,totalPages:1});mocks.getManagementDetail.mockResolvedValue(fixture());mocks.getManagementHistory.mockResolvedValue([])})
it('검색 조건을 URL로 보존하고 상세에서 목록으로 돌아간다',async () => {
  render(<MemoryRouter initialEntries={['/admin/complexes?keyword=두꺼비&provider=LH']}><Routes><Route path="/admin/complexes" element={<ManagementList resource="complexes" />} /><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('link',{name:'두꺼비 단지'}))
  expect(await screen.findByRole('heading',{name:'두꺼비 단지'})).toBeVisible()
  fireEvent.click(screen.getByRole('link',{name:'목록으로'}))
  expect(await screen.findByLabelText('단지명·주소')).toHaveValue('두꺼비')
  expect(screen.getByLabelText('기관')).toHaveValue('LH')
})
it('단지 후보를 다시 검색하거나 초기화해도 오류 처리 복귀 경로를 보존한다', async () => {
  const back='/admin/failures?domain=announcement&keyword=한스빌&failure=announcement:7'
  render(<MemoryRouter initialEntries={['/admin/complexes?failureReturnTo='+encodeURIComponent(back)]}>
    <FailureReturnLink/><ManagementList resource="complexes" embedded/></MemoryRouter>)
  await screen.findByRole('table')
  fireEvent.change(screen.getByLabelText('단지명·주소'),{target:{value:'한스빌'}})
  fireEvent.click(screen.getByRole('button',{name:'검색'}))
  await waitFor(() => expect(mocks.getManagementPage.mock.lastCall?.[1].get('keyword')).toBe('한스빌'))
  expect(screen.getByRole('link',{name:'오류 처리 목록으로 돌아가기'})).toHaveAttribute('href',back)
  fireEvent.click(screen.getByRole('button',{name:'초기화'}))
  await waitFor(() => expect(mocks.getManagementPage.mock.lastCall?.[1].has('keyword')).toBe(false))
  expect(screen.getByRole('link',{name:'오류 처리 목록으로 돌아가기'})).toHaveAttribute('href',back)
})
it('수정 충돌이면 입력값을 유지하고 새로 조회할 수 있다',async () => {
  mocks.requestManagementApi.mockRejectedValue(new ManagementError('다른 작업에서 변경했습니다.',409))
  render(<MemoryRouter initialEntries={['/admin/complexes/7']}><Routes><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button',{name:'수정'}))
  fireEvent.change(screen.getByLabelText('이름'),{target:{value:'수정한 단지'}})
  fireEvent.submit(screen.getByRole('button',{name:'변경사항 저장'}).closest('form')!)
  expect(await screen.findByRole('alert')).toHaveTextContent('다른 작업에서 변경했습니다.')
  expect(screen.getByLabelText('이름')).toHaveValue('수정한 단지')
  expect(mocks.requestManagementApi).toHaveBeenCalledWith('/api/admin/housing-complexes/7','PUT',expect.objectContaining({version:2,name:'수정한 단지'}))
})

it('제목 아래 공고 바로가기는 탭을 바꿔도 남고 전체 URL은 출처에서 확인한다',async () => {
  const url = 'https://example.com/notices/7?category=housing'
  mocks.getManagementDetail.mockResolvedValue({ ...fixture(), data: { ...fixture().data, originalUrl: url } })
  render(<MemoryRouter initialEntries={['/admin/announcements/7']}><Routes><Route path="/admin/announcements/:id" element={<ManagementDetail resource="announcements" />} /></Routes></MemoryRouter>)
  const link = await screen.findByRole('link', { name: newWindowName('공고 바로가기') })
  expect(link).toHaveAttribute('href', url)
  expect(link).toHaveAttribute('target', '_blank')
  expect(screen.queryByText(url)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '출처·수정 이력' }))
  expect(link).toBeVisible()
  expect(screen.getByRole('link', { name: newWindowName(url) })).toHaveAttribute('href', url)
  expect(screen.getByText('원천 식별자')).toBeVisible()
  expect(screen.getByText('TEST-7')).toBeVisible()
})

it('공고 원천 변경 확인을 마치면 현재 버전으로 요청하고 표시를 내린다',async () => {
  mocks.requestManagementApi.mockResolvedValue(null)
  mocks.getManagementDetail.mockResolvedValue({ ...fixture(), summary: { ...summary, reviewRequired: true } })
  render(<MemoryRouter initialEntries={['/admin/announcements/7']}><Routes><Route path="/admin/announcements/:id" element={<ManagementDetail resource="announcements" />} /></Routes></MemoryRouter>)
  const group = await screen.findByRole('group', { name: '원천 변경 확인' })
  expect(group).toHaveTextContent('수집 원천이 저장된 공고 값과 다릅니다.')
  mocks.getManagementDetail.mockResolvedValue({ ...fixture(), data: { ...fixture().data, version: 3 } })
  fireEvent.click(screen.getByRole('button', { name: '원천 변경 확인 완료' }))
  expect(await screen.findByText('원천 변경 확인을 마쳤습니다. 원천이 다시 바뀌면 다시 표시합니다.')).toBeVisible()
  expect(mocks.requestManagementApi).toHaveBeenCalledWith('/api/admin/announcements/7/source-review/acknowledge?version=2','POST')
  expect(screen.queryByRole('group', { name: '원천 변경 확인' })).toBeNull()
})

it('공고 원천 변경 확인이 거절되면 표시를 유지하고 이유를 보인다',async () => {
  mocks.requestManagementApi.mockRejectedValue(new ManagementError('다른 관리자가 먼저 변경했습니다.', 409))
  mocks.getManagementDetail.mockResolvedValue({ ...fixture(), summary: { ...summary, reviewRequired: true } })
  render(<MemoryRouter initialEntries={['/admin/announcements/7']}><Routes><Route path="/admin/announcements/:id" element={<ManagementDetail resource="announcements" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: '원천 변경 확인 완료' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('다른 관리자가 먼저 변경했습니다.')
  expect(screen.getByRole('group', { name: '원천 변경 확인' })).toBeVisible()
})

it('단지 출처 URL이 저장되지 않았으면 원천 식별자와 기록 없음을 구분한다',async () => {
  render(<MemoryRouter initialEntries={['/admin/complexes/7']}><Routes><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: '출처·수정 이력' }))
  expect(screen.getByText('공식 원문 URL')).toBeVisible()
  expect(screen.getByText('기록 없음')).toBeVisible()
  expect(screen.getByText('원천 식별자')).toBeVisible()
  expect(screen.getByText('TEST-7')).toBeVisible()

  expect(screen.getByText('관리자 최종 변경')).toBeVisible()
  expect(screen.getByText('변경 이력 없음')).toBeVisible()
})
it('삭제는 영향 확인 후 요청하고 복구 동선을 제공한다',async () => {
  mocks.requestManagementApi.mockResolvedValue(null)
  render(<MemoryRouter initialEntries={['/admin/complexes/7']}><Routes><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button',{name:'삭제'}))
  expect(screen.getByRole('alertdialog',{name:'삭제 확인'})).toHaveTextContent('연결 공고 0건')
  expect(mocks.requestManagementApi.mock.calls.filter(([, method]) => method !== 'GET')).toEqual([])
  mocks.getManagementDetail.mockResolvedValue({...fixture(),summary:{...summary,deleted:true},data:{...fixture().data,version:3}})
  fireEvent.click(screen.getByRole('button',{name:'휴지통으로 이동'}))
  expect(await screen.findByRole('button',{name:'복구'})).toBeVisible()
  expect(mocks.requestManagementApi).toHaveBeenCalledWith('/api/admin/housing-complexes/7?version=2','DELETE')
})
it('단지 ID를 몰라도 이름으로 검색해 선택한다',async () => {
  const onSelect=vi.fn();render(<ComplexPicker onSelect={onSelect} />)
  fireEvent.change(screen.getByLabelText('단지명·주소 검색'),{target:{value:'두꺼비'}})
  fireEvent.click(screen.getByRole('button',{name:'단지 검색'}))
  fireEvent.click(await screen.findByRole('button',{name:'선택: 두꺼비 단지'}))
  expect(onSelect).toHaveBeenCalledWith(summary)
})
it('이름과 주소가 같은 단지는 검색 결과에서 공급유형과 세대수로 구분한다',async () => {
  const complex={sourceIdentifier:'TEST',completionDate:null,totalHouseholdCount:150,totalParkingCount:null,heatingType:null,buildingType:null,corridorType:null,hasElevator:null,moveOutCountLastYear:null}
  mocks.getManagementPage.mockResolvedValue({items:[{...summary,complex},{...summary,id:8,rental:'NATIONAL_RENTAL',complex:{...complex,totalHouseholdCount:null}}],page:0,hasNext:false,totalElements:2,totalPages:1})
  render(<ComplexPicker onSelect={vi.fn()} />)
  fireEvent.click(screen.getByRole('button',{name:'단지 검색'}))
  const rows=await screen.findAllByRole('listitem')
  expect(rows[0]).toHaveTextContent('서울 중구 세종대로 · 행복주택 · 150세대')
  expect(rows[1]).toHaveTextContent('서울 중구 세종대로 · 국민임대')
  expect(rows[1]).not.toHaveTextContent('세대')
})
it('목록 로딩 실패를 빈 결과로 표시하지 않고 재시도한다',async () => {
  mocks.getManagementPage.mockRejectedValueOnce(new Error('연결 실패'))
  render(<MemoryRouter><ManagementList resource="announcements" /></MemoryRouter>)
  expect(await screen.findByRole('alert')).toHaveTextContent('연결 실패')
  expect(screen.queryByText('표시할 공고가 없습니다.')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'다시 불러오기'}))
  await waitFor(() => expect(screen.getByRole('link',{name:'두꺼비 단지'})).toBeVisible())
})

it('저장하지 않은 수정은 메뉴 이동 전에 확인하고 취소하면 유지한다',async () => {
  const confirm = vi.spyOn(window,'confirm').mockReturnValue(false)
  render(<MemoryRouter initialEntries={['/admin/complexes/7']}><Routes><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /><Route path="/admin/complexes" element={<p>목록 도착</p>} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button',{name:'수정'}))
  fireEvent.change(screen.getByLabelText('이름'),{target:{value:'저장 전 이름'}})
  fireEvent.click(screen.getByRole('link',{name:'목록으로'}))
  expect(confirm).toHaveBeenCalledOnce()
  expect(screen.getByLabelText('이름')).toHaveValue('저장 전 이름')
  expect(screen.queryByText('목록 도착')).not.toBeInTheDocument()
  confirm.mockReturnValue(true)
  fireEvent.click(screen.getByRole('link',{name:'목록으로'}))
  expect(screen.getByText('목록 도착')).toBeVisible()
  confirm.mockRestore()
})

it.each(['complexes','announcements'] as const)('%s 목록은 검색 결과의 전체 건수와 페이지를 표시한다',async resource => {
  mocks.getManagementPage.mockResolvedValue({items:[summary],page:0,hasNext:true,totalElements:41,totalPages:3})
  render(<MemoryRouter><ManagementList resource={resource} /></MemoryRouter>)
  expect(await screen.findByText('1 / 3 페이지')).toBeVisible()
  expect(screen.getByText('등록일 최신순 · 총 41건')).toBeVisible()
  expect(screen.getByRole('button',{name:'이전'})).toBeDisabled()
  mocks.getManagementPage.mockResolvedValue({items:[summary],page:1,hasNext:true,totalElements:41,totalPages:3})
  fireEvent.click(screen.getByRole('button',{name:'다음'}))
  expect(await screen.findByText('2 / 3 페이지')).toBeVisible()
  expect(mocks.getManagementPage.mock.lastCall?.[1].get('page')).toBe('1')
})
it('검색 결과가 없으면 0건과 0페이지로 표시한다',async () => {
  mocks.getManagementPage.mockResolvedValue({items:[],page:0,hasNext:false,totalElements:0,totalPages:0})
  render(<MemoryRouter><ManagementList resource="complexes" /></MemoryRouter>)
  expect(await screen.findByText('0 / 0 페이지')).toBeVisible()
  expect(screen.getByText('등록일 최신순 · 총 0건')).toBeVisible()
  expect(screen.getByRole('button',{name:'다음'})).toBeDisabled()
})

it.each(['complexes','announcements'] as const)('%s 목록에서 검색 조건을 유지하며 원하는 페이지로 이동한다',async resource => {
  mocks.getManagementPage.mockResolvedValue({items:[summary],page:0,hasNext:true,totalElements:3504,totalPages:176})
  render(<MemoryRouter initialEntries={[`/admin/${resource}?region=11&keyword=두꺼비`]}><ManagementList resource={resource} /></MemoryRouter>)
  await screen.findByText('1 / 176 페이지')
  fireEvent.change(screen.getByLabelText('페이지 바로가기'),{target:{value:'100'}})
  fireEvent.submit(screen.getByRole('button',{name:'이동'}).closest('form')!)
  await waitFor(() => expect(mocks.getManagementPage.mock.lastCall?.[1].get('page')).toBe('99'))
  expect(mocks.getManagementPage.mock.lastCall?.[1].get('region')).toBe('11')
  expect(mocks.getManagementPage.mock.lastCall?.[1].get('keyword')).toBe('두꺼비')
  fireEvent.click(await screen.findByRole('button',{name:'마지막'}))
  await waitFor(() => expect(mocks.getManagementPage.mock.lastCall?.[1].get('page')).toBe('175'))
})
it('범위를 벗어난 페이지와 소수 입력은 요청하지 않는다',async () => {
  mocks.getManagementPage.mockResolvedValue({items:[summary],page:0,hasNext:true,totalElements:41,totalPages:3})
  render(<MemoryRouter><ManagementList resource="complexes" /></MemoryRouter>)
  await screen.findByText('1 / 3 페이지')
  const input = screen.getByLabelText('페이지 바로가기')
  const count = mocks.getManagementPage.mock.calls.length
  for (const value of ['0','4','1.5','']) {
    fireEvent.change(input,{target:{value}})
    fireEvent.submit(screen.getByRole('button',{name:'이동'}).closest('form')!)
  }
  expect(mocks.getManagementPage).toHaveBeenCalledTimes(count)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'3페이지'}))
  await waitFor(() => expect(mocks.getManagementPage.mock.lastCall?.[1].get('page')).toBe('2'))
})

it('현재 페이지 주변 5개 번호와 바로가기 입력을 표시하며 입력 전에는 이동하지 않는다',async () => {
  mocks.getManagementPage.mockResolvedValue({items:[summary],page:142,hasNext:true,totalElements:3504,totalPages:176})
  render(<MemoryRouter><ManagementList resource="complexes" /></MemoryRouter>)
  expect(await screen.findByRole('button',{name:'141페이지'})).toBeVisible()
  expect(screen.getByRole('button',{name:'145페이지'})).toBeVisible()
  expect(screen.queryByRole('button',{name:'140페이지'})).not.toBeInTheDocument()
  expect(screen.queryByRole('button',{name:'146페이지'})).not.toBeInTheDocument()
  expect(screen.getByLabelText('페이지 바로가기')).toHaveValue(143)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(mocks.getManagementPage).toHaveBeenCalledOnce()
})

it('수정 중 취소를 누르면 확인을 받고, 확인 창에서 취소하면 입력을 유지하며 저장 요청도 없다',async () => {
  render(<MemoryRouter initialEntries={['/admin/complexes/7']}><Routes><Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" />} /></Routes></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button',{name:'수정'}))
  fireEvent.change(screen.getByLabelText('이름'),{target:{value:'저장 전 이름'}})
  fireEvent.click(screen.getByRole('button',{name:'취소'}))
  fireEvent.click(within(screen.getByRole('dialog',{name:'변경사항을 버릴까요?'})).getByRole('button',{name:'취소'}))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(screen.getByLabelText('이름')).toHaveValue('저장 전 이름')
  expect(mocks.requestManagementApi).not.toHaveBeenCalled()
})

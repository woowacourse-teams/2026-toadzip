import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ManagementWorkspace } from './ManagementWorkspace'
import { ManagementError } from './api'
import type { ManagementDetailData } from './managementContract'
import type { HousingComplexCreateResponse } from '../registration/api'

const api = vi.hoisted(() => ({ getManagementPage: vi.fn(), getManagementDetail: vi.fn(), requestManagementApi: vi.fn() }))
vi.mock('./api', async original => ({ ...(await original<typeof import('./api')>()), ...api }))
const registrationApi = vi.hoisted(() => ({ createHousingComplex: vi.fn() }))
vi.mock('../registration/api', async original => ({ ...(await original<typeof import('../registration/api')>()), ...registrationApi }))
const summary = { id: 7, name: '두꺼비 단지', subtitle: '서울 중구 세종대로 1', provider: 'LH', rental: 'HAPPY_HOUSING', deleted: false, modified: false, reviewRequired: false, updatedAt: null }
function detail(): ManagementDetailData {
  return { summary, sourceIdentifier: 'TEST-7', data: { version: 2, name: summary.name, agencyCode: 'LH', rentalType: 'HAPPY_HOUSING', address: { roadAddress: summary.subtitle, pnu: '1114010100100010000', legalDongCode: '1114010100', provinceCode: '11', cityCountyDistrictCode: '11140', latitude: 37.5, longitude: 127 }, totalHouseholdCount: 10, totalParkingCount: 5 }, housingTypes: [], announcements: [], supplySheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, scheduleReviewed: false, schedules: [] }
}
function renderPage(path = '/admin/complexes?keyword=두꺼비&provider=LH', showList = true) {
  render(<MemoryRouter initialEntries={[path]}><Routes><Route path="/admin/complexes/:id?" element={<ManagementWorkspace resource="complexes" />} /><Route path="/admin/announcements/:id?" element={<ManagementWorkspace resource="announcements" />} /></Routes></MemoryRouter>)
  const toggle = screen.queryByRole('button', { name: '목록과 검색 펼치기' })
  if (showList && toggle) fireEvent.click(toggle)
}
beforeEach(() => {
  vi.clearAllMocks()
  api.getManagementPage.mockResolvedValue({ items: [summary], page: 0, totalPages: 1, totalElements: 1, hasNext: false })
  api.getManagementDetail.mockResolvedValue(detail())
})
afterEach(() => vi.restoreAllMocks())
it('상세에서는 편집에 집중하고 필요할 때 기존 목록과 검색을 펼친다', async () => {
  renderPage('/admin/complexes/7?keyword=두꺼비', false)
  await openBasicInformation()
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '목록과 검색 펼치기' }))
  expect(screen.getByRole('table')).toBeVisible()
  expect(screen.getByLabelText('단지명·주소')).toHaveValue('두꺼비')
  fireEvent.click(screen.getByRole('button', { name: '목록과 검색 접기' }))
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.getByLabelText('이름')).toHaveValue(summary.name)
})

function startInlineComplexRegistration() {
  let finish!: (value: HousingComplexCreateResponse) => void
  registrationApi.createHousingComplex.mockReturnValue(new Promise<HousingComplexCreateResponse>(resolve => { finish = resolve }))
  renderPage('/admin/announcements/new?mode=direct')
  fireEvent.click(screen.getByRole('button', { name: '새 단지 등록' }))
  const form = screen.getByRole('region', { name: '단지 등록' })
  fireEvent.change(within(form).getByLabelText('단지명'), { target: { value: '새 단지' } })
  fireEvent.submit(within(form).getByRole('button', { name: '단지 저장' }).closest('form')!)
  return () => act(async () => { finish({ housingComplexId: 8, name: '새 단지', roadAddress: summary.subtitle }) })
}

it('공고 편집을 닫은 뒤 도착한 단지 등록 응답은 편집창을 다시 열지 않는다', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const finish = startInlineComplexRegistration()
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  expect(screen.queryByRole('region', { name: '공고 추가' })).not.toBeInTheDocument()
  await finish()
  expect(screen.queryByRole('region', { name: '공고 추가' })).not.toBeInTheDocument()
  expect(api.getManagementDetail).not.toHaveBeenCalled()
})

it('새 공고 입력으로 이동하면 입력 잠금을 풀고 늦은 단지 등록 응답에도 입력을 유지한다', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const finish = startInlineComplexRegistration()
  fireEvent.click(screen.getByRole('link', { name: '공고 추가' }))
  fireEvent.change(within(screen.getByRole('region', { name: '공고 추가' })).getByLabelText('공고명'), { target: { value: '새 작업' } })
  expect(within(screen.getByRole('region', { name: '공고 추가' })).getByLabelText('공고명')).toBeEnabled()
  await finish()
  expect(within(screen.getByRole('region', { name: '공고 추가' })).getByLabelText('공고명')).toHaveValue('새 작업')
  expect(api.getManagementDetail).not.toHaveBeenCalled()
})

it('이전 단지 등록의 완료는 다시 연 편집창에서 진행 중인 새 등록을 풀지 않는다', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const finishPrevious = startInlineComplexRegistration()
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  fireEvent.click(screen.getByRole('link', { name: '공고 추가' }))
  let finishCurrent!: (value: HousingComplexCreateResponse) => void
  registrationApi.createHousingComplex.mockReturnValue(new Promise<HousingComplexCreateResponse>(resolve => { finishCurrent = resolve }))
  fireEvent.click(screen.getByRole('button', { name: '새 단지 등록' }))
  const form = screen.getByRole('region', { name: '단지 등록' })
  fireEvent.change(within(form).getByLabelText('단지명'), { target: { value: '현재 작업 단지' } })
  fireEvent.submit(within(form).getByRole('button', { name: '단지 저장' }).closest('form')!)
  await finishPrevious()
  expect(screen.getByRole('region', { name: '단지 등록' })).toBeVisible()
  expect(within(screen.getByRole('region', { name: '공고 추가' })).getByLabelText('공고명')).toBeDisabled()
  await act(async () => { finishCurrent({ housingComplexId: 9, name: '현재 작업 단지', roadAddress: summary.subtitle }) })
  expect(await screen.findByText(/선택 단지:/)).toBeVisible()
  expect(api.getManagementDetail).toHaveBeenCalledExactlyOnceWith('complexes', '9', expect.any(AbortSignal))
  expect(within(screen.getByRole('region', { name: '공고 추가' })).getByLabelText('공고명')).toBeEnabled()
})

it('행을 열어도 목록과 검색을 유지하며 바로 수정하고 닫는다', async () => {
  renderPage()
  const table = await screen.findByRole('table')
  fireEvent.click(screen.getByRole('link', { name: summary.name }))
  expect(await openBasicInformation()).toHaveValue(summary.name)
  expect(screen.getByRole('table', { hidden: true })).toBe(table)
  expect(screen.getByLabelText('단지명·주소')).toHaveValue('두꺼비')
  expect(screen.getByLabelText('기관')).toHaveValue('LH')
  expect(screen.getByRole('region', { name: '단지 상세·수정' })).toHaveFocus()
  expect(api.getManagementPage).toHaveBeenCalledOnce()
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  expect(screen.queryByLabelText('이름')).not.toBeInTheDocument()
  expect(screen.getByRole('table')).toBe(table)
  expect(screen.getByRole('link', { name: summary.name })).toHaveFocus()
})

it('목록의 추가 버튼은 건수 줄에 있고 추가 양식을 닫으면 다시 그 버튼으로 포커스가 돌아온다', async () => {
  renderPage()
  await screen.findByRole('table')
  const add = screen.getByRole('link', { name: '단지 추가' })
  expect(add.closest('header')).toBeNull()
  fireEvent.click(add)
  expect(await screen.findByRole('region', { name: '단지 추가' })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: '단지 추가' }).closest('header')).not.toBeNull()
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  const restored = screen.getByRole('link', { name: '단지 추가' })
  expect(restored.closest('header')).toBeNull()
  expect(restored).toHaveFocus()
})

it('휴지통 목록에는 추가 버튼을 두지 않는다', async () => {
  renderPage('/admin/complexes?deleted=true')
  await screen.findByRole('table')
  expect(screen.queryByRole('link', { name: '단지 추가' })).not.toBeInTheDocument()
})

it('저장하면 수정된 행을 다시 조회하고 실패하면 입력을 보존한다', async () => {
  renderPage('/admin/complexes/7?provider=LH')
  await openBasicInformation()
  api.requestManagementApi.mockRejectedValueOnce(new ManagementError('다른 관리자가 수정했습니다.', 409))
  fireEvent.change(screen.getByLabelText('이름'), { target: { value: '수정한 단지' } })
  fireEvent.submit(screen.getByRole('button', { name: '변경사항 저장' }).closest('form')!)
  expect(await screen.findByRole('alert')).toHaveTextContent('다른 관리자가 수정했습니다.')
  expect(screen.getByLabelText('이름')).toHaveValue('수정한 단지')
  const next = { ...detail(), summary: { ...summary, name: '수정한 단지' }, data: { ...detail().data, name: '수정한 단지', version: 3 } }
  api.requestManagementApi.mockResolvedValueOnce(next)
  api.getManagementPage.mockResolvedValue({ items: [next.summary], page: 0, totalPages: 1, totalElements: 1, hasNext: false })
  fireEvent.submit(screen.getByRole('button', { name: '변경사항 저장' }).closest('form')!)
  expect(await screen.findByRole('link', { name: '수정한 단지' })).toBeVisible()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(api.getManagementPage.mock.lastCall?.[1].get('provider')).toBe('LH')
})

it('미저장 수정의 닫기와 검색을 취소하면 입력과 목록 조건을 유지한다', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
  renderPage('/admin/complexes/7?provider=LH')
  await openBasicInformation()
  fireEvent.change(screen.getByLabelText('이름'), { target: { value: '저장 전' } })
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  expect(screen.getByLabelText('이름')).toHaveValue('저장 전')
  fireEvent.change(screen.getByLabelText('단지명·주소'), { target: { value: '부산' } })
  fireEvent.submit(screen.getByRole('button', { name: '검색' }).closest('form')!)
  expect(confirm).toHaveBeenCalledTimes(2)
  expect(api.getManagementPage).toHaveBeenCalledOnce()
  confirm.mockRestore()
})

it('현재 기본정보 탭을 다시 눌러도 미저장 입력 보호가 유지된다', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
  renderPage('/admin/complexes/7')
  fireEvent.change(await openBasicInformation(), { target: { value: '저장 전' } })
  fireEvent.click(screen.getByRole('button', { name: '기본정보' }))
  expect(confirm).not.toHaveBeenCalled()
  confirm.mockReturnValue(false)
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  expect(confirm).toHaveBeenCalledOnce()
  expect(screen.getByLabelText('이름')).toHaveValue('저장 전')
  confirm.mockRestore()
})

it('저장 중 편집을 닫은 뒤 도착한 등록 응답은 편집 화면을 다시 열지 않는다', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
  let finish!: (value: { housingComplexId: number; name: string; roadAddress: string }) => void
  registrationApi.createHousingComplex.mockReturnValue(new Promise(resolve => { finish = resolve }))
  renderPage('/admin/complexes/new')
  await screen.findByRole('table')
  fireEvent.change(screen.getByLabelText('단지명'), { target: { value: '새 단지' } })
  fireEvent.submit(screen.getByRole('button', { name: '단지 저장' }).closest('form')!)
  fireEvent.click(screen.getByRole('link', { name: '목록으로 돌아가기' }))
  expect(screen.queryByRole('region', { name: '단지 추가' })).not.toBeInTheDocument()
  await act(() => finish({ housingComplexId: 8, name: '새 단지', roadAddress: summary.subtitle }))
  expect(screen.queryByRole('region', { name: '단지 상세·수정' })).not.toBeInTheDocument()
  expect(api.getManagementDetail).not.toHaveBeenCalled()
  await waitFor(() => expect(api.getManagementPage).toHaveBeenCalledTimes(2))
  confirm.mockRestore()
})

it('추가 화면도 조회 표를 유지하고 직접 입력을 제공한다', async () => {
  renderPage('/admin/announcements/new?keyword=행복')
  expect(await screen.findByRole('table', { name: '정제 공고 목록' })).toBeVisible()
  expect(screen.getByRole('heading', { name: '공고 관리', level: 1 })).toBeVisible()
  const editor = screen.getByRole('region', { name: '공고 추가' })
  expect(within(editor).getByRole('heading', { name: '직접 입력' })).toBeVisible()
  expect(within(editor).getByRole('button', { name: '공고 저장' })).toBeDisabled()
  expect(within(editor).getByLabelText('공고명')).toHaveValue('')
  expect(api.getManagementPage.mock.lastCall?.[1].get('keyword')).toBe('행복')
})

it('삭제 확인과 복구 후 목록을 갱신한다', async () => {
  renderPage('/admin/complexes/7')
  fireEvent.click(await screen.findByRole('button', { name: '삭제' }))
  expect(api.requestManagementApi.mock.calls.filter(([, method]) => method !== 'GET')).toEqual([])
  api.requestManagementApi.mockResolvedValue(null)
  api.getManagementDetail.mockResolvedValue({ ...detail(), summary: { ...summary, deleted: true }, data: { ...detail().data, version: 3 } })
  fireEvent.click(screen.getByRole('button', { name: '휴지통으로 이동' }))
  await screen.findByRole('button', { name: '복구' })
  await waitFor(() => expect(api.getManagementPage).toHaveBeenCalledTimes(2))
  fireEvent.click(screen.getByRole('button', { name: '복구' }))
  api.getManagementDetail.mockResolvedValue({ ...detail(), data: { ...detail().data, version: 4 } })
  fireEvent.click(screen.getByRole('button', { name: '복구 확인' }))
  await openBasicInformation()
  expect(api.requestManagementApi.mock.calls.filter(([, method]) => method !== 'GET').at(-1)).toEqual(['/api/admin/housing-complexes/7/restore?version=3', 'POST'])
})

it('기존 returnTo 상세 URL의 검색 조건과 페이지를 화면에서도 복원한다', async () => {
  const returnTo = encodeURIComponent('/admin/complexes?keyword=두꺼비&provider=LH&page=1')
  api.getManagementPage.mockResolvedValue({ items: [summary], page: 1, totalPages: 3, totalElements: 41, hasNext: true })
  renderPage(`/admin/complexes/7?returnTo=${returnTo}`)
  await openBasicInformation()
  expect(screen.getByLabelText('단지명·주소')).toHaveValue('두꺼비')
  expect(screen.getByLabelText('기관')).toHaveValue('LH')
  fireEvent.click(screen.getByRole('button', { name: '다음' }))
  await waitFor(() => expect(api.getManagementPage.mock.lastCall?.[1].get('page')).toBe('2'))
  expect(api.getManagementPage.mock.lastCall?.[1].get('keyword')).toBe('두꺼비')
  expect(api.getManagementPage.mock.lastCall?.[1].get('provider')).toBe('LH')
})

async function openBasicInformation() {
  fireEvent.click(await screen.findByRole('button', { name: /^기본정보$/ }))
  fireEvent.click(screen.getByRole('button', { name: /^수정$/ }))
  return screen.findByLabelText('이름')
}

it('단지 상세와 수정에서 행정 코드를 펼치는 조작 없이 확인한다', async () => {
  renderPage('/admin/complexes/7', false)
  expect(await screen.findByText('1114010100100010000')).toBeVisible()
  expect(screen.getByText('1114010100')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '수정' }))
  const codes = within(screen.getByRole('group', { name: '행정 코드' }))
  for (const label of ['PNU', '법정동 코드', '시·도 코드', '시·군·구 코드']) {
    expect(codes.getByLabelText(label)).toBeVisible()
  }
  expect(codes.getByLabelText('PNU')).toHaveValue('1114010100100010000')
})

it('상세는 읽기 화면으로 열고 수정 버튼을 눌렀을 때만 편집 입력을 제공한다', async () => {
  renderPage('/admin/complexes/7')
  await screen.findByRole('button', { name: /^수정$/ })
  expect(screen.queryByLabelText('이름')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '변경사항 저장' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: /^수정$/ }))
  expect(screen.getByLabelText('이름')).toHaveValue(summary.name)
})

it('검토 목록에서 들어온 상세는 원래 검토 조건으로 돌아간다', async () => {
  const origin = '/admin/failures?keyword=두꺼비&reason=MISSING&page=2'
  renderPage(`/admin/complexes/7?workReturnTo=${encodeURIComponent(origin)}`, false)
  await screen.findByRole('button', { name: /^수정$/ })
  expect(screen.getByRole('link', { name: '목록으로 돌아가기' })).toHaveAttribute('href', new URL(origin, 'https://local.invalid').pathname + new URL(origin, 'https://local.invalid').search)
  expect(screen.getByRole('link', { name: '목록으로 돌아가기' })).toHaveAttribute('href', new URL(origin, 'https://local.invalid').pathname + new URL(origin, 'https://local.invalid').search)
})

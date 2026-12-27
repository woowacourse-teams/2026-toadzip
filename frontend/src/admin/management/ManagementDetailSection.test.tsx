import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { ManagementDetail } from './ManagementDetail'
import type { ManagementDetailData } from './managementContract'
import { sampleSheet } from '../supply/fixtures/sheet'

const api = vi.hoisted(() => ({ getManagementDetail: vi.fn(), getManagementHistory: vi.fn() }))
vi.mock('./api', async original => ({ ...(await original<typeof import('./api')>()), ...api }))
vi.mock('../supply/SupplyCorrectionWorkbench', () => ({ SupplyCorrectionWorkbench: () => <section aria-label="공급정보 편집표">편집표</section> }))
vi.mock('../quality/QualityComparisonPanel', () => ({ QualityComparisonPanel: () => <section aria-label="공고 원천 비교 내용">수집값 확인</section> }))
vi.mock('../homes/HomesEligibility', () => ({ HomesEligibility: () => <section aria-label="매입임대 신청자격" /> }))
const detail: ManagementDetailData = { summary: { id: 7, name: '검토 단지', subtitle: '서울', provider: 'LH', rental: 'HAPPY_HOUSING',
  deleted: false, modified: false, reviewRequired: false, updatedAt: null }, sourceIdentifier: 'source', data: { version: 1, name: '검토 단지' },
  housingTypes: [], announcements: [], supplySheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, scheduleReviewed: false, schedules: [] }
beforeEach(() => {
  vi.resetAllMocks()
  api.getManagementDetail.mockResolvedValue(detail)
  api.getManagementHistory.mockResolvedValue([])
})
function Location() {
  const location = useLocation(); const navigate = useNavigate()
  return <><output aria-label="현재 주소">{location.search}</output><button type="button" onClick={() => navigate('/admin/complexes/7?provider=LH&section=history')}>이력 주소로 이동</button></>
}
function show(path: string) {
  render(<MemoryRouter initialEntries={[path]}><Routes><Route path="/admin/complexes/:id" element={<><ManagementDetail resource="complexes" /><Location /></>} /><Route path="/admin/announcements/:id" element={<><ManagementDetail resource="announcements" /><Location /></>} /></Routes></MemoryRouter>)
}

it('탭을 바꾸면 다른 조건을 유지한 채 주소의 섹션을 바꾸고, 주소가 바뀌면 해당 탭을 연다', async () => {
  show('/admin/complexes/7?provider=LH&section=history')
  expect(await screen.findByRole('button', { name: '출처·수정 이력' })).toHaveAttribute('aria-pressed', 'true')
  fireEvent.click(screen.getByRole('button', { name: '기본정보' }))
  expect(screen.getByRole('button', { name: '기본정보' })).toHaveAttribute('aria-pressed', 'true')
  const search = new URLSearchParams(screen.getByLabelText('현재 주소').textContent ?? '')
  expect(search.get('section')).toBe('info')
  expect(search.get('provider')).toBe('LH')
  fireEvent.click(screen.getByRole('button', { name: '이력 주소로 이동' }))
  expect(screen.getByRole('button', { name: '출처·수정 이력' })).toHaveAttribute('aria-pressed', 'true')
})

it('알 수 없는 섹션 주소는 기본정보를 연다', async () => {
  show('/admin/complexes/7?section=json')
  expect(await screen.findByRole('button', { name: '기본정보' })).toHaveAttribute('aria-pressed', 'true')
})

it('공고 보정 도구 줄을 없애고 출처·수정 이력 안에서 원천 비교를 접어 둔다', async () => {
  show('/admin/announcements/7?section=history')
  expect(await screen.findByRole('button', { name: '출처·수정 이력' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.queryByRole('navigation', { name: '공고 보정 도구' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'JSON으로 갱신' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '원천 비교' })).not.toBeInTheDocument()
  const comparison = screen.getByLabelText('공고 원천 비교 내용').closest('details')!
  expect(comparison).not.toHaveAttribute('open')
  fireEvent.click(screen.getByText('수집 원천과 비교'))
  expect(comparison).toHaveAttribute('open')
})
it('이전 공고 원천 비교 링크는 조회 조건을 보존하고 이력의 비교 영역을 펼친다', async () => {
  show('/admin/announcements/7?section=verification&provider=LH&workReturnTo=%2Fadmin%2Ffailures')
  expect(await screen.findByRole('button', { name: '출처·수정 이력' })).toHaveAttribute('aria-pressed', 'true')
  await waitFor(() => expect(screen.getByLabelText('현재 주소')).toHaveTextContent('section=history'))
  expect(screen.getByLabelText('공고 원천 비교 내용').closest('details')).toHaveAttribute('open')
  const params = new URLSearchParams(screen.getByLabelText('현재 주소').textContent ?? '')
  expect(params.get('provider')).toBe('LH')
  expect(params.get('workReturnTo')).toBe('/admin/failures')
  expect(params.get('comparison')).toBe('source')
})
const confirmedAnnouncement = (summary: Partial<ManagementDetailData['summary']> = {}): ManagementDetailData => ({ ...detail,
  summary: { ...detail.summary, announcement: { origin: 'LH_SOURCE', supplyConfirmed: true }, ...summary } as ManagementDetailData['summary'] })
it('공고 이력 탭은 수정 이력을 맨 뒤에 접어 두고, 펴면 이력을 보여 준다', async () => {
  show('/admin/announcements/7?section=history')
  const history = (await screen.findByText('수정 이력')).closest('details')!
  expect(history).not.toHaveAttribute('open')
  expect(screen.getByRole('heading', { name: '출처' }).compareDocumentPosition(history) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(screen.getByText('수집 원천과 비교').compareDocumentPosition(history) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(await screen.findByText('아직 관리자 변경 이력이 없습니다.')).not.toBeVisible()
  fireEvent.click(screen.getByText('수정 이력'))
  expect(screen.getByText('아직 관리자 변경 이력이 없습니다.')).toBeVisible()
})
it('단지 이력 탭은 수정 이력을 펼친 채 보여 준다', async () => {
  show('/admin/complexes/7?provider=LH&section=history')
  expect(await screen.findByRole('heading', { name: '수정 이력' })).toBeVisible()
  expect(await screen.findByText('아직 관리자 변경 이력이 없습니다.')).toBeVisible()
})
it('공급정보를 확정했고 원천이 그대로이면 수집 원천 비교를 그리지 않는다', async () => {
  api.getManagementDetail.mockResolvedValue(confirmedAnnouncement())
  show('/admin/announcements/7?section=history')
  expect(await screen.findByText('수정 이력')).toBeVisible()
  expect(screen.queryByText('수집 원천과 비교')).not.toBeInTheDocument()
})
it('공급정보를 확정했어도 원천이 바뀌었으면 수집 원천 비교를 펼쳐 둔다', async () => {
  api.getManagementDetail.mockResolvedValue(confirmedAnnouncement({ reviewRequired: true }))
  show('/admin/announcements/7?section=history')
  await screen.findByText('수정 이력')
  expect(screen.getByLabelText('공고 원천 비교 내용').closest('details')).toHaveAttribute('open')
})
it('공급정보를 확정 전이면 수집 원천 비교를 접어 둔 채 보여 준다', async () => {
  api.getManagementDetail.mockResolvedValue(confirmedAnnouncement({ announcement: { origin: 'LH_SOURCE', supplyConfirmed: false } } as never))
  show('/admin/announcements/7?section=history')
  await screen.findByText('수정 이력')
  expect(screen.getByLabelText('공고 원천 비교 내용').closest('details')).not.toHaveAttribute('open')
})
it('공급정보를 확정했어도 다른 화면이 원천 비교로 열면 펼쳐 보여 준다', async () => {
  api.getManagementDetail.mockResolvedValue(confirmedAnnouncement())
  show('/admin/announcements/7?section=history&comparison=source')
  await screen.findByText('수정 이력')
  expect(screen.getByLabelText('공고 원천 비교 내용').closest('details')).toHaveAttribute('open')
})
it('폐기한 JSON 갱신 주소는 공고 기본정보로 이동한다', async () => {
  show('/admin/announcements/7?section=json&provider=LH')
  expect(await screen.findByRole('button', { name: '기본정보' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.queryByText('공고 갱신 JSON')).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'PDF로 보정' })).toBeVisible()
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('section=info')
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('provider=LH')
})

it('여러 주택형이 함께 쓰는 수가 있어도 공급정보 편집표만 연다', async () => {
  const announcement: ManagementDetailData = { ...detail, summary: { ...detail.summary, name: '검토 공고' }, supplySheet: sampleSheet() }
  api.getManagementDetail.mockResolvedValue(announcement)
  show('/admin/announcements/7?section=relations')
  expect(await screen.findByRole('region', { name: '공급정보 편집표' })).toBeVisible()
  expect(screen.queryByText('원천별 공급행 보정')).not.toBeInTheDocument()
})

it('직접 입력한 접수 일정이 있으면 기본정보의 접수일은 읽기 전용이고 접수 일정 탭으로 안내한다', async () => {
  api.getManagementDetail.mockResolvedValue({ ...detail, scheduleReviewed: true,
    data: { version: 1, name: '검토 공고', postedDate: '2026-10-01', applicationStartDate: '2026-10-10', applicationEndDate: '2026-10-20' } })
  show('/admin/announcements/7?section=info')
  fireEvent.click(await screen.findByRole('button', { name: '기본정보 수정' }))
  expect(screen.getByLabelText(/접수 시작일/)).toHaveAttribute('readonly')
  expect(screen.getByLabelText(/접수 종료일/)).toHaveAttribute('readonly')
  expect(screen.getByLabelText(/게시일/)).not.toHaveAttribute('readonly')
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 탭으로 이동' }))
  expect(screen.getByRole('button', { name: '접수 일정' })).toHaveAttribute('aria-pressed', 'true')
})

it('원천 변경 확인 띠에서 같은 공고의 수집 원천 비교로 바로 이동하고 조회 조건을 보존한다', async () => {
  api.getManagementDetail.mockResolvedValue(confirmedAnnouncement({ reviewRequired: true }))
  show('/admin/announcements/7?section=info&provider=LH')
  const band = await screen.findByRole('group', { name: '원천 변경 확인' })
  fireEvent.click(within(band).getByRole('link', { name: '수집 원천과 비교 보기' }))
  await waitFor(() => expect(screen.getByLabelText('현재 주소')).toHaveTextContent('section=history'))
  const search = new URLSearchParams(screen.getByLabelText('현재 주소').textContent ?? '')
  expect(search.get('comparison')).toBe('source')
  expect(search.get('provider')).toBe('LH')
  expect(await screen.findByLabelText('공고 원천 비교 내용')).toBeVisible()
})
it.each([['PURCHASED_RENTAL', true], ['HAPPY_HOUSING', false]])('%s 공고의 신청자격 탭은 매입임대일 때만 공고문을 바로 읽는 화면을 연다', async (rentalType, direct) => {
  api.getManagementDetail.mockResolvedValue({ ...detail, data: { ...detail.data, rentalType } })
  show('/admin/announcements/7?section=eligibility')
  expect(await screen.findByRole('button', { name: '신청자격' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.queryByRole('region', { name: '매입임대 신청자격' }) !== null).toBe(direct)
})

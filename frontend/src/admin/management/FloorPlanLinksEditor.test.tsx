import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { ManagementDetail } from './ManagementDetail'
import { ManagementError } from './api'
import type { ManagementDetailData } from './managementContract'

const mocks = vi.hoisted(() => ({ getManagementDetail: vi.fn(), requestManagementApi: vi.fn(), getManagementHistory: vi.fn() }))
vi.mock('./api', async original => ({ ...(await original<typeof import('./api')>()), ...mocks }))

const detail: ManagementDetailData = {
  summary: { id: 7, name: '두꺼비 단지', subtitle: '서울', provider: 'LH', rental: 'HAPPY_HOUSING', deleted: false, modified: false, reviewRequired: false, updatedAt: null },
  sourceIdentifier: 'C-7', data: { version: 2, name: '두꺼비 단지' }, housingTypes: [], announcements: [],
  supplySheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, schedules: [], scheduleReviewed: false,
}
const image = (name: string) => `https://example.com/${name}.jpg`
function links(version: number, linked: Record<string, number[]>, decided: number[] = [], hidden: string[] = []) {
  return { complexId: 7, version, hiddenFloorPlans: hidden.map(typeName => ({ typeName, imageUrl: image(typeName) })),
    floorPlans: ['청년', '36A', '36B'].filter(typeName => !hidden.includes(typeName)).map(typeName => ({ typeName, exclusiveArea: null, imageUrl: image(typeName), perspectiveImageUrl: null,
      housingTypeIds: linked[typeName] ?? [], source: { agency: 'LH', kind: 'ANNOUNCEMENT', name: '행복주택 모집', publishedDate: '2026-05-01', url: 'https://example.com/notice' } })),
    housingTypes: [{ id: 1, name: '16', exclusiveArea: 16.94 }, { id: 2, name: '36', exclusiveArea: 36.7 }]
      .map(type => ({ ...type, decidedByAdmin: decided.includes(type.id) })) }
}
const path = '/api/admin/housing-complexes/7'

beforeEach(() => {
  vi.resetAllMocks()
  mocks.getManagementDetail.mockResolvedValue(detail)
  mocks.getManagementHistory.mockResolvedValue([])
})
function show(query = 'section=floorPlans') {
  render(<MemoryRouter initialEntries={[`/admin/complexes/7?${query}`]}><Routes>
    <Route path="/admin/complexes/:id" element={<ManagementDetail resource="complexes" embedded />} />
  </Routes></MemoryRouter>)
}
const type = (name: string) => within(screen.getByRole('list', { name: '주택형' })).getByRole('button', { name: new RegExp(`^${name}`) })
const plan = (name: string) => screen.getByRole('button', { name: new RegExp(`^${name} 평면도 연결`) })

it('평면도가 없는 주택형부터 골라 그림을 누르면 잇고, 다시 누르면 끊는다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, { '36A': [2] }))
  show('floorPlanReview=true')
  expect(await screen.findByRole('heading', { name: '16 · 16.94㎡' })).toBeVisible()
  expect(type('36')).toHaveTextContent('36A · 자동 연결')

  mocks.requestManagementApi.mockResolvedValueOnce(links(3, { 청년: [1], '36A': [2] }, [1]))
  fireEvent.click(plan('청년'))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/housing-types/1/floor-plans`, 'PUT', { version: 2, imageUrls: [image('청년')] }))
  await waitFor(() => expect(plan('청년')).toHaveAttribute('aria-pressed', 'true'))
  expect(type('16')).toHaveTextContent('청년 · 직접 연결')

  mocks.requestManagementApi.mockResolvedValueOnce(links(4, { '36A': [2] }, [1]))
  fireEvent.click(plan('청년'))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(expect.any(String), 'PUT', { version: 3, imageUrls: [] }))
  await waitFor(() => expect(type('16')).toHaveTextContent('맞는 평면도 없음'))
})

it('자동으로 이은 것에 더하거나 자동 연결로 되돌린다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, { '36A': [2] }))
  show()
  await screen.findByRole('list', { name: '주택형' })
  fireEvent.click(type('36'))
  expect(screen.queryByRole('button', { name: '자동 연결로 되돌리기' })).toBeNull()

  mocks.requestManagementApi.mockResolvedValueOnce(links(3, { '36A': [2], '36B': [2] }, [2]))
  fireEvent.click(plan('36B'))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/housing-types/2/floor-plans`, 'PUT', { version: 2, imageUrls: [image('36A'), image('36B')] }))

  mocks.requestManagementApi.mockResolvedValueOnce(links(4, { '36A': [2] }))
  fireEvent.click(await screen.findByRole('button', { name: '자동 연결로 되돌리기' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/housing-types/2/floor-plans?version=3`, 'DELETE'))
  await waitFor(() => expect(type('36')).toHaveTextContent('36A · 자동 연결'))
})

it('다른 작업이 먼저 바꿨으면 이유를 보이고 다시 조회해 이어 간다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, {}))
  show()
  await screen.findByRole('heading', { name: '16 · 16.94㎡' })
  mocks.requestManagementApi.mockRejectedValueOnce(new ManagementError('다른 작업에서 변경한 단지입니다.', 409))
  fireEvent.click(screen.getByRole('button', { name: '맞는 평면도 없음' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('다른 작업에서 변경한 단지입니다.')

  mocks.requestManagementApi.mockResolvedValueOnce(links(5, {}))
  fireEvent.click(screen.getByRole('button', { name: '다시 조회' }))
  await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  mocks.requestManagementApi.mockResolvedValueOnce(links(6, {}, [1]))
  await waitFor(() => expect(screen.getByRole('button', { name: '맞는 평면도 없음' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: '맞는 평면도 없음' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(expect.any(String), 'PUT', { version: 5, imageUrls: [] }))
})

it('이 단지의 것이 아닌 평면도를 숨기고, 모두 숨겨도 다시 보일 수 있다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, {}, [], ['36A']))
  show()
  await screen.findByRole('heading', { name: '16 · 16.94㎡' })
  expect(screen.queryByRole('button', { name: '36A 평면도 숨기기' })).toBeNull()

  mocks.requestManagementApi.mockResolvedValueOnce(links(3, {}, [], ['청년', '36A', '36B']))
  fireEvent.click(screen.getByRole('button', { name: '청년 평면도 숨기기' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/hidden-floor-plans`, 'PUT', { version: 2, imageUrls: [image('36A'), image('청년')] }))
  await waitFor(() => expect(screen.queryByRole('list', { name: '주택형' })).toBeNull())

  mocks.requestManagementApi.mockResolvedValueOnce(links(4, {}, [], ['36A', '36B']))
  fireEvent.click(screen.getByRole('button', { name: '청년 평면도 다시 보이기' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/hidden-floor-plans`, 'PUT', { version: 3, imageUrls: [image('36A'), image('36B')] }))
  expect(await screen.findByRole('button', { name: '청년 평면도 숨기기' })).toBeEnabled()
})

it('이을 주택형이 없는 단지에서도 평면도를 숨긴다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce({ ...links(2, {}), housingTypes: [] })
  show()
  expect(await screen.findByText('등록된 주택형이 없습니다.')).toBeVisible()
  mocks.requestManagementApi.mockResolvedValueOnce({ ...links(3, {}, [], ['청년']), housingTypes: [] })
  fireEvent.click(screen.getByRole('button', { name: '청년 평면도 숨기기' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}/hidden-floor-plans`, 'PUT', { version: 2, imageUrls: [image('청년')] }))
  expect(await screen.findByRole('button', { name: '청년 평면도 다시 보이기' })).toBeEnabled()
})

it('숨긴 뒤 수집이 돌아 빠진 평면도는 언제 다시 보이는지 알린다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, {}, [], ['36A']))
  show()
  mocks.requestManagementApi.mockResolvedValueOnce({ ...links(3, {}, [], ['36A']), hiddenFloorPlans: [] })
  fireEvent.click(await screen.findByRole('button', { name: '36A 평면도 다시 보이기' }))
  expect(await screen.findByText('다음 평면도 수집 때 보일 그림을 다시 고릅니다.')).toBeVisible()
})

it('휴지통 단지는 보기만 한다', async () => {
  mocks.getManagementDetail.mockResolvedValue({ ...detail, summary: { ...detail.summary, deleted: true } })
  mocks.requestManagementApi.mockResolvedValueOnce(links(2, { '36A': [2] }))
  show()
  await screen.findByRole('heading', { name: '16 · 16.94㎡' })
  expect(plan('청년')).toBeDisabled()
  expect(screen.queryByRole('button', { name: '맞는 평면도 없음' })).toBeNull()
  expect(screen.queryByRole('button', { name: /숨기기$/ })).toBeNull()
})

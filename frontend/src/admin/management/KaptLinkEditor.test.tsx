import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { ManagementError } from './api'
import { KaptLinkEditor } from './KaptLinkEditor'

const mocks = vi.hoisted(() => ({ requestManagementApi: vi.fn() }))
vi.mock('./api', async original => ({ ...(await original<typeof import('./api')>()), ...mocks }))

const path = '/api/admin/housing-complexes/7/kapt-link'
const onSaved = vi.fn()
function link(version: number, linkedKaptCode: string | null, decidedByAdmin = false) {
  return { complexId: 7, version, roadAddress: '충주시 연수로 1', householdCount: 300, decidedByAdmin, linkedKaptCode,
    fee: linkedKaptCode ? { month: '2026-10', commonFeePerArea: 2244 } : null,
    candidates: [{ kaptCode: 'A1', name: '연수주공1단지', roadAddress: '충주시 연수로 1', householdCount: 900 },
      { kaptCode: 'A2', name: '연수주공2단지', roadAddress: '충주시 연수로 2', householdCount: 300 }] }
}
const candidate = (name: string) => within(screen.getByRole('list', { name: 'K-apt 단지' })).getByRole('button', { name: new RegExp(`^${name}`) })

beforeEach(() => { vi.resetAllMocks() })
function show(readOnly = false) {
  render(<KaptLinkEditor complexId="7" readOnly={readOnly} onSaved={onSaved} onBusyChange={() => {}} />)
}

it('다른 단지에 자동으로 이은 것을 맞는 단지로 바꾸고 되돌린다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(link(2, 'A1'))
  show()
  expect(await screen.findByText('자동 연결')).toBeVisible()
  expect(screen.getByText('2026.10 · 1㎡당 2,244원')).toBeVisible()
  expect(candidate('연수주공1단지')).toHaveAttribute('aria-pressed', 'true')

  mocks.requestManagementApi.mockResolvedValueOnce(link(3, 'A2', true))
  fireEvent.click(candidate('연수주공2단지'))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(path, 'PUT', { version: 2, kaptCode: 'A2' }))
  expect(await screen.findByText('직접 연결')).toBeVisible()
  expect(onSaved).toHaveBeenCalledOnce()

  mocks.requestManagementApi.mockResolvedValueOnce(link(4, 'A1'))
  fireEvent.click(screen.getByRole('button', { name: '자동 연결로 되돌리기' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(`${path}?version=3`, 'DELETE'))
  expect(await screen.findByText('자동 연결')).toBeVisible()
})

it('맞는 단지가 없다고 정하면 관리비를 보이지 않는다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(link(2, 'A1'))
  show()
  mocks.requestManagementApi.mockResolvedValueOnce(link(3, null, true))
  fireEvent.click(await screen.findByRole('button', { name: '맞는 단지 없음' }))
  await waitFor(() => expect(mocks.requestManagementApi).toHaveBeenLastCalledWith(path, 'PUT', { version: 2, kaptCode: null }))
  await waitFor(() => expect(screen.queryByRole('button', { name: '맞는 단지 없음' })).toBeNull())
  expect(screen.getByText('없음')).toBeVisible()
})

it('저장하지 못하면 이유를 보이고 다시 조회한다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(link(2, null))
  show()
  await screen.findByText('미연결')
  mocks.requestManagementApi.mockRejectedValueOnce(new ManagementError('다른 작업에서 변경한 단지입니다.', 409))
  fireEvent.click(candidate('연수주공2단지'))
  expect(await screen.findByRole('alert')).toHaveTextContent('다른 작업에서 변경한 단지입니다.')
  mocks.requestManagementApi.mockResolvedValueOnce(link(5, 'A2', true))
  fireEvent.click(screen.getByRole('button', { name: '다시 조회' }))
  expect(await screen.findByText('직접 연결')).toBeVisible()
})

it('휴지통 단지는 보기만 한다', async () => {
  mocks.requestManagementApi.mockResolvedValueOnce(link(2, 'A1'))
  show(true)
  await screen.findByText('자동 연결')
  expect(candidate('연수주공2단지')).toBeDisabled()
  expect(screen.queryByRole('button', { name: '맞는 단지 없음' })).toBeNull()
})

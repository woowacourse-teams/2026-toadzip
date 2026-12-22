import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { requestManagementApi } from '../management/api'
import { HomesPanel } from './HomesPanel'

vi.mock('../management/api', async original => ({ ...(await original<typeof import('../management/api')>()), requestManagementApi: vi.fn() }))
const request = vi.mocked(requestManagementApi)

const building = (name: string, address: string) => ({ name, address, buildingType: 'ETC', hasElevator: true })
const homeOf = (group: string | null, index: number, unitNumber: string) => ({ group, building: index, buildingDong: '', unitNumber, leases: [{ column: 0, rentalDeposit: 1_000_000 }] })
const list = { groups: ['수원시'], leaseColumns: [''], buildings: [building('푸른빌', '경기도 수원시 팔달구 중앙로 10'), building('하늘빌', '경기도 수원시 팔달구 중앙로 20')],
  homes: [homeOf('수원시', 0, '201'), homeOf('수원시', 1, '302')] }
const address = { roadAddress: '경기도 수원시 팔달구 중앙로 20', jibunAddress: '', pnu: '1'.repeat(19), legalDongCode: '4111510100', provinceCode: '41',
  cityCountyDistrictCode: '41115', latitude: 37.20000012, longitude: 127, matchesKeyword: true, registeredComplexes: [] }
let supplyRows: unknown[] = []
let addresses: unknown[] | Error = []

beforeEach(() => {
  supplyRows = []; addresses = [address]
  request.mockReset()
  request.mockImplementation(async (path, method = 'GET') => {
    if (path.startsWith('/api/admin/addresses')) {
      if (addresses instanceof Error) throw addresses
      return addresses
    }
    if (path.endsWith('/preview')) return { version: 7, list, supplyRows,
      registered: [[{ housingComplexId: 11, name: '푸른빌', roadAddress: null, rentalType: 'PURCHASED_RENTAL' }], []] }
    return method === 'PUT' ? { version: 8, published: true, homeCount: 2, buildingCount: 2 } : { version: 7, published: false, homeCount: 0, buildingCount: 0 }
  })
})

async function upload() {
  const onChanged = vi.fn()
  render(<MemoryRouter><HomesPanel id="31" rental="PURCHASED_RENTAL" onChanged={onChanged} onBusyChange={vi.fn()} /></MemoryRouter>)
  await screen.findByText('등록된 집이 없습니다.')
  fireEvent.change(screen.getByLabelText('엑셀 올리기'), { target: { files: [new File(['x'], '주택목록.xlsx')] } })
  await screen.findByText('집 2채 · 건물 2곳 · 주택군 1개')
  return onChanged
}
const saved = () => request.mock.calls.find(call => call[1] === 'PUT')?.[2] as Record<string, unknown>

it('등록된 건물과 주소를 찾은 새 건물은 묻지 않고, 목록으로 공급표를 만들며 저장하고 공개한다', async () => {
  const onChanged = await upload()
  const save = await screen.findByRole('button', { name: '주택목록 저장' })
  fireEvent.click(screen.getByLabelText('저장하고 공고 공개'))
  fireEvent.click(save)

  expect(await screen.findByText('집 2채 · 건물 2곳')).toBeVisible()
  expect(onChanged).toHaveBeenCalledOnce()
  expect(saved()).toEqual({ version: 7, list, publish: true, buildings: [{ housingComplexId: 11 }, { name: '하늘빌', buildingType: 'ETC', hasElevator: true,
    address: { roadAddress: address.roadAddress, pnu: address.pnu, legalDongCode: '4111510100', provinceCode: '41', cityCountyDistrictCode: '41115', latitude: 37.2, longitude: 127 } }] })
})

it('주소를 찾지 못한 건물은 관리자가 고를 때까지 저장할 수 없다', async () => {
  addresses = [{ ...address, matchesKeyword: false }]
  await upload()
  const save = await screen.findByRole('button', { name: '건물 1곳 확인 필요' })
  await waitFor(() => expect(screen.queryByText('주소 확인 중…')).not.toBeInTheDocument())
  expect(save).toBeDisabled()

  fireEvent.click(within(screen.getByRole('group', { name: '하늘빌 단지 고르기' })).getByRole('button', { name: `새 건물 · ${address.roadAddress}` }))

  expect(screen.getByRole('button', { name: '주택목록 저장' })).toBeEnabled()
})

it('주소 검색이 실패한 건물은 까닭을 보이고 주소를 고쳐 다시 찾는다', async () => {
  addresses = new Error('주소 검색을 사용할 수 없습니다.')
  await upload()
  const place = await screen.findByRole('group', { name: '하늘빌 단지 고르기' })
  expect(within(place).getByRole('status')).toHaveTextContent('주소 검색을 사용할 수 없습니다.')

  addresses = [{ ...address, roadAddress: '경기도 수원시 팔달구 중앙로 22' }]
  fireEvent.change(within(place).getByLabelText('새 건물 주소'), { target: { value: '중앙로 22' } })
  fireEvent.click(within(place).getByRole('button', { name: '주소 검색' }))
  fireEvent.click(await screen.findByRole('button', { name: '주택목록 저장' }))

  await waitFor(() => expect(saved()).toMatchObject({ buildings: [{ housingComplexId: 11 }, { name: '하늘빌', address: { roadAddress: '경기도 수원시 팔달구 중앙로 22' } }] }))
  expect(request.mock.calls.map(call => call[0])).toContain(`/api/admin/addresses?${new URLSearchParams({ keyword: '중앙로 22' })}`)
})

it('공급표가 있으면 이름이 같은 주택형에 붙이고, 새로 만들기를 고르면 붙일 자리를 보내지 않는다', async () => {
  supplyRows = [{ supplyRowId: 5, complexName: '수원시', housingTypeName: '1형', targets: [{ label: '청년', applicationCondition: '' }] }]
  await upload()
  await screen.findByRole('button', { name: '주택목록 저장' })
  expect(screen.getByLabelText('수원시')).toHaveValue('5')

  fireEvent.click(screen.getByRole('button', { name: '주택목록 저장' }))
  await waitFor(() => expect(saved()).toMatchObject({ supplyRowIds: [5], leaseTargets: [[{ label: '청년', applicationCondition: '' }]], publish: false }))
})

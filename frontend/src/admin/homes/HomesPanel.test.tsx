import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { requestManagementApi } from '../management/api'
import type { ManagementDetailData } from '../management/managementContract'
import { HomesPanel } from './HomesPanel'

vi.mock('../management/api', async original => ({ ...(await original<typeof import('../management/api')>()), requestManagementApi: vi.fn() }))
const request = vi.mocked(requestManagementApi)

const building = (name: string, address: string) => ({ name, address, buildingType: 'ETC', hasElevator: true })
const homeOf = (index: number, unitNumber: string) => ({ group: '수원시', building: index, buildingDong: '', unitNumber, leases: [{ column: 0, rentalDeposit: 1_000_000 }] })
const list = { groups: ['수원시'], leaseColumns: [''], buildings: [building('푸른빌', '경기도 수원시 팔달구 중앙로 10'), building('하늘빌', '경기도 수원시 팔달구 중앙로 20')],
  homes: [homeOf(0, '201'), homeOf(1, '302')] }
const PNU = '1'.repeat(19)
const address = { roadAddress: '경기도 수원시 팔달구 중앙로 20', jibunAddress: '', pnu: PNU, legalDongCode: '4111510100', provinceCode: '41',
  cityCountyDistrictCode: '41115', latitude: 37.20000012, longitude: 127, matchesKeyword: true, registeredComplexes: [] }
const excel = (attachmentId: number, fileName: string) => ({ attachmentId, fileName, fileType: 'ETC', fileUrl: 'https://apply.lh.or.kr/1' })
let addresses: unknown[] | Error, group: Record<string, unknown>, stored: Record<string, unknown>, agencyTotal: number | null

beforeEach(() => {
  addresses = [address]
  group = { homeCount: 2, agencyHomeCount: 2, reserveCount: 4, savedReserveCount: null }
  agencyTotal = null
  stored = { version: 7, published: false, homeCount: 0, buildingCount: 0 }
  request.mockReset()
  request.mockImplementation(async (path, method = 'GET') => {
    if (path.startsWith('/api/admin/addresses')) {
      if (addresses instanceof Error) throw addresses
      return addresses
    }
    if (path.endsWith('/preview')) return { version: 7, list, agencyHomeCount: agencyTotal ?? group.agencyHomeCount, groups: [group], buildings: [
      { registered: [{ housingComplexId: 11, name: '푸른빌', roadAddress: '경기도 수원시 팔달구 중앙로 10', rentalType: 'PURCHASED_RENTAL' }], pnu: null, totalHouseholdCount: null },
      { registered: [], pnu: PNU, totalHouseholdCount: 8 }] }
    return method === 'PUT' ? { version: 8, published: true, homeCount: 2, buildingCount: 2 } : stored
  })
})

function open(over: { data?: object; attachments?: object[]; deleted?: boolean } = {}) {
  const props = { onChanged: vi.fn(), onBusyChange: vi.fn(), onOpenBasics: vi.fn() }
  const detail = { summary: { deleted: over.deleted ?? false }, data: { rentalType: 'PURCHASED_RENTAL', recruitmentType: 'WAITLIST',
    applicationStartDate: '2026-12-10', applicationEndDate: '2026-12-12', ...over.data }, attachments: over.attachments ?? [excel(3, '1. 공급주택목록.xlsx')] }
  render(<MemoryRouter><HomesPanel id="9" detail={detail as unknown as ManagementDetailData} {...props} /></MemoryRouter>)
  return props
}
const paths = () => request.mock.calls.map(call => call[0])
const saved = () => request.mock.calls.find(call => call[1] === 'PUT')?.[2] as Record<string, unknown>

it('열면 첨부 엑셀을 스스로 읽고, 묻지 않아도 정해진 건물과 LH 모집인원으로 저장하고 공개한다', async () => {
  const { onChanged } = open()
  const save = await screen.findByRole('button', { name: '저장하고 공개' })
  await waitFor(() => expect(save).toBeEnabled())
  expect(paths()).toContain('/api/admin/announcements/9/homes/attachments/3/preview')
  expect(paths()).toContain(`/api/admin/addresses?${new URLSearchParams({ keyword: '경기도 수원시 팔달구 중앙로 20', sourcePnu: PNU })}`)

  fireEvent.click(save)

  expect(await screen.findByText('집 2채 · 건물 2곳 · 공개 중')).toBeVisible()
  expect(onChanged).toHaveBeenCalledOnce()
  expect(saved()).toEqual({ version: 7, list, publish: true, reserveCounts: [4], buildings: [{ housingComplexId: 11 },
    { name: '하늘빌', buildingType: 'ETC', hasElevator: true, totalHouseholdCount: 8,
      address: { roadAddress: address.roadAddress, pnu: PNU, legalDongCode: '4111510100', provinceCode: '41', cityCountyDistrictCode: '41115', latitude: 37.2, longitude: 127 } }] })
})

it('LH 공급호수가 목록과 다르면 알리고, 관리자가 적은 모집인원을 보낸다', async () => {
  group = { homeCount: 2, agencyHomeCount: 3, reserveCount: null, savedReserveCount: null }
  open()
  const reserve = await screen.findByLabelText('수원시 예비입주자 모집인원')
  expect(reserve).toHaveValue(null)
  expect(screen.getByText('목록과 다름')).toBeVisible()
  expect(screen.getByText(/LH 공급호수와 다른 주택군 1곳: 수원시/)).toBeVisible()

  fireEvent.change(reserve, { target: { value: '6' } })
  await waitFor(() => expect(screen.getByRole('button', { name: '비공개로 저장' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: '비공개로 저장' }))

  await waitFor(() => expect(saved()).toMatchObject({ reserveCounts: [6], publish: false }))
})

it('읽은 주택군의 수가 모두 맞아도 LH가 알려 준 전체 집 수와 다르면 알린다', async () => {
  group = { homeCount: 2, agencyHomeCount: 2, reserveCount: 4, savedReserveCount: null }
  agencyTotal = 5
  open()
  expect(await screen.findByText(/LH가 알려 준 집 수\(5채\)와 다릅니다/)).toBeVisible()
})

it('다시 읽어도 앞서 저장한 모집인원이 지워지지 않고, LH 값과 다르면 함께 보인다', async () => {
  group = { homeCount: 2, agencyHomeCount: null, reserveCount: null, savedReserveCount: 6 }
  open()
  expect(await screen.findByLabelText('수원시 예비입주자 모집인원')).toHaveValue(6)
  expect(screen.getByText('앞서 저장한 값 6명')).toBeVisible()

  group = { homeCount: 2, agencyHomeCount: 2, reserveCount: 4, savedReserveCount: 6 }
  fireEvent.click(screen.getByRole('button', { name: '취소' }))
  fireEvent.click(await screen.findByRole('button', { name: '읽기: 1. 공급주택목록.xlsx' }))
  expect(await screen.findByText('앞서 저장한 값 6명')).toBeVisible()
  expect(screen.getByLabelText('수원시 예비입주자 모집인원')).toHaveValue(4)
})

it('정해진 건물에는 이은 단지의 주소와 새로 등록할 건물 수를 보인다', async () => {
  open()
  const settled = (await screen.findByText('정해진 건물 2곳 · 새로 등록할 건물 1곳 포함')).closest('details')!
  expect(settled).toHaveTextContent('등록된 단지 · 푸른빌경기도 수원시 팔달구 중앙로 10')
})

it('주소를 찾지 못한 건물은 관리자가 고를 때까지 저장할 수 없다', async () => {
  addresses = [{ ...address, matchesKeyword: false }]
  open()
  const place = await screen.findByRole('group', { name: '하늘빌 단지 고르기' })
  expect(screen.getByText('건물 1곳을 정하면 저장할 수 있습니다.')).toBeVisible()
  expect(screen.getByRole('button', { name: '저장하고 공개' })).toBeDisabled()

  fireEvent.click(within(place).getByRole('button', { name: `새 건물 · ${address.roadAddress}` }))

  expect(screen.getByRole('button', { name: '저장하고 공개' })).toBeEnabled()
})

it('주소 검색이 실패한 건물은 까닭을 보이고 주소를 고쳐 다시 찾는다', async () => {
  addresses = new Error('주소 검색을 사용할 수 없습니다.')
  open()
  const place = await screen.findByRole('group', { name: '하늘빌 단지 고르기' })
  expect(within(place).getByRole('status')).toHaveTextContent('주소 검색을 사용할 수 없습니다.')

  addresses = [{ ...address, roadAddress: '경기도 수원시 팔달구 중앙로 22' }]
  fireEvent.change(within(place).getByLabelText('새 건물 주소'), { target: { value: '중앙로 22' } })
  fireEvent.click(within(place).getByRole('button', { name: '주소 검색' }))

  await waitFor(() => expect(screen.getByRole('button', { name: '저장하고 공개' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: '저장하고 공개' }))
  await waitFor(() => expect(saved()).toMatchObject({ buildings: [{ housingComplexId: 11 }, { address: { roadAddress: '경기도 수원시 팔달구 중앙로 22' } }] }))
})

it('주소를 찾을 건물이 여럿이면 주소 API가 막지 않도록 사이를 두고 찾는다', async () => {
  const roads = ['경기도 수원시 팔달구 중앙로 20', '경기도 수원시 팔달구 중앙로 30']
  const respond = request.getMockImplementation()!
  let last = -Infinity
  request.mockImplementation(async (path, ...rest) => {
    if (path.startsWith('/api/admin/addresses')) {
      const tooSoon = performance.now() - last < 900
      last = performance.now()
      if (tooSoon) throw new Error('주소 검색을 사용할 수 없습니다.')
      return [{ ...address, roadAddress: new URLSearchParams(path.split('?')[1]).get('keyword') }]
    }
    if (path.endsWith('/preview')) return { version: 7, list: { ...list, buildings: roads.map((road, index) => building(`건물${index}`, road)) }, agencyHomeCount: 2, groups: [group],
      buildings: roads.map(() => ({ registered: [], pnu: PNU, totalHouseholdCount: 8 })) }
    return respond(path, ...rest)
  })
  open()

  await waitFor(() => expect(screen.getByRole('button', { name: '저장하고 공개' })).toBeEnabled(), { timeout: 3_000 })
  expect(screen.queryByText('주소 검색을 사용할 수 없습니다.')).toBeNull()
})

it('모집 유형이 비어 있으면 공개를 막고 채울 자리로 보낸다', async () => {
  const { onOpenBasics } = open({ data: { recruitmentType: null } })
  await waitFor(() => expect(screen.getByRole('button', { name: '비공개로 저장' })).toBeEnabled())
  expect(screen.getByRole('button', { name: '저장하고 공개' })).toBeDisabled()
  expect(screen.getByText(/공개하려면 모집 유형을 먼저 채워야 합니다/)).toBeVisible()

  fireEvent.click(screen.getByRole('button', { name: '기본정보로 이동' }))

  expect(onOpenBasics).toHaveBeenCalledOnce()
})

it.each([
  ['이미 저장한 집이 있으면', { stored: { version: 8, published: true, homeCount: 2, buildingCount: 2 } }, '다시 읽기: 1. 공급주택목록.xlsx'],
  ['엑셀이 여럿이면', { attachments: [excel(3, '가.xlsx'), excel(4, '나.XLSX '), excel(5, '공고문.pdf')] }, '읽기: 나.XLSX'],
])('%s 스스로 읽지 않고 관리자가 고른 파일을 읽는다', async (_, { stored: next, attachments }: { stored?: object; attachments?: object[] }, button) => {
  if (next) stored = next as typeof stored
  open({ attachments })
  await waitFor(() => expect(paths()).toContain('/api/admin/announcements/9/homes'))
  const read = await screen.findByRole('button', { name: button })
  expect(paths().some(path => path.endsWith('/preview'))).toBe(false)
  expect(screen.queryByRole('button', { name: /공고문\.pdf/ })).not.toBeInTheDocument()

  fireEvent.click(read)

  expect(await screen.findByLabelText('수원시 예비입주자 모집인원')).toHaveValue(4)
})

it('휴지통에 있는 공고는 읽지도 저장하지도 않는다', async () => {
  open({ deleted: true })
  await waitFor(() => expect(paths()).toEqual(['/api/admin/announcements/9/homes']))
  expect(screen.getByLabelText('엑셀 직접 올리기')).toBeDisabled()
})

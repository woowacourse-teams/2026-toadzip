import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ManagementError } from '../management/api'
import { SupplyCorrectionWorkbench } from './SupplyCorrectionWorkbench'
import { linkAnnouncementComplex, loadSupplyWorkspace, type AnnouncementComplex, type SupplyWorkspace } from './supplyCorrectionApi'
import { housingType } from './fixtures/sheet'

vi.mock('./SupplyReviewPanel', () => ({ SupplyReviewPanel: () => null }))
vi.mock('../announcement-pdf/PdfCorrectionPage', () => ({ PdfCorrectionWorkspace: () => null }))
vi.mock('./supplyCorrectionApi', async original => ({ ...await original<typeof import('./supplyCorrectionApi')>(), loadSupplyWorkspace: vi.fn(), linkAnnouncementComplex: vi.fn() }))
vi.mock('../management/api', async original => ({ ...await original<typeof import('../management/api')>(),
  getManagementPage: async () => ({ items: [{ id: 9, name: '전주효자 휴먼시아5단지', subtitle: '전북 전주시' }] }) }))

const type = housingType({ key: 'row:1', name: '46A', announcementComplexId: 239, complexName: '효자5국민임대 B2블록', housingComplexId: 7,
  housingComplexName: '전주효자 휴먼시아6단지', housingTypeId: 8, exclusiveArea: 46.98, category: 'RESUPPLY' })
const auto: AnnouncementComplex = { id: 239, name: '효자5국민임대 B2블록', roadAddress: '전북특별자치도 전주시 완산구 호암로 88', housingComplexId: 7,
  housingComplexName: '전주효자 휴먼시아6단지', linkMethod: 'AUTO', rowCount: 1 }
const workspace: SupplyWorkspace = { snapshotToken: 'before', supplyConfirmed: true, version: 1, sheet: { housingTypes: [type], targets: [], cells: [], quotas: [], leaseTerms: [] },
  announcementComplexes: [auto, { ...auto, id: 238, name: '효자5국민임대 B1블록', linkMethod: 'ADMIN' }], applicationTypeNames: [], warnings: [] }
const moved: SupplyWorkspace = { ...workspace, snapshotToken: 'after',
  sheet: { ...workspace.sheet, housingTypes: [{ ...type, housingComplexId: 9, housingComplexName: '전주효자 휴먼시아5단지' }] },
  announcementComplexes: [{ ...auto, housingComplexId: 9, housingComplexName: '전주효자 휴먼시아5단지', linkMethod: 'ADMIN' }, workspace.announcementComplexes[1]] }

beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(workspace))
  vi.mocked(linkAnnouncementComplex).mockResolvedValue(structuredClone(moved))
})
afterEach(() => vi.restoreAllMocks())
async function setup() {
  const onChanged = vi.fn()
  render(<MemoryRouter><SupplyCorrectionWorkbench id="131" sourceUrl="https://example.com/notice.pdf" onChanged={onChanged} onBusyChange={vi.fn()} onDirtyChange={vi.fn()} /></MemoryRouter>)
  await screen.findByRole('table', { name: '공급정보 표' })
  return onChanged
}

it('연결 방법 열 없이 확인 전 연결(AUTO·MIGRATED)에만 배지와 연결 맞음을 두고, 관리자 확인 연결에는 아무 표시도 하지 않는다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...structuredClone(workspace), announcementComplexes: [auto, { ...auto, id: 238, name: '효자5국민임대 B1블록', linkMethod: 'ADMIN' },
    { ...auto, id: 237, name: '효자5국민임대 B0블록', linkMethod: 'MIGRATED' }] })
  await setup()
  const table = screen.getByRole('table', { name: '공급정보 표' })
  expect(within(table).queryByRole('columnheader', { name: '연결 방법' })).not.toBeInTheDocument()
  const head = (name: string) => within(table).getByText(name).closest('tr')!
  expect(head('효자5국민임대 B2블록')).toHaveTextContent('→ 전주효자 휴먼시아6단지자동 연결 · 확인 전')
  expect(head('효자5국민임대 B0블록')).toHaveTextContent('기존 연결 이관 · 확인 전')
  expect(head('효자5국민임대 B1블록')).toHaveTextContent('→ 전주효자 휴먼시아6단지')
  expect(head('효자5국민임대 B1블록')).not.toHaveTextContent('관리자 확인')
  expect(head('효자5국민임대 B1블록')).not.toHaveTextContent('확인 전')
  expect(screen.getByRole('button', { name: '효자5국민임대 B2블록 연결 맞음' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '효자5국민임대 B0블록 연결 맞음' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '효자5국민임대 B1블록 연결 맞음' })).not.toBeInTheDocument()
})

it('단지에 이어지지 않은 공고 단지는 미연결로 보이고 단지 바꾸기만 둔다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...structuredClone(workspace), announcementComplexes: [{ ...auto, housingComplexId: null, housingComplexName: null, linkMethod: null }] })
  await setup()
  expect(screen.getByText('효자5국민임대 B2블록').closest('tr')).toHaveTextContent('→ 미연결')
  expect(screen.queryByRole('button', { name: '효자5국민임대 B2블록 연결 맞음' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '효자5국민임대 B2블록 단지 바꾸기' })).toBeEnabled()
})

it('연결 맞음은 지금 단지로 관리자 연결을 저장하고 확인창 없이 공급정보를 새로 받는다', async () => {
  const onChanged = await setup()
  fireEvent.click(screen.getByRole('button', { name: '효자5국민임대 B2블록 연결 맞음' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  await waitFor(() => expect(linkAnnouncementComplex).toHaveBeenCalledWith('131', 239, { snapshotToken: 'before', housingComplexId: 7 }))
  expect(await screen.findByText("'효자5국민임대 B2블록'의 연결을 확인했습니다.")).toBeInTheDocument()
  expect(onChanged).toHaveBeenCalled()
})

it('단지를 바꾸면 주택형도 옮긴다고 확인받고 저장한 뒤 공급정보 표를 새 단지로 갱신한다', async () => {
  await setup()
  fireEvent.click(screen.getByRole('button', { name: '효자5국민임대 B2블록 단지 바꾸기' }))
  const picker = screen.getByRole('group', { name: '효자5국민임대 B2블록 연결 단지 찾기' })
  fireEvent.click(await within(picker).findByRole('button', { name: '선택: 전주효자 휴먼시아5단지' }))
  const dialog = screen.getByRole('dialog', { name: "'효자5국민임대 B2블록'을(를) '전주효자 휴먼시아5단지'에 연결할까요?" })
  expect(dialog).toHaveTextContent('주택형 1개도 새 단지의 같은 전용면적 주택형으로 옮깁니다')
  expect(linkAnnouncementComplex).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '연결' }))
  await waitFor(() => expect(linkAnnouncementComplex).toHaveBeenCalledWith('131', 239, { snapshotToken: 'before', housingComplexId: 9 }))
  await waitFor(() => expect(screen.getByRole('table', { name: '공급정보 표' })).toHaveTextContent('전주효자 휴먼시아5단지'))
  expect(screen.queryByRole('group', { name: '효자5국민임대 B2블록 연결 단지 찾기' })).not.toBeInTheDocument()
})

it('확인창에서 취소하면 저장하지 않는다', async () => {
  await setup()
  fireEvent.click(screen.getByRole('button', { name: '효자5국민임대 B2블록 단지 바꾸기' }))
  fireEvent.click(await within(screen.getByRole('group', { name: '효자5국민임대 B2블록 연결 단지 찾기' })).findByRole('button', { name: '선택: 전주효자 휴먼시아5단지' }))
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '취소' }))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(linkAnnouncementComplex).not.toHaveBeenCalled()
})

it('편집 중인 공급정보가 있으면 연결을 바꾸지 못하게 한다', async () => {
  await setup()
  fireEvent.click(screen.getByRole('button', { name: '직접 추가' }))
  expect(screen.getByRole('button', { name: '효자5국민임대 B2블록 단지 바꾸기' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '효자5국민임대 B2블록 연결 맞음' })).toBeDisabled()
  expect(screen.getByText('편집 중인 공급정보를 저장하거나 취소한 뒤 연결을 바꿀 수 있습니다.')).toBeInTheDocument()
})

it('그사이 공급정보가 바뀌었으면 다시 불러오라고 알린다', async () => {
  vi.mocked(linkAnnouncementComplex).mockRejectedValue(new ManagementError('공급정보가 바뀌었습니다.', 409, {}, 'ADMIN_DATA_STALE'))
  await setup()
  fireEvent.click(screen.getByRole('button', { name: '효자5국민임대 B2블록 연결 맞음' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('그사이 공급정보가 바뀌었습니다. 공급정보를 다시 불러온 뒤 연결하세요.')
})

it('여러 단지에 이은 공고 단지는 미연결로 세지 않고, 여러 단지를 골라 이름 순서로 함께 저장한다', async () => {
  const together = [{ id: 7, name: '전주효자 휴먼시아6단지' }, { id: 9, name: '전주효자 휴먼시아5단지' }]
  const district: AnnouncementComplex = { ...auto, linkMethod: 'ADMIN', housingComplexId: null, housingComplexName: null, housingComplexes: together }
  vi.mocked(linkAnnouncementComplex).mockResolvedValue({ ...structuredClone(workspace),
    sheet: { ...workspace.sheet, housingTypes: [{ ...type, housingComplexId: null, housingComplexName: null, housingTypeId: null }] }, announcementComplexes: [district] })
  await setup()
  fireEvent.click(screen.getByRole('button', { name: '효자5국민임대 B2블록 단지 바꾸기' }))
  const picker = screen.getByRole('group', { name: '효자5국민임대 B2블록 연결 단지 찾기' })
  fireEvent.click(within(picker).getByRole('button', { name: '여러 단지에 연결' }))
  fireEvent.click(await within(picker).findByRole('button', { name: '선택: 전주효자 휴먼시아5단지' }))
  fireEvent.click(within(picker).getByRole('button', { name: '단지 2곳에 연결' }))
  const dialog = screen.getByRole('dialog', { name: "'효자5국민임대 B2블록'을(를) '전주효자 휴먼시아5단지 외 1곳'에 연결할까요?" })
  expect(dialog).toHaveTextContent('모집수와 금액은 단지마다 나누지 않고')
  fireEvent.click(within(dialog).getByRole('button', { name: '연결' }))

  await waitFor(() => expect(linkAnnouncementComplex).toHaveBeenCalledWith('131', 239, { snapshotToken: 'before', housingComplexIds: [9, 7] }))
  expect(await screen.findByText('→ 전주효자 휴먼시아5단지 외 1곳', { exact: false })).toBeInTheDocument()
  expect(screen.queryByText(/등록 단지와 연결하지 않은 공고 단지/)).not.toBeInTheDocument()
  expect(screen.getByRole('table', { name: '공급정보 표' })).not.toHaveTextContent('주택형 연결')
})

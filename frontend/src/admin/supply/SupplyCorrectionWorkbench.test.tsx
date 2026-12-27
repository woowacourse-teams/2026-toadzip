import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { rememberApply } from './supplyApplyRecovery'
import { ManagementError } from '../management/api'
import { SupplyCorrectionWorkbench } from './SupplyCorrectionWorkbench'
import { applySupply, loadSupplyWorkspace, previewSupply, type SupplyPreview, type SupplyWorkspace } from './supplyCorrectionApi'
import { housingType, sampleSheet } from './fixtures/sheet'
import { updateHousingType } from './sheetEdits'
import { toSheetInput } from './supplySheet'

vi.mock('./SupplyReviewPanel', () => ({ SupplyReviewPanel: ({ evidence, pending }: { evidence: { note: string } | null; pending: string[] }) =>
  <div data-testid="review-panel">{evidence?.note}<output aria-label="검토할 바뀐 항목">{pending.join(',')}</output></div> }))
vi.mock('./supplyCorrectionApi', async original => ({ ...await original<typeof import('./supplyCorrectionApi')>(), loadSupplyWorkspace: vi.fn(), previewSupply: vi.fn(), applySupply: vi.fn() }))

const workspace: SupplyWorkspace = { snapshotToken: 'before', supplyConfirmed: true, version: 1, sheet: sampleSheet(), announcementComplexes: [], applicationTypeNames: [], warnings: [] }
const renamed = updateHousingType(sampleSheet(), 'row:1', { name: '46A(신혼)' })
const preview: SupplyPreview = { confirmationToken: 'confirmed', before: sampleSheet(), after: renamed, warnings: ['연결 상태 확인 필요'] }
beforeEach(() => {
  vi.resetAllMocks()
  sessionStorage.clear()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(workspace))
  vi.mocked(previewSupply).mockResolvedValue(structuredClone(preview))
  vi.mocked(applySupply).mockResolvedValue({ changeId: 3, alreadyApplied: false, workspace: { ...workspace, snapshotToken: 'after', version: 2, sheet: renamed } })
})
afterEach(() => vi.restoreAllMocks())
async function setup(edit = true) {
  const onChanged = vi.fn()
  render(<MemoryRouter><SupplyCorrectionWorkbench id="21" sourceUrl="https://example.com/notice.pdf" onChanged={onChanged} onBusyChange={vi.fn()} onDirtyChange={vi.fn()} /></MemoryRouter>)
  await screen.findByRole('table', { name: '공급정보 표' })
  if (edit) fireEvent.click(screen.getByRole('button', { name: '두꺼비 단지 46A 편집' }))
  return onChanged
}
/** 확인 창에서 이름이 name인 버튼을 누른다. */
function answer(name: string) { fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name })) }
function save(reason = '공식 공고의 신혼 표기 확인') {
  fireEvent.change(screen.getByLabelText('보정 이유'), { target: { value: reason } })
  fireEvent.click(screen.getByRole('button', { name: '공급정보 저장' }))
}
function editAndSave() {
  fireEvent.change(screen.getByLabelText('이 공고의 주택형 표기'), { target: { value: '46A(신혼)' } })
  save()
}

it('주택형별 표를 먼저 보여 주고 필요한 주택형만 펼치며, LH·GH 원천 참고는 두지 않는다', async () => {
  await setup(false)
  const table = screen.getByRole('table', { name: '공급정보 표' })
  // 공고 단지가 없는 응답이면 주택형은 '단지 미지정' 묶음 아래에 모두 보인다.
  expect(within(table).getAllByRole('row').slice(1).map(row => row.textContent)).toEqual([
    expect.stringContaining('단지 미지정'), expect.stringContaining('46A두꺼비 단지10'), expect.stringContaining('59B두꺼비 단지7')])
  expect(screen.queryByLabelText('이 공고의 주택형 표기')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'PDF로 채우기' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '직접 추가' })).toBeEnabled()
  expect(screen.queryByText(/LH·GH 원천 참고/)).not.toBeInTheDocument()
  expect(screen.queryByRole('table', { name: 'LH·GH 원천 참고 표' })).not.toBeInTheDocument()
  expect(screen.getByText('아직 변경한 공급정보가 없습니다.')).toBeVisible()
})

it('고친 공급표를 서버가 확인한 뒤 같은 입력과 확인 토큰으로 한 번 저장하고, 바뀐 주택형을 검토 대상으로 넘긴다', async () => {
  const changed = await setup()
  editAndSave()
  await screen.findByText('공급정보를 저장했습니다.')
  expect(changed).toHaveBeenCalledOnce()
  const input = vi.mocked(previewSupply).mock.calls[0][1]
  expect(input).toMatchObject({ snapshotToken: 'before', reason: '공식 공고의 신혼 표기 확인', sourceUrl: 'https://example.com/notice.pdf', sourcePage: null })
  // 손대지 않은 공급대상·수량·임대조건도 함께 보낸다. 빠진 것은 서버가 지우기 때문이다.
  expect(input.sheet).toEqual(toSheetInput(renamed))
  expect(applySupply).toHaveBeenCalledExactlyOnceWith('21', input, 'confirmed')
  expect(screen.getByLabelText('검토할 바뀐 항목')).toHaveTextContent('row:1')
  expect(screen.getByText('저장 후 확인할 항목 1개')).toBeInTheDocument()
})

it('저장된 주택형을 지우면 확인을 받고, 그 칸이 든 수량·임대조건을 정리한 공급표를 보낸다', async () => {
  await setup(false)
  fireEvent.click(screen.getByRole('button', { name: '두꺼비 단지 59B 지우기' }))
  answer('취소')
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(screen.getByRole('table', { name: '공급정보 표' })).toHaveTextContent('59B')
  fireEvent.click(screen.getByRole('button', { name: '두꺼비 단지 59B 지우기' }))
  expect(screen.getByRole('dialog', { name: "'59B'을(를) 공급표에서 지울까요?" })).toHaveTextContent('저장하면 되돌릴 수 없고')
  answer('지우기')
  await waitFor(() => expect(screen.getByRole('table', { name: '공급정보 표' })).not.toHaveTextContent('59B'))
  save('중복 주택형 정리')
  await waitFor(() => expect(previewSupply).toHaveBeenCalled())
  const sheet = vi.mocked(previewSupply).mock.calls[0][1].sheet
  expect(sheet.housingTypes.map(type => type.key)).toEqual(['row:1'])
  expect(sheet.cells.map(cell => cell.key)).toEqual(['cell:1', 'cell:2'])
  expect(sheet.quotas).toEqual([{ kind: 'WINNER', count: 10, members: ['cell:1', 'cell:2'] }, { kind: 'RESERVE', count: 5, members: ['cell:1'] },
    { kind: 'RESERVE', count: 8, members: ['cell:2'] }])
  expect(sheet.leaseTerms.map(lease => lease.members)).toEqual([['cell:1', 'cell:2']])
})

it('공급정보가 없는 공고에 첫 주택형과 공급대상을 직접 만들어 새 키로 보낸다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } })
  await setup(false)
  expect(screen.getByText('등록된 공급정보가 없습니다.')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '직접 추가' }))
  fireEvent.change(screen.getByLabelText('공고의 단지명'), { target: { value: '첫 단지' } })
  fireEvent.change(screen.getByLabelText('이 공고의 주택형 표기'), { target: { value: '46A' } })
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  // 이름 없는 공급대상은 저장하지 않는다.
  expect(screen.getByRole('button', { name: '공급정보 저장' })).toBeDisabled()
  fireEvent.change(screen.getByLabelText('공급대상 1 이름'), { target: { value: '일반' } })
  fireEvent.change(screen.getByLabelText('공급대상 1 모집 수'), { target: { value: '12' } })
  fireEvent.change(screen.getByLabelText('공급대상 1 보증금 (원)'), { target: { value: '9007199254740993' } })
  save('공식 공고의 첫 주택형')
  await waitFor(() => expect(applySupply).toHaveBeenCalledOnce())
  const sheet = vi.mocked(applySupply).mock.calls[0][1].sheet
  expect(sheet.housingTypes).toEqual([expect.objectContaining({ key: expect.stringMatching(/^new:/), id: null, complexName: '첫 단지', name: '46A' })])
  expect(sheet.targets).toEqual([expect.objectContaining({ key: expect.stringMatching(/^new:/), label: '일반' })])
  expect(sheet.quotas).toEqual([{ kind: 'WINNER', count: 12, members: [sheet.cells[0].key] }])
  expect(sheet.leaseTerms).toEqual([{ rentalDeposit: '9007199254740993', monthlyRent: null, convertedDeposit: null, members: [sheet.cells[0].key] }])
})

it('검증 오류에서는 저장하지 않고 입력을 보존한다', async () => {
  vi.mocked(previewSupply).mockRejectedValue(new Error('잘못된 주택형 소속'))
  await setup(); editAndSave()
  expect(await screen.findByRole('alert')).toHaveTextContent('잘못된 주택형 소속')
  expect(applySupply).not.toHaveBeenCalled()
  expect(screen.getByLabelText('이 공고의 주택형 표기')).toHaveValue('46A(신혼)')
})

it('동시 수정은 최신값을 가져와 겹친 항목만 고르게 하고 나머지는 최신값으로 맞춘다', async () => {
  vi.mocked(applySupply).mockRejectedValue(new ManagementError('원천이 변경됨', 409, {}, 'ADMIN_DATA_STALE'))
  await setup(); editAndSave()
  expect(await screen.findByRole('alert')).toHaveTextContent('저장하는 사이 등록값이나 원천이 바뀌어 저장하지 않았습니다.')
  expect(screen.getAllByRole('alert')).toHaveLength(1)
  expect(screen.queryByText('원천이 변경됨')).not.toBeInTheDocument()
  const latest = updateHousingType(sampleSheet(), 'row:1', { name: '다른 관리자 형명', supplyPnu: '1111' })
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, snapshotToken: 'latest', sheet: latest })
  fireEvent.click(screen.getByRole('button', { name: '입력을 유지하고 최신값 비교' }))
  await screen.findByText('겹치는 변경을 선택하세요')
  expect(screen.getByText('현재 저장값: 다른 관리자 형명 / 내 입력: 46A(신혼)')).toBeVisible()
  expect(screen.getByRole('button', { name: '공급정보 저장' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: '내 입력 사용' }))
  expect(screen.getByLabelText('이 공고의 주택형 표기')).toHaveValue('46A(신혼)')
  expect(screen.getByLabelText('공급 PNU')).toHaveValue('1111')
  save()
  await waitFor(() => expect(previewSupply).toHaveBeenCalledTimes(2))
  expect(vi.mocked(previewSupply).mock.calls[1][1].snapshotToken).toBe('latest')
})

it('다시 조회해도 풀리지 않는 409는 서버가 알려 준 이유를 그대로 보여 주고 최신값 비교를 권하지 않는다', async () => {
  vi.mocked(previewSupply).mockRejectedValue(new ManagementError('연결 변경할 단지에 접수 일정이 있습니다. 일정 적용 단지를 먼저 수정하세요.', 409, {}, 'ADMIN_DATA_CONFLICT'))
  await setup(); editAndSave()
  expect(await screen.findByRole('alert')).toHaveTextContent('연결 변경할 단지에 접수 일정이 있습니다.')
  expect(screen.queryByRole('button', { name: '입력을 유지하고 최신값 비교' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '공급정보 저장' })).toBeEnabled()
  expect(applySupply).not.toHaveBeenCalled()
})

it('응답 유실은 입력을 잠그고 동일한 작업 ID로 재확인한다', async () => {
  vi.mocked(applySupply).mockRejectedValueOnce(new TypeError('network'))
  await setup(); editAndSave()
  fireEvent.click(await screen.findByRole('button', { name: '같은 작업으로 적용 결과 확인' }))
  await screen.findByText('공급정보를 저장했습니다.')
  expect(vi.mocked(applySupply).mock.calls[0]).toEqual(vi.mocked(applySupply).mock.calls[1])
})

it('새로고침해도 응답 유실 작업을 복원하고 새 작업을 만들지 않는다', async () => {
  const input = { operationId: 'pending-id', snapshotToken: 'before', reason: '근거 확인', sourceUrl: 'https://example.com/notice.pdf', sourcePage: null, sheet: toSheetInput(renamed) }
  rememberApply('21', { input, result: preview })
  await setup(false)
  fireEvent.click(screen.getByRole('button', { name: '같은 작업으로 적용 결과 확인' }))
  await screen.findByText('공급정보를 저장했습니다.')
  expect(previewSupply).not.toHaveBeenCalled()
  expect(applySupply).toHaveBeenCalledWith('21', input, 'confirmed')
  expect(sessionStorage.getItem('admin:pending-supply-apply:21')).toBeNull()
})

it('이전 공급행 형식으로 남은 적용 대기 기록은 버리고 편집을 잠그지 않는다', async () => {
  sessionStorage.setItem('admin:pending-supply-apply:21', JSON.stringify({ input: { operationId: 'old', snapshotToken: 'before', reason: '근거', sourceUrl: 'https://example.com',
    sourcePage: null, rows: [{ key: 'row:1' }] }, result: { confirmationToken: 'old', before: [], after: [], warnings: [] } }))
  await setup(false)
  expect(screen.queryByRole('button', { name: '같은 작업으로 적용 결과 확인' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '직접 추가' })).toBeEnabled()
  expect(sessionStorage.getItem('admin:pending-supply-apply:21')).toBeNull()
})

it('공급대상 분류가 생기기 전에 남은 적용 대기 기록도 버려, 분류 없는 요청을 같은 작업으로 다시 보내지 않는다', async () => {
  const sheet = toSheetInput(renamed)
  const targets = sheet.targets.map(target => { const copy: Record<string, unknown> = { ...target }; delete copy.groups; return copy })
  const input = { operationId: 'pending-id', snapshotToken: 'before', reason: '근거 확인', sourceUrl: 'https://example.com/notice.pdf', sourcePage: null, sheet: { ...sheet, targets } }
  sessionStorage.setItem('admin:pending-supply-apply:21', JSON.stringify({ input, result: preview }))
  await setup(false)
  expect(screen.queryByRole('button', { name: '같은 작업으로 적용 결과 확인' })).not.toBeInTheDocument()
  expect(sessionStorage.getItem('admin:pending-supply-apply:21')).toBeNull()
})

it('공고 단지마다 묶어 그 아래에 주택형을 두고, 어느 공고 단지에도 속하지 않는 주택형은 마지막 단지 미지정에 둔다', async () => {
  const sheet = updateHousingType(sampleSheet(), 'row:2', { announcementComplexId: 99, complexName: '없는 단지' })
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet, announcementComplexes: [{ id: 5, name: '두꺼비 국민임대', roadAddress: null, housingComplexId: 11,
    housingComplexName: '두꺼비 단지', linkMethod: 'ADMIN', rowCount: 1 }] })
  await setup(false)
  const rows = within(screen.getByRole('table', { name: '공급정보 표' })).getAllByRole('row').slice(1).map(row => row.textContent)
  expect(rows).toEqual([expect.stringContaining('두꺼비 국민임대'), expect.stringContaining('46A'), expect.stringContaining('단지 미지정'), expect.stringContaining('59B두꺼비 단지')])
})

const emptyComplex = { id: 6, name: '음성금석 국민임대주택', roadAddress: null, housingComplexId: 12, housingComplexName: '음성금석아파트', linkMethod: 'ADMIN' as const, rowCount: 0 }
const withEmpty: SupplyWorkspace = { ...workspace,
  announcementComplexes: [{ ...emptyComplex, id: 5, name: '두꺼비', housingComplexId: 11, housingComplexName: '두꺼비 단지', rowCount: 2 }, emptyComplex] }

it('주택목록으로 저장한 공고 단지는 건물 수와 집 수를 보이고, 미연결이나 임대조건 없음으로 알리지 않는다', async () => {
  const [type] = workspace.sheet.housingTypes, cells = workspace.sheet.cells.filter(cell => cell.housingType === type.key)
  const sheet = { ...workspace.sheet, cells, housingTypes: [{ ...type, name: '주택군', complexName: '수원시', announcementComplexId: 5, housingComplexId: null, housingComplexName: null, housingTypeId: null }],
    quotas: [{ key: 'quota:1', id: 1, kind: 'RESERVE' as const, count: 66, adminModified: false, members: cells.map(cell => cell.key) }], leaseTerms: [] }
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet, announcementComplexes: [{ ...emptyComplex, id: 5, name: '수원시', housingComplexId: null,
    housingComplexName: null, linkMethod: null, rowCount: 1, buildingCount: 36, homeCount: 63 }] })
  await setup(false)
  const table = within(screen.getByRole('table', { name: '공급정보 표' }))
  expect(table.getByText(/건물 36곳 · 집 63채/)).toBeVisible()
  expect(table.queryByText('주소 미확인')).not.toBeInTheDocument()
  expect(table.getByRole('rowheader', { name: '주택군' }).closest('tr')).toHaveTextContent('예비 66집마다 다름')
  expect(table.getByRole('link', { name: '주택목록에서 수정' })).toHaveAttribute('href', '/admin/announcements/21?section=homes')
  expect(table.queryByText('미연결')).not.toBeInTheDocument()
  expect(table.queryByRole('button')).not.toBeInTheDocument()
  expect(screen.queryByText(/^확인할 곳:/)).not.toBeInTheDocument()
})

it('등록 단지와 연결하지 않은 공고 단지와 확인할 항목이 있는 주택형을 표 위에 모아 알리고, 표에서는 표시를 붙인다', async () => {
  const sheet = { ...workspace.sheet, housingTypes: [...workspace.sheet.housingTypes, housingType({ key: 'row:9', name: '84C', displayOrder: 9 })] }
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet,
    announcementComplexes: [{ ...emptyComplex, id: 5, name: '두꺼비', housingComplexId: null, housingComplexName: null, linkMethod: null, rowCount: 3 },
      { ...emptyComplex, id: 7, name: '자동 연결 단지', linkMethod: 'AUTO' as const }] })
  await setup(false)
  expect(screen.getByText(/^확인할 곳:/)).toHaveTextContent('확인할 곳: 주택형이 없는 공고 단지 1곳 · 등록 단지와 연결하지 않은 공고 단지 1곳 · 연결을 확인하지 않은 공고 단지 1곳 · 확인할 항목이 있는 주택형 1개. 아래 표에서 표시가 붙은 곳을 확인하세요.')
  const table = screen.getByRole('table', { name: '공급정보 표' })
  expect(within(table).getByText('미연결')).toBeVisible()
  // 확인할 항목은 항목마다 따로 표시하고, 문제가 없는 행은 '—'로 둔다.
  const flagged = within(table).getByRole('rowheader', { name: '84C' }).closest('tr')!
  expect(within(flagged).getByText('주택형 연결')).toBeVisible()
  expect(within(flagged).getByText('공급대상 없음')).toBeVisible()
  expect(within(table).getByRole('rowheader', { name: '46A' }).closest('tr')).toHaveTextContent('—')
})

it('주택형이 없는 공고 단지는 묶음 아래와 표 위쪽에 경고하고, 비어 있는 단지가 없으면 경고하지 않는다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(withEmpty)
  await setup(false)
  expect(screen.getByText(/주택형이 없는 공고 단지 1곳/)).toBeVisible()
  const table = screen.getByRole('table', { name: '공급정보 표' })
  // 경고는 주택형이 없는 단지의 머리 행 바로 아래 한 줄뿐이다.
  const rows = within(table).getAllByRole('row').map(row => row.textContent ?? '')
  const warned = rows.flatMap((text, index) => text.includes('공급표에 이 단지의 주택형이 없습니다') ? [index] : [])
  expect(warned).toHaveLength(1)
  expect(rows[warned[0]]).toBe('공급표에 이 단지의 주택형이 없습니다. 다른 단지에 잘못 붙은 행이 있으면 그 행의 ‘편집’에서 단지를 고치고, 이 공고에서 모집하지 않는 단지면 그대로 두세요.')
  expect(rows[warned[0] - 1]).toContain('음성금석 국민임대주택')
  cleanup()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, announcementComplexes: [{ ...emptyComplex, id: 5, rowCount: 2 }] })
  await setup(false)
  expect(screen.queryByText(/주택형이 없는 공고 단지/)).not.toBeInTheDocument()
  expect(screen.getByRole('table', { name: '공급정보 표' })).not.toHaveTextContent('공급표에 이 단지의 주택형이 없습니다')
})

/** 공고문으로 확인한 공급표가 아직 없는 공고. 표가 비어 있다. */
const unconfirmed: SupplyWorkspace = { ...workspace, snapshotToken: 'unconfirmed', supplyConfirmed: false, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } }

it('공급표가 확정된 공고에는 확인 전 안내를 보이지 않고, 확인 전 공고에는 사용자 화면에 공급정보가 보이지 않는다고 알린다', async () => {
  await setup(false)
  expect(screen.queryByRole('region', { name: '공고문 확인 전 공급정보' })).not.toBeInTheDocument()
  cleanup()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(unconfirmed))
  await setup(false)
  const notice = await screen.findByRole('region', { name: '공고문 확인 전 공급정보' })
  expect(notice).toHaveTextContent('아직 공고문으로 확인한 공급표가 없습니다. 사용자 화면에는 공급정보가 보이지 않습니다. 위 ‘PDF로 보정’으로 공급표를 만들거나 직접 추가해 저장하면 공급표가 확정됩니다.')
  // 기관이 보낸 공급정보로 공급표를 시작하는 길은 없다.
  expect(within(notice).queryByRole('button')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /기관 제공 정보/ })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '직접 추가' })).toBeEnabled()
})

it('매입임대 공고의 빈 공급표는 PDF 보정이 아니라 주택목록 탭으로 안내한다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(unconfirmed))
  render(<MemoryRouter><SupplyCorrectionWorkbench id="21" sourceUrl="" homeList onChanged={vi.fn()} onBusyChange={vi.fn()} onDirtyChange={vi.fn()} /></MemoryRouter>)
  expect(await screen.findByRole('region', { name: '공고문 확인 전 공급정보' })).toHaveTextContent('‘주택목록’ 탭에서 엑셀을 확인해 저장하면 공급표가 만들어집니다.')
  expect(screen.queryByText(/PDF로 보정/)).not.toBeInTheDocument()
})

it('확인할 곳의 각 항목을 누르면 표에서 그 종류의 첫 위치로 초점이 간다', async () => {
  const sheet = { ...workspace.sheet, housingTypes: [...workspace.sheet.housingTypes, housingType({ key: 'row:9', name: '84C', displayOrder: 9 })] }
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet,
    announcementComplexes: [{ ...emptyComplex, id: 5, name: '두꺼비', housingComplexId: null, housingComplexName: null, linkMethod: null, rowCount: 3 },
      { ...emptyComplex, id: 7, name: '자동 연결 단지', linkMethod: 'AUTO' as const }] })
  await setup(false)
  fireEvent.click(screen.getByRole('button', { name: '주택형이 없는 공고 단지 1곳' }))
  expect(screen.getByText('자동 연결 단지').closest('th')).toHaveFocus()
  fireEvent.click(screen.getByRole('button', { name: '등록 단지와 연결하지 않은 공고 단지 1곳' }))
  expect(screen.getByRole('button', { name: '두꺼비 단지 바꾸기' }).closest('th')).toHaveFocus()
  fireEvent.click(screen.getByRole('button', { name: '확인할 항목이 있는 주택형 1개' }))
  expect(screen.getByRole('rowheader', { name: '84C' })).toHaveFocus()
})

it('모집수를 알 수 없는 주택형은 확인할 항목 칸에 모집수 미확인을 적되 확인할 곳 수에는 넣지 않는다', async () => {
  const sheet = { ...workspace.sheet, quotas: workspace.sheet.quotas.filter(quota => quota.key !== 'quota:3') }
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet })
  await setup(false)
  const table = screen.getByRole('table', { name: '공급정보 표' })
  const unknown = within(table).getByRole('rowheader', { name: /^59B/ }).closest('tr')!
  expect(unknown).toHaveTextContent('모집수 미확인')
  expect(within(unknown).getByText('모집수 미확인')).not.toHaveClass(/gaps/)
  expect(within(table).getByRole('rowheader', { name: /^46A/ }).closest('tr')).toHaveTextContent('—')
  expect(screen.queryByText(/^확인할 곳:/)).not.toBeInTheDocument()
})

it('주택형 위·아래 이동은 같은 공고 단지 묶음 안에서만 하고, 묶음의 첫 행 위로·끝 행 아래로는 막는다', async () => {
  const types = [housingType({ key: 'row:1', name: 'A' }), housingType({ key: 'row:2', name: 'B', announcementComplexId: 6, displayOrder: 1 }), housingType({ key: 'row:3', name: 'C', displayOrder: 2 })]
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, sheet: { ...sampleSheet(), housingTypes: types, cells: [], quotas: [], leaseTerms: [] },
    announcementComplexes: [{ ...emptyComplex, id: 5, name: '두꺼비', housingComplexId: 11, rowCount: 2 }, { ...emptyComplex, id: 6, name: '둘째', rowCount: 1 }] })
  await setup(false)
  fireEvent.click(screen.getByRole('button', { name: '두꺼비 단지 A 편집' }))
  expect(screen.getByRole('button', { name: '위로' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: '아래로' }))
  // 옮긴 A가 묶음의 끝 행이 되어 아래로는 막힌다.
  expect(screen.getByRole('button', { name: '아래로' })).toBeDisabled()
  save('순서 조정')
  await waitFor(() => expect(previewSupply).toHaveBeenCalled())
  const saved = vi.mocked(previewSupply).mock.calls[0][1].sheet.housingTypes
  // 두꺼비 묶음의 A·C만 자리를 바꾸고 다른 묶음의 B는 그대로 있다.
  expect(saved.map(type => [type.key, type.displayOrder]).sort((a, b) => Number(a[1]) - Number(b[1]))).toEqual([['row:3', 0], ['row:2', 1], ['row:1', 2]])
})

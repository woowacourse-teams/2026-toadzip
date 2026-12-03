import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { rememberApply } from './supplyApplyRecovery'
import { ManagementError } from '../management/api'
import { SupplyCorrectionWorkbench } from './SupplyCorrectionWorkbench'
import { applySupply, loadSupplyWorkspace, previewSupply, startSupplyFromAgency, type SupplyPreview, type SupplyWorkspace } from './supplyCorrectionApi'
import { housingType, sampleSheet } from './fixtures/sheet'
import { updateHousingType } from './sheetEdits'
import { toSheetInput } from './supplySheet'

vi.mock('./SupplyReviewPanel', () => ({ SupplyReviewPanel: ({ evidence, pending }: { evidence: { note: string } | null; pending: string[] }) =>
  <div data-testid="review-panel">{evidence?.note}<output aria-label="검토할 바뀐 항목">{pending.join(',')}</output></div> }))
vi.mock('./supplyCorrectionApi', async original => ({ ...await original<typeof import('./supplyCorrectionApi')>(), loadSupplyWorkspace: vi.fn(), previewSupply: vi.fn(), applySupply: vi.fn(), startSupplyFromAgency: vi.fn() }))

const workspace: SupplyWorkspace = { snapshotToken: 'before', stagingToken: null, supplyConfirmed: true, version: 1, sheet: sampleSheet(), announcementComplexes: [], applicationTypeNames: [],
  sourceReference: [{ complexLabel: '두꺼비', typeName: '46', exclusiveArea: 46.5, householdCount: 10 }], warnings: [] }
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

it('주택형별 표를 먼저 보여 주고 필요한 주택형만 펼치며, LH·GH 원천은 접힌 참고로만 둔다', async () => {
  await setup(false)
  const table = screen.getByRole('table', { name: '공급정보 표' })
  // 공고 단지가 없는 응답이면 주택형은 '단지 미지정' 묶음 아래에 모두 보인다.
  expect(within(table).getAllByRole('row').slice(1).map(row => row.textContent)).toEqual([
    expect.stringContaining('단지 미지정'), expect.stringContaining('46A두꺼비 단지10'), expect.stringContaining('59B두꺼비 단지7')])
  expect(screen.queryByLabelText('이 공고의 주택형 표기')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'PDF로 채우기' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '직접 추가' })).toBeEnabled()
  const reference = screen.getByText('LH·GH 원천 참고 1개').closest('details')!
  expect(reference).not.toHaveAttribute('open')
  expect(within(reference).getByRole('table', { name: 'LH·GH 원천 참고 표' })).toHaveTextContent('두꺼비4646.510')
  expect(reference).toHaveTextContent('원천 합계 10세대 · 공급표 합계 17세대')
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
const withEmpty = (source: SupplyWorkspace['sourceReference']): SupplyWorkspace => ({ ...workspace, sourceReference: source,
  announcementComplexes: [{ ...emptyComplex, id: 5, name: '두꺼비', housingComplexId: 11, housingComplexName: '두꺼비 단지', rowCount: 2 }, emptyComplex] })

it('주택형이 없는 공고 단지는 묶음 아래와 탭 위쪽에 경고하고, 원천 줄이 있으면 그 줄 수를 문구에 담는다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(withEmpty([{ complexLabel: '음성금석 국민임대주택', typeName: '33', exclusiveArea: 33, householdCount: 5 },
    { complexLabel: '음성금석 국민임대주택', typeName: '51', exclusiveArea: 51, householdCount: 5 }]))
  await setup(false)
  expect(screen.getByText(/주택형이 없는 공고 단지 1곳/)).toBeVisible()
  const table = screen.getByRole('table', { name: '공급정보 표' })
  expect(within(table).getAllByRole('row').map(row => row.textContent).filter(text => text?.includes('공급표에는'))).toEqual([
    expect.stringContaining('LH·GH 원천에는 이 단지 줄이 2개 있는데 공급표에는 이 단지의 주택형이 없습니다. 다른 단지에 잘못 붙은 행이 있으면 그 행의 ‘편집’에서 단지를 고치고')])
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

it('원천 줄이 없는 빈 공고 단지는 원천을 말하지 않고 같은 취지로 경고하며, 비어 있는 단지가 없으면 경고하지 않는다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(withEmpty([]))
  await setup(false)
  const table = screen.getByRole('table', { name: '공급정보 표' })
  expect(table).toHaveTextContent('공급표에 이 단지의 주택형이 없습니다. 다른 단지에 잘못 붙은 행이 있으면')
  expect(table).not.toHaveTextContent('LH·GH 원천에는')
  cleanup()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...workspace, announcementComplexes: [{ ...emptyComplex, id: 5, rowCount: 2 }] })
  await setup(false)
  expect(screen.queryByText(/주택형이 없는 공고 단지/)).not.toBeInTheDocument()
  expect(screen.getByRole('table', { name: '공급정보 표' })).not.toHaveTextContent('공급표에 이 단지의 주택형이 없습니다')
})

/** 공고문으로 확인한 공급표가 아직 없는 공고. 표는 비어 있고 기관이 보낸 공급정보로 시작할 수 있다. */
const agencyOnly: SupplyWorkspace = { ...workspace, snapshotToken: 'agency', stagingToken: 'staging', supplyConfirmed: false, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } }
const started: SupplyWorkspace = { ...workspace, snapshotToken: 'started', version: 2 }

it('공급표가 확정된 공고에는 확인 전 안내를 보이지 않고, 기관 공급정보가 없는 확인 전 공고에는 안내만 보인다', async () => {
  await setup(false)
  expect(screen.queryByRole('region', { name: '공고문 확인 전 공급정보' })).not.toBeInTheDocument()
  cleanup()
  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...agencyOnly, stagingToken: null })
  await setup(false)
  const notice = await screen.findByRole('region', { name: '공고문 확인 전 공급정보' })
  expect(notice).toHaveTextContent('아직 공고문으로 확인한 공급표가 없습니다.')
  expect(screen.queryByRole('button', { name: '기관 제공 정보로 공급표 시작' })).not.toBeInTheDocument()
})

it('확인 전 공고는 확인을 받은 뒤 작업실 두 토큰으로 기관 공급정보에서 공급표를 시작하고, 돌려받은 공급표를 보인다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(agencyOnly))
  vi.mocked(startSupplyFromAgency).mockResolvedValue(structuredClone(started))
  const changed = await setup(false)
  expect(screen.getByRole('region', { name: '공고문 확인 전 공급정보' })).toHaveTextContent('기관(LH·GH)이 보낸 공급정보를 ‘공고문 확인 전 정보’로 보여 줍니다')
  fireEvent.click(screen.getByRole('button', { name: '기관 제공 정보로 공급표 시작' }))
  expect(screen.getByRole('dialog', { name: '기관이 보낸 공급정보로 공급표를 만들고 확정할까요?' })).toHaveTextContent('‘공고문 확인 전 정보’ 표시가 사라집니다')
  answer('취소')
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(startSupplyFromAgency).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: '기관 제공 정보로 공급표 시작' }))
  answer('확정')
  await screen.findByText('기관 제공 정보로 공급표를 만들었습니다. 공고문과 다른 값이 있으면 아래 표에서 고치세요.')
  expect(startSupplyFromAgency).toHaveBeenCalledExactlyOnceWith('21', { snapshotToken: 'agency', stagingToken: 'staging' })
  expect(changed).toHaveBeenCalledOnce()
  expect(screen.getByRole('table', { name: '공급정보 표' })).toHaveTextContent('46A')
  expect(screen.queryByRole('region', { name: '공고문 확인 전 공급정보' })).not.toBeInTheDocument()
})

it('시작이 거절되면 운영자 문구로 알리고, 충돌(409)이면 최신 작업실을 다시 불러온다', async () => {
  vi.mocked(loadSupplyWorkspace).mockResolvedValue(structuredClone(agencyOnly))
  vi.mocked(startSupplyFromAgency).mockRejectedValueOnce(new ManagementError('공급정보가 바뀌었습니다. 최신 값을 다시 불러온 뒤 시작하세요.', 409, {}, 'ADMIN_DATA_STALE'))
    .mockRejectedValueOnce(new ManagementError('이미 공고 공급표가 있습니다. 공급정보 보정으로 고치세요.', 409, {}, 'ADMIN_DATA_CONFLICT'))
    .mockRejectedValueOnce(new ManagementError('준비 데이터가 없는 공고입니다. 공급정보를 직접 입력하세요.', 400))
  await setup(false)
  const start = () => { fireEvent.click(screen.getByRole('button', { name: '기관 제공 정보로 공급표 시작' })); answer('확정') }

  vi.mocked(loadSupplyWorkspace).mockResolvedValue({ ...structuredClone(agencyOnly), snapshotToken: 'agency-2', stagingToken: 'staging-2' })
  start()
  expect(await screen.findByRole('alert')).toHaveTextContent('보는 사이 공급정보가 바뀌었습니다. 최신 공급정보를 불러왔으니 확인한 뒤 다시 시작하세요.')
  expect(loadSupplyWorkspace).toHaveBeenCalledTimes(2)
  await waitFor(() => expect(screen.getByRole('button', { name: '기관 제공 정보로 공급표 시작' })).toBeEnabled())
  start()
  await waitFor(() => expect(startSupplyFromAgency).toHaveBeenLastCalledWith('21', { snapshotToken: 'agency-2', stagingToken: 'staging-2' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('이미 공급표가 있는 공고입니다. 최신 공급정보를 불러왔으니 아래 표에서 고치세요.')
  expect(loadSupplyWorkspace).toHaveBeenCalledTimes(3)

  await waitFor(() => expect(screen.getByRole('button', { name: '기관 제공 정보로 공급표 시작' })).toBeEnabled())
  start()
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('기관이 보낸 공급정보가 없어 시작할 수 없습니다. 공고문으로 맞추려면 위 ‘PDF로 보정’을 쓰거나 직접 추가하세요.'))
  expect(loadSupplyWorkspace).toHaveBeenCalledTimes(3)
  expect(screen.queryByText(/준비 데이터/)).not.toBeInTheDocument()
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

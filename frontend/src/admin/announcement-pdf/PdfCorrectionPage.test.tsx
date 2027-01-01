import { sampleSheet } from '../supply/fixtures/sheet'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, it, onTestFinished, vi } from 'vitest'
import { PdfCorrectionPage } from './PdfCorrectionPage'
import { savedSheet, scenario } from './fixtures/workspace'
import { draftBaseSheet } from './correctionDraftApi'
import fixtures from './fixtures/scenarios.json'
import type { JsonPreview, JsonUpdateInput } from '../announcement-json/api'
import { ManagementError } from '../management/api'
import type { SupplySheet } from '../supply/supplySheet'
const api = vi.hoisted(() => ({ loadJsonWorkspace: vi.fn(), previewJsonUpdate: vi.fn(), applyJsonUpdate: vi.fn() }))
vi.mock('../announcement-json/api', () => api)
const registration = vi.hoisted(() => ({ createHousingComplex: vi.fn() }))
vi.mock('../registration/api', async original => ({ ...await original<typeof import('../registration/api')>(), ...registration }))
const lookup = vi.hoisted(() => ({ lookupAddresses: vi.fn(async () => []) }))
vi.mock('./addressLookupApi', () => lookup)
const extractor = vi.hoisted(() => ({ extractAnnouncementPdf: vi.fn(), resumeExtraction: vi.fn(), loadLatestExtraction: vi.fn(), cancelExtraction: vi.fn(), pdfSha256: vi.fn() }))
vi.mock('./extractionApi', async original => ({ ...await original<typeof import('./extractionApi')>(), ...extractor }))
const draftApi = vi.hoisted(() => ({ loadCorrectionDraft: vi.fn(), saveCorrectionDraft: vi.fn(), deleteCorrectionDraft: vi.fn() }))
vi.mock('./correctionDraftApi', async original => ({ ...await original<typeof import('./correctionDraftApi')>(), ...draftApi }))
const eligibility = vi.hoisted(() => ({ loadEligibility: vi.fn(async () => null), createEligibilityDraft: vi.fn(() => new Promise(() => {})) }))
vi.mock('./eligibilityDraftApi', async original => ({ ...await original<typeof import('./eligibilityDraftApi')>(), ...eligibility }))
const matchingTypes = vi.hoisted(() => ({ getMatchingHousingTypes: vi.fn() }))
vi.mock('../ingest/supplyMatchingApi', () => matchingTypes)
const attachment = vi.hoisted(() => vi.fn(async () => new Blob()))
vi.mock('../../housing/announcementAttachments', () => ({ loadAnnouncementAttachment: attachment, attachmentErrorMessage: () => 'PDF 열기 실패' }))
vi.mock('../../public-housing/documents/PdfDocumentPreview', () => ({ default: ({ focus }: { focus: { page: number; query: string | string[]; nonce: number } | null }) => <p data-nonce={focus?.nonce}>PDF {focus?.page ?? 1}쪽 · 강조 {(Array.isArray(focus?.query) ? focus.query.join(' | ') : focus?.query) || '없음'}</p> }))
const management = vi.hoisted(() => ({ requestManagementApi: vi.fn() }))
vi.mock('../management/api', async original => ({ ...await original<typeof import('../management/api')>(), ...management,
  getManagementPage: async () => ({ items: [{ id: 7, name: '검색 단지', subtitle: '주소 확인' }] }),
  getManagementDetail: async () => ({ data: { name: '익산한스빌', rentalType: 'NATIONAL_RENTAL', address: { pnu: '1114010100100010000' } } }) }))
// 이 공고문을 이미 반영해 단지 3055에 연결된 공급표다. PDF 주택형 26A·26B가 지금 주택형과 짝지어진다.
const base = scenario('hansville', undefined, extracted => savedSheet(extracted, { id: 3055, name: '익산한스빌' })).workspace
const workspace = { ...base, detail: { ...base.detail, data: { ...base.detail.data, name: '익산한스빌 국민임대주택 예비입주자 자격완화 모집 공고(2026.10.08)', postedDate: '2026-10-08' }, attachments: [{ attachmentId: 68, fileName: '공고문.pdf', fileType: 'ANNOUNCEMENT', fileUrl: 'https://example.com/notice.pdf' }] } }
beforeEach(() => {
  vi.clearAllMocks()
  window.sessionStorage.clear()
  matchingTypes.getMatchingHousingTypes.mockImplementation(async (id: number) => fixtures.hansville.complexes.find(item => item.id === id)?.housingTypes ?? [])
  vi.stubGlobal('URL', class extends URL { static createObjectURL = () => 'blob:pdf'; static revokeObjectURL = vi.fn() })
  api.loadJsonWorkspace.mockResolvedValue(workspace)
  // 단지 찾기 응답이 없으면 화면은 관리자가 단지를 고르게 한다.
  management.requestManagementApi.mockResolvedValue(undefined)
  api.applyJsonUpdate.mockResolvedValue({ ...workspace, eligibility: { published: true, notices: [], error: null } })
  api.previewJsonUpdate.mockResolvedValue(previewResult())
  extracts(JSON.stringify(fixtures.hansville.extraction))
  extractor.loadLatestExtraction.mockResolvedValue(null)
  extractor.pdfSha256.mockResolvedValue(EMPTY_PDF_SHA256)
  draftApi.loadCorrectionDraft.mockResolvedValue(null)
  draftApi.saveCorrectionDraft.mockImplementation(async () => ({ revision: draftApi.saveCorrectionDraft.mock.calls.length, updatedAt: '2026-11-03T03:00:00Z' }))
  draftApi.deleteCorrectionDraft.mockResolvedValue(undefined)
})
/** 서버 미리보기 응답. 적용할 때 검증과 확인 토큰에 쓴다. */
function previewResult(more: Partial<JsonPreview> = {}): JsonPreview {
  return { confirmationToken: 'confirmed', fields: [], supply: null, schedules: [], attachments: [], housingTypes: [], housingTypeWarnings: [], warnings: [], ...more }
}
const emptySheet: SupplySheet = { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }
/** 보정 내용 적용을 눌러 서버 검증을 받고, 확인 창에서 실행을 눌러 저장한다. */
async function applyCorrection() {
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: /^(보정 확정|적용하고 공개)$/ }))
}
/** 빈 Blob(첨부 PDF 목)의 SHA-256 */
const EMPTY_PDF_SHA256 = 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855'
function savedResult(pdfSha256: string) {
  return { fileName: '지난 공고문.pdf', pdfSha256, createdAt: '2026-10-25T03:00:00Z',
    extraction: { json: JSON.stringify(fixtures.hansville.extraction), pages: [1, 2], totalPages: 3, warnings: [], usage: { promptTokens: 100, outputTokens: 50, thinkingTokens: null } } }
}
/** 서버 추출 API가 돌려줄 JSON을 정한다. 실제 모델은 부르지 않는다. */
function extracts(json: string) {
  extractor.extractAnnouncementPdf.mockResolvedValue({ json, pages: [1, 2], totalPages: 3, warnings: [], usage: { promptTokens: 100, outputTokens: 50, thinkingTokens: null } })
}
afterEach(() => vi.unstubAllGlobals())
function renderPage() {
  render(<MemoryRouter initialEntries={['/admin/announcements/29/pdf-correction?failureReturnTo=%2Fadmin%2Ffailures%3Fdomain%3Dannouncement&section=verification']}><Routes><Route path="/admin/announcements/:id/pdf-correction" element={<PdfCorrectionPage />} /></Routes></MemoryRouter>)
}
/** 테스트 화면은 좁은 화면처럼 한 패널만 보이므로 PDF 영역을 연다. */
function showPdf() {
  fireEvent.click(screen.getByRole('button', { name: 'PDF 보기' }))
}
async function startExtraction() {
  fireEvent.click(await screen.findByRole('button', { name: 'PDF에서 값 추출' }))
}
async function review(start = true) {
  if (start) await startExtraction()
  await waitFor(() => expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeEnabled(), { timeout: 3000 })
  fireEvent.click(screen.getByRole('button', { name: '추출 결과 검토하기' }))
  // 검토는 서버 단지 찾기를 받은 뒤에 열린다.
  await waitFor(() => expect(screen.queryByRole('button', { name: '추출 결과 검토하기' })).not.toBeInTheDocument())
}
async function open(text = JSON.stringify(fixtures.hansville.extraction)) {
  extracts(text)
  renderPage()
  await review()
  await screen.findByRole('heading', { name: '공급정보' })
}
/** 표의 주택형 칸에서 그 주택형(1부터)의 값 창을 연다. 이미 열려 있으면 그대로 둔다. */
function openTypeValues(row: number) {
  if (screen.queryByRole('region', { name: `주택형 ${row} 값` })) return
  const header = document.querySelector<HTMLElement>(`[data-review-id="row:${row - 1}"]`)!
  fireEvent.click(within(header).getByRole('button', { name: /주택형 값$/ }))
  fireEvent.click(screen.getByRole('button', { name: '검토표 보기' }))
}
/** 그 칸을 직접 입력으로 바꾼다. 주택형 값은 값 창을 먼저 열고, 지금 값과 같아 접혀 있으면 같은 값 칸을 펼친다. */
function manual(scope: string, label: string) {
  const name = `${scope} ${label} 반영 방법`
  const type = /^주택형 (\d+)$/.exec(scope)
  if (type) openTypeValues(Number(type[1]))
  if (!screen.queryByRole('group', { name })) for (const button of screen.getAllByRole('button', { name: /^같음·해당 없음 \d+개 보기$/ })) fireEvent.click(button)
  fireEvent.click(within(screen.getByRole('group', { name: `${scope} ${label} 반영 방법` })).getByRole('button', { name: '직접 입력' }))
}
it('보정 내용 적용을 누르면 서버 검증 뒤 확인 창에서 실행을 눌러야 같은 보정안을 한 번 저장한다', async () => {
  let finish!: (value: JsonPreview) => void
  api.previewJsonUpdate.mockImplementation(() => new Promise(resolve => { finish = resolve }))
  await open()
  expect(screen.queryByRole('checkbox', { name: /확인함|대조함/ })).not.toBeInTheDocument()
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(screen.getByRole('button', { name: '적용 중…' })).toBeDisabled()
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  const input = api.previewJsonUpdate.mock.calls[0][1] as JsonUpdateInput
  // 26A·26B는 지금 공급표의 두 주택형을 고치고, 두 주택형이 함께 쓰는 모집 170은 묶음 하나로 보낸다. 옛 공급행 필드는 보내지 않는다.
  expect(Object.keys(input.correction).sort()).toEqual(['operationId', 'reason', 'sheet', 'snapshotToken', 'sourcePage', 'sourceUrl'])
  expect(input.correction.sheet.housingTypes.map(type => [type.key, type.id, type.housingComplexId, type.name])).toEqual([['row:1', 1, 3055, '26A'], ['row:2', 2, 3055, '26B']])
  expect(input.correction.sheet.quotas).toEqual([{ kind: 'WINNER', count: 170, members: ['cell:1', 'cell:2'] }])
  for (const field of ['rows', 'supplyRows', 'saveMode', 'lhSourceRowIdentifier', 'newGroups']) expect(JSON.stringify(input)).not.toContain(`"${field}"`)
  await act(async () => finish(previewResult({ warnings: ['공급표를 보내면 그 공급표에 없는 주택형·공급대상은 지웁니다.', "단지 이름 '익산한스빌'을(를) 공고의 단지명 '익산 한스빌'(으)로 바꿉니다."], housingTypeWarnings: ['26: 관리자가 고친 세대수를 유지합니다.'], fields: [{ field: 'applicationStartDate', before: '2026-10-20', after: '2026-10-27' }],
    housingTypes: [{ rowKey: 'row:1', housingTypeId: 10353, typeName: '26', before: { name: '26', supplyArea: null, householdCount: null }, after: { name: '26A', supplyArea: 52.5, householdCount: 120 } }],
    supply: { confirmationToken: 'supply', before: emptySheet, after: emptySheet,
      warnings: ["단지 '익산한스빌'의 주택타입 '26'(전용 26.58㎡)은(는) 공고문 주택타입 '26A'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.", '접수 일정 단지의 연결을 확인하세요.', "주택타입 '59': 공급 구분을 확인하세요."],
      replacedHousingTypes: ["단지 '익산한스빌'의 주택타입 '26'(전용 26.58㎡)은(는) 공고문 주택타입 '26A'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다."] } })))
  const dialog = await screen.findByRole('dialog', { name: '보정 내용을 적용할까요?' })
  expect(dialog).toHaveTextContent('기본정보 1개 값을 바꿉니다.')
  expect(dialog).toHaveTextContent('단지의 주택타입 1개를 이 공고 값으로 맞춥니다.')
  expect(dialog).toHaveTextContent("단지 이름 '익산한스빌'을(를) 공고의 단지명 '익산 한스빌'(으)로 바꿉니다.")
  expect(dialog).not.toHaveTextContent('공급표를 보내면')
  expect(dialog).toHaveTextContent("단지 '익산한스빌'의 주택타입 '26'(전용 26.58㎡)은(는) 공고문 주택타입 '26A'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.")
  expect(dialog).not.toHaveTextContent('접수 일정 단지의 연결')
  // 휴지통 이동 안내는 문장 모양이 아니라 서버가 따로 내려준 목록으로 고른다.
  expect(dialog).not.toHaveTextContent("주택타입 '59'")
  expect(dialog).toHaveTextContent('적용한 뒤에는 되돌리기 기능이 없습니다.')
  expect(dialog).not.toHaveTextContent('공개')
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '보정 확정' }))
  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  expect(screen.queryByRole('region', { name: '적용 전 확인' })).not.toBeInTheDocument()
  // 열린 PDF의 해시를 함께 보내 서버가 같은 요청에서 신청자격도 반영하고, 화면은 그 결과만 알린다.
  expect(api.applyJsonUpdate).toHaveBeenCalledExactlyOnceWith('29', input, 'confirmed', { eligibilityPdfSha256: EMPTY_PDF_SHA256 })
  expect(await screen.findByText('신청자격을 사용자 화면에 반영했습니다.')).toBeInTheDocument()
  expect(eligibility.createEligibilityDraft).not.toHaveBeenCalled()
  expect(screen.queryByRole('heading', { name: '적용할 변경' })).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: '실패 검토로 돌아가기' })).toHaveAttribute('href', '/admin/failures?domain=announcement')
  const result = screen.getByRole('heading', { name: '공고 보정을 적용했습니다.' }).closest('section')!
  expect(result).not.toHaveTextContent('해결로 바꿨습니다')
  expect(screen.getByRole('link', { name: /공개 공고 확인/ })).toHaveAttribute('href', '/announcements/29')
  expect(screen.getByRole('link', { name: '저장된 공급정보 확인' }).getAttribute('href')).toContain('section=relations')
  expect(screen.getByRole('link', { name: '출처·수정 이력 보기' }).getAttribute('href')).toContain('section=history')
  expect(within(screen.getByRole('region', { name: '공고로 갱신한 주택타입' })).getAllByRole('listitem').map(item => item.textContent)).toEqual(['「26」 → 이름 26A · 공급면적 52.5㎡ · 세대수 120', '26: 관리자가 고친 세대수를 유지합니다.'])
})
it('확인 창과 적용 영향에 바뀌는 공급정보를 지금 값과 저장할 값으로 보이고, 비워지는 금액과 순서 변경도 알린다', async () => {
  const before = sampleSheet(), cell = before.cells[0]
  const lease = before.leaseTerms.find(item => item.members.includes(cell.key))!
  const after = { ...before, housingTypes: before.housingTypes.map(type => ({ ...type, displayOrder: type.displayOrder + 1 })),
    leaseTerms: before.leaseTerms.map(item => item === lease ? { ...item, rentalDeposit: '5920000059300000', monthlyRent: null } : item) }
  api.previewJsonUpdate.mockResolvedValue(previewResult({ supply: { confirmationToken: 'supply', before, after, warnings: [], replacedHousingTypes: [] } }))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '적용 영향 보기' }))
  const shown = (container: HTMLElement) => within(within(container).getByRole('table')).getAllByRole('row').slice(1).map(row => [...row.children].map(item => item.textContent))
  const impact = await screen.findByRole('region', { name: '적용 영향' })
  const comma = (value: string | null) => Number(value).toLocaleString('ko-KR')
  const rows = shown(impact)
  expect(rows).toHaveLength(lease.members.length * 2)
  expect(rows[0].slice(1)).toEqual(['보증금 (원)', comma(lease.rentalDeposit), '5,920,000,059,300,000'])
  expect(rows[1].slice(1)).toEqual(['월 임대료 (원)', comma(lease.monthlyRent), '미확인'])
  expect(impact).toHaveTextContent('주택형 순서가 바뀝니다.')
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(shown(await screen.findByRole('dialog'))).toEqual(rows)
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})
it('확인 창에서 취소하면 저장 요청을 보내지 않고 검토 화면에 남아 다시 적용할 수 있다', async () => {
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  fireEvent.click(within(await screen.findByRole('dialog', { name: '보정 내용을 적용할까요?' })).getByRole('button', { name: '취소' }))
  await waitFor(() => expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeEnabled())
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  expect(screen.queryByRole('heading', { name: '공고 보정을 적용했습니다.' })).not.toBeInTheDocument()
  await applyCorrection()
  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  expect(api.applyJsonUpdate).toHaveBeenCalledOnce()
})
it('서버가 저장할 변경이 없다고 해도 오류 없이 적용해 공고문 확인을 남기고 변경 없음 결과를 보인다', async () => {
  api.previewJsonUpdate.mockResolvedValue(previewResult({ unchanged: true }))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const dialog = await screen.findByRole('dialog')
  expect(dialog).toHaveTextContent('PDF와 지금 값이 같아 값은 바뀌지 않습니다.')
  fireEvent.click(within(dialog).getByRole('button', { name: '보정 확정' }))
  await screen.findByRole('heading', { name: '저장할 변경이 없습니다.' })
  const result = screen.getByRole('heading', { name: '저장할 변경이 없습니다.' }).closest('section')!
  expect(result).toHaveTextContent('공고문으로 확인한 것으로 남겼습니다.')
  expect(api.applyJsonUpdate).toHaveBeenCalledExactlyOnceWith('29', api.previewJsonUpdate.mock.calls[0][1], 'confirmed', { eligibilityPdfSha256: EMPTY_PDF_SHA256 })
  expect(within(result).getByRole('link', { name: '실패 검토로 돌아가기' })).toHaveAttribute('href', '/admin/failures?domain=announcement')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
it('신청자격을 함께 공개하지 못해 거절되면 이유를 보이고, 신청자격 없이 공개를 고르면 같은 확인 토큰으로 공고만 공개한다', async () => {
  api.applyJsonUpdate.mockRejectedValueOnce(new ManagementError('공급대상과 이어지는 신청자격 경로가 없어 초안을 만들 수 없습니다.', 409, {}, 'ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE'))
  api.applyJsonUpdate.mockResolvedValueOnce({ ...workspace, eligibility: null })
  await open()
  await applyCorrection()
  const dialog = await screen.findByRole('dialog', { name: '신청자격 없이 공고를 공개할까요?' })
  expect(dialog).toHaveTextContent('신청자격을 함께 공개하지 못해 공고를 공개하지 않았습니다. 공급대상과 이어지는 신청자격 경로가 없어')
  expect(api.applyJsonUpdate).toHaveBeenCalledOnce()
  fireEvent.click(within(dialog).getByRole('button', { name: '신청자격 없이 공개' }))

  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  const [first, second] = api.applyJsonUpdate.mock.calls
  expect(second).toEqual(['29', first[1], 'confirmed', { publishWithoutEligibility: true }])
  expect(screen.getByText(/신청자격 없이 공개했습니다/)).toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('button', { name: '신청자격 반영하기' })).toBeEnabled())
  expect(eligibility.createEligibilityDraft).not.toHaveBeenCalled()
})
it('신청자격 없이 공개를 고르지 않으면 공개하지 않은 이유를 남기고 검토 화면에서 다시 적용할 수 있다', async () => {
  api.applyJsonUpdate.mockRejectedValueOnce(new ManagementError('신청자격 추출 결과가 없습니다.', 409, {}, 'ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE'))
  await open()
  await applyCorrection()
  fireEvent.click(within(await screen.findByRole('dialog', { name: '신청자격 없이 공고를 공개할까요?' })).getByRole('button', { name: '취소' }))

  expect(await screen.findByText('신청자격을 함께 공개하지 못해 공고를 공개하지 않았습니다. 신청자격 추출 결과가 없습니다.')).toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeEnabled())
  expect(api.applyJsonUpdate).toHaveBeenCalledOnce()
  expect(screen.queryByRole('heading', { name: '공고 보정을 적용했습니다.' })).not.toBeInTheDocument()
})
/** GH·SH 원천으로 만든 미확정 공고. 임대·모집 유형이 비어 있고 사용자에게 보이지 않는다. */
function unconfirmedWorkspace() {
  return { ...workspace, detail: { ...workspace.detail,
    summary: { ...workspace.detail.summary, announcement: { ...(workspace.detail.summary as { announcement?: object }).announcement, releaseStatus: 'UNCONFIRMED' } },
    data: { ...workspace.detail.data, rentalType: null, recruitmentType: null } } }
}
it('미확정 공고는 임대·모집 유형을 고르고 보정을 적용하면 따로 공개를 요청하지 않아도 공개 요청을 보내고 결과에 공개를 알린다', async () => {
  api.loadJsonWorkspace.mockResolvedValue(unconfirmedWorkspace())
  api.previewJsonUpdate.mockResolvedValue(previewResult({ publishes: true, warnings: ['미확정 공고를 공개합니다. 적용하면 사용자에게 보이고 신규 공고 알림이 나갑니다.'] }))
  await open()
  const release = screen.getByRole('region', { name: '공개 전 확인' })
  fireEvent.change(within(release).getByLabelText('공급 유형'), { target: { value: 'NATIONAL_RENTAL' } })
  fireEvent.change(within(release).getByLabelText('모집 유형'), { target: { value: 'WAITLIST' } })
  expect(within(release).queryByRole('checkbox')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const dialog = await screen.findByRole('dialog', { name: '보정 내용을 적용하고 공고를 공개할까요?' })
  expect(dialog).toHaveTextContent('적용하면 곧바로 사용자 화면에 공개되고 신규 공고 알림이 나갑니다.')
  expect(dialog).toHaveTextContent(/공급 유형: .+ · 모집 유형: .+/)
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '적용하고 공개' }))

  const input = api.previewJsonUpdate.mock.calls[0][1] as JsonUpdateInput
  expect(input.publish).toBe(true)
  expect(input.fields).toEqual(expect.arrayContaining(['rentalType', 'recruitmentType']))
  expect(input.document.announcement).toEqual(expect.objectContaining({ rentalType: 'NATIONAL_RENTAL', recruitmentType: 'WAITLIST' }))
  expect(await screen.findByRole('heading', { name: '공고를 공개했습니다.' })).toBeInTheDocument()
})
it('공고문 PDF 해시를 얻지 못한 채 미확정 공고를 공개하려 하면 보내기 전에 신청자격 없이 공개할지 묻고, 고르면 신청자격 없이 공개한다', async () => {
  extractor.pdfSha256.mockRejectedValue(new Error('hash'))
  api.loadJsonWorkspace.mockResolvedValue(unconfirmedWorkspace())
  api.previewJsonUpdate.mockResolvedValue(previewResult({ publishes: true }))
  api.applyJsonUpdate.mockResolvedValue({ ...unconfirmedWorkspace(), eligibility: null })
  await open()
  const release = screen.getByRole('region', { name: '공개 전 확인' })
  fireEvent.change(within(release).getByLabelText('공급 유형'), { target: { value: 'NATIONAL_RENTAL' } })
  fireEvent.change(within(release).getByLabelText('모집 유형'), { target: { value: 'WAITLIST' } })
  await applyCorrection()

  const dialog = await screen.findByRole('dialog', { name: '신청자격 없이 공고를 공개할까요?' })
  expect(dialog).toHaveTextContent('공고문 PDF를 읽지 못해 신청자격을 함께 만들 수 없습니다.')
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '신청자격 없이 공개' }))
  await screen.findByRole('heading', { name: '공고를 공개했습니다.' })
  expect(api.applyJsonUpdate).toHaveBeenCalledExactlyOnceWith('29', expect.objectContaining({ publish: true }), 'confirmed', { publishWithoutEligibility: true })
})
it('미확정 공고의 주택형이 단지에 연결되지 않아 공개가 거절되면 저장된 것으로 보지 않고 이유를 알린다', async () => {
  api.loadJsonWorkspace.mockResolvedValue(unconfirmedWorkspace())
  api.previewJsonUpdate.mockRejectedValue(new ManagementError('공개하려면 모든 주택형을 삭제되지 않은 단지에 연결해야 합니다.', 400, {}, 'INVALID_REQUEST'))
  await open()
  const release = screen.getByRole('region', { name: '공개 전 확인' })
  fireEvent.change(within(release).getByLabelText('공급 유형'), { target: { value: 'NATIONAL_RENTAL' } })
  fireEvent.change(within(release).getByLabelText('모집 유형'), { target: { value: 'WAITLIST' } })

  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('공개하려면 모든 주택형을 삭제되지 않은 단지에 연결해야 합니다.')
  expect((api.previewJsonUpdate.mock.calls[0][1] as JsonUpdateInput).publish).toBe(true)
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  expect(eligibility.createEligibilityDraft).not.toHaveBeenCalled()
  expect(screen.queryByRole('heading', { name: '공고를 공개했습니다.' })).not.toBeInTheDocument()
  expect(within(screen.getByRole('region', { name: '공개 전 확인' })).getByLabelText('공급 유형')).toHaveValue('NATIONAL_RENTAL')
})
it('미확정 공고는 공고문 주소로 단지를 찾은 뒤 검토를 열고, 공급유형을 바꾸면 그 유형으로 단지를 다시 찾는다', async () => {
  const base = unconfirmedWorkspace()
  api.loadJsonWorkspace.mockResolvedValue({ ...base, supply: { ...base.supply, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } } })
  const found = { sheetName: '익산한스빌', name: '익산한스빌', address: null, totalHouseholdCount: null, agencyComplex: null }
  management.requestManagementApi.mockImplementation(async (_path: string, _method: string, body: { rentalType?: string }) => ({ missingFromSheet: [], complexes: [body.rentalType === 'HAPPY_HOUSING'
    ? { ...found, outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: '같은 주소의 단지가 여럿입니다.',
      candidates: [{ housingComplexId: 41, name: '한스빌 1단지', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }, { housingComplexId: 42, name: '한스빌 2단지', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }] }
    : { ...found, outcome: 'LINKED', housingComplexId: 3055, housingComplexName: '익산한스빌', reason: null, candidates: [{ housingComplexId: 3055, name: '익산한스빌', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }] }] }))
  await open()
  expect(management.requestManagementApi).toHaveBeenCalledExactlyOnceWith('/api/admin/announcements/29/supply-corrections/complex-resolutions', 'POST',
    { rentalType: 'NATIONAL_RENTAL', overviews: [], sheetComplexNames: ['익산한스빌'] }, undefined)
  const group = await screen.findByRole('group', { name: 'PDF 단지 익산한스빌' })
  expect(within(group).getByText('익산한스빌', { selector: 'p' })).toBeVisible()
  expect(within(group).getByText('자동 연결')).toBeVisible()
  // 찾은 단지의 주택타입 후보도 받는다.
  expect(matchingTypes.getMatchingHousingTypes).toHaveBeenCalledWith(3055, undefined)

  fireEvent.change(within(screen.getByRole('region', { name: '공개 전 확인' })).getByLabelText('공급 유형'), { target: { value: 'HAPPY_HOUSING' } })
  expect(await screen.findByRole('group', { name: '단지 찾기 후보' })).toBeVisible()
  expect(management.requestManagementApi).toHaveBeenLastCalledWith('/api/admin/announcements/29/supply-corrections/complex-resolutions', 'POST',
    { rentalType: 'HAPPY_HOUSING', overviews: [], sheetComplexNames: ['익산한스빌'] }, expect.any(AbortSignal))
  expect(within(group).queryByText('자동 연결')).not.toBeInTheDocument()
})
it('공개된 공고에는 공개 전 확인을 보이지 않는다', async () => {
  await open()
  expect(screen.queryByRole('region', { name: '공개 전 확인' })).not.toBeInTheDocument()
})
it('AI 워커가 원문과 대조한 경고를 검토 화면의 검산 확인에도 보여 준다', async () => {
  extractor.extractAnnouncementPdf.mockResolvedValue({ json: JSON.stringify(fixtures.hansville.extraction), pages: [1, 2], totalPages: 3, warnings: ['housingTypes[0].name: 근거 인용에 없는 주택형 이름(24A)'], usage: { promptTokens: 100, outputTokens: 50, thinkingTokens: null } })
  renderPage()
  await review()
  fireEvent.click(await screen.findByRole('button', { name: '안내 펼치기' }))
  const checks = await screen.findByRole('note', { name: '검산 결과' })
  expect(checks).toHaveTextContent('근거 인용에 없는 주택형 이름(24A)')
})

it('검산 경고와 저장하면 지울 주택형은 확인 필요가 없어도 하단 요약에 따로 알리고, 검산 경고를 누르면 다른 탭에서도 공급정보 안내로 옮긴다', async () => {
  // 지금 공급표에만 있는 59Z는 이 PDF 단지에 있지만 PDF 공급표에 없어 저장하면 지워진다.
  const [first] = workspace.supply.sheet.housingTypes
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, supply: { ...workspace.supply, sheet: { ...workspace.supply.sheet, housingTypes: [...workspace.supply.sheet.housingTypes, { ...first, key: 'extra', name: '59Z', displayOrder: 99 }] } } })
  extractor.extractAnnouncementPdf.mockResolvedValue({ json: JSON.stringify(fixtures.hansville.extraction), pages: [1, 2], totalPages: 3, warnings: ['59Z(가)가 추출 결과에 없음'], usage: { promptTokens: 100, outputTokens: 50, thinkingTokens: null } })
  renderPage()
  await review()
  const footer = screen.getByRole('button', { name: '보정 내용 적용' }).closest('footer')!
  expect(footer).toHaveTextContent('저장하면 주택형 1개를 지웁니다.')
  fireEvent.click(screen.getByRole('tab', { name: /^일정/ }))
  fireEvent.click(within(footer).getByRole('button', { name: /^검산 경고 \d+건$/ }))
  expect(screen.getByRole('tab', { name: /^공급정보/ })).toHaveAttribute('aria-selected', 'true')
  expect(document.activeElement).toHaveAttribute('data-review-id', 'notices')
  const checks = screen.getByRole('note', { name: '검산 결과' })
  expect(checks).toHaveTextContent('59Z(가)가 추출 결과에 없음')
  fireEvent.click(within(checks).getAllByRole('button', { name: '확인했음' }).at(-1)!)
  expect(screen.queryByText('59Z(가)가 추출 결과에 없음')).not.toBeInTheDocument()
  expect(within(screen.getByRole('list', { name: '안내 요약' })).getByText('PDF에 없는 주택형 1개 삭제')).toBeVisible()
})

it('주택형을 PDF 단지 이름별로 묶어 한 단지의 주택형을 한 공급표에 보여 주고, 쓰지 않는 변경 목록은 두지 않는다', async () => {
  await open()
  const complex = screen.getByRole('region', { name: '익산한스빌 공급정보' })
  expect(complex).toHaveTextContent('주택형 2개')
  expect(complex).toHaveTextContent('모집 합')
  const table = within(complex).getByRole('table', { name: '익산한스빌 공급표' })
  expect(within(table).getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)).toEqual(['26A', '26B'])
  expect(screen.queryByText(/반영할 변경 \d+개 보기/)).not.toBeInTheDocument()
})
it('형식 오류와 칸 수정을 제공하고 PDF 근거 쪽으로 이동해 그 값을 강조한다', async () => {
  await open()
  const table = screen.getByRole('table', { name: '익산한스빌 공급표' })
  const deposit = within(table).getAllByRole('textbox', { name: /^26A .* 보증금$/ })[0]
  // 칸을 고르면 PDF가 그 칸의 근거 쪽으로 옮겨 값을 강조한다. 금액은 PDF 표기(천 단위 쉼표)로 그 값만 강조한다.
  fireEvent.focus(deposit)
  expect(await screen.findByText('PDF 5쪽 · 강조 4,076,000')).toBeVisible()
  fireEvent.change(deposit, { target: { value: '4,076,000x' } })
  expect(deposit).toHaveAttribute('aria-invalid', 'true')
  fireEvent.change(deposit, { target: { value: '4076000' } })
  expect(deposit).not.toHaveAttribute('aria-invalid')
  // 다른 칸을 고르면 그 칸의 값으로 강조가 바뀐다.
  fireEvent.click(screen.getByRole('button', { name: '검토표 보기' }))
  fireEvent.focus(within(table).getAllByRole('textbox', { name: /^26A .* 월세$/ })[0])
  expect(await screen.findByText('PDF 5쪽 · 강조 72,820')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '검토표 보기' }))
  fireEvent.focus(within(table).getAllByRole('textbox', { name: /^26A .* 보증금$/ })[0])
  expect(await screen.findByText('PDF 5쪽 · 강조 4,076,000')).toBeVisible()
})
it.each(['preview', 'apply'])('%s의 409는 저장을 반복하지 않고 최신값을 조회해 수동 입력을 보존한다', async stage => {
  const failed = stage === 'preview' ? api.previewJsonUpdate : api.applyJsonUpdate
  failed.mockRejectedValueOnce(new ManagementError('현재값이 변경되었습니다.', 409))
  await open()
  manual('주택형 1', '주택형')
  fireEvent.change(screen.getByRole('textbox', { name: '주택형 1 주택형 수정' }), { target: { value: '26A 수동 보정' } })
  if (stage === 'apply') await applyCorrection(); else fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const reload = await screen.findByRole('button', { name: '입력을 유지하고 최신값 비교' })
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeDisabled()
  if (stage === 'preview') expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(reload)
  await screen.findByRole('status')
  expect(screen.getByRole('textbox', { name: '주택형 1 주택형 수정' })).toHaveValue('26A 수동 보정')
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeEnabled()
})
it('저장 응답을 잃으면 자동 재적용하지 않고 최신값 확인을 요구한다', async () => {
  api.applyJsonUpdate.mockRejectedValue(new TypeError('network'))
  await open()
  await applyCorrection()
  expect(await screen.findByRole('alert')).toHaveTextContent('저장 응답을 받지 못했습니다.')
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeDisabled()
  expect(api.applyJsonUpdate).toHaveBeenCalledOnce()
  expect(screen.getByRole('button', { name: '입력을 유지하고 최신값 비교' })).toBeEnabled()
})
it('검토표에서 고친 것은 하단 되돌리기·Ctrl+Z로 되돌리고, 최신값으로 다시 맞추면 고친 것은 남기되 되돌릴 목록은 비운다', async () => {
  await open()
  const names = () => screen.getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)
  const before = names(), first = before[0]!
  const undo = () => screen.getByRole('button', { name: /^되돌리기/ })
  expect(undo()).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: `${first} 관리` }))
  fireEvent.click(screen.getByRole('button', { name: `${first} 삭제` }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: '삭제' }))
  await waitFor(() => expect(names()).toEqual(before.slice(1)))
  fireEvent.click(undo())
  expect(names()).toEqual(before)
  fireEvent.click(screen.getByRole('button', { name: '다시 하기' }))
  fireEvent.keyDown(document.body, { key: 'z', ctrlKey: true })
  expect(names()).toEqual(before)
  fireEvent.keyDown(document.body, { key: 'z', ctrlKey: true, shiftKey: true })
  expect(names()).toEqual(before.slice(1))
  // 최신값으로 다시 맞춘 뒤에는 옛 바탕의 검토로 되돌아가지 않는다.
  api.applyJsonUpdate.mockRejectedValue(new TypeError('network'))
  await applyCorrection()
  fireEvent.click(await screen.findByRole('button', { name: '입력을 유지하고 최신값 비교' }))
  await waitFor(() => expect(undo()).toBeDisabled())
  expect(names()).toEqual(before.slice(1))
})
it('저장 전 검증 요청 실패는 저장 응답 유실과 구분하고 재시도할 수 있다', async () => {
  api.previewJsonUpdate.mockRejectedValue(new TypeError('연결 실패'))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('연결 실패')
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeEnabled()
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})
it('기다리는 동안 추출 취소를 누르면 서버에서 작업을 끝내고 기다림을 멈추며, 그사이 끝난 작업이면 계속 기다린다', async () => {
  let signal: AbortSignal | undefined
  extractor.extractAnnouncementPdf.mockImplementation((_id: string, _file: Blob, _name: string, given: AbortSignal, options: { onJob?: (jobId: number) => void }) => {
    signal = given; options.onJob?.(31)
    return new Promise(() => {})
  })
  extractor.cancelExtraction.mockResolvedValueOnce(null).mockResolvedValueOnce('관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.')
  renderPage()
  await startExtraction()
  // 하단 상태는 오른쪽 추출 상태와 같은 기준으로 추출 중·실패를 알린다.
  expect(await screen.findByText('추출 중입니다')).toBeVisible()
  fireEvent.click(await screen.findByRole('button', { name: '추출 취소' }))
  await waitFor(() => expect(extractor.cancelExtraction).toHaveBeenCalledWith('29', 31))
  expect(screen.getByRole('button', { name: '추출 취소' })).toBeVisible()
  expect(signal?.aborted).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: '추출 취소' }))
  expect(await screen.findByText('관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.')).toBeVisible()
  expect(signal?.aborted).toBe(true)
  expect(screen.getByRole('button', { name: '다시 추출' })).toBeVisible()
  expect(screen.getByText('추출하지 못했습니다')).toBeVisible()
  expect(window.sessionStorage.getItem('pdf-extraction-job:29')).toBeNull()
})
it('돌아왔을 때 남긴 작업이 지금 PDF와 다른 파일이면 실패로 알리지 않고 추출 전으로 둔다', async () => {
  window.sessionStorage.setItem('pdf-extraction-job:29', '31')
  const { OtherPdfJobError } = await vi.importActual<typeof import('./extractionApi')>('./extractionApi')
  extractor.resumeExtraction.mockRejectedValue(new OtherPdfJobError())
  renderPage()
  await waitFor(() => expect(extractor.resumeExtraction).toHaveBeenCalledOnce())
  expect(await screen.findByRole('button', { name: 'PDF에서 값 추출' })).toBeVisible()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(window.sessionStorage.getItem('pdf-extraction-job:29')).toBeNull()
})
it('추출을 기다리다 화면을 떠났다 돌아오면 그 작업에 이어 붙어 끝난 결과를 넣고, 끝난 뒤에는 다시 이어 붙지 않는다', async () => {
  let signal: AbortSignal | undefined
  extractor.extractAnnouncementPdf.mockImplementation((_id: string, _file: Blob, _name: string, given: AbortSignal, options: { onJob?: (jobId: number) => void }) => {
    signal = given; options.onJob?.(31)
    return new Promise(() => {})
  })
  extractor.resumeExtraction.mockResolvedValue({ json: JSON.stringify(fixtures.hansville.extraction), pages: [1, 2], totalPages: 3, warnings: [], usage: { promptTokens: 100, outputTokens: 50, thinkingTokens: null } })
  renderPage()
  await startExtraction()
  expect(await screen.findByText('추출 중입니다')).toBeVisible()
  cleanup()
  expect(signal?.aborted).toBe(true)

  renderPage()
  expect(await screen.findByText('추출을 마쳤습니다')).toBeVisible()
  expect(extractor.resumeExtraction).toHaveBeenCalledWith('29', 31, expect.any(Blob), expect.any(AbortSignal), expect.objectContaining({ attachmentId: '68' }))
  expect(extractor.extractAnnouncementPdf).toHaveBeenCalledOnce()
  cleanup()

  renderPage()
  expect(await screen.findByRole('button', { name: 'PDF에서 값 추출' })).toBeVisible()
  expect(extractor.resumeExtraction).toHaveBeenCalledOnce()
})
it('떠난 사이 작업이 실패했으면 돌아왔을 때 그 사유를 알리고 다시 추출하게 한다', async () => {
  window.sessionStorage.setItem('pdf-extraction-job:29', '31')
  extractor.resumeExtraction.mockRejectedValue(new Error('추출 서비스 응답이 늦습니다.'))
  renderPage()
  expect(await screen.findByText('추출 서비스 응답이 늦습니다.')).toBeVisible()
  expect(screen.getByRole('button', { name: '다시 추출' })).toBeVisible()
  expect(window.sessionStorage.getItem('pdf-extraction-job:29')).toBeNull()
})
it('서버가 칸 경로로 거절하면 화면 칸 이름으로 알리고 그 칸이 있는 접수처·기본정보로 옮긴다', async () => {
  api.previewJsonUpdate.mockRejectedValue(new ManagementError('receptionPlaces[0].name: 필수 값입니다.', 400, {}, 'INVALID_REQUEST'))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('접수처명: 필수 값입니다.')
  expect(screen.getByRole('heading', { name: '접수처·기본정보' })).toBeVisible()
})
it('등록된 PDF를 자동으로 고르고 추출 버튼을 누를 때만 서버에서 추출한다', async () => {
  renderPage()
  await screen.findByRole('button', { name: 'PDF에서 값 추출' })
  expect(extractor.extractAnnouncementPdf).not.toHaveBeenCalled()
  await startExtraction()
  await waitFor(() => expect(extractor.extractAnnouncementPdf).toHaveBeenCalledOnce())
  expect(extractor.extractAnnouncementPdf).toHaveBeenCalledWith('29', expect.any(Blob), '공고문.pdf', expect.any(AbortSignal), expect.objectContaining({ attachmentId: '68' }))
  showPdf()
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toHaveAccessibleDescription('공고문.pdf')
  expect(screen.getByLabelText('내 PC에서 PDF 고르기')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  expect(await screen.findByText(/주택형 2개 · 대상별 칸 2개 · 일정 3개/)).toBeVisible()
  expect(screen.queryByRole('heading', { name: '공급정보' })).not.toBeInTheDocument()
})
it('준비 중 조절한 PDF 폭과 뷰어를 검토에서도 유지하고 기본 폭으로 되돌릴 수 있다', async () => {
  renderPage()
  const divider = await screen.findByRole('separator', { name: 'PDF 폭 조절' })
  const viewer = document.querySelector('[data-pane=pdf]')
  fireEvent.keyDown(divider, { key: 'ArrowRight' })
  expect(divider).toHaveAttribute('aria-valuenow', '44')
  await review()
  expect(document.querySelector('[data-pane=pdf]')).toBe(viewer)
  expect(screen.getByRole('separator', { name: 'PDF 폭 조절' })).toHaveAttribute('aria-valuenow', '44')
  fireEvent.keyDown(divider, { key: 'Enter' })
  expect(divider).toHaveAttribute('aria-valuenow', '42')
})
it('내 PC의 PDF에서 첨부 PDF로 돌아가면 공고에 첨부된 파일로 추출한다', async () => {
  renderPage()
  await screen.findByRole('button', { name: 'PDF에서 값 추출' })
  showPdf()
  fireEvent.change(screen.getByLabelText('내 PC에서 PDF 고르기'), { target: { files: [new File(['%PDF'], '다른 파일.pdf', { type: 'application/pdf' })] } })
  fireEvent.click(screen.getByRole('button', { name: '첨부 PDF로 돌아가기' }))
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toHaveAccessibleDescription('공고문.pdf')
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  await startExtraction()
  await waitFor(() => expect(extractor.extractAnnouncementPdf).toHaveBeenCalledWith('29', expect.any(Blob), '공고문.pdf', expect.any(AbortSignal), expect.objectContaining({ attachmentId: '68' })))
})
it('추출 뒤 PDF를 바꾸면 이전 결과를 버리고 다시 추출하게 한다', async () => {
  renderPage()
  await startExtraction()
  expect(await screen.findByText(/주택형 2개 · 대상별 칸 2개 · 일정 3개/)).toBeVisible()
  fireEvent.change(screen.getByLabelText('내 PC에서 PDF 고르기'), { target: { files: [new File(['%PDF'], '정정 공고문.pdf', { type: 'application/pdf' })] } })
  expect(await screen.findByRole('button', { name: 'PDF에서 값 추출' })).toBeVisible()
  expect(screen.queryByText(/주택형 2개/)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeDisabled()
  expect(extractor.extractAnnouncementPdf).toHaveBeenCalledOnce()
})
it('첨부가 여러 개면 종류가 공고문인 PDF를 먼저 골라 추출한다', async () => {
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, detail: { ...workspace.detail, attachments: [
    { attachmentId: 70, fileName: '신청서 양식.pdf', fileType: 'REFERENCE', fileUrl: 'https://example.com/form.pdf' },
    { attachmentId: 71, fileName: '모집 안내.pdf', fileType: 'ANNOUNCEMENT', fileUrl: 'https://example.com/notice.pdf' }] } })
  renderPage()
  await startExtraction()
  await waitFor(() => expect(extractor.extractAnnouncementPdf).toHaveBeenCalledWith('29', expect.any(Blob), '모집 안내.pdf', expect.any(AbortSignal), expect.objectContaining({ attachmentId: '71' })))
  showPdf()
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toHaveAccessibleDescription('모집 안내.pdf')
})
it('준비 단계의 PDF 영역에 PDF를 끌어다 놓으면 그 PDF로 바꾼다', async () => {
  renderPage()
  await screen.findByRole('button', { name: 'PDF에서 값 추출' })
  showPdf()
  const pane = screen.getByRole('region', { name: 'PDF 근거' })
  const file = new File(['%PDF'], '끌어온 공고문.pdf', { type: 'application/pdf' })
  fireEvent.dragOver(pane, { dataTransfer: { files: [file] } })
  expect(pane).toHaveAttribute('data-dragging', 'true')
  fireEvent.drop(pane, { dataTransfer: { files: [file] } })
  expect(pane).toHaveAttribute('data-dragging', 'false')
  expect(screen.getByText('내 PC · 끌어온 공고문.pdf')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  await startExtraction()
  await waitFor(() => expect(extractor.extractAnnouncementPdf).toHaveBeenCalledWith('29', file, '끌어온 공고문.pdf', expect.any(AbortSignal), expect.objectContaining({ attachmentId: undefined })))
})
it('재시도를 기다리는 동안 워커가 남긴 사유를 보여 준다', async () => {
  extractor.extractAnnouncementPdf.mockImplementation((_id, _file, _name, _signal, options) => {
    options.onNotice('잠시 뒤 다시 시도합니다 · 추출 서비스 응답이 늦습니다.')
    return new Promise(() => {})
  })
  renderPage()
  await startExtraction()
  expect(await screen.findByText('잠시 뒤 다시 시도합니다 · 추출 서비스 응답이 늦습니다.')).toBeVisible()
})
it('같은 PDF로 저장한 이전 결과가 있으면 모델을 부르지 않고 불러와 검토한다', async () => {
  extractor.loadLatestExtraction.mockResolvedValue(savedResult(EMPTY_PDF_SHA256))
  renderPage()
  expect(await screen.findByText(/지금 PDF와 같은 파일입니다/)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '이전 결과 불러오기' }))
  expect(screen.getByText(/지난 공고문\.pdf에서 추출해 저장한 결과를 불러왔습니다/)).toBeVisible()
  await review(false)
  await screen.findByRole('heading', { name: '공급정보' })
  expect(extractor.extractAnnouncementPdf).not.toHaveBeenCalled()
})
it('이전 결과가 다른 PDF에서 나왔으면 그렇다고 알린다', async () => {
  extractor.loadLatestExtraction.mockResolvedValue(savedResult('0'.repeat(64)))
  renderPage()
  expect(await screen.findByText(/지금 고른 PDF와 다른 파일에서 추출했습니다/)).toBeVisible()
  expect(screen.getByRole('button', { name: '이전 결과 불러오기' })).toBeEnabled()
})
it.each([
  ['같은 PDF의 추출이 저장된 신청자격보다 새로우면 신청자격 탭이 적용하면 바뀔 내용을 받는다', EMPTY_PDF_SHA256, true],
  ['다른 PDF의 추출이면 저장된 신청자격을 그대로 둔다', '0'.repeat(64), false],
])('%s', async (_name, sha256, expected) => {
  // 추출에 신청자격이 있어야 적용할 때 신청자격이 새로 만들어진다.
  const saved = savedResult(sha256), extraction = fixtures.hansville.extraction as { data: object }
  const json = JSON.stringify({ ...extraction, data: { ...extraction.data, eligibility: { common: { requirements: [], qualifications: [] }, targets: [], exclusions: [] } } })
  extractor.loadLatestExtraction.mockResolvedValue({ ...saved, extraction: { ...saved.extraction, json } })
  onTestFinished(() => { eligibility.loadEligibility.mockResolvedValue(null) })
  eligibility.loadEligibility.mockResolvedValue({ id: 7, revision: 1, status: 'PUBLISHED', updatedAt: '2026-10-01T00:00:00Z',
    content: { metadata: { referenceDate: '2026-09-30', reviewStatus: 'REVIEWED', scopeNote: null }, evidences: [], supplyUnits: [], paths: [], options: [], guidances: [], commonChecks: [], qualifications: [] } } as never)
  renderPage()
  fireEvent.click(await screen.findByRole('button', { name: '이전 결과 불러오기' }))
  await review(false)
  fireEvent.click(await screen.findByRole('tab', { name: '신청자격' }))
  const reflect = await screen.findByRole('button', { name: 'PDF 추출로 다시 반영' })
  if (!expected) {
    expect(reflect).toBeDisabled()
    expect(screen.getByText(/저장된 신청자격만 표시/)).toBeVisible()
  }
  const previewed = () => management.requestManagementApi.mock.calls.some(call => String(call[0]).includes('from-extraction/preview'))
  if (expected) await waitFor(() => expect(previewed()).toBe(true))
  else expect(previewed()).toBe(false)
})
it('이전 결과를 불러오지 못해도 추출은 할 수 있다', async () => {
  extractor.loadLatestExtraction.mockRejectedValue(new ManagementError('요청을 처리하지 못했습니다.', 500))
  renderPage()
  await startExtraction()
  expect(await screen.findByText(/주택형 2개 · 대상별 칸 2개 · 일정 3개/)).toBeVisible()
  expect(screen.queryByRole('button', { name: '이전 결과 불러오기' })).not.toBeInTheDocument()
})
it('추출에 실패하면 이유를 알리고 다시 추출하면 검토를 이어 간다', async () => {
  extractor.extractAnnouncementPdf.mockRejectedValueOnce(new ManagementError('AI 모델 호출에 실패했습니다.', 502))
  renderPage()
  await startExtraction()
  expect(await screen.findByRole('alert')).toHaveTextContent('AI 모델 호출에 실패했습니다.')
  expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: '다시 추출' }))
  await review(false)
  await screen.findByRole('heading', { name: '공급정보' })
  expect(extractor.extractAnnouncementPdf).toHaveBeenCalledTimes(2)
})
it('연결된 PDF가 없으면 내 PC의 PDF를 골라야 추출과 검토를 진행한다', async () => {
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, detail: { ...workspace.detail, attachments: [] } })
  renderPage()
  fireEvent.click(await screen.findByRole('button', { name: 'PDF 보기' }))
  expect(await screen.findByText('연결된 PDF가 없습니다')).toBeVisible()
  expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeDisabled()
  expect(extractor.extractAnnouncementPdf).not.toHaveBeenCalled()
  const file = new File(['%PDF'], '금호빛여울채 공고문.pdf', { type: 'application/pdf' })
  fireEvent.change(screen.getByLabelText('내 PC에서 PDF 고르기'), { target: { files: [file] } })
  expect(screen.getByText('내 PC · 금호빛여울채 공고문.pdf')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  await startExtraction()
  await waitFor(() => expect(extractor.extractAnnouncementPdf).toHaveBeenCalledWith('29', file, '금호빛여울채 공고문.pdf', expect.any(AbortSignal), expect.objectContaining({ attachmentId: undefined })))
  await review(false)
  await screen.findByRole('heading', { name: '공급정보' })
  expect(document.querySelector('[data-pane=pdf]')).toHaveTextContent('금호빛여울채 공고문.pdf')
})
it('추출 결과를 읽지 못하면 검토를 시작하지 못하고 다시 추출하게 한다', async () => {
  extracts('{broken}')
  renderPage()
  await startExtraction()
  expect(await screen.findByRole('alert')).toHaveTextContent('JSON')
  expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '다시 추출' })).toBeEnabled()
})
it('원문 URL이 없으면 근거 입력을 펼쳐 안내한다', async () => {
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, detail: { ...workspace.detail, data: { ...workspace.detail.data, originalUrl: null } } })
  await open()
  // 공급정보 탭의 상태 줄도 status라 안내 문구로 그 안내를 찾는다.
  expect(screen.getByText(/공식 근거 URL에 올바른 http 또는 https 주소를 입력하세요\./).closest('[role="status"]')).not.toBeNull()
  expect(screen.getByRole('textbox', { name: '공식 근거 URL' })).toBeVisible()
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeDisabled()
  // 근거 입력은 화면에서 하단 버튼 위에 있으므로 Tab 순서도 버튼보다 앞이어야 한다.
  expect(screen.getByRole('textbox', { name: '공식 근거 URL' }).compareDocumentPosition(screen.getByRole('button', { name: '보정 내용 적용' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  // 한 글자씩 입력하는 도중 값이 유효해져도 입력란이 사라지지 않아야 끝까지 칠 수 있다.
  const url = 'https://example.com/official-notice'
  for (let end = 1; end <= url.length; end++) fireEvent.change(screen.getByRole('textbox', { name: '공식 근거 URL' }), { target: { value: url.slice(0, end) } })
  expect(screen.getByRole('textbox', { name: '공식 근거 URL' })).toHaveValue(url)
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeEnabled()
})

it('확인 필요 항목을 세고 하단 버튼으로 다음 항목에 이동하며 상태로 거른다', async () => {
  const scroll = vi.fn()
  Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', { configurable: true, value: scroll })
  onTestFinished(() => { delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView })
  // 지금 공급표와 같은 26A·26B에는 확인 필요가 없다. 남은 확인 필요는 일정 하나다.
  await open()
  expect(screen.getByRole('tab', { name: '일정 · 확인 1' })).toBeVisible()
  fireEvent.click(within(screen.getByRole('group', { name: '검토 항목 필터' })).getByRole('button', { name: '확인 필요 1' }))
  fireEvent.click(screen.getByRole('button', { name: '미해결 1개' }))
  expect(screen.getByRole('heading', { name: '일정' })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '일정 2 적용 안 함' }))
  expect(screen.getByText('확인 필요 없음')).toBeVisible()
  fireEvent.click(within(screen.getByRole('group', { name: '검토 항목 필터' })).getByRole('button', { name: '전체' }))
  expect(screen.getByRole('button', { name: '일정 2 적용 안 함' })).toHaveAttribute('aria-pressed', 'true')
  expect(within(screen.getByRole('list', { name: '일정 대조표' })).getByText('적용 안 함', { selector: 'span' })).toBeVisible()
})
it('다른 공고의 PDF면 공고명·공고일이 다르다고 알리고 검토 화면에도 남긴다', async () => {
  extracts(JSON.stringify(fixtures.gwangju.extraction))
  renderPage()
  await startExtraction()
  expect(await screen.findByRole('alert')).toHaveTextContent('현재 공고와 다른 PDF일 수 있습니다 · 공고명 다름(PDF 광주첨단 H-1,2,3BL 행복주택 예비입주자 모집) · 공고일 다름(PDF 2026-10-15)')
  await review(false)
  expect(await screen.findByText(/이 공고의 PDF로 받은 응답인지 확인하세요/)).toBeVisible()
})

it('실패 검토에서 연 보정도 결과에서 다시 정제를 실행하지 않고 오류 기록을 해결했다고 하지 않는다', async () => {
  render(<MemoryRouter initialEntries={['/admin/announcements/29/pdf-correction?failureReturnTo=%2Fadmin%2Ffailures']}><Routes><Route path="/admin/announcements/:id/pdf-correction" element={<PdfCorrectionPage />} /></Routes></MemoryRouter>)
  await review()
  await screen.findByRole('button', { name: '보정 내용 적용' })
  await applyCorrection()
  const result = (await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })).closest('section')!
  expect(result).not.toHaveTextContent('해결로 바꿨습니다')
  expect(within(result).getByRole('link', { name: '실패 검토로 돌아가기' })).toHaveAttribute('href', '/admin/failures')
  expect(result).not.toHaveTextContent('정제')
  expect(within(result).queryByRole('button')).not.toBeInTheDocument()
  expect(within(result).queryByRole('link', { name: /LH 행 연결/ })).not.toBeInTheDocument()
})

it('응답 준비로 돌아갔다 와도 같은 PDF·응답이면 검토하던 입력을 이어 간다', async () => {
  await open()
  fireEvent.click(screen.getByRole('button', { name: 'PDF 다시 선택' }))
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  // 같은 PDF로 돌아오면 다시 추출하지 않는다.
  fireEvent.click(await screen.findByRole('button', { name: '추출 결과 검토하기' }))
  await screen.findByRole('heading', { name: '공급정보' })
  expect(extractor.extractAnnouncementPdf).toHaveBeenCalledOnce()
  fireEvent.click(screen.getByRole('button', { name: 'PDF 다시 선택' }))
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  extracts(JSON.stringify({ ...fixtures.hansville.extraction }, null, 1))
  fireEvent.click(await screen.findByRole('button', { name: '다시 추출' }))
  await review(false)
  // 근거 입력은 자동으로 채우므로 값이 정상이면 보이지 않는다.
  expect(screen.queryByRole('region', { name: '적용 근거 입력' })).not.toBeInTheDocument()
})

it('적용할 수 없는 값이 있으면 오류를 알리고 그 항목으로 이동한다', async () => {
  const scroll = vi.fn()
  Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', { configurable: true, value: scroll })
  onTestFinished(() => { delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView })
  await open()
  manual('주택형 1', '주택형')
  fireEvent.change(screen.getByLabelText('주택형 1 주택형 수정'), { target: { value: '' } })
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByText('주택형의 직접 입력값을 확인하거나 기존 값 사용을 선택하세요.')).toBeVisible()
  await waitFor(() => expect(document.activeElement?.getAttribute('data-review-id')).toBe('cell:housingTypes[0].name'))
  expect(scroll).toHaveBeenCalled()
  expect(api.previewJsonUpdate).not.toHaveBeenCalled()
})

it('검산에서 맞지 않은 합계를 공급정보 위에 보여 준다', async () => {
  const extraction = structuredClone(fixtures.hansville.extraction)
  Object.assign(extraction.data.supplySheet.housingTypes[0], { exclusiveArea: 26.37, commonArea: 15.1, supplyArea: 42 })
  await open(JSON.stringify(extraction))
  fireEvent.click(screen.getByRole('button', { name: '안내 펼치기' }))
  const panel = screen.getByRole('note', { name: '검산 결과' })
  expect(panel).toHaveTextContent('26A: 공급면적 42㎡가 전용 + 공용 41.47㎡와 다릅니다.')
  fireEvent.click(within(panel).getByText('해당 칸 보기'))
  expect(screen.getByRole('region', { name: '주택형 1 값' })).toBeVisible()
  manual('주택형 1', '공급면적 (㎡)')
  fireEvent.change(screen.getByLabelText('주택형 1 공급면적 (㎡) 수정'), { target: { value: '41.47' } })
  expect(screen.queryByRole('button', { name: /검산 경고/ })).not.toBeInTheDocument()
})

/** 저장해 둔 초안. 검토 화면에서 주택형 1의 형명을 직접 입력한 상태다. 초안을 만들 때 26A의 전용면적은 26㎡였다. */
function storedDraft(overrides: Record<string, unknown> = {}) {
  const { review } = scenario('hansville', undefined, extracted => savedSheet(extracted, { id: 3055, name: '익산한스빌' }))
  review.rows[0].cells = review.rows[0].cells.map(cell => cell.field === 'name' ? { ...cell, mode: 'manual', input: '26A 초안', manualInput: '26A 초안', value: '26A 초안', state: 'changed', selected: true, edited: true, reviewed: true } : cell)
  const baseSheet = draftBaseSheet(workspace.supply.sheet).map(type => type.key === 'row:1' ? { ...type, exclusiveArea: 26 } : type)
  return { revision: 4, baseSnapshotToken: 'current', pdfSha256: EMPTY_PDF_SHA256, extractionId: 31, updatedAt: '2026-11-03T03:00:00Z', stale: false,
    payload: { version: 4, text: JSON.stringify(fixtures.hansville.extraction), review, reason: '초안 이유', sourceUrl: 'https://example.com/notice', sourcePage: '4', section: 'supply', pdfName: '공고문.pdf', baseSheet }, ...overrides }
}

it('편집을 멈추면 잠시 뒤 작업 상태 전체를 임시저장하고, 실패하면 편집을 유지한 채 다시 시도할 수 있다', async () => {
  draftApi.saveCorrectionDraft.mockRejectedValueOnce(new Error('네트워크 오류'))
  await open()
  manual('주택형 1', '주택형')
  fireEvent.change(screen.getByLabelText('주택형 1 주택형 수정'), { target: { value: '26A 관리자' } })
  await waitFor(() => expect(screen.getByText('임시저장 실패')).toBeVisible(), { timeout: 3000 })
  expect(screen.getByLabelText('주택형 1 주택형 수정')).toHaveValue('26A 관리자')
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))
  await waitFor(() => expect(screen.getByLabelText(/^임시저장 상태: 저장됨/)).toBeInTheDocument())
  const saved = draftApi.saveCorrectionDraft.mock.lastCall!
  expect(saved[0]).toBe('29')
  expect(saved[1]).toMatchObject({ expectedRevision: null, baseSnapshotToken: 'current', pdfSha256: EMPTY_PDF_SHA256, payload: { version: 4, reason: expect.any(String), section: 'supply', baseSheet: draftBaseSheet(workspace.supply.sheet) } })
  const cell = saved[1].payload.review.rows[0].cells.find((item: { field: string }) => item.field === 'name')
  expect(cell).toMatchObject({ mode: 'manual', manualInput: '26A 관리자' })
})

it('다른 탭이 더 최신 초안을 저장했으면 덮어쓰지 않고 알린 뒤 최신 초안을 불러올지 고르게 한다', async () => {
  draftApi.saveCorrectionDraft.mockRejectedValue(new ManagementError('충돌', 409, {}, 'ANNOUNCEMENT_CORRECTION_DRAFT_CONFLICT'))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '임시저장' }))
  expect(await within(screen.getByLabelText('검토 진행')).findByRole('alert')).toHaveTextContent('다른 탭/세션에서 더 최신 초안이 저장됐습니다')
  const calls = draftApi.saveCorrectionDraft.mock.calls.length
  openTypeValues(1)
  const save = within(screen.getByRole('region', { name: '주택형 1 값' })).getByRole('button', { name: '저장' })
  expect(save).toBeDisabled()
  fireEvent.click(save)
  manual('주택형 1', '주택형')
  await new Promise(resolve => setTimeout(resolve, 1700))
  expect(draftApi.saveCorrectionDraft).toHaveBeenCalledTimes(calls)
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft({ revision: 9 }))
  fireEvent.click(screen.getByRole('button', { name: '최신 초안 불러오기' }))
  expect(await screen.findByRole('region', { name: '임시저장한 작업' })).toBeVisible()
})

it('저장된 초안이 있으면 바로 적용하지 않고, 공고가 바뀐 내용을 보여 준 뒤 복원하면 선택을 이어 가고 적용 성공 뒤에만 초안을 지운다', async () => {
  const stored = storedDraft({ stale: true })
  stored.payload = { ...stored.payload, warnings: ['26B 임대조건을 원문과 대조하세요.'] } as typeof stored.payload
  draftApi.loadCorrectionDraft.mockResolvedValue(stored)
  renderPage()
  const offer = await screen.findByRole('region', { name: '임시저장한 작업' })
  expect(within(offer).getByRole('list', { name: '초안 뒤 바뀐 주택형' })).toHaveTextContent('익산한스빌 · 26A: 전용 26 → 26.5195㎡')
  expect(screen.queryByRole('heading', { name: '공급정보' })).not.toBeInTheDocument()
  expect(draftApi.saveCorrectionDraft).not.toHaveBeenCalled()
  fireEvent.click(within(offer).getByRole('button', { name: '임시저장본 복원' }))
  expect(await screen.findByRole('heading', { name: '공급정보' })).toBeVisible()
  openTypeValues(1)
  expect(screen.getByLabelText('주택형 1 주택형 수정')).toHaveValue('26A 초안')
  // 복원 안내는 배너로 쌓이지 않고 상단 임시저장 상태 옆에 짧게 남는다.
  expect(within(screen.getByLabelText('검토 진행')).getByRole('status')).toHaveTextContent('최신 공고 값에 맞춰 복원함')
  fireEvent.click(screen.getByRole('button', { name: '안내 펼치기' }))
  expect(screen.getByRole('note', { name: '검산 결과' })).toHaveTextContent('26B 임대조건을 원문과 대조하세요.')
  api.applyJsonUpdate.mockRejectedValueOnce(new ManagementError('잘못된 요청', 400))
  await applyCorrection()
  await screen.findByText('잘못된 요청')
  expect(draftApi.deleteCorrectionDraft).not.toHaveBeenCalled()
  await applyCorrection()
  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  expect(screen.queryByText(/복원/)).not.toBeInTheDocument()
  await waitFor(() => expect(draftApi.deleteCorrectionDraft).toHaveBeenCalledWith('29', expect.any(Number)))
})

it('임시저장본을 복원하지 않고 새로 검토해 적용하면 고르지 않은 임시저장본도 지워 다시 권하지 않는다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft({ revision: 7 }))
  renderPage()
  expect(await screen.findByRole('region', { name: '임시저장한 작업' })).toBeVisible()
  await review()
  await screen.findByRole('heading', { name: '공급정보' })
  await applyCorrection()
  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  expect(screen.queryByRole('region', { name: '임시저장한 작업' })).not.toBeInTheDocument()
  await waitFor(() => expect(draftApi.deleteCorrectionDraft).toHaveBeenCalledWith('29', 7))
})

it('돌아와 이어 기다리는 중에 임시저장본을 복원하면 기다리기를 멈춰 늦게 온 추출 결과가 복원한 초안을 덮지 않는다', async () => {
  window.sessionStorage.setItem('pdf-extraction-job:29', '31')
  let signal: AbortSignal | undefined
  extractor.resumeExtraction.mockImplementation((_id: string, _jobId: number, _file: Blob, given: AbortSignal) => { signal = given; return new Promise(() => {}) })
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft())
  renderPage()
  await waitFor(() => expect(extractor.resumeExtraction).toHaveBeenCalledOnce())
  fireEvent.click(within(await screen.findByRole('region', { name: '임시저장한 작업' })).getByRole('button', { name: '임시저장본 복원' }))
  expect(await screen.findByRole('heading', { name: '공급정보' })).toBeVisible()
  expect(signal?.aborted).toBe(true)
  expect(window.sessionStorage.getItem('pdf-extraction-job:29')).toBeNull()
})

it('공급행으로 검토하던 이전 방식의 임시저장은 복원하지 않고 다시 시작한다고 알리며, 새 검토의 첫 임시저장이 그 초안을 덮어쓴다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue({ outdated: true, revision: 4 })
  renderPage()
  expect(await screen.findByText('이전 방식의 임시저장이라 복원하지 않고 다시 시작합니다. 응답을 다시 검토하면 새로 임시저장합니다.')).toBeVisible()
  expect(screen.queryByRole('region', { name: '임시저장한 작업' })).not.toBeInTheDocument()
  await review()
  await screen.findByRole('heading', { name: '공급정보' })
  fireEvent.click(screen.getByRole('button', { name: '임시저장' }))
  await waitFor(() => expect(draftApi.saveCorrectionDraft).toHaveBeenCalled())
  expect(draftApi.saveCorrectionDraft.mock.calls[0][1]).toMatchObject({ expectedRevision: 4, payload: { version: 4 } })
})

it('복원한 초안으로 검토하다 응답 준비로 돌아가도 다시 추출하지 않고 복원한 입력으로 돌아온다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft())
  renderPage()
  fireEvent.click(within(await screen.findByRole('region', { name: '임시저장한 작업' })).getByRole('button', { name: '임시저장본 복원' }))
  await screen.findByRole('heading', { name: '공급정보' })
  fireEvent.click(screen.getByRole('button', { name: 'PDF 다시 선택' }))
  expect(screen.getByRole('combobox', { name: '공고문 PDF' })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '추출 보기' }))
  fireEvent.click(await screen.findByRole('button', { name: '추출 결과 검토하기' }))
  await screen.findByRole('heading', { name: '공급정보' })
  openTypeValues(1)
  expect(screen.getByLabelText('주택형 1 주택형 수정')).toHaveValue('26A 초안')
  expect(extractor.extractAnnouncementPdf).not.toHaveBeenCalled()
})

it('공고가 그대로인 초안도 복원할 때 검토를 다시 만들어, 저장 당시 칸의 옛 상태·안내 대신 지금 규칙으로 보이고 고른 값은 이어 간다', async () => {
  const stored = storedDraft()
  // 초안을 저장한 뒤 검토 규칙이 바뀐 경우: 손대지 않은 주택형 2의 형명 칸에 그때의 상태와 안내가 저장돼 있다.
  stored.payload.review.rows[1].cells = stored.payload.review.rows[1].cells.map(cell => cell.field === 'name'
    ? { ...cell, state: 'notApplicable', note: '옛 규칙 안내', extracted: { ...cell.extracted, state: 'notApplicable', note: '옛 규칙 안내' } } : cell)
  draftApi.loadCorrectionDraft.mockResolvedValue(stored)
  renderPage()
  fireEvent.click(within(await screen.findByRole('region', { name: '임시저장한 작업' })).getByRole('button', { name: '임시저장본 복원' }))
  await screen.findByRole('heading', { name: '공급정보' })
  openTypeValues(1)
  expect(screen.getByLabelText('주택형 1 주택형 수정')).toHaveValue('26A 초안')
  openTypeValues(2)
  for (const button of screen.getAllByRole('button', { name: /^같음·해당 없음 \d+개 보기$/ })) fireEvent.click(button)
  expect(screen.getByRole('group', { name: '주택형 2 주택형 반영 방법' })).toBeVisible()
  expect(screen.queryByText('옛 규칙 안내')).not.toBeInTheDocument()
})

it('저장된 초안을 폐기하면 그 revision으로 지우고 새 작업을 첫 저장으로 시작한다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft())
  extracts(JSON.stringify(fixtures.hansville.extraction))
  renderPage()
  fireEvent.click(within(await screen.findByRole('region', { name: '임시저장한 작업' })).getByRole('button', { name: '임시저장본 폐기' }))
  await waitFor(() => expect(draftApi.deleteCorrectionDraft).toHaveBeenCalledWith('29', 4))
  await review()
  await screen.findByRole('heading', { name: '공급정보' })
  fireEvent.click(screen.getByRole('button', { name: '임시저장' }))
  await waitFor(() => expect(draftApi.saveCorrectionDraft).toHaveBeenCalled())
  expect(draftApi.saveCorrectionDraft.mock.calls[0][1].expectedRevision).toBeNull()
})

it.each([['같은 요청을 다시 보내 409(ADMIN_DATA_CONFLICT)를 받으면', false], ['저장 응답을 잃은 뒤 최신값을 비교하면', true]])('%s 이미 반영됐는지 알리고 임시저장을 지운다', async (_, lost) => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft({ revision: 7 }))
  await open()
  let sent: JsonUpdateInput | undefined
  api.applyJsonUpdate.mockImplementationOnce(async (_id: string, input: JsonUpdateInput) => { sent = input; throw lost ? new TypeError('network') : new ManagementError('이미 처리한 요청입니다.', 409, {}, 'ADMIN_DATA_CONFLICT') })
  // 최신값에 공급표·기본정보·일정이 모두 이 요청대로 들어 있다.
  api.loadJsonWorkspace.mockImplementation(async () => {
    const data = structuredClone(workspace.detail.data) as Record<string, unknown>
    for (const field of sent!.fields) {
      if (field === 'receptionPlaces') data[field] = sent!.document.receptionPlaces
      else data[field] = sent!.document.announcement[field]
    }
    const events = sent!.schedules.map((selection, at) => ({ id: selection.existingId ?? 9000 + at, data: sent!.document.schedules[selection.inputIndex], complexName: null }))
    return { ...workspace, detail: { ...workspace.detail, data }, events, supply: { ...workspace.supply, sheet: sent!.correction.sheet as unknown as SupplySheet } }
  })
  await applyCorrection()
  if (lost) fireEvent.click(await screen.findByRole('button', { name: '입력을 유지하고 최신값 비교' }))
  expect(await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })).toBeVisible()
  expect(screen.getByText('이 보정은 이미 반영돼 있습니다. 같은 요청을 다시 저장하지 않았습니다.')).toBeVisible()
  expect(api.applyJsonUpdate).toHaveBeenCalledOnce()
  expect(draftApi.deleteCorrectionDraft).toHaveBeenCalled()
  const saves = draftApi.saveCorrectionDraft.mock.calls.length
  await new Promise(resolve => setTimeout(resolve, 1700))
  expect(draftApi.saveCorrectionDraft).toHaveBeenCalledTimes(saves)
})

it('409(ADMIN_DATA_CONFLICT) 뒤 공급표는 같아도 고른 기본정보·일정이 최신값에 없으면 반영됐다고 하지 않는다', async () => {
  await open()
  let sent: JsonUpdateInput | undefined
  api.applyJsonUpdate.mockImplementationOnce(async (_id: string, input: JsonUpdateInput) => { sent = input; throw new ManagementError('이미 처리한 요청입니다.', 409, {}, 'ADMIN_DATA_CONFLICT') })
  api.loadJsonWorkspace.mockImplementation(async () => ({ ...workspace, supply: { ...workspace.supply, sheet: sent!.correction.sheet as unknown as SupplySheet } }))
  await applyCorrection()
  expect(sent!.fields.length + sent!.schedules.length).toBeGreaterThan(0)
  expect(await screen.findByRole('alert')).toHaveTextContent('이 변경은 반영되지 않았습니다')
})

it('409(ADMIN_DATA_CONFLICT) 뒤 최신값에 이 변경이 없으면 반영되지 않았다고 알리고 다시 비교하게 한다', async () => {
  await open()
  manual('주택형 1', '주택형')
  fireEvent.change(screen.getByRole('textbox', { name: '주택형 1 주택형 수정' }), { target: { value: '26A 새 표기' } })
  api.applyJsonUpdate.mockRejectedValueOnce(new ManagementError('이미 처리한 요청입니다.', 409, {}, 'ADMIN_DATA_CONFLICT'))
  await applyCorrection()
  expect(await screen.findByRole('alert')).toHaveTextContent('이 변경은 반영되지 않았습니다')
  expect(screen.getByRole('button', { name: '입력을 유지하고 최신값 비교' })).toBeEnabled()
})

it('미확정 공고 저장(공개)이 충돌하고 공급표만 같으면 완료 처리하거나 초안을 지우지 않는다', async () => {
  api.loadJsonWorkspace.mockResolvedValue(unconfirmedWorkspace())
  api.previewJsonUpdate.mockResolvedValue(previewResult({ publishes: true }))
  await open()
  const release = screen.getByRole('region', { name: '공개 전 확인' })
  fireEvent.change(within(release).getByLabelText('공급 유형'), { target: { value: 'NATIONAL_RENTAL' } })
  fireEvent.change(within(release).getByLabelText('모집 유형'), { target: { value: 'WAITLIST' } })
  let sent: JsonUpdateInput | undefined
  api.applyJsonUpdate.mockImplementationOnce(async (_id: string, input: JsonUpdateInput) => {
    sent = input
    throw new ManagementError('현재값이 변경되었습니다.', 409, {}, 'ADMIN_DATA_CONFLICT')
  })
  api.loadJsonWorkspace.mockImplementation(async () => ({ ...unconfirmedWorkspace(),
    supply: { ...workspace.supply, sheet: sent!.correction.sheet as unknown as SupplySheet } }))

  await applyCorrection()

  await screen.findByRole('button', { name: '입력을 유지하고 최신값 비교' })
  expect(screen.queryByRole('heading', { name: '공고를 공개했습니다.' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '입력을 유지하고 최신값 비교' })).toBeEnabled()
  expect(draftApi.deleteCorrectionDraft).not.toHaveBeenCalled()
})

it('미확정 공고 저장(공개) 응답을 잃고 공급표만 같으면 재조회 뒤에도 성공을 추정하지 않는다', async () => {
  api.loadJsonWorkspace.mockResolvedValue(unconfirmedWorkspace())
  api.previewJsonUpdate.mockResolvedValue(previewResult({ publishes: true }))
  await open()
  const release = screen.getByRole('region', { name: '공개 전 확인' })
  fireEvent.change(within(release).getByLabelText('공급 유형'), { target: { value: 'NATIONAL_RENTAL' } })
  fireEvent.change(within(release).getByLabelText('모집 유형'), { target: { value: 'WAITLIST' } })
  let sent: JsonUpdateInput | undefined
  api.applyJsonUpdate.mockImplementationOnce(async (_id: string, input: JsonUpdateInput) => {
    sent = input
    throw new Error('응답 유실')
  })
  api.loadJsonWorkspace.mockImplementation(async () => ({ ...unconfirmedWorkspace(),
    supply: { ...workspace.supply, sheet: sent!.correction.sheet as unknown as SupplySheet } }))

  await applyCorrection()
  fireEvent.click(await screen.findByRole('button', { name: '입력을 유지하고 최신값 비교' }))

  expect(await screen.findByText(/최신 저장값을 불러왔습니다. 수동 입력은 유지했습니다/)).toBeVisible()
  expect(screen.queryByText(/최신 저장값에 이 보정이 이미 반영/)).not.toBeInTheDocument()
  expect(draftApi.deleteCorrectionDraft).not.toHaveBeenCalled()
})

it('단지 공급표는 함께 모집하는 주택형의 모집수를 미확인으로 보이지 않고, 단지 주택타입 패널에서 기존 주택형을 고른 행에 연결해도 패널을 닫았다 열면 그대로다', async () => {
  await open()
  // 병합 모집(26A·26B 함께 모집 170)만 있는 단지는 모집 합을 170으로 보이고 미확인으로 두지 않는다.
  const complex = screen.getByRole('region', { name: '익산한스빌 공급정보' })
  expect(complex).toHaveTextContent('모집 합 170')
  const table = within(complex).getByRole('table', { name: '익산한스빌 공급표' })
  expect(within(table).getByRole('textbox', { name: '26A 함께 쓰는 모집 수' })).toHaveValue('170')
  openTypeValues(1)
  fireEvent.click(screen.getByRole('button', { name: '단지 주택타입 보기' }))
  const panel = screen.getByRole('complementary', { name: '익산한스빌 주택타입' })
  const types = within(panel).getAllByRole('listitem')
  expect(types[1]).toHaveTextContent('단지 정보 · 건설호수486세대')
  expect(types[1]).toHaveTextContent('이번 공고 · 모집수없음')
  expect(within(panel).getByRole('heading', { name: '새 주택타입 생성' })).toBeVisible()
  fireEvent.click(within(panel).getByRole('button', { name: '26 · 전용 26.4673㎡를 주택형 1에 연결' }))
  expect(screen.getByRole('combobox', { name: '주택형 1 연결 주택타입 수정' })).toHaveValue('10352')
  fireEvent.click(within(panel).getByRole('button', { name: '주택타입 패널 닫기' }))
  expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '단지 주택타입 보기' }))
  expect(within(screen.getByRole('complementary')).getByText('주택형 1에 연결함')).toBeVisible()
  expect(screen.getByRole('combobox', { name: '주택형 1 연결 주택타입 수정' })).toHaveValue('10352')
})

it('검토 탭은 공급정보·일정·접수처와 신청자격 초안만 두고, 공급정보는 단지마다 공급표를 두며 미해결 이동이 단지 정하기로 간다', async () => {
  await open(JSON.stringify(fixtures.gwangju.extraction))
  const tabs = within(screen.getByRole('tablist', { name: 'PDF 보정 영역' })).getAllByRole('tab')
  expect(tabs.map(tab => tab.textContent?.split(' · ')[0])).toEqual(['공급정보', '일정', '접수처·기본정보', '신청자격'])
  expect(tabs[0]).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByRole('tabpanel')).toHaveAccessibleName(tabs[0].textContent!)
  // 단지를 고르는 상자 없이 PDF 단지마다 공급표 하나를 모두 보인다.
  expect(screen.queryByRole('combobox', { name: '단지' })).not.toBeInTheDocument()
  expect(['첨단H-1BL', '첨단H-2BL', '첨단H-3BL'].map(name => within(screen.getByRole('region', { name: `${name} 공급정보` })).getAllByRole('rowheader').length)).toEqual([1, 2, 4])
  // 미해결 이동은 첫 확인 항목으로 가고, 그 행은 단지를 아직 정하지 않았으므로 단지 정하기로 간다(상태 배지와 같은 규칙).
  fireEvent.click(screen.getByRole('button', { name: /^미해결 \d+개/ }))
  expect(document.activeElement).toHaveAttribute('data-review-id', 'complex:첨단H-1BL')
  fireEvent.click(screen.getByRole('button', { name: /^미해결 \d+개/ }))
  expect(document.activeElement).not.toHaveAttribute('data-review-id', 'complex:첨단H-1BL')
  fireEvent.keyDown(screen.getByRole('tab', { name: /^공급정보/ }), { key: 'ArrowRight' })
  expect(screen.getByRole('tab', { name: /^일정/ })).toHaveAttribute('aria-selected', 'true')
  expect(screen.queryByRole('button', { name: '다음 확인할 칸' })).not.toBeInTheDocument()
  expect(screen.queryByRole('region', { name: '첨단H-1BL 공급정보' })).not.toBeInTheDocument()
})

it('단지를 정하지 않은 주택형 칸은 저장하려면 단지를 정해야 한다고 알리고, 확인할 것이 있는 주택형 값 버튼은 그것을 알리며, 미해결 이동은 확인 필요 필터에서도 단지 정하기로 간다', async () => {
  await open(JSON.stringify(fixtures.gwangju.extraction))
  const headers = screen.getAllByRole('rowheader')
  expect(headers).toHaveLength(7)
  // 이 공고의 주택형은 모두 새로 더할 행이라 단지를 아직 정하지 않았다.
  for (const header of headers) expect(header).toHaveTextContent('단지를 정해야 저장됩니다')
  // 확인할 것이 남은 주택형만 버튼 이름으로 알린다.
  expect(headers.map(header => !!within(header).queryByRole('button', { name: '주택형명 확인' }))).toEqual(
    [false, false, true, false, false, false, true])
  fireEvent.click(within(screen.getByRole('group', { name: '검토 항목 필터' })).getByRole('button', { name: /^확인 필요/ }))
  fireEvent.click(screen.getByRole('button', { name: /^미해결 \d+개/ }))
  // 단지 정하기는 확인 필요 필터에서도 보이므로 필터를 끄지 않는다.
  expect(within(screen.getByRole('group', { name: '검토 항목 필터' })).getByRole('button', { name: /^확인 필요/ })).toHaveAttribute('aria-pressed', 'true')
  expect(document.activeElement).toHaveAttribute('data-review-id', 'complex:첨단H-1BL')
})

it('확인 필요 필터에서 다음 확인할 칸은 확인할 칸을 차례로 빠짐없이 옮겨 가고, 공급정보의 확인이 끝나면 다음 탭으로 간다', async () => {
  // 이 공고문을 이미 반영해 모든 주택형이 단지에 연결된 공고라 단지 정하기 없이 칸 확인만 남는다.
  const linked = scenario('gwangju', undefined, extracted => savedSheet(extracted, { id: 3055, name: '첨단' })).workspace
  api.loadJsonWorkspace.mockResolvedValue({ ...linked, detail: { ...linked.detail, attachments: workspace.detail.attachments } })
  await open(JSON.stringify(fixtures.gwangju.extraction))
  fireEvent.click(within(screen.getByRole('group', { name: '검토 항목 필터' })).getByRole('button', { name: /^확인 필요/ }))
  // 확인할 칸이 든 주택형만 남는다.
  expect(screen.getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)).toEqual(['39(창업인)', '16(대학생,청년)'])
  expect(screen.getByRole('status')).toHaveTextContent('확인할 것 4개')
  // 공급표에서는 줄이 아니라 그 줄에서 답이 남은 칸에 초점이 간다.
  const at = () => {
    const active = document.activeElement
    if (!active?.matches('td [data-pending]')) return active?.getAttribute('data-review-id')
    return active.closest('tr')?.querySelector('[data-review-id^="target:"]')?.getAttribute('data-review-id')
  }
  const next = () => { fireEvent.click(screen.getByRole('button', { name: '다음 확인할 칸' })); return at() }
  expect([next(), next(), next(), next()]).toEqual(['target:0:1', 'target:0:2', 'target:3:1', 'target:3:2'])
  expect(next()).toBe('schedule:3')
  expect(screen.getByRole('heading', { name: '일정' })).toBeVisible()
  // 마지막 확인 다음에는 처음 확인으로 돌아가 공급정보 탭을 다시 연다.
  fireEvent.click(screen.getByRole('button', { name: /^미해결 \d+개/ }))
  expect(document.activeElement).toHaveAttribute('data-pending')
  expect(at()).toBe('target:0:1')
  expect(next()).toBe('target:0:2')
  expect(document.activeElement).toHaveAttribute('data-pending')
})

it('보증금 칸을 고른 채 공고문의 금액을 누르면 그 칸에 넣고, 보던 공고문 자리를 옮기지 않는다', async () => {
  await open()
  // 칸을 고르면 검토표에 hidden이 붙는다. 넓은 화면은 CSS가 두 영역을 함께 보이므로, 칸의 자리를 보이는 곳으로 정해 넓은 화면을 흉내 낸다.
  const deposit = () => screen.getAllByRole<HTMLInputElement>('textbox', { name: / 보증금$/, hidden: true })[0]
  act(() => deposit().focus())
  const shown = await screen.findByText('PDF 5쪽 · 강조 4,076,000'), moved = shown.getAttribute('data-nonce')
  // 실제 PDF 글자 층은 이 시험에서 그리지 않아 공고문 창에 직접 넣는다. 금액 하나만 있어 자리는 모두 같다.
  const pane = document.querySelector<HTMLElement>('[data-pane=pdf]')!, layer = document.createElement('div')
  layer.className = 'textLayer'; layer.tabIndex = 0
  layer.innerHTML = '<span>임대보증금(천원)</span><span>12,920</span>'
  pane.append(layer)
  const box = { left: 0, right: 30, top: 0, bottom: 10, height: 10 } as DOMRect, nowhere = { ...box, top: 500, bottom: 510 } as DOMRect
  vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) { return this === layer.lastElementChild ? box : nowhere })
  Range.prototype.getBoundingClientRect = () => box
  try {
    // 누르면 초점이 먼저 공고문으로 옮겨 간다.
    act(() => layer.focus())
    expect(deposit()).not.toHaveFocus()
    fireEvent.click(layer.lastElementChild!, { clientX: 5, clientY: 5 })
  } finally { Reflect.deleteProperty(Range.prototype, 'getBoundingClientRect') }

  expect(deposit()).toHaveValue('12,920,000')
  expect(deposit()).toHaveFocus()
  expect(screen.getByText('PDF 5쪽 · 강조 4,076,000')).toHaveAttribute('data-nonce', moved)
})

it('표의 칸에 포커스하면 PDF가 그 칸의 근거 쪽으로 옮겨 강조한다', async () => {
  await open(JSON.stringify(fixtures.gwangju.extraction))
  const table = within(screen.getByRole('region', { name: '첨단H-3BL 공급정보' })).getByRole('table', { name: '첨단H-3BL 공급표' })
  fireEvent.focus(within(table).getAllByRole('textbox', { name: / 보증금$/ }).at(-1)!)
  // 좁은 화면에서는 PDF 영역이 자동으로 열린다.
  expect(await screen.findByText(/^PDF \d+쪽 · 강조 (?!없음)/)).toBeVisible()
})

it('단지 찾기가 실패하면 단지 정하기에 알리고, 다시 찾으면 찾은 단지로 연결한다', async () => {
  const base = unconfirmedWorkspace()
  api.loadJsonWorkspace.mockResolvedValue({ ...base, supply: { ...base.supply, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } } })
  management.requestManagementApi.mockRejectedValueOnce(new ManagementError('입력값을 확인하세요.', 400, {}, 'VALIDATION_FAILED'))
  await open()
  const failed = await screen.findByRole('group', { name: '단지 찾기 실패' })
  management.requestManagementApi.mockResolvedValue({ missingFromSheet: [], complexes: [{ sheetName: '익산한스빌', name: '익산한스빌', address: null, totalHouseholdCount: null, agencyComplex: null, outcome: 'LINKED', housingComplexId: 3055, housingComplexName: '익산한스빌', reason: null,
    candidates: [{ housingComplexId: 3055, name: '익산한스빌', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }] }] })
  fireEvent.click(within(failed).getByRole('button', { name: '다시 찾기' }))
  expect(await within(screen.getByRole('group', { name: 'PDF 단지 익산한스빌' })).findByText('자동 연결')).toBeVisible()
  expect(screen.queryByRole('group', { name: '단지 찾기 실패' })).not.toBeInTheDocument()
})

it('제목으로 분명한 공급·모집 유형은 미리 고르고 제목으로 골랐다고 밝히며, 다르게 고르면 그 값을 쓴다', async () => {
  const initial = unconfirmedWorkspace()
  api.loadJsonWorkspace.mockResolvedValue({ ...initial, detail: { ...initial.detail, data: { ...initial.detail.data, name: '익산한스빌 국민임대주택 예비입주자 모집' } } })
  await open()
  const recruitment = screen.getByLabelText<HTMLSelectElement>('모집 유형')
  expect(within(screen.getByRole('region', { name: '공개 전 확인' })).getByLabelText('공급 유형')).toHaveValue('NATIONAL_RENTAL')
  expect([recruitment.value, recruitment.selectedOptions[0].text]).toEqual(['WAITLIST', expect.stringMatching(/제목 기준/)])
  fireEvent.change(recruitment, { target: { value: 'NEW' } })
  expect([recruitment.value, recruitment.selectedOptions[0].text]).toEqual(['NEW', expect.not.stringMatching(/제목 기준/)])
})
it('미확정 공고의 필수값 누락은 미해결로 표시하고 해당 칸으로 안내해 서버에 보내지 않는다', async () => {
  const initial = unconfirmedWorkspace()
  // 제목으로도 공급유형과 모집 유형을 알 수 없는 공고다.
  const empty = { ...initial, detail: { ...initial.detail, data: { ...initial.detail.data, name: '입주자 모집 공고', applicationStartDate: null, applicationEndDate: null, winnerAnnouncementDate: null } } }
  api.loadJsonWorkspace.mockResolvedValue(empty)
  const sample = fixtures.hansville.extraction
  const missing = { ...sample, data: { ...sample.data, announcement: { ...sample.data.announcement, applicationStartDate: null, applicationEndDate: null, winnerAnnouncementDate: null } } }
  await open(JSON.stringify(missing))
  expect(within(screen.getByRole('region', { name: '공개 전 확인' })).getByLabelText('공급 유형')).toHaveAttribute('aria-invalid', 'true')
  expect(screen.getByLabelText('모집 유형')).toHaveAttribute('aria-invalid', 'true')
  expect(screen.queryByText('확인 필요 없음')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('접수 시작일')
  expect(screen.getByRole('tab', { name: /접수처·기본정보/ })).toHaveAttribute('aria-selected', 'true')
  expect(api.previewJsonUpdate).not.toHaveBeenCalled()
})


it('제목을 편집 중에는 이전 값으로 공고를 적용하지 않고, 하단 저장은 새 이름으로 검토 초안을 저장한다', async () => {
  await open()
  openTypeValues(1)
  const detail = within(screen.getByRole('region', { name: '주택형 1 값' }))
  fireEvent.click(detail.getByRole('button', { name: /주택형명 수정$/ }))
  fireEvent.change(detail.getByLabelText('주택형명'), { target: { value: '26A 보정' } })
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(screen.getByText('편집 중인 주택형을 먼저 저장하거나 취소하세요.')).toBeVisible()
  expect(api.previewJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(detail.getByRole('button', { name: '저장' }))
  await waitFor(() => expect(draftApi.saveCorrectionDraft).toHaveBeenCalled())
  const row = draftApi.saveCorrectionDraft.mock.lastCall![1].payload.review.rows[0]
  expect(row.cells).toContainEqual(expect.objectContaining({ field: 'name', value: '26A 보정', selected: true }))
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})

it('기존 초안을 선택하기 전의 주택형 저장 요청이 폐기 후 편집을 즉시 저장하지 않는다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft())
  await open()
  openTypeValues(1)
  const detail = within(screen.getByRole('region', { name: '주택형 1 값' }))
  const save = detail.getByRole('button', { name: '저장' })
  fireEvent.click(save)
  fireEvent.click(screen.getByRole('button', { name: '임시저장본 폐기' }))
  await waitFor(() => expect(screen.getByRole('button', { name: '임시저장' })).toBeEnabled())
  manual('주택형 1', '주택형')
  expect(draftApi.saveCorrectionDraft).not.toHaveBeenCalled()
})

it('임시저장본을 복원할지 정하지 않은 동안에는 임시저장이 멈춘 이유를 알리고, 주택형 값은 고칠 수 있다', async () => {
  draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft({ revision: 7 }))
  await open()
  expect(screen.getByLabelText('검토 진행')).toHaveTextContent('임시저장 안 됨 · 위 임시저장본을 복원하거나 폐기하세요')
  openTypeValues(1)
  const detail = within(screen.getByRole('region', { name: '주택형 1 값' }))
  fireEvent.click(detail.getByRole('button', { name: /주택형명 수정$/ }))
  fireEvent.change(detail.getByLabelText('주택형명'), { target: { value: '26Z' } })
  fireEvent.click(detail.getByRole('button', { name: '저장' }))
  expect(await screen.findByRole('rowheader', { name: /26Z/ })).toBeVisible()
  expect(draftApi.saveCorrectionDraft).not.toHaveBeenCalled()
})
it('임시저장 중에는 주택형 저장도 막고 저장이 끝나면 다시 허용한다', async () => {
  let finish!: () => void
  draftApi.saveCorrectionDraft.mockImplementationOnce(() => new Promise(resolve => {
    finish = () => resolve({ revision: 1, updatedAt: new Date().toISOString() })
  }))
  await open()
  openTypeValues(1)
  const save = within(screen.getByRole('region', { name: '주택형 1 값' })).getByRole('button', { name: '저장' })
  fireEvent.click(screen.getByRole('button', { name: '임시저장' }))
  expect(save).toBeDisabled()
  const detail = within(screen.getByRole('region', { name: '주택형 1 값' }))
  fireEvent.click(detail.getByRole('button', { name: /주택형명 수정$/ }))
  const name = detail.getByLabelText('주택형명')
  fireEvent.change(name, { target: { value: '26A 수정 중' } })
  fireEvent.keyDown(name, { key: 'Enter' })
  expect(name).toBeVisible()
  expect(name).toHaveValue('26A 수정 중')
  finish()
  await waitFor(() => expect(save).toBeEnabled())
})

it('공급표가 비고 지금 공급정보도 없으면 적용을 막고 직접 입력을 바로 연다', async () => {
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, supply: { ...workspace.supply, sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } } })
  const data = structuredClone(fixtures.hansville.extraction)
  for (const rows of Object.values(data.data.supplySheet)) if (Array.isArray(rows)) rows.splice(0)
  await open(JSON.stringify(data))
  expect(screen.getByRole('button', { name: '보정 내용 적용' })).toBeDisabled()
  expect(screen.getByRole('group', { name: '단지 추가' })).toBeVisible()
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})

it('영향을 조회하면 단지 이름 변경을 표시하고 공급표를 고치면 이전 미리보기를 닫는다', async () => {
  api.previewJsonUpdate.mockResolvedValue(previewResult({ warnings: ['단지 이름 변경 예정'] }))
  await open()
  fireEvent.click(screen.getByRole('button', { name: '적용 영향 보기' }))
  expect(await screen.findByRole('region', { name: '적용 영향' })).toHaveTextContent('단지 이름 변경 예정')
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.change(screen.getByRole('textbox', { name: '26A 공급대상 1 이름' }), { target: { value: '청년' } })
  expect(screen.queryByRole('region', { name: '적용 영향' })).not.toBeInTheDocument()
})

it('신청자격 추출이 있으면 대조 전에는 저장하지 않고 요건과 해당 PDF 쪽을 검토한 다음 반영한다', async () => {
  const source = fixtures.hansville.extraction
  await open(JSON.stringify({ ...source, data: { ...source.data, eligibility: {
    common: { requirements: [{ kind: 'OTHER', asWritten: '납입인정 6회 이상' }] } } },
    evidence: [...source.evidence, { path: 'eligibility.common.requirements[0]', page: 3, quote: '납입인정 6회 이상' }] }))
  expect(screen.getByRole('tab', { name: '신청자격 · 확인 1' })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const originals = within(await screen.findByRole('region', { name: '신청자격 원문 대조' }))
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
  fireEvent.click(originals.getByText(/모든 신청자에게 적용/))
  expect(originals.getByText(/납입인정 6회 이상/)).toBeVisible()
  fireEvent.click(originals.getByRole('button', { name: 'PDF 3쪽' }))
  expect(screen.getByText(/PDF 3쪽 · 강조/)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '검토표 보기' }))
  fireEvent.click(originals.getByRole('checkbox'))
  expect(screen.getByRole('tab', { name: '신청자격' })).toBeVisible()
  await applyCorrection()
  expect(await screen.findByText('신청자격을 사용자 화면에 반영했습니다.')).toBeVisible()
})

it('전용면적이 다른 단지 주택타입에 연결할 때 별도로 취소하면 서버에 적용하지 않는다', async () => {
  matchingTypes.getMatchingHousingTypes.mockResolvedValue([{ id: 22, name: '26A', exclusiveArea: 26.53, supplyArea: null }])
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const dialog = await screen.findByRole('dialog', { name: /전용면적이 다른/ })
  expect(dialog).toHaveTextContent('26.5195㎡')
  expect(dialog).toHaveTextContent('26.53㎡')
  fireEvent.click(within(dialog).getByRole('button', { name: '취소' }))
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})

it('반올림하면 같은 전용면적이면 면적 차이를 묻지 않는다', async () => {
  matchingTypes.getMatchingHousingTypes.mockResolvedValue([{ id: 22, name: '26A', exclusiveArea: 26.52, supplyArea: null }])
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByRole('dialog', { name: '보정 내용을 적용할까요?' })).toBeVisible()
})

it('운영자가 유지한 전용면적과 연결할 타입의 면적을 비교한다', async () => {
  const sheet = structuredClone(workspace.supply.sheet)
  sheet.housingTypes[0] = { ...sheet.housingTypes[0], adminModified: true, exclusiveArea: 26.3, housingTypeId: 22 }
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, supply: { ...workspace.supply, sheet } })
  matchingTypes.getMatchingHousingTypes.mockResolvedValue([{ id: 22, name: '26A', exclusiveArea: 26.5195, supplyArea: null }])
  await open()
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  const dialog = await screen.findByRole('dialog', { name: /전용면적이 다른/ })
  expect(within(dialog).getAllByRole('row').slice(1).map(row => [...row.children].map(cell => cell.textContent).slice(1))).toEqual([['26.3㎡', '26A · 26.5195㎡', '0.2195㎡']])
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})

it('첨부 PDF보다 먼저 초안을 복원해도 신청자격 원문과 적용 전 대조 절차를 유지한다', async () => {
  let resolve!: (file: Blob) => void
  attachment.mockImplementationOnce(() => new Promise<Blob>(done => { resolve = done }))
  const draft = storedDraft()
  const source = fixtures.hansville.extraction
  draft.payload.text = JSON.stringify({ ...source, data: { ...source.data, eligibility: {
    common: { requirements: [{ kind: 'OTHER', asWritten: '납입인정 6회 이상' }] } } } })
  draftApi.loadCorrectionDraft.mockResolvedValue(draft)
  renderPage()
  fireEvent.click(await screen.findByRole('button', { name: '임시저장본 복원' }))
  await act(async () => resolve(new Blob()))
  fireEvent.click(await screen.findByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByRole('region', { name: '신청자격 원문 대조' })).toHaveTextContent('납입인정 6회 이상')
  expect(api.applyJsonUpdate).not.toHaveBeenCalled()
})

it('적용 결과는 이번 알림 발송을 단정하지 않고 공고별 기록의 처리 상태를 보여 준다', async () => {
  await open()
  const record = { notificationId: 1, userId: 2, announcementId: 29, title: '공고', deliveryStatus: 'SENT', deliveryId: 3,
    attempts: 1, errorCode: null, createdAt: '2026-10-22T01:02:03Z', nextAttemptAt: null, finishedAt: null, readAt: null,
    deleted: false, expiresAt: '2026-11-22T01:02:03Z' }
  management.requestManagementApi.mockImplementation(async (path: string) => path.includes('notification-deliveries?announcementId=29')
    ? { items: [record, { ...record, notificationId: 2, deliveryStatus: 'FAILED' }], totalElements: 2, totalPages: 1, page: 0 } : undefined)
  await applyCorrection()
  expect(await screen.findByText(/푸시 제공자 접수 1건 · 발송 실패 1건/)).toBeVisible()
  expect(screen.getByRole('link', { name: '전체 발송 기록' })).toHaveAttribute('href', '/admin/notification-deliveries?announcementId=29')
})

/** PDF에서 공급표를 읽지 못한 추출 결과 */
function withoutSupply() {
  const data = structuredClone(fixtures.hansville.extraction)
  for (const rows of Object.values(data.data.supplySheet)) if (Array.isArray(rows)) rows.splice(0)
  return JSON.stringify(data)
}
it('공급표가 없는 정정공고는 이미 확정한 공급정보를 지우지 않고 일정만 적용한다', async () => {
  await open(withoutSupply())
  expect(screen.getByText(/지금 공급정보를 그대로 둡니다/)).toBeVisible()
  expect(screen.getByText('지금 공급정보 유지')).toBeVisible()
  expect(screen.queryByText('공급정보 직접 입력 필요')).not.toBeInTheDocument()
  await applyCorrection()
  await screen.findByRole('heading', { name: '공고 보정을 적용했습니다.' })
  const sent = (api.applyJsonUpdate.mock.calls[0][1] as JsonUpdateInput).correction.sheet
  expect(sent.housingTypes.map(type => type.id)).toEqual([1, 2])
  expect(sent.cells).toHaveLength(workspace.supply.sheet.cells.length)
  expect(sent.quotas).toHaveLength(workspace.supply.sheet.quotas.length)
})

it('전용면적을 읽지 못한 주택형은 기존 주택타입에 연결하면 적용하고, 새 주택타입이면 면적을 묻는다', async () => {
  const data = structuredClone(fixtures.hansville.extraction) as unknown as { data: { supplySheet: { housingTypes: { exclusiveArea: number | null }[] } } }
  data.data.supplySheet.housingTypes[0].exclusiveArea = null
  const sheet = structuredClone(workspace.supply.sheet)
  sheet.housingTypes[0] = { ...sheet.housingTypes[0], exclusiveArea: null, housingTypeId: null }
  api.loadJsonWorkspace.mockResolvedValue({ ...workspace, supply: { ...workspace.supply, sheet } })
  matchingTypes.getMatchingHousingTypes.mockResolvedValue([{ id: 22, name: '다른 이름', exclusiveArea: 26.5195, supplyArea: null }])
  await open(JSON.stringify(data))
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByText(/전용면적을 입력하거나 기존 주택타입에 연결하세요/)).toBeVisible()
  expect(api.previewJsonUpdate).not.toHaveBeenCalled()
  fireEvent.change(screen.getAllByRole('combobox', { name: /연결 주택타입$/ })[0], { target: { value: '22' } })
  await applyCorrection()
  const sent = (api.applyJsonUpdate.mock.calls[0][1] as JsonUpdateInput).correction.sheet.housingTypes[0]
  expect(sent).toMatchObject({ housingTypeId: 22, exclusiveArea: null })
})

it.each(['초안', '이전 결과'])('%s 검토에 쓴 PDF가 지금 PDF와 달라 막혀도 안내대로 그 파일을 열면 고친 값을 그대로 이어 적용한다', async source => {
  const used = 'a'.repeat(64)
  extractor.loadLatestExtraction.mockResolvedValue(savedResult(used))
  if (source === '초안') draftApi.loadCorrectionDraft.mockResolvedValue(storedDraft({ pdfSha256: used }))
  renderPage()
  if (source === '초안') fireEvent.click(await screen.findByRole('button', { name: '임시저장본 복원' }))
  else {
    fireEvent.click(await screen.findByRole('button', { name: '이전 결과 불러오기' }))
    await review(false)
  }
  await screen.findByRole('heading', { name: '공급정보' })
  manual('주택형 1', '주택형')
  fireEvent.change(screen.getByLabelText('주택형 1 주택형 수정'), { target: { value: '26A 고침' } })
  fireEvent.click(screen.getByRole('button', { name: '보정 내용 적용' }))
  expect(await screen.findByText(/이전 추출과 현재 PDF가 다릅니다/)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: 'PDF 다시 선택' }))
  // 엉뚱한 파일을 먼저 골라도 검토를 버리지 않는다.
  extractor.pdfSha256.mockResolvedValue('b'.repeat(64))
  const choose = (name: string) => fireEvent.change(screen.getByLabelText('내 PC에서 PDF 고르기'), { target: { files: [new File(['%PDF'], name, { type: 'application/pdf' })] } })
  await act(async () => choose('다른 공고문.pdf'))
  expect(screen.getByRole('button', { name: '추출 결과 검토하기' })).toBeDisabled()
  extractor.pdfSha256.mockResolvedValue(used)
  await act(async () => choose('지난 공고문.pdf'))
  expect(await screen.findByText('검토하던 내용이 있습니다')).toBeVisible()
  await review(false)
  openTypeValues(1)
  expect(screen.getByLabelText('주택형 1 주택형 수정')).toHaveValue('26A 고침')
  await applyCorrection()
  expect((api.applyJsonUpdate.mock.calls[0][1] as JsonUpdateInput).correction.sheet.housingTypes[0].name).toBe('26A 고침')
})

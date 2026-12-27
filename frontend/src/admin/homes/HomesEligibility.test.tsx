import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { requestManagementApi } from '../management/api'
import type { ManagementDetailData } from '../management/managementContract'
import { pdfSha256 } from '../announcement-pdf/extractionApi'
import { HomesEligibility } from './HomesEligibility'

vi.mock('../management/api', async original => ({ ...(await original<typeof import('../management/api')>()), requestManagementApi: vi.fn() }))
const pdf = new Blob(['공고문'], { type: 'application/pdf' })
vi.mock('../../housing/announcementAttachments', () => ({ loadAnnouncementAttachment: vi.fn(async () => pdf) }))
const request = vi.mocked(requestManagementApi)

const RULES = '/api/admin/announcements/9/basic-comparison-rule-set', PDFS = '/api/admin/announcements/9/pdf-extractions'
const result = { json: JSON.stringify({ data: { eligibility: { common: { requirements: [{ kind: 'NO_HOUSE', asWritten: '무주택자' }] }, targets: [], exclusions: [] } } }),
  pages: [2], totalPages: 15, warnings: [], usage: { promptTokens: 1, outputTokens: 1, thinkingTokens: null } }
const check = { id: 'common-1', label: '무주택자', rule: { operator: 'EQUALS', field: 'FAMILY_OWNS_HOUSE', expected: 'false', minimum: null, maximum: null, regions: [], incomeLimit: null, children: [] },
  appliesWhen: null, fallbackGuidanceId: null, evidenceIds: [] }
const content = { metadata: { referenceDate: '2026-09-30', reviewStatus: 'REVIEWED', scopeNote: '' }, evidences: [], supplyUnits: [], paths: [], options: [], guidances: [],
  commonChecks: [check], qualifications: [] }
let sha: string, stored: boolean, published: Record<string, unknown> | null, job: Record<string, unknown>

beforeEach(async () => {
  sha = await pdfSha256(pdf); stored = false; published = null; job = { status: 'SUCCEEDED', extraction: result }
  window.sessionStorage.clear(); request.mockReset()
  request.mockImplementation(async (path, method = 'GET') => {
    if (path === `${PDFS}/latest`) return stored ? { fileName: '모집공고문.pdf', pdfSha256: sha, createdAt: '2026-12-27T05:00:00Z', extraction: result } : null
    if (path.startsWith(PDFS)) {
      stored = job.status === 'SUCCEEDED'
      if (path.endsWith('/cancel')) return { jobId: 5, fileName: '모집공고문.pdf', pdfSha256: sha, status: 'FAILED', failure: { code: 'CANCELLED', message: '관리자가 추출을 취소했습니다.' } }
      return { jobId: 5, fileName: '모집공고문.pdf', pdfSha256: sha, ...job }
    }
    if (path.endsWith('/draft/from-extraction') && method === 'POST') return { ruleSet: { id: 7, revision: 1, status: 'PUBLISHED', content }, published: true, notices: ['임대료 구분을 확인해 주세요.'] }
    if (path.includes('/draft/from-extraction/preview')) return content
    if (path === `${RULES}/published`) return published
    return null
  })
})

function open(over: { housingTypes?: object[] } = {}) {
  const onOpenHomes = vi.fn()
  const detail = { summary: { deleted: false }, data: {}, supplySheet: { housingTypes: over.housingTypes ?? [{}] }, attachments: [
    { attachmentId: 3, fileName: '주택목록.xlsx', fileType: 'REFERENCE', fileUrl: '' }, { attachmentId: 4, fileName: '모집공고문.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }] }
  render(<MemoryRouter><HomesEligibility id="9" detail={detail as unknown as ManagementDetailData} onOpenHomes={onOpenHomes} /></MemoryRouter>)
  return onOpenHomes
}
const calls = (method: string) => request.mock.calls.filter(call => call[1] === method).map(call => [call[0], call[2]])

it('공고문을 읽으면 바뀔 조건을 먼저 보이고, 반영을 눌러야 저장한다', async () => {
  open()
  expect(await screen.findByText('약 1~3분 소요 · 추출 비용 발생')).toBeVisible()
  expect(screen.queryByRole('button', { name: '신청자격 반영하기' })).toBeNull()

  fireEvent.click(screen.getByRole('button', { name: '공고문 읽기' }))

  expect(await screen.findByText('반영하면 아래 조건과 저장된 공급정보로 신청자격이 만들어져 사용자 화면에 곧바로 반영됩니다.')).toBeVisible()
  expect(within(screen.getByRole('region', { name: '모든 신청자에게 적용' })).getByText(/무주택자/)).toBeVisible()
  expect(calls('POST')).toEqual([[`${PDFS}/attachments/4`, undefined]])

  fireEvent.click(screen.getByRole('button', { name: '신청자격 반영하기' }))

  expect(await screen.findByText('신청자격을 사용자 화면에 반영했습니다.')).toBeVisible()
  expect(screen.getByText('임대료 구분을 확인해 주세요.')).toBeVisible()
  expect(calls('POST').at(-1)).toEqual([`${RULES}/draft/from-extraction`, { pdfSha256: sha, expectedRevision: 0 }])
})

it('이미 읽은 공고문이 있으면 비용을 들여 다시 읽지 않고 그 결과를 쓴다', async () => {
  stored = true
  open()

  expect(await screen.findByRole('button', { name: '신청자격 반영하기' })).toBeEnabled()
  expect(screen.getByRole('button', { name: '공고문 다시 읽기' })).toBeEnabled()
  expect(calls('POST')).toEqual([])
})

it('기다리는 작업을 취소하면 다시 읽을 수 있다', async () => {
  job = { status: 'PENDING' }
  open()
  fireEvent.click(await screen.findByRole('button', { name: '공고문 읽기' }))

  fireEvent.click(await screen.findByRole('button', { name: '읽기 취소' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('관리자가 추출을 취소했습니다.')
  expect(screen.getByRole('button', { name: '공고문 읽기' })).toBeEnabled()
})

it('화면을 떠났다 돌아오면 앞서 넣은 작업을 이어서 기다린다', async () => {
  window.sessionStorage.setItem('pdf-extraction-job:9', '5')
  open()

  expect(await screen.findByRole('button', { name: '신청자격 반영하기' })).toBeEnabled()
  expect(calls('POST')).toEqual([])
  expect(window.sessionStorage.getItem('pdf-extraction-job:9')).toBeNull()
})

it('주택목록을 저장하기 전에는 공고문을 읽지 않고 주택목록으로 보낸다', async () => {
  const onOpenHomes = open({ housingTypes: [] })
  expect(screen.queryByRole('button', { name: '공고문 읽기' })).toBeNull()

  fireEvent.click(screen.getByRole('button', { name: '주택목록으로 이동' }))

  await waitFor(() => expect(onOpenHomes).toHaveBeenCalledOnce())
})

it('이미 반영한 공고문을 다시 읽으면 바뀔 조건을 보이고, 확인을 받은 뒤에만 덮어쓴다', async () => {
  published = { id: 7, revision: 3, status: 'PUBLISHED', updatedAt: '2026-12-26T05:00:00Z', content: { ...content, commonChecks: [{ ...check, label: '예전 조건' }] } }
  open()
  expect(await screen.findByText(/예전 조건/)).toBeVisible()

  fireEvent.click(await screen.findByRole('button', { name: '공고문 읽기' }))

  expect(await screen.findByText('반영하면 아래 조건으로 신청자격이 바뀝니다.')).toBeVisible()
  expect(within(screen.getByRole('region', { name: '모든 신청자에게 적용' })).getByText(/무주택자/)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: 'PDF 추출로 다시 반영' }))
  expect(calls('POST')).toEqual([[`${PDFS}/attachments/4`, undefined]])
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: '다시 반영' }))

  expect(await screen.findByText('신청자격을 사용자 화면에 반영했습니다.')).toBeVisible()
  expect(calls('POST').at(-1)?.[0]).toBe(`${RULES}/draft/from-extraction`)
})

it('공고문을 읽지 못하면 이유를 알리고 다시 읽을 수 있게 한다', async () => {
  job = { status: 'FAILED', failure: { code: 'MODEL_ERROR', message: '모델 응답을 읽지 못했습니다.' } }
  open()

  fireEvent.click(await screen.findByRole('button', { name: '공고문 읽기' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('모델 응답을 읽지 못했습니다.')
  expect(screen.getByRole('button', { name: '공고문 읽기' })).toBeEnabled()
  expect(window.sessionStorage.getItem('pdf-extraction-job:9')).toBeNull()
})

import { afterEach, beforeAll, beforeEach, expect, test, vi } from 'vitest'

const mocks = vi.hoisted(() => ({ request: vi.fn() }))
vi.mock('../management/api', async original => ({ ...await original<typeof import('../management/api')>(), requestManagementApi: mocks.request }))

import { ManagementError } from '../management/api'
import { JOB_POLL_MS, JOB_WAIT_LIMIT_MS, NOT_STARTED_NOTICE_MS, cancelExtraction, extractAnnouncementPdf, pdfSha256, preferredPdf, resumeExtraction } from './extractionApi'

const PATH = '/api/admin/announcements/29/pdf-extractions'
const extraction = { json: '{"data":{}}', pages: [1, 3], totalPages: 9, warnings: [], usage: { promptTokens: 10, outputTokens: 5, thinkingTokens: null } }
const pdf = new Blob(['%PDF'])
let sha = ''
const job = (status: string, more: Record<string, unknown> = {}) => ({ jobId: 31, status, fileName: '공고문.pdf', pdfSha256: sha, failure: null, extraction: null, ...more })
const inProgress = () => new ManagementError('이미 진행 중인 PDF 추출 작업이 있습니다.', 409, {}, 'ANNOUNCEMENT_PDF_EXTRACTION_IN_PROGRESS')

beforeAll(async () => { sha = await pdfSha256(pdf) })
beforeEach(() => { vi.useFakeTimers(); mocks.request.mockReset() })
afterEach(() => { vi.useRealTimers() })

test('작업을 넣고 성공할 때까지 작업 상태를 다시 물어 결과를 돌려준다', async () => {
  mocks.request.mockResolvedValueOnce(job('PENDING')).mockResolvedValueOnce(job('RUNNING'))
    .mockResolvedValueOnce(job('SUCCEEDED', { extraction }))

  const result = extractAnnouncementPdf('29', new Blob(['%PDF']), '공고문.pdf')
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 2)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(mocks.request).toHaveBeenNthCalledWith(1, PATH, 'POST', expect.any(FormData), undefined)
  expect(mocks.request).toHaveBeenNthCalledWith(3, `${PATH}/jobs/31`, 'GET', undefined, expect.any(AbortSignal))
})

test('공고 첨부면 파일을 올리지 않고 서버가 그 첨부를 받게 한다', async () => {
  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { extraction }))

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { attachmentId: '68' })).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(mocks.request).toHaveBeenCalledWith(`${PATH}/attachments/68`, 'POST', undefined, undefined)
})

test('재시도를 기다리는 동안 사유가 바뀔 때만 알리고, 다시 처리하면 사유를 지운다', async () => {
  const reason = { code: 'UPSTREAM_TIMEOUT', message: '추출 서비스 응답이 늦습니다.' }
  mocks.request.mockResolvedValueOnce(job('RETRY', { retryReason: reason })).mockResolvedValueOnce(job('RETRY', { retryReason: reason }))
    .mockResolvedValueOnce(job('RUNNING', { retryReason: reason })).mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  const onNotice = vi.fn()

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { onNotice })
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 3)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(onNotice.mock.calls).toEqual([['잠시 뒤 다시 시도합니다 · 추출 서비스 응답이 늦습니다.'], [null]])
})

test('처리가 시작되지 않은 채 오래 기다리면 알리고, 워커가 꺼내면 안내를 지운다', async () => {
  const pendingPolls = NOT_STARTED_NOTICE_MS / JOB_POLL_MS
  for (let poll = 0; poll <= pendingPolls; poll++) mocks.request.mockResolvedValueOnce(job('PENDING'))
  mocks.request.mockResolvedValueOnce(job('RUNNING')).mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  const onNotice = vi.fn()

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { onNotice })
  await vi.advanceTimersByTimeAsync(NOT_STARTED_NOTICE_MS - JOB_POLL_MS)
  expect(onNotice).not.toHaveBeenCalled()
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 3)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(onNotice.mock.calls).toEqual([['아직 처리가 시작되지 않았습니다. 앞선 추출을 처리 중일 수 있으니, 계속 그대로면 AI 워커가 실행 중인지 확인하거나 추출 취소 후 다시 요청해 주세요.'], [null]])
})

test('앞선 작업이 있으면 몇 건인지와 추정 시간을 알리고, 앞선 작업이 줄면 안내를 바꾼다', async () => {
  mocks.request.mockResolvedValueOnce(job('PENDING', { queue: { ahead: 2, estimatedWaitSeconds: 130 } }))
    .mockResolvedValueOnce(job('PENDING', { queue: { ahead: 1, estimatedWaitSeconds: 40 } }))
    .mockResolvedValueOnce(job('PENDING', { queue: { ahead: 1, estimatedWaitSeconds: null } }))
    .mockResolvedValueOnce(job('RUNNING')).mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  const onNotice = vi.fn()

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { onNotice })
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 4)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(onNotice.mock.calls).toEqual([
    ['앞선 추출 2건을 처리한 뒤 시작합니다 · 약 2분 뒤 시작할 것으로 보입니다'],
    ['앞선 추출 1건을 처리한 뒤 시작합니다 · 1분 안에 시작할 것으로 보입니다'],
    ['앞선 추출 1건을 처리한 뒤 시작합니다'],
    [null],
  ])
})

test('추정 시간보다 1분 넘게 시작하지 않으면 워커가 멈췄을 수 있다고 알린다', async () => {
  const queue = { ahead: 1, estimatedWaitSeconds: 30 }
  const polls = (30_000 + NOT_STARTED_NOTICE_MS) / JOB_POLL_MS
  for (let poll = 0; poll <= polls; poll++) mocks.request.mockResolvedValueOnce(job('PENDING', { queue }))
  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  const onNotice = vi.fn()

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { onNotice })
  await vi.advanceTimersByTimeAsync(30_000 + NOT_STARTED_NOTICE_MS - JOB_POLL_MS)
  expect(onNotice.mock.calls).toEqual([['앞선 추출 1건을 처리한 뒤 시작합니다 · 1분 안에 시작할 것으로 보입니다']])
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 2)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(onNotice.mock.calls[1]).toEqual([expect.stringContaining('아직 처리가 시작되지 않았습니다.')])
})

test('작업이 실패하면 워커가 남긴 사유로 실패한다', async () => {
  mocks.request.mockResolvedValueOnce(job('FAILED', { failure: { code: 'PDF_INVALID', message: 'PDF를 읽지 못했습니다.' } }))

  await expect(extractAnnouncementPdf('29', new Blob(['%PDF']), '공고문.pdf')).rejects.toThrow('PDF를 읽지 못했습니다.')
})

test('같은 PDF의 진행 중 작업이 있으면 새로 넣지 않고 그 작업을 기다린다', async () => {
  mocks.request.mockRejectedValueOnce(inProgress())
    .mockResolvedValueOnce(job('RETRY', { pdfSha256: sha })).mockResolvedValueOnce(job('SUCCEEDED', { pdfSha256: sha, extraction }))

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf')
  // PDF 해시는 가짜 타이머 밖에서 계산되므로 다음 조회 예약을 기다린 뒤 시간을 넘긴다.
  await vi.waitFor(() => expect(vi.getTimerCount()).toBe(1))
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
  expect(mocks.request).toHaveBeenNthCalledWith(2, `${PATH}/jobs/active`, 'GET', undefined, undefined)
})

test('다른 PDF의 작업이 진행 중이면 그 결과를 기다리지 않는다', async () => {
  mocks.request.mockRejectedValueOnce(inProgress()).mockResolvedValueOnce(job('SUCCEEDED', { fileName: '다른 공고문.pdf', pdfSha256: 'other', extraction }))

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf')).rejects.toThrow('다른 PDF(다른 공고문.pdf)의 추출이 진행 중입니다.')
  expect(mocks.request).toHaveBeenCalledTimes(2)
})

test('진행 중 작업이 그사이 끝났으면 같은 PDF의 최근 결과를 쓴다', async () => {
  mocks.request.mockRejectedValueOnce(inProgress()).mockResolvedValueOnce(null)
    .mockResolvedValueOnce({ fileName: '공고문.pdf', pdfSha256: sha, createdAt: '2026-11-01T01:00:00Z', extraction })

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf')).resolves.toEqual(extraction)
  expect(mocks.request).toHaveBeenNthCalledWith(3, `${PATH}/latest`, 'GET', undefined, undefined)
})

test('진행 중 작업이 그사이 끝났어도 다른 PDF의 결과면 쓰지 않는다', async () => {
  mocks.request.mockRejectedValueOnce(inProgress()).mockResolvedValueOnce(null)
    .mockResolvedValueOnce({ fileName: '다른 공고문.pdf', pdfSha256: 'other', createdAt: '2026-11-01T01:00:00Z', extraction })

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf')).rejects.toThrow('진행 중이던 추출이 방금 끝났습니다.')
})

test('기다리는 시간이 상한을 넘으면 더 묻지 않고 이어서 기다리는 방법을 알린다', async () => {
  mocks.request.mockResolvedValue(job('PENDING'))

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf')
  const settled = expect(result).rejects.toThrow('추출이 아직 끝나지 않았습니다.')
  await vi.advanceTimersByTimeAsync(JOB_WAIT_LIMIT_MS + JOB_POLL_MS)
  await settled
  const calls = mocks.request.mock.calls.length
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 3)

  expect(mocks.request).toHaveBeenCalledTimes(calls)
})

test('상태 조회가 응답 없이 멈추면 남은 기다리기 시간에 끊고 상한 초과로 알린다', async () => {
  const signals: AbortSignal[] = []
  mocks.request.mockResolvedValueOnce(job('PENDING')).mockImplementation((_path, _method, _body, signal: AbortSignal) => {
    signals.push(signal)
    return new Promise((_, reject) => signal.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError'))))
  })

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf')
  const settled = expect(result).rejects.toThrow('추출이 아직 끝나지 않았습니다.')
  await vi.advanceTimersByTimeAsync(JOB_WAIT_LIMIT_MS)
  await settled

  expect(signals).toHaveLength(1)
  expect(signals[0].aborted).toBe(true)
})

test('상한 직전에 기다리기 시작한 마지막 조회가 성공을 받으면 그 결과를 쓴다', async () => {
  const polls = JOB_WAIT_LIMIT_MS / JOB_POLL_MS
  mocks.request.mockResolvedValueOnce(job('PENDING'))
  for (let poll = 1; poll < polls; poll++) mocks.request.mockResolvedValueOnce(job('PENDING'))
  // 마지막 조회는 상한 시각에 시작해 100ms 뒤에 응답한다. 응답 전에 요청을 끊으면 결과를 놓친다.
  mocks.request.mockImplementationOnce((_path, _method, _body, signal: AbortSignal) => new Promise((resolve, reject) => {
    setTimeout(() => resolve(job('SUCCEEDED', { extraction })), 100)
    signal.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))
  }))

  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf')
  await vi.advanceTimersByTimeAsync(JOB_WAIT_LIMIT_MS + 100)

  await expect(result).resolves.toEqual({ ...extraction, jobId: expect.any(Number) })
})

test('공고 첨부가 미리 본 파일과 다른 PDF로 추출되면 결과를 쓰지 않고 다시 추출하게 한다', async () => {
  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { pdfSha256: 'changed', extraction }))

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { attachmentId: '68' }))
    .rejects.toThrow('추출한 첨부 PDF가 화면에서 미리 본 파일과 다릅니다.')
})

test('알 수 없는 작업 상태면 실패로 끝낸다', async () => {
  mocks.request.mockResolvedValueOnce(job('CANCELLED'))

  await expect(extractAnnouncementPdf('29', pdf, '공고문.pdf')).rejects.toThrow('추출 작업 상태를 알 수 없습니다.')
})

test('기다리는 중에 취소하면 더 묻지 않는다', async () => {
  mocks.request.mockResolvedValue(job('PENDING'))
  const controller = new AbortController()

  const result = extractAnnouncementPdf('29', new Blob(['%PDF']), '공고문.pdf', controller.signal)
  const settled = expect(result).rejects.toBeDefined()
  await vi.advanceTimersByTimeAsync(0)
  controller.abort()
  await settled
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS * 3)

  expect(mocks.request).toHaveBeenCalledOnce()
})

test('작업을 받으면 번호를 알리고, 취소는 서버가 끝냈을 때만 실패 안내를 돌려준다', async () => {
  const onJob = vi.fn()
  mocks.request.mockResolvedValueOnce(job('PENDING')).mockResolvedValueOnce(job('FAILED', { failure: { code: 'CANCELLED_BY_ADMIN', message: '관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.' } }))
  const result = extractAnnouncementPdf('29', pdf, '공고문.pdf', undefined, { onJob })
  const settled = expect(result).rejects.toThrow('관리자가 추출을 취소했습니다.')
  await vi.advanceTimersByTimeAsync(JOB_POLL_MS)
  await settled
  expect(onJob).toHaveBeenCalledWith(31)

  mocks.request.mockReset().mockResolvedValueOnce(job('FAILED', { failure: { code: 'CANCELLED_BY_ADMIN', message: '관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.' } }))
  await expect(cancelExtraction('29', 31)).resolves.toBe('관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.')
  expect(mocks.request).toHaveBeenCalledWith(`${PATH}/jobs/31/cancel`, 'POST')
  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  await expect(cancelExtraction('29', 31)).resolves.toBeNull()
})

test('떠났다 돌아오면 새로 넣지 않고 남긴 작업을 다시 물어 끝날 때까지 기다린다', async () => {
  mocks.request.mockResolvedValueOnce(job('RUNNING')).mockResolvedValueOnce(job('SUCCEEDED', { extraction }))

  const result = resumeExtraction('29', 31, pdf)
  // PDF 해시 계산은 타이머 밖에서 끝나므로, 두 번째 조회가 나갈 때까지 조회 간격만큼씩 넘긴다.
  await vi.waitFor(async () => { await vi.advanceTimersByTimeAsync(JOB_POLL_MS); expect(mocks.request).toHaveBeenCalledTimes(2) })

  await expect(result).resolves.toEqual({ ...extraction, jobId: 31 })
  expect(mocks.request).toHaveBeenCalledTimes(2)
  expect(mocks.request).toHaveBeenNthCalledWith(1, `${PATH}/jobs/31`, 'GET', undefined, undefined)
  expect(mocks.request).not.toHaveBeenCalledWith(expect.anything(), 'POST', expect.anything(), expect.anything())
})

test('떠난 사이 끝난 작업이면 바로 그 결과를 쓰고, 지금 PDF와 다른 파일의 작업이면 쓰지 않는다', async () => {
  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { extraction }))
  await expect(resumeExtraction('29', 31, pdf)).resolves.toEqual({ ...extraction, jobId: 31 })

  mocks.request.mockResolvedValueOnce(job('SUCCEEDED', { extraction, pdfSha256: '0'.repeat(64) }))
  await expect(resumeExtraction('29', 31, pdf)).rejects.toThrow('지금 고른 PDF와 다른 파일입니다')
})

const file = (attachmentId: number, fileName: string, fileType = 'ANNOUNCEMENT') => ({ attachmentId, fileName, fileType, fileUrl: `https://example.com/${attachmentId}.pdf` })

test('공고문 종류가 여럿이면 이름이 모집공고인 본 공고문을 고르고 요약본은 뒤로 둔다', () => {
  // SH는 접수결과표까지 모든 첨부가 공고문 종류로 들어온다.
  expect(preferredPdf([file(1, '1순위 접수결과 및 2순위 접수단지.pdf'), file(2, '입주자 모집공고.pdf')])?.attachmentId).toBe(2)
  expect(preferredPdf([file(1, '공고문요약.pdf'), file(2, '최초 입주자 모집공고(안).pdf')])?.attachmentId).toBe(2)
  expect(preferredPdf([file(1, '(요약)모집공고.pdf'), file(2, '입주자 안내.pdf')])?.attachmentId).toBe(2)
  expect(preferredPdf([file(1, '안내.hwp'), file(2, '(요약)모집공고.pdf'), file(3, '모집공고문.pdf', 'REFERENCE')])?.attachmentId).toBe(2)
})

test('공고문 종류 PDF가 없으면 이름이 공고문인 첨부, 그다음 첫 PDF를 고른다', () => {
  expect(preferredPdf([file(1, '신청서.pdf', 'ETC'), file(2, '모집공고문.pdf', 'REFERENCE')])?.attachmentId).toBe(2)
  expect(preferredPdf([file(1, '공고문.hwp'), file(2, '신청서.pdf', 'ETC')])?.attachmentId).toBe(2)
})

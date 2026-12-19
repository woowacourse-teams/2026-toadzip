import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { ComplexRunErrors } from './ComplexRunErrors'
import { getFailureReviews, type FailureReview, type FailureReviewPageData } from './failureReviewApi'

vi.mock('./failureReviewApi', () => ({ getFailureReviews: vi.fn() }))
const getReviews = vi.mocked(getFailureReviews)
beforeEach(() => vi.resetAllMocks())
function row(extra: Partial<FailureReview> = {}): FailureReview {
  return { id: 1, category: 'collection', target: '검증 단지', name: '검증 단지', identifier: 'fixture-source', sourceKey: 'fixture-source', reason: 'SOURCE_LOOKUP_FAILED',
    detail: '원천 응답을 받지 못했습니다.', status: 'PENDING', occurredAt: '2026-10-22T00:00:00Z', occurrenceCount: 1,
    recurrenceCount: 0, lastResolvedAt: null, lastResolvedBy: null, executionId: 'collect-1', source: null, raw: {}, productLinkStatus: 'NOT_FOUND', product: null, ...extra }
}
function page(items: FailureReview[], extra: Partial<FailureReviewPageData> = {}): FailureReviewPageData {
  return { items, page: 0, totalElements: items.length, totalPages: 1, hasNext: false, ...extra }
}
it('조회 실패를 오류 없음으로 표시하지 않고 재시도 후 수집 오류만 보여 준다', async () => {
  getReviews.mockRejectedValueOnce(new Error('조회 연결 실패')).mockResolvedValue(page([row()]))
  render(<ComplexRunErrors executionId="collect-1" />)
  expect(await screen.findByRole('alert')).toHaveTextContent('오류 조회 실패: 조회 연결 실패')
  expect(screen.queryByText(/오류가 없습니다/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '다시 조회' }))
  await screen.findByText('검증 단지')
  expect(screen.getByText('원천 응답을 받지 못했습니다.')).toBeVisible()
  expect(screen.queryByRole('combobox', { name: '오류 종류' })).not.toBeInTheDocument()
  expect(screen.queryByText(/좌표|신규 단지 등록/)).not.toBeInTheDocument()
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
  expect(getReviews).toHaveBeenLastCalledWith('complex', 'collection', 'ALL', 0, expect.any(AbortSignal), { executionId: 'collect-1', keyword: '' })
})
it('수집 오류는 실행 필터와 수집 분류로 조회하고 외부 호출 제한의 다음 행동을 표시한다', async () => {
  getReviews.mockResolvedValue(page([row({ category: 'collection', source: 'LH_LEASE_CATALOG', detail: 'resultCode=22', status: 'RESOLVED' })]))
  render(<ComplexRunErrors executionId="collect-1" />)
  await screen.findByText('일일 호출 한도 초과')
  expect(screen.getByText('해결됨')).toBeVisible()
  expect(screen.queryByText(/실행 완료가 개별 오류의 해결/)).not.toBeInTheDocument()
  const help = screen.getByRole('button', { name: '결과 오류 조회 안내' })
  fireEvent.mouseEnter(help.parentElement!)
  expect(screen.getByRole('tooltip')).toHaveTextContent('선택한 실행에서 마지막으로 발생한 오류의 현재 기록입니다. 실행 완료가 개별 오류의 해결을 뜻하지는 않습니다.')
  expect(help).toHaveAttribute('aria-describedby', screen.getByRole('tooltip').id)
  fireEvent.mouseLeave(help.parentElement!)
  expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  expect(getReviews).toHaveBeenCalledWith('complex', 'collection', 'ALL', 0, expect.any(AbortSignal), { executionId: 'collect-1', keyword: '' })
})
it('대상 검색은 서버 검색을 사용하고 페이지를 처음으로 돌린다', async () => {
  getReviews.mockResolvedValue(page([]))
  render(<ComplexRunErrors executionId="collect-1" />)
  await screen.findByText('이 실행에 기록된 수집 오류가 없습니다.')
  const input = screen.getByRole('searchbox', { name: '대상 검색' })
  const search = screen.getByRole('button', { name: '검색' })
  expect(search).toHaveTextContent(/^$/)
  expect(search.querySelector('svg')).not.toBeNull()
  fireEvent.change(input, { target: { value: ' 검증 단지 ' } })
  fireEvent.click(search)
  await waitFor(() => expect(getReviews).toHaveBeenLastCalledWith('complex', 'collection', 'ALL', 0, expect.any(AbortSignal), { executionId: 'collect-1', keyword: '검증 단지' }))
  fireEvent.change(input, { target: { value: '' } })
  fireEvent.submit(screen.getByRole('search', { name: '오류 대상 검색' }))
  await waitFor(() => expect(getReviews).toHaveBeenLastCalledWith('complex', 'collection', 'ALL', 0, expect.any(AbortSignal), { executionId: 'collect-1', keyword: '' }))
})

it('오류 페이지의 아이콘으로 다음·이전 대상을 조회하며 첫 페이지와 마지막 페이지를 구분한다', async () => {
  getReviews.mockResolvedValueOnce(page([row()], { totalPages: 2, totalElements: 2, hasNext: true }))
    .mockResolvedValueOnce(page([row({ target: '두 번째 단지' })], { page: 1, totalPages: 2, totalElements: 2 }))
    .mockResolvedValueOnce(page([row()], { totalPages: 2, totalElements: 2, hasNext: true }))
  render(<ComplexRunErrors executionId="collect-1" />)
  await screen.findByText('검증 단지')
  expect(screen.getByRole('button', { name: '이전' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '다음' })).toHaveTextContent(/^$/)
  fireEvent.click(screen.getByRole('button', { name: '다음' }))
  await screen.findByText('두 번째 단지')
  expect(screen.getByRole('button', { name: '다음' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '이전' })).toHaveTextContent(/^$/)
  fireEvent.click(screen.getByRole('button', { name: '이전' }))
  await screen.findByText('검증 단지')
  expect(getReviews.mock.calls.map(call => call[3])).toEqual([0, 1, 0])
})

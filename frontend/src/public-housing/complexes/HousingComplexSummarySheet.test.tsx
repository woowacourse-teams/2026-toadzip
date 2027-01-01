import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { HousingComplexSummarySheet } from './HousingComplexSummarySheet'
import { MemoryRouter } from 'react-router'
import type { ComplexDetail } from '../../housing/publicHousing'
import { toComplexDetail } from '../../housing/publicHousingMapper'
import { MINIMAL_PUBLIC_HOUSING_SNAPSHOT } from '../../test/minimalPublicHousingSnapshot'
import { BookmarkProvider } from '../../user/bookmarks/BookmarkProvider'

beforeEach(() => {
  vi.stubGlobal('PointerEvent', class extends MouseEvent {
    pointerId: number
    isPrimary: boolean
    constructor(type: string, options: PointerEventInit = {}) {
      super(type, options)
      this.pointerId = options.pointerId ?? 1
      this.isPrimary = options.isPrimary ?? true
    }
  })
  Object.defineProperty(HTMLElement.prototype, 'setPointerCapture', { configurable: true, value: vi.fn() })
})
afterEach(() => {
  vi.unstubAllGlobals()
  delete (HTMLElement.prototype as Partial<HTMLElement>).setPointerCapture
})

function renderSummary(withDetail = false, changes: Partial<ComplexDetail> = {}) {
  const expand = vi.fn()
  const close = vi.fn()
  render(<MemoryRouter><HousingComplexSummarySheet complexId="17" recent={{ complexId: '17', name: '가람', address: null }}
    detail={withDetail ? { ...toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0]), ...changes } : null}
    status="ready" onExpand={expand} onClose={close} onRetry={() => {}} /></MemoryRouter>)
  return { expand, close, sheet: screen.getByRole('region', { name: '단지 요약' }) }
}

function drag(target: Element, from: number, to: number, pointerId = 1) {
  fireEvent.pointerDown(target, { clientY: from, pointerId, button: 0 })
  fireEvent.pointerMove(target, { clientY: to, pointerId })
  fireEvent.pointerUp(target, { clientY: to, pointerId })
}

it('지도에서 고른 단지의 이름·상태·금액과 자세히 보기를 한 카드에 보인다', () => {
  const { expand, close, sheet } = renderSummary(true)
  expect(sheet).toHaveFocus()
  expect(within(sheet).getByRole('heading', { name: '서울가람 행복주택' })).toBeVisible()
  expect(within(sheet).getByRole('img', { name: 'LH' })).toBeVisible()
  expect(within(sheet).getByText(/^서울 중구 · 행복주택$/)).toBeVisible()
  expect(within(sheet).getByText('접수중')).toBeVisible()
  expect(within(sheet).getByLabelText('오늘 접수 마감')).toHaveTextContent('D-DAY')
  expect(within(sheet).getByText('오늘 접수 마감')).toBeVisible()
  expect(within(sheet).getByText('보증금')).toBeVisible()
  fireEvent.click(within(sheet).getByRole('button', { name: '단지 상세 보기' }))
  expect(expand).toHaveBeenCalledOnce()
  fireEvent.click(within(sheet).getByRole('button', { name: '단지 요약 닫기' }))
  expect(close).toHaveBeenCalledOnce()
})

it('모집 중이지만 이번 공고의 금액을 모르면 이전 임대 조건이라고 적는다', () => {
  const housingTypes = toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0]).housingTypes.map((type) => ({ ...type, currentSupplyConditions: [] }))
  const { sheet } = renderSummary(true, { housingTypes })
  expect(within(sheet).getByText('이전 보증금')).toBeVisible()
  expect(within(sheet).queryByText('보증금')).not.toBeInTheDocument()
})

it('위로 끌면 상세를 열고 아래로 끌면 닫는다', () => {
  const { expand, close, sheet } = renderSummary()
  drag(sheet, 600, 480)
  expect(expand).toHaveBeenCalledOnce()
  expect(close).not.toHaveBeenCalled()
  drag(sheet, 500, 620, 2)
  expect(close).toHaveBeenCalledOnce()
  expect(expand).toHaveBeenCalledOnce()
})

it('끌어내려 닫을 때는 놓은 자리에서 이어 내려가도록 위치를 남긴다', () => {
  const { sheet } = renderSummary()
  drag(sheet, 500, 620)
  expect(sheet.style.getPropertyValue('--drag-y')).toBe('120px')
})

it('위로 끌 때는 조금만 늘어난다', () => {
  const { sheet } = renderSummary()
  fireEvent.pointerDown(sheet, { clientY: 700, pointerId: 1, button: 0 })
  for (const clientY of [600, 200]) {
    fireEvent.pointerMove(sheet, { clientY, pointerId: 1 })
    expect(Number.parseFloat(sheet.style.getPropertyValue('--drag-y'))).toBeGreaterThan(-81)
    expect(Number.parseFloat(sheet.style.getPropertyValue('--drag-y'))).toBeLessThan(-50)
  }
})

it('다른 단지를 고르면 카드는 그대로 두고 내용만 바꾸며 초점을 카드로 옮긴다', () => {
  const Summary = ({ id, name }: { readonly id: string; readonly name: string }) => <MemoryRouter><button>마커</button><HousingComplexSummarySheet complexId={id}
    recent={{ complexId: id, name, address: null }} detail={null} status="ready" onExpand={() => {}} onClose={() => {}} onRetry={() => {}} /></MemoryRouter>
  const { rerender } = render(<Summary id="17" name="가람" />)
  const sheet = screen.getByRole('region', { name: '단지 요약' })
  screen.getByRole('button', { name: '마커' }).focus()
  rerender(<Summary id="18" name="나래" />)
  expect(screen.getByRole('region', { name: '단지 요약' })).toBe(sheet)
  expect(within(sheet).getByRole('heading', { name: '나래' })).toBeVisible()
  expect(sheet).toHaveFocus()
})

it('짧게 끌거나 취소되거나 다른 손가락이면 아무 일도 없이 제자리로 돌아온다', () => {
  const { expand, close, sheet } = renderSummary()
  fireEvent.pointerDown(sheet, { clientY: 600, pointerId: 1, button: 0 })
  fireEvent.pointerUp(sheet, { clientY: 590, pointerId: 1 })
  fireEvent.pointerDown(sheet, { clientY: 600, pointerId: 2, button: 0 })
  fireEvent.pointerMove(sheet, { clientY: 300, pointerId: 2 })
  fireEvent.pointerUp(sheet, { clientY: 300, pointerId: 3 })
  fireEvent.pointerCancel(sheet, { clientY: 300, pointerId: 2 })
  expect(expand).not.toHaveBeenCalled()
  expect(close).not.toHaveBeenCalled()
  expect(sheet.style.getPropertyValue('--drag-y')).toBe('')
})

it('카드 안의 단추에서 시작한 움직임은 카드를 끌지 않는다', () => {
  const { expand, close } = renderSummary(true)
  drag(screen.getByRole('button', { name: '단지 요약 닫기' }), 600, 480)
  expect(expand).not.toHaveBeenCalled()
  expect(close).not.toHaveBeenCalled()
})

it('Escape로 닫는다', () => {
  const { close, sheet } = renderSummary()
  fireEvent.keyDown(sheet, { key: 'Escape' })
  expect(close).toHaveBeenCalledOnce()
})

it.each([
  ['not-found', '단지를 찾을 수 없어요.', false],
  ['error', '단지 정보를 불러오지 못했어요.', true],
] as const)('%s이면 이유를 알리고 다시 시도할 수 있을 때만 단추를 둔다', (status, message, retryable) => {
  const retry = vi.fn()
  render(<MemoryRouter><HousingComplexSummarySheet complexId="17" recent={undefined} detail={null} status={status}
    onExpand={() => {}} onClose={() => {}} onRetry={retry} /></MemoryRouter>)
  expect(screen.getByRole('alert')).toHaveTextContent(message)
  const button = screen.queryByRole('button', { name: '다시 시도' })
  if (!retryable) {
    expect(button).not.toBeInTheDocument()
    return
  }
  fireEvent.click(button!)
  expect(retry).toHaveBeenCalledOnce()
})

it('북마크 저장에 실패하면 이름 줄 밖에서 한 번 알린다', async () => {
  const repository = { list: vi.fn().mockResolvedValue([]), save: vi.fn().mockRejectedValue(new Error('offline')), remove: vi.fn() }
  render(<MemoryRouter><BookmarkProvider repository={repository} loadUser={async () => ({ id: 7, email: null })}>
    <HousingComplexSummarySheet complexId="17" recent={undefined} detail={toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0])}
      status="ready" onExpand={() => {}} onClose={() => {}} onRetry={() => {}} />
  </BookmarkProvider></MemoryRouter>)
  const button = screen.getByRole('button', { name: /북마크 저장$/ })
  await waitFor(() => expect(button).toBeEnabled())
  fireEvent.click(button)
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('북마크를 변경하지 못했어요. 다시 시도해 주세요.')
  expect(button.closest('header')).not.toContainElement(alert)
})

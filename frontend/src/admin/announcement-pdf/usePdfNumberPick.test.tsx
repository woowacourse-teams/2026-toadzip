import { useRef } from 'react'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { PdfNumber } from './pdfNumbers'
import { copiedUnitType, pdfNumberEvent, takesPdfNumber, usePdfNumberPick } from './usePdfNumberPick'

const taken = vi.fn<(label: string, number: PdfNumber) => void>(), returned = vi.fn<(input: HTMLInputElement) => void>()
/** 글자 층의 글 하나. jsdom은 자리를 재지 않아 data-x(왼쪽)와 data-line(줄)으로 정한다. */
const text = (value: string, x: number, line = 0) => <span role="presentation" data-x={x} data-line={line}>{value}</span>
const boxOf = (element: Element, from = 0, to = element.textContent!.length) => {
  const left = Number(element.getAttribute('data-x')), top = Number(element.getAttribute('data-line')) * 14
  return { left: left + from * 5, right: left + to * 5, top, bottom: top + 10, height: 10 } as DOMRect
}

function Workbench() {
  const root = useRef<HTMLDivElement>(null)
  usePdfNumberPick(root, input => { returned(input); input.focus() })
  return <div ref={root}>
    <section data-pane="pdf" tabIndex={-1}><div className="page"><div className="textLayer" data-testid="layer">
      {text('임대보증금(천원)', 0, 5)}
      {text('신혼부부', 0)}{text('50', 50)}{text('32,000', 100)}{text('500', 140)}{text('31,500', 180)}{text('161,600', 220)}{text('(+)19,000', 270)}{text('51,000', 330)}{text('26.07', 370)}
    </div></div></section>
    <section data-pane="review"><input aria-label="모집 수" {...{ [takesPdfNumber]: '' }} /><input aria-label="보증금" {...{ [takesPdfNumber]: '' }} /><input aria-label="단지 이름" /></section>
  </div>
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) { return boxOf(this) })
  Range.prototype.getBoundingClientRect = function () { return boxOf(this.startContainer.parentElement!, this.startOffset, this.endOffset) }
  render(<Workbench />)
  for (const input of screen.getAllByRole('textbox')) input.addEventListener(pdfNumberEvent, event => taken(input.getAttribute('aria-label')!, (event as CustomEvent<PdfNumber>).detail))
})
afterEach(() => { vi.restoreAllMocks(); getSelection()?.removeAllRanges(); Reflect.deleteProperty(Range.prototype, 'getBoundingClientRect') })

const choose = (name: string) => act(() => screen.getByRole('textbox', { name }).focus())
/** 공고문을 진짜로 누를 때처럼 초점이 먼저 공고문으로 옮겨 간다. */
const press = (value: string) => {
  const target = screen.getByText(value), { left, top } = boxOf(target)
  act(() => screen.getByTestId('layer').closest<HTMLElement>('[data-pane=pdf]')!.focus())
  fireEvent.click(target, { clientX: left + 3, clientY: top + 5 })
}

it('숫자 칸을 고른 채 공고문의 수를 누르면 그 칸에 알리고 초점을 돌려준다', () => {
  choose('보증금')
  press('32,000')
  expect(taken).toHaveBeenCalledExactlyOnceWith('보증금', expect.objectContaining({ value: 32_000, amount: 32_000_000, lease: { rentalDeposit: 32_000_000, monthlyRent: 161_600, convertedDeposit: 19_000_000 } }))
  expect(screen.getByRole('textbox', { name: '보증금' })).toHaveFocus()
  choose('모집 수')
  press('50')
  expect(taken).toHaveBeenLastCalledWith('모집 수', expect.objectContaining({ value: 50, lease: null }))
})

it('고른 숫자 칸이 없거나 수가 아닌 글을 누르거나 글을 끌어 고르면 아무 칸도 바꾸지 않는다', () => {
  press('32,000')
  choose('보증금')
  press('신혼부부'); press('26.07')
  getSelection()!.selectAllChildren(screen.getByText('161,600'))
  press('32,000')
  getSelection()!.removeAllRanges()
  // 숫자를 받지 않는 칸으로 옮기면 앞서 고른 칸에도 넣지 않는다.
  choose('단지 이름')
  press('32,000')
  expect(taken).not.toHaveBeenCalled()
  expect(returned).not.toHaveBeenCalled()
})

it('고른 칸이 스크롤이나 화면 전환으로 보이지 않으면 표시하지도 넣지도 않는다', () => {
  choose('보증금')
  const input = screen.getByRole('textbox', { name: '보증금' }), layer = screen.getByTestId('layer')
  for (const hidden of [{ top: -300, bottom: -290, height: 10 }, { top: 0, bottom: 0, height: 0 }]) {
    input.getBoundingClientRect = () => ({ left: 0, right: 10, ...hidden }) as DOMRect
    fireEvent.mouseMove(screen.getByText('32,000'), { clientX: 103, clientY: 5 })
    expect(layer).not.toHaveAttribute('data-pdf-number')
    press('32,000')
  }
  expect(taken).not.toHaveBeenCalled()
  Reflect.deleteProperty(input, 'getBoundingClientRect')
  press('32,000')
  expect(taken).toHaveBeenCalledOnce()
})

it('누를 수 있는 수 위에서만 표시하고, 공고문을 누르는 동안 들어갈 칸을 표시한다', () => {
  choose('보증금')
  const deposit = screen.getByText('32,000'), layer = screen.getByTestId('layer')
  fireEvent.mouseMove(deposit, { clientX: 103, clientY: 5 })
  expect(layer).toHaveAttribute('data-pdf-number')
  fireEvent.mouseMove(screen.getByText('신혼부부'), { clientX: 3, clientY: 5 })
  expect(layer).not.toHaveAttribute('data-pdf-number')
  act(() => layer.closest<HTMLElement>('[data-pane=pdf]')!.focus())
  expect(screen.getByRole('textbox', { name: '보증금' })).toHaveAttribute('data-picking')
  choose('모집 수')
  expect(screen.getByRole('textbox', { name: '보증금' })).not.toHaveAttribute('data-picking')
})

it('공고문에서 복사하면 그 쪽의 금액 단위를 함께 싣고, 다른 곳에서 복사하면 싣지 않는다', () => {
  const setData = vi.fn<(type: string, value: string) => void>(), copy = (element: Element) => {
    getSelection()!.selectAllChildren(element)
    fireEvent.copy(element, { clipboardData: { setData } })
  }
  // PDF 뷰어는 글자 층에서 복사를 처리하고 이벤트를 멈춘다.
  screen.getByTestId('layer').addEventListener('copy', event => event.stopPropagation())
  copy(screen.getByText('32,000'))
  expect(setData).toHaveBeenCalledExactlyOnceWith(copiedUnitType, '1000')
  setData.mockClear()
  copy(screen.getByRole('textbox', { name: '보증금' }))
  expect(setData).not.toHaveBeenCalled()
})

it('금액 하나만 복사하면 쪽에 적힌 단위가 아니라 그 줄에서 확인한 단위를 싣는다', () => {
  // 원 단위 표의 줄이다. 쪽에는 다른 표의 '천원'도 적혀 있다.
  screen.getByText('161,600').textContent = '23,940,000'
  const setData = vi.fn<(type: string, value: string) => void>(), target = screen.getByText('500').firstChild!
  getSelection()!.setBaseAndExtent(target, 0, target, 3)
  fireEvent.copy(target.parentElement!, { clipboardData: { setData } })
  expect(setData).toHaveBeenCalledExactlyOnceWith(copiedUnitType, '1')
})

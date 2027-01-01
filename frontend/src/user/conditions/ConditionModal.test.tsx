import { render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ConditionModal } from './ConditionModal'

const WINDOW_HEIGHT = 812
const viewport = Object.assign(new EventTarget(), { scale: 1, offsetTop: 0, height: WINDOW_HEIGHT })
const scrollIntoView = vi.fn()

beforeEach(() => {
  Object.assign(viewport, { scale: 1, offsetTop: 0, height: WINDOW_HEIGHT })
  scrollIntoView.mockClear()
  vi.stubGlobal('visualViewport', viewport)
  // 전체 화면 창과 아래 시트 모두 화면 바닥에 닿는다.
  vi.spyOn(HTMLDialogElement.prototype, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 0, 390, WINDOW_HEIGHT))
  HTMLElement.prototype.scrollIntoView = scrollIntoView
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView')
})

function open(variant: 'full' | 'sheet' = 'full') {
  render(<ConditionModal labelledBy="title" variant={variant} onCancel={vi.fn()}><h2 id="title">내 조건 입력</h2><input aria-label="소득" /></ConditionModal>)
  screen.getByRole('textbox').focus()
  return screen.getByRole('dialog')
}

function show(next: Partial<typeof viewport>) {
  Object.assign(viewport, next)
  viewport.dispatchEvent(new Event('resize'))
}

const covered = (dialog: HTMLElement) => [dialog.style.getPropertyValue('--covered-top'), dialog.style.getPropertyValue('--covered-bottom')]

it('keeps the content above the phone keyboard and the focused field in sight', () => {
  const dialog = open()
  show({ height: 476 })
  expect(covered(dialog)).toEqual(['0px', '336px'])
  expect(scrollIntoView).toHaveBeenCalledOnce()
  // Safari는 칸을 보이려고 화면을 위로 밀기도 한다.
  show({ height: 476, offsetTop: 90 })
  expect(covered(dialog)).toEqual(['90px', '246px'])
  show({ height: WINDOW_HEIGHT, offsetTop: 0 })
  expect(covered(dialog)).toEqual(['0px', '0px'])
})

it('keeps a bottom sheet above the phone keyboard', () => {
  const dialog = open('sheet')
  show({ height: 476 })
  expect(covered(dialog)).toEqual(['0px', '336px'])
})

it('does not mistake a pinch zoom for the keyboard', () => {
  const dialog = open()
  show({ scale: 2, height: 406, offsetTop: 120 })
  expect(covered(dialog)).toEqual(['0px', '0px'])
})

import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { createPortal } from 'react-dom'
import { StrictMode, type ComponentProps } from 'react'
import { useMobileViewport } from '../../design-system/useMobileViewport'
import { afterEach, expect, it, vi } from 'vitest'
import { HousingDetailOverlay } from './HousingDetailOverlay'
import { riseDetailFrom } from './detailRise'

function ResponsiveDetail(props: Omit<ComponentProps<typeof HousingDetailOverlay>, 'mobile'>) {
  return <HousingDetailOverlay {...props} mobile={useMobileViewport()} />
}

afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

it('모바일로 전환할 때 열린 하위 모달과 입력 포커스를 상세 위에 유지한다', () => {
  let mobile = false
  let resize: (() => void) | undefined
  vi.stubGlobal('matchMedia', () => ({ get matches() { return mobile },
    addEventListener: (_: string, callback: () => void) => { resize = callback }, removeEventListener: () => {},
  }))
  const shown: HTMLDialogElement[] = []
  vi.spyOn(HTMLDialogElement.prototype, 'showModal').mockImplementation(function (this: HTMLDialogElement) {
    this.open = true
    shown.push(this)
  })
  render(<ResponsiveDetail label="단지 상세" onClose={() => {}}>
    {createPortal(<dialog open aria-label="첨부파일"><button>첨부 닫기</button></dialog>, document.body)}
  </ResponsiveDetail>)
  const focused = screen.getByRole('button', { name: '첨부 닫기' })
  focused.focus()
  act(() => { mobile = true; resize?.() })
  expect(shown).toEqual([])
  expect(screen.getByRole('region', { name: '단지 상세 페이지' })).toBeVisible()
  expect(focused).toHaveFocus()
})

it('첨부파일의 cancel은 상세를 유지하고 상세 자체의 Escape만 닫는다', () => {
  const closeDetail = vi.fn()
  const closeAttachment = vi.fn()
  render(<ResponsiveDetail label="단지 상세" onClose={closeDetail}>
    {createPortal(<dialog open aria-label="첨부파일" onCancel={closeAttachment} />, document.body)}
  </ResponsiveDetail>)
  fireEvent(screen.getByRole('dialog', { name: '첨부파일' }), new Event('cancel', { cancelable: true }))
  expect(closeAttachment).toHaveBeenCalledOnce()
  expect(closeDetail).not.toHaveBeenCalled()
  fireEvent.keyDown(screen.getByRole('dialog', { name: '단지 상세' }), { key: 'Escape' })
  expect(closeDetail).toHaveBeenCalledOnce()
})


it('상세 안의 입력 포커스는 모바일 페이지 전환 이후에도 유지한다', () => {
  let mobile = false
  let resize: (() => void) | undefined
  vi.stubGlobal('matchMedia', () => ({ get matches() { return mobile },
    addEventListener: (_: string, callback: () => void) => { resize = callback }, removeEventListener: () => {},
  }))
  vi.spyOn(HTMLDialogElement.prototype, 'showModal').mockImplementation(function (this: HTMLDialogElement) {
    this.open = true
    this.querySelector('button')?.focus()
  })
  render(<ResponsiveDetail label="단지 상세" onClose={() => {}}>
    <button>상세 닫기</button><button>임대 조건 펼치기</button>
  </ResponsiveDetail>)
  const focused = screen.getByRole('button', { name: '임대 조건 펼치기' })
  focused.focus()
  act(() => { mobile = true; resize?.() })
  expect(focused).toHaveFocus()
  act(() => { mobile = false; resize?.() })
  expect(focused).toHaveFocus()
})

it('페이지가 열린 뒤에 추가된 배경 링크도 접근을 막고 닫으면 복원한다', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const view = (open: boolean, credits: boolean) => <div className="housing-explorer">
    {open && <ResponsiveDetail label="단지 상세" onClose={() => {}}>상세</ResponsiveDetail>}
    {credits && <a href="/credits">지도 저작권</a>}
  </div>
  const rendered = render(view(true, false))
  rendered.rerender(view(true, true))
  const link = screen.getByText('지도 저작권')
  await waitFor(() => expect(link.inert).toBe(true))
  expect(screen.queryByRole('link', { name: '지도 저작권' })).not.toBeInTheDocument()
  rendered.rerender(view(false, true))
  expect(link.inert).toBeFalsy()
  expect(screen.getByRole('link', { name: '지도 저작권' })).toBeVisible()
})

it('모바일 상세는 머리글을 아래로 충분히 끌면 놓은 자리에서 닫는다', () => {
  vi.stubGlobal('PointerEvent', class extends MouseEvent {
    pointerId: number
    isPrimary = true
    constructor(type: string, options: PointerEventInit = {}) { super(type, options); this.pointerId = options.pointerId ?? 1 }
  })
  const close = vi.fn()
  const pullDown = vi.fn()
  const content = <><aside><header><h2>가람</h2><button type="button">닫기</button></header><p>본문</p></aside>
    {createPortal(<dialog open aria-label="첨부파일"><header>첨부 머리글</header></dialog>, document.body)}</>
  const { rerender } = render(<HousingDetailOverlay label="단지 상세" mobile onClose={close}>{content}</HousingDetailOverlay>)
  const page = screen.getByRole('region', { name: '단지 상세 페이지' })
  const drag = (target: Element, from: number, to: number, pointerId: number) => {
    fireEvent.pointerDown(target, { clientY: from, pointerId, button: 0 })
    fireEvent.pointerMove(target, { clientY: to, pointerId })
    fireEvent.pointerUp(target, { clientY: to, pointerId })
  }
  drag(screen.getByText('본문'), 100, 300, 1)
  drag(screen.getByRole('button', { name: '닫기' }), 20, 220, 2)
  drag(screen.getByText('첨부 머리글'), 20, 220, 3)
  drag(screen.getByRole('heading', { name: '가람' }), 220, 20, 4)
  drag(screen.getByRole('heading', { name: '가람' }), 20, 40, 5)
  expect(close).not.toHaveBeenCalled()
  expect(page.style.getPropertyValue('--drag-y')).toBe('')
  drag(screen.getByRole('heading', { name: '가람' }), 20, 120, 6)
  expect(close).toHaveBeenCalledOnce()
  expect(page.style.getPropertyValue('--drag-y')).toBe('100px')

  // 지도 카드에서 펼친 상세는 닫지 않고 카드로 돌아간다.
  rerender(<HousingDetailOverlay label="단지 상세" mobile onClose={close} onPullDown={pullDown}>{content}</HousingDetailOverlay>)
  drag(screen.getByRole('heading', { name: '가람' }), 20, 120, 7)
  expect(pullDown).toHaveBeenCalledOnce()
  expect(close).toHaveBeenCalledOnce()
})

it('같은 상세를 떼었다 다시 붙여도 올라오는 움직임을 지키고, 카드에서 펼치면 카드 높이에서 올라온다', () => {
  // 앞 테스트에서 닫은 상세와 이어진 것으로 보지 않게 시간을 띄운다.
  vi.spyOn(performance, 'now').mockReturnValue(performance.now() + 1000)
  riseDetailFrom(320)
  const { unmount } = render(<StrictMode><HousingDetailOverlay label="단지 상세" mobile onClose={vi.fn()}>내용</HousingDetailOverlay></StrictMode>)
  const page = screen.getByRole('region', { name: '단지 상세 페이지' })
  expect(page).not.toHaveAttribute('data-replaced')
  expect(page.style.getPropertyValue('--detail-rise')).toBe('320px')
  unmount()

  render(<HousingDetailOverlay label="공고 상세" mobile onClose={vi.fn()}>내용</HousingDetailOverlay>)
  const next = screen.getByRole('region', { name: '공고 상세 페이지' })
  expect(next).toHaveAttribute('data-replaced')
  expect(next.style.getPropertyValue('--detail-rise')).toBe('')
})

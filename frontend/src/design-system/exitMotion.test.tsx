import { act, render } from '@testing-library/react'
import { useLayoutEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { closeDialog, leaveAsPage, leaveAsPanel, leaveAsSheet, pullPageAway, showDialog } from './exitMotion.ts'

const animations: { onfinish: (() => void) | null }[] = []
let reduced = false

beforeEach(() => {
  animations.length = 0
  reduced = false
  HTMLElement.prototype.animate = vi.fn(() => {
    const animation = { onfinish: null, oncancel: null }
    animations.push(animation)
    return animation as unknown as Animation
  })
  vi.stubGlobal('matchMedia', () => ({ matches: reduced }))
})
afterEach(() => {
  delete (HTMLElement.prototype as Partial<HTMLElement>).animate
  vi.unstubAllGlobals()
})

const flush = () => act(async () => {})

function Screen({ panel }: { readonly panel: 'first' | 'second' | null }) {
  return <main>{panel && <section key={panel} id="panel" className="panel" ref={leaveAsPanel}><button type="button">닫기</button></section>}</main>
}

it('닫은 패널의 모습만 남겨 움직이고 끝나면 지운다', async () => {
  const { container, rerender } = render(<Screen panel="first" />)
  rerender(<Screen panel={null} />)
  await flush()
  const ghost = container.querySelector<HTMLElement>('[data-leaving]')!
  // 남은 모습은 누르거나 읽을 수 없고 id도 겹치지 않는다.
  expect(ghost.inert).toBe(true)
  expect(ghost).toHaveAttribute('aria-hidden', 'true')
  expect(ghost).not.toHaveAttribute('id')
  animations[0].onfinish?.()
  expect(container.querySelector('[data-leaving]')).toBeNull()
})

it('나타나는 도중에 닫힌 패널은 그때의 옅은 정도에서 이어서 사라진다', async () => {
  const { container, rerender } = render(<Screen panel="first" />)
  container.querySelector<HTMLElement>('#panel')!.style.opacity = '0.45'
  rerender(<Screen panel={null} />)
  await flush()
  expect(container.querySelector<HTMLElement>('[data-leaving]')!.style.opacity).toBe('0.45')
})

it('올라오는 도중에 닫힌 전체 화면은 그 자리에서 내려간다', async () => {
  const Page = ({ open }: { readonly open: boolean }) => <main>{open && <section id="page" ref={leaveAsPage} />}</main>
  const { container, rerender } = render(<Page open />)
  container.querySelector<HTMLElement>('#page')!.style.transform = 'translateY(180px)'
  rerender(<Page open={false} />)
  await flush()
  expect(vi.mocked(HTMLElement.prototype.animate).mock.calls[0][0]).toEqual({ transform: ['translateY(180px)', 'translateY(100%)'] })
})

it('끌어내려 놓은 카드는 놓은 자리보다 더 아래로 내려간다', async () => {
  const Card = ({ open }: { readonly open: boolean }) => <main>{open && <section id="card" ref={leaveAsSheet} />}</main>
  const { container, rerender } = render(<Card open />)
  container.querySelector<HTMLElement>('#card')!.style.transform = 'translateY(200px)'
  rerender(<Card open={false} />)
  await flush()
  expect(vi.mocked(HTMLElement.prototype.animate).mock.calls[0][0]).toMatchObject({ transform: ['translateY(200px)', 'translateY(60%) translateY(200px)'] })
})

it('다른 패널로 바뀌면 닫힘으로 보지 않는다', async () => {
  const { container, rerender } = render(<Screen panel="first" />)
  rerender(<Screen panel="second" />)
  await flush()
  expect(container.querySelector('[data-leaving]')).toBeNull()
})

it('움직임 줄이기를 켠 사람에게는 바로 닫는다', async () => {
  reduced = true
  const { container, rerender } = render(<Screen panel="first" />)
  rerender(<Screen panel={null} />)
  await flush()
  expect(container.querySelector('[data-leaving]')).toBeNull()
})

function Window({ name }: { readonly name: string }) {
  const ref = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const dialog = ref.current
    showDialog(dialog)
    return () => closeDialog(dialog)
  }, [])
  return createPortal(<dialog ref={ref} aria-label={name}>{name}</dialog>, document.body)
}

it('가운데 창을 닫으면 모습만 남겨 옅어지고 끝나면 지운다', async () => {
  const { rerender } = render(<Window key="nudge" name="소개" />)
  expect(document.querySelector('dialog')).not.toHaveAttribute('data-continued')
  rerender(<></>)
  await flush()
  const ghost = document.querySelector<HTMLElement>('[data-leaving]')!
  expect(ghost).toHaveTextContent('소개')
  expect(ghost.inert).toBe(true)
  animations.at(-1)!.onfinish?.()
  expect(document.querySelector('[data-leaving]')).toBeNull()
})

it('창에서 다른 창으로 이어지면 뒤를 덮은 면을 다시 어둡게 하지 않는다', async () => {
  const { rerender } = render(<Window key="nudge" name="소개" />)
  rerender(<Window key="input" name="입력" />)
  await flush()
  expect(document.querySelector('[data-leaving]')).toBeNull()
  expect(document.querySelector('dialog[aria-label="입력"]')).toHaveAttribute('data-continued')
})

it('옅어지는 중에 다른 창이 열리면 남은 모습을 치우고 그 자리를 이어받는다', async () => {
  const { rerender } = render(<Window key="ask" name="신청할까요" />)
  rerender(<></>)
  await flush()
  expect(document.querySelector('[data-leaving]')).toHaveTextContent('신청할까요')
  rerender(<Window key="done" name="신청했어요" />)
  await flush()
  expect(document.querySelector('[data-leaving]')).toBeNull()
  expect(document.querySelector('dialog')).toHaveAttribute('data-continued')
})

it('옆에서 나온 창은 나온 쪽으로 돌아가며 닫힌다', async () => {
  const { rerender } = render(<Window key="inbox" name="보관함" />)
  document.querySelector('dialog')!.style.setProperty('--dialog-leave-to', 'translateX(-12px)')
  rerender(<></>)
  await flush()
  expect(HTMLElement.prototype.animate).toHaveBeenCalledWith({ transform: 'translateX(-12px)' }, expect.anything())
})

it('작은 창에서 큰 창으로 이어지면 앞 창의 크기에서 넓어진다', async () => {
  const boxes: Record<string, DOMRect> = { 소개: new DOMRect(480, 250, 480, 400), 입력: new DOMRect(400, 80, 640, 740) }
  vi.spyOn(HTMLDialogElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) { return boxes[this.getAttribute('aria-label')!] })
  const { rerender } = render(<Window key="nudge" name="소개" />)
  rerender(<Window key="input" name="입력" />)
  await flush()
  expect(HTMLElement.prototype.animate).toHaveBeenLastCalledWith(
    { clipPath: ['inset(170px 80px 170px 80px round 16px)', 'inset(-80px round 16px)'] }, expect.anything())
  // 큰 창에서 작은 창으로 돌아올 때는 넓힐 것이 없다.
  vi.mocked(HTMLElement.prototype.animate).mockClear()
  rerender(<Window key="nudge" name="소개" />)
  await flush()
  expect(HTMLElement.prototype.animate).not.toHaveBeenCalled()
  vi.restoreAllMocks()
})

it('끌어 내린 상세는 움직이기 시작한 뒤에 닫고, 남은 모습이 같은 움직임을 이어받는다', async () => {
  let start!: () => void
  const timing = { duration: 180, easing: 'linear' }
  const pull = { ready: new Promise<void>((resolve) => { start = resolve }), startTime: 1234, effect: { getTiming: () => timing } }
  function Page({ open }: { readonly open: boolean }) {
    return <main>{open && <section className="page" ref={leaveAsPage}>상세</section>}</main>
  }
  const { container, rerender } = render(<Page open />)
  const page = container.querySelector<HTMLElement>('.page')!
  page.animate = vi.fn(() => pull as unknown as Animation)
  const close = vi.fn(() => rerender(<Page open={false} />))
  pullPageAway(page, 2.9, close)
  expect(close).not.toHaveBeenCalled()
  await act(async () => start())
  await flush()
  expect(close).toHaveBeenCalledOnce()
  expect(container.querySelector('[data-leaving]')).not.toBeNull()
  expect(HTMLElement.prototype.animate).toHaveBeenLastCalledWith({ translate: '0 100%' }, { duration: 180, easing: 'linear', fill: 'forwards' })
  expect(animations.at(-1)).toMatchObject({ startTime: 1234 })
})

it('창 위에 뜬 창만 닫으면 아래에 남은 창 안에서 옅어진다', async () => {
  const { rerender } = render(<><Window key="input" name="입력" /><Window key="ask" name="그만둘까요" /></>)
  rerender(<><Window key="input" name="입력" /></>)
  await flush()
  // body에 놓으면 열려 있는 창에 가려 보이지 않는다.
  expect(document.querySelector('dialog[aria-label="입력"] [data-leaving]')).toHaveTextContent('그만둘까요')
})

it('닫으며 옆 칸이 바뀌어 자리가 밀려도 패널은 있던 자리에서 사라진다', async () => {
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
    return new DOMRect(this.dataset.leaving === undefined ? 72 : 492, 76, 420, 824)
  })
  const { container, rerender } = render(<Screen panel="first" />)
  rerender(<Screen panel={null} />)
  await flush()
  expect(container.querySelector<HTMLElement>('[data-leaving]')!.style).toMatchObject({ position: 'fixed', left: '72px', top: '76px', width: '420px' })
  vi.restoreAllMocks()
})

it('화면을 다 덮은 창에서 연 화면이 올라오는 동안에는 창이 제자리에 남아 있다가 다 덮이면 없어진다', async () => {
  const width = vi.spyOn(document.documentElement, 'clientWidth', 'get').mockReturnValue(390)
  vi.stubGlobal('innerHeight', 800)
  const dialog = document.createElement('dialog')
  Object.defineProperties(dialog, { offsetWidth: { value: 390 }, offsetHeight: { value: 800 }, showModal: { value: () => { dialog.open = true } }, close: { value: () => { dialog.open = false } } })
  dialog.textContent = '알림 보관함'
  document.body.append(dialog)
  showDialog(dialog)
  closeDialog(dialog, '.next-page')
  dialog.remove()
  await flush()
  const cover = [...document.body.children].find((element) => element.textContent === '알림 보관함')
  expect(cover).toBeDefined()
  expect(animations).toHaveLength(0)
  let arrive = () => {}
  const next = document.createElement('div')
  next.className = 'next-page'
  next.getAnimations = () => [{ finished: new Promise<void>((resolve) => { arrive = resolve }) } as unknown as Animation]
  document.body.append(next)
  await new Promise((resolve) => setTimeout(resolve, 60))
  expect(cover!.isConnected).toBe(true)
  arrive()
  await vi.waitFor(() => expect(cover!.isConnected).toBe(false))
  next.remove()
  width.mockRestore()
})

it('화면을 다 덮는 창은 뒤를 어둡게 하지 않고 비치지 않은 채 아래로 내려간다', async () => {
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(375)
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(window.innerHeight)
  const { rerender } = render(<Window key="input" name="입력" />)
  expect(document.querySelector('dialog')).toHaveAttribute('data-page')
  rerender(<></>)
  await flush()
  const ghost = document.querySelector<HTMLElement>('[data-leaving]')!
  expect(ghost.parentElement!.style.background).toBe('none')
  expect(HTMLElement.prototype.animate).toHaveBeenCalledOnce()
  expect(HTMLElement.prototype.animate).toHaveBeenCalledWith({ transform: 'translateY(100%)' }, expect.anything())
  animations.at(-1)!.onfinish?.()
  expect(document.querySelector('[data-leaving]')).toBeNull()
  vi.restoreAllMocks()
})

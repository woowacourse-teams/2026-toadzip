import { holdBack, releaseBack } from './dialogBack.ts'

type ExitMotion = (ghost: HTMLElement, element: HTMLElement, box: DOMRect, from: string) => void

const EASING = 'cubic-bezier(0.4, 0, 1, 1)'

/**
 * 화면에서 사라지는 패널이 짧게 빠져나가게 한다. 패널은 곧바로 없애고, 남겨 둔 모습(복제본)만 움직인 뒤 지운다.
 * 그래서 닫은 직후에도 뒤 화면을 바로 누를 수 있고, 닫힘을 기다리는 상태를 따로 두지 않아도 된다.
 * ref에 그대로 넘겨 쓴다.
 */
function leaveWith(motion: ExitMotion) {
  return (element: HTMLElement | null) => {
    if (!element) return
    return () => {
      const parent = element.parentElement
      if (!parent || typeof element.animate !== 'function'
        || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
      const ghost = copyWithScroll(element)
      const box = element.getBoundingClientRect()
      const { opacity, transform } = getComputedStyle(element)
      queueMicrotask(() => {
        // 다시 붙었거나 같은 종류의 패널로 바뀐 것이면 닫힌 것이 아니다.
        if (element.isConnected || !parent.isConnected || hasSameKind(parent, element)) return
        // 나타나는 도중에 닫히면 그때의 옅은 정도에서 이어서 사라진다.
        ghost.style.opacity = opacity
        parent.append(ghost)
        motion(ghost, element, box, transform)
      })
    }
  }
}

/** 닫히며 아래의 창이 다시 보이는 것이면, 창은 늘 맨 위에 놓이므로 그 위로 올려야 닫히는 모습이 보인다. */
function raiseOverDialog(ghost: HTMLElement) {
  if (typeof ghost.showPopover !== 'function' || !document.querySelector('body > dialog[open]')) return
  Object.assign(ghost.style, { border: '0', color: 'inherit' })
  ghost.popover = 'manual'
  ghost.showPopover()
}

/** 온 방향으로 살짝 내려가며 사라진다. 데스크톱 패널에 쓴다. */
export const leaveAsPanel = leaveWith((ghost, _element, box) => {
  keepPlace(ghost, box)
  play(ghost, { opacity: 0, transform: 'translateY(8px)' }, 140)
})

/** 연 버튼 쪽으로 되돌아가며 사라진다. 버튼 아래로 펼친 창에 쓴다. */
export const leaveAsPopover = leaveWith((ghost, _element, box) => {
  keepPlace(ghost, box)
  play(ghost, { opacity: 0, transform: 'translateY(-6px)' }, 140)
})

/** 아래로 내려가며 사라진다. 끌어내리던 중이면 놓은 자리에서 더 내려간다. 모바일 카드에 쓴다. */
export const leaveAsSheet = leaveWith((ghost, _element, _box, from) => play(ghost, { opacity: 0, transform: [from, from === 'none' ? 'translateY(60%)' : `translateY(60%) ${from}`] }, 180))

/** 끌어 내려 닫는 중인 상세의 움직임 */
const pulls = new WeakMap<HTMLElement, Animation>()

/** 화면을 덮은 면이 비치지 않고 화면 밖으로 내려간다. 올라오는 도중이면 그 자리에서 내려간다. 모바일 전체 화면 상세에 쓴다. */
export const leaveAsPage = leaveWith((ghost, element, _box, from) => {
  raiseOverDialog(ghost)
  const pull = pulls.get(element)
  if (!pull) {
    play(ghost, { transform: [from, 'translateY(100%)'] }, 240)
    return
  }
  const { duration, easing } = pull.effect!.getTiming()
  // 시작 시각까지 이어받아야 닫느라 화면이 바빴던 만큼 되돌아가지 않는다.
  play(ghost, { translate: '0 100%' }, Number(duration), easing).startTime = pull.startTime
})

/**
 * 끌던 상세를 손을 뗀 속도(px/ms) 그대로 화면 밖으로 내려 보내며 닫는다.
 * 닫는 동안 화면이 약 100ms 바빠서, 먼저 움직이기 시작한 뒤에 닫아야 놓은 자리에서 멈칫하지 않는다.
 */
export function pullPageAway(element: HTMLElement, speed: number, close: () => void) {
  if (typeof element.animate !== 'function' || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
    close()
    return
  }
  const remaining = Math.max(1, window.innerHeight - element.getBoundingClientRect().top)
  const duration = Math.min(240, Math.max(120, remaining / Math.max(speed, 0.01)))
  // 첫 기울기가 손을 뗀 속도와 같은 곡선이다.
  const easing = `cubic-bezier(0.33, ${Math.min(1, speed * duration / remaining / 3).toFixed(3)}, 0.67, 0.67)`
  const pull = element.animate({ translate: '0 100%' }, { duration, easing, fill: 'forwards' })
  pulls.set(element, pull)
  void pull.ready.then(() => { if (element.isConnected) close() })
}

/** 뒤를 덮은 어두운 면은 옅어지고 안의 창은 아래로 내려간다. */
export const leaveAsModalSheet = leaveWith((ghost) => {
  const sheet = ghost.firstElementChild
  if (sheet instanceof HTMLElement) {
    sheet.animate({ transform: 'translateY(100%)' }, { duration: 180, easing: EASING, fill: 'forwards' })
  }
  // 전체를 옅게 하면 내려가는 창에 뒤의 글자가 비친다.
  play(ghost, { backgroundColor: 'transparent' }, 180)
})

/** 같은 순간에 닫힌 창과 그 자리. 바로 다른 창이 열리면 창만 바뀐 것이다. */
let justClosed: { readonly dialog: HTMLDialogElement; readonly box: DOMRect; continued: boolean } | null = null
/** 닫혀서 옅어지는 중인 창. 저장이 끝나자마자 완료 창이 열리면 이 자리를 이어받는다. */
let fading: { readonly cover: HTMLElement; readonly box: DOMRect } | null = null

/** 화면 가운데 창을 연다. 다른 창에서 이어지면 어두운 면과 흰 면을 남긴 채 앞 창의 크기에서 새 창의 크기로 넓어진다. 뒤로 가기는 Esc와 같이 닫는다. `returning`은 위를 덮었던 화면이 걷히며 다시 보이는 창인지다. */
export function showDialog(dialog: HTMLDialogElement | null, returning = false) {
  if (!dialog) return
  holdBack(dialog, () => dialog.dispatchEvent(new Event('cancel', { cancelable: true })))
  const continuing = justClosed && justClosed.dialog !== dialog ? justClosed : null
  const taken = !continuing && fading?.cover.isConnected ? fading : null
  const previous = continuing?.box ?? taken?.box
  if (previous) dialog.dataset.continued = ''
  if (continuing) continuing.continued = true
  const shade = taken ? getComputedStyle(taken.cover).opacity : null
  taken?.cover.remove()
  fading = null
  dialog.showModal()
  // 화면을 다 덮는 창은 모바일 상세처럼 아래에서 올라온다. 옅게 겹치면 두 화면의 글자가 함께 보인다.
  if (coversScreen(dialog)) {
    dialog.dataset.page = ''
    if (returning) dialog.dataset.continued = ''
  }
  if (!previous || typeof dialog.animate !== 'function' || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
  // 옅어지던 만큼에서 다시 어두워져야 뒤를 덮은 면이 깜빡이지 않는다.
  if (shade !== null) dialog.animate({ opacity: [shade, '1'] }, { duration: 120, easing: 'ease-out', pseudoElement: '::backdrop' })
  const box = dialog.getBoundingClientRect()
  const hidden = [previous.top - box.top, box.right - previous.right, box.bottom - previous.bottom, previous.left - box.left].map((edge) => Math.max(0, edge))
  if (hidden.every((edge) => edge < 1)) return
  // 바깥으로 80px을 더 열어 두어야 다 넓어졌을 때 그림자가 갑자기 나타나지 않는다.
  dialog.animate({ clipPath: [`inset(${hidden.map((edge) => `${edge}px`).join(' ')} round 16px)`, 'inset(-80px round 16px)'] }, { duration: 180, easing: 'ease-out' })
}

/**
 * 화면 가운데 창을 닫는다. 창이 화면에서 사라지기 전에 불러야 하므로 `useLayoutEffect`의 정리에서 쓴다.
 * 화면을 다 덮은 창에서 다음 화면을 열었으면 그 화면을 가리키는 `coveredBy`를 준다. 다 덮일 때까지 창이 제자리에 남는다.
 */
export function closeDialog(dialog: HTMLDialogElement | null, coveredBy?: string) {
  if (!dialog) return
  releaseBack(dialog)
  const animated = dialog.open && typeof dialog.animate === 'function' && !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  const box = dialog.getBoundingClientRect()
  const page = coversScreen(dialog)
  const cover = document.createElement('div')
  if (animated) {
    cover.style.cssText = `position: fixed; inset: 0; z-index: 10000; overflow: hidden; pointer-events: none; background: ${page ? 'none' : getComputedStyle(dialog, '::backdrop').backgroundColor}`
    const copy = copyWithScroll(dialog)
    // 복제한 캔버스는 비어 있다. 공고문을 보던 창이 하얗게 바뀌며 닫히지 않게 그림도 옮긴다.
    const drawings = dialog.querySelectorAll('canvas')
    copy.querySelectorAll('canvas').forEach((canvas, index) => {
      if (drawings[index].width && drawings[index].height) canvas.getContext('2d')?.drawImage(drawings[index], 0, 0)
    })
    Object.assign(copy.style, { position: 'fixed', inset: 'auto', top: `${box.top}px`, left: `${box.left}px`, width: `${box.width}px`, height: `${box.height}px`, maxHeight: 'none', margin: '0' })
    cover.append(copy)
    cover.style.opacity = getComputedStyle(dialog).opacity
  }
  // 옆에서 나온 창은 나온 쪽으로 돌아간다.
  const leaveTo = getComputedStyle(dialog).getPropertyValue('--dialog-leave-to').trim() || 'translateY(8px)'
  dialog.close()
  const closed = { dialog, box, continued: false }
  justClosed = closed
  queueMicrotask(() => {
    if (justClosed === closed) justClosed = null
    // 다시 열렸거나 다른 창으로 이어졌으면 닫힌 것이 아니다.
    if (!animated || dialog.isConnected || closed.continued) return
    // 아래에 창이 남아 있으면 그 창이 body보다 위에 있어 그 안에 놓아야 보인다.
    ;([...document.querySelectorAll('body > dialog[open]')].at(-1) ?? document.body).append(cover)
    if (page && coveredBy) {
      // 하단 메뉴(610)보다 위, 모바일 상세(700)보다 아래
      cover.style.zIndex = '650'
      void removeWhenCovered(cover, coveredBy)
      return
    }
    if (page) {
      cover.firstElementChild!.animate({ transform: 'translateY(100%)' }, { duration: 240, easing: EASING, fill: 'forwards' }).onfinish = () => cover.remove()
      return
    }
    const sheet = box.top > 0 && box.bottom >= window.innerHeight
    const duration = sheet ? 180 : 140
    ;(cover.firstElementChild as HTMLElement).animate({ transform: sheet ? 'translateY(100%)' : leaveTo }, { duration, easing: EASING, fill: 'forwards' })
    if (!sheet) fading = { cover, box }
    play(cover, sheet ? { backgroundColor: 'transparent' } : { opacity: 0 }, duration)
  })
}

/** 새 화면이 다 올라올 때까지 기다린다. 끝내 오지 않아도 뒤 화면을 계속 가리지는 않는다. */
async function removeWhenCovered(cover: HTMLElement, coveredBy: string) {
  const until = performance.now() + 1000
  let page: Element | null = null
  while (!page && performance.now() < until) {
    await new Promise((resolve) => requestAnimationFrame(resolve))
    page = document.querySelector(`${coveredBy}:not([data-leaving])`)
  }
  await Promise.allSettled(page?.getAnimations().map((animation) => animation.finished) ?? [])
  cover.remove()
}

function coversScreen({ offsetWidth, offsetHeight }: HTMLElement) {
  return offsetWidth > 0 && offsetWidth >= document.documentElement.clientWidth && offsetHeight >= window.innerHeight
}

function play(ghost: HTMLElement, to: PropertyIndexedKeyframes, duration: number, easing = EASING) {
  const animation = ghost.animate(to, { duration, easing, fill: 'forwards' })
  const remove = () => ghost.remove()
  animation.onfinish = remove
  animation.oncancel = remove
  return animation
}

/** 패널이 닫히며 옆 칸의 배치가 바뀌어도 있던 자리에서 사라지게 한다. */
function keepPlace(ghost: HTMLElement, { left, top, width, height }: DOMRect) {
  const now = ghost.getBoundingClientRect()
  if (now.left === left && now.top === top && now.width === width && now.height === height) return
  Object.assign(ghost.style, { position: 'fixed', inset: 'auto', left: `${left}px`, top: `${top}px`, width: `${width}px`, height: `${height}px`, margin: '0', maxHeight: 'none', transition: 'none', translate: 'none' })
}

function hasSameKind(parent: HTMLElement, element: HTMLElement) {
  const kind = element.classList[0]
  return Boolean(kind) && [...parent.children].some((child) => child.classList.contains(kind))
}

function copyWithScroll(element: HTMLElement) {
  const ghost = element.cloneNode(true) as HTMLElement
  const originals = element.querySelectorAll<HTMLElement>('*')
  const copies = ghost.querySelectorAll<HTMLElement>('*')
  const scrolled = [...originals].flatMap((original, index) => original.scrollTop > 0 ? [[copies[index], original.scrollTop] as const] : [])
  for (const node of [ghost, ...copies]) {
    node.removeAttribute('id')
    // 복제하면 등장 효과가 처음부터 다시 돈다.
    node.style.animation = 'none'
  }
  ghost.inert = true
  ghost.setAttribute('aria-hidden', 'true')
  ghost.dataset.leaving = ''
  ghost.style.pointerEvents = 'none'
  // 복제본은 화면에 붙은 뒤에야 스크롤할 수 있다.
  queueMicrotask(() => queueMicrotask(() => { for (const [copy, top] of scrolled) copy.scrollTop = top }))
  return ghost
}

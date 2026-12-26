import { useRef, type PointerEvent } from 'react'

const COMMIT_PX = 60
const FLICK_PX = 24
const FLICK_SPEED = 0.45
/** 손을 떼는 속도는 떼기 직전 이만큼(ms)의 움직임으로 잰다 */
const RELEASE_WINDOW_MS = 80

/**
 * 시트를 위아래로 끄는 손가락을 따라간다. 끈 거리는 `--drag-y`에, 끄는 중인지는 `data-dragging`에 남긴다.
 * 충분히 끌거나 튕겼을 때만 onRelease를 부르고, 그때 true를 돌려주면 놓은 자리에서 닫히도록 끈 거리를 그대로 둔다.
 */
export function useVerticalDrag({ canStart, follow, onRelease }: {
  readonly canStart: (target: Element) => boolean
  /** 손가락이 움직인 거리만큼 시트가 실제로 움직일 거리 */
  readonly follow: (distance: number) => number
  /** speed: 손을 뗄 때의 속도(px/ms) */
  readonly onRelease: (direction: 'up' | 'down', speed: number) => boolean
}) {
  const drag = useRef<{ pointerId: number; y: number; time: number; recent: { y: number; time: number }[] } | null>(null)

  function start(event: PointerEvent<HTMLElement>) {
    if (!event.isPrimary || event.button !== 0 || drag.current) return
    // 포털로 띄운 대화상자의 손가락도 여기까지 올라오므로 시트 안에서 시작한 것만 받는다.
    if (!(event.target instanceof Element) || !event.currentTarget.contains(event.target)) return
    if (event.target.closest('button, a') || !canStart(event.target)) return
    drag.current = { pointerId: event.pointerId, y: event.clientY, time: event.timeStamp, recent: [] }
    event.currentTarget.setPointerCapture?.(event.pointerId)
  }

  function move(event: PointerEvent<HTMLElement>) {
    if (drag.current?.pointerId !== event.pointerId) return
    drag.current.recent = [...drag.current.recent.filter(({ time }) => event.timeStamp - time <= RELEASE_WINDOW_MS), { y: event.clientY, time: event.timeStamp }]
    event.currentTarget.style.setProperty('--drag-y', `${follow(event.clientY - drag.current.y)}px`)
    event.currentTarget.dataset.dragging = 'true'
  }

  function end(event: PointerEvent<HTMLElement>, cancelled: boolean) {
    const current = drag.current
    if (current?.pointerId !== event.pointerId) return
    drag.current = null
    delete event.currentTarget.dataset.dragging
    const distance = event.clientY - current.y
    const flicked = Math.abs(distance) > FLICK_PX && Math.abs(distance) / Math.max(1, event.timeStamp - current.time) > FLICK_SPEED
    const committed = !cancelled && (Math.abs(distance) >= COMMIT_PX || flicked)
    const from = current.recent.find(({ time }) => event.timeStamp - time <= RELEASE_WINDOW_MS)
    const speed = from ? Math.abs(event.clientY - from.y) / Math.max(1, event.timeStamp - from.time) : 0
    if (!committed || !onRelease(distance > 0 ? 'down' : 'up', speed)) event.currentTarget.style.removeProperty('--drag-y')
  }

  return {
    onPointerDown: start,
    onPointerMove: move,
    onPointerUp: (event: PointerEvent<HTMLElement>) => end(event, false),
    onPointerCancel: (event: PointerEvent<HTMLElement>) => end(event, true),
    onLostPointerCapture: (event: PointerEvent<HTMLElement>) => end(event, true),
  }
}

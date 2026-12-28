import { useCallback, useEffect, useRef, useState, type PointerEvent } from 'react'
import { FIT, fitFrame, keepInside, MAX_SCALE, moveView, nextStep, READING_SCALE, type Point, type ZoomFrame, type ZoomView } from './imageZoom.ts'

const CENTER: Point = { x: 0, y: 0 }
const TAP_MOVE_PX = 10
const TAP_MS = 300
const SECOND_TAP_PX = 30
const SWIPE_PX = 48
/** 넘길 그림이 없는 쪽으로 밀 때 손가락을 따라가는 정도 */
const END_PULL = 0.25
const ARROW_PAN_PX = 60
const ARROWS: Readonly<Record<string, Point>> = {
  ArrowLeft: { x: ARROW_PAN_PX, y: 0 }, ArrowRight: { x: -ARROW_PAN_PX, y: 0 },
  ArrowUp: { x: 0, y: ARROW_PAN_PX }, ArrowDown: { x: 0, y: -ARROW_PAN_PX },
}

type Direction = 1 | -1

interface Press extends Point {
  readonly time: number
}

interface Held {
  readonly imageKey: number
  readonly view: ZoomView
  /** 확대하지 않은 그림을 옆으로 민 거리 */
  readonly pull: number
  /** 손가락을 따라가는 것이 아니라 제자리까지 스스로 움직이는지 */
  readonly eased: boolean
}

const atRest = (imageKey: number): Held => ({ imageKey, view: FIT, pull: 0, eased: false })

/**
 * 그림 한 장을 확대하고 옮긴다. 그림이 바뀌면(`imageKey`) 화면에 맞춘 크기로 돌아간다.
 * 확대하지 않은 그림은 옆으로 미는 손가락을 따라오고, 충분히 밀고 놓으면 `onSwipe`를 부른다. 1은 다음, -1은 이전이다.
 */
export function useImageZoom(imageKey: number, { canSwipe, onSwipe }: {
  readonly canSwipe: (direction: Direction) => boolean
  readonly onSwipe: (direction: Direction) => void
}) {
  const stageRef = useRef<HTMLDivElement>(null)
  const imageRef = useRef<HTMLImageElement>(null)
  const [latest, setHeld] = useState(() => atRest(imageKey))
  const held = latest.imageKey === imageKey ? latest : atRest(imageKey)
  const { view } = held
  const fingers = useRef(new Map<number, Point>())
  /** 한 손가락으로 누르기 시작한 자리. 두 손가락이 닿으면 누르기도 밀기도 아니다. */
  const press = useRef<Press | null>(null)
  const lastTap = useRef<Press | null>(null)
  /** 처음 움직인 쪽이 옆인지. 위아래로 밀기 시작했으면 그림을 넘기지 않는다. */
  const across = useRef<boolean | null>(null)

  /** 그림이 아직 없으면 아무것도 하지 않는다. */
  const change = useCallback((update: (view: ZoomView, frame: ZoomFrame) => ZoomView, eased = false) => {
    const stage = stageRef.current?.getBoundingClientRect()
    const image = imageRef.current
    if (!stage || !image?.naturalWidth) return
    const frame = fitFrame(stage.width, stage.height, image.naturalWidth, image.naturalHeight)
    setHeld((current) => ({ ...atRest(imageKey), view: update(current.imageKey === imageKey ? current.view : FIT, frame), eased }))
  }, [imageKey])

  const pointIn = useCallback(({ clientX, clientY }: { readonly clientX: number, readonly clientY: number }): Point => {
    const { left, top, width, height } = stageRef.current!.getBoundingClientRect()
    return { x: clientX - left - width / 2, y: clientY - top - height / 2 }
  }, [])

  useEffect(() => {
    const stage = stageRef.current
    // 트랙패드로 벌리면 ctrl을 누른 휠로 온다. 막지 않으면 화면 전체가 커진다.
    const pinch = (event: WheelEvent) => {
      if (!event.ctrlKey) return
      event.preventDefault()
      const point = pointIn(event)
      change((current, frame) => moveView(current, frame, point, point, current.scale * Math.exp(-event.deltaY / 100)))
    }
    const refit = () => change(keepInside)
    stage?.addEventListener('wheel', pinch, { passive: false })
    window.addEventListener('resize', refit)
    return () => {
      stage?.removeEventListener('wheel', pinch)
      window.removeEventListener('resize', refit)
    }
  }, [change, pointIn])

  function step(direction: Direction) {
    change((current, frame) => moveView(current, frame, CENTER, CENTER, nextStep(current.scale, direction)), true)
  }

  /** 확대한 그림을 화살표로 옮긴다. 화살표가 아니면 false다. */
  function panByKey(key: string) {
    const pan = ARROWS[key]
    if (!pan) return false
    change((current, frame) => moveView(current, frame, CENTER, pan), true)
    return true
  }

  function follow(start: Press, point: Point) {
    if (across.current === null && distance(start, point) >= TAP_MOVE_PX) {
      across.current = Math.abs(point.x - start.x) > Math.abs(point.y - start.y)
    }
    if (!across.current) return
    const moved = point.x - start.x
    setHeld({ ...atRest(imageKey), pull: canSwipe(moved < 0 ? 1 : -1) ? moved : moved * END_PULL })
  }

  function tap(point: Press) {
    const before = lastTap.current
    if (!before || point.time - before.time > TAP_MS || distance(before, point) > SECOND_TAP_PX) {
      lastTap.current = point
      return
    }
    lastTap.current = null
    change((current, frame) => current.scale > 1 ? FIT : moveView(current, frame, point, point, READING_SCALE), true)
  }

  function release(event: PointerEvent, cancelled: boolean) {
    if (!fingers.current.delete(event.pointerId)) return
    const start = press.current
    press.current = null
    if (held.pull !== 0) setHeld({ ...atRest(imageKey), eased: true })
    if (cancelled || !start) return
    const end = { ...pointIn(event), time: event.timeStamp }
    const moved = distance(start, end)
    if (moved < TAP_MOVE_PX && end.time - start.time < TAP_MS) tap(end)
    const swiped = end.x - start.x
    const direction = swiped < 0 ? 1 : -1
    if (view.scale === 1 && event.pointerType !== 'mouse' && across.current && Math.abs(swiped) > SWIPE_PX && canSwipe(direction)) onSwipe(direction)
  }

  return {
    transform: `translate(${view.x + held.pull}px, ${view.y}px) scale(${view.scale})`,
    eased: held.eased,
    canZoomIn: view.scale < MAX_SCALE,
    canZoomOut: view.scale > 1,
    zoomIn: () => step(1),
    zoomOut: () => step(-1),
    panByKey,
    imageRef,
    stageProps: {
      ref: stageRef,
      onPointerDown(event: PointerEvent<HTMLElement>) {
        // 첫 손가락이 새로 닿았으면 앞서 뗀 것을 놓친 기록은 버린다(누르는 중에 그림이 사라진 경우).
        if (event.isPrimary) fingers.current.clear()
        if (event.button !== 0 || fingers.current.size === 2) return
        event.currentTarget.setPointerCapture?.(event.pointerId)
        const point = pointIn(event)
        press.current = fingers.current.size === 0 ? { ...point, time: event.timeStamp } : null
        across.current = null
        fingers.current.set(event.pointerId, point)
      },
      onPointerMove(event: PointerEvent<HTMLElement>) {
        if (!fingers.current.has(event.pointerId)) return
        const before = [...fingers.current.values()]
        fingers.current.set(event.pointerId, pointIn(event))
        const after = [...fingers.current.values()]
        if (after.length === 2) {
          const spread = distance(after[0]!, after[1]!) / Math.max(1, distance(before[0]!, before[1]!))
          change((current, frame) => moveView(current, frame, middle(before), middle(after), current.scale * spread))
          return
        }
        if (view.scale > 1) change((current, frame) => moveView(current, frame, before[0]!, after[0]!))
        else if (press.current && event.pointerType !== 'mouse') follow(press.current, after[0]!)
      },
      onPointerUp: (event: PointerEvent<HTMLElement>) => release(event, false),
      onPointerCancel: (event: PointerEvent<HTMLElement>) => release(event, true),
    },
  }
}

function distance(from: Point, to: Point) {
  return Math.hypot(to.x - from.x, to.y - from.y)
}

function middle([first, second]: readonly Point[]): Point {
  return { x: (first!.x + second!.x) / 2, y: (first!.y + second!.y) / 2 }
}

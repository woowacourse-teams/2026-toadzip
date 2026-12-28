export interface Point {
  readonly x: number
  readonly y: number
}

/** 화면에 맞춘 크기를 1로 본 배율과, 그림 칸 가운데에서 그림을 옮긴 거리 */
export interface ZoomView extends Point {
  readonly scale: number
}

/** 그림 칸과, 1배일 때 그 안에 그려진 그림의 크기 */
export interface ZoomFrame {
  readonly stageWidth: number
  readonly stageHeight: number
  readonly imageWidth: number
  readonly imageHeight: number
}

export const FIT: ZoomView = { scale: 1, x: 0, y: 0 }

/** 두 번째 배율부터 휴대폰 폭에서도 평면도의 치수를 읽을 수 있다. */
const STEPS = [1, 2.5, 4]
export const MAX_SCALE = STEPS[STEPS.length - 1]!
export const READING_SCALE = STEPS[1]!

export function nextStep(scale: number, direction: 1 | -1) {
  if (direction > 0) return STEPS.find((step) => step > scale) ?? MAX_SCALE
  return STEPS.findLast((step) => step < scale) ?? 1
}

export function fitFrame(stageWidth: number, stageHeight: number, naturalWidth: number, naturalHeight: number): ZoomFrame {
  const ratio = Math.min(stageWidth / naturalWidth, stageHeight / naturalHeight)
  return { stageWidth, stageHeight, imageWidth: naturalWidth * ratio, imageHeight: naturalHeight * ratio }
}

/** `from`에 있던 그림의 자리가 `to`에 오도록 옮기며 배율을 바꾼다. 점은 그림 칸 가운데가 원점이다. */
export function moveView(view: ZoomView, frame: ZoomFrame, from: Point, to: Point, scale = view.scale): ZoomView {
  const next = clamp(scale, 1, MAX_SCALE)
  const ratio = next / view.scale
  return keepInside({ scale: next, x: to.x - (from.x - view.x) * ratio, y: to.y - (from.y - view.y) * ratio }, frame)
}

/** 그림 밖의 빈 곳까지 끌려가지 않게 한다. */
export function keepInside({ scale, x, y }: ZoomView, frame: ZoomFrame): ZoomView {
  const reachX = Math.max(0, (frame.imageWidth * scale - frame.stageWidth) / 2)
  const reachY = Math.max(0, (frame.imageHeight * scale - frame.stageHeight) / 2)
  return { scale, x: clamp(x, -reachX, reachX), y: clamp(y, -reachY, reachY) }
}

function clamp(value: number, min: number, max: number) {
  // -0은 화면 값으로 '-0px'이 된다.
  return Math.min(max, Math.max(min, value)) || 0
}

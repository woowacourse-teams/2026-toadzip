import { expect, it } from 'vitest'
import { FIT, fitFrame, keepInside, MAX_SCALE, moveView, nextStep } from './imageZoom.ts'

// 휴대폰 그림 칸(360×400)에 가로로 긴 평면도(1200×600). 1배에서 360×180으로 그려진다.
const FRAME = fitFrame(360, 400, 1200, 600)

it('확대는 정해 둔 배율로만 오르내리고 양 끝에서 멈춘다', () => {
  expect([1, 2.5, 4].map((scale) => nextStep(scale, 1))).toEqual([2.5, 4, 4])
  expect([4, 2.5, 1].map((scale) => nextStep(scale, -1))).toEqual([2.5, 1, 1])
  // 손가락으로 벌려 만든 배율에서도 다음 단계로 간다.
  expect([nextStep(1.7, 1), nextStep(1.7, -1)]).toEqual([2.5, 1])
})

it('확대해도 가리킨 자리의 그림이 손가락 아래에 그대로 있다', () => {
  const finger = { x: 60, y: 20 }
  const zoomed = moveView(FIT, FRAME, finger, finger, 4)

  expect(zoomed.scale).toBe(4)
  // 1배에서 손가락 아래 있던 그림의 점(60, 20)이 4배에서 놓이는 화면 자리
  expect([60 * 4 + zoomed.x, 20 * 4 + zoomed.y]).toEqual([60, 20])
})

it('그림 끝을 지나 빈 곳까지 끌려가지 않는다', () => {
  const zoomed = moveView(FIT, FRAME, { x: 0, y: 0 }, { x: 0, y: 0 }, 2.5)

  const dragged = moveView(zoomed, FRAME, { x: 0, y: 0 }, { x: 5000, y: 5000 })

  // 가로는 (900-360)/2만큼, 세로는 (450-400)/2만큼만 움직일 수 있다.
  expect(dragged).toEqual({ scale: 2.5, x: 270, y: 25 })
  expect(moveView(FIT, FRAME, { x: 0, y: 0 }, { x: 80, y: 80 })).toEqual(FIT)
})

it('배율은 화면에 맞춘 크기와 최대 배율 사이에 머문다', () => {
  expect(moveView(FIT, FRAME, { x: 0, y: 0 }, { x: 0, y: 0 }, 99).scale).toBe(MAX_SCALE)
  expect(moveView({ scale: 2.5, x: 100, y: 10 }, FRAME, { x: 0, y: 0 }, { x: 0, y: 0 }, 0.2)).toEqual(FIT)
})

it('화면을 돌려 그림 칸이 넓어지면 벗어난 만큼 되돌린다', () => {
  const wide = fitFrame(800, 300, 1200, 600)

  expect(keepInside({ scale: 2.5, x: 700, y: 0 }, wide)).toEqual({ scale: 2.5, x: 350, y: 0 })
})

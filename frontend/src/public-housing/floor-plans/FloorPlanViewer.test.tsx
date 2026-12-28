import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'
import { FloorPlanViewer, type FloorPlanHousingType } from './FloorPlanViewer.tsx'
import { floorPlan } from './floorPlanTestSupport.ts'

const PERSPECTIVE = 'https://apply.lh.or.kr/perspective.jpg'

// jsdom은 배치와 그림 크기를 모른다. 그림 칸 360×400에 1200×600 평면도를 연 것으로 둔다.
beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 0, 360, 400))
  vi.spyOn(HTMLImageElement.prototype, 'naturalWidth', 'get').mockReturnValue(1200)
  vi.spyOn(HTMLImageElement.prototype, 'naturalHeight', 'get').mockReturnValue(600)
})
afterEach(() => { vi.restoreAllMocks(); vi.useRealTimers() })

function open(plans: readonly ComplexFloorPlan[], { initialIndex = 0, housingTypes = [] }: { initialIndex?: number, housingTypes?: readonly FloorPlanHousingType[] } = {}) {
  const onClose = vi.fn()
  render(<FloorPlanViewer plans={plans} initialIndex={initialIndex} complexName="가람마을" housingTypes={housingTypes} onClose={onClose} />)
  return onClose
}

const heading = () => screen.getByRole('heading').textContent
const picture = () => screen.getByRole<HTMLImageElement>('img')
const stage = () => screen.getByRole('group', { name: /^(평면도|투시도)$/ })
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const loadPicture = () => fireEvent.load(picture())
const scale = () => Number(/scale\((.+)\)/.exec(picture().style.transform)![1])

it('고른 주택형의 그림과 면적, 어느 공고의 그림인지를 보인다', () => {
  open([floorPlan('26A'), floorPlan('36A', { housingTypeIds: ['11', '12'] })], {
    initialIndex: 1,
    housingTypes: [{ housingTypeId: '11', exclusiveArea: 36.12 }, { housingTypeId: '12', exclusiveArea: 36.12 }],
  })

  const dialog = screen.getByRole('dialog', { name: '36A 평면도' })
  expect(dialog).toHaveAccessibleDescription('36.12㎡ · 10.9평 · 가람마을')
  expect(picture()).toHaveAttribute('src', 'https://apply.lh.or.kr/36A.jpg')
  expect(within(dialog).getByText('LH청약플러스 2026년 11월 12일 공고')).toBeVisible()
  expect(within(dialog).getByRole('link', { name: '공고 원문 보기, 새 창' })).toHaveAttribute('href', 'https://apply.lh.or.kr/notice')

  press('26A')
  expect(heading()).toBe('26A 평면도')
  expect(screen.getByRole('button', { name: '26A' })).toHaveAttribute('aria-pressed', 'true')
})

it('어느 주택형인지 확인되지 않은 평면도의 면적은 이름으로 짐작하지 않는다', () => {
  open([floorPlan('22평')], { housingTypes: [{ housingTypeId: '11', exclusiveArea: 22 }] })

  expect(screen.getByRole('dialog')).toHaveAccessibleDescription('전용면적은 공고문에서 확인 · 가람마을')
})

it('공공데이터 평면도는 함께 적힌 면적과 공공데이터임을 보인다', () => {
  open([floorPlan('59A', {
    exclusiveArea: 59.92, imageUrl: '/floor-plans/lh/a.webp',
    source: { agency: 'LH', kind: 'OPEN_DATA', name: '주택 평면도 현황', publishedDate: '2021-08-25', url: 'https://www.data.go.kr/data/15037046/fileData.do' },
  })])

  expect(screen.getByRole('dialog')).toHaveAccessibleDescription('59.92㎡ · 18.1평 · 가람마을')
  expect(screen.getByText('LH 2021년 8월 25일 공공데이터')).toBeVisible()
  expect(screen.getByRole('link', { name: '공공데이터 보기, 새 창' })).toHaveAttribute('href', 'https://www.data.go.kr/data/15037046/fileData.do')
})

it('주택형이 하나면 고르기를 두지 않는다', () => {
  open([floorPlan('26A')])

  expect(screen.queryByRole('group', { name: '주택형' })).toBeNull()
})

it('투시도가 없는 주택형을 거쳐도 투시도를 보던 것을 기억한다', () => {
  open([floorPlan('26A', { perspectiveImageUrl: PERSPECTIVE }), floorPlan('36A'), floorPlan('44A', { perspectiveImageUrl: PERSPECTIVE })])

  press('투시도')
  expect([heading(), picture().src]).toEqual(['26A 투시도', PERSPECTIVE])
  press('36A')
  expect(heading()).toBe('36A 평면도')
  expect(screen.queryByRole('group', { name: '도면 종류' })).toBeNull()
  press('44A')
  expect(heading()).toBe('44A 투시도')
})

it('그림을 받지 못하면 알리고, 다시 시도하면 같은 그림을 새로 받는다', () => {
  open([floorPlan('26A')])
  const failed = picture()
  fireEvent.error(failed)

  expect(screen.getByRole('alert')).toHaveTextContent('평면도를 불러오지 못했어요.')
  expect(screen.getByRole('button', { name: '확대' })).toHaveAttribute('aria-disabled', 'true')

  press('다시 시도')
  expect(picture()).not.toBe(failed)
  // 누른 단추가 사라져도 초점이 창 밖으로 빠지지 않아 화살표가 계속 듣는다.
  expect(screen.getByRole('dialog')).toContainElement(document.activeElement as HTMLElement)
  loadPicture()
  expect(screen.queryByRole('alert')).toBeNull()
  expect(screen.getByRole('button', { name: '확대' })).toHaveAttribute('aria-disabled', 'false')
})

it('그림이 늦으면 불러오는 중임을 알린다', () => {
  vi.useFakeTimers()
  open([floorPlan('26A')])

  expect(screen.queryByRole('status')).toBeNull()
  act(() => { vi.advanceTimersByTime(300) })
  expect(screen.getByRole('status')).toHaveTextContent('평면도 불러오는 중')
})

it('단추로 확대하고, 다른 주택형으로 바꾸면 화면에 맞춘 크기로 돌아간다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  loadPicture()

  expect(screen.getByRole('button', { name: '축소' })).toHaveAttribute('aria-disabled', 'true')
  press('확대')
  press('확대')
  press('확대')
  expect(scale()).toBe(4)
  expect(screen.getByRole('button', { name: '확대' })).toHaveAttribute('aria-disabled', 'true')

  press('36A')
  loadPicture()
  expect(scale()).toBe(1)
})

it('좌우 화살표로 주택형을 넘기고, 확대한 그림에서는 그림을 옮긴다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  const dialog = screen.getByRole('dialog')

  fireEvent.keyDown(dialog, { key: 'ArrowLeft' })
  expect(heading()).toBe('26A 평면도')
  fireEvent.keyDown(dialog, { key: 'ArrowRight' })
  fireEvent.keyDown(dialog, { key: 'ArrowRight' })
  expect(heading()).toBe('36A 평면도')

  loadPicture()
  press('확대')
  fireEvent.keyDown(screen.getByRole('button', { name: '확대' }), { key: 'ArrowLeft' })
  expect(heading()).toBe('36A 평면도')
  expect(picture().style.transform).toContain('translate(60px, 0px)')
})

it('확대했어도 주택형 고르기에서는 화살표가 주택형을 넘기고 초점도 따라간다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  loadPicture()
  press('확대')

  fireEvent.keyDown(screen.getByRole('button', { name: '26A' }), { key: 'ArrowRight' })

  expect(heading()).toBe('36A 평면도')
  expect(screen.getByRole('button', { name: '36A' })).toHaveFocus()
})

it('주택형을 바꿔도 같은 그림이면 보던 자리와 배율을 그대로 둔다', () => {
  const shared = { imageUrl: 'https://apply.lh.or.kr/shared.jpg' }
  open([floorPlan('26A', shared), floorPlan('26B', shared)])
  loadPicture()
  press('확대')
  const before = picture()

  press('26B')

  expect(heading()).toBe('26B 평면도')
  expect(picture()).toBe(before)
  expect(scale()).toBe(2.5)
})

it('기관이 이름에 덧붙인 말은 제목에서 빼고 고르기와 설명에 적는다', () => {
  open([floorPlan('26A-1형[고령자(주거약자용)]', { exclusiveArea: 26.64 }), floorPlan('26.85', { exclusiveArea: 26.85 })])

  expect(screen.getByRole('dialog', { name: '26A-1형 평면도' })).toHaveAccessibleDescription('26.64㎡ · 8.1평 · 고령자(주거약자용) · 가람마을')
  press('26.85㎡')
  expect(heading()).toBe('26.85㎡ 평면도')
  expect(screen.getByRole('dialog')).toHaveAccessibleDescription('8.1평 · 가람마을')
  expect(screen.getByRole('button', { name: '26A-1형 고령자(주거약자용)' })).toHaveAttribute('aria-pressed', 'false')
})

it('손가락으로 옆으로 밀면 주택형을 넘기고, 확대했을 때는 그림을 옮긴다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  loadPicture()
  const swipe = () => {
    fireEvent.pointerDown(stage(), { pointerId: 1, pointerType: 'touch', button: 0, clientX: 250, clientY: 200 })
    fireEvent.pointerMove(stage(), { pointerId: 1, pointerType: 'touch', clientX: 150, clientY: 205 })
    fireEvent.pointerUp(stage(), { pointerId: 1, pointerType: 'touch', clientX: 150, clientY: 205 })
  }

  press('확대')
  swipe()
  expect(heading()).toBe('26A 평면도')
  expect(picture().style.transform).toContain('translate(-100px')

  press('축소')
  swipe()
  expect(heading()).toBe('36A 평면도')
})

it('미는 동안 그림이 손가락을 따라오고, 덜 밀거나 넘길 그림이 없으면 제자리로 돌아간다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  loadPicture()
  const drag = (type: 'pointerDown' | 'pointerMove' | 'pointerUp', clientX: number) =>
    fireEvent[type](stage(), { pointerId: 1, pointerType: 'touch', button: 0, clientX, clientY: 200 })

  drag('pointerDown', 200)
  drag('pointerMove', 160)
  expect(picture().style.transform).toContain('translate(-40px')
  drag('pointerUp', 160)
  expect(picture().style.transform).toContain('translate(0px')

  drag('pointerDown', 100)
  drag('pointerMove', 200)
  expect(picture().style.transform).toContain('translate(25px')
  drag('pointerUp', 200)
  expect(picture().style.transform).toContain('translate(0px')
  expect(heading()).toBe('26A 평면도')
})

it('두 손가락을 벌리면 벌린 만큼 커지고, 떼어도 주택형이 넘어가지 않는다', () => {
  open([floorPlan('26A'), floorPlan('36A')])
  loadPicture()
  const finger = (type: 'pointerDown' | 'pointerMove' | 'pointerUp', pointerId: number, clientX: number) =>
    fireEvent[type](stage(), { pointerId, pointerType: 'touch', button: 0, clientX, clientY: 200 })

  finger('pointerDown', 1, 160)
  finger('pointerDown', 2, 200)
  finger('pointerMove', 1, 140)
  finger('pointerMove', 2, 220)
  finger('pointerUp', 1, 140)
  finger('pointerUp', 2, 220)

  expect(scale()).toBeCloseTo(2)
  expect(heading()).toBe('26A 평면도')
})

it('닫으면 창을 연 단추로 초점이 돌아간다', () => {
  const trigger = document.body.appendChild(document.createElement('button'))
  trigger.focus()
  const onClose = vi.fn()
  const { unmount } = render(<FloorPlanViewer plans={[floorPlan('26A')]} initialIndex={0} complexName="가람마을" housingTypes={[]} onClose={onClose} />)
  screen.getByRole('button', { name: '평면도 닫기' }).focus()

  press('평면도 닫기')
  fireEvent(screen.getByRole('dialog'), new Event('cancel', { cancelable: true }))
  expect(onClose).toHaveBeenCalledTimes(2)
  unmount()
  expect(trigger).toHaveFocus()
  trigger.remove()
})

import { describe, expect, it } from 'vitest'
import { SPREAD_ZOOM, bundleMarkers, bundleSplitZoom, spreadBoxes, type MarkerBox } from './markerCrowding.ts'

const ZOOM = 13
const EAST_100_PX = 100 * 360 / (512 * 2 ** ZOOM)

interface TestMarker { readonly id: string, readonly latitude: number, readonly longitude: number, readonly priority: number }

const BOX: MarkerBox<TestMarker> = { height: 55, width: () => 80, priority: ({ priority }) => priority }

function marker(id: string, eastPx: number, priority = 3): TestMarker {
  return { id, latitude: 37.55, longitude: 126.9 + eastPx / 100 * EAST_100_PX, priority }
}
const bundled = (markers: readonly TestMarker[], { zoom = ZOOM, shown = [] as readonly string[] } = {}) =>
  bundleMarkers(markers, zoom, new Set(shown), BOX).map((members) => members.map(({ id }) => id))

describe('bundleMarkers', () => {
  it('상자 폭에 틈을 더한 만큼 떨어지면 따로 두고, 그보다 가까우면 한 상자로 묶는다', () => {
    expect(bundled([marker('a', 0), marker('b', 86)])).toEqual([['a'], ['b']])
    expect(bundled([marker('a', 0), marker('b', 84)])).toEqual([['a', 'b']])
  })

  it('순서가 앞선 마커 자리에 묶고, 묶음끼리는 겹치지 않는다', () => {
    // a와 c는 서로 겹치지 않지만 둘 다 모집중 상자와 겹친다.
    expect(bundled([marker('a', 0), marker('모집중', 60, 1), marker('c', 120), marker('d', 200)]))
      .toEqual([['모집중', 'a', 'c'], ['d']])
  })

  it('겹치는 상자가 여럿이면 가까운 쪽에 묶되, 모집하는 단지를 모집하지 않는 상자에 넣지 않는다', () => {
    const boxes = [marker('모집중', 0, 1), marker('x', 100)]
    expect(bundled([...boxes, marker('y', 70)])).toEqual([['모집중'], ['x', 'y']])
    expect(bundled([...boxes, marker('공고중', 70, 2)])).toEqual([['모집중', '공고중'], ['x']])
  })

  it('같은 화면을 다시 나누면 묶음이 그대로다', () => {
    // 'm'은 'a'와 'z' 모두와 겹치고, 처음에는 'z'보다 먼저 자리를 찾는다.
    const markers = [marker('a', 0), marker('m', 70), marker('z', 100)]
    const first = bundled(markers)
    expect(first).toEqual([['a'], ['z', 'm']])
    expect(bundled(markers, { shown: first.map(([id]) => id) })).toEqual(first)
    expect(bundled(markers, { shown: ['z'] })).toEqual([['z', 'm'], ['a']])
  })

  it('확대해 자리가 나면 묶음이 갈라진다', () => {
    const near = [marker('a', 0), marker('b', 50)]
    expect(bundled(near)).toEqual([['a', 'b']])
    expect(bundled(near, { zoom: ZOOM + 1 })).toEqual([['a'], ['b']])
  })

  it('새 마커가 들어와도 보이던 상자가 묶음 자리를 지키고, 모집하는 단지만 그 자리를 넘겨받는다', () => {
    expect(bundled([marker('a', 0), marker('b', 30)], { shown: ['b'] })).toEqual([['b', 'a']])
    expect(bundled([marker('a', 0, 1), marker('b', 30)], { shown: ['b'] })).toEqual([['a', 'b']])
  })
})

describe('bundleSplitZoom', () => {
  it('묶음이 갈라지는 가장 가까운 배율을 고른다', () => {
    const near = [marker('a', 0), marker('b', 25)]
    const zoom = bundleSplitZoom(near, ZOOM, BOX)
    expect(bundled(near, { zoom })).toHaveLength(2)
    expect(bundled(near, { zoom: zoom - 0.5 })).toHaveLength(1)
  })

  it('조금만 확대해도 갈라지는 묶음도 한 단계는 확대한다', () => {
    expect(bundleSplitZoom([marker('a', 0), marker('b', 84)], ZOOM, BOX)).toBe(ZOOM + 1)
  })

  it('주소가 같아 갈라지지 않으면 비켜 놓는 배율까지 확대한다', () => {
    expect(bundleSplitZoom([marker('a', 0), marker('b', 0)], ZOOM, BOX)).toBe(SPREAD_ZOOM)
    expect(bundleSplitZoom([marker('a', 0), marker('b', 0)], SPREAD_ZOOM - 0.3, BOX)).toBe(SPREAD_ZOOM)
  })
})

describe('spreadBoxes', () => {
  const box = (id: string, eastPx: number) => ({ id, latitude: 37.55, longitude: 126.9 + eastPx / 100 * EAST_100_PX, width: 56, height: 38 })

  it('겹친 상자는 어느 둘도 겹치지 않게 비켜 놓는다', () => {
    const places = [['a', 0], ['b', 40], ['c', 95], ['같은 곳', 0]] as const
    const shifts = spreadBoxes(places.map(([id, x]) => box(id, x)), ZOOM)
    const placed = places.map(([id, x]) => ({ x: x + (shifts.get(id)?.x ?? 0), y: shifts.get(id)?.y ?? 0 }))
    placed.forEach((left, index) => placed.slice(index + 1).forEach((right) => {
      expect(Math.abs(left.x - right.x) >= 56 || Math.abs(left.y - right.y) >= 38).toBe(true)
    }))
  })

  it('비켜 놓아도 북쪽 상자는 북쪽에, 동쪽 상자는 동쪽에 남는다', () => {
    const north = { ...box('z-북', 4), latitude: 37.5505 }
    const shifts = spreadBoxes([north, box('a-남', 0), box('m-동', 45)], ZOOM)
    const y = (id: string) => shifts.get(id)?.y ?? 0
    const x = (id: string) => shifts.get(id)?.x ?? 0
    expect(y('z-북')).toBeLessThan(y('a-남'))
    expect(45 + x('m-동')).toBeGreaterThan(x('a-남'))
  })

  it('겹치지 않은 상자는 제자리에 둔다', () => {
    expect(spreadBoxes([box('a', 0), box('b', 60)], ZOOM).size).toBe(0)
  })
})

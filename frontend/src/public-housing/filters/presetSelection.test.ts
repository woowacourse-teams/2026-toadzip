import { describe, expect, it } from 'vitest'
import { selectedPresets, togglePresetRange, type RangeBounds } from './presetSelection.ts'

const PRESETS: readonly RangeBounds[] = [[0, 100], [100, 200], [200, 300], [300, 490], [500, 500]]
const WHOLE: RangeBounds = [0, 500]
const press = (range: RangeBounds, index: number) => togglePresetRange(PRESETS, selectedPresets(PRESETS, range, WHOLE), index)

describe('구간 단추 여러 개 고르기', () => {
  it('전체 범위에서는 아무 구간도 고르지 않은 것으로 보고, 누른 구간만 고른다', () => {
    expect(selectedPresets(PRESETS, WHOLE, WHOLE)).toEqual([false, false, false, false, false])
    expect(press(WHOLE, 1)).toEqual([100, 200])
  })
  it('다른 구간을 누르면 사이까지 이어 넓힌다', () => {
    expect(press([100, 200], 2)).toEqual([100, 300])
    expect(press([200, 300], 0)).toEqual([0, 300])
    expect(selectedPresets(PRESETS, [0, 300], WHOLE)).toEqual([true, true, true, false, false])
  })
  it('고른 구간을 다시 누르면 빠지고, 가운데를 빼면 낮은 쪽만 남는다', () => {
    expect(press([0, 300], 0)).toEqual([100, 300])
    expect(press([0, 300], 2)).toEqual([0, 200])
    expect(press([0, 300], 1)).toEqual([0, 100])
    expect(press([100, 200], 1)).toBeNull()
  })
  it('막대로 고른 어중간한 범위는 온전히 들어오는 구간만 고른 것으로 본다', () => {
    expect(selectedPresets(PRESETS, [50, 300], WHOLE)).toEqual([false, true, true, false, false])
  })
})

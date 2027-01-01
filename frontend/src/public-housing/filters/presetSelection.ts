export type RangeBounds = readonly [minimum: number, maximum: number]

/**
 * 구간 단추를 누른 뒤의 범위. 여러 구간을 함께 고를 수 있고, 떨어진 구간을 고르면 그 사이까지 잇는다.
 * 고른 구간을 다시 누르면 빠지며, 가운데를 빼면 아래쪽 구간만 남는다. 아무 구간도 남지 않으면 null(전체).
 */
export function togglePresetRange(presets: readonly RangeBounds[], selected: readonly boolean[], index: number): RangeBounds | null {
  const first = selected.indexOf(true)
  const last = selected.lastIndexOf(true)
  if (first === -1) return presets[index]
  if (!selected[index]) return join(presets, Math.min(first, index), Math.max(last, index))
  if (first === last) return null
  return index === first ? join(presets, first + 1, last) : join(presets, first, index - 1)
}

/** 지금 범위 안에 온전히 들어오는 구간. 전체 범위면 아무 구간도 고르지 않은 것이다. */
export function selectedPresets(presets: readonly RangeBounds[], [minimum, maximum]: RangeBounds, whole: RangeBounds) {
  const everything = minimum === whole[0] && maximum === whole[1]
  return presets.map(([presetMinimum, presetMaximum]) => !everything && presetMinimum >= minimum && presetMaximum <= maximum)
}

function join(presets: readonly RangeBounds[], first: number, last: number): RangeBounds {
  return [presets[first][0], presets[last][1]]
}

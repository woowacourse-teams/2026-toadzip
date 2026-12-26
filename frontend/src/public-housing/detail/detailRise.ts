let top: number | null = null

/** 다음에 열리는 모바일 상세가 화면 아래가 아니라 이 높이에서 올라오게 한다. */
export function riseDetailFrom(value: number) {
  top = value
}

/** 정해 둔 높이를 한 번만 쓴다. */
export function takeDetailRise() {
  const value = top
  top = null
  return value
}

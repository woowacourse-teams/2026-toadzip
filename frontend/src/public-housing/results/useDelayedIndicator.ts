import { useEffect, useRef, useState } from 'react'

export const INDICATOR_DELAY_MS = 300
export const INDICATOR_MIN_VISIBLE_MS = 500

// 빠른 응답에서 로딩 표시가 나타났다 바로 사라지는 깜빡임을 막는다.
// 지연 안에 끝나면 표시하지 않고, 한 번 표시했으면 최소 시간을 채운 뒤에만 내린다.
export function useDelayedIndicator(active: boolean) {
  const [phase, setPhase] = useState<'hidden' | 'due' | 'shown'>('hidden')
  const shownAtRef = useRef(0)
  // 시간이 다 된 순간 응답도 함께 왔으면 켜지 않는다. 켜면 막 나온 화면이 로딩으로 바뀌었다가 돌아온다.
  if (phase === 'due') setPhase(active ? 'shown' : 'hidden')
  const visible = phase === 'shown'

  useEffect(() => {
    if (active) {
      if (visible) return
      const timer = setTimeout(() => {
        shownAtRef.current = Date.now()
        setPhase('due')
      }, INDICATOR_DELAY_MS)
      return () => clearTimeout(timer)
    }
    if (!visible) return
    const remaining = INDICATOR_MIN_VISIBLE_MS - (Date.now() - shownAtRef.current)
    const timer = setTimeout(() => setPhase('hidden'), Math.max(0, remaining))
    return () => clearTimeout(timer)
  }, [active, visible])

  return visible
}

// 로딩 표시 규칙을 화면 값에 적용한다.
// 표시 전에는 마지막으로 끝난 화면을, 최소 표시 중에는 로딩 화면을 돌려준다. 닫힌 화면은 바로 반영한다.
export function useDelayedLoadingView<T>(value: T, loading: boolean, open: boolean): T {
  const indicatorVisible = useDelayedIndicator(loading)
  const [settled, setSettled] = useState(value)
  const [loadingValue, setLoadingValue] = useState(value)
  if (!loading && settled !== value) setSettled(value)
  if (loading && indicatorVisible && loadingValue !== value) setLoadingValue(value)
  if (loading) return indicatorVisible ? value : settled
  return indicatorVisible && open ? loadingValue : value
}

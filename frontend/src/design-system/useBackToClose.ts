import { useEffect, useLayoutEffect, useRef } from 'react'
import { holdBack, releaseBack } from './dialogBack.ts'

/** 창으로 띄우지 않는 면(필터, 검색 결과)도 열려 있는 동안 브라우저의 뒤로 가기에 먼저 닫힌다. */
export function useBackToClose(open: boolean, close: () => void) {
  const latest = useRef(close)
  useEffect(() => { latest.current = close })
  // 화면이 바뀌며 함께 닫히면 새 화면의 기록에 칸을 쌓기 전에 놓아야 한다.
  useLayoutEffect(() => {
    if (!open) return
    const owner = {}
    holdBack(owner, () => latest.current())
    return () => releaseBack(owner)
  }, [open])
}

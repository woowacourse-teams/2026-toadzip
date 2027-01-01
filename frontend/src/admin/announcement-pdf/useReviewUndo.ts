import { useEffect, useState } from 'react'

/** 되돌릴 수 있는 검토 수정 수. 넘으면 오래된 것부터 버린다. */
const limit = 100

/**
 * 검토표 수정 되돌리기·다시 하기. 관리자가 고친 값(record)만 쌓고, 불러오기·최신 값 반영처럼 바탕이 바뀌면 reset으로 비운다
 * (바뀐 바탕 위에 옛 검토를 되돌려 놓으면 최신 값이 사라지기 때문이다).
 * 입력칸 밖에서 Ctrl/⌘+Z로 되돌리고 Ctrl/⌘+Shift+Z·Ctrl+Y로 다시 한다. 입력칸 안에서는 브라우저의 글자 되돌리기를 그대로 둔다.
 * 다만 코드가 한 번에 채운 칸(data-filled)은 브라우저가 되돌리지 못하므로 그 안에서도 검토표를 되돌린다.
 */
export function useReviewUndo<T>(current: T | null, apply: (value: T) => void, enabled: boolean) {
  const [stacks, setStacks] = useState<{ past: T[]; future: T[] }>({ past: [], future: [] })
  const record = (next: T) => {
    if (current !== null && next !== current) setStacks(state => ({ past: [...state.past, current].slice(-limit), future: [] }))
    apply(next)
  }
  const undo = () => {
    const previous = stacks.past.at(-1)
    if (previous === undefined || current === null) return
    setStacks({ past: stacks.past.slice(0, -1), future: [current, ...stacks.future] })
    apply(previous)
  }
  const redo = () => {
    const next = stacks.future[0]
    if (next === undefined || current === null) return
    setStacks({ past: [...stacks.past, current], future: stacks.future.slice(1) })
    apply(next)
  }
  const reset = () => setStacks({ past: [], future: [] })
  useEffect(() => {
    if (!enabled) return
    const onKey = (event: globalThis.KeyboardEvent) => {
      if (!(event.metaKey || event.ctrlKey) || event.altKey) return
      const key = event.key.toLowerCase()
      if (key !== 'z' && key !== 'y') return
      const target = event.target instanceof HTMLElement ? event.target : null
      if (target && target.dataset.filled === undefined && (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName))) return
      event.preventDefault()
      if (key === 'y' || event.shiftKey) redo(); else undo()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  })
  return { record, undo, redo, reset, canUndo: stacks.past.length > 0, canRedo: stacks.future.length > 0 }
}

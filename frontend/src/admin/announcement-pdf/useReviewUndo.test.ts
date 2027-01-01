import { act, fireEvent, renderHook } from '@testing-library/react'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { useReviewUndo } from './useReviewUndo'

function setup(enabled = true) {
  return renderHook(() => {
    const [value, setValue] = useState<string | null>('처음')
    return { value, edits: useReviewUndo(value, setValue, enabled) }
  })
}

describe('검토표 되돌리기', () => {
  it('고친 값을 차례로 되돌리고 다시 하며, 되돌린 뒤 새로 고치면 다시 할 것은 버린다', () => {
    const { result } = setup()
    act(() => result.current.edits.record('하나'))
    act(() => result.current.edits.record('둘'))
    act(() => result.current.edits.undo())
    expect(result.current.value).toBe('하나')
    act(() => result.current.edits.undo())
    expect([result.current.value, result.current.edits.canUndo, result.current.edits.canRedo]).toEqual(['처음', false, true])
    act(() => result.current.edits.redo())
    expect(result.current.value).toBe('하나')
    act(() => result.current.edits.record('셋'))
    expect(result.current.edits.canRedo).toBe(false)
    act(() => result.current.edits.reset())
    expect([result.current.value, result.current.edits.canUndo]).toEqual(['셋', false])
  })

  it('입력칸 밖의 Ctrl/⌘+Z·Shift+Z만 되돌리기·다시 하기로 쓰고, 입력칸 안에서는 브라우저 글자 되돌리기에 맡긴다', () => {
    const { result } = setup()
    act(() => result.current.edits.record('하나'))
    const field = document.body.appendChild(document.createElement('input'))
    fireEvent.keyDown(field, { key: 'z', metaKey: true })
    expect(result.current.value).toBe('하나')
    fireEvent.keyDown(document.body, { key: 'z', ctrlKey: true })
    expect(result.current.value).toBe('처음')
    fireEvent.keyDown(document.body, { key: 'Z', metaKey: true, shiftKey: true })
    expect(result.current.value).toBe('하나')
    // 붙여넣거나 공고문에서 눌러 여러 칸을 한 번에 채운 칸은 브라우저가 되돌리지 못한다.
    field.dataset.filled = ''
    fireEvent.keyDown(field, { key: 'z', metaKey: true })
    expect(result.current.value).toBe('처음')
    field.remove()
  })

  it('검토 단계가 아니면 단축키를 듣지 않는다', () => {
    const { result } = setup(false)
    act(() => result.current.edits.record('하나'))
    fireEvent.keyDown(document.body, { key: 'z', ctrlKey: true })
    expect(result.current.value).toBe('하나')
  })
})

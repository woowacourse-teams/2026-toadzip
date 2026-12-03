import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { Switch } from './Switch'

describe('Switch', () => {
  it('이름과 켜짐 여부를 스위치로 알리고 누르면 반대 값을 넘긴다', () => {
    const changed = vi.fn()
    const { rerender } = render(<Switch label="자동 수집·추출" checked={false} onChange={changed} />)
    const control = screen.getByRole('switch', { name: '자동 수집·추출' })
    expect(control).not.toBeChecked()
    fireEvent.click(control)
    expect(changed).toHaveBeenLastCalledWith(true)
    rerender(<Switch label="자동 수집·추출" checked onChange={changed} />)
    expect(control).toBeChecked()
    fireEvent.click(control)
    expect(changed).toHaveBeenLastCalledWith(false)
  })

  it('관리자 화면의 기본 버튼 모양을 받지 않도록 공용 부품으로 표시한다', () => {
    // 관리자 기본 버튼 규칙은 data-design-system이 없는 button에만 높이·여백·테두리를 입힌다(admin-system.css).
    render(<Switch label="자동 수집·추출" checked={false} onChange={vi.fn()} />)
    expect(screen.getByRole('switch', { name: '자동 수집·추출' })).toHaveAttribute('data-design-system')
  })

  it('disabled 스위치는 값을 바꾸지 않는다', () => {
    const changed = vi.fn()
    render(<Switch label="자동 수집·추출" checked={false} disabled onChange={changed} />)
    fireEvent.click(screen.getByRole('switch', { name: '자동 수집·추출' }))
    expect(changed).not.toHaveBeenCalled()
  })
})

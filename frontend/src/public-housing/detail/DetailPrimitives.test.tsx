import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { DetailCloseButton } from './DetailPrimitives'

it('마이페이지 복귀는 기존 닫기 자리에 짧은 문구와 명확한 접근성 이름을 제공한다', () => {
  const close = vi.fn()
  const view = render(<DetailCloseButton label="단지 상세 닫기" onClose={close} returnToMyPage />)
  const button = screen.getByRole('button', { name: '마이페이지로 돌아가기' })
  expect(button).toHaveTextContent('마이페이지')
  expect(screen.getAllByRole('button')).toHaveLength(1)
  fireEvent.click(button)
  expect(close).toHaveBeenCalledOnce()
  view.rerender(<DetailCloseButton label="단지 상세 닫기" onClose={close} />)
  expect(screen.getByRole('button', { name: '단지 상세 닫기' })).toBeVisible()
  expect(screen.queryByText('마이페이지')).not.toBeInTheDocument()
})

it('닫기를 두 번 누르면 두 번째 누름은 그 자리로 온 다른 버튼에 닿지 않고, 그다음 누름은 닿는다', () => {
  const other = vi.fn()
  render(<><DetailCloseButton label="단지 상세 닫기" onClose={vi.fn()} /><button type="button" onClick={other}>가격</button></>)
  fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }), { detail: 1 })
  fireEvent.click(screen.getByRole('button', { name: '가격' }), { detail: 2 })
  expect(other).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: '가격' }), { detail: 1 })
  expect(other).toHaveBeenCalledOnce()
})

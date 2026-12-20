import { render } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Icon } from './Icon'

describe('Icon', () => {
  it('장식용 SVG로 기본 선 속성과 경로를 렌더링한다', () => {
    const { container } = render(<Icon name="notice" size={20} />)
    const svg = container.querySelector('svg')
    expect(svg).toHaveAttribute('aria-hidden', 'true')
    expect(svg).toHaveAttribute('viewBox', '0 0 24 24')
    expect(svg).toHaveAttribute('width', '20')
    expect(svg).toHaveAttribute('stroke-width', '1.8')
    expect(svg?.querySelectorAll('path')).toHaveLength(2)
  })

  it('active일 때 민트 듀오톤 채움 경로를 함께 렌더링한다', () => {
    const { container } = render(<Icon name="inbox" active />)
    const paths = container.querySelectorAll('svg path')
    expect(paths).toHaveLength(2)
    expect(paths[0]).toHaveAttribute('d')
  })

  it('filled일 때 첫 번째 본체 경로만 currentColor로 채운다', () => {
    const { container } = render(<Icon name="bell" filled data-state="requested" />)
    const svg = container.querySelector('svg')
    const paths = container.querySelectorAll('svg path')
    expect(svg).toHaveAttribute('data-state', 'requested')
    expect(paths).toHaveLength(2)
    expect(paths[0]).toHaveAttribute('fill', 'currentColor')
    expect(paths[1]).not.toHaveAttribute('fill')
  })

  it('center 아이콘은 외곽 링·눈금과 솔리드 중심원을 함께 그린다', () => {
    const { container } = render(<Icon name="center" />)
    const paths = container.querySelectorAll('svg path')
    expect(paths).toHaveLength(2)
  })
})

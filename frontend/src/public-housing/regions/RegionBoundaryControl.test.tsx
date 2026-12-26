import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { RegionBoundaryControl } from './RegionBoundaryControl.tsx'

function props() {
  return {
    presentation: 'header' as const,
    name: '경기도 수원시 장안구',
    shortName: '장안구',
    complexCount: 0,
    status: 'ready' as const,
    canRecenter: true,
    listExpanded: false,
    onOpenList: vi.fn(),
    onRecenter: vi.fn(),
    onClear: vi.fn(),
    onRetry: vi.fn(),
  }
}

describe('RegionBoundaryControl', () => {
  it('목록을 접으면 목록 다시 열기와 지도 맞추기·지역 해제를 함께 보인다', () => {
    const callbacks = props()
    render(<RegionBoundaryControl {...callbacks} presentation="collapsed" />)
    const reopen = screen.getByRole('button', { name: '경기도 수원시 장안구 단지 목록 보기' })
    expect(reopen).toHaveAttribute('aria-expanded', 'false')
    expect(reopen).toHaveTextContent(/^장안구0곳$/)
    fireEvent.click(reopen)
    expect(callbacks.onOpenList).toHaveBeenCalledOnce()
    fireEvent.click(screen.getByRole('button', { name: '지도 맞추기' }))
    expect(callbacks.onRecenter).toHaveBeenCalledOnce()
    fireEvent.click(screen.getByRole('button', { name: '지역 해제' }))
    expect(callbacks.onClear).toHaveBeenCalledOnce()
  })

  it('목록 제목 옆에서는 두 조작만 보이고 서로 독립적으로 동작한다', () => {
    const callbacks = props()
    render(<RegionBoundaryControl {...callbacks} />)
    expect(screen.queryByRole('button', { name: /목록 보기/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '지도 맞추기' }))
    expect(callbacks.onRecenter).toHaveBeenCalledOnce()
    expect(callbacks.onClear).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: '지역 해제' }))
    expect(callbacks.onClear).toHaveBeenCalledOnce()
  })

  it('긴 지역명이 잘려도 전체 이름을 알 수 있다', () => {
    const name = '제주특별자치도 서귀포시 아주 긴 지역 이름'
    render(<RegionBoundaryControl {...props()} presentation="collapsed" name={name} />)
    expect(screen.getByRole('button', { name: `${name} 단지 목록 보기` })).toHaveAttribute('title', name)
  })

  it('실패 안내의 재시도는 지도 맞추기와 별도로 동작한다', () => {
    const callbacks = props()
    render(<RegionBoundaryControl {...callbacks} status="error" />)
    const alert = screen.getByRole('alert')
    expect(alert).toHaveTextContent('지역 경계를 불러오지 못했어요.')
    fireEvent.click(within(alert).getByRole('button', { name: '다시 시도' }))
    expect(callbacks.onRetry).toHaveBeenCalledOnce()
    expect(callbacks.onRecenter).not.toHaveBeenCalled()
  })

  it('이동할 범위를 모르는 지역에는 지도 맞추기를 두지 않는다', () => {
    render(<RegionBoundaryControl {...props()} canRecenter={false} status="idle" />)
    expect(screen.queryByRole('button', { name: '지도 맞추기' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '지역 해제' })).toBeEnabled()
  })
})

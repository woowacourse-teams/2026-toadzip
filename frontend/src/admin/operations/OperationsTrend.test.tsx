import { fireEvent, render, screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { OperationsTrend } from './OperationsTrend'

it('가입 막대에 마우스를 올리면 날짜, 인원과 전날부터의 증감을 보여 주고 벗어나면 닫는다', () => {
  render(<OperationsTrend label="가입" points={[
    { day: '2026-10-31', count: 0 }, { day: '2026-11-01', count: 6 }, { day: '2026-11-02', count: 4 },
  ]} />)
  const chart = screen.getByRole('group', { name: '가입 일별 추이' })
  const bars = within(chart).getAllByRole('button')
  fireEvent.pointerEnter(bars[1])
  const tip = screen.getByRole('tooltip')
  expect(tip).toHaveTextContent('11.01')
  expect(tip).toHaveTextContent('가입 6명')
  expect(tip).toHaveTextContent('전일 대비 6명 증가')
  fireEvent.keyDown(document.body, { key: 'Escape' })
  expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  fireEvent.pointerEnter(bars[2])
  expect(screen.getByRole('tooltip')).toHaveTextContent('전일 대비 2명 감소')
  fireEvent.pointerLeave(chart)
  expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
})

it('신청과 취소를 구분하고 첫날 직전의 값과 미집계 상태를 반영한다', () => {
  render(<OperationsTrend label="신청" secondaryLabel="취소" priorDay={{ day: '2026-11-01', count: 5, secondary: null }}
    points={[{ day: '2026-11-02', count: 5, secondary: 2 }, { day: '2026-11-03', count: null, secondary: 0 }]} />)
  const [first, last] = screen.getAllByRole('button')
  fireEvent.click(first)
  expect(screen.getByRole('tooltip')).toHaveTextContent(/신청 5건.*전일과 동일.*취소 2건.*전일 비교 불가/)
  fireEvent.keyDown(first, { key: 'ArrowRight' })
  expect(last).toHaveFocus()
  expect(screen.getByRole('tooltip')).toHaveTextContent(/신청 미집계.*취소 0건.*전일 대비 2건 감소/)
  fireEvent.keyDown(last, { key: 'Escape' })
  expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
})

it('첫날과 누락된 날짜 다음 날에는 앞선 값을 전날로 간주하지 않는다', () => {
  render(<OperationsTrend label="가입" points={[{ day: '2026-10-31', count: 4 }, { day: '2026-11-02', count: 9 }]} />)
  for (const bar of screen.getAllByRole('button')) {
    fireEvent.focus(bar)
    expect(screen.getByRole('tooltip')).toHaveTextContent('전일 비교 불가')
  }
})

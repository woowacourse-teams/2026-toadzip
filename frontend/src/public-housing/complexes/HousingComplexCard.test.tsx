import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { HousingComplexCard, type HousingComplexCardData } from './HousingComplexCard'

const COMPLEX: HousingComplexCardData = {
  complexId: '17',
  name: '서울가람 행복주택',
  agencyCode: 'LH',
  context: '신길동 · 행복주택',
  area: '36~44㎡(11~14평)',
  depositMin: 50_000_000,
  depositMax: 70_000_000,
  monthlyRentMin: 205_500,
  monthlyRentMax: 300_000,
  recruitment: { label: '접수중', tone: 'applying', schedule: '1월 8일 접수 마감', urgent: false, countdown: { visible: 'D-16', accessible: '접수 마감까지 16일' } },
}

function renderCard(changes: Partial<HousingComplexCardData> = {}) {
  const onSelect = vi.fn()
  const onHover = vi.fn()
  render(<HousingComplexCard complex={{ ...COMPLEX, ...changes }} onSelect={onSelect} onHover={onHover} />)
  return { card: screen.getByRole('article', { name: COMPLEX.name }), onHover, onSelect }
}

function amount(card: HTMLElement, label: string) {
  return within(card).getByText(label).nextElementSibling
}

describe('HousingComplexCard', () => {
  it('모집 상태, 이름, 동네와 유형, 가장 낮은 금액, 접수 날짜와 면적 순서로 읽힌다', () => {
    const { card } = renderCard()
    expect(card).toHaveTextContent(/^접수중\|D-16서울가람 행복주택신길동 · 행복주택보증금5,000만원부터월세205,500원부터1월 8일 접수 마감전용 36~44㎡\(11~14평\)$/)
  })

  it.each([
    ['최저와 최고가 같으면', { depositMin: 50_000_000, depositMax: 50_000_000 }, '보증금', '5,000만원'],
    ['한쪽 금액만 알면', { depositMin: null, depositMax: 70_000_000 }, '보증금', '7,000만원'],
    ['0원은 실제 금액이라', { monthlyRentMin: 0, monthlyRentMax: 0 }, '월세', '0원'],
    ['보증금의 만원 아래는 버려서', { depositMin: 24_567_000, depositMax: null }, '보증금', '2,456만원'],
    ['음수와 숫자가 아닌 값은 빼고', { depositMin: -1, depositMax: 0 }, '보증금', '0원'],
  ])('%s 그 금액 하나만 보인다', (_, changes, label, expected) => {
    expect(amount(renderCard(changes).card, label)).toHaveTextContent(new RegExp(`^${expected}$`))
  })

  it('보증금만 내는 집이 섞이면 월세를 0원부터가 아니라 범위로 적는다', () => {
    const { card } = renderCard({ monthlyRentMin: 0, monthlyRentMax: 246_900 })
    expect(amount(card, '월세')).toHaveTextContent(/^0~246,900원$/)
  })

  it('이번 공고의 금액이 아니면 이전 임대 조건이라고 적는다', () => {
    const { card } = renderCard({ pastAmounts: true })
    expect(amount(card, '이전 보증금')).toHaveTextContent('5,000만원부터')
    expect(amount(card, '이전 월세')).toHaveTextContent('205,500원부터')
  })

  it('모르는 금액은 자리를 만들지 않는다', () => {
    const { card } = renderCard({ depositMin: null, depositMax: Number.NaN, monthlyRentMin: null, monthlyRentMax: null })
    expect(within(card).queryByText('보증금')).not.toBeInTheDocument()
    expect(within(card).queryByText('월세')).not.toBeInTheDocument()
  })

  it('모집하지 않으면 상태와 접수 날짜를 붙이지 않는다', () => {
    const { card } = renderCard({ recruitment: null })
    expect(within(card).queryByText(/접수|공고중/)).not.toBeInTheDocument()
    expect(within(card).getByText(COMPLEX.context)).toBeVisible()
  })

  it('곧 끝나는 접수만 급한 날짜로 구분한다', () => {
    const { card } = renderCard({ recruitment: { label: '접수중', tone: 'applying', schedule: '오늘 접수 마감', urgent: true, countdown: null } })
    expect(within(card).getByText('오늘 접수 마감')).toHaveAttribute('data-urgent', 'true')
  })

  it('이름을 누르면 단지를 열고, 돌아올 때 찾을 표시를 단추에 남긴다', () => {
    const { onSelect } = renderCard()
    const open = screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    expect(open).toHaveAttribute('data-complex-detail-trigger', '17')
    fireEvent.click(open)
    expect(onSelect).toHaveBeenCalledExactlyOnceWith('17')
  })

  it('마우스가 떠나도 키보드 포커스가 남아 있으면 지도 마커 강조를 유지한다', () => {
    const { card, onHover } = renderCard()
    const open = screen.getByRole('button')
    fireEvent.mouseEnter(card)
    fireEvent.mouseLeave(card)
    expect(onHover.mock.calls).toEqual([['17'], [null]])
    open.focus()
    fireEvent.mouseEnter(card)
    fireEvent.mouseLeave(card)
    expect(onHover).toHaveBeenLastCalledWith('17')
    open.blur()
    expect(onHover).toHaveBeenLastCalledWith(null)
  })

  it('상세를 마우스로 닫아 돌아온 초점으로는 지도 마커를 강조하지 않는다', () => {
    const { card, onHover } = renderCard()
    card.parentElement!.dataset.focusInput = 'pointer'
    screen.getByRole('button').focus()
    expect(onHover).toHaveBeenLastCalledWith(null)
  })
})

import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { CostLease } from '../../housing/monthlyCost'
import { LeaseMonthlyCost, MonthlyCostBar, MonthlyCostRow } from './MonthlyCost'
import { BUDGET_KEY, saveBudget } from './useBudget'

const BASE = { deposit: 30_000_000, monthlyRent: 100_000 }
const RAISED = { deposit: 50_000_000, monthlyRent: 20_000 }

function renderTable(leases: readonly CostLease[] = [{ ...BASE, raised: RAISED }]) {
  return render(<><MonthlyCostBar paysRent /><table><tbody><MonthlyCostRow name="101호" columns={3} leases={leases} /></tbody></table></>)
}

const open = (action: '계산하기' | '수정') => { fireEvent.click(screen.getByRole('button', { name: new RegExp(`^월 부담 계산.*${action}$`) })); return screen.getByRole('dialog', { name: '월 부담 계산' }) }
const cash = () => screen.getByRole('textbox', { name: '보증금에 쓸 자금' })
const rate = () => screen.getByRole('textbox', { name: /^대출 금리/ })
/** 값은 창이 걷힌 뒤에 바뀐다. */
const press = (name: string) => { fireEvent.click(screen.getByRole('button', { name })); act(() => vi.runAllTimers()) }
const calculate = () => press('계산하기')
const costText = () => screen.queryByRole('row')?.textContent ?? null

describe('월 부담 계산', () => {
  beforeEach(() => { vi.useFakeTimers(); saveBudget(null) })
  afterEach(() => { vi.useRealTimers(); act(() => saveBudget(null)) })

  it('자금과 금리를 넣기 전에는 표에 아무것도 붙이지 않고, 계산하면 줄마다 월 부담과 근거를 보인다', () => {
    renderTable()
    expect(costText()).toBeNull()
    expect(screen.getByRole('button', { name: /^월 부담 계산/ })).toHaveTextContent('월세 + 부족한 보증금의 월 이자')

    open('계산하기')
    fireEvent.click(screen.getByRole('button', { name: '1,000만원 더하기' }))
    fireEvent.click(screen.getByRole('button', { name: '1,000만원 더하기' }))
    fireEvent.change(rate(), { target: { value: '6' } })
    expect(costText()).toBeNull()
    calculate()

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(costText()).toBe('101호 예상 월 부담150,000원부족한 보증금 1,000만원 · 월 이자 50,000원101호 보증금 최대 전환 시170,000원보증금 5,000만원 · 월세 20,000원부족한 보증금 3,000만원 · 월 이자 150,000원')
    expect(screen.getByRole('button', { name: /^월 부담 계산/ })).toHaveTextContent('보증금에 쓸 자금 2,000만원 · 연 6%')
    expect(screen.getByText('월세 + 부족한 보증금의 월 이자 · 관리비 제외')).toBeVisible()
    expect(JSON.parse(localStorage.getItem(BUDGET_KEY)!)).toEqual({ cash: 20_000_000, loanRate: 6 })
  })

  it('금리를 비우면 부족한 보증금까지만 적고, 월 금액 자리에는 전환 뒤 월세만 둔다', () => {
    renderTable()
    open('계산하기')
    fireEvent.change(cash(), { target: { value: '2,000' } })
    calculate()
    expect(costText()).toBe('101호 부족한 보증금 1,000만원101호 보증금 최대 전환 시월세 20,000원보증금 5,000만원 · 부족한 보증금 3,000만원')
    expect(screen.getByRole('button', { name: /^월 부담 계산/ })).toHaveTextContent('금리 미입력')
  })

  it('넣은 자금이 보증금보다 많으면 금리와 상관없이 월세가 곧 월 부담이다', () => {
    act(() => saveBudget({ cash: 30_000_000, loanRate: null }))
    renderTable([{ ...BASE, raised: { deposit: 30_000_000, monthlyRent: 90_000 } }])
    expect(costText()).toBe('101호 예상 월 부담100,000원이자 없음101호 보증금 최대 전환 시90,000원보증금 3,000만원 · 월세 90,000원 · 이자 없음')
  })

  it('대상마다 금액이 다르면 가장 낮은 값이 누구의 것인지 적고, 세 대상부터는 줄여 적는다', () => {
    act(() => saveBudget({ cash: 30_000_000, loanRate: 4 }))
    const higher = { ...BASE, monthlyRent: 200_000, target: '고령자' }
    const lowest = (...targets: string[]) => targets.map((target) => ({ ...BASE, target }))
    const { unmount } = renderTable([...lowest('청년 1순위', '수급자'), higher])
    expect(costText()).toBe('101호 예상 월 부담100,000원청년 1순위 · 수급자 기준 · 이자 없음')
    unmount()
    renderTable([...lowest('청년 1순위', '수급자', '대학생'), higher])
    expect(costText()).toContain('청년 1순위 외 2개 대상 기준')
  })

  it('대상이 하나뿐인 집도 누구의 값인지 적고, 이미 고른 대상이면 되풀이하지 않는다', () => {
    act(() => saveBudget({ cash: 30_000_000, loanRate: 4 }))
    const row = (targetSettled: boolean) => <table><tbody><MonthlyCostRow name="26A" columns={3} leases={[{ ...BASE, target: '수급자' }]} targetSettled={targetSettled} /></tbody></table>
    const { rerender } = render(row(false))
    expect(costText()).toBe('26A 예상 월 부담100,000원수급자 기준 · 이자 없음')
    rerender(row(true))
    expect(costText()).toBe('26A 예상 월 부담100,000원이자 없음')
  })

  it('계산한 뒤에만 첫 값이 보이는 곳까지 화면을 내린다', () => {
    const scrolled = vi.fn(function (this: Element) { return this.textContent })
    Element.prototype.scrollIntoView = scrolled
    act(() => saveBudget({ cash: 0, loanRate: 4 }))
    renderTable()
    act(() => saveBudget({ cash: 5_000_000, loanRate: 4 }))
    expect(scrolled).not.toHaveBeenCalled()

    open('수정')
    fireEvent.change(cash(), { target: { value: '2000' } })
    scrolled.mockClear()
    calculate()
    expect(scrolled.mock.results.map(({ value }) => value)).toEqual([costText()])
  })

  it('표의 부족한 보증금은 보증금처럼 만원 아래를 버리고, 펼친 내용에는 그대로 적는다', () => {
    act(() => saveBudget({ cash: 0, loanRate: 3 }))
    const lease = { deposit: 104_644_000, monthlyRent: 10_000 }
    renderTable([lease])
    expect(costText()).toBe('101호 예상 월 부담271,610원부족한 보증금 1억 464만원 · 월 이자 261,610원')
    expect(render(<LeaseMonthlyCost lease={lease} />).container).toHaveTextContent('부족한 보증금 1억 464만 4,000원')
  })

  it('저장할 수 없는 값이면 창을 닫지 않고 고칠 칸으로 옮긴다', () => {
    renderTable()
    const dialog = open('계산하기')
    calculate()
    expect(within(dialog).getByRole('alert')).toHaveTextContent('0 이상의 금액을 입력해 주세요.')
    expect(cash()).toHaveFocus()

    // 글자나 점만 지우면 다른 금액이 되므로 그대로 두고 알린다.
    for (const value of ['1500.5', '5억', '-1']) {
      fireEvent.change(cash(), { target: { value } })
      calculate()
      expect(within(dialog).getByRole('alert')).toHaveTextContent('만원 단위 숫자로 입력해 주세요.')
      fireEvent.click(screen.getByRole('button', { name: '100만원 더하기' }))
      expect(cash()).toHaveValue(value)
    }

    fireEvent.change(cash(), { target: { value: '0' } })
    for (const [value, message] of [['31', '30 이하의 금리를 입력해 주세요.'], ['.', '0 이상의 금리를 입력해 주세요.'], ['-4', '0 이상의 금리를 입력해 주세요.']]) {
      fireEvent.change(rate(), { target: { value } })
      calculate()
      expect(within(dialog).getByRole('alert')).toHaveTextContent(message)
      expect(rate()).toHaveFocus()
    }
    fireEvent.change(cash(), { target: { value: '1000001' } })
    calculate()
    expect(cash()).toHaveFocus()
    expect(localStorage.getItem(BUDGET_KEY)).toBeNull()
  })

  it('다시 열면 넣은 값이 남아 있고, 계산하지 않고 닫으면 그대로 두며, 지우면 표에서도 사라진다', () => {
    act(() => saveBudget({ cash: 5_000_000, loanRate: 3.5 }))
    renderTable()
    const before = costText()
    open('수정')
    expect([cash(), rate()].map((input) => (input as HTMLInputElement).value)).toEqual(['500', '3.5'])
    fireEvent.change(cash(), { target: { value: '9000' } })
    fireEvent.click(screen.getByRole('button', { name: '월 부담 계산 닫기' }))
    expect(costText()).toBe(before)

    open('수정')
    press('입력값 지우기')
    expect(costText()).toBeNull()
    expect(localStorage.getItem(BUDGET_KEY)).toBeNull()
  })

  it('금액을 모르는 임대 조건에는 월 부담을 적지 않는다', () => {
    act(() => saveBudget({ cash: 0, loanRate: 3 }))
    expect(render(<LeaseMonthlyCost lease={{ deposit: null, monthlyRent: 100_000 }} />).container).toBeEmptyDOMElement()
  })
})

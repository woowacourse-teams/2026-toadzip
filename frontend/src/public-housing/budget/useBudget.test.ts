import { act, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BUDGET_KEY, saveBudget, useBudget } from './useBudget'

/** 다른 탭이 저장한 것처럼 저장소를 바꾸고 알린다. */
function changeInAnotherTab(text: string) {
  localStorage.setItem(BUDGET_KEY, text)
  window.dispatchEvent(new StorageEvent('storage', { key: BUDGET_KEY }))
}

describe('가진 돈과 대출 금리', () => {
  afterEach(() => { vi.restoreAllMocks(); saveBudget(null) })

  it('넣은 값을 떠 있는 모든 화면에 바로 적용하고 지우면 저장소에서도 없앤다', () => {
    const first = renderHook(useBudget)
    const second = renderHook(useBudget)
    act(() => saveBudget({ cash: 20_000_000, loanRate: null }))
    expect([first.result.current, second.result.current]).toEqual([{ cash: 20_000_000, loanRate: null }, { cash: 20_000_000, loanRate: null }])
    act(() => saveBudget(null))
    expect([first.result.current, localStorage.getItem(BUDGET_KEY)]).toEqual([null, null])
  })

  it('다른 탭에서 바꾼 값을 따라가고, 읽을 수 없거나 범위를 벗어난 값은 없는 것으로 본다', () => {
    const { result } = renderHook(useBudget)
    act(() => changeInAnotherTab('{"cash":5000000,"loanRate":3.5}'))
    expect(result.current).toEqual({ cash: 5_000_000, loanRate: 3.5 })
    for (const broken of ['{', '[]', '{"cash":-1,"loanRate":3}', '{"cash":"5","loanRate":3}', '{"cash":5,"loanRate":300}', '{"cash":5}']) {
      act(() => changeInAnotherTab(broken))
      expect(result.current).toBeNull()
    }
  })

  it('상세를 닫아 둔 사이 다른 탭에서 지운 값은 다시 열어도 나오지 않는다', () => {
    const closed = renderHook(useBudget)
    act(() => saveBudget({ cash: 50_000_000, loanRate: 3 }))
    closed.unmount()
    changeInAnotherTab('null')
    expect(renderHook(useBudget).result.current).toBeNull()
  })

  it('저장소가 막혀도 화면이 떠 있는 동안은 넣은 값을 쓴다', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('blocked') })
    const { result } = renderHook(useBudget)
    act(() => saveBudget({ cash: 0, loanRate: 4 }))
    expect(result.current).toEqual({ cash: 0, loanRate: 4 })
  })
})

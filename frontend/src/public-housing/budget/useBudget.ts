import { useSyncExternalStore } from 'react'
import type { Budget } from '../../housing/monthlyCost'

export const BUDGET_KEY = 'toadzip.budget.v1'
export const MOST_CASH = 10_000_000_000
export const HIGHEST_RATE = 30

const listeners = new Set<() => void>()
/** 지금 쓰는 값. 아직 저장소에서 읽지 않았으면 undefined다. 저장소가 막힌 브라우저에서도 화면이 떠 있는 동안은 이 값을 쓴다. */
let current: Budget | null | undefined

function load(): Budget | null {
  try {
    const value = JSON.parse(localStorage.getItem(BUDGET_KEY) ?? 'null') as Partial<Budget> | null
    return value !== null && typeof value === 'object' && within(value.cash, MOST_CASH) && (value.loanRate === null || within(value.loanRate, HIGHEST_RATE))
      ? { cash: value.cash, loanRate: value.loanRate } : null
  } catch {
    return null
  }
}

function within(value: unknown, most: number): value is number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= most
}

function read(): Budget | null {
  if (current === undefined) current = load()
  return current
}

/** 다른 탭에서 바꾸거나 지운 값을 따라간다. */
function reload() {
  current = undefined
  for (const listener of listeners) listener()
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  // 상세를 닫아 둔 사이에 바뀐 값도 놓치지 않게 떼지 않는다. 같은 함수라 여러 번 붙여도 한 번만 듣는다.
  window.addEventListener('storage', reload)
  return () => { listeners.delete(listener) }
}

/** 이 브라우저에만 두고 서버로 보내지 않는다. null이면 지운다. */
export function saveBudget(budget: Budget | null) {
  current = budget
  try {
    if (budget === null) localStorage.removeItem(BUDGET_KEY)
    else localStorage.setItem(BUDGET_KEY, JSON.stringify(budget))
  } catch { /* 저장소를 쓸 수 없으면 다음에 열 때 기억하지 않는다. */ }
  for (const listener of listeners) listener()
}

/** 공고와 단지 상세가 함께 쓰는, 사용자가 넣은 보증금에 쓸 자금과 대출 금리 */
export function useBudget(): Budget | null {
  return useSyncExternalStore(subscribe, read)
}

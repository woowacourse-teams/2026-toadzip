import { describe, expect, it } from 'vitest'
import { lowestMonthlyCost, monthlyCost } from './monthlyCost'

describe('한 달에 드는 돈', () => {
  const lease = (deposit: number | null, monthlyRent: number | null) => ({ deposit, monthlyRent })

  it('모자란 보증금의 이자를 월세에 더한다', () => {
    expect(monthlyCost(lease(100_000_000, 0), { cash: 20_000_000, loanRate: 3.5 }))
      .toEqual({ loan: 80_000_000, interest: 233_333, total: 233_333 })
    expect(monthlyCost(lease(28_900_000, 93_020), { cash: 20_000_000, loanRate: 3.5 }))
      .toEqual({ loan: 8_900_000, interest: 25_958, total: 118_978 })
  })

  it('가진 돈으로 보증금이 되면 금리와 상관없이 월세만 든다', () => {
    const covered = { loan: 0, interest: 0, total: 232_520 }
    expect(monthlyCost(lease(1_000_000, 232_520), { cash: 1_000_000, loanRate: null })).toEqual(covered)
    expect(monthlyCost(lease(1_000_000, 232_520), { cash: 20_000_000, loanRate: 3.5 })).toEqual(covered)
  })

  it('금리를 모르면 빌릴 돈까지만 알고, 0%는 이자가 없다', () => {
    expect(monthlyCost(lease(30_000_000, 100_000), { cash: 0, loanRate: null })).toEqual({ loan: 30_000_000, interest: null, total: null })
    expect(monthlyCost(lease(30_000_000, 100_000), { cash: 0, loanRate: 0 })).toEqual({ loan: 30_000_000, interest: 0, total: 100_000 })
  })

  it('보증금이나 월세를 모르면 계산하지 않는다', () => {
    expect(monthlyCost(lease(null, 100_000), { cash: 0, loanRate: 3 })).toBeNull()
    expect(monthlyCost(lease(1_000_000, null), { cash: 0, loanRate: 3 })).toBeNull()
    expect(lowestMonthlyCost([lease(null, null)], { cash: 0, loanRate: 3 })).toBeNull()
  })

  it('대상마다 다르면 보증금이 아니라 한 달에 드는 돈이 가장 적은 대상의 값을 고른다', () => {
    const leases = [{ ...lease(1_000_000, 232_520), target: '청년 1순위' }, { ...lease(20_000_000, 137_520), target: '청년 2순위' }]
    expect(lowestMonthlyCost(leases, { cash: 0, loanRate: 3 })).toMatchObject({ cost: { total: 187_520 }, targets: ['청년 2순위'] })
    // 금리를 몰라 이자를 셈할 수 없는 대상보다 값이 나오는 대상을 먼저 보인다.
    expect(lowestMonthlyCost(leases, { cash: 1_000_000, loanRate: null })).toMatchObject({ cost: { loan: 0, interest: 0, total: 232_520 }, targets: ['청년 1순위'] })
    expect(lowestMonthlyCost(leases, { cash: 0, loanRate: null })?.cost.loan).toBe(1_000_000)
  })

  it('최대 전환은 기본 금액을 고른 대상의 것만 짝짓는다', () => {
    const first = { ...lease(1_000_000, 88_960), target: '청년 1순위' }
    const second = { ...lease(2_000_000, 105_300), target: '청년 2순위', raised: lease(5_600_000, 89_800) }
    const budget = { cash: 10_000_000, loanRate: 4 }
    expect(lowestMonthlyCost([first, second], budget)).toMatchObject({ cost: { total: 88_960 }, raised: null, targets: ['청년 1순위'] })
    expect(lowestMonthlyCost([second], budget)).toMatchObject({ cost: { total: 105_300 }, raised: { deposit: 5_600_000, monthlyRent: 89_800, cost: { total: 89_800 } }, targets: ['청년 2순위'] })
  })

  it('기본 금액이 같으면 최대 전환이 가장 낮은 대상을 고르고, 값이 모두 같으면 대상을 적지 않는다', () => {
    const base = { ...lease(1_000_000, 100_000) }
    const budget = { cash: 10_000_000, loanRate: 4 }
    const leases = [{ ...base, target: 'A', raised: lease(5_000_000, 80_000) }, { ...base, target: 'B', raised: lease(5_000_000, 70_000) }, { ...base, target: 'C' }]
    expect(lowestMonthlyCost(leases, budget)).toMatchObject({ raised: { cost: { total: 70_000 } }, targets: ['B'] })
    expect(lowestMonthlyCost([{ ...base, target: 'A' }, { ...base, target: 'B' }], budget)?.targets).toEqual([])
  })

  it('금리를 몰라 빌릴 돈이 같으면 월세가 낮은 대상을 순서와 상관없이 고르고 이름을 밝힌다', () => {
    const budget = { cash: 0, loanRate: null }
    const high = { ...lease(2_000_000, 120_000), target: 'B', raised: lease(5_600_000, 110_000) }
    const low = { ...lease(2_000_000, 100_000), target: 'A', raised: lease(5_600_000, 90_000) }
    for (const leases of [[high, low], [low, high]]) {
      expect(lowestMonthlyCost(leases, budget)).toMatchObject({ raised: { monthlyRent: 90_000 }, targets: ['A'] })
    }
    const sameRent = [{ ...high, ...lease(2_000_000, 100_000) }, low]
    expect(lowestMonthlyCost(sameRent, budget)).toMatchObject({ raised: { monthlyRent: 90_000 }, targets: ['A'] })
  })
})

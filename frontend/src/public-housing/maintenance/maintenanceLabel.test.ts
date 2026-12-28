import { describe, expect, it } from 'vitest'
import { commonFeesByArea, feeMonths, feeRange, usageBreakdown } from './maintenanceLabel'

describe('commonFeesByArea', () => {
  it('제곱미터 아래만 다른 주택형은 한 줄로 묶고 작은 면적부터 적는다', () => {
    expect(commonFeesByArea([
      { exclusiveArea: 59.98, maintenanceFee: 86_900 }, { exclusiveArea: 49.82, maintenanceFee: 72_200 },
      { exclusiveArea: 49.9, maintenanceFee: 72_300 },
    ])).toEqual([{ area: '49㎡', fee: '72,300원' }, { area: '59㎡', fee: '86,900원' }])
  })

  it('면적이나 관리비를 모르는 주택형은 뺀다', () => {
    expect(commonFeesByArea([{ exclusiveArea: null, maintenanceFee: null }, { exclusiveArea: 36, maintenanceFee: null }])).toEqual([])
  })
})

describe('feeRange', () => {
  it.each([
    [[75_100, 116_600, null], '75,100~116,600원'],
    [[75_100], '75,100원'],
    [[75_100, 76_000], '76,000원'],
    [[75_100, 76_100], '75,100~76,100원'],
    [[null, undefined], null],
  ])('%j를 %s로 적는다', (fees, expected) => {
    expect(feeRange(fees)).toBe(expected)
  })
})

describe('usageBreakdown', () => {
  it('난방비가 들어 있지 않으면 난방 미포함이라고 밝힌다', () => {
    expect(usageBreakdown({ total: 30_300, electricity: 19_900, water: 9_900, heating: null })).toBe('전기 19,900원 · 수도 9,900원 · 난방 미포함')
  })

  it('세 항목으로 설명되지 않는 금액은 기타로 적는다', () => {
    expect(usageBreakdown({ total: 89_300, electricity: 46_400, water: 20_300, heating: 18_500 })).toBe('전기 46,400원 · 수도 20,300원 · 난방 18,500원 · 기타 4,100원')
  })
})

describe('feeMonths', () => {
  it.each([
    [['2026-10', '2026-10'], '2026년 10월'],
    [['2026-10', '2026-08'], '2026년 8~10월'],
    [['2027-01', '2026-11'], '2026년 11월~2027년 1월'],
    [[], null],
  ])('%j를 %s로 적는다', (months, expected) => {
    expect(feeMonths(months)).toBe(expected)
  })
})

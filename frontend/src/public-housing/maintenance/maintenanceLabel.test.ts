import { describe, expect, it } from 'vitest'
import { commonFeesByArea, feeRange } from './maintenanceLabel'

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

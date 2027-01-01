import { withCommas } from '../shared/moneyText'
import { cellsOf, leaseOf, type SheetHousingType, type SupplySheet } from '../supply/supplySheet'

const kindLabel = { WINNER: '모집', RESERVE: '예비' } as const

/** 주택형의 모집·예비 수. 다른 주택형과 함께 뽑는 수는 이 주택형만의 수로 읽히지 않게 밝힌다. 적힌 수가 없으면 null이다. */
export function countText(sheet: SupplySheet, type: SheetHousingType) {
  const cells = cellsOf(sheet, type.key).map(cell => cell.key)
  const counts = (['WINNER', 'RESERVE'] as const).flatMap(kind => {
    const quotas = sheet.quotas.filter(quota => quota.kind === kind && quota.members.some(member => cells.includes(member)))
    const sum = quotas.reduce((total, quota) => total + quota.count, 0)
    return quotas.length ? [`${kindLabel[kind]} ${sum}${quotas.some(quota => quota.members.some(member => !cells.includes(member))) ? '(함께 모집)' : ''}`] : []
  })
  return counts.length ? counts.join(' · ') : null
}
type Money = 'rentalDeposit' | 'monthlyRent'
/** 주택형의 공급대상별 금액 */
const moneyOf = (sheet: SupplySheet, type: SheetHousingType, field: Money) => cellsOf(sheet, type.key).map(cell => leaseOf(sheet, cell.key)?.[field] ?? null)
/** 금액 범위. 금액이 빈 공급대상이 섞여 있으면 함께 적는다. */
export function moneyText(sheet: SupplySheet, type: SheetHousingType, field: Money) {
  const all = moneyOf(sheet, type, field), amounts = all.filter(amount => amount !== null).toSorted((a, b) => Number(a) - Number(b))
  if (!amounts.length) return '없음'
  const [low, high] = [amounts[0], amounts.at(-1)!].map(withCommas)
  return `${low === high ? low : `${low} ~ ${high}`}${amounts.length < all.length ? ' · 일부 없음' : ''}`
}


const NAMED = 3
/** 빈 주택형을 찾아갈 수 있게 몇 개는 이름까지 적는다. */
function missingText(label: string, types: SheetHousingType[]) {
  if (!types.length) return []
  const names = types.slice(0, NAMED).map(type => `${type.complexName} ${type.name ?? ''}`.trim()).join(', ')
  return [`${label} 빈 주택형 ${types.length}개: ${names}${types.length > NAMED ? ' 외' : ''}`]
}
/** 모집 수도 예비 수도 없는 공급대상이 있는 주택형 */
function lacksCount(sheet: SupplySheet, type: SheetHousingType) {
  const cells = cellsOf(sheet, type.key)
  return !cells.length || cells.some(cell => !sheet.quotas.some(quota => quota.members.includes(cell.key)))
}
/** 적용할 공급표에서 모집수나 금액이 빈 공급대상이 있는 주택형. 빈 채로 공개되기 전에 알아차리게 한다. 전세형 공고는 월 임대료가 없다. */
export function missingSupply(sheet: SupplySheet, jeonse: boolean): string[] {
  const lacks = (field: Money) => sheet.housingTypes.filter(type => moneyOf(sheet, type, field).some(amount => amount === null))
  return [...missingText('모집수가', sheet.housingTypes.filter(type => lacksCount(sheet, type))), ...missingText('보증금이', lacks('rentalDeposit')),
    ...jeonse ? [] : missingText('월 임대료가', lacks('monthlyRent'))]
}

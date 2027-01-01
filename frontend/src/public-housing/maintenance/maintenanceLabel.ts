import { formatHousingMoneyWon } from '../../housing/housingMoney.ts'

/** 이보다 작은 차이는 따로 적을 만한 금액이 아니다. */
const NEGLIGIBLE = 1_000

/** 49.82㎡와 49.86㎡처럼 이름만 다른 주택형이 줄줄이 나오지 않게 49㎡ 한 줄로 묶는다. */
export function commonFeesByArea(housingTypes: readonly { readonly exclusiveArea: number | null, readonly maintenanceFee: number | null }[]) {
  const fees = new Map<number, number[]>()
  for (const { exclusiveArea, maintenanceFee } of housingTypes) {
    if (exclusiveArea === null || maintenanceFee === null) continue
    const area = Math.floor(exclusiveArea)
    fees.set(area, [...fees.get(area) ?? [], maintenanceFee])
  }
  return [...fees].sort(([left], [right]) => left - right).map(([area, amounts]) => ({ area: `${area}㎡`, fee: feeRange(amounts) }))
}

/** 75,100원, 여럿이면 75,100~116,600원. 거의 같으면 높은 쪽 하나만 적는다. 아는 금액이 없으면 null */
export function feeRange(fees: readonly (number | null | undefined)[]) {
  const known = fees.filter((fee): fee is number => fee != null)
  if (known.length === 0) return null
  const [lowest, highest] = [Math.min(...known), Math.max(...known)]
  return highest - lowest < NEGLIGIBLE ? formatHousingMoneyWon(highest) : `${lowest.toLocaleString('ko-KR')}~${formatHousingMoneyWon(highest)}`
}

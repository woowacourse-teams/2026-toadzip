import type { AverageUsageFee } from '../../housing/publicHousing.ts'
import { formatHousingMoneyWon } from '../../housing/housingMoney.ts'

/** 이보다 작은 차이와 나머지는 따로 적을 만한 금액이 아니다. */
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

/** 개별사용료가 무엇으로 이루어졌는지. 난방비가 들어 있지 않으면 난방까지 낸 금액으로 읽히지 않게 밝힌다. */
export function usageBreakdown({ total, electricity, water, heating }: AverageUsageFee) {
  const remainder = total - (electricity ?? 0) - (water ?? 0) - (heating ?? 0)
  return [
    electricity !== null && `전기 ${formatHousingMoneyWon(electricity)}`,
    water !== null && `수도 ${formatHousingMoneyWon(water)}`,
    heating !== null && `난방 ${formatHousingMoneyWon(heating)}`,
    remainder >= NEGLIGIBLE && `기타 ${formatHousingMoneyWon(remainder)}`,
    heating === null && '난방 미포함',
  ].filter((part): part is string => Boolean(part)).join(' · ')
}

/** 2026년 10월. 단지마다 공개한 달이 다르면 2026년 8~10월 */
export function feeMonths(months: readonly string[]) {
  const sorted = [...new Set(months)].sort()
  const first = sorted[0]
  const last = sorted.at(-1)
  if (!first || !last) return null
  const [firstYear, firstMonth] = first.split('-').map(Number)
  const [lastYear, lastMonth] = last.split('-').map(Number)
  if (first === last) return `${firstYear}년 ${firstMonth}월`
  return firstYear === lastYear ? `${firstYear}년 ${firstMonth}~${lastMonth}월` : `${firstYear}년 ${firstMonth}월~${lastYear}년 ${lastMonth}월`
}

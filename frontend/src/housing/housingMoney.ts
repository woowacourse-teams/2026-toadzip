import { MISSING_DATA_LABEL } from './missingData.ts'

export interface HousingMoneyParts {
  readonly digits: string
  readonly unit: '원' | '만원' | '억'
}

/** 원 단위 금액을 반올림하지 않고 서비스의 만원/억 표기로 변환한다. */
export function housingMoneyParts(value: number | null): HousingMoneyParts | null {
  if (value === null || !Number.isFinite(value) || value < 0) return null

  const divisor = value >= 100_000_000 ? 100_000_000 : value >= 10_000 ? 10_000 : 1
  const unit = divisor === 100_000_000 ? '억' : divisor === 10_000 ? '만원' : '원'
  if (Number.isInteger(value)) {
    const amount = BigInt(value)
    const base = BigInt(divisor)
    const whole = (amount / base).toLocaleString('ko-KR')
    const fraction = (amount % base).toString()
      .padStart(String(divisor).length - 1, '0')
      .replace(/0+$/, '')
    return { digits: fraction ? `${whole}.${fraction}` : whole, unit }
  }
  return {
    digits: (value / divisor).toLocaleString('ko-KR', { maximumFractionDigits: 20 }),
    unit,
  }
}

export function formatHousingMoney(value: number | null): string {
  const amount = housingMoneyParts(value)
  return amount === null ? MISSING_DATA_LABEL : `${amount.digits}${amount.unit}`
}

/** 상세 화면에서는 축약하거나 버리지 않고 원 단위 금액을 표시한다. */
export function formatHousingMoneyWon(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value) || value < 0) return MISSING_DATA_LABEL
  return `${value.toLocaleString('ko-KR', { maximumFractionDigits: 20 })}원`
}

/** 원 단위 금액을 버리지 않고 읽는 순서대로 억·만·원으로 나눠 표시한다. 예: 1억 2,000만원, 42만 5,000원 */
export function formatHousingMoneyReadable(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value) || value < 0) return MISSING_DATA_LABEL
  if (!Number.isInteger(value)) return formatHousingMoneyWon(value)
  if (value === 0) return '0원'

  const amount = BigInt(value)
  const eok = amount / 100_000_000n
  const man = (amount % 100_000_000n) / 10_000n
  const won = amount % 10_000n
  const parts = [
    eok > 0n ? `${eok.toLocaleString('ko-KR')}억` : null,
    man > 0n ? `${man.toLocaleString('ko-KR')}만` : null,
    won > 0n ? won.toLocaleString('ko-KR') : null,
  ].filter((part) => part !== null)
  return `${parts.join(' ')}원`
}

/** 보증금은 만원 아래를 버려 짧게 적는다. 예: 24,567,000원 → '2,456만원' */
export function depositLabel(value: number) {
  return value < 10_000 ? formatHousingMoneyWon(value) : formatHousingMoneyReadable(Math.floor(value / 10_000) * 10_000)
}

/**
 * 보증금만 내는 집과 월세를 내는 집이 섞인 단지면 월세를 '0~246,900원'으로 적는다.
 * 가장 낮은 보증금과 월세 0원은 서로 다른 집의 값이라, '0원부터'로 적으면 없는 조합으로 읽힌다.
 */
export function mixedRentLabel(minimum: number | null, maximum: number | null) {
  return minimum === 0 && maximum !== null && maximum > 0 ? `0~${formatHousingMoneyWon(maximum)}` : null
}

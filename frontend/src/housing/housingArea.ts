import { MISSING_DATA_LABEL } from './missingData'

export function formatHousingArea(value: number | null, missingLabel = MISSING_DATA_LABEL) {
  if (value === null || !Number.isFinite(value)) return missingLabel
  return `${value.toLocaleString('ko-KR', { maximumFractionDigits: 2 })}㎡`
}

/** 55.92㎡ · 16.9평 */
export function formatAreaWithPyeong(area: number) {
  return `${formatHousingArea(area)} · ${(area * 0.3025).toFixed(1)}평`
}

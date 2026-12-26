import { MISSING_DATA_LABEL } from './missingData'

export function formatHousingArea(value: number | null, missingLabel = MISSING_DATA_LABEL) {
  if (value === null || !Number.isFinite(value)) return missingLabel
  return `${value.toLocaleString('ko-KR', { maximumFractionDigits: 2 })}㎡`
}

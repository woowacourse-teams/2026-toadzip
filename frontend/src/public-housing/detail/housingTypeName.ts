import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'

/**
 * 면적 옆에 적을 주택형 이름. 면적을 되풀이할 뿐이거나 모르는 이름이면 null이다.
 * '31'처럼 숫자뿐인 이름은 면적이나 층으로 읽히므로 이름임을 밝힌다.
 */
export function typeNameBesideArea(type: string, area: number | null) {
  if (area !== null && (type === String(Math.trunc(area)) || Number(type) === area || type === MISSING_DATA_LABEL)) return null
  return /^\d+$/.test(type) ? `${type}타입` : type
}

const BOUNDARY_REGION_KEY = 'boundaryRegionCode'
// '지역' 필터가 따로 적던 이름. 예전에 공유한 주소를 고른 지역으로 읽는다.
const LEGACY_REGION_KEY = 'complexRegionCode'
const REGION_CODE = /^(?:\d{2}|\d{5}|\d{8}00)$/

export function parseRegionBoundaryCode(query: URLSearchParams): string | null {
  const values = query.getAll(query.has(BOUNDARY_REGION_KEY) ? BOUNDARY_REGION_KEY : LEGACY_REGION_KEY)
  return values.length === 1 && REGION_CODE.test(values[0]) ? values[0] : null
}

export function setRegionBoundaryCode(query: URLSearchParams, code: string | null) {
  const next = new URLSearchParams(query)
  next.delete(BOUNDARY_REGION_KEY)
  next.delete(LEGACY_REGION_KEY)
  if (code !== null && REGION_CODE.test(code)) {
    next.set(BOUNDARY_REGION_KEY, code)
  }
  return next
}

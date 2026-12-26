import { describe, expect, it } from 'vitest'
import { parseRegionBoundaryCode, setRegionBoundaryCode } from './regionBoundaryLocation.ts'

describe('region boundary location', () => {
  it('고른 지역을 읽고, 없으면 예전 주소의 지역 필터를 고른 지역으로 읽는다', () => {
    expect(parseRegionBoundaryCode(new URLSearchParams('boundaryRegionCode=41110&complexRegionCode=11'))).toBe('41110')
    expect(parseRegionBoundaryCode(new URLSearchParams('complexRegionCode=11'))).toBe('11')
    expect(parseRegionBoundaryCode(new URLSearchParams('boundaryRegionCode=11'))).toBe('11')
    expect(parseRegionBoundaryCode(new URLSearchParams('boundaryRegionCode=1111010100'))).toBe('1111010100')
  })
  it.each(['', 'boundaryRegionCode=', 'boundaryRegionCode=4111', 'boundaryRegionCode=abcde', 'boundaryRegionCode=41110&boundaryRegionCode=41111'])('ignores absent, malformed or duplicate selection %s', (query) => {
    expect(parseRegionBoundaryCode(new URLSearchParams(query))).toBeNull()
  })
  it('지역을 바꾸거나 지울 때 예전 지역 필터도 함께 지우고 다른 값은 남긴다', () => {
    const original = new URLSearchParams('boundaryRegionCode=41110&complexRegionCode=11&complexId=17&source=shared')
    const replaced = setRegionBoundaryCode(original, '41111')
    expect(replaced.get('boundaryRegionCode')).toBe('41111')
    expect(original.get('boundaryRegionCode')).toBe('41110')
    expect(setRegionBoundaryCode(replaced, null).toString()).toBe('complexId=17&source=shared')
  })
})

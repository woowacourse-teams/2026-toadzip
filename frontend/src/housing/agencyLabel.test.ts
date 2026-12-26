import { expect, it } from 'vitest'
import { agencyLabel } from './agencyLabel.ts'

it.each([
  ['LH', '한국토지주택공사', 'LH'],
  [' sh ', null, 'SH'],
  ['ETC', '기타', null],
  ['ETC', '하남도시공사', '하남도시공사'],
  [null, '한국토지주택공사', 'LH'],
  [null, '하남도시공사', '하남도시공사'],
  [null, null, null],
])('기관 코드 %s, 이름 %s는 %s로 보인다', (code, name, expected) => {
  expect(agencyLabel(code, name)).toBe(expected)
})

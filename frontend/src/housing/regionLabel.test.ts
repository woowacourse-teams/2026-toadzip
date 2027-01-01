import { expect, it } from 'vitest'
import { regionSummary, shortRegionName } from './regionLabel.ts'

it.each([
  ['경기도 성남시', '경기 성남시'],
  ['전남광주통합특별시', '전남광주'],
  ['경기도청 별관', '경기도청 별관'],
  ['성남시', '성남시'],
])('%s은 %s', (name, expected) => expect(shortRegionName(name)).toBe(expected))

it('여러 지역은 첫 지역과 나머지 수로 줄이고, 빈 이름은 세지 않는다', () => {
  expect(regionSummary(['경기도 부천시', ' ', '경기도 김포시', '인천광역시'])).toBe('경기 부천시 외 2개 지역')
  expect(regionSummary(['경기도 부천시', ''])).toBe('경기 부천시')
  expect(regionSummary([' '])).toBeNull()
})

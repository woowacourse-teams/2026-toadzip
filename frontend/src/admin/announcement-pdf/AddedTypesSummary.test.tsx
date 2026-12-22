import { render, screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import type { SupplySheet } from '../supply/supplySheet'
import { AddedTypesSummary } from './AddedTypesSummary'
import { missingSupply } from './typeSupply'

const type = (key: string): SupplySheet['housingTypes'][number] => ({ key, id: null, announcementComplexId: null, complexName: '새 단지', housingComplexId: 1, housingComplexName: '등록된 단지', housingTypeId: null,
  newHousingType: null, name: key, exclusiveArea: 39.5, supplyArea: null, expectedMoveInMonth: null, supplyPnu: null, category: null, displayOrder: 0, adminModified: false } as SupplySheet['housingTypes'][number])
const cell = (key: string, housingType: string) => ({ key, id: null, housingType, target: 't', displayOrder: 0 })
const sheet: SupplySheet = { housingTypes: [type('가'), type('나')], targets: [], cells: [cell('1', '가'), cell('2', '가'), cell('3', '나')],
  quotas: [{ key: 'q', id: null, kind: 'WINNER', count: 12, members: ['1', '2'], adminModified: false }],
  leaseTerms: [{ key: 'l', id: null, rentalDeposit: '9860000', monthlyRent: null, convertedDeposit: null, members: ['1'], adminModified: false }] }

it('공급대상 하나라도 모집수나 금액이 비면 빈 주택형으로 알리고, 전세형은 월 임대료를 묻지 않는다', () => {
  expect(missingSupply(sheet, true)).toEqual(['모집수가 빈 주택형 1개: 새 단지 나', '보증금이 빈 주택형 2개: 새 단지 가, 새 단지 나'])
  expect(missingSupply(sheet, false).at(-1)).toBe('월 임대료가 빈 주택형 2개: 새 단지 가, 새 단지 나')
  expect(missingSupply({ ...sheet, quotas: [{ ...sheet.quotas[0], members: ['1', '3'] }] }, true)[0]).toBe('모집수가 빈 주택형 1개: 새 단지 가')
  expect(missingSupply({ ...sheet, housingTypes: [] }, false)).toEqual([])
  expect(missingSupply({ ...sheet, cells: [], quotas: [], housingTypes: ['다', '라', '마', '바'].map(type) }, false)).toEqual(['모집수가 빈 주택형 4개: 새 단지 다, 새 단지 라, 새 단지 마 외'])
})
it('새 주택형을 한 줄씩 보이고 함께 뽑는 수와 빈 값을 밝힌다', () => {
  render(<AddedTypesSummary sheet={{ ...sheet, quotas: [...sheet.quotas, { key: 'r', id: null, kind: 'RESERVE', count: 5, members: ['1', '3'], adminModified: false }] }} types={sheet.housingTypes} />)
  const rows = within(screen.getByRole('region', { name: '새로 추가하는 주택형' })).getAllByRole('row').slice(1).map(row => row.textContent)
  expect(rows).toEqual(['새 단지 · 가등록된 단지39.5㎡모집 12 · 예비 5(함께 모집)9,860,000 · 일부 없음없음', '새 단지 · 나등록된 단지39.5㎡예비 5(함께 모집)없음없음'])
})

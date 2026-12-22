import { render, screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { sampleSheet } from './fixtures/sheet'
import { SupplyCorrectionPreview } from './SupplyCorrectionPreview'
import { addCell, addSharedQuota, removeHousingType, setCellTarget, setCellTargetGroups, setLeaseAmount } from './sheetEdits'

const rows = () => within(screen.getByRole('table')).getAllByRole('row').slice(1).map(row => row.textContent)

it('새로 추가한 공급대상은 입력한 값만 보여 주고 빈 값과 대상 이름 중복은 뺀다', () => {
  const before = sampleSheet()
  const added = addCell(before, 'row:2'), cell = added.cells.at(-1)!.key
  const after = setLeaseAmount(setCellTarget(added, cell, '청년', ''), cell, 'rentalDeposit', '2603000')
  render(<SupplyCorrectionPreview historical value={{ confirmationToken: '', before, after, warnings: [] }} />)
  expect(rows()).toEqual(['59B 청년공급대상없음새 공급대상 추가', '59B 청년보증금 (원)없음2,603,000'])
})

it('여러 주택형의 칸이 함께 쓰는 수는 멤버 칸 이름으로 보여 준다', () => {
  const before = sampleSheet()
  const shared = addSharedQuota(before, 'WINNER', ['cell:1', 'cell:3'], 70)
  if (typeof shared === 'string') throw new Error(shared)
  render(<SupplyCorrectionPreview value={{ confirmationToken: '', before, after: shared, warnings: [] }} />)
  expect(rows()).toEqual(['46A 일반·59B 일반함께 쓰는 모집 수없음70'])
})

it('지운 주택형은 공급대상 수와 함께 삭제로 보여 주고, 함께 쓰던 수가 남은 칸의 수로 바뀌는 것도 보인다', () => {
  const before = sampleSheet()
  render(<SupplyCorrectionPreview value={{ confirmationToken: '', before, after: removeHousingType(before, 'row:2'), warnings: [] }} />)
  expect(rows()).toEqual(['두꺼비 · 59B주택형공급대상 1개삭제', '46A 고령자예비 수미확인8', '46A 고령자·59B 일반함께 쓰는 예비 수8삭제'])
})

it('공급대상 분류를 바꾸면 그 대상을 쓰는 칸마다 분류 이름으로 보여 준다', () => {
  const before = sampleSheet()
  const after = setCellTargetGroups(before, 'cell:2', ['ELDERLY', 'HOUSING_VULNERABLE'])
  render(<SupplyCorrectionPreview value={{ confirmationToken: '', before, after, warnings: [] }} />)
  expect(rows()).toEqual(['46A 고령자공급대상 분류고령자고령자·주거약자용'])
})

it('긴 신청조건은 이름이 같은 공급대상이 있을 때만, 단지는 주택형 이름이 겹칠 때만 붙인다', () => {
  const sheet = sampleSheet()
  const before = { ...sheet, targets: sheet.targets.map(target => ({ ...target, applicationCondition: `${target.label} 조건` })) }
  const { unmount } = render(<SupplyCorrectionPreview value={{ confirmationToken: '', before, after: setLeaseAmount(before, 'cell:3', 'rentalDeposit', '2100000'), warnings: [] }} />)
  expect(rows()).toEqual(['59B 일반보증금 (원)2,000,0002,100,000'])
  unmount()
  const same = { ...before, housingTypes: before.housingTypes.map((type, index) => ({ ...type, name: '46A', complexName: ['두꺼비', '개구리'][index] })), targets: before.targets.map(target => ({ ...target, label: '일반' })) }
  render(<SupplyCorrectionPreview value={{ confirmationToken: '', before: same, after: setLeaseAmount(setLeaseAmount(same, 'cell:1', 'monthlyRent', '60000'), 'cell:3', 'rentalDeposit', '2100000'), warnings: [] }} />)
  expect(rows()).toEqual(['두꺼비 · 46A 일반(일반 조건)월 임대료 (원)50,00060,000', '두꺼비 · 46A 일반(고령자 조건)월 임대료 (원)50,00060,000', '개구리 · 46A 일반보증금 (원)2,000,0002,100,000'])
})

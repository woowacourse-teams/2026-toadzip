import { display } from '../management/fields'
import { withCommas } from '../shared/moneyText'
import { cellsOf, type SheetHousingType, type SupplySheet } from './supplySheet'
import { cellValues, leaseFields } from './sheetEdits'
import { groupsText } from './targetGroups'

/** addedType은 새로 추가한 주택형에 딸린 값이다. */
export type SupplyChange = { scope: string; field: string; before: string; after: string; addedType?: boolean }
/** 주택형 순서가 바뀐 변경의 항목 이름 */
export const orderField = '표시 순서'
/** 값이 내부 번호인 항목 이름 */
export const linkedTypeField = '연결 주택형', parcelField = '공급 PNU'
const typeLabels: Partial<Record<keyof SheetHousingType, string>> = {
  complexName: '공고 단지', housingComplexName: '연결 단지', housingTypeId: linkedTypeField, newHousingType: '새 단지 주택형',
  name: '주택형 표기', exclusiveArea: '전용면적 (㎡)', supplyArea: '공급면적 (㎡)', expectedMoveInMonth: '입주 예정 연월',
  supplyPnu: parcelField, category: '공급 구분', displayOrder: orderField,
}
const cellLabels = { label: '공급대상', applicationCondition: '신청조건', groups: '공급대상 분류', winner: '모집 수', reserve: '예비 수',
  rentalDeposit: '보증금 (원)', monthlyRent: '월 임대료 (원)', convertedDeposit: '전환 보증금 (원)' } as const
const kindLabel = { WINNER: '모집', RESERVE: '예비' } as const
function text(value: unknown) {
  if (value && typeof value === 'object' && 'name' in value) {
    const type = value as { name: string; exclusiveArea: number; supplyArea: number | null }
    return `${type.name} · 전용 ${type.exclusiveArea}㎡ · 공급 ${type.supplyArea ?? '미확인'}㎡`
  }
  if (Array.isArray(value)) return groupsText(value)
  return display(value as string | number | null | undefined)
}
const cellText = (key: keyof typeof cellLabels, value: unknown) => typeof value === 'string' && (leaseFields as readonly string[]).includes(key) ? withCommas(value) : text(value)
// 새로 추가한 항목은 실제로 입력한 값만 보여 준다. 빈 값과 범위 이름에 이미 나온 항목은 변경으로 세지 않는다.
const worthShowing = (value: unknown) => value !== null && value !== undefined && value !== '' && !(Array.isArray(value) && !value.length)
const typeName = (type: SheetHousingType) => `${type.complexName} · ${type.name || '이름 없는 주택형'}`
/** 표에 적는 칸 이름. 주택형 이름이 겹칠 때만 단지를, 한 주택형에 이름이 같은 공급대상이 있을 때만 긴 신청조건을 붙인다. */
function changedCellName(sheet: SupplySheet, cellKey: string) {
  const cell = sheet.cells.find(item => item.key === cellKey)!
  const type = sheet.housingTypes.find(item => item.key === cell.housingType)!
  const targetOf = (key: string) => sheet.targets.find(item => item.key === key)
  const target = targetOf(cell.target)
  const sameType = sheet.housingTypes.some(item => item.key !== type.key && item.name === type.name)
  const sameLabel = cellsOf(sheet, type.key).some(item => item.key !== cell.key && targetOf(item.target)?.label === target?.label)
  return `${sameType ? typeName(type) : type.name || '이름 없는 주택형'} ${target?.label || '이름 없는 대상'}${sameLabel && target?.applicationCondition ? `(${target.applicationCondition})` : ''}`
}
// 칸 여럿이 함께 쓰는 수(주택형 모집수 포함)를 종류와 멤버 칸으로 맞춘다. 칸 하나의 수는 칸 변경에서 보여 준다.
function sharedCounts(sheet: SupplySheet) {
  return new Map(sheet.quotas.filter(quota => quota.members.length > 1)
    .map(quota => [`${quota.kind}|${[...quota.members].sort().join(',')}`, quota]))
}

/** 적용 전후 공급표에서 달라진 값. 금액은 세 자리마다 쉼표를 넣는다. */
export function supplyDifferences(before: SupplySheet, after: SupplySheet): SupplyChange[] {
  const changes: SupplyChange[] = []
  for (const removed of before.housingTypes.filter(type => !after.housingTypes.some(next => next.key === type.key))) {
    changes.push({ scope: typeName(removed), field: '주택형', before: `공급대상 ${cellsOf(before, removed.key).length}개`, after: '삭제' })
  }
  for (const next of [...after.housingTypes].sort((a, b) => a.displayOrder - b.displayOrder)) {
    const previous = before.housingTypes.find(type => type.key === next.key)
    const scope = typeName(next), first = changes.length
    if (!previous) changes.push({ scope, field: '주택형', before: '없음', after: '새 주택형 추가' })
    for (const key of Object.keys(typeLabels) as (keyof SheetHousingType)[]) {
      if (!previous && (!worthShowing(next[key]) || ['complexName', 'name', 'displayOrder'].includes(key))) continue
      if (JSON.stringify(previous?.[key] ?? null) !== JSON.stringify(next[key] ?? null)) {
        changes.push({ scope, field: typeLabels[key]!, before: previous ? text(previous[key]) : '없음', after: text(next[key]) })
      }
    }
    const previousCells = previous ? cellsOf(before, previous.key) : []
    for (const removed of previousCells.filter(cell => !after.cells.some(item => item.key === cell.key))) {
      changes.push({ scope: changedCellName(before, removed.key), field: '공급대상', before: '있음', after: '삭제' })
    }
    for (const cell of cellsOf(after, next.key)) {
      const old = previousCells.find(item => item.key === cell.key)
      const was = old ? cellValues(before, old) : null, now = cellValues(after, cell)
      const cellScope = changedCellName(after, cell.key)
      if (!was) changes.push({ scope: cellScope, field: '공급대상', before: '없음', after: '새 공급대상 추가' })
      for (const key of Object.keys(cellLabels) as (keyof typeof cellLabels)[]) {
        if (!was && (!worthShowing(now[key]) || key === 'label')) continue
        if (JSON.stringify(was?.[key]) !== JSON.stringify(now[key])) changes.push({ scope: cellScope, field: cellLabels[key], before: was ? cellText(key, was[key]) : '없음', after: cellText(key, now[key]) })
      }
    }
    if (!previous) for (const change of changes.slice(first)) change.addedType = true
  }
  const was = sharedCounts(before), now = sharedCounts(after), known = new Set(before.housingTypes.map(type => type.key))
  for (const [key, quota] of now) {
    const previous = was.get(key)
    if (previous?.count === quota.count) continue
    changes.push({ scope: quota.members.map(member => changedCellName(after, member)).join('·'), field: `함께 쓰는 ${kindLabel[quota.kind]} 수`,
      before: previous ? String(previous.count) : '없음', after: String(quota.count),
      ...quota.members.every(member => !known.has(after.cells.find(cell => cell.key === member)!.housingType)) ? { addedType: true } : {} })
  }
  for (const [key, quota] of was) {
    if (!now.has(key)) changes.push({ scope: quota.members.map(member => changedCellName(before, member)).join('·'), field: `함께 쓰는 ${kindLabel[quota.kind]} 수`, before: String(quota.count), after: '삭제' })
  }
  return changes
}

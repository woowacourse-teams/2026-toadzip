import { describe, expect, it } from 'vitest'
import { extractionOf, savedSheet, sheetResponse, workspaceOf } from './fixtures/workspace'
import { countGroups, groupsOf, regroup, type RegroupedQuota } from './countGroups'
import { addHousingType, assembledSheet, chooseCellValue, createReview, decideComplex, editCell, missingTypes, pendingChanges, pendingItems, rebaseReview, regroupedQuota, removedHousingTypes, ReviewError, savesNoSupply, setMissingKept, setTypesRemoved, type Cell, type Review } from './review'
import type { SupplySheet } from '../supply/supplySheet'
import type { TargetGroup } from '../supply/targetGroups'
import { cellText, chooseMoney, countColumn, countTotal, groupNumber, moneySummary, regroupCells, setGroupNumber, setMoney, setOwnCount, tableGroups, tableLines, targetCell } from './supplyTableModel'

/**
 * 인천부평 행복주택 공급표를 줄인 것.
 * 16A는 세 대상(청년·고령자·기존거주자)이 77을 함께 쓰고 기존거주자는 따로 1도 있다. 26A·26B·26C는 청년·신혼부부 여섯 칸이 46을 함께 쓴다.
 * 칸 번호: 16A 0·1·2, 26A 3·4, 26B 5·6, 26C 7·8. 묶음 번호: 77은 0, 기존거주자 1은 1, 46은 2.
 */
function bupyeong(reserve?: { count: number; members: number[] }, split26C: false | 'both' | 'youth' = false) {
  const own26C = split26C === 'both' ? [5, 3] : split26C === 'youth' ? [5] : []
  const types = ['16A', '26A', '26B', '26C'], targets = ['청년', '고령자', '기존거주자', '신혼부부']
  const cell = (type: number, target: number) => ({ housingType: `h${type}`, target: `t${target}` })
  const cells = [cell(0, 0), cell(0, 1), cell(0, 2), cell(1, 0), cell(1, 3), cell(2, 0), cell(2, 3), cell(3, 0), cell(3, 3)]
  const extraction = extractionOf({ data: { announcement: {}, receptionPlace: {}, schedules: [], unresolvedFields: [], supplySheet: {
    housingTypes: types.map((name, at) => ({ key: `h${at}`, complexName: '인천부평', name, exclusiveArea: 16 + at * 10, commonArea: null, supplyArea: null, constructedHouseholdCount: null, expectedMoveInMonth: null, houseTypes: [] })),
    targets: targets.map((label, at) => ({ key: `t${at}`, label, applicationCondition: null })), cells,
    // split26C면 26C(칸 7·8)는 46을 함께 쓰지 않고 공고문에서 대상별 수만 읽은 주택형이 된다. 'both'는 청년 5·신혼부부 3(묶음 3·4), 'youth'는 청년 5만(묶음 3).
    quotas: [{ kind: 'WINNER', count: 77, members: cells.slice(0, 3) }, { kind: 'WINNER', count: 1, members: [cells[2]] }, { kind: 'WINNER', count: 46, members: cells.slice(3, split26C ? 7 : 9) },
      ...own26C.map((count, at) => ({ kind: 'WINNER', count, members: [cells[7 + at]] })),
      ...reserve ? [{ kind: 'RESERVE', count: reserve.count, members: reserve.members.map(at => cells[at]) }] : []],
    leaseTerms: [{ rentalDeposit: 10000000, monthlyRent: 50000, convertedDeposit: null, members: cells.slice(0, 3) },
      ...cells.slice(3).map((member, at) => ({ rentalDeposit: 20000000 + at * 1000000, monthlyRent: 100000, convertedDeposit: null, members: [member] }))],
    unresolvedFields: [],
    evidence: [...types.map((name, at) => ({ path: `housingTypes[${at}]`, page: 3, quote: `${name} ${16 + at * 10}` })), ...cells.map((_, at) => ({ path: `cells[${at}]`, page: 3, quote: `${types[Number(cells[at].housingType.slice(1))]} ${targets[Number(cells[at].target.slice(1))]}` })),
      { path: 'quotas[0].count', page: 3, quote: '77' }, { path: 'quotas[1].count', page: 3, quote: '1' }, { path: 'quotas[2].count', page: 3, quote: '46' },
      ...own26C.map((count, at) => ({ path: `quotas[${3 + at}].count`, page: 3, quote: String(count) })),
      ...reserve ? [{ path: `quotas[${3 + own26C.length}].count`, page: 3, quote: String(reserve.count) }] : [],
      ...Array.from({ length: 7 }, (_, at) => ({ path: `leaseTerms[${at}]`, page: 4, quote: '임대조건' }))],
  } }, notApplicable: [], evidence: [] })
  const workspace = workspaceOf(savedSheet(extraction, { id: 7, name: '인천부평' }))
  return { extraction, workspace, review: createReview(extraction, workspace, { 7: [] }) }
}
const quotasOf = (review: Review, workspace: ReturnType<typeof bupyeong>['workspace']) => assembledSheet(review, workspace).quotas.map(quota => [quota.kind, quota.count, quota.members.map(key => Number(key.slice(5)) - 1)])
const winners = (review: Review) => countGroups(review.extraction.sheet, review.regrouped, 'WINNER')
const group = (review: Review, id: string) => winners(review).find(item => item.id === id)!
/** 저장할 때마다 새로 짓는 새 행 키(new:무작위)를 나온 차례 번호로 바꿔, 두 저장 결과를 비교할 수 있게 한다. */
function stableKeys<T>(value: T): T {
  const seen = new Map<string, string>()
  return JSON.parse(JSON.stringify(value).replace(/new:[0-9a-f-]{36}/g, key => seen.get(key) ?? (seen.set(key, `new:${seen.size}`), `new:${seen.size - 1}`))) as T
}
const edits = (review: Review) => (review.regrouped ?? []).map(edit => [edit.id, edit.members, edit.input])
/** 관리자가 지금 공급표에서 따로 고쳐 둔 값(before)이라 확인이 필요하고 기본은 지금 값을 유지하는 칸 */
const protectedCell = (cell: Cell, before: unknown): Cell => ({ ...cell, before, state: 'confirm', mode: 'keep', selected: false, reviewed: false, extracted: { ...cell.extracted, state: 'confirm' } })
function protectMoney(review: Review, field: string, before: Record<number, unknown>): Review {
  return { ...review, rows: review.rows.map(row => ({ ...row, targets: row.targets.map(target => target.cell in before
    ? { ...target, cells: target.cells.map(cell => cell.field === field ? protectedCell(cell, before[target.cell]) : cell) } : target) })) }
}

/**
 * 양산사송 A-2BL 공급표를 줄인 것. 공고문은 55B·55BH 두 줄에 걸친 모집 5를 병합 칸 하나로 적었는데, 워커가 55B만의 수로 읽고
 * 55B의 대상이 하나뿐이라 '전체' 칸을 더해 함께 묶었다. 칸 번호: 55AH 0, 55B 1(신혼부부·한부모가족)·2(전체), 55BH 3, 55BH(주거약자용) 4.
 * 묶음 번호: 55AH 10은 0, 55B 5는 1, 55BH(주거약자용) 10은 2.
 */
function yangsan() {
  const types = ['55AH(주거약자용)', '55B', '55BH', '55BH(주거약자용)'], targets = ['신혼부부·한부모가족', '전체']
  const cell = (type: number, target: number) => ({ housingType: `h${type}`, target: `t${target}` })
  const cells = [cell(0, 0), cell(1, 0), cell(1, 1), cell(2, 0), cell(3, 0)]
  const extraction = extractionOf({ data: { announcement: {}, receptionPlace: {}, schedules: [], unresolvedFields: [], supplySheet: {
    housingTypes: types.map((name, at) => ({ key: `h${at}`, complexName: '양산사송 A-2BL', name, exclusiveArea: 55.9, commonArea: null, supplyArea: null, constructedHouseholdCount: null, expectedMoveInMonth: null, houseTypes: [] })),
    targets: targets.map((label, at) => ({ key: `t${at}`, label, applicationCondition: null })), cells,
    quotas: [{ kind: 'WINNER', count: 10, members: [cells[0]] }, { kind: 'WINNER', count: 5, members: [cells[1], cells[2]] }, { kind: 'WINNER', count: 10, members: [cells[4]] }],
    leaseTerms: [{ rentalDeposit: 59200000, monthlyRent: 298960, convertedDeposit: null, members: [cells[0], cells[1], cells[3], cells[4]] }],
    unresolvedFields: [],
    evidence: [...types.map((name, at) => ({ path: `housingTypes[${at}]`, page: 2, quote: name })), ...cells.map((_, at) => ({ path: `cells[${at}]`, page: 2, quote: '신혼부부·한부모가족' })),
      ...[10, 5, 10].map((count, at) => ({ path: `quotas[${at}].count`, page: 2, quote: String(count) })), { path: 'leaseTerms[0]', page: 2, quote: '59,200,000' }],
  } }, notApplicable: [], evidence: [] })
  const workspace = workspaceOf(savedSheet(extraction, { id: 8, name: '양산사송 A-2BL' }))
  return { extraction, workspace, review: createReview(extraction, workspace, { 8: [] }) }
}

describe('수를 함께 쓰는 묶음 다시 묶기', () => {
  it('칸의 수는 그 칸이 든 가장 작은 묶음이 정하고, 더 큰 묶음은 함께 든 묶음으로 본다', () => {
    const { review } = bupyeong(), groups = winners(review)
    expect([groupsOf(groups, 2).own?.id, groupsOf(groups, 2).also.map(item => item.id)]).toEqual(['q1', ['q0']])
    expect([groupsOf(groups, 0).own?.id, groupsOf(groups, 0).also]).toEqual(['q0', []])
  })

  it('한 주택형의 칸을 묶음에서 빼면 뺀 칸끼리 수가 빈 새 묶음이 되고 남은 묶음은 보이던 수를 지키며, 다시 넣으면 공고문에서 읽은 구성으로 돌아간다', () => {
    const { review, workspace } = bupyeong()
    const split = regroupCells(review, group(review, 'q2'), [7, 8], false)
    expect(edits(split)).toEqual([['q2', [3, 4, 5, 6], '46'], ['n0', [7, 8], '']])
    // 빈 수는 저장을 막고 그 묶음의 첫 칸으로 보낸다.
    expect(() => assembledSheet(split, workspace)).toThrow(expect.objectContaining({ reviewId: 'target:3:0' }))
    expect(pendingItems(split).map(item => item.id)).toEqual(['target:3:0'])
    const filled = setGroupNumber(setGroupNumber(split, group(split, 'q2'), '30'), group(split, 'n0'), '16')
    expect(pendingItems(filled)).toEqual([])
    expect(quotasOf(filled, workspace)).toEqual([['WINNER', 77, [0, 1, 2]], ['WINNER', 1, [2]], ['WINNER', 30, [3, 4, 5, 6]], ['WINNER', 16, [7, 8]]])
    expect(pendingChanges(filled, workspace).map(change => change.cell.label)).toEqual(['모집 수 다시 묶음', '모집 수 다시 묶음'])
    const merged = regroupCells(filled, group(filled, 'q2'), [7, 8], true)
    expect(merged.regrouped).toEqual([])
    expect(quotasOf(merged, workspace)).toEqual(quotasOf(review, workspace))
  })

  it('칸 하나를 빼면 그 칸만의 새 묶음이 되고, 묶음의 수를 정하는 칸을 모두 빼지는 않는다', () => {
    const { review } = bupyeong()
    expect(edits(regroupCells(review, group(review, 'q2'), [4], false))).toEqual([['q2', [3, 5, 6, 7, 8], '46'], ['n0', [4], '']])
    // 77은 청년·고령자가 수를 정한다(기존거주자는 자기 수 1이 따로 있다). 둘을 모두 빼면 묶음이 비므로 바꾸지 않는다.
    expect(regroupCells(review, group(review, 'q0'), [0, 1], false).regrouped).toEqual([])
  })

  it('워커가 더한 전체 칸은 묶음에서 빼면 새 묶음을 만들지 않고 표와 저장에서 빠지며, 다시 넣으면 돌아온다', () => {
    const { review, workspace } = yangsan()
    const lines = (current: Review) => tableLines(current, [1], () => true).map(line => line.cells)
    expect(lines(review)).toEqual([[1], [2]])
    const dropped = regroupCells(review, group(review, 'q1'), [2], false)
    expect(edits(dropped)).toEqual([['q1', [1], '5']])
    expect(lines(dropped)).toEqual([[1]])
    expect(pendingItems(dropped)).toEqual([])
    // 공고문대로 55BH를 함께 쓰는 칸으로 넣으면 55B·55BH가 5를 함께 쓰고, '전체' 대상과 칸은 저장하지 않는다.
    const fixed = regroupCells(dropped, group(dropped, 'q1'), [3], true)
    const sheet = assembledSheet(fixed, workspace)
    expect(sheet.targets.map(target => target.label)).toEqual(['신혼부부·한부모가족'])
    expect(sheet.cells).toHaveLength(4)
    expect(quotasOf(fixed, workspace)).toEqual([['WINNER', 10, [0]], ['WINNER', 5, [1, 3]], ['WINNER', 10, [4]]])
    const restored = regroupCells(dropped, group(dropped, 'q1'), [2], true)
    expect(restored.regrouped).toEqual([])
    expect(lines(restored)).toEqual([[1], [2]])
  })

  it('자기 수가 따로 있는 칸은 큰 묶음에서 빼도 새 묶음을 만들지 않고, 다시 넣으면 자기 수를 둔 채 겹쳐 들어간다', () => {
    const { review, workspace } = bupyeong()
    const only = regroupCells(review, group(review, 'q0'), [2], false)
    expect(edits(only)).toEqual([['q0', [0, 1], '77']])
    expect(quotasOf(only, workspace)).toEqual([['WINNER', 77, [0, 1]], ['WINNER', 1, [2]], ['WINNER', 46, [3, 4, 5, 6, 7, 8]]])
    expect(regroupCells(only, group(only, 'q0'), [2], true).regrouped).toEqual([])
  })

  it('칸을 다른 묶음에 넣으면 지금 든 묶음에서 모두 나와 자기 수도 없어지고, 도로 빼면 공고문에서 읽은 자리와 수로 돌아간다', () => {
    const { review, workspace } = bupyeong()
    const joined = regroupCells(review, group(review, 'q2'), [2], true)
    expect(edits(joined)).toEqual([['q0', [0, 1], '77'], ['q1', [], '1'], ['q2', [3, 4, 5, 6, 7, 8, 2], '46']])
    expect(quotasOf(joined, workspace)).toEqual([['WINNER', 77, [0, 1]], ['WINNER', 46, [3, 4, 5, 6, 7, 8, 2]]])
    // 없어진 자기 수는 대상 칸을 직접 고쳤더라도 저장하지 않는다.
    const typed = setOwnCount(joined, 2, 'WINNER', '9')
    expect(quotasOf(typed, workspace)).toEqual(quotasOf(joined, workspace))
    expect(regroupCells(joined, group(joined, 'q2'), [2], false).regrouped).toEqual([])
  })

  it('다른 묶음의 칸을 넣으면 그 칸은 지금 묶음에서 옮겨 오고, 다른 종류(예비)의 기록은 건드리지 않는다', () => {
    const { review } = bupyeong(), reserve: RegroupedQuota = { id: 'n5', kind: 'RESERVE', quota: null, members: [0], input: '3' }
    const moved = regroup(review.extraction.sheet, [reserve], 'WINNER', 'q2', [0], true, () => '?')
    expect(moved.map(edit => [edit.id, edit.kind, edit.members, edit.input])).toEqual([['n5', 'RESERVE', [0], '3'], ['q0', 'WINNER', [1, 2], '?'], ['q2', 'WINNER', [3, 4, 5, 6, 7, 8, 0], '?']])
  })

  it('임대조건이 있는 전체 칸은 공고문에서 읽은 대상으로 보아, 묶음에서 빼도 표와 저장에 남고 새 묶음으로 수를 묻는다', () => {
    const { review, workspace } = yangsan()
    // '전체' 칸(2)도 임대조건(금액)을 함께 읽었다면 워커가 묶으려고 더한 칸이 아니다.
    const sheet = review.extraction.sheet
    const leased = createReview({ ...review.extraction, sheet: { ...sheet, leaseTerms: sheet.leaseTerms.map(lease => ({ ...lease, members: [...lease.members, 2].sort((a, b) => a - b) })) } }, workspace, { 8: [] })
    const dropped = regroupCells(leased, group(leased, 'q1'), [2], false)
    expect(tableLines(dropped, [1], () => true).map(line => line.cells)).toEqual([[1], [2]])
    expect(edits(dropped)).toEqual([['q1', [1], '5'], ['n0', [2], '']])
    expect(() => assembledSheet(dropped, workspace)).toThrow(ReviewError)
    const answered = { ...dropped, regrouped: dropped.regrouped!.map(edit => edit.id === 'n0' ? { ...edit, input: '2' } : edit) }
    expect(assembledSheet(answered, workspace).targets.map(target => target.label)).toEqual(['신혼부부·한부모가족', '전체'])
  })

  it('주택형 전체가 함께 쓰는 수를 표에서 고치면 주택형 모집수와 따로 그 수로 저장하고, 주택형 모집수 확인은 묻지 않는다', () => {
    const { review, workspace } = bupyeong(), groups = winners(review)
    expect(groupNumber(review, group(review, 'q0'), groups)).toMatchObject({ text: '77', cell: { field: 'count' } })
    expect(groupNumber(review, group(review, 'q1'), groups)).toMatchObject({ text: '1', cell: { field: 'winner' } })
    expect(groupNumber(review, group(review, 'q2'), groups)).toMatchObject({ text: '46', cell: { label: expect.stringContaining('함께 모집') } })
    const typed = setGroupNumber(review, group(review, 'q0'), '70')
    expect(edits(typed)).toEqual([['q0', [0, 1, 2], '70']])
    expect(quotasOf(typed, workspace)[0]).toEqual(['WINNER', 70, [0, 1, 2]])
    // 주택형 모집수를 지금 값(78)으로 두기로 해도, 표에서 정한 수를 따른다.
    typed.rows[0].cells = typed.rows[0].cells.map(cell => cell.field === 'count' ? { ...chooseCellValue(editCell(cell, '90'), 'manual'), reviewed: false, extracted: { ...cell.extracted, state: 'confirm' as const } } : cell)
    expect(quotasOf(typed, workspace)[0]).toEqual(['WINNER', 70, [0, 1, 2]])
    expect(pendingItems(typed).map(item => item.id)).not.toContain('cell:housingTypes[0].count')
  })

  it('건드리지 않은 묶음의 수는 그 수를 검토하는 칸에 적어, 대상만의 수와 함께 쓰는 수를 전처럼 저장한다', () => {
    const { review, workspace } = bupyeong()
    const typed = setGroupNumber(setGroupNumber(review, group(review, 'q1'), '2'), group(review, 'q2'), '40')
    expect(typed.regrouped).toBeUndefined()
    expect(quotasOf(typed, workspace)).toEqual([['WINNER', 77, [0, 1, 2]], ['WINNER', 2, [2]], ['WINNER', 40, [3, 4, 5, 6, 7, 8]]])
    // 주택형 모집수를 직접 정하면(80) 전체가 함께 쓰는 수는 다른 수(기존거주자 2)를 뺀 나머지로 보이고 그대로 저장된다.
    typed.rows[0].cells = typed.rows[0].cells.map(cell => cell.field === 'count' ? editCell(cell, '80') : cell)
    expect(groupNumber(typed, group(typed, 'q0'), winners(typed)).text).toBe('78')
    expect(quotasOf(typed, workspace)).toContainEqual(['WINNER', 78, [0, 1, 2]])
  })

  it('최신 공급표로 다시 비교해도 다시 묶은 기록을 이어받는다', () => {
    const { review, workspace } = bupyeong()
    const split = setGroupNumber(regroupCells(review, group(review, 'q2'), [7, 8], false), { id: 'n0', kind: 'WINNER', quota: null, members: [7, 8], edit: null }, '16')
    expect(rebaseReview(split, workspace, { 7: [] }).regrouped).toEqual(split.regrouped)
  })
})

describe('공급정보 표의 줄과 합친 칸', () => {
  it('접은 주택형은 한 줄, 펼친 주택형은 대상마다 한 줄이고, 수를 함께 쓰는 이어진 줄은 칸 하나로 합친다', () => {
    const { review } = bupyeong(), rows = [0, 1, 2, 3]
    const closed = tableLines(review, rows, () => false)
    expect(closed.map(line => [line.row, line.at, line.cells])).toEqual([[0, null, [0, 1, 2]], [1, null, [3, 4]], [2, null, [5, 6]], [3, null, [7, 8]]])
    // 16A는 수가 둘(77과 기존거주자 1)이라 펼쳐야 고친다. 26A·26B·26C 세 줄은 46 한 칸이다.
    expect(countColumn(closed, winners(review)).map(box => box.type === 'head' ? `head:${box.group.id}:${box.span}` : box.type)).toEqual(['mixed', 'head:q2:3', 'covered', 'covered'])
    const open = tableLines(review, rows, () => true)
    expect(countColumn(open, winners(review)).map(box => box.type === 'head' ? `head:${box.group.id}:${box.span}` : box.type))
      .toEqual(['head:q0:2', 'covered', 'head:q1:1', 'head:q2:6', 'covered', 'covered', 'covered', 'covered', 'covered'])
  })

  it('같은 묶음이 떨어진 줄에 있으면 첫 칸에 수를 적고 나머지는 그 칸을 가리키며, 수가 없는 펼친 칸은 그 칸만의 수를 적을 수 있다', () => {
    const { review } = bupyeong()
    // 26B 청년(5)을 빼면 46 묶음은 26A 두 줄, 26B 신혼부부, 26C 두 줄로 갈라진다.
    const split = regroupCells(review, group(review, 'q2'), [5], false), lines = tableLines(split, [1, 2, 3], () => true)
    expect(countColumn(lines, winners(split)).map(box => box.type === 'head' || box.type === 'link' ? `${box.type}:${box.group.id}:${box.span}` : box.type))
      .toEqual(['head:q2:2', 'covered', 'head:n0:1', 'link:q2:3', 'covered', 'covered'])
    expect(countColumn(tableLines(review, [0], () => true), countGroups(review.extraction.sheet, review.regrouped, 'RESERVE'))).toEqual([{ type: 'none', cell: 0 }, { type: 'none', cell: 1 }, { type: 'none', cell: 2 }])
    expect(countColumn(tableLines(review, [0], () => false), countGroups(review.extraction.sheet, review.regrouped, 'RESERVE'))).toEqual([{ type: 'none', cell: null }])
  })

  it('수 합계는 묶음을 한 번씩 더하고 비어 있는 수가 있으면 모른다고 한다', () => {
    const { review } = bupyeong()
    expect(countTotal(review, [0, 1, 2, 3], 'WINNER')).toBe(124)
    expect(countTotal(review, [0], 'WINNER')).toBe(78)
    expect(countTotal(review, [0, 1, 2, 3], 'RESERVE')).toBeNull()
    expect(countTotal(setOwnCount(review, 3, 'RESERVE', '5'), [1], 'RESERVE')).toBe(5)
    expect(countTotal(regroupCells(review, group(review, 'q2'), [7, 8], false), [0, 1, 2, 3], 'WINNER')).toBeNull()
  })

  it('금액을 고치면 그 칸만 바뀌고 저장할 때 금액이 갈라진 칸은 임대조건을 나누며, 접은 줄은 같은 금액이면 그 값을, 다르면 가장 낮은 값부터 보인다', () => {
    const { review, workspace } = bupyeong()
    expect([moneySummary(review, 0, 'rentalDeposit'), moneySummary(review, 1, 'rentalDeposit'), moneySummary(review, 0, 'convertedDeposit')]).toEqual(['10,000,000', '20,000,000부터', '없음'])
    // 16A 세 칸은 공고문에서 임대조건 하나(보증금 10,000,000)를 함께 쓴다. 금액은 공급대상마다 따로 보므로 고령자 칸만 바뀐다.
    const changed = setMoney(review, 1, 'rentalDeposit', '12000000')
    expect(changed.rows[0].targets.map(target => target.cells.find(cell => cell.field === 'rentalDeposit')!.value)).toEqual(['10000000', '12000000', '10000000'])
    const leases = assembledSheet(changed, workspace).leaseTerms
    expect(leases.slice(0, 2).map(lease => [lease.rentalDeposit, lease.monthlyRent, lease.members]))
      .toEqual([['10000000', leases[0].monthlyRent, ['cell:1', 'cell:3']], ['12000000', leases[0].monthlyRent, ['cell:2']]])
    expect(() => assembledSheet(setMoney(review, 1, 'rentalDeposit', '천만'), workspace)).toThrow(ReviewError)
    // 지금 값(비어 있음)을 유지해 세 금액이 모두 빈 칸은 임대조건에서 빠진다.
    const cleared = protectMoney(protectMoney(review, 'rentalDeposit', { 1: null }), 'monthlyRent', { 1: null })
    expect(assembledSheet(cleared, workspace).leaseTerms.filter(lease => lease.members.some(member => ['cell:1', 'cell:2', 'cell:3'].includes(member))).map(lease => lease.members)).toEqual([['cell:1', 'cell:3']])
  })
})

describe('표에 보인 값과 저장되는 공급표 값', () => {
  it('같은 임대조건 칸의 지금 값이 서로 다르면 칸마다 묻고, 고른 값을 칸마다 저장한다', () => {
    const { review, workspace } = bupyeong()
    // 16A 세 칸은 공고문에서 임대조건 하나(보증금 10,000,000)를 함께 쓰지만, 지금 공급표에는 관리자가 칸마다 다르게 고쳐 둔 보증금이 있다.
    const asked = protectMoney(review, 'rentalDeposit', { 0: '11000000', 1: '12000000', 2: '13000000' })
    expect(pendingItems(asked).map(item => item.id)).toEqual(['target:0:0', 'target:0:1', 'target:0:2'])
    const chosen = chooseMoney(chooseMoney(chooseMoney(asked, 0, 'rentalDeposit', 'extracted'), 1, 'rentalDeposit', 'keep'), 2, 'rentalDeposit', 'keep')
    expect([0, 1, 2].map(cell => cellText(targetCell(chosen, cell, 'rentalDeposit')))).toEqual(['10000000', '12000000', '13000000'])
    expect(assembledSheet(chosen, workspace).leaseTerms.slice(0, 3).map(lease => [lease.rentalDeposit, lease.members]))
      .toEqual([['10000000', ['cell:1']], ['12000000', ['cell:2']], ['13000000', ['cell:3']]])
    expect(pendingItems(chosen)).toEqual([])
  })

  it('같은 임대조건 칸의 공고문 값과 지금 값이 모두 같으면 처음 칸에서 한 번만 묻고, 답을 함께 써 임대조건 하나로 저장한다', () => {
    const { review, workspace } = bupyeong()
    const asked = protectMoney(review, 'rentalDeposit', { 0: '11000000', 1: '11000000', 2: '11000000' })
    expect(pendingItems(asked).map(item => item.id)).toEqual(['target:0:0'])
    const together = chooseMoney(asked, 0, 'rentalDeposit', 'keep')
    expect(assembledSheet(together, workspace).leaseTerms[0]).toMatchObject({ rentalDeposit: '11000000', members: ['cell:1', 'cell:2', 'cell:3'] })
    expect(pendingItems(together)).toEqual([])
    // 고령자 칸을 먼저 직접 고쳐 두면, 처음 칸의 답은 그 칸을 덮지 않는다.
    const edited = chooseMoney(setMoney(asked, 1, 'rentalDeposit', '15000000'), 0, 'rentalDeposit', 'keep')
    expect([0, 1, 2].map(cell => cellText(targetCell(edited, cell, 'rentalDeposit')))).toEqual(['11000000', '15000000', '11000000'])
    expect(assembledSheet(edited, workspace).leaseTerms.slice(0, 2).map(lease => [lease.rentalDeposit, lease.members]))
      .toEqual([['11000000', ['cell:1', 'cell:3']], ['15000000', ['cell:2']]])
    // 처음 칸을 직접 고쳐 두면 확인은 남은 칸 중 처음 칸(고령자)에서 묻고, 그 답은 직접 고친 처음 칸을 덮지 않는다.
    const firstEdited = setMoney(asked, 0, 'rentalDeposit', '15000000')
    expect(pendingItems(firstEdited).map(item => item.id)).toEqual(['target:0:1'])
    const answered = chooseMoney(firstEdited, 1, 'rentalDeposit', 'keep')
    expect([0, 1, 2].map(cell => cellText(targetCell(answered, cell, 'rentalDeposit')))).toEqual(['15000000', '11000000', '11000000'])
    expect(pendingItems(answered)).toEqual([])
  })

  it('주택형 모집수를 지금 값으로 둔 주택형의 다른 모집 묶음을 다시 묶어도, 주택형 전체가 함께 쓰는 수는 표에 보이는 수 그대로 저장한다', () => {
    const { review, workspace } = bupyeong()
    // 16A 모집수는 지금 값 80을 유지하기로 했다. 전체가 함께 쓰는 수는 기존거주자 1을 뺀 79로 보인다.
    review.rows[0].cells = review.rows[0].cells.map(cell => cell.field === 'count' ? chooseCellValue(protectedCell(cell, 80), 'keep') : cell)
    expect(groupNumber(review, group(review, 'q0'), winners(review)).text).toBe('79')
    // 기존거주자 1 묶음에 26A 청년을 넣는다.
    const moved = regroupCells(review, group(review, 'q1'), [3], true)
    const shown = groupNumber(moved, group(moved, 'q0'), winners(moved)).text
    expect(shown).toBe('79')
    expect(quotasOf(moved, workspace)[0]).toEqual(['WINNER', Number(shown), [0, 1, 2]])
  })

  it('대상별 수만 있는 주택형의 모집수를 지금 값으로 두면 남는 수를 주택형 전체가 함께 쓰는 수로 표와 합계에 보이고, 다시 묶어도 그 수 그대로 저장한다', () => {
    const { review, workspace } = bupyeong(undefined, 'both')
    // 26C는 공고문에서 청년 5·신혼부부 3만 읽었다. 청년은 지금 값 6을 유지하고(확인 남음), 모집수는 지금 값 10을 유지하기로 했다.
    // 저장은 남는 10 - 6 - 3 = 1을 26C 전체가 함께 쓰는 수로 더한다.
    review.rows[3].cells = review.rows[3].cells.map(cell => cell.field === 'count' ? chooseCellValue(protectedCell(cell, 10), 'keep') : cell)
    const kept = protectMoney(review, 'winner', { 7: 6 })
    const groups = tableGroups(kept, 'WINNER'), rest = groups.find(item => item.id === 'k3')
    expect([rest?.members, rest && groupNumber(kept, rest, groups).text]).toEqual([[7, 8], '1'])
    // 남는 수는 칸마다 더 작은 묶음이 있어 어느 칸의 수 칸도 되지 않고 '…에도 포함'으로만 보인다.
    expect([7, 8].map(cell => [groupsOf(groups, cell).own?.id, groupsOf(groups, cell).also.map(item => item.id)])).toEqual([['q3', ['k3']], ['q4', ['k3']]])
    expect(countTotal(kept, [3], 'WINNER')).toBe(10)
    expect(quotasOf(kept, workspace)).toEqual([['WINNER', 77, [0, 1, 2]], ['WINNER', 1, [2]], ['WINNER', 46, [3, 4, 5, 6]], ['WINNER', 6, [7]], ['WINNER', 3, [8]], ['WINNER', 1, [7, 8]]])
    expect(pendingItems(kept).map(item => item.id)).toContain('target:3:0')
    // 공고문 값(8)을 고르면 남는 수가 없어 표에도 그리지 않는다.
    const extracted = { ...kept, rows: kept.rows.map((row, at) => at === 3 ? { ...row, cells: row.cells.map(cell => cell.field === 'count' ? chooseCellValue(cell, 'extracted') : cell) } : row) }
    expect(tableGroups(extracted, 'WINNER').map(item => item.id)).not.toContain('k3')
    // 26C 신혼부부를 26A·26B가 함께 쓰는 46에 넣어도 모집수 10이 남는 수를 정해(10 - 6 = 4) 표와 저장이 같고, 청년의 지금 값과 그 확인도 남는다.
    const moved = regroupCells(kept, group(kept, 'q2'), [8], true)
    expect(groupNumber(moved, tableGroups(moved, 'WINNER').find(item => item.id === 'k3')!, tableGroups(moved, 'WINNER')).text).toBe('4')
    expect(countTotal(moved, [3], 'WINNER')).toBe(6 + 46 + 4)
    // 신혼부부의 수 칸은 옮겨 간 46이고, 남는 수는 여전히 '…에도 포함'으로만 보이며 고칠 수 없다.
    const movedGroups = tableGroups(moved, 'WINNER'), movedRest = movedGroups.find(item => item.id === 'k3')!
    expect([groupsOf(movedGroups, 8).own?.id, groupsOf(movedGroups, 8).also.map(item => item.id)]).toEqual(['q2', ['k3']])
    expect(setGroupNumber(moved, movedRest, '9')).toBe(moved)
    expect(quotasOf(moved, workspace)).toEqual([['WINNER', 77, [0, 1, 2]], ['WINNER', 1, [2]], ['WINNER', 46, [3, 4, 5, 6, 8]], ['WINNER', 6, [7]], ['WINNER', 4, [7, 8]]])
    expect(pendingItems(moved).map(item => item.id)).toContain('target:3:0')
    // 26C 두 칸을 한 묶음으로 합치면 그 묶음이 26C 칸 전부를 덮어 그 묶음의 수(다시 적은 9)를 쓰고, 남는 수는 그리지 않는다.
    const merged = regroupCells(kept, group(kept, 'q3'), [8], true), named = setGroupNumber(merged, group(merged, 'q3'), '9')
    expect(tableGroups(named, 'WINNER').map(item => item.id)).not.toContain('k3')
    expect(quotasOf(named, workspace).filter(quota => (quota[2] as number[]).includes(7))).toEqual([['WINNER', 9, [7, 8]]])
  })

  it('묶음에 들지 않은 칸이 있는 주택형도 남는 수에서 그 칸의 대상만의 수를 빼고, 그 칸은 자기 수 칸을 그대로 보인다', () => {
    const { review, workspace } = bupyeong(undefined, 'youth')
    // 26C는 공고문에서 청년 5만 읽었고 신혼부부 수는 못 읽어 표에서 2를 적었다. 모집수는 지금 값 10을 유지한다. 남는 수는 10 - 5 - 2 = 3이다.
    review.rows[3].cells = review.rows[3].cells.map(cell => cell.field === 'count' ? chooseCellValue(protectedCell(cell, 10), 'keep') : cell)
    const written = setOwnCount(review, 8, 'WINNER', '2'), groups = tableGroups(written, 'WINNER'), rest = groups.find(item => item.id === 'k3')!
    expect(groupNumber(written, rest, groups).text).toBe('3')
    expect(groupsOf(groups, 8).own).toBeNull()
    expect(countTotal(written, [3], 'WINNER')).toBe(10)
    expect(quotasOf(written, workspace).filter(quota => (quota[2] as number[]).some(cell => cell >= 7))).toEqual([['WINNER', 5, [7]], ['WINNER', 2, [8]], ['WINNER', 3, [7, 8]]])
  })

  it('확인이 남은 함께 쓰는 수의 묶음을 다시 묶으면 지금 값으로 닫지 않고 수를 다시 적게 한다', () => {
    const { review, workspace } = bupyeong()
    // 26A·26B·26C가 함께 쓰는 수는 공고문 46, 지금 값 40이라 확인이 필요하다(기본은 지금 값 유지).
    review.shared = review.shared.map(entry => entry.quota === 2 ? { ...entry, cell: protectedCell(entry.cell, 40) } : entry)
    expect(pendingItems(review).map(item => item.id)).toEqual(['shared:1:2'])
    const split = regroupCells(review, group(review, 'q2'), [4], false), named = setGroupNumber(split, group(split, 'n0'), '6')
    expect(pendingItems(named).map(item => item.id)).toEqual(['target:1:0'])
    expect(() => assembledSheet(named, workspace)).toThrow(expect.objectContaining({ reviewId: 'target:1:0' }))
  })

  it('묶음이 없는 칸에 적은 대상만의 수는 그 칸을 다른 묶음에 넣으면 따로 저장하지 않는다', () => {
    // 예비 5는 26A 두 칸이 함께 쓰고, 26B 청년(5)에는 예비 묶음이 없다.
    const { review, workspace } = bupyeong({ count: 5, members: [3, 4] })
    const reserves = (current: Review) => countGroups(current.extraction.sheet, current.regrouped, 'RESERVE')
    const typed = setOwnCount(review, 5, 'RESERVE', '2')
    expect(quotasOf(typed, workspace)).toContainEqual(['RESERVE', 2, [5]])
    const joined = regroupCells(typed, reserves(typed).find(item => item.id === 'q3')!, [5], true)
    expect(quotasOf(joined, workspace).filter(([kind]) => kind === 'RESERVE')).toEqual([['RESERVE', 5, [3, 4, 5]]])
  })
})

describe('주택형·단지 빼기와 직접 더하기', () => {
  const typeNames = (review: Review, workspace: ReturnType<typeof bupyeong>['workspace']) => assembledSheet(review, workspace).housingTypes.map(type => type.name)

  it('주택형을 빼면 저장하지 않고 짝인 지금 주택형을 지우며, 함께 쓰던 수는 남은 주택형이 그대로 쓰고 확인할 것으로 뜬다', () => {
    const { review, workspace } = bupyeong()
    const removed = setTypesRemoved(review, [3], true)
    expect(typeNames(removed, workspace)).toEqual(['16A', '26A', '26B'])
    expect(quotasOf(removed, workspace)).toEqual([['WINNER', 77, [0, 1, 2]], ['WINNER', 1, [2]], ['WINNER', 46, [3, 4, 5, 6]]])
    expect(assembledSheet(removed, workspace).leaseTerms.flatMap(lease => lease.members)).not.toContain('cell:8')
    expect(tableLines(removed, [1, 2], () => true).map(line => line.cells)).toEqual([[3], [4], [5], [6]])
    expect(pendingItems(removed).map(item => item.id)).toEqual(['shared:1:2'])
    expect(removedHousingTypes(removed, workspace).map(type => type.name)).toEqual(['26C'])
    expect(pendingChanges(removed, workspace).filter(change => change.cell.label === '주택형 삭제').map(change => [change.scope, change.cell.note])).toEqual([['인천부평 · 26C', '삭제한 주택형이라 저장하면 지웁니다.']])
    // 46을 그대로 쓰겠다고 답하면 확인할 것이 없어진다.
    const answered = { ...removed, shared: removed.shared.map(entry => ({ ...entry, cell: chooseCellValue(entry.cell, 'extracted') })) }
    expect(pendingItems(answered)).toEqual([])
    const restored = setTypesRemoved(removed, [3], false)
    expect(restored.removedTypes).toEqual([])
    expect(typeNames(restored, workspace)).toEqual(['16A', '26A', '26B', '26C'])
  })

  it('단지를 빼면 그 단지 주택형을 모두 빼 두어 단지를 정하지 않아도 되고, 저장하면 단지의 지금 주택형을 지운다', () => {
    const { review, workspace } = yangsan()
    const unlinked = { ...review, complexes: { ...review.complexes, '양산사송 A-2BL': { ...review.complexes['양산사송 A-2BL'], housingComplexId: null } }, rows: review.rows.map(row => ({ ...row, existing: null })) }
    const removed = setTypesRemoved(unlinked, [0, 1, 2, 3], true)
    expect(pendingItems(removed).filter(item => item.id.startsWith('row:'))).toEqual([])
    expect(assembledSheet(removed, workspace)).toMatchObject({ housingTypes: [], cells: [], quotas: [], leaseTerms: [] })
    expect(removedHousingTypes(setTypesRemoved(review, [0, 1, 2, 3], true), workspace)).toHaveLength(4)
  })

  it('PDF 공급표에 없는 지금 주택형은 기본으로 지우고, 그대로 두기로 고르면 칸·묶음과 함께 남긴다', () => {
    const { review, workspace } = bupyeong()
    const sheet = workspace.supply.sheet
    const extra = { ...sheet, housingTypes: [...sheet.housingTypes, { ...sheet.housingTypes[0], key: 'row:99', id: 99, name: '36A', displayOrder: 9 }],
      cells: [...sheet.cells, { ...sheet.cells[0], key: 'cell:99', id: 99, housingType: 'row:99' }],
      quotas: [...sheet.quotas, { ...sheet.quotas[0], key: 'quota:99', id: 99, count: 4, members: ['cell:99'] }] }
    const current = { ...workspace, supply: { ...workspace.supply, sheet: extra } }
    expect(missingTypes(review, current).map(type => type.name)).toEqual(['36A'])
    expect(removedHousingTypes(review, current).map(type => type.name)).toEqual(['36A'])
    const kept = { ...review, keepTypes: ['row:99'] }
    expect(removedHousingTypes(kept, current)).toEqual([])
    const saved = assembledSheet(kept, current)
    expect(saved.housingTypes.map(type => type.name)).toEqual(['16A', '26A', '26B', '26C', '36A'])
    expect(saved.quotas).toContainEqual(expect.objectContaining({ key: 'quota:99', count: 4, members: ['cell:99'] }))
  })

  it('PDF 단지에 주택형을 직접 더하면 확인할 것 없이 표에 줄이 생기고, 표에서 적은 수·금액으로 저장된다', () => {
    const { review, workspace } = yangsan()
    const added = addHousingType(review, workspace, { 8: [] }, { complexName: '양산사송 A-2BL', name: '59A', exclusiveArea: 59.9, targets: [0] })
    expect(added.rows).toHaveLength(5)
    expect(tableLines(added, [4], () => true).map(line => line.cells)).toEqual([[5]])
    expect(pendingItems(added)).toEqual([])
    const filled = setMoney(setOwnCount(added, 5, 'WINNER', '3'), 5, 'rentalDeposit', '61000000')
    const saved = assembledSheet(filled, workspace)
    const type = saved.housingTypes.find(item => item.name === '59A')!
    expect(type).toMatchObject({ exclusiveArea: 59.9, housingComplexId: 8, id: null })
    const cell = saved.cells.find(item => item.housingType === type.key)!
    expect(saved.targets.find(target => target.key === cell.target)?.label).toBe('신혼부부·한부모가족')
    expect(saved.quotas.find(quota => quota.members.includes(cell.key))).toMatchObject({ kind: 'WINNER', count: 3, members: [cell.key] })
    expect(saved.leaseTerms.find(lease => lease.members.includes(cell.key))).toMatchObject({ rentalDeposit: '61000000', members: [cell.key] })
    // 직접 더한 주택형도 빼면 저장하지 않는다.
    expect(typeNames(setTypesRemoved(filled, [4], true), workspace)).not.toContain('59A')
  })

  it('단지를 직접 더하면 단지 정하기를 거쳐야 저장되고, 새 공급대상도 함께 만든다', () => {
    const { review, workspace } = yangsan()
    const added = addHousingType(review, workspace, { 8: [] }, { complexName: '양산사송 A-3BL', name: '46A', exclusiveArea: null, targets: ['일반'] })
    expect(pendingItems(added).map(item => item.id)).toEqual(['row:4'])
    expect(() => assembledSheet(added, workspace)).toThrow(ReviewError)
    const decided = decideComplex(added, '양산사송 A-3BL', { ...added.complexes['양산사송 A-3BL'], housingComplexId: 12, housingComplexName: '양산사송 A-3BL', chosen: true }, [])
    const saved = assembledSheet(decided, workspace)
    const type = saved.housingTypes.find(item => item.name === '46A')!
    expect(type).toMatchObject({ complexName: '양산사송 A-3BL', housingComplexId: 12, announcementComplexId: null })
    expect(saved.targets.map(target => target.label)).toContain('일반')
  })

  it('초안을 다시 열어도 빼 둔 주택형, 그대로 둘 주택형, 직접 더한 단지·주택형과 표에서 적은 값이 그대로 저장된다', () => {
    const { review, workspace } = yangsan()
    const added = addHousingType(review, workspace, { 8: [] }, { complexName: '양산사송 A-3BL', name: '46A', exclusiveArea: 46.5, targets: ['일반'] })
    const decided = decideComplex(added, '양산사송 A-3BL', { ...added.complexes['양산사송 A-3BL'], housingComplexId: 12, housingComplexName: '양산사송 A-3BL', chosen: true }, [])
    const edited = setTypesRemoved(setMoney(setOwnCount(decided, 5, 'WINNER', '4'), 5, 'rentalDeposit', '40000000'), [2], true)
    const reopened = rebaseReview(edited, workspace, { 8: [], 12: [] })
    expect(reopened.removedTypes).toEqual([2])
    expect(pendingItems(reopened)).toEqual(pendingItems(edited))
    expect(stableKeys(assembledSheet(reopened, workspace))).toEqual(stableKeys(assembledSheet(edited, workspace)))
    expect(typeNames(reopened, workspace)).toEqual(['55AH(주거약자용)', '55B', '55BH(주거약자용)', '46A'])
  })

  it('추출에서 빠진 지금 주택형 이름으로 직접 더하면 그 주택형과 짝지어 고치고, 다시 열어도 같다', () => {
    const { review, workspace } = yangsan()
    // 추출이 맨 끝 55BH(주거약자용)를 놓쳤다고 보고, PDF 공급표에서 그 주택형(칸 4, 묶음 2)을 지운 검토를 만든다.
    const sheet = review.extraction.sheet
    const missed = { ...review.extraction, sheet: { ...sheet, housingTypes: sheet.housingTypes.slice(0, 3), cells: sheet.cells.slice(0, 4), quotas: sheet.quotas.slice(0, 2),
      leaseTerms: sheet.leaseTerms.map(lease => ({ ...lease, members: lease.members.filter(member => member !== 4) })) } }
    const base = createReview(missed, workspace, { 8: [] })
    const current = missingTypes(base, workspace)
    expect(current.map(type => type.name)).toEqual(['55BH(주거약자용)'])
    // 그대로 두기로 골라 둔 뒤 같은 이름을 더해도, 더한 줄을 다시 빼면 고른 대로 남는다.
    const added = addHousingType({ ...base, keepTypes: [current[0].key] }, workspace, { 8: [] }, { complexName: '양산사송 A-2BL', name: '55BH(주거약자용)', exclusiveArea: 55.9, targets: [0] })
    expect(added.rows.at(-1)?.existing?.key).toBe(current[0].key)
    expect(added.keepTypes).toEqual([])
    expect(missingTypes(added, workspace)).toEqual([])
    const saved = assembledSheet(added, workspace)
    expect(saved.housingTypes.filter(type => type.name === '55BH(주거약자용)')).toEqual([expect.objectContaining({ key: current[0].key, id: current[0].id })])
    expect(stableKeys(assembledSheet(rebaseReview(added, workspace, { 8: [] }), workspace))).toEqual(stableKeys(saved))
  })

  it('이름 없는 PDF 단지를 통째로 빼도 공고문 PDF가 여럿인 공고의 다른 단지 주택형은 기본으로 남긴다', () => {
    const { review, workspace } = yangsan()
    const unnamed = { ...review.extraction, sheet: { ...review.extraction.sheet, housingTypes: review.extraction.sheet.housingTypes.map(type => ({ ...type, complexName: null })) } }
    const pdfs = [{ attachmentId: 1, fileName: '1단지.pdf', fileType: 'ANNOUNCEMENT', fileUrl: 'https://example.com/1.pdf' }, { attachmentId: 2, fileName: '2단지.pdf', fileType: 'ANNOUNCEMENT', fileUrl: 'https://example.com/2.pdf' }]
    const current = { ...workspace, detail: { ...workspace.detail, attachments: pdfs } }
    const fresh = createReview(unnamed, current, {})
    const loose = { ...fresh, rows: fresh.rows.map(row => ({ ...row, existing: null })), complexes: { '': { ...fresh.complexes[''], complexName: '', housingComplexId: null, housingComplexName: null, announcementComplexId: null } } }
    const removed = setTypesRemoved(loose, [0, 1, 2, 3], true)
    expect(removedHousingTypes(removed, current)).toEqual([])
    expect(assembledSheet(removed, current).housingTypes.map(type => type.name)).toEqual(['55AH(주거약자용)', '55B', '55BH', '55BH(주거약자용)'])
  })

  it('다시 묶은 묶음의 첫 주택형을 빼면 남은 칸으로 수를 저장하고, 멤버가 모두 빠지면 묶음을 저장하지도 변경으로 세지도 않는다', () => {
    const { review, workspace } = yangsan()
    // 55B·55BH가 5를 함께 쓰도록 고친 뒤 55B를 빼면, 55BH가 5를 그대로 쓴다.
    const fixed = regroupCells(regroupCells(review, group(review, 'q1'), [2], false), group(regroupCells(review, group(review, 'q1'), [2], false), 'q1'), [3], true)
    expect(regroupedQuota(fixed, 1)).toBe(true)
    const removed = setTypesRemoved(fixed, [1], true)
    expect(quotasOf(removed, workspace)).toEqual([['WINNER', 10, [0]], ['WINNER', 5, [3]], ['WINNER', 10, [4]]])
    const empty = { ...removed, regrouped: removed.regrouped!.map(edit => edit.id === 'q1' ? { ...edit, input: '' } : edit) }
    expect(() => assembledSheet(empty, workspace)).toThrow(expect.objectContaining({ reviewId: 'target:2:0' }))
    const both = setTypesRemoved(fixed, [1, 2], true)
    expect(quotasOf(both, workspace)).toEqual([['WINNER', 10, [0]], ['WINNER', 10, [4]]])
    expect(pendingChanges(both, workspace).filter(change => change.cell.path.startsWith('regrouped:'))).toEqual([])
  })
})

describe('PDF에서 주택형을 하나도 읽지 못한 검토', () => {
  const types = [{ name: '26A', area: 26.37, count: 4 }, { name: '31A', area: 31.52, count: 3 }]
  const workspace = workspaceOf(savedSheet(extractionOf(sheetResponse('가람', types)), { id: 8, name: '가람' }))
  const unread = createReview(extractionOf(sheetResponse('가람', [])), workspace, { 8: [] })
  const ids = (review: Review) => assembledSheet(review, workspace).housingTypes.map(type => type.id)
  // 화면처럼 더한 주택형의 단지를 지금 공고의 단지로 정한다.
  const linked = (review: Review) => decideComplex(review, '가람', { ...review.complexes['가람'], housingComplexId: 8, housingComplexName: '가람', chosen: true, chosenFrom: null }, [])
  const add = (name: string, existing?: string) => linked(addHousingType(unread, workspace, { 8: [] }, { complexName: '가람', name, exclusiveArea: 44.2, targets: ['일반'], ...existing ? { existing } : {} }))

  it('같은 단지에 주택형을 직접 더해도 나머지 지금 주택형을 지우지 않는다', () => {
    const added = add('44A')
    expect(ids(added).sort()).toEqual([1, 2, null].sort())
    expect(removedHousingTypes(added, workspace)).toEqual([])
    expect(ids(rebaseReview(added, workspace, { 8: [] })).sort()).toEqual([1, 2, null].sort())
    expect(ids(add('26A', workspace.supply.sheet.housingTypes[0].key)).sort()).toEqual([1, 2])
  })

  it('지우기로 고른 주택형만 지우고 다시 맞춰도 그 선택을 이어 간다', () => {
    const dropped = setMissingKept(add('44A'), workspace.supply.sheet.housingTypes[1].key, false)
    expect(removedHousingTypes(dropped, workspace).map(type => type.id)).toEqual([2])
    expect(removedHousingTypes(rebaseReview(dropped, workspace, { 8: [] }), workspace).map(type => type.id)).toEqual([2])
    expect(removedHousingTypes(setMissingKept(dropped, workspace.supply.sheet.housingTypes[1].key, true), workspace)).toEqual([])
  })

  it('더한 주택형을 다시 삭제하면 지금 공급정보를 그대로 두고 적용할 수 있다', () => {
    const undone = setTypesRemoved(add('44A'), [0], true)
    expect(savesNoSupply(undone, workspace)).toBe(false)
    expect(ids(undone)).toEqual([1, 2])
  })

  it('지금 주택형에 이은 줄을 삭제하면 잇기 전으로 돌아가 지금 주택형을 지우지 않는다', () => {
    for (const review of [add('26A', workspace.supply.sheet.housingTypes[0].key), add('26A')]) {
      expect(review.rows[0].existing?.id).toBe(1)
      const undone = setTypesRemoved(review, [0], true)
      expect(ids(undone)).toEqual([1, 2])
      expect(savesNoSupply(undone, workspace)).toBe(false)
      expect(missingTypes(undone, workspace).map(type => type.id)).toEqual([1, 2])
      expect(ids(setTypesRemoved(undone, [0], false)).sort()).toEqual([1, 2])
    }
  })

  it('다른 단지 이름으로 이은 주택형은 초안을 다시 열어도 같은 주택형 하나로 저장한다', () => {
    const paired = addHousingType(unread, workspace, { 8: [] }, { complexName: '가람마을', name: '26A', exclusiveArea: 26.37, targets: ['일반'], existing: workspace.supply.sheet.housingTypes[0].key })
    expect(ids(paired).sort()).toEqual([1, 2])
    expect(ids(rebaseReview(paired, workspace, { 8: [] })).sort()).toEqual([1, 2])
  })
})

describe('지금 공급정보 주택형에 잇기', () => {
  // 16A는 두 대상이 7을 함께 쓰고 '일반'은 신청 조건만 다른 두 대상이다. 26A·26B는 모집 수를 함께 쓰고, 세 주택형이 임대조건 하나를 같이 쓴다.
  const type = (at: number, name: string) => ({ key: `row:${at}`, id: at, announcementComplexId: 5, complexName: '가람', housingComplexId: 8, housingComplexName: '가람', housingTypeId: null,
    name, exclusiveArea: 16 + at, supplyArea: 30 + at, expectedMoveInMonth: '2027-03', supplyPnu: '1111010100', category: 'RESUPPLY' as const, displayOrder: at, adminModified: false })
  const target = (at: number, label: string, applicationCondition: string, groups: TargetGroup[]) => ({ key: `target:${at}`, id: at, label, applicationCondition, groups, displayOrder: at })
  const cell = (at: number, housingType: number, to: number) => ({ key: `cell:${at}`, id: at, housingType: `row:${housingType}`, target: `target:${to}`, displayOrder: at })
  const quota = (at: number, kind: 'WINNER' | 'RESERVE', count: number, members: number[]) => ({ key: `quota:${at}`, id: at, kind, count, members: members.map(member => `cell:${member}`), adminModified: false })
  const lease = (at: number, rentalDeposit: string, members: number[]) => ({ key: `lease:${at}`, id: at, rentalDeposit, monthlyRent: '298960', convertedDeposit: '35000000', members: members.map(member => `cell:${member}`), adminModified: false })
  const current: SupplySheet = {
    housingTypes: [type(1, '16A'), type(2, '26A'), type(3, '26B')],
    targets: [target(1, '일반', '', ['GENERAL']), target(2, '일반', '소득 50% 이하', ['GENERAL']), target(3, '신혼부부·한부모가족', '', ['NEWLYWED', 'SINGLE_PARENT'])],
    cells: [cell(1, 1, 1), cell(2, 1, 2), cell(3, 1, 3), cell(4, 2, 3), cell(5, 3, 3)],
    quotas: [quota(1, 'WINNER', 7, [1, 2]), quota(2, 'WINNER', 5, [3]), quota(3, 'RESERVE', 9, [1, 2, 3]), quota(4, 'WINNER', 12, [4, 5])],
    leaseTerms: [lease(1, '59200000', [1, 4, 5]), lease(2, '41000000', [2]), lease(3, '60400000', [3])],
  }
  const workspace = workspaceOf(current)
  const unread = createReview(extractionOf(sheetResponse('가람', [])), workspace, { 8: [] })
  const link = (names: string[], base = unread, complexName = '가람') => names.reduce((review, name) => {
    const existing = current.housingTypes.find(item => item.name === name)!
    return addHousingType(review, workspace, { 8: [] }, { complexName, name, exclusiveArea: existing.exclusiveArea, targets: [], existing: existing.key })
  }, base)
  /** 키·순서·임대조건 줄 나눔과 상관없이 칸마다 저장될 값 */
  const values = (sheet: SupplySheet) => sheet.cells.map(item => {
    const housing = sheet.housingTypes.find(entry => entry.key === item.housingType)!, to = sheet.targets.find(entry => entry.key === item.target)!, terms = sheet.leaseTerms.filter(entry => entry.members.includes(item.key))
    return { cell: item.id, type: [housing.id, housing.name, housing.exclusiveArea, housing.supplyArea, housing.expectedMoveInMonth, housing.housingComplexId], target: [to.id, to.label, to.applicationCondition, to.groups],
      quotas: sheet.quotas.filter(entry => entry.members.includes(item.key)).map(entry => `${entry.kind} ${entry.count} ${[...entry.members].sort().join()}`).sort(),
      terms: terms.map(entry => [entry.rentalDeposit, entry.monthlyRent, entry.convertedDeposit]) }
  }).sort((left, right) => Number(left.cell) - Number(right.cell))

  it.each([[['16A']], [['26A', '26B']], [['26B', '16A', '26A']]])('%j를 이은 것만으로는 공급대상·모집 수·금액이 바뀌지 않는다', names => {
    const linked = link(names)
    expect(values(assembledSheet(linked, workspace))).toEqual(values(current))
    expect(pendingItems(linked).filter(item => item.section === 'supply')).toEqual([])
    expect(values(assembledSheet(rebaseReview(linked, workspace, { 8: [] }), workspace))).toEqual(values(current))
    expect(removedHousingTypes(linked, workspace)).toEqual([])
  })

  it('이은 뒤 고친 값만 바뀌고, 그사이 다른 관리자가 바꾼 함께 쓰는 수는 옛 수로 되돌리지 않는다', () => {
    const linked = link(['16A'])
    const edited = { ...linked, rows: linked.rows.map(row => ({ ...row, targets: row.targets.map((item, at) => at === 2 ? { ...item, cells: item.cells.map(entry => entry.field === 'rentalDeposit' ? editCell(entry, '61000000') : entry) } : item) })) }
    const expected = values(current)
    expected[2].terms[0][0] = '61000000'
    expect(values(assembledSheet(edited, workspace))).toEqual(expected)
    const later = { ...workspace, supply: { ...workspace.supply, sheet: { ...current, quotas: current.quotas.map(item => item.id === 1 ? { ...item, count: 8 } : item) } } }
    expect(values(assembledSheet(rebaseReview(linked, later, { 8: [] }), later))).toEqual(values(later.supply.sheet))
  })

  it('모집 수를 함께 쓰는 주택형 가운데 일부만 이으면 수를 버리지 않고 저장을 막으며 함께 이으라고 알린다', () => {
    expect(() => assembledSheet(link(['26A']), workspace)).toThrow(/함께 모집하는 주택형을 모두 잇거나/)
  })

  it('이름이 같아 저절로 짝지은 주택형도 지금 값을 가져오고, 고른 대상은 더한다', () => {
    const added = addHousingType(unread, workspace, { 8: [] }, { complexName: '가람', name: '16A', exclusiveArea: 17, targets: ['청년'] })
    const saved = values(assembledSheet(added, workspace))
    expect(saved.filter(item => item.cell !== null && item.cell <= 3).map(item => item.terms)).toEqual(values(current).slice(0, 3).map(item => item.terms))
    expect(saved.filter(item => item.cell === null).map(item => item.target[1])).toEqual(['청년'])
  })

  /** 지금 공급표만 바꾼 공고에서 names를 잇는다. base를 주면 그 검토에 잇는다. */
  const linkIn = (sheet: SupplySheet, names: string[], base?: Review) => {
    const place = workspaceOf(sheet)
    const review = names.reduce((review, name) => addHousingType(review, place, { 8: [] }, { complexName: '가람', name, exclusiveArea: 17, targets: [], existing: sheet.housingTypes.find(item => item.name === name)!.key }),
      base ?? createReview(unread.extraction, place, { 8: [] }))
    return { place, review, reopened: rebaseReview(review, place, { 8: [] }) }
  }
  const setCount = (review: Review, row: number, field: string, input: string): Review => ({ ...review, rows: review.rows.map((item, at) => at === row
    ? { ...item, targets: item.targets.map(entry => ({ ...entry, cells: entry.cells.map(value => value.field === field ? editCell(value, input) : value) })) } : item) })
  /** 이을 때 적은 면적(17)과 상관없이 비교한다. */
  const amounts = (sheet: SupplySheet) => values(sheet).map(({ cell, target, quotas, terms }) => ({ cell, target, quotas, terms }))

  it('대상별 수와 함께 쓰는 수가 겹친 주택형을 이어도 두 수를 모두 남긴다', () => {
    const sheet = { ...current, quotas: [quota(1, 'WINNER', 3, [1]), quota(2, 'WINNER', 2, [1, 2, 3]), quota(3, 'RESERVE', 4, [2]), quota(4, 'RESERVE', 6, [2, 3]), quota(5, 'WINNER', 1, [4]), quota(6, 'WINNER', 12, [4, 5])] }
    for (const names of [['16A', '26A', '26B'], ['26A', '26B', '16A']]) {
      const { place, review, reopened } = linkIn(sheet, names)
      expect(amounts(assembledSheet(review, place))).toEqual(amounts(sheet))
      expect(amounts(assembledSheet(reopened, place))).toEqual(amounts(sheet))
      // 표에 보이는 합과 대상별 수가 저장될 수와 같다: 3 + 2 + 1 + 12
      for (const item of [review, reopened]) {
        const groups = tableGroups(item, 'WINNER'), at = item.rows.findIndex(row => row.existing?.name === '16A')
        expect(countTotal(item, [0, 1, 2], 'WINNER')).toBe(18)
        expect(groupNumber(item, groupsOf(groups, item.rows[at].targets[0].cell).own!, groups).text).toBe('3')
      }
    }
  })

  it('주택형 전체가 함께 쓰는 모집 수를 다른 관리자가 바꾸면 초안을 다시 열어도 옛 수를 저장하지 않는다', () => {
    const sheet = { ...current, quotas: [quota(1, 'WINNER', 7, [1, 2, 3]), quota(4, 'WINNER', 12, [4, 5])] }
    const { review } = linkIn(sheet, ['16A'])
    const later = workspaceOf({ ...sheet, quotas: [quota(1, 'WINNER', 8, [1, 2, 3]), sheet.quotas[1]] })
    expect(amounts(assembledSheet(rebaseReview(review, later, { 8: [] }), later))).toEqual(amounts(later.supply.sheet))
  })

  it("'전체' 대상의 신청 조건이 다른 공고에서 이어도 PDF가 읽은 주택형의 짝을 풀지 않는다", () => {
    const sheet = { ...current, housingTypes: current.housingTypes.slice(1), targets: [target(3, '전체', '공고문 참조', [])], cells: [cell(4, 2, 3), cell(5, 3, 3)], quotas: [quota(1, 'WINNER', 4, [4]), quota(2, 'WINNER', 5, [5])], leaseTerms: [lease(1, '59200000', [4]), lease(2, '41000000', [5])] }
    const pdf = sheetResponse('가람', [{ name: '26A', area: 18, count: 4, deposit: 59200000, rent: 298960 }])
    pdf.data.supplySheet.targets[0].label = '전체'
    const base = createReview(extractionOf(pdf), workspaceOf(sheet), { 8: [] })
    expect(base.rows[0].targets[0].existing).toBe('cell:4')
    const { review, reopened } = linkIn(sheet, ['26B'], base)
    for (const item of [review, reopened]) expect(item.rows.map(row => row.targets[0].existing)).toEqual(['cell:4', 'cell:5'])
  })

  it('PDF 공급대상 이름을 지금 대상 이름으로 고친 뒤 이어도 수와 금액을 비우지 않는다', () => {
    const pdf = sheetResponse('가람', [{ name: '59A', area: 59, count: 4 }])
    pdf.data.supplySheet.targets[0].label = '청년'
    const fresh = createReview(extractionOf(pdf), workspace, { 8: [] })
    const base = decideComplex(fresh, '가람', { ...fresh.complexes['가람'], housingComplexId: 8, housingComplexName: '가람', chosen: true }, [])
    const renamed = { ...base, keepTypes: ['row:2', 'row:3'], labels: base.labels.map(entry => ({ ...entry, cells: entry.cells.map(value => value.field === 'label' ? editCell(value, '일반') : value) })) }
    const saved = amounts(assembledSheet(linkIn(current, ['16A'], renamed).review, workspace)).filter(item => item.cell !== null)
    expect(saved.map(item => [item.cell, item.quotas, item.terms])).toEqual(amounts(current).map(item => [item.cell, item.quotas, item.terms]))
  })

  it('PDF가 읽었거나 지울 주택형과 함께 쓰던 모집 수는 이은 줄에서 수를 적을 때까지 저장을 막는다', () => {
    const pdf = extractionOf(sheetResponse('가람', [{ name: '26A', area: 18, count: 6 }]))
    const mixed = linkIn(current, ['26B'], createReview(pdf, workspace, { 8: [] })).review
    const dropped = setMissingKept(link(['26A']), 'row:3', false)
    for (const review of [{ ...mixed, keepTypes: ['row:1'] }, dropped]) {
      expect(() => assembledSheet(review, workspace)).toThrow(/함께 쓰던 모집 12세대 중 이 주택형 몫/)
      const at = review.rows.length - 1, saved = assembledSheet(setCount(review, at, 'winner', '6'), workspace)
      const own = saved.cells.filter(item => item.housingType === review.rows[at].key).map(item => item.key)
      expect(saved.quotas.filter(item => item.members.some(member => own.includes(member))).map(item => item.count)).toEqual([6])
    }
  })

  it('여러 주택형이 함께 쓰는 임대조건은 모두 이으면 나누지 않아 관리자가 고친 금액으로 남는다', () => {
    const members = (sheet: SupplySheet) => sheet.leaseTerms.map(item => [...item.members].sort().join()).sort()
    expect(members(assembledSheet(link(['16A', '26A', '26B']), workspace))).toEqual(members(current))
  })

  it('이은 주택형에 수를 적은 뒤 짝 주택형을 이어도 함께 쓰던 수를 다시 더하지 않는다', () => {
    const first = setCount(link(['26A']), 0, 'winner', '6'), both = link(['26B'], first)
    expect(() => assembledSheet(both, workspace)).toThrow(/가람 26B: 다른 주택형과 함께 쓰던 모집 12세대/)
    const saved = setCount(both, 1, 'winner', '5')
    expect(amounts(assembledSheet(saved, workspace)).filter(item => item.cell === 4 || item.cell === 5).map(item => item.quotas)).toEqual([['WINNER 6 cell:4'], ['WINNER 5 cell:5']])
    expect(countTotal(saved, [0, 1], 'WINNER')).toBe(11)
  })

  it('PDF 공급대상의 신청 조건을 고친 뒤 이어도 이은 주택형의 신청 조건은 바뀌지 않는다', () => {
    const pdf = sheetResponse('가람', [{ name: '59A', area: 59, count: 4 }])
    pdf.data.supplySheet.targets[0].label = '일반'
    const fresh = createReview(extractionOf(pdf), workspace, { 8: [] })
    const base = decideComplex(fresh, '가람', { ...fresh.complexes['가람'], housingComplexId: 8, housingComplexName: '가람', chosen: true }, [])
    const edited = { ...base, keepTypes: ['row:2', 'row:3'], labels: base.labels.map(entry => ({ ...entry, cells: entry.cells.map(value => value.field === 'applicationCondition' ? editCell(value, '소득 50% 이하') : value) })) }
    const { review, reopened } = linkIn(current, ['16A'], edited)
    for (const item of [review, reopened]) {
      const saved = assembledSheet(item, workspace), own = saved.cells.filter(cell => cell.housingType === 'row:1')
      expect(own.map(cell => saved.targets.find(to => to.key === cell.target)!).map(to => [to.label, to.applicationCondition])).toEqual([['일반', ''], ['일반', '소득 50% 이하'], ['신혼부부·한부모가족', '']])
    }
  })

  it('함께 쓰는 수가 겹친 주택형 하나만 이어도 표에서 수를 고치면 저장된다', () => {
    const sheet = { ...current, quotas: [quota(1, 'WINNER', 7, [1, 2]), quota(2, 'WINNER', 5, [3]), quota(3, 'WINNER', 3, [1, 2, 4])] }
    const { place, review } = linkIn(sheet, ['16A']), only = ['row:2', 'row:3'].reduce((item, key) => setMissingKept(item, key, false), review)
    expect(() => assembledSheet(only, place)).toThrow(/함께 쓰던 모집 3세대/)
    const group = tableGroups(only, 'WINNER').find(item => item.members.length === 2)!
    const saved = assembledSheet(setGroupNumber(only, group, '9'), place)
    expect(saved.quotas.map(item => item.count).sort()).toEqual([5, 9])
  })
})

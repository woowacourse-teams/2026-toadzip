import type { QuotaKind } from '../supply/supplySheet'
import { groupsOfLabel, sameGroups } from '../supply/targetGroups'
import { countGroups, groupCount, groupsOf, nextGroupId, regroup, regroupedCells, setGroupInput, type CountGroup } from './countGroups'
import { chooseCellValue, editCell, isTypeCountQuota, keptTypeCount, labelOf, moneyMates, pendingCell, pendingShared, regroupedOwnCount, savedValue, shownTarget, typeCountFromGroups, sheetValue, shownMoney, targetCell, type Cell, type Review, type ValueMode } from './review'
export { moneyMates, targetCell }

/**
 * 공급정보 표의 계산. 주택형을 줄로 펴고(펼친 주택형은 공급대상마다 한 줄, 접은 주택형은 한 줄), 수를 함께 쓰는 칸을 이어진 줄끼리
 * 합친 칸 하나로 만든다. 묶음의 수는 운영자가 건드린 묶음이면 그 기록에서, 아니면 그 수를 검토하는 칸(대상 칸·함께 쓰는 수·주택형 모집수)에서 읽고 쓴다.
 */

/** 표의 한 줄. at은 주택형 안의 공급대상 순번이고 접은 주택형의 줄은 null이다. cells는 이 줄에 든 PDF 칸이다. */
export type Line = { row: number; at: number | null; cells: number[] }
export function tableLines(review: Review, rows: number[], open: (row: number) => boolean): Line[] {
  return rows.flatMap((row): Line[] => {
    // 묶음에서 빼 빠진 칸(shownTarget)은 줄을 두지 않되, at은 주택형 안의 원래 순번이다.
    const targets = review.rows[row].targets.flatMap((target, at) => shownTarget(review, target) ? [{ at, cell: target.cell }] : [])
    // 공급대상이 하나뿐이면 접어도 줄 수가 같아 늘 펼쳐 둔다.
    return targets.length > 0 && (open(row) || targets.length === 1) ? targets.map(({ at, cell }) => ({ row, at, cells: [cell] })) : [{ row, at: null, cells: targets.map(target => target.cell) }]
  })
}

/**
 * 수량 열의 한 줄에 놓이는 칸.
 * - head: 묶음의 수를 적는 칸. 이어진 span줄을 하나로 합친다.
 * - link: 같은 묶음인데 줄이 떨어져 있어 수를 적은 칸(headRow 주택형)을 가리키는 칸.
 * - mixed: 접은 줄에 수가 여럿이라 펼쳐야 고칠 수 있는 칸.
 * - none: 수가 없는 칸. 펼친 줄이면 그 칸만의 수를 적을 수 있다(cell).
 * - covered: 위에서 합친 칸에 가려 그리지 않는 줄.
 */
export type CountBox = { type: 'head'; group: CountGroup; span: number } | { type: 'link'; group: CountGroup; span: number; headRow: number }
  | { type: 'mixed'; groups: (CountGroup | null)[] } | { type: 'none'; cell: number | null } | { type: 'covered' }
export function countColumn(lines: Line[], groups: CountGroup[]): CountBox[] {
  const slots = lines.map(line => [...new Set(line.cells.map(cell => groupsOf(groups, cell).own))])
  const boxes: CountBox[] = lines.map((line, at) => slots[at].length > 1 ? { type: 'mixed', groups: slots[at] } : slots[at][0] ? { type: 'covered' } : { type: 'none', cell: line.at === null ? null : line.cells[0] })
  for (const group of groups) {
    const at = lines.flatMap((_, index) => slots[index].length === 1 && slots[index][0] === group ? [index] : [])
    let headRow: number | null = null
    for (let start = 0; start < at.length;) {
      let span = 1
      while (at[start + span] === at[start] + span) span++
      boxes[at[start]] = headRow === null ? { type: 'head', group, span } : { type: 'link', group, span, headRow }
      headRow ??= lines[at[start]].row
      start += span
    }
  }
  return boxes
}

const text = (value: unknown) => value === null || value === undefined ? '' : String(value)
/** 수·금액 입력칸에 보일 값. 직접 고친 칸은 적은 그대로, 아니면 공급표에 저장될 값이다. */
export function cellText(cell: Cell | undefined) { return !cell ? '' : cell.mode === 'manual' ? cell.input ?? text(cell.value) : text(sheetValue(cell)) }
/** 공급대상 이름·신청 조건 입력칸에 보일 값 */
export function labelText(cell: Cell | undefined) { return !cell ? '' : cell.mode === 'manual' ? cell.input ?? text(cell.value) : text(savedValue(cell)) }
const countField = (kind: QuotaKind) => kind === 'WINNER' ? 'winner' : 'reserve'
function updateTargetCells(review: Review, cells: number[], field: string, change: (cell: Cell) => Cell): Review {
  return { ...review, rows: review.rows.map(row => !row.targets.some(target => cells.includes(target.cell)) ? row
    : { ...row, targets: row.targets.map(target => cells.includes(target.cell) ? { ...target, cells: target.cells.map(item => item.field === field ? change(item) : item) } : target) }) }
}

/** 표에만 있는 '남는 수' 묶음(tableGroups)의 주택형 번호. 다른 묶음이면 null이다. */
const keptRestRow = (group: CountGroup) => group.tableOnly ? Number(group.id.slice(1)) : null
/**
 * 표에 그릴 kind 묶음. 공고문에 주택형 전체가 함께 쓰는 수가 없고 칸마다 수가 있는 주택형(대상별 수만 있는 주택형)의 모집수를
 * 지금 값 유지·직접 입력으로 두어 대상별 수의 합보다 크면, 저장(7단계)이 남는 수를 주택형 전체가 함께 쓰는 수로 더한다. 그래서 표에도
 * 남는 수를 주택형 전체가 함께 쓰는 묶음으로 보여 표와 단지 모집 합이 저장될 수와 같게 한다. 이 묶음은 보이기만 하고 기록하지 않는다(tableOnly):
 * 어느 칸의 수 칸도 되지 않고('…에도 포함'으로만 보임), 다른 묶음을 다시 묶어도 모집수가 그대로 남는 수를 정한다.
 */
export function tableGroups(review: Review, kind: QuotaKind): CountGroup[] {
  const sheet = review.extraction.sheet, groups = countGroups(sheet, review.regrouped, kind)
  if (kind !== 'WINNER') return groups
  const rests = review.rows.flatMap((row, index): CountGroup[] => {
    const members = sheet.cells.flatMap((cell, at) => cell.housingType === index && shownTarget(review, { cell: at }) ? [at] : [])
    const whole = groups.some(group => group.quota !== null && isTypeCountQuota(review, group.quota) && sheet.cells[group.members[0]].housingType === index)
    return members.length < 2 || whole || typeCountFromGroups(review, index) || typeof keptTypeCount(row) !== 'number' ? [] : [{ id: `k${String(index)}`, kind, quota: null, members, edit: null, tableOnly: true as const }]
  })
  const all = [...groups, ...rests]
  return all.filter(group => keptRestRow(group) === null || (groupCount(groupNumber(review, group, all).text) ?? 0) > 0)
}
/**
 * 주택형 모집수를 지금 값 유지·직접 입력으로 둔 주택형에서, 주택형 전체가 함께 쓰는 수는 그 모집수에서 그 주택형 안의 다른 묶음의 수와
 * 묶음에 들지 않은 칸의 대상만의 수를 뺀 나머지다(저장 7단계와 같은 계산).
 */
function keptRest(review: Review, row: number, kept: number, group: CountGroup, groups: CountGroup[]) {
  const sheet = review.extraction.sheet, others = groups.filter(item => item.id !== group.id && !item.tableOnly && item.members.every(member => sheet.cells[member].housingType === row))
  const loose = sheet.cells.flatMap((cell, at) => cell.housingType === row && !groups.some(item => !item.tableOnly && item.members.includes(at)) ? [at] : [])
  const numbers = [...others.map(item => groupNumber(review, item, groups).text), ...loose.map(cell => cellText(targetCell(review, cell, countField(group.kind))))]
  return String(kept - numbers.reduce((sum, text) => sum + (groupCount(text) ?? 0), 0))
}
/**
 * 묶음의 수와 그 수를 검토하는 칸. 건드린 묶음은 적은 수 그대로다(검토 칸 없음). 주택형 전체가 함께 쓰는 수는 주택형 모집수 칸이
 * 공고문 값을 쓰면 공고문에서 읽은 수, 지금 값 유지·직접 입력이면 그 모집수에서 다른 묶음의 수를 뺀 나머지다(저장과 같은 계산).
 */
export function groupNumber(review: Review, group: CountGroup, groups: CountGroup[]): { text: string; cell: Cell | null } {
  const restRow = keptRestRow(group)
  if (restRow !== null) {
    const cell = review.rows[restRow].cells.find(item => item.field === 'count') ?? null, kept = keptTypeCount(review.rows[restRow])
    return { text: typeof kept === 'number' ? keptRest(review, restRow, kept, group, groups) : '', cell }
  }
  if (group.edit || group.quota === null) return { text: group.edit?.input ?? '', cell: null }
  const sheet = review.extraction.sheet, quota = sheet.quotas[group.quota]
  if (quota.members.length === 1) { const cell = targetCell(review, quota.members[0], countField(group.kind)) ?? null; return { text: cellText(cell ?? undefined), cell } }
  if (isTypeCountQuota(review, group.quota)) {
    const row = sheet.cells[quota.members[0]].housingType, cell = review.rows[row].cells.find(item => item.field === 'count') ?? null, kept = keptTypeCount(review.rows[row])
    if (kept === undefined) return { text: String(quota.count), cell }
    if (kept === null) return { text: '', cell }
    return { text: keptRest(review, row, kept, group, groups), cell }
  }
  const cell = review.shared.find(entry => entry.quota === group.quota)?.cell ?? null
  return { text: cellText(cell ?? undefined), cell }
}
/** 묶음의 수를 적는다. 주택형 전체가 함께 쓰는 수는 주택형 모집수와 따로 고칠 수 있게 건드린 묶음으로 적는다. */
export function setGroupNumber(review: Review, group: CountGroup, input: string): Review {
  if (group.tableOnly) return review
  if (group.edit || group.quota === null || isTypeCountQuota(review, group.quota) && review.extraction.sheet.quotas[group.quota].members.length > 1) return { ...review, regrouped: setGroupInput(review.regrouped, group, input) }
  const quota = review.extraction.sheet.quotas[group.quota]
  if (quota.members.length === 1) return updateTargetCells(review, quota.members, countField(group.kind), cell => editCell(cell, input))
  return { ...review, shared: review.shared.map(entry => entry.quota === group.quota ? { ...entry, cell: editCell(entry.cell, input) } : entry) }
}
/**
 * 묶음에 칸을 넣거나 뺀다. 처음 건드리는 묶음에는 지금 보이는 수를 옮겨 적는다. 그 수가 아직 답하지 않은 확인(공고문 값 대 지금 값)이면
 * 지금 값으로 닫지 않고 비워 두어 다시 적게 한다.
 * 공고문에 주택형 전체가 함께 쓰는 수가 있던 주택형은 다시 묶으면 저장할 때 주택형 모집수를 쓰지 않는다(typeCountFromGroups). 그래서 주택형 모집수를 지금 값 유지·직접 입력으로 둔
 * 주택형은 그 모집수로 계산해 보이던 주택형 전체가 함께 쓰는 수도 함께 적어, 다시 묶은 뒤에도 보이던 수 그대로 저장한다.
 */
export function regroupCells(review: Review, group: CountGroup, cells: number[], on: boolean): Review {
  if (group.tableOnly) return review
  const sheet = review.extraction.sheet, groups = countGroups(sheet, review.regrouped, group.kind)
  const shown = (item: CountGroup) => { const number = groupNumber(review, item, groups); return number.cell && pendingCell(number.cell) ? '' : number.text }
  let regrouped = regroup(sheet, review.regrouped, group.kind, group.id, cells, on, shown)
  if (group.kind === 'WINNER') {
    const rows = new Set([...regroupedCells(sheet, regrouped, 'WINNER')].map(cell => sheet.cells[cell].housingType))
    for (const whole of groups) {
      if (whole.edit || whole.quota === null || whole.members.length < 2 || !isTypeCountQuota(review, whole.quota) || regrouped.some(edit => edit.id === whole.id)) continue
      const row = sheet.cells[whole.members[0]].housingType
      if (rows.has(row) && keptTypeCount(review.rows[row]) !== undefined) regrouped = setGroupInput(regrouped, whole, shown(whole))
    }
  }
  return { ...review, regrouped }
}
/** 수가 없는 칸에 그 칸만의 수를 적는다. */
export function setOwnCount(review: Review, cell: number, kind: QuotaKind, input: string): Review { return updateTargetCells(review, [cell], countField(kind), item => editCell(item, input)) }

/** 칸의 수와 그 수를 함께 쓰는 칸들 */
function countAt(review: Review, groups: CountGroup[], kind: QuotaKind, cell: number) {
  const { own } = groupsOf(groups, cell), item = targetCell(review, cell, countField(kind))
  return own ? { members: own.members, ...groupNumber(review, own, groups) } : { members: [cell], text: regroupedOwnCount(review, cell, countField(kind)) ? '' : cellText(item), cell: item ?? null }
}
/**
 * 예비 수가 모집수를 되풀이하는지: 예비 수가 있는 칸마다 같은 칸들이 같은 모집수를 쓰고, 예비 수에 답할 확인이 없다.
 * 예비입주자만 모집하는 공고는 예비자 수가 곧 모집수라 이때 두 열이 같은 말을 한다. 예비 수가 빈 칸도 서버가 모집수를 예비자 수로 쓴다.
 */
export function reserveRepeatsWinner(review: Review): boolean {
  const winners = tableGroups(review, 'WINNER'), reserves = tableGroups(review, 'RESERVE'), { cells, quotas } = review.extraction.sheet
  return !review.shared.some(entry => quotas[entry.quota].kind === 'RESERVE' && pendingShared(review, entry))
    && reserves.every(group => group.members.some(cell => groupsOf(reserves, cell).own === group))
    && cells.every((_, cell) => {
      if (!shownTarget(review, { cell })) return true
      const reserve = countAt(review, reserves, 'RESERVE', cell), winner = countAt(review, winners, 'WINNER', cell)
      if (reserve.cell && pendingCell(reserve.cell)) return false
      return reserve.text === '' && reserve.members.length === 1 || reserve.text === winner.text && reserve.members.length === winner.members.length && reserve.members.every(member => winner.members.includes(member))
    })
}
/** 예비 열을 접어 둔 공고에서 모집수를 고칠 때 그 수를 쓰는 칸들(members)의 예비 수도 같은 수로 고친다. 여러 칸이 함께 쓰는 모집수인데 같은 칸들의 예비 묶음이 없으면 한 칸에만 적게 되므로 그대로 둔다. */
export function repeatInReserve(review: Review, members: number[], input: string): Review {
  const reserves = tableGroups(review, 'RESERVE')
  const same = reserves.find(group => group.members.length === members.length && members.every(cell => group.members.includes(cell)))
  if (same) return setGroupNumber(review, same, input)
  return members.length > 1 || groupsOf(reserves, members[0]).own ? review : setOwnCount(review, members[0], 'RESERVE', input)
}
/** 예비 열을 접어 둔 공고에서 모집 대상을 묶거나 풀 때 예비도 같은 칸들로 묶거나 푼다. 그대로 두면 예비가 모집과 달라져 열이 다시 나타나고 같은 일을 한 번 더 해야 한다. */
export function regroupWithReserve(review: Review, group: CountGroup, cells: number[], on: boolean): Review {
  const same = tableGroups(review, 'RESERVE').find(reserve => reserve.members.length === group.members.length && group.members.every(cell => reserve.members.includes(cell)))
  const edit = { id: nextGroupId(review.regrouped), kind: 'RESERVE' as const, quota: null, members: group.members, input: '' }
  const ready = same ? review : { ...review, regrouped: [...(review.regrouped ?? []), edit] }
  const next = regroupCells(regroupCells(ready, group, cells, on), same ?? { ...edit, edit }, cells, on), winners = tableGroups(next, 'WINNER')
  // 묶음을 바꾸면 모집수가 공고문에서 읽은 수로 돌아가기도 하므로, 예비 수는 바뀐 모집수를 보고 맞춘다.
  return [...new Set([...group.members, ...cells])].reduce((result, cell) => {
    const winner = countAt(result, winners, 'WINNER', cell)
    return countAt(result, tableGroups(result, 'RESERVE'), 'RESERVE', cell).text === winner.text ? result : repeatInReserve(result, winner.members, winner.text)
  }, next)
}

/** 금액을 고친다. 금액은 공급대상마다 따로 보므로 그 칸만 바뀐다(저장할 때 금액이 갈라지면 임대조건을 나눈다). */
export function setMoney(review: Review, cell: number, field: string, input: string): Review { return updateTargetCells(review, [cell], field, item => editCell(item, input)) }
/**
 * 금액의 공고문 값·지금 값을 고른다. 함께 묻는 칸(moneyMates, 같은 판단)에는 답을 함께 쓰되, 직접 고친 다른 칸은 그 값을 그대로 둔다.
 * 묻는 칸은 확인이 남은 칸 중 처음 칸이라(pendingMoney) 직접 고친 칸에서 답하지 않는다.
 */
export function chooseMoney(review: Review, cell: number, field: string, mode: ValueMode): Review {
  const mates = moneyMates(review, cell, field).filter(mate => mate === cell || targetCell(review, mate, field)?.mode !== 'manual')
  return updateTargetCells(review, mates, field, item => chooseCellValue(item, mode))
}
/** 대상 칸 하나의 값 고르기(공고문 값·지금 값)를 바꾼다. */
export function changeTargetCell(review: Review, cell: number, field: string, change: (cell: Cell) => Cell): Review { return updateTargetCells(review, [cell], field, change) }

/** 접은 줄에 보이는 금액. 대상마다 같으면 그 값, 다르면 가장 낮은 값부터다. */
export function moneySummary(review: Review, row: number, field: string) {
  const values = review.rows[row].targets.filter(target => shownTarget(review, target)).flatMap(target => { const value = sheetValue(target.cells.find(cell => cell.field === field)!); return value === null || value === '' ? [] : [String(value)] })
  if (!values.length) return '없음'
  if (!values.every(value => /^\d+$/.test(value))) return shownMoney(values[0])
  const lowest = Math.min(...values.map(Number))
  return `${lowest.toLocaleString('ko-KR')}${values.every(value => Number(value) === lowest) ? '' : '부터'}`
}
/** 이 공급대상을 쓰는 줄 수. 이름·분류·신청 조건은 이 줄 모두에 함께 적용된다. */
export function targetUses(review: Review, cell: number) {
  const target = review.extraction.sheet.cells[cell].target
  return review.extraction.sheet.cells.filter((item, at) => item.target === target && shownTarget(review, { cell: at })).length
}
/** 공급대상 이름 칸 */
export function nameCell(review: Review, cell: number) { return labelOf(review, cell)?.cells.find(item => item.field === 'label') }
/**
 * 공급대상 이름을 before에서 고친 뒤 분류를 새 이름에 맞춘다(분류를 정할 수 없는 이름이면 비운다). 분류가 비었거나 고치기 전 이름대로일 때만 바꿔
 * 관리자가 따로 고른 분류는 남긴다. 확인하지 못해 비워 둔 이름이면 추출이 그 이름으로 읽고 분류를 정했으므로 읽은 이름과 견준다.
 */
export function followName(review: Review, cell: number, before: string): Review {
  const entry = labelOf(review, cell), item = nameCell(review, cell), name = labelText(item), groups = groupsOfLabel(name)
  const known = before || String(item?.extracted.value ?? '')
  if (!entry || name === before || sameGroups(groups, entry.groups) || entry.groups.length > 0 && !sameGroups(entry.groups, groupsOfLabel(known))) return review
  return { ...review, labels: review.labels.map(item => item === entry ? { ...item, groups, groupsEdited: true } : item) }
}

/** 주택형들의 수 합. 묶음은 한 번씩 더하고, 묶음에 들지 않은 칸은 그 칸만의 수를 더한다. 모르는 수가 있으면 null이다. */
export function countTotal(review: Review, rows: number[], kind: QuotaKind): number | null {
  const sheet = review.extraction.sheet, groups = tableGroups(review, kind)
  const cells = sheet.cells.flatMap((cell, at) => rows.includes(cell.housingType) && shownTarget(review, { cell: at }) ? [at] : [])
  const numbers = [...groups.filter(group => group.members.some(member => cells.includes(member))).map(group => groupCount(groupNumber(review, group, groups).text)),
    ...cells.filter(cell => groupsOf(groups, cell).own === null).flatMap(cell => { const own = cellText(targetCell(review, cell, countField(kind))); return own === '' ? [] : [groupCount(own)] })]
  return numbers.length === 0 || numbers.some(number => number === null) ? null : numbers.reduce<number>((sum, number) => sum + (number ?? 0), 0)
}

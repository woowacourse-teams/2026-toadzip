import type { QuotaKind } from '../supply/supplySheet'
import type { ExtractedSheet } from './extraction'
import { addedEveryone } from './matching'

/**
 * 수를 함께 쓰는 묶음(모집·예비 수량 묶음)을 운영자가 표에서 다시 묶는 규칙.
 * 공고문에서 읽은 묶음은 그대로 두고 운영자가 건드린 묶음만 적는다. 칸 번호는 PDF 공급표의 칸(cells) 순번이다.
 */

/** 운영자가 건드린 묶음. quota는 고친 PDF 묶음 번호이고 새로 만든 묶음은 null이다. input은 운영자가 적은 수다. */
export type RegroupedQuota = { id: string; kind: QuotaKind; quota: number | null; members: number[]; input: string }
/**
 * 지금 저장될 묶음 하나. edit이 있으면 운영자가 건드린 묶음이라 수를 edit.input에서 읽는다.
 * tableOnly는 표에만 보이는 묶음(저장이 계산해 더하는 수)이라 어느 칸의 수도 정하지 않고 고치거나 다시 묶지 않는다.
 */
export type CountGroup = { id: string; kind: QuotaKind; quota: number | null; members: number[]; edit: RegroupedQuota | null; tableOnly?: true }

export function nextGroupId(edits: RegroupedQuota[] = []) {
  return `n${Math.max(-1, ...edits.flatMap(edit => edit.quota === null ? [Number(edit.id.slice(1))] : [])) + 1}`
}

const quotaId = (at: number) => `q${at}`
const sameSet = (left: number[], right: number[]) => left.length === right.length && left.every(cell => right.includes(cell))
/** 칸이 든 묶음 중 가장 작은 것. 크기가 같으면 앞의 묶음이다. */
function smallest<T extends { members: number[] }>(groups: T[], cell: number): T | null {
  return groups.reduce<T | null>((found, group) => group.members.includes(cell) && (found === null || group.members.length < found.members.length) ? group : found, null)
}

/** 묶음에 적은 수. 0 이상의 정수가 아니면 null이다. */
export function groupCount(input: string): number | null {
  const text = input.trim()
  return /^\d{1,10}$/.test(text) && Number(text) <= 2147483647 ? Number(text) : null
}

/** 지금 저장될 kind 묶음. 멤버가 없어진 묶음은 뺀다. PDF 묶음 순서 뒤에 새로 만든 묶음이 온다. */
export function countGroups(sheet: ExtractedSheet, regrouped: RegroupedQuota[] | undefined, kind: QuotaKind): CountGroup[] {
  const edits = regrouped ?? []
  const read = sheet.quotas.flatMap((quota, at): CountGroup[] => {
    if (quota.kind !== kind) return []
    const edit = edits.find(item => item.quota === at) ?? null, members = edit ? edit.members : quota.members
    return members.length ? [{ id: quotaId(at), kind, quota: at, members, edit }] : []
  })
  return [...read, ...edits.filter(edit => edit.quota === null && edit.kind === kind && edit.members.length).map(edit => ({ id: edit.id, kind, quota: null, members: edit.members, edit }))]
}

/** 칸의 수를 정하는 묶음(own, 칸이 든 가장 작은 묶음. 표에만 보이는 묶음은 고르지 않는다)과 그 칸이 함께 든 다른 묶음(also). */
export function groupsOf(groups: CountGroup[], cell: number): { own: CountGroup | null; also: CountGroup[] } {
  const own = smallest(groups.filter(group => !group.tableOnly), cell)
  return { own, also: groups.filter(group => group !== own && group.members.includes(cell)) }
}

/** 공고문에서 이 칸만의 수로 읽은 PDF 묶음(멤버가 이 칸 하나) 번호. 없으면 null이다. */
function readOwnQuota(sheet: ExtractedSheet, kind: QuotaKind, cell: number): number | null {
  const at = sheet.quotas.findIndex(quota => quota.kind === kind && quota.members.length === 1 && quota.members[0] === cell)
  return at >= 0 ? at : null
}

/**
 * 묶음 groupId에 칸들을 넣거나(on) 뺀다. 칸 하나, 또는 한 주택형의 칸 여럿을 한 번에 바꾼다.
 * - 넣기: 그 칸은 지금 든 묶음에서 모두 나와 이 묶음으로 옮긴다. 공고문에서 자기 수를 둔 채 이 묶음에도 겹쳐 들어 있던 칸은 나오지 않고 다시 겹쳐 넣는다.
 * - 빼기: 이 묶음이 수를 정하던 칸은 공고문에서 읽은 다른 묶음(그 칸만의 수 포함)으로 돌아가고, 돌아갈 곳이 없으면 뺀 칸끼리 새 묶음 하나가 된다
 *   (수는 비어 있어 적어야 한다). 워커가 더한 '전체' 칸은 돌아갈 곳이 없으면 새 묶음을 만들지 않고 빠진다(droppedCell). 겹쳐 들어 있던 칸은 이 묶음에서만 나온다.
 *   묶음의 수를 정하는 칸을 모두 빼지는 않는다(묶음이 비면 수를 둘 곳이 없다).
 * 멤버가 공고문에서 읽은 구성으로 돌아온 묶음은 고친 기록을 지워, 수도 공고문에서 읽은 값으로 돌아간다.
 * numberOf는 처음 건드리는 PDF 묶음에 지금 화면의 수를 옮겨 적는 데 쓴다.
 */
export function regroup(sheet: ExtractedSheet, regrouped: RegroupedQuota[] | undefined, kind: QuotaKind, groupId: string, cells: number[], on: boolean,
  numberOf: (group: CountGroup) => string): RegroupedQuota[] {
  const edits = regrouped ?? [], groups = countGroups(sheet, edits, kind), target = groups.find(group => group.id === groupId)
  if (!target) return edits
  // 묶음마다 지금 멤버. 멤버가 없어져 countGroups에서 빠진 PDF 묶음도 돌아올 수 있어 함께 둔다.
  const before = new Map<string, number[]>()
  sheet.quotas.forEach((quota, at) => { if (quota.kind === kind) before.set(quotaId(at), edits.find(edit => edit.quota === at)?.members ?? quota.members) })
  edits.forEach(edit => { if (edit.quota === null && edit.kind === kind) before.set(edit.id, edit.members) })
  const next = new Map([...before].map(([id, members]) => [id, [...members]]))
  const own = (cell: number) => groupsOf(groups, cell).own
  const read = sheet.quotas.flatMap((quota, at) => quota.kind === kind ? [{ id: quotaId(at), members: quota.members }] : [])
  let fresh: number[] = []
  if (on) {
    for (const cell of cells) {
      if (next.get(target.id)!.includes(cell)) continue
      const overlapped = read.some(quota => quota.id === target.id && quota.members.includes(cell)) && smallest(read, cell)!.id !== target.id
      if (!overlapped) for (const [id, members] of next) if (members.includes(cell)) next.set(id, members.filter(member => member !== cell))
      next.get(target.id)!.push(cell)
    }
  } else {
    const inside = cells.filter(cell => target.members.includes(cell)), mine = inside.filter(cell => own(cell) === target)
    const deciding = target.members.filter(cell => own(cell) === target)
    const leaving = mine.length === deciding.length ? inside.filter(cell => !mine.includes(cell)) : inside
    next.set(target.id, target.members.filter(cell => !leaving.includes(cell)))
    for (const cell of leaving.filter(member => mine.includes(member))) {
      const homes = read.filter(quota => quota.id !== target.id && quota.members.includes(cell))
      for (const home of homes) if (!next.get(home.id)!.includes(cell)) next.get(home.id)!.push(cell)
      if (!homes.length && !workerEveryone(sheet, cell)) fresh.push(cell)
    }
  }
  const result = edits.filter(edit => edit.kind !== kind)
  sheet.quotas.forEach((quota, at) => {
    if (quota.kind !== kind) return
    const id = quotaId(at), members = next.get(id)!, previous = edits.find(edit => edit.quota === at)
    if (sameSet(members, before.get(id)!)) { if (previous) result.push(previous); return }
    if (sameSet(members, quota.members)) return
    const shown = groups.find(group => group.id === id)
    result.push({ id, kind, quota: at, members, input: previous?.input ?? (shown ? numberOf(shown) : '') })
  })
  for (const edit of edits) if (edit.quota === null && edit.kind === kind && next.get(edit.id)!.length) result.push({ ...edit, members: next.get(edit.id)! })
  if (fresh.length) {
    fresh = [...fresh].sort((left, right) => left - right)
    result.push({ id: nextGroupId(edits), kind, quota: null, members: fresh, input: '' })
  }
  return result
}

/**
 * 워커가 다른 칸을 묶으려고 더한 '전체' 칸. 워커는 대상 구분이 없는 칸에 이름을 '전체'로, 신청 조건은 비워 두며 이 이름은 공고문 칸에서
 * 읽은 값이 아니다(시스템이 만든 '전체' 대상과 같은 기준). 다만 임대조건(금액)을 함께 읽은 칸은 공고문에서 읽은 대상으로 보아 빼지 않는다.
 */
const workerEveryone = (sheet: ExtractedSheet, cell: number) => addedEveryone(sheet.targets[sheet.cells[cell].target])
  && !sheet.leaseTerms.some(lease => lease.members.includes(cell))
/**
 * 묶음에서 빼 표와 저장에서 빠진 칸. 워커가 다른 칸을 묶으려고 더한 '전체' 칸(workerEveryone)을 운영자가 묶음에서 빼
 * 지금 어느 모집·예비 묶음에도 없는 칸이다. 묶음에 다시 넣으면 돌아온다.
 */
export function droppedCell(sheet: ExtractedSheet, regrouped: RegroupedQuota[] | undefined, cell: number): boolean {
  if (!regrouped?.length || !workerEveryone(sheet, cell)) return false
  return sheet.quotas.some(quota => quota.members.includes(cell))
    && !(['WINNER', 'RESERVE'] as const).some(kind => countGroups(sheet, regrouped, kind).some(group => group.members.includes(cell)))
}

/** 묶음의 수를 적는다. 건드린 적 없는 PDF 묶음이면 지금 멤버 그대로 건드린 묶음으로 적는다. */
export function setGroupInput(regrouped: RegroupedQuota[] | undefined, group: CountGroup, input: string): RegroupedQuota[] {
  const edits = regrouped ?? []
  if (group.edit) return edits.map(edit => edit === group.edit ? { ...edit, input } : edit)
  return [...edits, { id: group.id, kind: group.kind, quota: group.quota, members: [...group.members], input }]
}

/** 운영자가 건드린 묶음에 걸린 칸. 건드린 PDF 묶음의 원래 멤버와 지금 멤버, 새 묶음의 멤버다. */
export function regroupedCells(sheet: ExtractedSheet, regrouped: RegroupedQuota[] | undefined, kind: QuotaKind): Set<number> {
  return new Set((regrouped ?? []).filter(edit => edit.kind === kind).flatMap(edit => [...edit.members, ...edit.quota === null ? [] : sheet.quotas[edit.quota].members]))
}

/**
 * 이 칸만의 수를 건드린 묶음이 정하는지. 공고문에서 그 칸만의 수로 읽은 묶음을 건드렸거나, 건드린 묶음의 멤버가 이 칸 하나이거나,
 * 공고문에서 그 묶음에 없던 이 칸을 건드린 묶음에 넣었을 때다(묶음이 없던 칸에 적은 수가 그 묶음과 겹쳐 두 번 잡히지 않게).
 * 이때는 대상 칸의 수(대상만의 수)를 저장에 쓰지 않는다.
 */
export function ownCountRegrouped(sheet: ExtractedSheet, regrouped: RegroupedQuota[] | undefined, kind: QuotaKind, cell: number): boolean {
  const home = readOwnQuota(sheet, kind, cell)
  return (regrouped ?? []).some(edit => edit.kind === kind && (edit.quota !== null && edit.quota === home || edit.members.length === 1 && edit.members[0] === cell
    || edit.members.includes(cell) && (edit.quota === null || !sheet.quotas[edit.quota].members.includes(cell))))
}

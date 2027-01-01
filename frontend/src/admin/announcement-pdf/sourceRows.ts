import type { QuotaKind } from '../supply/supplySheet'
import { countGroups, groupsOf } from './countGroups'
import type { Extraction } from './extraction'
import { editCell, removedType, type Cell, type Review } from './review'
import { setOwnCount } from './supplyTableModel'

/**
 * 추출이 비워 둔 주택형 이름·전용면적·보증금·모집수를 근거로 남은 공고문 표 줄에서 찾는다. 표 머리글의 뜻을 몰라 비운 값이라도 줄 안에서
 * 스스로 맞는지 볼 수 있는 값만 쓴다: 주택형 이름은 전용면적의 정수부(49 ↔ 49.45㎡)이고, 보증금은 계약금과 잔금의 합이다.
 * 모집·예비 수는 같은 쪽의 다른 줄에서 보증금 바로 앞 칸이 읽은 수와 모두 같을 때만 그 칸에서 읽는다.
 */
export type SourceRow = { index: number; page: number; quote: string; name: string | null; exclusiveArea: number | null; deposit: { cell: number; value: string } | null; counts: { cell: number; kind: QuotaKind; value: string }[] }
type Line = { page: number; quote: string; tokens: string[] }

const decimal = /^\d{2,3}\.\d{1,4}$/, money = /^\d{1,3}(?:,\d{3})+$/
/** 24A·36C1 같은 주택형 기호. 이런 줄은 이름이 전용면적의 정수부가 아니다. */
const typeCode = /^\d{2,3}[A-Za-z][A-Za-z0-9-]*$/
const amount = (token: string) => Number(token.replaceAll(',', ''))
const near = (left: number, right: number) => Math.abs(left - right) < 0.006
const only = <T,>(values: T[]): T | null => new Set(values).size === 1 ? values[0] : null

/** 근거 인용은 표 줄의 칸을 탭으로 잇고, 병합된 다음 줄은 띄어쓰기로 이어 붙인다('122.80 주거약자\t4'). */
const tokensOf = (quote: string) => quote.split(/\t| (?=[^\s\t]+\t)/).map(token => token.trim())

/** 줄이 말하는 전용면적. 이어지는 면적 칸들의 첫 칸이고, 그 정수부가 앞쪽 주택형 칸에 있어야 하며, 읽은 전용·공용면적과 어긋나지 않아야 한다. */
function areaOf(tokens: string[], known: { exclusiveArea: number | null; commonArea: number | null }): string | null {
  if (tokens.some(token => typeCode.test(token))) return null
  const areas = tokens.flatMap((token, at) => decimal.test(token) && !decimal.test(tokens[at - 1] ?? '') && tokens.slice(0, at).includes(String(Math.trunc(Number(token)))) ? [at] : [])
  const area = only(areas.map(at => tokens[at]))
  if (area === null || known.exclusiveArea !== null && !near(Number(area), known.exclusiveArea)) return null
  return known.commonArea === null || areas.every(at => near(Number(tokens[at + 1]), known.commonArea!)) ? area : null
}
/** 바로 뒤 계약금·잔금의 합과 같은 금액 칸들 */
const depositsAt = (tokens: string[]) => tokens.flatMap((token, at) => {
  const parts = tokens.slice(at, at + 3)
  return parts.length === 3 && parts.every(part => money.test(part)) && amount(token) === amount(parts[1]) + amount(parts[2]) ? [at] : []
})
/** 줄이 말하는 보증금(표에 적힌 단위). 계약금·잔금의 합과 같은 금액이 하나뿐일 때만이다. */
const depositOf = (tokens: string[]) => only(depositsAt(tokens).map(at => amount(tokens[at])))
/** 보증금 바로 앞 칸의 수. 대상별 줄이 이어 붙어 보증금이 여러 번 나오면 어느 수인지 몰라 정하지 않는다. */
function countBefore(tokens: string[]): number | null {
  const at = depositsAt(tokens), token = tokens[at[0] - 1] ?? ''
  return at.length === 1 && /^\d{1,4}$/.test(token) ? Number(token) : null
}
/**
 * 같은 쪽 보증금들로 본 금액 단위. 백만 미만이 있고 모두 십만 이상이면 천원, 모두 천만 이상이면 원이다. 십만 미만이 섞이면 만원 표(12,000 =
 * 1억 2천만 원)일 수 있어 정하지 않는다.
 */
function unitOf(deposits: number[]): number | null {
  if (deposits.some(value => value < 1_000_000)) return deposits.every(value => value >= 100_000) ? 1000 : null
  return deposits.length && deposits.every(value => value >= 10_000_000) ? 1 : null
}
function linesOf(extraction: Extraction): Map<number, Line[]> {
  const lines = new Map<number, Line[]>()
  for (const { path, page, quote } of extraction.evidence) {
    const index = /^housingTypes\[(\d+)\]/.exec(path)?.[1]
    if (index !== undefined) lines.set(Number(index), [...lines.get(Number(index)) ?? [], { page, quote, tokens: tokensOf(quote) }])
  }
  return lines
}
/** 보증금 바로 앞 칸을 kind 수로 읽어도 되는 쪽. 그 수를 이미 읽은 주택형이 둘 이상이고 모두 그 칸과 같아야 한다. */
function countPages(review: Pick<Review, 'extraction' | 'rows'>, lines: Map<number, Line[]>, kind: QuotaKind): Set<number> {
  const quotas = review.extraction.sheet.quotas.filter(quota => quota.kind === kind && quota.members.length === 1)
  const matches = new Map<number, Map<number, boolean>>()
  review.rows.forEach((row, index) => {
    const read = row.targets.length === 1 ? quotas.find(quota => quota.members[0] === row.targets[0].cell) : undefined
    if (read) for (const line of lines.get(index) ?? []) {
      const count = countBefore(line.tokens)
      if (count === null) continue
      const page = matches.get(line.page) ?? new Map<number, boolean>()
      matches.set(line.page, page.set(index, (page.get(index) ?? true) && count === read.count))
    }
  })
  return new Set([...matches].flatMap(([page, same]) => same.size >= 2 && [...same.values()].every(Boolean) ? [page] : []))
}
/** 추출도 지금 공급정보도 값이 없고 운영자가 아직 적지 않은 칸 */
const blank = (cell: Cell | undefined) => cell !== undefined && cell.value === null && cell.before === null && !cell.edited && !cell.locked

export function sourceRows(review: Pick<Review, 'extraction' | 'rows' | 'removedTypes' | 'regrouped'>): SourceRow[] {
  const lines = linesOf(review.extraction), types = review.extraction.sheet.housingTypes
  const amounts = new Map<number, number[]>()
  for (const line of [...lines.values()].flat()) {
    const deposit = depositOf(line.tokens)
    if (deposit !== null) amounts.set(line.page, [...amounts.get(line.page) ?? [], deposit])
  }
  // 모집 수와 예비 수가 같은 줄뿐이면 그 칸이 어느 수인지 몰라 둘 다 채우지 않는다.
  const winnerPages = countPages(review, lines, 'WINNER'), reservePages = countPages(review, lines, 'RESERVE'), both = (page: number) => winnerPages.has(page) && reservePages.has(page)
  const kinds = ([['WINNER', 'winner', winnerPages], ['RESERVE', 'reserve', reservePages]] as const).map(([kind, field, pages]) => ({ kind, field, pages, groups: countGroups(review.extraction.sheet, review.regrouped, kind) }))
  return review.rows.flatMap((row, index): SourceRow[] => {
    const own = lines.get(index)
    if (!own || removedType(review, index)) return []
    const cell = (field: string) => row.cells.find(item => item.field === field)
    const area = only(own.map(line => areaOf(line.tokens, types[index])).filter(value => value !== null))
    // 공급대상이 여럿이면 줄의 금액과 수가 어느 대상 것인지 몰라 하나일 때만 채운다.
    const single = row.targets.length === 1 ? row.targets[0] : null, target = single && blank(single.cells.find(item => item.field === 'rentalDeposit')) ? single : null
    const deposits = own.flatMap(line => { const value = depositOf(line.tokens), unit = unitOf(amounts.get(line.page) ?? []); return value === null ? [] : [unit === null ? null : value * unit] })
    const deposit = target && only(deposits)
    // 다른 칸과 함께 뽑는 수가 이미 있으면 이 칸만의 수를 따로 적지 않는다.
    const counts = kinds.flatMap(({ kind, field, pages, groups }) => {
      const count = only(own.filter(line => pages.has(line.page) && !both(line.page)).map(line => countBefore(line.tokens)))
      return single && count !== null && blank(single.cells.find(item => item.field === field)) && groupsOf(groups, single.cell).own === null ? [{ cell: single.cell, kind, value: String(count) }] : []
    })
    const found: SourceRow = { index, page: own[0].page, quote: own[0].quote, name: area !== null && blank(cell('name')) ? String(Math.trunc(Number(area))) : null,
      exclusiveArea: area !== null && blank(cell('exclusiveArea')) ? Number(area) : null, deposit: deposit === null ? null : { cell: target!.cell, value: String(deposit) }, counts }
    return found.name === null && found.exclusiveArea === null && found.deposit === null && !counts.length ? [] : [found]
  })
}
/** 찾은 값을 빈 칸에 직접 입력한 값으로 적는다. 공급면적은 추출과 같이 전용 + 주거공용으로 채운다. */
export function fillSourceRows(review: Review, found: SourceRow[]): Review {
  const byRow = new Map(found.map(item => [item.index, item]))
  const filled = { ...review, rows: review.rows.map((row, index) => {
    const item = byRow.get(index)
    if (!item) return row
    const common = review.extraction.sheet.housingTypes[index].commonArea
    const values: Record<string, string | null> = { name: item.name, exclusiveArea: item.exclusiveArea === null ? null : String(item.exclusiveArea),
      supplyArea: item.exclusiveArea === null || common === null ? null : String(Number((item.exclusiveArea + common).toFixed(4))) }
    return { ...row, cells: row.cells.map(cell => values[cell.field] != null && blank(cell) ? editCell(cell, values[cell.field]!) : cell),
      targets: row.targets.map(target => target.cell !== item.deposit?.cell ? target
        : { ...target, cells: target.cells.map(cell => cell.field === 'rentalDeposit' && blank(cell) ? editCell(cell, item.deposit!.value) : cell) }) }
  }) }
  return found.flatMap(item => item.counts).reduce((next, count) => setOwnCount(next, count.cell, count.kind, count.value), filled)
}

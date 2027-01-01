import { withCommas } from '../shared/moneyText'
import type { ExtractedAnnouncement, HousingTypeValue, JsonObject, JsonUpdateInput, JsonWorkspace } from '../announcement-json/api'
import type { MatchingHousingType } from '../ingest/supplyMatchingApi'
import type { AnnouncementComplex, ComplexResolution, ComplexResolutions } from '../supply/supplyCorrectionApi'
import { cellsOf, housingTypeCount, leaseOf, ownCount, toSheetInput, type QuotaKind, type SheetCell, type SheetHousingType, type SheetLeaseTerms, type SheetTarget, type SupplySheet } from '../supply/supplySheet'
import { cellValues, leaseFields, newKey, setMembersCount, wholeTypeQuota, type LeaseField } from '../supply/sheetEdits'
import { withoutApplicant } from '../supply/applicationType'
import { evidenceFor, normalizePath, noteFor, receptionPlacesOf, type Evidence, type Extraction } from './extraction'
import { duplicateOf, normalizedMethod, samePlace } from './receptionPlaces'
import { namedHousingType, sameArea as sameAreaValue, sameAreaType, sameTypeName } from './areas'
import { groupsOfLabel, orderedGroups, type TargetGroup } from '../supply/targetGroups'
import { countGroups, droppedCell, groupCount, ownCountRegrouped, regroupedCells, type RegroupedQuota } from './countGroups'
import { addedEveryone, areaValue, canonicalTarget, EVERYONE, missingHousingType, originalDate, proposeSchedules, typeKey, type HousingCandidates, type ScheduleProposal } from './matching'
type Kind = 'text' | 'count' | 'area' | 'money' | 'date' | 'datetime' | 'month' | 'method' | 'scheduleType' | 'url' | 'housingType'
export type CellState = 'unresolved' | 'notApplicable' | 'invalid' | 'confirm' | 'same' | 'changed' | 'new'
export type ValueMode = 'keep' | 'extracted' | 'manual'
export type Cell = { path: string; field: string; label: string; kind: Kind; before: unknown; value: unknown; selected: boolean; edited: boolean; reviewed: boolean; mode: ValueMode; input?: string; manualInput?: string; extracted: { value: unknown; state: CellState; note: string }; locked: boolean; note: string; state: CellState; evidence: Evidence | null; /** 지금 값이 관리자가 고친 값 */ adminModified?: boolean; /** 다시 묻는 칸에 앞서 한 답과 그때 본 지금 값 */ answered?: { mode: ValueMode; before: unknown } }
type FieldSpec = [field: string, label: string, kind: Kind, target?: string]
/** 주택형(신청형) 칸. 검토 경로는 housingTypes[i].필드다. 모집수는 이 주택형 칸끼리만 쓰는 모집 묶음의 합이다. */
export const typeFields: FieldSpec[] = [['name', '주택형', 'text'], ['exclusiveArea', '전용면적 (㎡)', 'area'], ['supplyArea', '공급면적 (㎡)', 'area'], ['expectedMoveInMonth', '입주 예정월', 'month'], ['count', '모집수', 'count'], ['housingTypeId', '연결 주택타입', 'housingType']]
/** 주택형 × 공급대상 칸 하나의 값. 모집·예비는 그 대상만의 수다. 검토 경로는 housingTypes[i].cells[n].필드다(n은 PDF 칸 순번). */
export const cellFields: FieldSpec[] = [['winner', '모집', 'count'], ['reserve', '예비', 'count'], ['rentalDeposit', '보증금 (원)', 'money'], ['monthlyRent', '월 임대료 (원)', 'money'], ['convertedDeposit', '전환보증금 (원)', 'money']]
/** 공급대상 이름·신청 조건. 공급대상은 여러 주택형의 칸이 함께 가리키므로 공고 전체에서 한 번 고친다. 검토 경로는 targets[t].필드다. */
export const targetFields: FieldSpec[] = [['label', '공급대상', 'text'], ['applicationCondition', '신청 조건', 'text']]
export const scheduleFields: FieldSpec[] = [['scheduleType', '일정 유형', 'scheduleType'], ['name', '일정명', 'text'], ['startAt', '시작 일시', 'datetime'], ['endAt', '종료 일시', 'datetime']]
export const metadataFields: FieldSpec[] = [['postedDate', '공고일', 'date'], ['applicationStartDate', '접수 시작일', 'date'], ['applicationEndDate', '접수 종료일', 'date'], ['winnerAnnouncementDate', '당첨자 발표일', 'date']]
export const receptionFields: FieldSpec[] = [['name', '접수처명', 'text'], ['method', '접수 방식', 'method'], ['address', '접수처 주소', 'text'], ['contact', '연락처', 'text'], ['url', '접수처 URL', 'url'], ['guidance', '안내 문구', 'text']]
/**
 * 접수처 하나의 검토. 공고문에는 인터넷 접수와 현장 접수처 여러 곳이 함께 나온다. extracted는 PDF 접수처 순번(null이면 PDF에 없는 지금 접수처),
 * existing은 짝지은 지금 접수처 순번(null이면 PDF에서 새로 더하는 접수처)이다. include가 false면 저장할 때 이 접수처를 뺀다.
 */
/** duplicateOf는 PDF에 없는 지금 접수처가 다른 지금 접수처와 같은 곳일 때 그 접수처 순번이다(같은 곳 중복, 기본으로 뺀다). */
export type ReceptionReview = { extracted: number | null; existing: number | null; include: boolean; cells: Cell[]; duplicateOf?: number | null }
/** PDF 칸 하나(주택형 × 공급대상)의 검토. cell은 PDF 칸 순번, existing은 처음 짝지은 지금 공급표 칸 키다(없으면 새 칸). */
export type TargetReview = { cell: number; existing: string | null; cells: Cell[] }
/**
 * PDF 공급대상 하나의 이름·신청 조건 검토와 분류. target은 PDF 공급대상 순번이다. groups는 저장할 분류로, 짝지은 지금 대상에 분류가 있으면
 * 그 분류(관리자가 고친 값일 수 있다), 없으면 AI 워커가 표기에서 읽은 분류다. groupsEdited는 관리자가 이 화면에서 분류를 고쳤는지다.
 */
export type TargetLabelReview = { target: number; cells: Cell[]; groups: TargetGroup[]; groupsEdited?: boolean }
/** 칸 여럿이 함께 쓰는 PDF 수량 묶음(주택형 모집수 제외)의 검토. quota는 PDF 묶음 순번이다. */
export type SharedReview = { quota: number; cell: Cell }
/**
 * PDF 단지 이름 하나가 저장될 단지. 지금 공급표의 같은 단지 주택형, 이름이 같은 공고 단지, 서버 단지 찾기 결과 순서로 정하고,
 * 정하지 못하면 단지 정하기에서 고른다. chosen은 관리자가 단지 정하기에서 고른 단지, auto는 단지 찾기 규칙이 공고문 주소로 정한 단지다.
 */
export type ComplexReview = { announcementComplexId: number | null; complexName: string; housingComplexId: number | null; housingComplexName: string | null
  supplyPnu: string | null; category: SheetHousingType['category']; chosen?: boolean; auto?: boolean; chosenFrom?: number | null }
/**
 * PDF 주택형 하나의 검토. source는 PDF 주택형 순번이고 화면 순번과 같다. key는 저장할 주택형 키로, 지금 공급표의 같은 주택형이면
 * 그 키(row:{id}), 아니면 새 키(new:…)다. candidates는 저장할 단지의 주택타입이다.
 */
export type RowReview = { source: number; key: string; existing: SheetHousingType | null; candidates: MatchingHousingType[]; cells: Cell[]; targets: TargetReview[]
  /** 주택형 기본 임대조건으로 쓸 대상 순번(targets의 순번). null이면 지금 값 유지, 없으면 housingTypePrice가 정한 기본값 */
  priceTarget?: number | null }
export type ScheduleReview = { proposal: ScheduleProposal; include: boolean; reviewed: boolean; cells: Cell[] }
export type Review = { extraction: Extraction; rows: RowReview[]; labels: TargetLabelReview[]; shared: SharedReview[]; complexes: Record<string, ComplexReview>
  schedules: ScheduleReview[]; metadata: Cell[]; reception: ReceptionReview[]
  /** 서버 단지 찾기 결과(자동 공개와 같은 규칙). 찾지 못했으면 null, 결과가 없던 예전 임시저장본은 없다. */
  resolutions?: ComplexResolutions | null
  /** 이 PDF에 없는 단지마다(otherComplexes의 key) 저장할 때 지우는지. 고르지 않은 단지는 기본값을 따른다. */
  removeComplexes?: Record<string, boolean>
  /** 운영자가 표에서 다시 묶은 모집·예비 수(countGroups). 건드린 묶음은 멤버와 수를 이 기록대로 저장한다. */
  regrouped?: RegroupedQuota[]
  /** 운영자가 빼 둔 주택형 순번(PDF 주택형·직접 더한 주택형). 빼 둔 주택형은 표·확인·저장에 남지 않고, 짝인 지금 주택형은 저장할 때 지운다. */
  removedTypes?: number[]
  removedTargets?: number[]
  acknowledgedChecks?: string[]
  /** 이 PDF 단지에 있지만 PDF 공급표에는 없는 지금 주택형 중 그대로 둘 주택형 키. 고르지 않은 주택형은 저장할 때 지운다. */
  keepTypes?: string[]
  /** PDF에서 주택형을 하나도 읽지 못한 검토에서 지우기로 고른 지금 주택형 키. 이때는 고르지 않은 주택형을 그대로 둔다. */
  dropTypes?: string[] }
export const cellStates: Record<Cell['state'], string> = { confirm: '확인 필요', unresolved: '미확인 · 현재값 유지', notApplicable: '해당 없음', invalid: '형식 확인 필요', same: '같음', changed: '변경', new: '추가' }
/** 접수 방식·일정 유형의 화면 표기 */
export const choices = {
  method: [['ONLINE', '온라인'], ['VISIT', '방문'], ['MAIL', '우편'], ['ETC', '기타']],
  scheduleType: [['APPLICATION', '접수'], ['DOCUMENT_SUBMISSION', '서류 제출'], ['WINNER_ANNOUNCEMENT', '당첨자 발표'], ['CONTRACT', '계약'], ['MOVE_IN', '입주'], ['ETC', '기타']],
}
/** 일정 일시는 자정이면 날짜만, 시각이 있으면 시:분까지 보여 준다(2026-06-01T00:00:00 → 2026-06-01). */
export function shownDateTime(value: unknown) {
  const match = typeof value === 'string' ? /^(\d{4}-\d{2}-\d{2})T(\d{2}):(\d{2})(?::\d{2})?$/.exec(value) : null
  if (!match) return shown(value)
  return match[2] === '00' && match[3] === '00' ? match[1] : `${match[1]} ${match[2]}:${match[3]}`
}
export function shown(value: unknown) { return value === null || value === undefined || value === '' ? '미확인' : String(value) }
/** 금액은 세 자리마다 쉼표를 넣어 기존 값·PDF 값의 자릿수를 바로 대조하게 한다. 숫자가 아니면 그대로 보인다. */
export function shownMoney(value: unknown) {
  return withCommas(shown(value))
}

/** 저장된 일시는 초까지(10:00:00), PDF와 입력칸은 분까지(10:00) 적으므로 초를 붙여 같은 시각을 변경으로 보지 않는다. */
const fullDateTime = (value: string) => /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(value) ? `${value}:00` : value
function normalized(kind: Kind, value: unknown): unknown {
  if (value === null || value === undefined || value === '') return null
  if (kind === 'money' && typeof value === 'number' && Number.isSafeInteger(value)) return String(value)
  if (typeof value !== 'string') return value
  if (kind === 'month') {
    // 공고문은 입주 연월을 2020.10이나 일까지 적은 2020.10.19로 쓴다. 연월로 읽을 수 있으면 YYYY-MM으로 맞춘다.
    const month = /^(\d{4})\s*[.\-/년]\s*(\d{1,2})(?:\s*[.\-/월].*)?$/.exec(value.trim())
    if (month && Number(month[2]) >= 1 && Number(month[2]) <= 12) return `${month[1]}-${month[2].padStart(2, '0')}`
  }
  return kind === 'datetime' ? fullDateTime(value.trim()) : value.trim()
}
export function validCellValue(kind: Kind, value: unknown): boolean {
  if (kind === 'housingType' && value === null) return true
  if (value === null || value === undefined || value === '') return false
  if (kind === 'count') return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 && value <= 2147483647
  if (kind === 'housingType') return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 && value <= 2147483647
  if (kind === 'area') return areaValue(value)
  if (kind === 'money') return typeof value === 'string' && /^\d{1,18}$/.test(value)
  if (typeof value !== 'string' || !value.trim() || value.length > 255) return false
  if (kind === 'date' || kind === 'datetime') {
    const format = kind === 'date' ? /^\d{4}-\d{2}-\d{2}$/ : /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?$/
    const date = value.slice(0, 10)
    return format.test(value) && Number.isFinite(Date.parse(value)) && new Date(date).toISOString().slice(0, 10) === date
      && (kind !== 'datetime' || Number(value.slice(11, 13)) < 24 && Number(value.slice(14, 16)) < 60 && Number(value.slice(17, 19) || '0') < 60)
  }
  if (kind === 'month') return /^\d{4}-(0[1-9]|1[0-2])$/.test(value)
  if (kind === 'method') return ['ONLINE', 'VISIT', 'MAIL', 'ETC'].includes(value)
  if (kind === 'scheduleType') return ['APPLICATION', 'DOCUMENT_SUBMISSION', 'WINNER_ANNOUNCEMENT', 'CONTRACT', 'MOVE_IN', 'ETC'].includes(value)
  // 서버 검증(^https?://[^\s]+$)과 같이 소문자 http(s)://로 시작하고 공백이 없어야 한다.
  if (kind === 'url') { try { return /^https?:\/\/\S+$/.test(value) && Boolean(new URL(value)) } catch { return false } }
  return true
}
const compact = (text: string) => text.replace(/\s+/g, '')
// 공급대상 괄호는 병합 셀이라 표 한 줄 인용에 없을 수 있어, 괄호 앞 표기(39(창업인) → 39, 24A)만 대조한다.
const typeCore = (name: string) => compact(name).replace(/\(.*$/, '')
const numberKey = (value: unknown) => typeof value === 'string' ? value.trim().replace(/\d+(?:\.\d+)?/g, number => String(Number(number))) : null
/**
 * 칸 검토를 만든다. lookup은 칸의 미확인·해당 없음·근거를 찾을 공급표 경로(앞이 우선)다. 공급표 경로(quotas[2].count, cells[3].reserve)는
 * 칸 하나를 여러 곳에서 보이는 검토 경로와 달라 따로 받는다. 없으면 검토 경로로 찾는다. evidenceFallback은 그 경로에 근거가 없을 때
 * 근거만 대신 찾을 경로다(미확인·해당 없음은 찾지 않는다).
 */
function cells(extraction: Extraction, prefix: string, specs: FieldSpec[], source: JsonObject, before: JsonObject = {},
  { lookup, evidenceFallback }: { lookup?: (field: string, path: string) => string[]; evidenceFallback?: (field: string) => string[] } = {}): Cell[] {
  return specs.map(([field, label, kind, target = field]) => {
    const path = `${prefix}.${field}`, value = normalized(kind, source[field]), previous = normalized(kind, before[target])
    const paths = lookup ? lookup(field, path) : [path]
    const first = <T,>(find: (at: string) => T | null) => paths.reduce<T | null>((found, at) => found ?? find(at), null)
    const unused = first(at => noteFor(extraction.notApplicable, at))
    const evidence = first(at => evidenceFor(extraction.evidence, at))
      ?? (evidenceFallback?.(field) ?? []).reduce<Evidence | null>((found, at) => found ?? evidenceFor(extraction.evidence, at), null)
    // 미확인으로 적혔어도 근거와 올바른 값이 있으면(목록 모집수와 다름 같은 참고) 막지 않고 확인 후 고르게 한다. 안내는 칸 옆에 남긴다.
    const unresolvedNote = first(at => noteFor(extraction.unresolved, at))
    const informational = unresolvedNote && evidence !== null && value !== null && validCellValue(kind, value) ? unresolvedNote : null
    const missing = informational ? null : unresolvedNote
    const typeName = field === 'name' && prefix.startsWith('housingTypes[')
    const areaOnly = typeName && areaOnlyTypeName(value)
    // 주택형 표기는 숫자 앞뒤의 0만 다르면(074.9900A ↔ 74.9900A) 같은 표기로 보고 기존 표기를 유지한다.
    const sameValue = JSON.stringify(value) === JSON.stringify(previous) || typeName && numberKey(value) === numberKey(previous)
    let state: Cell['state'] = unused || kind === 'housingType' && value === null ? 'notApplicable' : missing || value === null ? 'unresolved' : !validCellValue(kind, value) ? 'invalid' : sameValue ? 'same' : previous === null ? 'new' : 'changed'
    const moreDetailed = typeof previous === 'string' && typeof value === 'string' && previous.length > value.length && previous.includes(value) && prefix.startsWith('receptionPlaces[')
    const foreign = kind === 'text' ? foreignCharacters(value) : ''
    // 모델이 PDF 공급 표 대신 LH 주택형 이름(24 → 24A)을 쓰기도 한다. 주택형 자기 근거 인용에 없는 표기는 사람이 대조한다.
    // 여러 주택형을 함께 적은 표기(26A·26B)는 표기마다 대조한다.
    const quotes = extraction.evidence.filter(item => item.path === prefix || item.path.startsWith(`${prefix}.`)).map(item => compact(item.quote))
    const unquoted = typeName && typeof value === 'string' && evidence !== null && [prefix, path].includes(evidence.path)
      && !value.split('·').every(part => quotes.some(quote => quote.includes(typeCore(part))))
    // 면적만 적힌 표기(26.34)는 공고문이 그렇게 적었는지, 모델이 면적을 형명 자리에 넣었는지 사람이 대조해 고른다.
    if (['changed', 'new'].includes(state) && (!evidence || foreign || unquoted || informational || areaOnly)) state = 'confirm'
    // 추출이 읽지 못했다고 알린 모집수·전용면적은 비워 둔 채 지나가도 알 수 없어 확인할 칸으로 묻는다. 빈 금액은 저장 전에 따로 알린다(missingSupply).
    if (state === 'unresolved' && missing && askedWhenUnread.has(field)) state = 'confirm'
    const note = (kind === 'housingType' && value === null ? previous === null ? autoTypeNote : keepTypeNote : undefined) ?? (informational ? `참고: ${informational.reason}` : undefined) ?? unused?.reason ?? (areaOnly && state === 'confirm' ? areaOnlyNote : undefined)
      ?? (foreign && ['confirm'].includes(state) ? `한자·외국 문자(${foreign})가 섞여 있습니다. 원문과 대조해 직접 수정하세요.` : undefined) ?? missing?.reason ?? (value === null && state === 'unresolved' && previous === null && blankFields.has(field) ? absentNote : moreDetailed ? '현재값이 더 자세합니다.' : !evidence ? '이 항목의 PDF 근거를 직접 확인하세요.' : unquoted && state === 'confirm' ? `PDF 발췌문에 ‘${String(value)}’ 표기가 없습니다. 공급표와 비교해 이름을 선택하세요.` : '')
    // 지금 값이 PDF 값을 그대로 담고 더 자세하면 두 값이 맞는 것이라 묻지 않고 지금 값을 둔다. PDF 값을 고르면 바뀐 값이 된다(chooseCellValue).
    if (moreDetailed && state === 'changed') state = 'same'
    const selected = state === 'changed' || state === 'new'
    return { path, field, label, kind, before: previous, value, selected, edited: false, reviewed: false, mode: selected ? 'extracted' : 'keep', extracted: { value, state, note }, locked: false, note, state, evidence }
  })
}
/** PDF 추출값을 고를 수 없는 까닭. 해당 없음, 공고문에서 찾지 못해 비워 두는 값, 고를 수 있는 값은 빈 문자열이다. */
export function extractedBlockReason(cell: Cell) {
  if (cell.locked || cell.kind === 'housingType') return ''
  if (cell.extracted.state === 'invalid') return '형식이 올바르지 않습니다. 원문과 대조해 직접 입력하세요.'
  // 읽지 못해 확인할 칸으로 묻는 빈 값(askedWhenUnread)은 상태가 확인 필요다.
  const unread = cell.extracted.state === 'unresolved' || cell.extracted.state === 'confirm' && cell.extracted.value == null
  if (!unread || cell.extracted.note === absentNote) return ''
  return cell.extracted.value == null ? 'PDF에서 값을 읽지 못했습니다.' : '근거 인용이 없어 원문 위치를 확인할 수 없습니다.'
}
export function editCell(cell: Cell, input: string): Cell {
  const value = input === '' ? null : cell.kind === 'area' || cell.kind === 'count' || cell.kind === 'housingType' ? Number(input) : cell.kind === 'datetime' ? fullDateTime(input) : input
  const state = value === null && cell.kind !== 'housingType' ? 'unresolved' : !validCellValue(cell.kind, value) ? 'invalid' : JSON.stringify(value) === JSON.stringify(cell.before) ? 'same' : cell.before === null ? 'new' : 'changed'
  // 신청 조건은 없는 대상이 많아 지운 칸도 고친 값이다.
  if (cell.field === 'applicationCondition' && !input.trim()) return { ...cell, input, manualInput: input, value: '', state: cell.before ? 'changed' : 'same', mode: 'manual', selected: Boolean(cell.before), edited: true, reviewed: true, note: '' }
  return { ...cell, input, manualInput: input, value, state, mode: 'manual', selected: state === 'changed' || state === 'new', edited: true, reviewed: true, note: '' }
}
export function chooseCellValue(cell: Cell, mode: ValueMode): Cell {
  if (cell.locked) return cell
  if (mode === 'keep') return { ...cell, ...cell.extracted, mode, selected: false, edited: false, reviewed: true, input: undefined }
  if (mode === 'manual') return editCell(cell, cell.manualInput ?? String(cell.value ?? ''))
  const original = cell.extracted
  const state = original.state === 'same' && JSON.stringify(original.value) !== JSON.stringify(cell.before) ? 'changed' : original.state
  return { ...cell, ...original, state, mode, input: undefined, edited: false, reviewed: true, selected: validCellValue(cell.kind, original.value) && !['unresolved', 'notApplicable', 'invalid'].includes(original.state) }
}
/**
 * 관리자가 고른 칸만 그 선택을 이어받는다. 손대지 않은 칸은 이전 기본값을 입히지 않고 지금 규칙의 기본값을 쓴다.
 * 답한 뒤에 지금 값이 달라졌으면(단지를 연결해 저장된 값이 나타났거나 다른 관리자가 고쳤으면) 그 값을 보고 한 답이 아니다. 비워 두기로 했거나 관리자가
 * 고친 값과 다르면 지금 값을 둔 채 다시 묻는다.
 */
export function preserveCellChoice(fresh: Cell, previous?: Cell): Cell {
  const answer = previous?.reviewed ? { mode: previous.mode, before: previous.before } : previous?.answered
  if (!previous || !answer) return fresh
  const updated = chooseCellValue({ ...fresh, manualInput: previous.manualInput }, answer.mode)
  const same = (one: unknown, other: unknown) => JSON.stringify(one ?? '') === JSON.stringify(other ?? '')
  const unseen = !fresh.locked && fresh.state !== 'notApplicable' && !same(fresh.before, null) && !same(fresh.before, answer.before)
  if (unseen && (answer.mode === 'keep' ? same(answer.before, null) && fresh.state !== 'same' : fresh.adminModified && !same(updated.value, fresh.before))) {
    return { ...askAgain(fresh, unseenNote), manualInput: previous.manualInput, answered: answer }
  }
  return { ...updated, reviewed: true, selected: !fresh.locked && updated.selected }
}
/** 연결 주택타입 칸이 비어 있을 때. */
const keepTypeNote = '지금 연결한 주택타입을 유지합니다. 다른 주택타입에 연결할 때만 직접 고르세요.'
const autoTypeNote = '저장하면 같은 단지에서 이름이 같은 주택타입에 연결하고, 없으면 PDF 주택타입·면적으로 새로 만듭니다. 다른 주택타입에 연결할 때만 직접 고르세요.'
const unseenNote = '앞서 고른 답과 지금 저장된 값이 달라 지금 값을 두었습니다. 맞는 값을 고르세요.'
const protectedNote = '관리자가 직접 고친 값입니다. 기본은 지금 값을 유지합니다. 공고문 값이 맞으면 PDF 값을 고르세요.'
const noConditionNote = '공고문에 이 대상의 신청 조건이 없습니다.'
/** 공고문에 없을 수 있고 비워도 저장되는 칸. 추출이 읽다 실패했다고 알리지 않았고 지금 값도 없으면 비워 둔 채 저장한다고 알린다. */
const blankFields = new Set(['convertedDeposit', 'expectedMoveInMonth'])
/** 추출이 읽지 못했으면 운영자가 값을 적거나 비워 두기로 정해야 하는 항목 */
const askedWhenUnread = new Set(['winner', 'exclusiveArea'])
const absentNote = '공고문에서 찾지 못한 값입니다. 공고문에 없는 항목이면 비워 두면 됩니다.'
export const areaOnlyNote = '면적만 적힌 표기입니다. 공고문의 주택형 표기가 이 값이면 PDF 추출값을, 다르면 직접 입력을 고르세요.'
const addedEveryoneNote = '대상 구분이 없는 칸을 묶는 대상이라 공고문 근거가 없습니다.'
const acrossTypesNote = '다른 주택형과 함께 모집하는 수라 주택형 모집수는 따로 두지 않습니다. 함께 쓰는 수에서 확인하세요.'
const singleTargetNote = '주택형 모집수는 표의 대상별 모집 칸에서 적습니다. 표의 모집 칸에서 확인하세요.'
/** 공고문에 없는 값. 저장하면 공고문을 따라 그 값을 두지 않는다(직접 입력하면 그 값). */
function notApplicable(cell: Cell, note: string): Cell {
  return { ...cell, state: 'notApplicable', selected: false, mode: 'keep', note, extracted: { ...cell.extracted, state: 'notApplicable', note } }
}

/** PDF 공급표의 키. 화면 안에서만 쓰고 저장할 때 지금 공급표 키나 새 키로 바꾼다. */
const pdfKey = { type: (at: number) => `pdf:t${at}`, target: (at: number) => `pdf:g${at}`, cell: (at: number) => `pdf:c${at}`, quota: (at: number) => `pdf:q${at}`, lease: (at: number) => `pdf:l${at}` }
const pdfIndex = (key: string) => Number(key.slice(5))
const pdfSheets = new WeakMap<Extraction['sheet'], SupplySheet>()
/**
 * 추출 공급표를 공급표 모양으로 바꿔 공급표 계산(주택형 모집수·함께 쓰는 수·임대조건)을 그대로 쓴다. 단지가 백 곳이 넘는 공고에서 칸마다
 * 다시 만들면 화면이 멈추므로, 추출 공급표가 같으면(고칠 때마다 새 객체다) 한 번 만든 것을 함께 쓴다. 돌려받은 표는 고치지 않는다.
 */
export function pdfSheet(extraction: Pick<Extraction, 'sheet'>): SupplySheet {
  const made = pdfSheets.get(extraction.sheet) ?? toPdfSheet(extraction.sheet)
  pdfSheets.set(extraction.sheet, made)
  return made
}
function toPdfSheet({ housingTypes, targets, cells, quotas, leaseTerms }: Extraction['sheet']): SupplySheet {
  return {
    housingTypes: housingTypes.map((type, at) => ({ key: pdfKey.type(at), id: null, announcementComplexId: null, complexName: type.complexName ?? '', housingComplexId: null, housingComplexName: null,
      housingTypeId: null, newHousingType: null, name: type.name ?? '', exclusiveArea: type.exclusiveArea, supplyArea: type.supplyArea, expectedMoveInMonth: type.expectedMoveInMonth,
      supplyPnu: null, category: null, displayOrder: at, adminModified: false })),
    targets: targets.map((target, at) => ({ key: pdfKey.target(at), id: null, label: target.label, applicationCondition: target.applicationCondition, groups: target.groups, displayOrder: at })),
    cells: cells.map((cell, at) => ({ key: pdfKey.cell(at), id: null, housingType: pdfKey.type(cell.housingType), target: pdfKey.target(cell.target), displayOrder: at })),
    quotas: quotas.map((quota, at) => ({ key: pdfKey.quota(at), id: null, kind: quota.kind, count: quota.count, members: quota.members.map(pdfKey.cell), adminModified: false })),
    leaseTerms: leaseTerms.map((lease, at) => ({ key: pdfKey.lease(at), id: null, rentalDeposit: lease.rentalDeposit, monthlyRent: lease.monthlyRent, convertedDeposit: lease.convertedDeposit,
      members: lease.members.map(pdfKey.cell), adminModified: false })),
  }
}

const sameMembers = (left: string[], right: string[]) => left.length === right.length && left.every(key => right.includes(key))
const targetKeyOf = (label: string, condition: string) => `${canonicalTarget(label).normalize('NFKC').replace(/\s+/g, '').toLowerCase()}|${condition.normalize('NFKC').replace(/\s+/g, '')}`
/** 같은 공급대상인지. 소득 유무 표기(소득無·소득(×))와 띄어쓰기만 다르면 같다. */
function sameTarget(left: Pick<SheetTarget, 'label' | 'applicationCondition'>, right: Pick<SheetTarget, 'label' | 'applicationCondition'>) {
  return Boolean(left.label.trim()) && targetKeyOf(left.label, left.applicationCondition) === targetKeyOf(right.label, right.applicationCondition)
}
type TargetName = Pick<SheetTarget, 'label' | 'applicationCondition'>
/**
 * 지금 공급표에서 이 PDF 대상과 짝지을 대상. 같은 대상이 먼저다. 없으면 워커가 더한 '전체'는 신청 조건과 상관없이 지금 '전체'와 짝짓되,
 * 다른 PDF 대상과 같은 지금 대상은 그 대상의 짝이라 고르지 않는다. LH 원천은 같은 '전체' 대상을 신청 조건 '공고문 참조'로 둔다.
 * 대상 이름 검토와 칸 짝짓기가 이 하나로 짝을 정해야 화면이 보인 기존 칸과 저장된 칸이 같다.
 */
function pairedTarget<T extends TargetName>(saved: T[], target: TargetName, pdfTargets: TargetName[]) {
  return saved.find(item => sameTarget(item, target))
    ?? (addedEveryone(target) ? saved.find(item => canonicalTarget(item.label) === EVERYONE && !pdfTargets.some(other => sameTarget(item, other))) : undefined)
    ?? onlyNamed(saved, target, pdfTargets)
}
/** 이름이 같은 대상이 양쪽에 하나씩이면 그 대상. 신청 조건은 추출마다 문구가 조금씩 달라, 다르다고 짝짓지 않으면 관리자가 고친 수를 묻지 않고 새 대상으로 덮는다. */
function onlyNamed<T extends TargetName>(saved: T[], target: TargetName, pdfTargets: TargetName[]) {
  const named = <N extends TargetName>(targets: N[]) => targets.filter(item => item.label.trim() && targetKeyOf(item.label, '') === targetKeyOf(target.label, ''))
  const same = named(saved)
  return same.length === 1 && named(pdfTargets).length === 1 ? same[0] : undefined
}
/** 지금 공급표의 이 주택형 칸 중 공급대상이 짝인 칸 */
function sameTargetCell(sheet: SupplySheet, housingTypeKey: string, target: TargetName, pdfTargets: TargetName[]) {
  const paired = pairedTarget(sheet.targets, target, pdfTargets)
  return paired ? cellsOf(sheet, housingTypeKey).find(cell => cell.target === paired.key) ?? null : null
}
/** 단지 묶음 키. 공급 표에 단지 이름이 없는 주택형은 이름 없는 묶음('')이다. */
export const complexKey = (name: string | null | undefined) => name?.trim() ?? ''
const complexLabel = (key: string) => key || '단지 이름 없음'

/** 공급표 단지명(묶음 키)의 서버 단지 찾기 결과 */
export function resolutionOf(review: Pick<Review, 'resolutions'>, key: string): ComplexResolution | undefined {
  return review.resolutions?.complexes.find(item => complexKey(item.sheetName) === key)
}
/** 저장할 공고 단지 이름. 공급표 단지명이고, 비었으면 단지 찾기가 짝지은 공고문 개요 이름이다. */
const savedComplexName = (key: string, resolved: ComplexResolution | undefined) => key || resolved?.name?.trim() || ''
/**
 * PDF 단지가 가리키는 정본 공고 단지. 저장할 공고 단지 이름이 글자 그대로 같은 공고 단지이고, 이름을 모르면 공고 단지가 하나일 때 그 단지다.
 * 이름이 비슷하다고 다른 공고 단지에 붙이지 않는다(단지는 서버 단지 찾기가 공고문 주소로 찾는다).
 */
function announcementComplexOf(workspace: JsonWorkspace, key: string, resolved: ComplexResolution | undefined): AnnouncementComplex | undefined {
  const complexes = workspace.supply.announcementComplexes, name = savedComplexName(key, resolved)
  if (!name) return complexes.length === 1 ? complexes[0] : undefined
  return complexes.find(complex => complex.name.trim() === name)
}
/**
 * PDF 주택형마다 지금 공급표의 같은 주택형. 같은 단지(이름이 같은 공고 단지, 같은 단지명, 단지 찾기가 정한 단지에 연결된 주택형)이고
 * 이름이 같은 주택형이며, 한 주택형은 한 번만 짝짓는다. 짝이 없는 PDF 주택형은 새로 더하고, 짝이 없는 지금 주택형은 저장하면 지운다(removedHousingTypes).
 */
/**
 * paired는 운영자가 직접 이은 주택형 순번과 지금 주택형 키다. 이름이 달라도 이은 짝을 이름 비교보다 먼저 쓴다.
 * 키가 null이면 이미 짝이 없다고 정한 줄이라 다시 찾지 않는다(줄을 더할 때 앞줄이 새 줄의 짝을 가져가지 않게).
 * chosen은 운영자가 단지 주택타입을 골라 더한 주택형 순번과 그 주택타입 ID다. 단지에 이름이 같은 주택타입이 여럿이면(55.81㎡·55.96㎡ 두 '55')
 * 이름만 같은 다른 집의 모집 수·금액을 가져오게 되므로, 다른 주택타입에 이어진 지금 주택형과는 짝짓지 않는다.
 * decided는 관리자가 정한 PDF 단지 이름과 그 단지 ID다. 단지 찾기가 정한 단지보다 먼저 쓴다.
 */
function matchExisting(extraction: Extraction, workspace: JsonWorkspace, resolutions: ComplexResolutions | null | undefined, paired: Map<number, string | null> = new Map(), chosen: Map<number, number> = new Map(), decided: Map<string, number> = new Map()): (SheetHousingType | null)[] {
  const used = new Set([...paired.values()]), existing = [...workspace.supply.sheet.housingTypes].sort((left, right) => left.displayOrder - right.displayOrder)
  const sameName = (index: number) => {
    const type = extraction.sheet.housingTypes[index]
    if (!type.name) return []
    const key = complexKey(type.complexName), resolved = resolutionOf({ resolutions }, key), complex = announcementComplexOf(workspace, key, resolved)
    const linkedId = decided.get(key) ?? (resolved?.outcome === 'LINKED' ? resolved.housingComplexId : null), typeId = chosen.get(index)
    const inComplex = (item: SheetHousingType) => !key || (complex !== undefined && item.announcementComplexId === complex.id) || complexKey(item.complexName) === key
      || (linkedId !== null && item.housingComplexId === linkedId)
    const named = (item: SheetHousingType) => typeKey(item.name) === typeKey(type.name) || sameTypeName(item.name, type.name, item.exclusiveArea, type.exclusiveArea)
    const sameHouse = (item: SheetHousingType) => typeId === undefined || (item.housingTypeId === null
      ? item.exclusiveArea === null || type.exclusiveArea === null || sameAreaValue(item.exclusiveArea, type.exclusiveArea) : item.housingTypeId === typeId)
    return existing.filter(item => inComplex(item) && named(item) && sameHouse(item))
  }
  const result = extraction.sheet.housingTypes.map((_, index) => existing.find(item => item.key === paired.get(index)) ?? null)
  // 면적까지 같은 짝을 모두 정한 뒤에 이름만 같은 짝을 정한다. 앞줄이 뒷줄의 지금 주택형을 이름만 보고 먼저 가져가지 않게 한다.
  for (const sameArea of [true, false]) {
    result.forEach((found, index) => {
      if (found || paired.get(index) === null) return
      const match = sameName(index).find(item => !used.has(item.key) && (!sameArea || sameAreaValue(item.exclusiveArea, extraction.sheet.housingTypes[index].exclusiveArea)))
      if (match) { used.add(match.key); result[index] = match }
    })
  }
  return result
}
const complexOfType = (type: SheetHousingType): ComplexReview => ({ announcementComplexId: type.announcementComplexId, complexName: type.complexName, housingComplexId: type.housingComplexId,
  housingComplexName: type.housingComplexName, supplyPnu: type.supplyPnu, category: type.category })
/**
 * PDF 단지 이름마다 저장할 단지. 단지에 연결된 같은 주택형이 있으면 그 단지, 없으면 연결된 같은 이름의 공고 단지, 그것도 없으면
 * 서버 단지 찾기가 정한 단지(LINKED)이고, 모두 아니면 정하지 않은 단지다. 단지 찾기의 소재지·공급 구분은 자동 공개처럼 비워 둔다.
 */
function complexReviews(extraction: Extraction, workspace: JsonWorkspace, existing: (SheetHousingType | null)[], resolutions: ComplexResolutions | null | undefined): Record<string, ComplexReview> {
  const result: Record<string, ComplexReview> = {}
  for (const key of new Set(extraction.sheet.housingTypes.map(type => complexKey(type.complexName)))) {
    const indexes = extraction.sheet.housingTypes.flatMap((type, at) => complexKey(type.complexName) === key ? [at] : [])
    const linked = indexes.map(at => existing[at]).find(type => type?.housingComplexId != null)
    const resolved = resolutionOf({ resolutions }, key), complex = announcementComplexOf(workspace, key, resolved)
    const base = { announcementComplexId: complex?.id ?? null, complexName: complex?.name ?? savedComplexName(key, resolved), supplyPnu: null, category: null }
    result[key] = linked ? complexOfType(linked)
      : complex?.housingComplexId != null ? { ...base, housingComplexId: complex.housingComplexId, housingComplexName: complex.housingComplexName }
      : resolved?.outcome === 'LINKED' ? { ...base, housingComplexId: resolved.housingComplexId, housingComplexName: resolved.housingComplexName, auto: true }
      : { ...base, housingComplexId: null, housingComplexName: null }
  }
  return result
}
/**
 * 서버 단지 찾기가 공고문 주소로 정한 단지(LINKED)와 다른 단지에 저장될 PDF 단지의 경고. 지금 공급표·공고 단지의 연결은 기관 API 정제에서
 * 온 것이라 틀렸을 수 있어 알리되, 이미 저장된 주택형을 다른 단지로 옮기지는 않는다. 관리자가 이 화면에서 고른 단지는 알리지 않는다.
 */
export function complexLinkWarnings(review: Pick<Review, 'extraction' | 'complexes' | 'rows' | 'resolutions'>): string[] {
  return (review.resolutions?.complexes ?? []).flatMap(resolution => {
    if (resolution.outcome !== 'LINKED') return []
    const key = complexKey(resolution.sheetName)
    const others = review.extraction.sheet.housingTypes.flatMap((type, index) => complexKey(type.complexName) === key ? [complexFor(review, index)] : [])
      .filter(complex => !complex.chosen && complex.housingComplexId != null && complex.housingComplexId !== resolution.housingComplexId)
    const names = [...new Set(others.map(complex => `'${complex.housingComplexName ?? `단지 ${complex.housingComplexId}`}'`))]
    return names.length ? [`${complexLabel(key)}: 공고문 주소로 찾은 단지는 '${resolution.housingComplexName}'인데 지금 연결은 ${names.join(', ')}입니다. 연결이 맞는지 확인하세요.`] : []
  })
}
/**
 * 이 주택형이 저장될 단지. 관리자가 직접 바꾸기 전까지 기존 공급표의 연결을 우선한다.
 * 단지 없는 지금 주택형은 정한 단지를 연결하되 공고 단지·소재지는 지금 값을 지킨다.
 */
export function complexFor(review: Pick<Review, 'extraction' | 'complexes' | 'rows'>, index: number): ComplexReview {
  const existing = review.rows[index]?.existing
  const decided = review.complexes[complexKey(review.extraction.sheet.housingTypes[index]?.complexName)]
  if (existing?.housingComplexId != null) {
    if (!decided?.chosen || existing.housingComplexId === decided.housingComplexId) return complexOfType(existing)
    // 공고 안의 행과 공고 단지 식별자는 그대로 두고 연결 대상만 바꾼다.
    return { ...decided, announcementComplexId: existing.announcementComplexId, complexName: existing.complexName, category: existing.category }
  }
  if (!existing) return decided
  return { ...decided, announcementComplexId: existing.announcementComplexId ?? decided.announcementComplexId, complexName: existing.complexName || decided.complexName,
    supplyPnu: existing.supplyPnu ?? decided.supplyPnu, category: existing.category ?? decided.category }
}
/** 단지를 아직 정하지 않은 주택형인지. 단지를 정해야 저장할 수 있다. */
export function needsComplex(review: Pick<Review, 'extraction' | 'complexes' | 'rows'>, index: number) { return complexFor(review, index).housingComplexId === null }

/** 관리자가 고친 값(보호 값)과 PDF 값이 다르면 확인 필요로 두고 기본은 지금 값을 유지한다. */
function protect(cell: Cell, modified: boolean): Cell {
  if (!modified || cell.kind === 'housingType' || cell.before === null) return cell
  const marked = { ...cell, adminModified: true }
  return ['changed', 'confirm'].includes(cell.state) ? askAgain(marked, protectedNote) : marked
}
/** 지금 값을 둔 채 확인 필요로 묻는 칸 */
function askAgain(cell: Cell, note: string): Cell {
  return { ...cell, state: 'confirm', selected: false, mode: 'keep', note, extracted: { ...cell.extracted, state: 'confirm', note } }
}
/** 칸 하나만 멤버인 묶음(그 대상만의 수) */
const ownQuota = (sheet: SupplySheet, cellKey: string, kind: QuotaKind) => sheet.quotas.find(quota => quota.kind === kind && quota.members.length === 1 && quota.members[0] === cellKey)
const countKind = (field: string): QuotaKind | null => field === 'winner' ? 'WINNER' : field === 'reserve' ? 'RESERVE' : null

function rowReview(extraction: Extraction, index: number, workspace: JsonWorkspace, existing: SheetHousingType | null, candidates: MatchingHousingType[]): RowReview {
  const sheet = workspace.supply.sheet, pdf = pdfSheet(extraction), source = extraction.sheet.housingTypes[index], typeKey = pdfKey.type(index), prefix = `housingTypes[${index}]`
  const whole = wholeTypeQuota(pdf, typeKey), existingWhole = existing ? wholeTypeQuota(sheet, existing.key) : null
  const typeCells = cellsOf(pdf, typeKey).map(cell => cell.key)
  const acrossTypes = pdf.quotas.some(quota => quota.kind === 'WINNER' && quota.members.some(member => typeCells.includes(member)) && quota.members.some(member => !typeCells.includes(member)))
  // 공급대상이 하나면 주택형 모집수와 그 대상만의 수가 같은 묶음이다. 같은 수를 두 곳에서 묻지 않고 표의 대상 칸 하나로 묻고 저장한다.
  // 직접 더한 주택형은 공급대상이 여럿이어도 모집수를 표의 대상별 모집 칸에서 받는다.
  const singleTarget = countFollowsTarget({ extraction }, index) || manualType(extraction, index)
  const values: JsonObject = { name: source.name, exclusiveArea: source.exclusiveArea, supplyArea: source.supplyArea, expectedMoveInMonth: source.expectedMoveInMonth, count: housingTypeCount(pdf, typeKey), housingTypeId: null }
  const before: JsonObject = existing ? { name: existing.name, exclusiveArea: existing.exclusiveArea, supplyArea: existing.supplyArea, expectedMoveInMonth: existing.expectedMoveInMonth,
    count: housingTypeCount(sheet, existing.key), housingTypeId: existing.housingTypeId } : {}
  const typeValues = cells(extraction, prefix, typeFields, values, before, {
    lookup: (field, path) => field === 'count' && whole ? [`quotas[${pdfIndex(whole.key)}].count`, path] : [path] })
    .map(cell => cell.field === 'count' && cell.value === null && acrossTypes ? notApplicable(cell, acrossTypesNote)
      : cell.field === 'count' && singleTarget ? notApplicable(cell, singleTargetNote)
      : protect(cell, cell.field === 'count' ? Boolean(existingWhole?.adminModified) : Boolean(existing?.adminModified)))
  const targets = cellsOf(pdf, typeKey).map((pdfCell): TargetReview => {
    const n = pdfIndex(pdfCell.key), target = extraction.sheet.targets[extraction.sheet.cells[n].target]
    const match = existing ? sameTargetCell(sheet, existing.key, target, extraction.sheet.targets) : null
    const lease = leaseOf(pdf, pdfCell.key), savedLease = match ? leaseOf(sheet, match.key) : null
    const own: JsonObject = { winner: ownCount(pdf, pdfCell.key, 'WINNER'), reserve: ownCount(pdf, pdfCell.key, 'RESERVE'),
      rentalDeposit: lease?.rentalDeposit ?? null, monthlyRent: lease?.monthlyRent ?? null, convertedDeposit: lease?.convertedDeposit ?? null }
    const current: JsonObject = match ? cellValues(sheet, match) : {}
    // 대상만의 수·임대조건의 미확인·근거는 공급표 경로(묶음·임대조건, 없으면 칸)에 있다. 없으면 이 주택형의 근거로 대조한다.
    const lookup = (field: string, path: string) => {
      const kind = countKind(field), quota = kind ? ownQuota(pdf, pdfCell.key, kind) : undefined
      const sheetPath = kind ? quota ? [`quotas[${pdfIndex(quota.key)}].count`] : [] : lease ? [`leaseTerms[${pdfIndex(lease.key)}].${field}`] : []
      return [...sheetPath, `cells[${n}].${field}`, path]
    }
    const modified = (field: string) => { const kind = countKind(field); return Boolean(match && (kind ? ownQuota(sheet, match.key, kind)?.adminModified : savedLease?.adminModified)) }
    // 공고문이 이 대상의 수를 다른 칸과 함께 적었으면 대상만의 수는 없다. 지금 대상별 수를 남기면 함께 쓰는 수와 두 번 센다.
    // 직접 이은 줄은 지금 수를 그대로 가져온 것이라 대상별 수와 함께 쓰는 수가 겹쳐도 둘 다 남긴다.
    const grouped = (field: string) => { const kind = countKind(field); return kind && !manualType(extraction, index) ? pdf.quotas.find(quota => quota.kind === kind && quota.members.length > 1 && quota.members.includes(pdfCell.key)) : undefined }
    return { cell: n, existing: match?.key ?? null, cells: cells(extraction, `${prefix}.cells[${n}]`, cellFields, own, current, { lookup }).map(cell => {
      const group = cell.value === null ? grouped(cell.field) : undefined
      return group ? notApplicable(cell, `${sharedLabel(pdf, group)} ${group.count}에 들어 있어 대상만의 수는 따로 두지 않습니다.`) : protect(cell, modified(cell.field))
    }) }
  })
  return { source: index, key: existing?.key ?? `new:t${index}`, existing, candidates, cells: typeValues, targets }
}
/**
 * 공급대상 이름·신청 조건. 지금 공급표에 짝인 대상이 있으면 그 값과 비교한다. 이름을 읽지 못한 대상은 이름을 넣어야 저장된다.
 * 워커가 둔 '전체'는 원문 칸에 없는 이름이라 근거가 없어도 그 이름을 쓴다. 대상 열 없는 행의 신청 조건이 남았거나, 다른 행의 대상 이름
 * 미확인이 같은 '전체' 대상으로 모였어도 이름은 '전체'다. 새로 더하는 대상의 이름은 추출이 원문 칸에서 읽은 값이라 그 대상을 쓰는 칸의
 * 근거로 고른 채 두고, 어느 칸에도 근거가 없는 이름만 확인 필요로 남긴다(고르지 않은 새 이름은 비어 저장을 막는다).
 */
function labelReviews(extraction: Extraction, workspace: JsonWorkspace): TargetLabelReview[] {
  return extraction.sheet.targets.map((target, at) => {
    const label = target.label ? canonicalTarget(target.label) : '', value = { label, applicationCondition: target.applicationCondition }
    const existing = pairedTarget(workspace.supply.sheet.targets, value, extraction.sheet.targets)
    // 추출은 공급대상 이름의 근거를 따로 달지 않고 그 대상을 쓰는 칸(cells[n])에 단다. 새로 더하는 대상의 이름은 그 칸의 근거로 대조한다.
    // 지금 공급표 대상의 이름을 바꾸는 것은 대상을 새로 만드는 저장이라 전처럼 사람이 확인해 고른다.
    const uses = existing || label === EVERYONE ? [] : extraction.sheet.cells.flatMap((cell, n) => cell.target === at ? [`cells[${n}]`] : [])
    const values = cells(extraction, `targets[${at}]`, targetFields, value, existing ? { label: existing.label, applicationCondition: existing.applicationCondition } : {},
      { evidenceFallback: field => field === 'label' ? uses : [] })
    return { target: at, groups: existing?.groups.length ? existing.groups : target.groups, cells: values.map(cell => cell.field === 'applicationCondition' && !target.applicationCondition ? notApplicable(cell, noConditionNote)
      : cell.field === 'label' && label === EVERYONE && !cell.evidence && ['confirm', 'unresolved'].includes(cell.state)
        ? { ...cell, state: 'new', selected: true, mode: 'extracted', note: addedEveryoneNote, extracted: { ...cell.extracted, state: 'new', note: addedEveryoneNote } } : cell) }
  })
}
/** 함께 쓰는 수의 이름. 다른 주택형과 함께 쓰면 주택형 이름을("49A·49B·49C 일반 함께 모집"), 한 주택형 안이면 대상 이름을 잇는다("49A 일반·신혼부부 함께 예비"). */
export function sharedLabel(sheet: SupplySheet, quota: { kind: QuotaKind; members: string[] }) {
  const members = quota.members.map(member => sheet.cells.find(cell => cell.key === member)).filter((cell): cell is SheetCell => cell !== undefined)
  const types = [...new Set(members.map(cell => sheet.housingTypes.find(type => type.key === cell.housingType)?.name || '이름 없는 주택형'))]
  const targets = [...new Set(members.map(cell => sheet.targets.find(target => target.key === cell.target)?.label || '이름 없는 대상'))]
  const names = types.length > 1 ? `${types.join('·')}${targets.length === 1 ? ` ${targets[0]}` : ''}` : `${types[0] ?? ''} ${targets.join('·')}`
  return `${names} 함께 ${quota.kind === 'WINNER' ? '모집' : '예비'}`
}
/**
 * 이 PDF 묶음이 주택형 모집수(한 주택형의 모든 칸이 함께 쓰는 모집 수)인지. 주택형 모집수는 주택형 칸에서 검토한다.
 * 직접 더한 주택형은 주택형 모집수 칸을 쓰지 않으므로 함께 쓰는 수로 검토한다.
 */
function typeCountQuota(extraction: Pick<Extraction, 'sheet'>, pdf: SupplySheet, at: number) {
  if (extraction.sheet.quotas[at].members.some(member => manualType(extraction, extraction.sheet.cells[member].housingType))) return false
  const quota = pdf.quotas[at], types = new Set(quota.members.map(member => pdf.cells.find(cell => cell.key === member)?.housingType))
  return quota.kind === 'WINNER' && types.size === 1 && wholeTypeQuota(pdf, [...types][0]!) === quota
}
/** PDF 묶음 quota가 주택형 모집수(한 주택형의 모든 칸이 함께 쓰는 모집 수)인지. 표가 그 묶음의 수를 주택형 모집수 칸에서 읽는다. */
export function isTypeCountQuota(review: Pick<Review, 'extraction'>, quota: number) {
  const sheet = review.extraction.sheet
  let found = typeCountQuotas.get(sheet)
  if (!found) typeCountQuotas.set(sheet, found = new Set(sheet.quotas.flatMap((_, at) => typeCountQuota(review.extraction, pdfSheet(review.extraction), at) ? [at] : [])))
  return found.has(quota)
}
const typeCountQuotas = new WeakMap<Extraction['sheet'], Set<number>>()
/** 칸 여럿이 함께 쓰는 수. 지금 공급표에 같은 칸들이 함께 쓰는 같은 종류의 수가 있으면 그 값과 비교한다. */
function sharedReviews(extraction: Extraction, workspace: JsonWorkspace, rows: RowReview[]): SharedReview[] {
  const pdf = pdfSheet(extraction), sheet = workspace.supply.sheet
  const existingCell = new Map(rows.flatMap(row => row.targets.map(target => [pdfKey.cell(target.cell), target.existing] as const)))
  return pdf.quotas.flatMap((quota, at) => {
    if (quota.members.length < 2 || typeCountQuota(extraction, pdf, at)) return []
    const members = quota.members.map(member => existingCell.get(member) ?? null)
    const current = members.every(member => member !== null) ? sheet.quotas.find(item => item.kind === quota.kind && sameMembers(item.members, members as string[])) : undefined
    const [cell] = cells(extraction, `quotas[${at}]`, [['count', sharedLabel(pdf, quota), 'count']], { count: quota.count }, current ? { count: current.count } : {})
    return [{ quota: at, cell: protect(cell, Boolean(current?.adminModified)) }]
  })
}
/** 함께 쓰는 수를 확인할 주택형 순번. 멤버 칸이 든 첫 주택형이다(빼 둔 주택형은 건너뛴다). */
export function sharedRow(review: Regrouping, entry: SharedReview) {
  const members = review.extraction.sheet.quotas[entry.quota].members
  const kept = members.filter(cell => shownTarget(review, { cell }))
  return kept.length ? Math.min(...kept.map(cell => review.extraction.sheet.cells[cell].housingType)) : -1
}
/** PDF 칸이 가리키는 공급대상 검토 */
export function labelOf(review: Pick<Review, 'extraction' | 'labels'>, cell: number) { return review.labels[review.extraction.sheet.cells[cell].target] }
/** 저장할 공급대상 이름. 고르지 않았으면 지금 값이다. */
export function targetName(review: Pick<Review, 'extraction' | 'labels'>, cell: number) {
  const label = labelOf(review, cell)?.cells.find(item => item.field === 'label')
  const value = label ? savedValue(label) : null
  return typeof value === 'string' ? value.trim() : ''
}

/** resolutions는 서버 단지 찾기 결과다. 찾지 못했으면(null) 단지는 관리자가 단지 정하기에서 고른다. */
export function createReview(extraction: Extraction, workspace: JsonWorkspace, housing: HousingCandidates, resolutions?: ComplexResolutions | null, paired?: Map<number, string>, chosen?: Map<number, number>): Review {
  const existing = matchExisting(extraction, workspace, resolutions, paired, chosen), complexes = complexReviews(extraction, workspace, existing, resolutions)
  const rows: RowReview[] = []
  extraction.sheet.housingTypes.forEach((_, index) => {
    const complex = existing[index]?.housingComplexId != null ? existing[index]!.housingComplexId : complexes[complexKey(extraction.sheet.housingTypes[index].complexName)].housingComplexId
    rows.push(rowReview(extraction, index, workspace, existing[index], complex === null ? [] : housing[complex] ?? []))
  })
  const metadata = cells(extraction, 'announcement', metadataFields, extraction.announcement, workspace.detail.data)
  // 정정공고 PDF에는 원공고 공고일이 그대로 적혀 있는 경우가 많아, 다른 공고일은 기본으로 반영하지 않는다.
  const posted = metadata.find(cell => cell.field === 'postedDate')
  if (posted?.state === 'changed' && typeof posted.value === 'string' && originalDate(posted.value, workspace.detail.data)) Object.assign(posted, { selected: false, mode: 'keep', note: '정정공고는 PDF에 원공고 공고일이 적혀 있을 수 있어 기존 공고일을 유지합니다. 정정공고 공고일이 맞는지 확인하세요.' })
  if (workspace.detail.scheduleReviewed) metadata.filter(cell => ['applicationStartDate', 'applicationEndDate'].includes(cell.field)).forEach(cell => { cell.locked = true; cell.selected = false; cell.mode = 'keep'; cell.note = '확인된 접수 기간은 접수 일정에서 수정하세요.' })
  return { extraction, ...resolutions !== undefined ? { resolutions } : {}, metadata, reception: receptionReviews(extraction, workspace), rows, complexes, labels: labelReviews(extraction, workspace), shared: sharedReviews(extraction, workspace, rows),
    schedules: proposeSchedules(extraction, workspace.events).map((proposal, index) => {
      const values = cells(extraction, `schedules[${index}]`, scheduleFields, extraction.schedules[index], workspace.events.find(event => event.id === proposal.existingIds[0])?.data)
      return { proposal, cells: values, reviewed: false, include: !proposal.needsConfirmation && values.every(cell => validCellValue(cell.kind, cell.value) && !['notApplicable', 'unresolved'].includes(cell.state)) }
    }) }
}
/**
 * 직접 더할 주택형. complexName은 단지 표의 PDF 단지 이름(새 단지면 운영자가 적은 이름), targets는 이 공고 공급대상 순번이나 새 대상 이름이다.
 * housingTypeId는 고른 단지 주택타입이다. 이름이 같아도 다른 주택타입에 이어진 지금 주택형은 이어 가지 않는다.
 * existing은 이 줄로 이어 갈 지금 공급정보 주택형의 key다(PDF 공급표에서 빠진 주택형을 다시 넣을 때). 지금 공급대상은 저절로 이어지므로 targets에는 더할 대상만 적는다.
 */
export type AddedHousingType = { complexName: string | null; name: string; exclusiveArea: number | null; targets: AddedTarget[]; housingTypeId?: number; existing?: string }
/** 더할 공급대상: 이 공고 공급대상 순번이나, 새로 만들 대상 이름 */
export type AddedTarget = number | string
/**
 * 공급표 끝에 housingType 주택형의 칸을 targets마다 하나씩 붙인다. 이 공고에 지금 이름(nameOf, 공백 무시)이 같은 대상이 있으면 그 대상을 쓰고,
 * 없으면 공급대상 목록에 새로 더한다. 직접 입력한 '일반'이 추출된 '일반'과 따로 생기지 않게 한다.
 * linked는 이은 주택형이 지금 쓰는 대상(targets)과 지금 공급표의 모든 대상(current)이다. 칸 검토가 지금 칸을 찾는 규칙(pairedTarget)으로 짝인 추출 대상을 쓰되,
 * 운영자가 이름이나 신청 조건을 바꾼 추출 대상은 다른 대상이 된 것이라 쓰지 않고 새로 더한다. 저장할 때 이름·신청 조건이 같은 대상은 하나로 합친다.
 * 새 대상의 분류는 이름이 말하는 분류('일반', '신혼부부·한부모가족')로 두어, 표에서 '분류 없음'을 다시 고치지 않게 한다.
 */
const compactName = (text: string) => text.replace(/\s+/g, '')
function withAddedCells(extraction: Extraction, housingType: number, targets: AddedTarget[], nameOf: (target: number) => string, linked: { targets: SheetTarget[]; current: SheetTarget[]; conditionOf: (target: number) => string } = { targets: [], current: [], conditionOf: () => '' }): { extraction: Extraction; created: number[] } {
  const sheet = extraction.sheet, addedTargets = [...sheet.targets], cells = [...sheet.cells], created: number[] = []
  const nameAt = (at: number) => at < sheet.targets.length ? nameOf(at) : addedTargets[at].label
  const create = (target: Pick<SheetTarget, 'label' | 'applicationCondition' | 'groups'>) => {
    created.push(addedTargets.length)
    return addedTargets.push({ key: `${manualPrefix}g${addedTargets.length}`, ...target }) - 1
  }
  const savedAt = (at: number) => at < sheet.targets.length ? { label: nameOf(at), applicationCondition: linked.conditionOf(at) } : addedTargets[at]
  for (const { key, label, applicationCondition, groups } of linked.targets) {
    const found = addedTargets.findIndex((item, at) => pairedTarget(linked.current, item, addedTargets)?.key === key && sameTarget(savedAt(at), { label, applicationCondition }))
    cells.push({ housingType, target: found < 0 ? create({ label, applicationCondition, groups }) : found })
  }
  const linkedNames = new Set(linked.targets.map(target => compactName(target.label)))
  for (const value of targets) {
    if (linkedNames.has(compactName(typeof value === 'number' ? nameAt(value) : value))) continue
    let target = typeof value === 'number' ? value : addedTargets.findIndex((_, at) => compactName(nameAt(at)) === compactName(value))
    if (target < 0) target = create({ label: String(value).trim(), applicationCondition: '', groups: groupsOfLabel(String(value)) })
    if (!cells.some(cell => cell.housingType === housingType && cell.target === target)) cells.push({ housingType, target })
  }
  return { extraction: { ...extraction, sheet: { ...sheet, targets: addedTargets, cells } }, created }
}
/** 공급대상의 지금 이름: 검토에서 고친 이름, 없으면 추출 이름 */
const labelName = (review: Review) => (target: number) => {
  const label = review.labels[target]?.cells.find(cell => cell.field === 'label'), value = label ? savedValue(label) : null
  return typeof value === 'string' ? value.trim() : review.extraction.sheet.targets[target]?.label ?? ''
}
/** 공급대상의 저장될 신청 조건 */
const labelCondition = (review: Review) => (target: number) => {
  const cell = review.labels[target]?.cells.find(item => item.field === 'applicationCondition'), value = cell ? savedValue(cell) : null
  return typeof value === 'string' ? value.trim() : ''
}
/** 새로 만든 대상(created)의 이름·신청 조건 검토. 이름은 운영자가 적은 값이라 직접 입력으로 두어 근거 확인을 묻지 않는다. 지금 대상과 같으면 고친 값이 아니다. */
function addedLabels(review: Review, extraction: Extraction, workspace: JsonWorkspace, created: number[]): TargetLabelReview[] {
  if (!created.length) return review.labels
  const fresh = labelReviews(extraction, workspace)
  return [...review.labels, ...created.map(target => ({ ...fresh[target], cells: fresh[target].cells.map(cell => cell.field === 'label' && cell.state !== 'same' ? editCell(cell, extraction.sheet.targets[target].label) : cell) }))]
}
/** 직접 이은 줄의 지금 칸 키와 검토 칸 순번 */
function linkedCells(extraction: Extraction, rows: RowReview[]) {
  return new Map(rows.flatMap((row, at) => manualType(extraction, at) ? row.targets.flatMap(target => target.existing ? [[target.existing, target.cell] as const] : []) : []))
}
/**
 * 이은 주택형(index)의 칸이 다른 칸과 함께 쓰던 지금 수와 임대조건을 공급표에 옮긴다. 대상 하나만의 수와 금액은 칸 검토가 지금 값으로 유지하지만,
 * 함께 쓰는 수는 칸에 없어 옮기지 않으면 사라지고, 함께 쓰는 임대조건은 나누면 서버가 관리자가 고친 금액으로 알아보지 못한다.
 * 함께 쓰는 칸이 모두 직접 이은 줄에 있을 때만 옮긴다. PDF가 읽은 주택형의 수는 PDF를 따르므로 섞지 않고, 옮기지 못한 수는 저장할 때 묻는다(requireSharedCounts).
 * 먼저 이은 줄에서 운영자가 이미 수를 정한 칸이 있으면 두 번 세지 않게 옮기지 않는다. 옮기는 묶음의 칸에 대상만의 수도 있으면 표가 두 수를 모두 보이도록 함께 옮긴다.
 */
function withCurrentShared(extraction: Extraction, workspace: JsonWorkspace, index: number, existing: SheetHousingType, review: Review): Extraction {
  const { sheet } = extraction, current = workspace.supply.sheet
  const own = new Map(sheet.cells.flatMap((cell, n) => {
    const match = cell.housingType === index ? sameTargetCell(current, existing.key, sheet.targets[cell.target], sheet.targets) : null
    return match ? [[match.key, n] as const] : []
  }))
  const linked = new Map([...linkedCells(extraction, review.rows), ...own])
  const moved = ({ members }: { members: string[] }) => members.length > 1 && members.every(member => linked.has(member)) && members.some(member => own.has(member))
  const at = (members: string[]) => members.map(member => linked.get(member)!).sort((a, b) => a - b)
  const shared = current.quotas.filter(quota => moved(quota) && !quota.members.some(member => answeredCount(review, linked.get(member)!, quota.kind)))
  const single = current.quotas.filter(quota => quota.members.length === 1 && shared.some(item => item.kind === quota.kind && item.members.includes(quota.members[0]))
    && !sheet.quotas.some(item => item.kind === quota.kind && item.members.length === 1 && item.members[0] === linked.get(quota.members[0])))
  return { ...extraction, sheet: { ...sheet,
    quotas: [...sheet.quotas, ...[...shared, ...single].map(({ kind, count, members }) => ({ kind, count, members: at(members) }))],
    leaseTerms: [...sheet.leaseTerms, ...current.leaseTerms.filter(moved).map(({ rentalDeposit, monthlyRent, convertedDeposit, members }) => ({ rentalDeposit, monthlyRent, convertedDeposit, members: at(members) }))] } }
}
/** 운영자가 이 칸의 수를 정했는지. 칸에 직접 적었거나, 다시 묶었거나, 이 칸이 든 함께 쓰는 수에 답했으면 정한 것이다. */
function answeredCount(review: Review, cell: number, kind: QuotaKind) {
  return review.rows.some(row => row.targets.some(target => target.cell === cell && target.cells.some(item => countKind(item.field) === kind && item.mode === 'manual')))
    || Boolean(review.regrouped?.some(edit => edit.kind === kind && edit.members.includes(cell)))
    || review.shared.some(entry => { const quota = review.extraction.sheet.quotas[entry.quota]; return entry.cell.reviewed && quota.kind === kind && quota.members.includes(cell) })
}
/**
 * 이은 주택형이 이어지지 않은 주택형과 함께 쓰던 수는 이 주택형 몫을 알 수 없어 옮기지 못한다. 조용히 비우지 않고, 운영자가 그 칸의 수를 적거나
 * 다시 묶을 때까지 저장을 막는다.
 */
function requireSharedCounts(review: Review, workspace: JsonWorkspace) {
  const linked = linkedCells(review.extraction, review.rows)
  for (const quota of workspace.supply.sheet.quotas) {
    if (quota.members.length < 2) continue
    const members = quota.members.flatMap(member => linked.get(member) ?? [])
    if (members.length === quota.members.length && review.extraction.sheet.quotas.some(item => item.kind === quota.kind && item.members.length === members.length && members.every(member => item.members.includes(member)))) continue
    for (const [index, row] of review.rows.entries()) for (const [at, entry] of row.targets.entries()) {
      if (!members.includes(entry.cell) || !shownTarget(review, entry) || answeredCount(review, entry.cell, quota.kind)) continue
      const kind = quota.kind === 'WINNER' ? '모집' : '예비'
      throw new ReviewError(`${rowName(review, index)}: 다른 주택형과 함께 쓰던 ${kind} ${quota.count}세대 중 이 주택형 몫을 알 수 없습니다. ${kind} 수를 적거나 함께 모집하는 대상을 묶으세요.`, `target:${index}:${at}`)
    }
  }
}
/** 칸이나 함께 쓰는 수가 늘어난 추출로 함께 쓰는 수 검토를 다시 만들고 이미 고른 값은 이어 간다. */
function refreshedShared(review: Review, extraction: Extraction, workspace: JsonWorkspace, rows: RowReview[]): SharedReview[] {
  return sharedReviews(extraction, workspace, rows).map(entry => {
    const previous = review.shared.find(item => item.quota === entry.quota)
    return previous ? { ...entry, cell: preserveCellChoice(entry.cell, previous.cell) } : entry
  })
}
/**
 * 공고문에 없는 주택형을 직접 더한다. 칸 순번으로 이어진 검토 구조(주택형·칸·공급대상)를 그대로 쓰도록 추출 공급표 끝에 붙이고,
 * 그 주택형의 검토 줄과(새 대상이면) 공급대상 검토, (새 단지면) 단지 검토를 만든다. 이름·면적·새 대상 이름은 운영자가 적은 값이라
 * 직접 입력으로 두어 근거 확인을 묻지 않는다. 공급대상은 고른 만큼 칸을 만들고 모집·금액은 표에서 적는다.
 * 지금 주택형과 짝지으면 지금 공급대상·모집 수·금액을 그대로 가져와, 이은 것만으로 값이 지워지지 않게 한다.
 */
export function addHousingType(review: Review, workspace: JsonWorkspace, housing: HousingCandidates, added: AddedHousingType): Review {
  const sheet = review.extraction.sheet, index = sheet.housingTypes.length, complexName = added.complexName?.trim() || null
  const typed: Extraction = { ...review.extraction, sheet: { ...sheet,
    housingTypes: [...sheet.housingTypes, { key: `${manualPrefix}t${index}`, complexName, name: added.name.trim(), exclusiveArea: added.exclusiveArea, commonArea: null, supplyArea: null,
      givenSupplyArea: null, constructedHouseholdCount: null, expectedMoveInMonth: null, houseTypes: [] }] } }
  // 추출에서 빠진 주택형을 다시 넣는 경우가 많아, 운영자가 고른 지금 주택형이나 같은 단지·이름의 지금 주택형이 아직 짝이 없으면 그 주택형으로 짝짓는다.
  // 앞줄의 짝은 이 검토에서 정한 그대로 둔다. 이름으로 짝짓는 규칙은 초안을 다시 열 때(rebaseReview → createReview)와 같아 다시 열어도 같은 주택형을 고친다.
  const matched = added.existing !== undefined ? workspace.supply.sheet.housingTypes.find(type => type.key === added.existing) ?? null
    : matchExisting(typed, workspace, review.resolutions, new Map(review.rows.map((row, at) => [at, row.existing?.key ?? null])), new Map(added.housingTypeId === undefined ? [] : [[index, added.housingTypeId]]))[index]
  const existing = matched && !review.rows.some(row => row.existing?.key === matched.key) ? matched : null
  const currentTargets = existing ? cellsOf(workspace.supply.sheet, existing.key).flatMap(cell => workspace.supply.sheet.targets.find(target => target.key === cell.target) ?? []) : []
  const { extraction: celled, created } = withAddedCells(typed, index, added.targets, labelName(review), { targets: currentTargets, current: workspace.supply.sheet.targets, conditionOf: labelCondition(review) })
  const extraction = existing ? withCurrentShared(celled, workspace, index, existing, review) : celled
  const key = complexKey(complexName)
  // 새 단지는 고른 지금 주택형이 있으면 그 주택형의 단지 연결을 이어 받는다.
  const complexes = review.complexes[key] ? review.complexes
    : { ...review.complexes, [key]: complexReviews(extraction, workspace, [...review.rows.map(row => row.existing), existing], review.resolutions)[key] }
  const next: Review = { ...review, extraction, complexes }
  const complex = complexFor({ ...next, rows: [...review.rows, { existing } as RowReview] }, index).housingComplexId
  // 직접 선택한 단지의 후보는 처음 불러온 housing에 없고 같은 단지의 검토 행에 있다.
  const candidates = complex === null ? [] : review.rows.find((item, at) => item.candidates.length && complexFor(review, at).housingComplexId === complex)?.candidates ?? housing[complex] ?? []
  const row = rowReview(extraction, index, workspace, existing, candidates)
  const typedCell = (cell: Cell) => cell.field === 'name' ? editCell(cell, added.name.trim()) : cell.field === 'exclusiveArea' && added.exclusiveArea !== null ? editCell(cell, String(added.exclusiveArea)) : cell
  // 그대로 두기로 고른 지금 주택형과 짝지으면 그 선택은 더한 줄이 대신한다. 남겨 두면 더한 줄을 뺄 때 고른 것과 반대로 지워진다.
  const keepTypes = existing ? review.keepTypes?.filter(key => key !== existing.key) : review.keepTypes
  const rows = [...review.rows, { ...row, cells: row.cells.map(typedCell) }]
  return { ...next, keepTypes, rows, shared: refreshedShared(review, extraction, workspace, rows), labels: addedLabels(review, extraction, workspace, created) }
}
/**
 * 이미 있는 주택형 줄(index)에 공급대상 칸을 더한다. 이 줄에서 고친 값은 그대로 두고 새 칸의 검토만 붙인다. 모집·금액은 표에서 적는다.
 * 이 줄에 이미 있는 대상은 다시 더하지 않는다. 칸이 늘면 공고문의 주택형 전체 모집수는 옛 칸들이 함께 쓰는 수가 되므로,
 * 함께 쓰는 수 검토를 다시 만들고 이미 고른 값은 이어 간다(초안을 다시 열 때와 같은 검토).
 */
export function addTargets(review: Review, workspace: JsonWorkspace, index: number, targets: AddedTarget[]): Review {
  const before = review.extraction.sheet.cells.length
  const nameOf = labelName(review)
  const removedTargets = review.removedTargets?.filter(cell => {
    const item = review.extraction.sheet.cells[cell]
    return item.housingType !== index || !targets.some(value => typeof value === 'number'
      ? value === item.target : compactName(value) === compactName(nameOf(item.target)))
  })
  if (removedTargets?.length !== review.removedTargets?.length) review = { ...review, removedTargets }
  const { extraction, created } = withAddedCells(review.extraction, index, targets, nameOf)
  if (extraction.sheet.cells.length === before) return review
  const current = review.rows[index], fresh = rowReview(extraction, index, workspace, current.existing, current.candidates)
  const added = fresh.targets.filter(target => target.cell >= before)
  const rows = review.rows.map((row, at) => at === index ? { ...row, targets: [...row.targets, ...added] } : row)
  return { ...review, extraction, rows, shared: refreshedShared(review, extraction, workspace, rows), labels: addedLabels(review, extraction, workspace, created) }
}
/**
 * 단지를 정한 뒤 그 단지의 주택형 검토에 주택타입 후보를 넣는다. 연결 주택타입 칸은 단지가 바뀌면 지금 선택을 버린다.
 */
export function decideComplex(review: Review, key: string, complex: ComplexReview, candidates: MatchingHousingType[]): Review {
  const current = review.complexes[key]
  // 초안을 다시 열 때 그사이 다른 관리자가 바꾼 연결을 덮어쓰지 않는다.
  const choice = complex.chosen ? { ...complex, chosenFrom: current.chosen ? current.chosenFrom : current.housingComplexId } : complex
  const next = { ...review, complexes: { ...review.complexes, [key]: choice } }
  return { ...next, rows: review.rows.map((row, index) => {
    if (complexKey(review.extraction.sheet.housingTypes[index].complexName) !== key) return row
    const id = complexFor(next, index).housingComplexId
    if (id !== complex.housingComplexId) return row
    if (id === complexFor(review, index).housingComplexId) return { ...row, candidates }
    // 단지를 바꾼 뒤 '기존 값'으로 이전 단지의 주택타입이 넘어가지 않도록 기준값도 바꾼다.
    const before = id === row.existing?.housingComplexId ? row.existing.housingTypeId : null
    const note = before === null ? autoTypeNote : keepTypeNote
    return { ...row, candidates, priceTarget: undefined, cells: row.cells.map(cell => cell.kind === 'housingType'
      ? { ...cell, ...cell.extracted, before, note, extracted: { ...cell.extracted, note }, selected: false, mode: 'keep', edited: false, reviewed: false, input: undefined, manualInput: undefined }
      : cell) }
  }) }
}
/**
 * 정한 단지에 이미 저장된 같은 주택형을 이 PDF 단지의 줄과 짝짓는다. 짝짓지 않으면 같은 주택형을 지우고 새로 더하게 되고, 관리자가 고친 지금 값도
 * 보이지 않는다. 단지를 다시 정하면 앞서 정한 단지에서 온 짝은 푼다. 직접 더한 줄은 운영자가 이은 짝을 그대로 둔다.
 */
export function pairLinkedTypes(review: Review, key: string, workspace: JsonWorkspace): Review {
  const { extraction } = review, complexId = review.complexes[key]?.housingComplexId ?? null
  const paired = new Map(review.rows.flatMap((row, index) => complexKey(extraction.sheet.housingTypes[index].complexName) === key && !manualType(extraction, index)
    ? [] : [[index, row.existing?.key ?? null] as const]))
  // 단지를 정하기 전부터 짝인 줄은 단지를 바꿔도 그 짝을 지킨다(공고 안의 줄은 그대로 두고 연결만 바꾼다).
  matchExisting(extraction, workspace, review.resolutions, paired).forEach((type, index) => { if (type) paired.set(index, type.key) })
  const existing = matchExisting(extraction, workspace, review.resolutions, paired, undefined, new Map(complexId === null ? [] : [[key, complexId]]))
  if (review.rows.every((row, index) => row.existing?.key === existing[index]?.key)) return review
  const rows = review.rows.map((row, index) => {
    if (row.existing?.key === existing[index]?.key) return row
    const old = new Map([...row.cells, ...row.targets.flatMap(target => target.cells)].map(cell => [cell.path, cell]))
    const retain = (cell: Cell) => cell.kind === 'housingType' ? cell : preserveCellChoice(cell, old.get(cell.path))
    const fresh = rowReview(extraction, index, workspace, existing[index], row.candidates)
    return { ...fresh, cells: fresh.cells.map(retain), targets: fresh.targets.map(target => ({ ...target, cells: target.cells.map(retain) })) }
  })
  return { ...review, rows, shared: refreshedShared(review, extraction, workspace, rows) }
}
/**
 * 공급유형이 바뀌는 등으로 다시 받은 단지 찾기 결과를 검토에 넣는다. 관리자가 고르지 않은 단지는 새 결과로 다시 정하고(정한 단지가
 * 바뀌면 그 주택형의 주택타입 선택을 버린다), 단지는 같은데 주택타입 후보를 아직 받지 못한 주택형에는 후보만 넣는다.
 */
export function withResolutions(review: Review, workspace: JsonWorkspace, resolutions: ComplexResolutions | null, housing: HousingCandidates): Review {
  const fresh = complexReviews(review.extraction, workspace, review.rows.map(row => row.existing), resolutions)
  let next: Review = { ...review, resolutions }
  for (const [key, complex] of Object.entries(fresh)) {
    const current = review.complexes[key]
    if (current?.chosen || JSON.stringify(current) === JSON.stringify(complex)) continue
    next = pairLinkedTypes(decideComplex(next, key, complex, complex.housingComplexId === null ? [] : housing[complex.housingComplexId] ?? []), key, workspace)
  }
  return { ...next, rows: next.rows.map((row, index) => {
    const id = complexFor(next, index).housingComplexId
    return !row.candidates.length && id !== null && housing[id]?.length ? { ...row, candidates: housing[id] } : row
  }) }
}
/** 이 공고에 지금 저장된 접수처(공고문 순서) */
export function currentReceptionPlaces(workspace: JsonWorkspace): JsonObject[] {
  const places = workspace.detail.data.receptionPlaces
  return Array.isArray(places) ? places.filter(place => place !== null && typeof place === 'object' && !Array.isArray(place)) as JsonObject[] : []
}
const placeName = (value: unknown) => typeof value === 'string' ? value.replace(/\s+/g, '').toLowerCase() : ''
const methodNote = '주소만 있고 인터넷 주소가 없어 현장 접수로, 또는 인터넷 주소만 있어 인터넷 접수로 읽었습니다. 공고문과 다르면 고치세요.'
/**
 * PDF 접수처를 지금 접수처와 짝짓는다. 방식·이름이 같은 접수처를 먼저, 없으면 같은 곳(도로명+건물번호·URL 호스트, receptionPlaces.samePlace)인
 * 접수처를 고른다. LH 원천은 같은 곳을 다른 이름으로 주므로(관리사무소 ↔ 평택송화단지 아파트 관리사무소) 이름만으로 짝지으면 같은 곳이 두 번 저장된다.
 * 주소가 다른 접수처끼리는 짝짓지 않는다(다른 접수처의 주소·연락처가 섞인다). 짝이 없으면 새 접수처로 더한다.
 * PDF에 없는 지금 접수처는 그대로 두되, 남길 접수처와 같은 곳이면 중복으로 기본에서 뺀다. 이름·방식을 읽지 못한 새 접수처도 기본으로 빼 둔다.
 * 순서는 지금 접수처 순서를 지키고 새 접수처를 PDF 순서로 뒤에 붙인다.
 */
function receptionReviews(extraction: Extraction, workspace: JsonWorkspace): ReceptionReview[] {
  const current = currentReceptionPlaces(workspace), used = new Set<number>()
  const unused = (match: (item: JsonObject) => boolean) => current.findIndex((item, at) => !used.has(at) && match(item))
  const reviews: ReceptionReview[] = extraction.receptionPlaces.map((source, index) => {
    const place: JsonObject = { ...source, method: normalizedMethod(source) as JsonObject[string] }
    let existing = unused(item => item.method === place.method && placeName(item.name) !== '' && placeName(item.name) === placeName(place.name))
    if (existing < 0) existing = unused(item => samePlace(item, place))
    if (existing >= 0) used.add(existing)
    const values = cells(extraction, `receptionPlaces[${index}]`, receptionFields, place, existing >= 0 ? current[existing] : {})
    if (place.method !== source.method) Object.assign(values.find(cell => cell.field === 'method')!, { note: methodNote })
    const readable = values.filter(cell => ['name', 'method'].includes(cell.field)).every(cell => validCellValue(cell.kind, cell.value) && !['notApplicable', 'unresolved', 'invalid'].includes(cell.state))
    return { extracted: index, existing: existing >= 0 ? existing : null, include: existing >= 0 || readable, cells: values }
  })
  current.forEach((place, index) => {
    if (used.has(index)) return
    const twin = duplicateOf(current, index, at => used.has(at))
    reviews.push({ extracted: null, existing: index, include: twin === null, duplicateOf: twin, cells: cells(extraction, `currentReceptionPlaces[${index}]`, receptionFields, {}, place) })
  })
  return reviews.sort((left, right) => (left.existing ?? current.length + (left.extracted ?? 0)) - (right.existing ?? current.length + (right.extracted ?? 0)))
}
/** 저장할 접수처(뺀 접수처 제외). 저장 목록과 서버 오류의 접수처 순번이 이 순서를 함께 쓴다. */
export function savedReceptions(reception: ReceptionReview[]) { return reception.filter(entry => entry.include) }
/** 저장할 접수처 칸. 뺀 접수처의 칸은 확인하지 않는다. */
export function receptionCells(reception: ReceptionReview[]) { return savedReceptions(reception).flatMap(entry => entry.cells) }
/** 저장할 접수처 목록. 지금 접수처에 고른 PDF 값을 덮는다. */
function assembledReceptionPlaces(reception: ReceptionReview[], workspace: JsonWorkspace): JsonObject[] {
  const current = currentReceptionPlaces(workspace)
  return savedReceptions(reception).map(entry => {
    const place: JsonObject = { ...receptionPlaceShape(), ...entry.existing === null ? {} : current[entry.existing] }
    applyCells(place, entry.cells, receptionFields)
    return place
  })
}
const receptionPlaceShape = (place: JsonObject = {}): JsonObject => Object.fromEntries(receptionFields.map(([field]) => [field, place[field] ?? null]))
function applyCells(target: JsonObject, values: Cell[], specs: FieldSpec[]) {
  const invalid = values.find(cell => !cell.locked && cell.mode === 'manual' && !validCellValue(cell.kind, cell.value))
  if (invalid) throw new ReviewError(`${invalid.label}의 직접 입력값을 확인하거나 기존 값 사용을 선택하세요.`, `cell:${invalid.path}`)
  for (const cell of values.filter(item => item.selected && !item.locked)) {
    if (!validCellValue(cell.kind, cell.value) || ['notApplicable', 'unresolved'].includes(cell.state)) throw new ReviewError(`${cell.label}의 값과 근거를 확인하세요.`, `cell:${cell.path}`)
    const spec = specs.find(([field]) => field === cell.field)!
    target[spec[3] ?? spec[0]] = cell.value
  }
}
export type ReviewSection = 'supply' | 'schedule' | 'reception'
/** 적용 전 검증 실패. reviewId는 화면의 data-review-id와 같아 그 항목으로 바로 이동할 수 있다. */
export class ReviewError extends Error {
  readonly reviewId?: string
  constructor(message: string, reviewId?: string) { super(message); this.reviewId = reviewId }
}
export function reviewSection(reviewId: string): ReviewSection {
  if (reviewId.startsWith('schedule:') || reviewId.startsWith('cell:schedules[')) return 'schedule'
  if (reviewId.startsWith('release:') || reviewId.startsWith('reception:') || reviewId.startsWith('cell:announcement') || reviewId.startsWith('cell:receptionPlaces[') || reviewId.startsWith('cell:currentReceptionPlaces[')) return 'reception'
  return 'supply'
}
/**
 * 칸마다 값은 맞아도 함께 저장하면 서버가 거절하는 접수처·기본정보 칸과 안내. 칸 경로로 찾는다.
 * 접수처는 접수처명·접수 방식이 있어야 저장되어, 접수처가 없던 공고에 PDF의 주소·연락처만 고르면 이름 없는 접수처가 된다.
 * 접수 종료일은 시작일보다 빠를 수 없어, 한쪽만 PDF 값으로 바꾸면 기존 값과 앞뒤가 뒤집힐 수 있다.
 */
/** 저장(assembleReview)과 같이 반영을 고른 칸은 그 값, 아니면 기존 값 */
export function savedValue(cell: Cell) { return cell.selected && !cell.locked ? cell.value : cell.before }
export function fieldNeeds({ reception, metadata }: Pick<Review, 'reception' | 'metadata'>, workspace?: JsonWorkspace, release?: ReleaseChoice): Map<string, string> {
  const saved = savedValue
  const needs = new Map<string, string>()
  for (const entry of savedReceptions(reception)) {
    for (const cell of entry.cells.filter(item => ['name', 'method'].includes(item.field) && !validCellValue(item.kind, saved(item)))) {
      needs.set(cell.path, `접수처를 저장하려면 ${cell.label}이 필요합니다. 직접 입력하거나 이 접수처를 빼세요.`)
    }
  }
  const start = metadata.find(cell => cell.field === 'applicationStartDate'), end = metadata.find(cell => cell.field === 'applicationEndDate')
  if (start && end && typeof saved(start) === 'string' && typeof saved(end) === 'string' && String(saved(end)) < String(saved(start))) {
    for (const cell of [start, end]) needs.set(cell.path, `접수 종료일(${String(saved(end))})이 시작일(${String(saved(start))})보다 빠릅니다. 원문과 대조해 두 날짜를 맞추세요.`)
  }
  if (workspace?.detail.summary.announcement?.releaseStatus === 'UNCONFIRMED') {
    for (const cell of metadata.filter(item => ['applicationStartDate', 'applicationEndDate'].includes(item.field))) {
      if (!validCellValue(cell.kind, saved(cell))) needs.set(cell.path, `미확정 공고를 저장하려면 ${cell.label}이 필요합니다. 공고문을 확인해 입력하세요.`)
    }
    for (const [field, label] of [['rentalType', '공급 유형'], ['recruitmentType', '모집 유형']] as const) {
      if (!(release?.[field] || workspace.detail.data[field])) needs.set(`release:${field}`, `미확정 공고를 저장하려면 ${label}을 선택하세요.`)
    }
  }
  return needs
}
/**
 * 서버가 속성 경로로 돌려준 기본정보·접수처 검증 메시지("receptionPlaces[1].name: 필수 값입니다.")를 화면 칸 이름과 위치로 바꾼다.
 * 접수처 순번은 저장한 접수처(뺀 접수처 제외)의 순번이다.
 */
export function serverFieldError(review: Pick<Review, 'reception' | 'metadata'>, message: string) {
  const match = /^([\w.[\]]+): (.+?)(?: \/ |$)/.exec(message)
  if (!match) return null
  const place = /^receptionPlaces\[(\d+)\]\.(\w+)$/.exec(match[1])
  const cell = place ? savedReceptions(review.reception)[Number(place[1])]?.cells.find(item => item.field === place[2])
    : review.metadata.find(item => item.path === `announcement.${match[1]}`)
  return cell ? { message: `${cell.label}: ${match[2]}`, reviewId: `cell:${cell.path}` } : null
}
/** 적용하기로 한 일정이 확인 필요인지. 대응 확인이 남았거나, 저장할 유형·이름·시작·종료 중 빈 값이 있으면 확인 필요다. */
export function pendingSchedule(schedule: ScheduleReview) {
  if (schedule.proposal.undated) return false
  return schedule.proposal.needsConfirmation && !schedule.reviewed || schedule.include && !scheduleStorable(schedule)
}
/** 저장(assembleReview)과 같이 반영을 고른 칸은 그 값, 아니면 기존 일정 값으로 유형·이름·시작·종료가 모두 있는지 */
export function scheduleStorable(schedule: ScheduleReview) {
  return schedule.cells.every(cell => validCellValue(cell.kind, savedValue(cell)))
}
/** 추출 응답의 한글 문장에 섞인 한자·가나·키릴 문자를 찾는다(生계 ↔ 생계). 보정 값으로 그대로 저장하지 않게 한다. */
export function foreignCharacters(value: unknown) {
  if (typeof value !== 'string') return ''
  // 공고문이 실제로 쓰는 한자(청년 소득無·有, 관외·관내)는 오타로 보지 않는다.
  return [...new Set(value.match(/[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Cyrillic}]/gu) ?? [])]
    .filter(character => !'無有外內'.includes(character)).join('')
}
/** 추출 모델이 주택형명 대신 면적(26.37, 26.37㎡)을 넣은 경우다. 표기로 쓰면 공개 화면에 면적만 보인다. */
export function areaOnlyTypeName(value: unknown) {
  // 정수만 있는 표기(26)는 흔한 주택형 이름이라 소수점이나 면적 단위가 있을 때만 면적으로 본다.
  return typeof value === 'string' && /^\d+(\.\d+\s*(㎡|m2)?|(\.\d+)?\s*(㎡|m2))$/.test(value.trim())
}
/** 운영자에게 보일 접수처 이름. 1부터 센 번호와 저장할 접수 방식이다. */
export function receptionName(review: Pick<Review, 'reception'>, index: number) {
  const method = review.reception[index]?.cells.find(cell => cell.field === 'method')
  const label = choices.method.find(([key]) => key === (method ? savedValue(method) : null))?.[1]
  return `접수처 ${index + 1}${label ? ` · ${label}` : ''}`
}
/**
 * 접수처를 한 곳만 다루던 때 임시저장한 검토(reception이 칸 목록, extraction.receptionPlace 객체)를 지금 모양으로 읽는다.
 * 그때 고른 칸 선택은 첫 접수처의 같은 칸에 옮긴다. 지금 모양이면 그대로 돌려준다.
 */
export function upgradeDraftReview(review: Review, workspace: JsonWorkspace): Review {
  const legacy = review as unknown as { reception: unknown[]; extraction: Extraction & { receptionPlace?: unknown } }
  if (Array.isArray(legacy.extraction.receptionPlaces) && legacy.reception.every(entry => entry !== null && typeof entry === 'object' && Array.isArray((entry as ReceptionReview).cells))) return review
  const place = legacy.extraction.receptionPlace
  // 예전 결과를 읽을 때와 같은 규칙(값이 하나라도 있으면 접수처 한 곳)으로 읽는다.
  const renamed = <T extends { path: string }>(items: T[]) => items.map(item => ({ ...item, path: normalizePath(item.path) }))
  const extraction: Extraction = { ...review.extraction, evidence: renamed(review.extraction.evidence), unresolved: renamed(review.extraction.unresolved), notApplicable: renamed(review.extraction.notApplicable),
    receptionPlaces: receptionPlacesOf({ receptionPlace: place }) }
  delete (extraction as { receptionPlace?: unknown }).receptionPlace
  const old = new Map((legacy.reception as Cell[]).filter(cell => typeof cell?.path === 'string').map(cell => [normalizePath(cell.path), cell]))
  const reception = receptionReviews(extraction, workspace).map(entry => ({ ...entry, cells: entry.cells.map(cell => preserveCellChoice(cell, old.get(cell.path))) }))
  return { ...review, extraction, reception }
}
/** 확인 항목 ID(row:2, cell:housingTypes[2].…, target:2:0, shared:2:4, price:2)가 가리키는 주택형 번호. 주택형 밖이면 null */
export function rowOfReviewId(reviewId: string): number | null {
  const match = /^(?:(?:row|target|price|shared):(\d+)|cell:housingTypes\[(\d+)\])/.exec(reviewId)
  return match ? Number(match[1] ?? match[2]) : null
}
type Regrouping = Pick<Review, 'extraction'> & Pick<Partial<Review>, 'regrouped' | 'removedTypes' | 'removedTargets'>
/**
 * 표에서 다시 묶은 묶음이 수를 정해, 저장에 쓰지 않고 확인도 묻지 않는 칸.
 * 주택형 모집수(count)는 그 주택형 칸이 건드린 모집 묶음에 걸렸을 때, 대상만의 수(winner·reserve)는 그 칸만의 수를 건드린 묶음이 정할 때다.
 */
/** 공급대상이 하나인 주택형. 주택형 모집수가 그 대상만의 수와 같은 묶음이라 표의 모집 칸 하나로 묻고 저장한다. */
export function countFollowsTarget(review: Pick<Review, 'extraction'>, index: number) {
  const pdf = pdfSheet(review.extraction), typeCells = cellsOf(pdf, pdfKey.type(index))
  return typeCells.length === 1 && (wholeTypeQuota(pdf, pdfKey.type(index))?.members.length ?? 0) === 1
}
function regroupedRow(review: Regrouping, index: number) {
  const touched = regroupedCells(review.extraction.sheet, review.regrouped, 'WINNER')
  return review.extraction.sheet.cells.some((cell, at) => cell.housingType === index && touched.has(at))
}
/**
 * 주택형 모집수(7단계)를 저장에 쓰지 않고 다시 묶은 묶음이 수를 정하는 주택형. 모집 묶음을 다시 묶은 주택형 중 공고문에 주택형 전체가 함께 쓰는
 * 수가 있었거나, 다시 묶은 묶음이 주택형 칸 전부를 덮는 주택형이다. 대상별 수만 있던 주택형은 다른 묶음을 다시 묶어도 모집수가 남는 수
 * (주택형 전체가 함께 쓰는 수)를 정한다.
 */
export function typeCountFromGroups(review: Regrouping, index: number) {
  if (!regroupedRow(review, index)) return false
  if (wholeTypeQuota(pdfSheet(review.extraction), pdfKey.type(index))) return true
  const sheet = review.extraction.sheet, cells = sheet.cells.flatMap((cell, at) => cell.housingType === index && shownTarget(review, { cell: at }) ? [at] : [])
  return countGroups(sheet, review.regrouped, 'WINNER').some(group => group.edit !== null && group.members.length === cells.length && cells.every(cell => group.members.includes(cell)))
}
/** 표·확인·저장에 남는 대상 칸인지. 빼 둔 주택형의 칸과 묶음에서 빼 빠진 워커 '전체' 칸(droppedCell)은 남지 않는다. */
export function shownTarget(review: Regrouping, target: { cell: number }) {
  return !review.removedTargets?.includes(target.cell) && !removedType(review, review.extraction.sheet.cells[target.cell].housingType) && !droppedCell(review.extraction.sheet, review.regrouped, target.cell)
}
/** 운영자가 빼 둔 주택형인지 */
export function removedType(review: Pick<Partial<Review>, 'removedTypes'>, index: number) { return review.removedTypes?.includes(index) ?? false }
/** 주택형들을 빼 두거나(removed) 되돌린다. 단지를 빼면 그 단지의 주택형을 모두 빼 둔다. */
export function setTypesRemoved(review: Review, indexes: number[], removed: boolean): Review {
  const rest = (review.removedTypes ?? []).filter(index => !indexes.includes(index))
  return { ...review, removedTypes: removed ? [...rest, ...indexes].sort((left, right) => left - right) : rest }
}
/**
 * 빼 둔 주택형과 함께 쓰던 함께 쓰는 수인지. 남은 주택형이 그 수를 그대로 쓰므로, 운영자가 그 수를 답하기 전까지 확인할 것으로 센다.
 */
export function lostSharedMember(review: Regrouping, entry: SharedReview) {
  const members = review.extraction.sheet.quotas[entry.quota].members
  const kept = members.filter(cell => shownTarget(review, { cell }))
  return kept.length > 0 && kept.length < members.length
}
/** 함께 쓰는 수 칸에 남은 확인 */
export function pendingShared(review: Regrouping, entry: SharedReview) {
  return pendingCell(entry.cell) || lostSharedMember(review, entry) && !entry.cell.reviewed
}
export function regroupedOwnCount(review: Regrouping, cell: number, field: string) {
  const kind = countKind(field)
  return kind !== null && ownCountRegrouped(review.extraction.sheet, review.regrouped, kind, cell)
}
/** 건드린 PDF 묶음인지. 건드린 묶음의 수는 함께 쓰는 수 칸이 아니라 다시 묶은 기록이 갖는다. */
export function regroupedQuota(review: Pick<Partial<Review>, 'regrouped'>, quota: number) { return (review.regrouped ?? []).some(edit => edit.quota === quota) }
/** 수를 적지 않은 건드린 묶음이 시작하는 칸(멤버 중 첫 칸)인지. 수를 적어야 저장할 수 있다. */
export function emptyGroupAt(review: Regrouping, cell: number) {
  return (review.regrouped ?? []).some(edit => edit.members.length > 0 && Math.min(...edit.members) === cell && groupCount(edit.input) === null)
}
/** 대상 칸에서 확인할 값. 다시 묶은 묶음이 정하는 대상만의 수는 뺀다. */
function liveTargetCells(review: Regrouping, target: TargetReview) { return target.cells.filter(cell => !regroupedOwnCount(review, target.cell, cell.field)) }
export type ReviewFilter = 'all' | 'pending' | 'changed' | 'new'
const pendingKinds: [prefix: string, label: string, counted: boolean][] = [['row:', '단지 정하기', false], ['cell:', '값', true], ['target:', '공급대상', true], ['shared:', '함께 쓰는 수', true], ['price:', '단지 화면 가격', false]]
/** 주택형 하나에 남은 확인 항목. pendingItems 순서(편집 영역 순서)를 그대로 따른다. */
export function rowPendingItems(items: PendingItem[], index: number) { return items.filter(item => rowOfReviewId(item.id) === index) }
/** 남은 확인을 종류별로 줄인 설명. 예: '단지 정하기 · 값 2 · 공급대상 1' */
export function pendingSummary(items: PendingItem[]) {
  return pendingKinds.flatMap(([prefix, label, counted]) => {
    const count = items.filter(item => item.id.startsWith(prefix)).length
    return count ? [counted ? `${label} ${count}` : label] : []
  }).join(' · ')
}
export type PendingItem = { id: string; section: ReviewSection }
/** 사람이 아직 판단하지 않은 확인 필요·형식 오류 값. 직접 입력값은 형식이 맞을 때까지 남는다. */
export function pendingCell(cell: Cell) {
  return !cell.locked && (cell.mode === 'manual' ? cell.state === 'invalid' : !cell.reviewed && ['confirm', 'invalid'].includes(cell.extracted.state))
}
/** 칸 하나가 확인 필요인지. needs는 칸끼리 함께 맞춰야 하는 확인(fieldNeeds)이다. 개수·표시·필터가 모두 이 판정을 쓴다. */
export function pendingField(cell: Cell, needs?: Map<string, string>) { return pendingCell(cell) || Boolean(needs?.has(cell.path)) }
/** 필터는 추출 당시 상태로 고정해 값을 고르는 동안 항목이 사라지지 않게 한다. */
export function cellMatches(cell: Cell, filter: ReviewFilter) {
  return filter === 'all' || (filter === 'pending' ? pendingCell(cell) : cell.extracted.state === filter)
}
/** 공급대상 칸 하나에 확인할 것이 남았는지. 공급대상 이름·신청 조건 확인은 그 대상을 처음 쓰는 칸만 갖는다(labelAskedAt). */
export function pendingTarget(review: Pick<Review, 'extraction' | 'labels' | 'rows'> & Partial<Pick<Review, 'complexes' | 'regrouped'>>, target: TargetReview) {
  return pendingOwnTarget(review, target) || pendingLabel(review, target.cell) && labelAskedAt(review, target.cell)
}
/** 대상 칸 자체(수·금액, 비어 있는 다시 묶은 수)에 남은 확인 */
function pendingOwnTarget(review: Regrouping & Pick<Review, 'rows'> & Partial<Pick<Review, 'complexes'>>, target: TargetReview) {
  return liveTargetCells(review, target).some(cell => cell.kind === 'money' ? pendingMoney(review, target.cell, cell.field) : pendingCell(cell)) || emptyGroupAt(review, target.cell)
}
/** PDF 칸의 대상 칸 검토에서 field 칸 */
export function targetCell(review: Pick<Review, 'extraction' | 'rows'>, cell: number, field: string): Cell | undefined {
  return review.rows[review.extraction.sheet.cells[cell].housingType]?.targets.find(target => target.cell === cell)?.cells.find(item => item.field === field)
}
/** 같은 임대조건을 쓰는 칸(자기 포함). 공고문이 여러 대상에 같은 금액을 한 번 적은 경우다. */
export function leaseMates(review: Pick<Review, 'extraction'>, cell: number): number[] {
  return review.extraction.sheet.leaseTerms.find(lease => lease.members.includes(cell))?.members ?? [cell]
}
/**
 * 금액 질문을 함께 묻는 칸(자기 포함). 금액은 공급대상마다 따로 본다. 다만 공고문이 같은 임대조건으로 적은 칸들의 공고문 값과 지금 값이
 * 모두 같으면 같은 판단이라 한 번만 묻고 그 답을 함께 쓴다. 하나라도 다르면 칸마다 묻는다.
 */
export function moneyMates(review: Pick<Review, 'extraction' | 'rows'>, cell: number, field: string): number[] {
  const mates = leaseMates(review, cell)
  const pair = (mate: number) => { const item = targetCell(review, mate, field); return item ? JSON.stringify([item.extracted.value ?? null, item.before ?? null]) : null }
  const own = pair(cell)
  return mates.length > 1 && own !== null && mates.every(mate => pair(mate) === own) ? mates : [cell]
}
/** 금액 칸에 남은 확인. 함께 묻는 칸(moneyMates) 중 확인이 남은 칸들을 화면 순서로 처음 보이는 칸 하나에서만 묻는다. */
export function pendingMoney(review: Pick<Review, 'extraction' | 'rows'> & Partial<Pick<Review, 'complexes'>>, cell: number, field: string) {
  const waiting = moneyMates(review, cell, field).filter(mate => { const item = targetCell(review, mate, field); return item !== undefined && pendingCell(item) })
  return waiting.length > 0 && firstShownCell(review, waiting) === cell
}
/** 칸들 중 화면 순서(단지 묶음 → 주택형 → 공급대상)로 처음 보이는 칸. 여러 칸이 함께 쓰는 답을 그 칸 하나에서만 묻고 저장 오류도 그 칸으로 보낸다. */
export function firstShownCell(review: Pick<Review, 'extraction' | 'rows'> & Partial<Pick<Review, 'complexes' | 'regrouped'>>, cells: number[]): number | undefined {
  for (const index of complexGroups(review).flatMap(group => group.indexes)) {
    const first = review.rows[index]?.targets.find(target => cells.includes(target.cell) && shownTarget(review, target))
    if (first) return first.cell
  }
  return undefined
}
/** 이 칸이 쓰는 공급대상의 이름·신청 조건에 남은 확인. 대상을 쓰는 모든 칸이 같은 답을 공유한다. */
export function pendingLabel(review: Pick<Review, 'extraction' | 'labels'>, cell: number) { return (labelOf(review, cell)?.cells.some(pendingCell) ?? false) || !targetName(review, cell) }
/**
 * 공급대상 이름·신청 조건을 묻는 칸. 한 대상의 이름은 그 대상을 쓰는 칸마다 묻지 않고, 화면 순서로 처음 쓰는 칸에서 한 번만 묻는다.
 * 답은 대상을 쓰는 모든 칸에 함께 적용된다.
 */
export function labelAskedAt(review: Pick<Review, 'extraction' | 'rows'> & Partial<Pick<Review, 'complexes'>>, cell: number) {
  return firstShownCell(review, targetUsers(review, review.extraction.sheet.cells[cell]?.target)) === cell
}
/** 이 공급대상을 쓰는 PDF 칸 */
const targetUsers = (review: Pick<Review, 'extraction'>, target: number | undefined) => review.extraction.sheet.cells.flatMap((item, at) => item.target === target ? [at] : [])
export function pendingPrice(review: Review, index: number) { return housingTypePrice(review, index, linkedHousingType(review, index)).confirm }
/**
 * PDF 단지 이름별 주택형 번호. 처음 나온 단지 순서를 따른다. 공급정보 화면은 이 묶음대로 한 단지씩 보여 준다.
 * 단지 하나만 실린 공고문은 공급표에 단지 열이 없어 이름이 비므로, 저장할 단지가 정해졌으면 그 이름을 보인다.
 */
export function complexGroups(review: Pick<Review, 'extraction'> & Partial<Pick<Review, 'complexes' | 'rows'>>) {
  const groups: { key: string; name: string; indexes: number[] }[] = []
  // 저장할 때와 같은 이름: 공고 단지 이름, 없으면 연결한 단지 이름(assembledSheet)
  const savedName = (index: number) => {
    if (!review.complexes || !review.rows) return ''
    const complex = complexFor({ extraction: review.extraction, complexes: review.complexes, rows: review.rows }, index)
    return complex.complexName || complex.housingComplexName || ''
  }
  review.extraction.sheet.housingTypes.forEach((type, index) => {
    const key = complexKey(type.complexName), group = groups.find(item => item.key === key)
    if (group) group.indexes.push(index); else groups.push({ key, name: key || savedName(index) || complexLabel(key), indexes: [index] })
  })
  return groups
}
/** 확인 항목으로 옮길 곳. 단지 정하기 확인(row:i)은 단지 정하기의 그 단지 줄로 옮긴다. */
export function pendingJumpTarget(id: string, review: Pick<Review, 'extraction'>) { return id.startsWith('row:') ? `complex:${complexKey(review.extraction.sheet.housingTypes[Number(id.slice(4))].complexName)}` : id }
/** 화면에 보이는 순서(공급정보 단지 묶음 → 일정 → 접수처·기본정보)로 남은 확인 항목을 돌려준다. */
/** 주택형 이름이 비어 저장할 수 없는 칸. 적용을 눌러야 하나씩 드러나지 않게 처음부터 확인할 것으로 센다. */
export function blankName(cell: Cell) { const name = savedValue(cell); return cell.field === 'name' && !cell.locked && (typeof name !== 'string' || !name.trim()) }
export function pendingItems(review: Review, workspace?: JsonWorkspace, release?: ReleaseChoice): PendingItem[] {
  const items: PendingItem[] = []
  complexGroups(review).flatMap(group => group.indexes).forEach(index => {
    const row = review.rows[index]
    if (!row || removedType(review, index)) return
    // 편집 영역 순서(단지 → 값 비교 → 공급대상 칸 → 함께 쓰는 수 → 단지 화면 가격)를 따른다.
    if (needsComplex(review, index)) items.push({ id: `row:${index}`, section: 'supply' })
    row.cells.filter(cell => (pendingCell(cell) || blankName(cell)) && !(cell.field === 'count' && typeCountFromGroups(review, index))).forEach(cell => items.push({ id: `cell:${cell.path}`, section: 'supply' }))
    row.targets.forEach((target, at) => { if (shownTarget(review, target) && pendingTarget(review, target)) items.push({ id: `target:${index}:${at}`, section: 'supply' }) })
    review.shared.forEach(entry => { if (sharedRow(review, entry) === index && pendingShared(review, entry) && !regroupedQuota(review, entry.quota)) items.push({ id: `shared:${index}:${entry.quota}`, section: 'supply' }) })
    if (pendingPrice(review, index)) items.push({ id: `price:${index}`, section: 'supply' })
  })
  review.schedules.forEach((schedule, index) => {
    if (pendingSchedule(schedule)) items.push({ id: `schedule:${index}`, section: 'schedule' })
    if (schedule.include) schedule.cells.filter(pendingCell).forEach(cell => items.push({ id: `cell:${cell.path}`, section: 'schedule' }))
  })
  const needs = fieldNeeds(review, workspace, release)
  for (const path of needs.keys()) if (path.startsWith('release:')) items.push({ id: path, section: 'reception' })
  for (const cell of [...receptionCells(review.reception), ...review.metadata].filter(cell => pendingField(cell, needs))) items.push({ id: `cell:${cell.path}`, section: 'reception' })
  return items
}
export function allCells(review: Review) {
  return [...review.metadata, ...review.reception.flatMap(entry => entry.cells), ...review.rows.flatMap(row => [...row.cells, ...row.targets.flatMap(target => target.cells)]),
    ...review.labels.flatMap(entry => entry.cells), ...review.shared.map(entry => entry.cell), ...review.schedules.flatMap(schedule => schedule.cells)]
}
export type PendingChange = { section: '기본정보' | '접수처' | '공급정보' | '일정'; scope: string; cell: Cell }
export type OtherComplex = { key: string; name: string; types: SheetHousingType[]; remove: boolean }
/**
 * 이 PDF에 나오지 않는 단지의 지금 주택형을 단지별로 묶는다. 공고 단지·연결 단지·단지 이름이 PDF 주택형의 단지와 하나도 같지 않은 단지다.
 * 공고문 PDF(종류가 공고문인 첨부)가 여럿인 공고는 단지마다 다른 PDF에 실릴 수 있어 기본은 그대로 두고, 하나뿐이면 PDF가 공고 전체라 기본은 지운다.
 * PDF 단지는 운영자가 단지 정하기에서 고른 결과로 정한다. 단지 이름 없는 PDF 주택형의 단지를 아직 정하지 않았으면 어느 단지인지 몰라
 * 모든 단지를 이 PDF 단지로 본다(그동안은 단지 정하기 때문에 저장할 수 없다).
 */
export function otherComplexes(review: Pick<Review, 'extraction' | 'complexes' | 'rows' | 'removeComplexes'> & Pick<Partial<Review>, 'removedTypes'>, workspace: JsonWorkspace): OtherComplex[] {
  const pdf = review.rows.map((_, index) => complexFor(review, index))
  // 빼 둔 주택형은 저장하지 않아 단지를 정하지 않아도 되므로, 단지를 모르는 PDF 주택형으로 세지 않는다.
  if (pdf.some((complex, index) => !removedType(review, index) && !complexKey(review.extraction.sheet.housingTypes[index].complexName) && complex.housingComplexId === null && complex.announcementComplexId === null)) return []
  const inPdf = (type: SheetHousingType) => pdf.some(complex => complex.announcementComplexId !== null && complex.announcementComplexId === type.announcementComplexId
    || complex.housingComplexId !== null && complex.housingComplexId === type.housingComplexId || complexKey(complex.complexName) !== '' && complexKey(complex.complexName) === complexKey(type.complexName))
  // 신청서 양식·정정 공고 같은 다른 PDF는 단지를 나눠 싣지 않으므로 공고문 PDF만 센다.
  const removeByDefault = readsTypes(review.extraction) && (workspace.detail.attachments ?? []).filter(file => /\.pdf(?:$|[?\s])/i.test(file.fileName) && (file.fileType === 'ANNOUNCEMENT' || file.fileType === '공고문')).length <= 1
  const groups = new Map<string, OtherComplex>()
  for (const type of [...workspace.supply.sheet.housingTypes].sort((left, right) => left.displayOrder - right.displayOrder)) {
    if (inPdf(type)) continue
    const key = type.announcementComplexId !== null ? `a:${type.announcementComplexId}` : `n:${complexKey(type.complexName)}`
    const group = groups.get(key) ?? { key, name: type.complexName || type.housingComplexName || '단지 이름 없음', types: [], remove: review.removeComplexes?.[key] ?? removeByDefault }
    group.types.push(type); groups.set(key, group)
  }
  return [...groups.values()]
}
/**
 * 저장하면 지워지는 지금 공급표 주택형. 이 PDF 단지에서 PDF에 없는 주택형(그대로 두기로 고른 주택형 제외), 빼 둔 PDF 주택형과 짝인 주택형,
 * 지우기로 한 다른 단지의 주택형이다.
 */
export function removedHousingTypes(review: Pick<Review, 'extraction' | 'complexes' | 'rows' | 'removeComplexes' | 'removedTypes' | 'keepTypes' | 'dropTypes'>, workspace: JsonWorkspace) {
  const kept = new Set([...review.rows.flatMap((row, index) => row.existing && !removedType(review, index) ? [row.existing.key] : []), ...keptMissingTypes(review, workspace).map(type => type.key),
    ...otherComplexes(review, workspace).filter(group => !group.remove).flatMap(group => group.types.map(type => type.key))])
  return workspace.supply.sheet.housingTypes.filter(type => !kept.has(type.key))
}
/**
 * 저장하면 공급표가 비거나 확정할 공급표가 없는지. PDF에서 주택형을 읽지 못했어도 이미 확정한 공고의 지금 공급정보가 남으면
 * 일정·접수처만 고쳐 저장할 수 있다.
 */
export function savesNoSupply(review: Review, workspace: JsonWorkspace) {
  if (review.rows.some((_, index) => !removedType(review, index))) return false
  return readsTypes(review.extraction) || workspace.detail.summary.announcement?.releaseStatus === 'UNCONFIRMED'
    || removedHousingTypes(review, workspace).length === workspace.supply.sheet.housingTypes.length
}
/** 이 PDF 단지의 지금 주택형 중 PDF 공급표에 짝이 없는 주택형. 주택형마다 그대로 둘지(keepTypes) 고른다. */
export function missingTypes(review: Pick<Review, 'extraction' | 'complexes' | 'rows' | 'removeComplexes' | 'removedTypes'>, workspace: JsonWorkspace) {
  // PDF에서 주택형을 읽지 못했으면 이은 줄을 삭제해도 잇기 전으로 돌아갈 뿐 지금 주택형까지 지우지 않는다.
  const paired = new Set(review.rows.flatMap((row, index) => row.existing && (removalDeletes(review, [index]) || !removedType(review, index)) ? [row.existing.key] : []))
  const outside = new Set(otherComplexes(review, workspace).flatMap(group => group.types.map(type => type.key)))
  return workspace.supply.sheet.housingTypes.filter(type => !paired.has(type.key) && !outside.has(type.key))
}
/** PDF 공급표에 없지만 그대로 두기로 고른 지금 주택형 */
function keptMissingTypes(review: Pick<Review, 'extraction' | 'complexes' | 'rows' | 'removeComplexes' | 'removedTypes' | 'keepTypes' | 'dropTypes'>, workspace: JsonWorkspace) {
  return missingTypes(review, workspace).filter(type => keepsMissing(review, type.key))
}
/**
 * PDF에서 주택형을 하나라도 읽었는지. 공급표를 읽지 못한 PDF(일정만 고친 정정공고 등)는 지금 단지·주택형이 빠졌다는 근거가 되지 않으므로,
 * 직접 더한 주택형이 있어도 나머지를 지우지 않는다.
 */
export function readsTypes(extraction: Pick<Extraction, 'sheet'>) { return extraction.sheet.housingTypes.some((_, index) => !manualType(extraction, index)) }
/** 이 줄들을 삭제하면 짝인 지금 주택형까지 지우는지 */
export function removalDeletes(review: Pick<Review, 'extraction' | 'rows'>, indexes: number[]) {
  return readsTypes(review.extraction) && indexes.some(index => review.rows[index].existing)
}
/** PDF 공급표에 없는 지금 주택형을 그대로 두는지. PDF에서 주택형을 읽었으면 고른 것만 두고, 읽지 못했으면 지우기로 고른 것만 지운다. */
export function keepsMissing(review: Pick<Review, 'extraction' | 'keepTypes' | 'dropTypes'>, key: string) {
  return readsTypes(review.extraction) ? review.keepTypes?.includes(key) ?? false : !review.dropTypes?.includes(key)
}
export function setMissingKept(review: Review, key: string, keep: boolean): Review {
  const field = readsTypes(review.extraction) ? 'keepTypes' : 'dropTypes', rest = (review[field] ?? []).filter(item => item !== key)
  return { ...review, [field]: keep === (field === 'keepTypes') ? [...rest, key] : rest }
}
/** 직접 더한 주택형인지. 공고문 근거가 없고, 빼면 그대로 빠진다. */
export function manualType(extraction: Pick<Extraction, 'sheet'>, index: number) { return extraction.sheet.housingTypes[index]?.key.startsWith(manualPrefix) ?? false }
const manualPrefix = 'manual:'
/** 저장하면 실제로 바뀌는 값만 영역별로 모은다. 하단의 반영 개수와 영역별 요약에 쓴다. workspace가 있으면 지워질 주택형도 센다. */
export function pendingChanges(review: Review, workspace?: JsonWorkspace): PendingChange[] {
  const changed = (cell: Cell) => cell.selected && !cell.locked && JSON.stringify(cell.before) !== JSON.stringify(cell.value)
  const list = (section: PendingChange['section'], scope: string, cells: Cell[]) =>
    cells.filter(changed).map(cell => ({ section, scope, cell }))
  const removal = (scope: string, cell: Cell): PendingChange => ({ section: '공급정보', scope, cell: { ...cell, value: null, selected: true, locked: false } })
  return [
    ...list('기본정보', '공고', review.metadata),
    ...review.reception.flatMap((entry, index) => {
      if (entry.include) return list('접수처', receptionName(review, index), entry.cells)
      // 뺀 기존 접수처는 저장하면 지워지므로 바뀌는 값으로 센다.
      const name = entry.cells.find(cell => cell.field === 'name')
      return entry.existing !== null && name ? [{ section: '접수처' as const, scope: receptionName(review, index), cell: { ...name, label: '접수처 삭제', value: null, selected: true, locked: false } }] : []
    }),
    ...complexGroups(review).flatMap(({ key, name, indexes }) => {
      const choice = review.complexes[key]
      if (indexes.every(index => removedType(review, index))) return []
      if (choice.chosenFrom == null || choice.chosenFrom === choice.housingComplexId) return []
      const value = choice.housingComplexId
      const extracted = { value, state: 'changed' as const, note: '' }
      const cell: Cell = { path: `complex:${key}`, field: 'housingComplexId', label: '연결 단지', kind: 'text', before: choice.chosenFrom,
        ...extracted, extracted, selected: true, edited: true, reviewed: true, mode: 'manual', locked: false, evidence: null }
      return list('공급정보', name, [cell])
    }),
    ...review.rows.flatMap((row, index) => {
      if (removedType(review, index)) return []
      const scope = rowName(review, index)
      // 다시 묶은 묶음이 수를 정하는 주택형의 모집수와 다시 묶은 묶음에 든 대상만의 수는 저장에 쓰지 않으므로(7단계·5단계) 세지 않는다. 그 변경은 묶음 하나로 센다.
      const cells = typeCountFromGroups(review, index) ? row.cells.filter(cell => cell.field !== 'count') : row.cells
      return [...list('공급정보', scope, cells), ...row.targets.filter(target => shownTarget(review, target)).flatMap(target => list('공급정보', `${scope} / ${targetName(review, target.cell) || '이름 없는 대상'}`, liveTargetCells(review, target)))]
    }),
    ...review.labels.filter(entry => targetUsers(review, entry.target).some(cell => shownTarget(review, { cell }))).flatMap(entry => list('공급정보', `공급대상 ${entry.target + 1}`, entry.cells)),
    // 저장하는 칸이 하나도 남지 않은 묶음(빼 둔 주택형만 든 묶음)은 저장(4·6단계)에서 버리므로 세지 않는다.
    ...review.shared.flatMap(entry => regroupedQuota(review, entry.quota) || !review.extraction.sheet.quotas[entry.quota].members.some(member => shownTarget(review, { cell: member })) ? [] : list('공급정보', entry.cell.label, [entry.cell])),
    // 표에서 다시 묶은 묶음은 칸 검토가 없어, 묶음마다 바뀌는 값 하나로 센다.
    ...(review.regrouped ?? []).flatMap((edit): PendingChange[] => {
      const kept = edit.members.filter(member => shownTarget(review, { cell: member }))
      return kept.length ? [{ section: '공급정보', scope: rowName(review, review.extraction.sheet.cells[Math.min(...kept)].housingType), cell: regroupedCell(edit) }] : []
    }),
    ...workspace ? removedHousingTypes(review, workspace).map(type => removal(`${type.complexName} · ${type.name}`,
      removedCell(type, review.rows.some(row => row.existing?.key === type.key) ? '삭제한 주택형이라 저장하면 지웁니다.' : 'PDF 공급표에 없어 저장하면 지웁니다.'))) : [],
    ...review.schedules.flatMap((schedule, index) => schedule.include ? list('일정', `일정 ${index + 1} · ${shown(schedule.cells.find(cell => cell.field === 'name')?.value)}`, schedule.cells) : []),
  ]
}
/** 다시 묶은 묶음을 반영 목록에 보이는 칸 */
function regroupedCell(edit: RegroupedQuota): Cell {
  const value = groupCount(edit.input), extracted = { value, state: 'changed' as const, note: '표에서 다시 묶은 수입니다.' }
  return { path: `regrouped:${edit.id}`, field: 'count', label: `${edit.kind === 'WINNER' ? '모집' : '예비'} 수 다시 묶음`, kind: 'count', before: null, value, selected: true, edited: true, reviewed: true, mode: 'manual',
    extracted, locked: false, note: extracted.note, state: 'changed', evidence: null }
}
/** 지워질 주택형을 반영 목록에 보이는 칸 */
function removedCell(type: SheetHousingType, note: string): Cell {
  const extracted = { value: null, state: 'changed' as const, note }
  return { path: `removed:${type.key}`, field: 'name', label: '주택형 삭제', kind: 'text', before: type.name, value: null, selected: true, edited: false, reviewed: true, mode: 'extracted',
    extracted, locked: false, note: extracted.note, state: 'changed', evidence: null }
}
/** 저장할 칸. 변경·추가 개수를 센다. */
export function applicableCells(review: Review) {
  return [...review.metadata, ...receptionCells(review.reception), ...review.rows.flatMap(row => [...row.cells, ...row.targets.filter(target => shownTarget(review, target)).flatMap(target => target.cells)]),
    ...review.labels.filter(entry => targetUsers(review, entry.target).some(cell => shownTarget(review, { cell }))).flatMap(entry => entry.cells), ...review.shared.map(entry => entry.cell), ...review.schedules.filter(schedule => schedule.include).flatMap(schedule => schedule.cells)]
}
/** 알림에서 주택형을 부르는 이름. 화면에 없는 순번 대신 표에 보이는 단지와 주택형 이름으로 부른다. */
export function rowName(review: Pick<Review, 'extraction' | 'rows'>, index: number) {
  const type = review.extraction.sheet.housingTypes[index], cell = review.rows[index]?.cells.find(item => item.field === 'name')
  return [complexKey(type?.complexName), String((cell && savedValue(cell)) || type?.name || '이름 없는 주택형')].filter(Boolean).join(' ')
}

/** 새로 만들 단지 주택타입 이름. 한 면적에 주택타입이 여럿이면 첫 표기를 쓰고 끝의 신청자 표기( )·[ ]는 뗀다(서버 newTypeName과 같은 규칙). */
const createdTypeName = (name: string) => withoutApplicant(name.split('·')[0])
/** 이 주택형이 연결할 단지 주택타입의 공고문 이름. 공고문 주택타입이 하나면 그 이름, 아니면 저장할 주택형 표기다. */
export function linkName(review: Pick<Review, 'extraction' | 'rows'>, index: number) {
  const source = review.extraction.sheet.housingTypes[index], house = source.houseTypes.length === 1 ? source.houseTypes[0].name : null
  const cell = review.rows[index].cells.find(item => item.field === 'name'), saved = cell ? savedValue(cell) : null
  return createdTypeName(house ?? (typeof saved === 'string' ? saved : ''))
}
const savedOf = (row: RowReview, field: string) => { const cell = row.cells.find(item => item.field === field); return cell ? savedValue(cell) : null }
/**
 * 주택형 index를 단지 주택타입 typeId에 직접 잇는다. null이면 자동 연결(저장할 때 같은 이름 주택타입, 없으면 새로 만듦)로 되돌린다.
 * 연결이 바뀌면 단지 화면 가격도 다른 주택타입 값이라 고른 가격을 버린다.
 */
export function linkHousingType(review: Review, index: number, typeId: number | null): Review {
  return { ...review, rows: review.rows.map((row, at) => {
    if (at !== index) return row
    const cells = row.cells.map(cell => cell.field === 'housingTypeId' && !cell.locked ? editCell(cell, typeId === null ? '' : String(typeId)) : cell)
    return { ...row, cells, ...(linkedHousingTypeId({ ...row, cells }) !== linkedHousingTypeId(row) ? { priceTarget: undefined } : {}) }
  }) }
}
/** 연결 주택타입 칸에서 고른 주택타입, 아니면 지금 공급표 주택형에 연결된 주택타입. 없으면 null이다. */
export function linkedHousingTypeId(row: RowReview): number | null {
  const id = savedOf(row, 'housingTypeId')
  return typeof id === 'number' ? id : null
}
/**
 * 연결 주택타입을 정하지 않은 주택형이 저장할 때 연결할 단지 주택타입. 같은 단지의 이름이 같은 주택타입이고(namedHousingType),
 * 없으면 null이라 저장할 때 그 이름으로 새로 만든다. 면적만 적힌 표기(26.34)는 나눌 이름이 없어, 이름이 같은 주택타입이 없으면
 * 전용면적이 같은 주택타입이 하나뿐일 때 그것에 잇는다(sameAreaType, 서버 HousingTypeAreas.pick이 면적만 준 행을 잇는 규칙). 단지 '26'(26.34㎡) 옆에
 * 같은 집을 '26.34'로 한 번 더 만들지 않으려는 것이다.
 */
export function expectedHousingType(review: Pick<Review, 'extraction' | 'rows'>, index: number) {
  const row = review.rows[index]
  if (linkedHousingTypeId(row) !== null) return null
  const name = linkName(review, index), area = savedOf(row, 'exclusiveArea')
  const named = namedHousingType(row.candidates, name, area)
  if (named || !areaOnlyTypeName(name)) return named
  // 같은 PDF 단지의 다른 주택형이 그 면적이나 그 주택타입 이름을 쓰면 어느 집인지 알 수 없어 잇지 않는다.
  const complex = complexKey(review.extraction.sheet.housingTypes[index].complexName)
  const others = review.rows.flatMap((other, at) => at !== index && complexKey(review.extraction.sheet.housingTypes[at].complexName) === complex
    ? [{ name: linkName(review, at), exclusiveArea: savedOf(other, 'exclusiveArea') }] : [])
  // 같은 면적 주택타입이 둘 이상이면 다른 행이 쓰는 이름을 뺀 뒤에 하나가 남아도 그것이라 할 수 없으므로, 빼기 전에 하나뿐인지 먼저 본다.
  const sameArea = row.candidates.filter(type => sameAreaValue(type.exclusiveArea, area))
  return sameArea.length === 1 ? sameAreaType(sameArea, area, others) : null
}
/**
 * 연결 주택타입의 후보 정보. 연결을 비워 둔 주택형은 저장할 때 연결할 주택타입이다.
 * 새로 만들 주택타입처럼 연결할 주택타입이 없으면 undefined, 연결했지만 후보에 없어 지금 값을 모르면 null이다.
 */
export function linkedHousingType(review: Pick<Review, 'extraction' | 'rows'>, index: number): MatchingHousingType | null | undefined {
  const row = review.rows[index], id = linkedHousingTypeId(row)
  if (id === null) return expectedHousingType(review, index) ?? undefined
  return row.candidates.find(type => type.id === id) ?? null
}

export type PriceOption = { index: number; label: string; deposit: number; monthlyRent: number }
/**
 * 주택형 기본 임대조건(보증금·월 임대료)으로 쓸 공급대상. 대상의 금액이 모두 있고 하나로 같으면 그 값을 쓰고,
 * 다르면 '일반' 대상을 미리 고른다. '일반'도 없으면 분류가 일반·나군인 대상이 하나일 때 그 대상을, 그것도 아니면 지금 값을 유지하고 관리자가 검토 화면에서 고른다.
 * 지금 값이 이전 PDF 보정에서 관리자가 고른 공고문 값(current)이면, 다른 금액으로 바꾸기 전에 확인 필요(confirm)로 두고 기본은 유지한다.
 * 연결 주택형이 후보에 없어 지금 값을 모르면(current가 null) 확인 없이 덮지 않도록 기본은 유지한다(unknown).
 */
export function housingTypePrice(review: Pick<Review, 'extraction' | 'labels' | 'rows'> & Partial<Pick<Review, 'regrouped'>>, index: number, current?: MatchingHousingType | null): { options: PriceOption[]; chosen: number | null; same: boolean; confirm: boolean; unknown: boolean } {
  const row = review.rows[index]
  const amount = (cells: Cell[], field: string) => {
    const cell = cells.find(item => item.field === field)
    // 금액 칸은 숫자 문자열('41848000')로 들고 있다.
    const value = cell ? savedValue(cell) : null
    const number = typeof value === 'string' && /^\d{1,15}$/.test(value) ? Number(value) : value
    return typeof number === 'number' && Number.isSafeInteger(number) && number >= 0 ? number : null
  }
  const options = row.targets.flatMap((target, at) => {
    if (!shownTarget(review, target)) return []
    const deposit = amount(target.cells, 'rentalDeposit'), monthlyRent = amount(target.cells, 'monthlyRent')
    return deposit === null || monthlyRent === null ? [] : [{ index: at, label: targetName(review, target.cell) || `대상 ${at + 1}`, deposit, monthlyRent }]
  })
  // 금액을 읽지 못한 대상이 있으면 그 대상의 금액을 모르므로 모두 같다고 보지 않는다.
  const same = options.length > 0 && options.length === row.targets.filter(target => shownTarget(review, target)).length && options.every(option => option.deposit === options[0].deposit && option.monthlyRent === options[0].monthlyRent)
  const unknown = current === null
  if (!options.length) return { options, chosen: null, same, confirm: false, unknown }
  if (row.priceTarget !== undefined) {
    const picked = row.priceTarget === null ? -1 : options.findIndex(option => option.index === row.priceTarget)
    return { options, chosen: picked >= 0 ? picked : null, same, confirm: false, unknown }
  }
  const general = options.findIndex(option => option.label.replace(/\s/g, '') === '일반')
  // 이름이 '일반'인 대상이 없으면 분류가 일반(GENERAL)이거나 영구임대 나군(NA_CLASS)인 대상이 하나뿐일 때 그 대상을 제안한다.
  const generalGroup = options.filter(option => { const groups = labelOf(review, row.targets[option.index].cell)?.groups ?? []; return groups.includes('GENERAL') || groups.includes('NA_CLASS') })
  const proposed = same ? 0 : general >= 0 ? general : generalGroup.length === 1 ? options.indexOf(generalGroup[0]) : null
  const option = proposed === null ? null : options[proposed]
  const confirm = option !== null && current?.rentalConditionSource === 'ANNOUNCEMENT'
    && (option.deposit !== current.basicDeposit || option.monthlyRent !== current.basicMonthlyRent)
  return { options, chosen: confirm || unknown ? null : proposed, same, confirm, unknown }
}

/** 관리자가 이 칸의 값을 받아들였는지. 칸이 없거나, 반영을 골랐거나, 현재값과 같으면 받아들인 것이다. */
function acceptedCell(cell: Cell | undefined) { return !cell || cell.selected && !cell.locked || cell.state === 'same' }
const nameKey = (value: unknown) => typeof value === 'string' ? withoutTrailingParentheses(value).normalize('NFKC').replace(/\s+/g, '').toLowerCase() : ''
/** "39(창업인)"처럼 끝 괄호는 공급대상 표기라 주택타입 이름에 넣지 않는다. 넣으면 공고마다 이름이 바뀐다. */
function withoutTrailingParentheses(value: string) {
  let result = value.trim()
  while (result.endsWith(')')) {
    let depth = 0, start = -1
    for (let at = result.length - 1; at >= 0; at--) {
      if (result[at] === ')') depth++
      if (result[at] === '(' && --depth === 0) { start = at; break }
    }
    if (start <= 0) break
    result = result.slice(0, start).trim()
  }
  return result
}
/**
 * 연결한 단지 주택타입에 반영할 공고 값. 이름은 공고문 주택타입이 하나이고(84 = 84A·84B처럼 여럿이면 바꾸지 않는다) 주택형 표기를 받아들였을 때만,
 * 신청형 표기와 다를 때 그 이름으로 바꾼다. 공급면적은 받아들인 값만, 세대수는 공고문의 건설호수다.
 */
function housingTypeValue(review: Review, index: number, rowKey: string): HousingTypeValue | null {
  const row = review.rows[index], source = review.extraction.sheet.housingTypes[index]
  const house = source.houseTypes.length === 1 ? source.houseTypes[0].name : null
  const nameCell = row.cells.find(item => item.field === 'name'), areaCell = row.cells.find(item => item.field === 'supplyArea')
  const renamed = acceptedCell(nameCell) && typeof house === 'string' && house.trim() && !house.includes('·') && nameKey(house) !== nameKey(source.name) ? withoutTrailingParentheses(house) : ''
  const area = areaCell?.selected && !areaCell.locked ? areaCell.value : acceptedCell(areaCell) ? source.supplyArea : null
  const count = source.constructedHouseholdCount
  const price = housingTypePrice(review, index, linkedHousingType(review, index))
  const chosen = price.chosen === null ? null : price.options[price.chosen]
  const value: HousingTypeValue = { rowKey, name: renamed && !areaOnlyTypeName(renamed) ? renamed : null,
    supplyArea: validCellValue('area', area) ? area as number : null,
    householdCount: typeof count === 'number' && Number.isSafeInteger(count) && count >= 0 ? count : null,
    basicDeposit: chosen?.deposit ?? null, basicMonthlyRent: chosen?.monthlyRent ?? null }
  return value.name === null && value.supplyArea === null && value.householdCount === null && chosen === null ? null : value
}

/** 저장할 값. 직접 입력이 형식에 맞지 않거나, 고른 PDF 값이 미확인이면 막는다. */
function savedCell(cell: Cell, reviewId: string) {
  if (cell.field === 'applicationCondition' && cell.mode === 'manual' && cell.value === '') return ''
  if (!cell.locked && cell.mode === 'manual' && !validCellValue(cell.kind, cell.value)) throw new ReviewError(`${cell.label}의 직접 입력값을 확인하거나 기존 값 사용을 선택하세요.`, reviewId)
  if (cell.selected && !cell.locked && (!validCellValue(cell.kind, cell.value) || ['notApplicable', 'unresolved'].includes(cell.state))) throw new ReviewError(`${cell.label}의 값과 근거를 확인하세요.`, reviewId)
  return savedValue(cell)
}
const differs = (cell: Cell, value: unknown) => JSON.stringify(value ?? null) !== JSON.stringify(cell.extracted.value ?? null)
/** 공급표에 쓸 값. 공고문에 없는 값(해당 없음)은 직접 입력하지 않았으면 공고문을 따라 비우고, 그 밖에는 저장값(savedValue)이다. */
const written = (cell: Cell, reviewId: string) => cell.extracted.state === 'notApplicable' && cell.mode !== 'manual' ? cell.extracted.value : savedCell(cell, reviewId)
/**
 * 주택형 모집수 칸이 공고문 값 대신 저장할 값(지금 값 유지·직접 입력). 공고문 값을 그대로 쓰면 undefined다.
 * 저장(7단계)과 같은 판정이라 표가 주택형 전체가 함께 쓰는 수를 저장될 값으로 보인다.
 */
export function keptTypeCount(row: RowReview): number | null | undefined {
  const cell = row.cells.find(item => item.field === 'count')
  if (!cell) return undefined
  const value = sheetValue(cell)
  return differs(cell, value) ? value as number | null : undefined
}
/** 공급표 칸(수·금액)에 저장될 값을 검증 없이 돌려준다. 표가 저장될 값을 그대로 보이는 데 쓴다(written과 같은 규칙). */
export function sheetValue(cell: Cell) { return cell.extracted.state === 'notApplicable' && cell.mode !== 'manual' ? cell.extracted.value : savedValue(cell) }
/**
 * 검토로 저장할 공고 공급표. PDF 공급표가 그 PDF 단지의 공급표를 대신한다: 지금 공급표의 같은 주택형·공급대상·칸은 그 키를 쓰고, 없는 것은 새 키로 더하며,
 * PDF에 없는 지금 주택형은 넣지 않아 저장하면 지워진다. 수량 묶음·임대조건은 PDF 묶음을 그대로 옮긴 뒤, 관리자가 지금 값을 유지하거나
 * 직접 고친 칸만 그 값으로 바꾼다. 이 PDF에 없는 단지 중 그대로 두기로 한 단지는 지금 공급표 그대로 옮긴다(otherComplexes).
 */
export function assembledSheet(review: Review, workspace: JsonWorkspace): SupplySheet {
  const pdf = pdfSheet(review.extraction), current = workspace.supply.sheet, extracted = review.extraction.sheet
  // 공급대상 이름·신청 조건 오류는 화면이 그 대상을 묻는 칸(labelAskedAt)으로 보낸다.
  const firstUse = (target: number) => {
    const cell = firstShownCell(review, targetUsers(review, target))
    if (cell === undefined) return undefined
    const index = extracted.cells[cell].housingType
    return `target:${index}:${review.rows[index].targets.findIndex(item => item.cell === cell)}`
  }
  // 1. 공급대상. 이름·신청 조건이 같아지면 하나로 합치고(분류는 둘을 합친다), 지금 공급표에 표기·신청 조건이 글자 그대로 같은 대상이 있으면 그 키를 쓴다.
  //    서버는 표기 그대로 대상을 짝짓는다. 띄어쓰기·가운뎃점만 다른 표기도 새 대상이라 지금 대상의 키를 쓰면, 그 대상을 그대로 둘 단지가
  //    쓸 때 두 대상이 한 키로 겹친다.
  const targets: SheetTarget[] = [], targetOf = new Map<number, string>()
  for (const entry of review.labels) {
    const reviewId = firstUse(entry.target)
    if (!reviewId) continue
    const labelCell = entry.cells.find(cell => cell.field === 'label')!, conditionCell = entry.cells.find(cell => cell.field === 'applicationCondition')!
    const rawLabel = savedCell(labelCell, reviewId), rawCondition = savedCell(conditionCell, reviewId)
    const label = typeof rawLabel === 'string' ? canonicalTarget(rawLabel) : '', condition = typeof rawCondition === 'string' ? rawCondition.trim() : ''
    if (!label) throw new ReviewError(`${rowName(review, Number(reviewId.split(':')[1]))}: 공급대상 이름을 입력하세요.`, reviewId)
    const value = { label, applicationCondition: condition }
    const merged = targets.findIndex(item => sameTarget(item, value))
    if (merged >= 0) {
      targets[merged] = { ...targets[merged], groups: orderedGroups([...targets[merged].groups, ...entry.groups]) }
      targetOf.set(entry.target, targets[merged].key)
      continue
    }
    const saved = current.targets.find(item => item.label.trim() === label && item.applicationCondition.trim() === condition && !targets.some(used => used.key === item.key))
    const target = { key: saved?.key ?? `new:g${entry.target}`, id: saved?.id ?? null, ...value, groups: entry.groups, displayOrder: targets.length }
    targets.push(target)
    targetOf.set(entry.target, target.key)
  }
  // 2. 주택형. 단지를 정해야 저장한다. 빼 둔 주택형은 저장하지 않는다.
  const housingTypes = review.rows.flatMap((row, index): SheetHousingType[] => {
    if (removedType(review, index)) return []
    const complex = complexFor(review, index), base = `cell:housingTypes[${index}]`
    if (complex.housingComplexId === null) throw new ReviewError(`${rowName(review, index)}의 단지를 단지 정하기에서 정하세요.`, `row:${index}`)
    const value = (field: string) => savedCell(row.cells.find(cell => cell.field === field)!, `${base}.${field}`)
    const name = value('name')
    if (typeof name !== 'string' || !name.trim()) throw new ReviewError(`${rowName(review, index)}: 주택형 표기를 ${row.cells.some(cell => cell.field === 'name' && cell.extracted.value) ? '확인' : '입력'}하세요.`, `${base}.name`)
    const exclusiveArea = value('exclusiveArea') as number | null, supplyArea = value('supplyArea') as number | null
    const selected = row.cells.find(cell => cell.field === 'housingTypeId')!
    if (selected.selected && !selected.locked && selected.value !== null && !row.candidates.some(type => type.id === selected.value)) throw new ReviewError('연결 주택타입이 정한 단지에 없습니다. 주택타입을 다시 고르세요.', `${base}.housingTypeId`)
    const linked = linkedHousingTypeId(row) ?? expectedHousingType(review, index)?.id ?? null
    return [{ ...row.existing ?? { id: null, adminModified: false }, key: row.key, announcementComplexId: complex.announcementComplexId,
      complexName: complex.complexName || complex.housingComplexName || '', housingComplexId: complex.housingComplexId, housingComplexName: complex.housingComplexName,
      housingTypeId: linked, newHousingType: linked === null ? missingHousingType(complex.housingComplexId, row.candidates, linkName(review, index), exclusiveArea, supplyArea) : null,
      name: name.trim(), exclusiveArea, supplyArea, expectedMoveInMonth: value('expectedMoveInMonth') as string | null,
      supplyPnu: complex.supplyPnu, category: complex.category, displayOrder: index }]
  }).map((type, displayOrder) => ({ ...type, displayOrder }))
  // 3. 칸. 지금 주택형에 같은 공급대상 칸이 있으면 그 키를 쓴다.
  const cells: SheetCell[] = [], cellOf = new Map<string, string>()
  for (const [index, row] of review.rows.entries()) {
    let displayOrder = 0
    for (const [at, entry] of row.targets.entries()) {
      if (!shownTarget(review, entry)) continue
      const target = targetOf.get(extracted.cells[entry.cell].target)!
      if (cells.some(cell => cell.housingType === row.key && cell.target === target)) throw new ReviewError(`${rowName(review, index)}: 같은 공급대상이 두 번 있습니다. 공급대상 이름을 고치세요.`, `target:${index}:${at}`)
      const saved = row.existing ? current.cells.find(cell => cell.housingType === row.existing!.key && cell.target === target) : undefined
      const cell = { key: saved?.key ?? `new:c${entry.cell}`, id: saved?.id ?? null, housingType: row.key, target, displayOrder: displayOrder++ }
      cells.push(cell); cellOf.set(pdfKey.cell(entry.cell), cell.key)
    }
  }
  // 저장하지 않는 칸(빼 둔 주택형의 칸 등)은 묶음·임대조건 멤버에서 빠지고, 남은 칸이 그 수를 그대로 쓴다. 멤버가 없어진 묶음·임대조건은 버린다.
  const members = (keys: string[]) => keys.flatMap(key => { const saved = cellOf.get(key); return saved === undefined ? [] : [saved] })
  // 4. PDF 수량 묶음·임대조건을 옮긴다. 운영자가 표에서 다시 묶은 묶음은 그 멤버와 수로 옮기고, 멤버가 없어진 묶음은 옮기지 않는다.
  const regrouped = (['WINNER', 'RESERVE'] as const).flatMap(kind => countGroups(extracted, review.regrouped, kind)).filter(group => group.edit && members(group.members.map(pdfKey.cell)).length > 0)
  const regroupedCount = new Map(regrouped.map(group => {
    const count = groupCount(group.edit!.input), first = Math.min(...group.members.filter(member => shownTarget(review, { cell: member }))), index = extracted.cells[first].housingType
    if (count === null) throw new ReviewError(`${rowName(review, index)}: ${group.members.length > 1 ? '함께 쓰는 수' : '따로 적기로 한 수'}가 비어 있습니다. 수를 적으세요.`, `target:${index}:${review.rows[index].targets.findIndex(item => item.cell === first)}`)
    return [group.id, count]
  }))
  let sheet: SupplySheet = { housingTypes, targets, cells,
    quotas: [...pdf.quotas.flatMap((quota, at) => {
      if (!regroupedQuota(review, at)) return [{ ...quota, key: `new:q${at}`, members: members(quota.members) }]
      const group = regrouped.find(item => item.quota === at)
      return group ? [{ ...quota, key: `new:q${at}`, count: regroupedCount.get(group.id)!, members: members(group.members.map(pdfKey.cell)) }] : []
    }), ...regrouped.filter(group => group.quota === null).map(group => ({ key: `new:r${group.id}`, id: null, kind: group.kind, count: regroupedCount.get(group.id)!,
      members: members(group.members.map(pdfKey.cell)), adminModified: false }))].filter(quota => quota.members.length > 0),
    leaseTerms: pdf.leaseTerms.map((lease, at) => ({ ...lease, key: `new:l${at}`, members: members(lease.members) })).filter(lease => lease.members.length > 0) }
  // 5. 공급대상 칸마다 PDF 값과 다른 저장값(지금 값 유지·직접 입력)을 반영한다. 금액은 칸마다 모아 한 번에 임대조건에 반영한다.
  const leaseEdits = new Map<string, Partial<Record<LeaseField, string | null>>>()
  for (const [index, row] of review.rows.entries()) {
    for (const [at, entry] of row.targets.entries()) {
      if (!shownTarget(review, entry)) continue
      const key = cellOf.get(pdfKey.cell(entry.cell))!
      for (const cell of liveTargetCells(review, entry)) {
        const value = written(cell, `target:${index}:${at}`)
        if (!differs(cell, value)) continue
        const kind = countKind(cell.field)
        if (kind) sheet = setMembersCount(sheet, [key], kind, value as number | null)
        else leaseEdits.set(key, { ...leaseEdits.get(key), [cell.field]: value as string | null })
      }
    }
  }
  sheet = withCellLeases(sheet, leaseEdits)
  // 6. 함께 쓰는 수
  for (const entry of review.shared) {
    if (regroupedQuota(review, entry.quota) || !members(pdf.quotas[entry.quota].members).length) continue
    const value = written(entry.cell, `shared:${sharedRow(review, entry)}:${entry.quota}`), quota = pdf.quotas[entry.quota]
    if (differs(entry.cell, value) && members(quota.members).length) sheet = setMembersCount(sheet, members(quota.members), quota.kind, value as number | null)
  }
  // 7. 주택형 모집수. 다른 묶음은 그대로 두고 모든 칸이 함께 쓰는 모집 수로 맞춘다. 다시 묶은 묶음이 수를 정하는 주택형(typeCountFromGroups)은 건너뛴다.
  for (const [index, row] of review.rows.entries()) {
    if (removedType(review, index) || typeCountFromGroups(review, index)) continue
    const cell = row.cells.find(item => item.field === 'count')!, value = written(cell, `cell:housingTypes[${index}].count`)
    if (!differs(cell, value)) continue
    const typeCells = cellsOf(sheet, row.key).map(item => item.key)
    if (!typeCells.length) throw new ReviewError(`${rowName(review, index)}: 공급대상이 없어 모집수를 저장할 수 없습니다.`, `cell:housingTypes[${index}].count`)
    const whole = wholeTypeQuota(sheet, row.key)
    if (value === null) { if (whole) sheet = setMembersCount(sheet, typeCells, 'WINNER', null); continue }
    const rest = (value as number) - ((housingTypeCount(sheet, row.key) ?? 0) - (whole?.count ?? 0))
    if (rest < 0) throw new ReviewError(`${rowName(review, index)}: 모집수 ${String(value)}세대가 대상별 모집 합보다 작습니다. 대상별 모집이나 모집수를 고치세요.`, `cell:housingTypes[${index}].count`)
    if (whole || rest > 0) sheet = setMembersCount(sheet, typeCells, 'WINNER', rest)
  }
  // 8. 이 PDF에 없는 단지 중 그대로 둘 단지의 주택형을 칸·묶음·임대조건과 함께 옮긴다. 공급대상은 PDF 대상과 같으면 그 대상을 같이 쓴다.
  const others = otherComplexes(review, workspace), outside = new Set(others.flatMap(group => group.types.map(type => type.key)))
  //    이 PDF 단지에서 PDF에 없는 지금 주택형 중 그대로 두기로 고른 주택형도 같이 옮긴다.
  sheet = withKeptTypes(sheet, current, [...others.filter(group => !group.remove).flatMap(group => group.types), ...keptMissingTypes(review, workspace)],
    Math.min(...current.housingTypes.filter(type => !outside.has(type.key)).map(type => type.displayOrder)))
  requireSharedCounts(review, workspace)
  // 9. 같은 단지에 이름이 같은 주택형 줄은 한 주택형으로 합친다. 서버는 한 단지에 주택형(신청형) 이름 하나만 받는다.
  sheet = mergedSameNameTypes(sheet, review)
  // 10. 어느 칸도 쓰지 않는 공급대상은 뺀다.
  const used = new Set(sheet.cells.map(cell => cell.target))
  return { ...sheet, targets: sheet.targets.filter(target => used.has(target.key)) }
}
/** 이름이 같은 두 주택형 줄을 한 주택형으로 볼지: 면적이 같거나 한쪽이 비었고, 연결 주택타입이 같거나 한쪽이 비었다. */
function sameHousingTypeRow(left: Pick<MergeShape, 'exclusiveArea' | 'housingTypeId'>, right: Pick<MergeShape, 'exclusiveArea' | 'housingTypeId'>) {
  return (left.exclusiveArea === null || right.exclusiveArea === null || sameAreaValue(left.exclusiveArea, right.exclusiveArea))
    && (left.housingTypeId === null || right.housingTypeId === null || left.housingTypeId === right.housingTypeId)
}
/** 합칠지 볼 주택형 줄 하나의 모양. place는 공고 단지(없으면 단지 이름), stored는 지금 공급표에 있는 주택형인지다. */
type MergeShape = { index: number; place: string; name: string; exclusiveArea: number | null; housingTypeId: number | null; stored: boolean }
/** 저장할 때 쓰는 값으로 본 주택형 줄의 모양(assembledSheet 2단계와 같은 값) */
function rowMergeShape(review: Review, index: number): MergeShape {
  const row = review.rows[index], complex = complexFor(review, index)
  const value = (field: string) => { const cell = row.cells.find(item => item.field === field); return cell ? savedValue(cell) : null }
  const name = value('name'), area = value('exclusiveArea')
  return { index, place: complex.announcementComplexId !== null ? `ac:${complex.announcementComplexId}` : `name:${complexKey(complex.complexName || complex.housingComplexName)}`,
    name: typeof name === 'string' ? name.trim() : '', exclusiveArea: typeof area === 'number' ? area : null,
    housingTypeId: linkedHousingTypeId(row) ?? expectedHousingType(review, index)?.id ?? null, stored: row.existing?.id != null }
}
/**
 * 저장할 때 한 주택형으로 합칠 줄: 합쳐지는 줄 순번 → 남는 줄 순번. 같은 단지·같은 이름 줄을 차례로 보며, 지금까지 합친 모양(면적·연결 주택타입)과
 * 맞는 묶음에 넣고 없으면 새 묶음을 만든다. 지금 공급표에 있는 줄을 먼저 보아 그 줄이 남게 하고, 그런 줄 둘은 한 묶음에 넣지 않는다.
 * 이름만 같고 면적이나 연결이 다른 줄(39.64㎡·39.94㎡ 두 39형)은 다른 묶음이라 합치지 않는다. 빼 둔 줄은 보지 않는다.
 */
export function sameNameMerges(review: Review, indexes: number[] = review.rows.map((_, index) => index)): Map<number, number> {
  const shapes = indexes.filter(index => !removedType(review, index)).map(index => rowMergeShape(review, index)).filter(shape => shape.name)
  const groups: { keep: MergeShape; shape: Pick<MergeShape, 'exclusiveArea' | 'housingTypeId'>; members: number[] }[] = []
  for (const shape of [...shapes.filter(item => item.stored), ...shapes.filter(item => !item.stored)]) {
    const group = groups.find(item => item.keep.place === shape.place && item.keep.name === shape.name && !(item.keep.stored && shape.stored) && sameHousingTypeRow(item.shape, shape))
    if (!group) { groups.push({ keep: shape, shape: { exclusiveArea: shape.exclusiveArea, housingTypeId: shape.housingTypeId }, members: [] }); continue }
    group.members.push(shape.index)
    group.shape = { exclusiveArea: group.shape.exclusiveArea ?? shape.exclusiveArea, housingTypeId: group.shape.housingTypeId ?? shape.housingTypeId }
  }
  return new Map(groups.flatMap(group => group.members.map(member => [member, group.keep.index] as const)))
}
/**
 * 이 검토의 주택형 줄 중 같은 단지·같은 이름인 줄을 한 주택형으로 합친다(sameNameMerges). 공고문은 주택형 하나를 공급대상마다 한 줄씩
 * 적기도 하고, 운영자도 대상마다 줄을 더할 수 있어서다. 뒤 줄의 칸은 키 그대로 남는 주택형으로 옮겨 수 묶음·임대조건이 그 칸을 계속 가리킨다.
 * 같은 대상이 두 줄에 있으면 어느 수·금액인지 몰라 그 줄을 고치게 한다.
 */
function mergedSameNameTypes(sheet: SupplySheet, review: Review): SupplySheet {
  const plan = sameNameMerges(review)
  if (!plan.size) return sheet
  const typeOf = (index: number) => sheet.housingTypes.find(type => type.key === review.rows[index].key)
  const into = new Map<string, SheetHousingType>(), rowOf = new Map<string, number>()
  for (const [index, keepIndex] of plan) {
    const type = typeOf(index), keep = typeOf(keepIndex)
    if (!type || !keep) continue
    into.set(type.key, keep); rowOf.set(type.key, index)
  }
  const merged = new Map<string, SheetHousingType>()
  for (const [key, keep] of into) {
    const type = sheet.housingTypes.find(item => item.key === key)!, base = merged.get(keep.key) ?? keep
    merged.set(keep.key, { ...base, exclusiveArea: base.exclusiveArea ?? type.exclusiveArea, supplyArea: base.supplyArea ?? type.supplyArea,
      expectedMoveInMonth: base.expectedMoveInMonth ?? type.expectedMoveInMonth, housingTypeId: base.housingTypeId ?? type.housingTypeId,
      newHousingType: (base.housingTypeId ?? type.housingTypeId) === null ? base.newHousingType ?? type.newHousingType : null })
  }
  const cells: SheetCell[] = []
  for (const cell of sheet.cells) {
    const keep = into.get(cell.housingType)
    if (!keep) { cells.push(cell); continue }
    if (cells.some(item => item.housingType === keep.key && item.target === cell.target) || sheet.cells.some(item => item.housingType === keep.key && item.target === cell.target)) {
      const index = rowOf.get(cell.housingType)!
      throw new ReviewError(`${rowName(review, index)}: 같은 이름의 주택형 줄에 같은 공급대상이 또 있습니다. 한 줄의 공급대상을 고치거나 삭제하세요.`, `row:${index}`)
    }
    cells.push({ ...cell, housingType: keep.key })
  }
  const order = new Map<string, number>()
  return { ...sheet,
    housingTypes: sheet.housingTypes.filter(type => !into.has(type.key)).map(type => merged.get(type.key) ?? type).map((type, displayOrder) => ({ ...type, displayOrder })),
    // 합친 주택형의 칸만 남는 줄의 칸 다음 순서로 다시 센다.
    cells: cells.map(cell => {
      if (!merged.has(cell.housingType)) return cell
      const at = order.get(cell.housingType) ?? 0
      order.set(cell.housingType, at + 1)
      return { ...cell, displayOrder: at }
    }) }
}
/**
 * 칸마다 고른 금액(edits)을 임대조건에 반영한다. 금액은 공급대상마다 따로 보므로, 공고문이 한 임대조건으로 적은 칸들이라도 저장할 금액이
 * 갈라지면 금액이 같은 칸끼리 임대조건을 나눈다. 세 금액이 모두 빈 칸은 임대조건에서 빼고, 임대조건이 없던 칸은 새 임대조건을 만든다.
 */
function withCellLeases(sheet: SupplySheet, edits: Map<string, Partial<Record<LeaseField, string | null>>>): SupplySheet {
  if (!edits.size) return sheet
  const leased = new Set(sheet.leaseTerms.flatMap(lease => lease.members))
  const sources: SheetLeaseTerms[] = [...sheet.leaseTerms, ...[...edits.keys()].filter(cell => !leased.has(cell))
    .map(cell => ({ key: newKey(), id: null, rentalDeposit: null, monthlyRent: null, convertedDeposit: null, members: [cell], adminModified: false }))]
  return { ...sheet, leaseTerms: sources.flatMap(lease => {
    const parts = new Map<string, { amounts: Pick<SheetLeaseTerms, LeaseField>; members: string[] }>()
    for (const member of lease.members) {
      const amounts = { rentalDeposit: lease.rentalDeposit, monthlyRent: lease.monthlyRent, convertedDeposit: lease.convertedDeposit, ...edits.get(member) }
      if (leaseFields.every(field => amounts[field] === null)) continue
      const id = JSON.stringify(leaseFields.map(field => amounts[field])), part = parts.get(id)
      if (part) part.members.push(member)
      else parts.set(id, { amounts, members: [member] })
    }
    return [...parts.values()].map((part, at) => ({ ...lease, ...part.amounts, key: at === 0 ? lease.key : `${lease.key}-${String(at)}`, id: at === 0 ? lease.id : null, members: part.members }))
  }) }
}
/**
 * 지금 공급표의 주택형(kept)을 칸·묶음·임대조건과 함께 sheet에 더한다. 옮기는 칸은 지금 공급대상에 두어 서버가 같은 칸으로 짝짓게 한다.
 * PDF가 그 대상의 표기를 바꿨으면 지금 대상을 저장된 순서 그대로 따로 보낸다(1단계가 표기가 다른 PDF 대상에 새 키를 주므로 키가 겹치지 않는다).
 * 함께 쓰는 수는 멤버가 모두 옮기는 칸일 때만 옮긴다. 이 PDF 단지 칸과 함께 묶인 수는 어느 쪽 몫인지 몰라 저장을 막는다. 임대조건은 칸마다 같은 금액이라 옮기는 칸만 나눠 옮긴다.
 * 순서는 지금 공급표에서 이 PDF 단지의 첫 주택형(first, 없으면 Infinity)보다 앞에 있던 주택형은 PDF 주택형 앞에, 나머지는 뒤에 둔다.
 */
function withKeptTypes(sheet: SupplySheet, current: SupplySheet, kept: SheetHousingType[], first: number): SupplySheet {
  if (!kept.length) return sheet
  const types = new Set(kept.map(type => type.key)), cells = current.cells.filter(cell => types.has(cell.housingType)), cellKeys = new Set(cells.map(cell => cell.key))
  const targets = [...sheet.targets], targetOf = new Map<string, string>()
  for (const cell of cells) {
    if (targetOf.has(cell.target)) continue
    const saved = current.targets.find(target => target.key === cell.target)!
    let target = targets.find(item => item.key === saved.key)
    if (!target) { target = saved; targets.push(target) }
    targetOf.set(cell.target, target.key)
  }
  const quotas = current.quotas.flatMap(item => {
    const members = item.members.filter(member => cellKeys.has(member))
    if (members.length && members.length < item.members.length) {
      const name = kept.find(type => cells.some(cell => cell.housingType === type.key && members.includes(cell.key)))?.complexName || '그대로 둘 단지'
      throw new ReviewError(`${name}의 수가 다른 단지와 함께 묶여 있어 그대로 둘 수 없습니다. 함께 모집하는 주택형을 모두 잇거나, 이 PDF에 없는 단지 안내에서 그 단지를 지우기로 고르세요.`, 'notices')
    }
    return members.length ? [item] : []
  })
  const leaseTerms = current.leaseTerms.map(lease => ({ ...lease, members: lease.members.filter(member => cellKeys.has(member)) })).filter(lease => lease.members.length)
  const housingTypes = [...kept.filter(type => type.displayOrder < first), ...sheet.housingTypes, ...kept.filter(type => type.displayOrder >= first)]
    .map((type, displayOrder) => ({ ...type, displayOrder }))
  return { housingTypes, targets, cells: [...sheet.cells, ...cells.map(cell => ({ ...cell, target: targetOf.get(cell.target)! }))],
    quotas: [...sheet.quotas, ...quotas], leaseTerms: [...sheet.leaseTerms, ...leaseTerms] }
}
/** 미확정 공고를 보정과 함께 공개할 때 정하는 공급·모집 유형. 미확정 공고는 보정을 적용하면 곧바로 공개한다. */
export type ReleaseChoice = { rentalType: string; recruitmentType: string }
export function assembleReview(review: Review, workspace: JsonWorkspace, evidence: { reason: string; sourceUrl: string; sourcePage: string | null }, release?: ReleaseChoice): JsonUpdateInput {
  const sheet = assembledSheet(review, workspace)
  const housingTypeValues = sheet.housingTypes.flatMap(type => {
    const index = review.rows.findIndex(row => row.key === type.key)
    if (index < 0 || type.housingTypeId === null && !type.newHousingType) return []
    const value = housingTypeValue(review, index, type.key)
    return value ? [value] : []
  })
  const announcement: JsonObject = Object.fromEntries(['name', 'rentalType', 'recruitmentType', 'agencyCode', ...metadataFields.map(([field]) => field)].map(field => [field, workspace.detail.data[field] ?? null]))
  applyCells(announcement, review.metadata, metadataFields)
  const [need] = fieldNeeds(review, release ? workspace : undefined, release)
  if (need) throw new ReviewError(need[1], need[0].startsWith('release:') ? need[0] : `cell:${need[0]}`)
  const receptionPlaces = assembledReceptionPlaces(review.reception, workspace)
  const document: ExtractedAnnouncement = { schemaVersion: 'admin-announcement-import/v1', source: { originalUrl: workspace.detail.data.originalUrl, sourceDocumentId: workspace.detail.sourceIdentifier, extractedAt: new Date().toISOString() },
    announcement, receptionPlaces, schedules: [], attachments: [], unresolvedFields: [] }
  const schedules: JsonUpdateInput['schedules'] = [], used = new Set<number>()
  for (const [index, entry] of review.schedules.entries()) {
    if (!entry.include) continue
    const destinations: (number | null)[] = entry.proposal.existingIds.length ? entry.proposal.existingIds : [null]
    for (const id of destinations) {
      if (id !== null && used.has(id)) throw new ReviewError('같은 일정을 두 번 고칠 수 없습니다.', `schedule:${index}`)
      if (id !== null) used.add(id)
      const before = workspace.events.find(event => event.id === id)
      const after = Object.fromEntries(scheduleFields.map(([field]) => [field, before?.data[field] ?? null]))
      applyCells(after, entry.cells, scheduleFields)
      if (entry.cells.some(cell => !validCellValue(cell.kind, after[cell.field]))) throw new ReviewError('일정 유형·이름·시작·종료를 확인하세요. 미확인 일정은 제외하세요.', `schedule:${index}`)
      if (String(after.endAt) < String(after.startAt)) throw new ReviewError('일정 종료가 시작보다 빠릅니다.', `schedule:${index}`)
      schedules.push({ inputIndex: document.schedules.length, existingId: id }); document.schedules.push(after)
    }
  }
  const fields = [...review.metadata.filter(cell => cell.selected && !cell.locked).map(cell => cell.field),
    ...JSON.stringify(receptionPlaces) === JSON.stringify(currentReceptionPlaces(workspace).map(place => receptionPlaceShape(place))) ? [] : ['receptionPlaces']]
  for (const field of ['rentalType', 'recruitmentType'] as const) {
    if (release?.[field]) { announcement[field] = release[field]; fields.push(field) }
  }
  return { snapshotToken: workspace.snapshotToken, document, fields, schedules, attachments: [],
    correction: { operationId: crypto.randomUUID(), snapshotToken: workspace.supply.snapshotToken, sheet: { ...toSheetInput(sheet), ...pdfComplexes(review) }, ...evidence }, housingTypeValues, ...release ? { publish: true } : {} }
}

/** 단지 찾기가 정한 PDF 단지 이름·공고문 주소·세대수. 서버는 이 저장으로 같은 이름의 공고 단지를 새로 만들 때만 쓴다. */
function pdfComplexes(review: Pick<Review, 'resolutions'>): { complexes?: NonNullable<ReturnType<typeof toSheetInput>['complexes']> } {
  const named = (review.resolutions?.complexes ?? []).flatMap(item => item.name?.trim() ? [{ name: item.name.trim(), roadAddress: item.address, totalHouseholdCount: item.totalHouseholdCount }] : [])
  const complexes = named.filter((item, at) => named.findIndex(other => other.name === item.name) === at)
  return complexes.length ? { complexes } : {}
}
/**
 * 서버 요청값 검증(400)이 돌려준 공급표 경로(correction.sheet.housingTypes[3].name, correction.sheet.cells[5].target)를 주택형 이름으로 바꿔 알리고
 * 그 주택형으로 옮긴다. 요청의 순서는 화면 순서와 다를 수 있어 키로 찾는다. 찾지 못한 경로는 그대로 보인다.
 */
export function serverFieldsError(review: Review, input: Pick<JsonUpdateInput, 'correction'>, fields: Record<string, string>) {
  let reviewId: string | null = null
  const sheet = input.correction.sheet
  const lines = Object.entries(fields).map(([field, reason]) => {
    const match = /(?:^|\.)correction\.sheet\.(housingTypes|cells|targets|quotas|leaseTerms)\[(\d+)\]\.?(.*)$/.exec(field)
    if (!match) return `${field}: ${reason}`
    const [, list, position, rest] = match, at = Number(position)
    if (list === 'targets') return `공급대상 '${sheet.targets[at]?.label || '이름 없음'}': ${reason}`
    const cellKey = list === 'cells' ? sheet.cells[at]?.key : list === 'quotas' ? sheet.quotas[at]?.members[0] : list === 'leaseTerms' ? sheet.leaseTerms[at]?.members[0] : undefined
    const typeKey = list === 'housingTypes' ? sheet.housingTypes[at]?.key : sheet.cells.find(cell => cell.key === cellKey)?.housingType
    const index = review.rows.findIndex(row => row.key === typeKey)
    if (index < 0) return `${field}: ${reason}`
    reviewId ??= `row:${index}`
    const what = list === 'housingTypes' ? rest ? ` ${typeFields.find(([name]) => name === rest)?.[1] ?? rest}` : '' : list === 'quotas' ? ' 모집·예비 수' : list === 'leaseTerms' ? ' 임대조건' : ' 공급대상 칸'
    return `${rowName(review, index)}${what}: ${reason}`
  })
  return { message: `서버가 요청값을 받지 않았습니다. ${lines.join(' / ')}`, reviewId }
}

export function remapSchedule(review: Review, index: number, ids: number[], workspace: JsonWorkspace): ScheduleReview {
  const old = review.schedules[index]
  const values = cells(review.extraction, `schedules[${index}]`, scheduleFields, review.extraction.schedules[index], workspace.events.find(event => event.id === ids[0])?.data)
  return { ...old, proposal: { ...old.proposal, existingIds: ids }, cells: values.map(cell => {
    const previous = old.cells.find(item => item.path === cell.path)
    return preserveCellChoice(cell, previous)
  }) }
}

/**
 * 최신 공고 값으로 검토를 다시 만들고 관리자가 고른 것을 이어받는다. 칸 선택은 같은 경로의 칸에, 단지 정하기에서 고른 단지는
 * 그사이 단지가 정해지지 않은 묶음에 다시 넣는다. 단지 화면 가격 선택은 연결 주택타입이 그대로일 때만 이어받는다.
 */
export function rebaseReview(previous: Review, workspace: JsonWorkspace, housing: HousingCandidates): Review {
  // 직접 이은 짝은 추출 결과에 없으므로 이어받는다. 이름으로만 다시 찾으면 짝이 풀려 같은 주택형이 두 번 저장된다.
  const paired = new Map(previous.rows.flatMap((row, index) => row.existing && manualType(previous.extraction, index) ? [[index, row.existing.key] as const] : []))
  const chosen = new Map(previous.rows.flatMap((row, index) => {
    const typeId = linkedHousingTypeId(row)
    return typeId !== null && manualType(previous.extraction, index) ? [[index, typeId] as const] : []
  }))
  let next = createReview(previous.extraction, workspace, housing, previous.resolutions, paired, chosen)
  for (const [key, complex] of Object.entries(previous.complexes)) {
    if (!complex.chosen || complex.housingComplexId === null) continue
    const current = next.complexes[key]
    const indexes = next.rows.flatMap((_, i) => complexKey(next.extraction.sheet.housingTypes[i].complexName) === key ? [i] : [])
    if (!current || !indexes.length) continue
    // 동시 수정으로 다른 단지에 연결됐다면 최신 연결을 우선한다. 고른 단지에서 온 짝(pairLinkedTypes)은 아래에서 다시 짝짓는다.
    if (indexes.some(i => next.rows[i].existing?.housingComplexId !== previous.rows[i].existing?.housingComplexId
      && (next.rows[i].existing || previous.rows[i].existing?.housingComplexId !== complex.housingComplexId))) continue
    if (current.housingComplexId !== (complex.chosenFrom ?? null)) continue
    next = pairLinkedTypes(decideComplex(next, key, { ...complex, announcementComplexId: current.announcementComplexId, complexName: current.complexName || complex.complexName },
      housing[complex.housingComplexId] ?? previous.rows[indexes[0]].candidates), key, workspace)
  }
  const oldCells = new Map(allCells(previous).map(cell => [cell.path, cell]))
  const retain = (cell: Cell): Cell => preserveCellChoice(cell, oldCells.get(cell.path))
  next.metadata = next.metadata.map(retain)
  // 빼기 선택은 같은 접수처에만 이어받는다. PDF 접수처는 PDF 순번, PDF에 없는 지금 접수처는 그때 본 이름·방식이 같아야 한다(순번은 그사이 바뀔 수 있다).
  const identity = (entry: ReceptionReview) => entry.extracted !== null ? `pdf:${entry.extracted}`
    : `current:${['name', 'method'].map(field => String(entry.cells.find(cell => cell.field === field)?.before ?? '')).join('|')}`
  next.reception = next.reception.map(entry => ({ ...entry, cells: entry.cells.map(retain),
    include: previous.reception.find(old => identity(old) === identity(entry))?.include ?? entry.include }))
  next.rows = next.rows.map((row, index) => {
    const old = previous.rows[index]
    const sameComplex = complexFor(previous, index).housingComplexId === complexFor(next, index).housingComplexId
    const kept: RowReview = { ...row, cells: row.cells.map(cell => cell.kind === 'housingType' && !sameComplex ? cell : retain(cell)), targets: row.targets.map(target => ({ ...target, cells: target.cells.map(retain) })) }
    return old && sameComplex && linkedHousingTypeId(kept) === linkedHousingTypeId(old) ? { ...kept, priceTarget: old.priceTarget } : kept
  })
  // 분류는 관리자가 이 화면에서 고친 것만 이어받는다. 고치지 않았으면 최신 공급표의 분류를 따른다.
  next.labels = next.labels.map(entry => {
    const old = previous.labels.find(item => item.target === entry.target)
    return { ...entry, cells: entry.cells.map(retain), ...(old?.groupsEdited ? { groups: old.groups, groupsEdited: true } : {}) }
  })
  next.shared = next.shared.map(entry => ({ ...entry, cell: retain(entry.cell) }))
  next.schedules = next.schedules.map((schedule, index) => {
    const old = previous.schedules[index]
    // 답하지 않은 확인은 이어받을 결정이 없다. 이제 묻지 않아도 되는 일정을 '적용 안 함'으로 남기지 않고 새 제안을 따른다.
    const settled = old.proposal.needsConfirmation && !schedule.proposal.needsConfirmation
    const unlinked = schedule.proposal.needsConfirmation && !schedule.proposal.existingIds.length && old.proposal.existingIds.length
    if (!old.reviewed && (settled || unlinked)) return { ...schedule, cells: schedule.cells.map(retain) }
    schedule = remapSchedule(next, index, old.proposal.existingIds.filter(id => workspace.events.some(event => event.id === id)), workspace)
    return { ...schedule, include: old.include, reviewed: old.reviewed, cells: schedule.cells.map(retain) }
  })
  if (previous.removeComplexes) next.removeComplexes = previous.removeComplexes
  // 같은 추출 결과로 다시 만들어 칸 번호가 같으므로 다시 묶은 기록을 그대로 이어받는다.
  if (previous.regrouped) next.regrouped = previous.regrouped
  if (previous.removedTargets) next.removedTargets = previous.removedTargets
  if (previous.acknowledgedChecks) next.acknowledgedChecks = previous.acknowledgedChecks
  if (previous.removedTypes) next.removedTypes = previous.removedTypes
  if (previous.keepTypes) next.keepTypes = previous.keepTypes
  if (previous.dropTypes) next.dropTypes = previous.dropTypes
  return next
}

type Status = { label: string; tone: 'error' | 'warning' | 'pending' | 'muted' | 'done' }
/** 주택형 상태. 확인 필요 → 주택타입 미연결 → 준비됨 순서로 하나만 보인다. */
export function rowStatus(review: Review, index: number, pendingCells: boolean): Status {
  if (needsComplex(review, index) || pendingCells) return { label: '확인 필요', tone: 'pending' }
  // 전용면적이 있으면 저장할 때 같은 이름 주택타입에 잇거나 새로 만들므로, 연결할 주택타입도 면적도 없을 때만 알린다.
  const area = savedOf(review.rows[index], 'exclusiveArea')
  if (linkedHousingTypeId(review.rows[index]) === null && !expectedHousingType(review, index) && !(typeof area === 'number' && area > 0)) return { label: '주택타입 미연결', tone: 'warning' }
  return { label: '준비됨', tone: 'done' }
}

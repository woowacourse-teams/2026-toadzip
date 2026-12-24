import { complexesInLines, withComplexNames } from './complexNames'
import { isRecord } from '../management/managementContract'
import type { JsonObject } from '../announcement-json/api'
import { extractedGroups, type TargetGroup } from '../supply/targetGroups'

export type ExtractionNote = { path: string; reason: string }
export type Evidence = { path: string; page: number; quote: string }
/** 공고문 단지 개요. 단지를 찾거나 새로 등록할 때 쓰며, 없거나 형식이 틀리면 비워 둔다. */
export type ExtractedComplex = { name: string; address: string | null; totalHouseholdCount: number | null; parkingCount: number | null }
/**
 * 공고문 공급표의 주택형(신청형). houseTypes는 이 주택형 하나가 단지 주택타입 여럿을 함께 모집할 때(84 = 84A·84B)의 주택타입 목록이다.
 * 공급면적은 공고문 값, 없으면 전용 + 공용이다. givenSupplyArea는 공고문에 적힌 공급면적이다.
 */
export type SheetSourceType = { key: string; complexName: string | null; name: string | null; exclusiveArea: number | null; commonArea: number | null
  supplyArea: number | null; givenSupplyArea: number | null; constructedHouseholdCount: number | null; expectedMoveInMonth: string | null
  houseTypes: { name: string | null; exclusiveArea: number | null; supplyArea: number | null }[]
  /** 단지명을 공고문 표의 윗줄에서 이어받았다. 사람이 대조할 수 있게 검산에 알린다. */
  complexNameAbove?: boolean }
/** 공급대상. 표기를 원문에서 확인하지 못하면 label이 빈 문자열이다. 신청 조건이 없으면 빈 문자열이다. groups는 AI 워커가 표기에서 읽은 분류다. */
export type SheetSourceTarget = { key: string; label: string; applicationCondition: string; groups: TargetGroup[] }
/** 칸은 주택형 × 공급대상이다. 경로 cells[n]의 n이 이 목록의 순번이다. */
export type SheetSourceCell = { housingType: number; target: number }
/** members는 칸 순번이다. 칸 하나만이면 그 대상만의 수, 여럿이면 함께 쓰는 수다. */
export type SheetSourceQuota = { kind: 'WINNER' | 'RESERVE'; count: number; members: number[] }
export type SheetSourceLease = { rentalDeposit: string | null; monthlyRent: string | null; convertedDeposit: string | null; members: number[] }
export type ExtractedSheet = { housingTypes: SheetSourceType[]; targets: SheetSourceTarget[]; cells: SheetSourceCell[]; quotas: SheetSourceQuota[]; leaseTerms: SheetSourceLease[] }
export type Extraction = {
  announcement: JsonObject
  /** 공고문 순서의 접수처(인터넷 접수, 현장 접수처 여러 곳). 접수처를 한 곳만 내던 예전 응답은 한 곳으로 읽는다. */
  receptionPlaces: JsonObject[]
  complexes: ExtractedComplex[]
  /** 공고 공급표. 미확인·근거 경로는 공급표 경로(quotas[2].count, cells[3].reserve 등)다. */
  sheet: ExtractedSheet
  schedules: JsonObject[]
  unresolved: ExtractionNote[]
  notApplicable: ExtractionNote[]
  evidence: Evidence[]
  /** 합계·면적 검산에서 다르게 나온 항목. 저장을 막지 않고 확인할 내용으로 보여 준다. */
  checks: string[]
  /** 날짜 없이 개별안내한 일정(notApplicable의 path "schedules")의 이유. 받은 일정 값에는 적용하지 않는다. */
  undatedSchedules: string[]
}
type ReadFailure = { ok: false; error: string; repairs: string[] }
export type ReadResult = { ok: true; value: Extraction; repairs: string[] } | ReadFailure
type DocumentResult = { ok: true; value: JsonObject; repairs: string[] } | ReadFailure

const jsonEscapes = new Set(['"', '\\', '/', 'b', 'f', 'n', 'r', 't', 'u'])
// 채팅 화면에서 복사하면 공백이 &#x20; 같은 HTML 문자 코드로 붙어 오는 경우가 있다.
const whitespaceEntities = /(?:&#[xX]0*(?:20|[aA]0|9|[aAdD]);|&#0*(?:32|160|9|10|13);|&nbsp;)+/g
const maximumBytes = 1_000_000

/** AI 추출 응답에서 JSON 객체를 읽는다. 값은 바꾸지 않고 형식 문제만 고치며 고친 내용을 모두 돌려준다. */
export function readExtraction(text: string): ReadResult {
  const document = readExtractionDocument(text)
  if (!document.ok) return document
  const shape = extraction(document.value)
  if (typeof shape === 'string') return { ok: false, error: shape, repairs: document.repairs }
  return { ok: true, value: shape, repairs: document.repairs }
}

/** 원문 교정도 같은 크기 제한·금액 정밀도 보존을 거친 JSON을 사용한다. */
export function readExtractionDocument(text: string): DocumentResult {
  const repairs: string[] = []
  let source = text.replace(/^﻿/, '').trim()
  if (!source) return { ok: false, error: '추출 결과가 비어 있습니다. 다시 추출하세요.', repairs }
  if (new TextEncoder().encode(source).length > maximumBytes) {
    return { ok: false, error: '응답이 UTF-8 기준 1MB를 넘습니다. 한 공고의 응답만 붙여넣어 주세요.', repairs }
  }
  if (source.startsWith('```')) {
    source = source.replace(/^```[a-zA-Z]*\s*/, '').replace(/```\s*$/, '').trim()
    repairs.push('코드 블록 표시(```)를 걷어냈습니다.')
  }
  const first = source.indexOf('{')
  const last = source.lastIndexOf('}')
  if (first < 0 || last < first) return { ok: false, error: 'JSON 객체({ … })를 찾지 못했습니다. 응답 전체를 다시 복사해 주세요.', repairs }
  if (first > 0 || last < source.length - 1) {
    source = source.slice(first, last + 1)
    repairs.push('JSON 앞뒤의 설명 문장을 걷어냈습니다.')
  }
  let entities = 0
  // 따옴표 옆이면 값의 앞뒤 공백이거나 JSON 사이 공백이라 지우고, 그 밖에는 공백 한 칸으로 바꾼다.
  source = source.replace(whitespaceEntities, (match: string, offset: number, whole: string) => {
    entities += 1
    return whole[offset - 1] === '"' || whole[offset + match.length] === '"' ? '' : ' '
  })
  if (entities) repairs.push(`HTML 공백 문자 코드(&#x20; 등) ${entities}곳을 공백으로 고쳤습니다.`)
  const dropped = new Map<string, number>()
  source = source.replace(/\\(.)/gs, (match, character: string) => {
    if (jsonEscapes.has(character)) return match
    dropped.set(character, (dropped.get(character) ?? 0) + 1)
    return character
  })
  for (const [character, count] of dropped) repairs.push(`잘못된 이스케이프 \\${character} ${count}곳을 ${character}로 고쳤습니다.`)
  // 18자리 금액이 JS 숫자로 반올림되지 않도록 파싱 전에 문자열로 바꾼다.
  const exact = source.replace(/("(?:rentalDeposit|monthlyRent|convertedDeposit)"\s*:\s*)(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)(?=\s*[,}\]])/g, '$1"$2"')
  let value: unknown
  try {
    value = JSON.parse(exact)
  } catch (cause) {
    const message = cause instanceof Error ? cause.message : String(cause)
    const position = Number(/position (\d+)/.exec(message)?.[1])
    const near = Number.isFinite(position) ? ` ${position}번째 글자 근처: “${source.slice(Math.max(0, position - 20), position + 20)}”` : ''
    return { ok: false, error: `JSON 문법 오류입니다.${near}`, repairs }
  }
  if (!isRecord(value)) return { ok: false, error: '응답에 data 객체가 없습니다. 화면의 프롬프트로 받은 응답인지 확인해 주세요.', repairs }
  return { ok: true, value, repairs }
}

function extraction(value: unknown): Extraction | string {
  if (!isRecord(value) || !isRecord(value.data)) {
    if (isRecord(value) && value.schemaVersion === 'admin-announcement-import/v1') return 'v1 형식 응답입니다. 화면의 프롬프트를 복사해 다시 요청해 주세요.'
    return '응답에 data 객체가 없습니다. 화면의 프롬프트로 받은 응답인지 확인해 주세요.'
  }
  const data = value.data
  if (!isRecord(data.announcement)) return 'data.announcement 객체가 필요합니다.'
  // 접수처 형식이 틀려도 공급표까지 버리지 않는다. 객체가 아닌 접수처는 빈 접수처로 두어 순번을 지키고 20곳까지만 읽는다(receptionPlacesOf).
  if (data.receptionPlaces !== undefined && data.receptionPlaces !== null && !Array.isArray(data.receptionPlaces)) return 'data.receptionPlaces는 접수처 객체 배열이어야 합니다.'
  if (!isRecord(data.supplySheet)) return '이 추출 결과는 이전 형식이라 다시 추출해 주세요.'
  if (!Array.isArray(data.schedules) || !data.schedules.every(isRecord)) return 'data.schedules는 객체 배열이어야 합니다.'
  if (data.schedules.length > 100) return '일정은 100개까지 읽을 수 있습니다.'
  const read = supplySheet(data.supplySheet)
  if (typeof read === 'string') return read
  const sheetSource = data.supplySheet
  for (const [key, entries] of [['unresolvedFields', data.unresolvedFields], ['notApplicable', value.notApplicable], ['supplySheet.unresolvedFields', sheetSource.unresolvedFields ?? []]] as const) {
    if (!Array.isArray(entries) || entries.length > 1000 || !entries.every(item => isRecord(item)
      && typeof item.path === 'string' && validPath(normalizePath(item.path)) && typeof item.reason === 'string')) {
      return `${key}에는 path와 reason을 가진 목록이 필요합니다. 미확인 정보를 생략하고 가져올 수 없습니다.`
    }
  }
  for (const entries of [value.evidence, sheetSource.evidence ?? []]) {
    if (!Array.isArray(entries) || entries.length > 5000 || !entries.every(item => isRecord(item)
      && typeof item.path === 'string' && validPath(normalizePath(item.path)) && page(item.page) !== null && typeof item.quote === 'string')) {
      return 'evidence의 경로, 쪽 번호(1 이상), 인용문을 확인해 주세요.'
    }
  }
  const overviews = Array.isArray(data.complexes) ? data.complexes.filter(isRecord).flatMap(item => {
    const name = text(item.sourceComplexName)
    return name ? [{ name, address: text(item.address), totalHouseholdCount: count(item.totalHouseholdCount), parkingCount: count(item.parkingCount) }] : []
  }) : []
  // 공급행 경로(supplyRows[…])는 워커가 공급표 경로로 옮겨 supplySheet 안에 다시 적었다. 지금 워커는 겉에 남기지 않지만, 앞서 저장된 결과의 겉 공급행 경로는 가리킬 값이 없어 읽지 않는다.
  const outside = <T extends { path: string }>(items: T[]) => items.filter(item => !/^supplyRows(?:$|[.[])/.test(item.path))
  const evidence = [...outside((value.evidence as Record<string, unknown>[]).map(evidenceItem)), ...(sheetSource.evidence as Record<string, unknown>[] ?? []).map(evidenceItem)]
  const complexes = overviews.length ? overviews : complexesInLines(read.housingTypes, evidence)
  const { housingTypes, named } = withComplexNames(read.housingTypes, complexes, evidence), sheet = { ...read, housingTypes }
  const restored = new Set(named.map(index => `housingTypes[${index}].complexName`))
  return {
    announcement: data.announcement,
    receptionPlaces: receptionPlacesOf(data),
    complexes,
    sheet,
    schedules: data.schedules,
    unresolved: [...outside(notes(data.unresolvedFields)), ...notes(sheetSource.unresolvedFields).filter(note => !restored.has(note.path))].reduce((result, item) => {
      const existing = result.find(note => note.path === item.path)
      if (existing) existing.reason += ` ${item.reason}`
      else result.push(item)
      return result
    }, [] as ExtractionNote[]),
    notApplicable: outside(notes(value.notApplicable)).filter(note => note.path !== 'schedules'),
    evidence,
    checks: supplyChecks(sheet.housingTypes, complexes).map(check => check.message),
    undatedSchedules: notes(value.notApplicable).filter(note => note.path === 'schedules' && note.reason).map(note => note.reason),
  }
}
function evidenceItem(item: Record<string, unknown>): Evidence {
  return { path: normalizePath(item.path as string), page: page(item.page)!, quote: text(item.quote) ?? '' }
}

/**
 * 워커의 공고 공급표(data.supplySheet)를 읽는다. 칸·묶음 멤버는 주택형·공급대상 키 쌍이라 칸 순번으로 바꾸고,
 * 가리키는 칸이 없으면 거절한다. 금액은 원 단위 숫자 문자열(readExtractionDocument가 숫자를 문자열로 바꿨다)이고, 형식 검사는 검토 칸이 한다.
 */
function supplySheet(source: Record<string, unknown>): ExtractedSheet | string {
  const lists = ['housingTypes', 'targets', 'cells', 'quotas', 'leaseTerms'] as const
  if (!lists.every(key => Array.isArray(source[key]) && (source[key] as unknown[]).every(isRecord))) return '공급표(supplySheet)의 주택형·공급대상·칸·수량·임대조건은 객체 목록이어야 합니다. 다시 추출해 주세요.'
  const [types, targets, cells, quotas, leases] = lists.map(key => source[key] as Record<string, unknown>[])
  if (types.length > 200 || cells.length > 5000 || quotas.length > 5000 || leases.length > 5000) return '공급표가 너무 큽니다. 주택형은 200개까지 읽을 수 있습니다.'
  const area = (item: unknown) => typeof item === 'number' && Number.isFinite(item) && item >= 0 ? item : null
  const money = (item: unknown) => typeof item === 'string' || typeof item === 'number' ? String(item) : null
  const housingTypes = types.map((item): SheetSourceType => {
    const exclusiveArea = area(item.exclusiveArea), commonArea = area(item.commonArea)
    return { key: String(item.key), complexName: text(item.complexName), name: text(item.name), exclusiveArea, commonArea,
      supplyArea: area(item.supplyArea) ?? summedArea(exclusiveArea, commonArea), givenSupplyArea: area(item.supplyArea),
      constructedHouseholdCount: count(item.constructedHouseholdCount), expectedMoveInMonth: text(item.expectedMoveInMonth),
      houseTypes: Array.isArray(item.houseTypes) ? item.houseTypes.filter(isRecord).map(house => ({ name: text(house.name), exclusiveArea: area(house.exclusiveArea),
        supplyArea: area(house.supplyArea) ?? summedArea(area(house.exclusiveArea), area(house.commonArea)) })) : [] }
  })
  const sheetTargets = targets.map(item => ({ key: String(item.key), label: typeof item.label === 'string' ? item.label.trim() : '',
    applicationCondition: typeof item.applicationCondition === 'string' ? item.applicationCondition.trim() : '', groups: extractedGroups(item.groups) }))
  const typeAt = new Map(housingTypes.map((item, at) => [item.key, at])), targetAt = new Map(sheetTargets.map((item, at) => [item.key, at]))
  const sheetCells = cells.map(item => ({ housingType: typeAt.get(String(item.housingType)) ?? -1, target: targetAt.get(String(item.target)) ?? -1 }))
  if (sheetCells.some(cell => cell.housingType < 0 || cell.target < 0)) return '공급표의 칸이 없는 주택형이나 공급대상을 가리킵니다. 다시 추출해 주세요.'
  const members = (value: unknown) => Array.isArray(value) && value.length ? value.map(member => isRecord(member)
    ? sheetCells.findIndex(cell => cell.housingType === typeAt.get(String(member.housingType)) && cell.target === targetAt.get(String(member.target))) : -1) : null
  const sheetQuotas: SheetSourceQuota[] = [], sheetLeases: SheetSourceLease[] = []
  for (const item of quotas) {
    const cellsOf = members(item.members)
    if (!cellsOf || cellsOf.includes(-1) || !['WINNER', 'RESERVE'].includes(item.kind as string) || count(item.count) === null) return '공급표의 수량 묶음에 종류·수·칸이 필요합니다. 다시 추출해 주세요.'
    sheetQuotas.push({ kind: item.kind as SheetSourceQuota['kind'], count: count(item.count)!, members: cellsOf })
  }
  for (const item of leases) {
    const cellsOf = members(item.members)
    if (!cellsOf || cellsOf.includes(-1)) return '공급표의 임대조건에 칸이 필요합니다. 다시 추출해 주세요.'
    sheetLeases.push({ rentalDeposit: money(item.rentalDeposit), monthlyRent: money(item.monthlyRent), convertedDeposit: money(item.convertedDeposit), members: cellsOf })
  }
  return { housingTypes, targets: sheetTargets, cells: sheetCells, quotas: sheetQuotas, leaseTerms: sheetLeases }
}

/** 공급면적이 없으면 전용 + 공용으로 계산한다. 소수 자릿수는 두 값 중 긴 쪽에 맞춘다. */
function summedArea(exclusive: number | null, common: number | null) {
  if (exclusive === null || common === null) return null
  const digits = Math.max(...[exclusive, common].map(value => String(value).split('.')[1]?.length ?? 0))
  return Number((exclusive + common).toFixed(digits))
}

/** 모델 실수를 잡는 검산. 다르면 검토 화면에 확인할 내용으로 보여 준다. listsPart면 공급표가 단지의 일부 주택형만 적는 공고라 건설호수 합계가 전체보다 적은 것은 알리지 않는다. */
export function supplyChecks(housingTypes: SheetSourceType[], complexes: ExtractedComplex[], listsPart = false) {
  const result: { type: SheetSourceType; field: string; message: string }[] = []
  const constructed = (type: SheetSourceType) => type.constructedHouseholdCount
  for (const complex of complexes) {
    const types = housingTypes.filter(type => type.complexName === complex.name)
    const counts = types.map(constructed)
    if (complex.totalHouseholdCount === null || !types.length || counts.some(value => value === null)) continue
    const sum = counts.reduce((total, value) => total! + value!, 0)!
    if (listsPart ? sum > complex.totalHouseholdCount : sum !== complex.totalHouseholdCount) result.push({ type: types[0], field: 'name', message: `${complex.name}: 공급 표 건설호수 합계 ${sum}세대가 단지 전체 세대수 ${complex.totalHouseholdCount}세대와 다릅니다. 공급 표에 없는 주택형이 있는지 확인하세요.` })
  }
  for (const type of housingTypes) {
    if (type.complexNameAbove) result.push({ type, field: 'name', message: `${type.complexName}: 공고문 표의 이 줄에 단지명이 없어 윗줄의 단지로 봤습니다. 공고문과 대조하세요.` })
    const computed = summedArea(type.exclusiveArea, type.commonArea)
    if (type.givenSupplyArea !== null && computed !== null && Math.abs(type.givenSupplyArea - computed) > 0.00005) {
      result.push({ type, field: 'supplyArea', message: `${type.name ?? '형명 없음'}: 공급면적 ${type.givenSupplyArea}㎡가 전용 + 공용 ${computed}㎡와 다릅니다. 공고문과 대조하세요.` })
    }
  }
  return result
}

function notes(value: unknown): ExtractionNote[] {
  return Array.isArray(value) ? value.filter(isRecord).flatMap(item => typeof item.path === 'string'
    ? [{ path: normalizePath(item.path), reason: text(item.reason) ?? '' }] : []) : []
}
function count(value: unknown) { return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 ? value : null }
function page(value: unknown) { return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 ? value : null }
export function text(value: unknown): string | null { return typeof value === 'string' && value.trim() ? value.trim() : null }
// 접수처를 한 곳만 내던 예전 응답의 경로(receptionPlace.address)는 첫 접수처 경로로 읽는다.
export function normalizePath(path: string) { return path.replace(/\\/g, '').replace(/^\$\.?/, '').replace(/^data\./, '').trim().replace(/^receptionPlace(?=$|[.[])/, 'receptionPlaces[0]') }

/** 공고문은 접수처 주소를 https:// 없이(apply.lh.or.kr) 적기도 한다. 그 표기는 바로 열리는 주소로 맞추고, 주소로 볼 수 없는 글은 그대로 둔다. */
function webAddress(written: string) {
  const compact = written.trim().replace(/\s*\/\s*/g, '/')
  return /^(?:[a-z\d-]+\.)+[a-z]{2,}(?:\/\S*)?$/i.test(compact) ? `https://${compact}` : written
}
/**
 * 응답의 접수처 목록(20곳까지). 객체가 아닌 원소는 빈 접수처로 두어 순번을 지킨다(근거·미확인 경로가 원래 순번을 가리킨다).
 * 빈 접수처는 이름·방식을 읽지 못한 새 접수처라 기본으로 빠진다. 예전 응답의 접수처 객체는 값이 하나라도 있으면 접수처 한 곳이다.
 */
export function receptionPlacesOf(data: Record<string, unknown>): JsonObject[] {
  if (Array.isArray(data.receptionPlaces)) return data.receptionPlaces.slice(0, 20).map(place => !isRecord(place) ? {} : typeof place.url === 'string' ? { ...place, url: webAddress(place.url) } as JsonObject : place as JsonObject)
  return isRecord(data.receptionPlace) && Object.values(data.receptionPlace).some(value => value !== null && value !== '') ? [data.receptionPlace as JsonObject] : []
}
function validPath(path: string) { return /^[A-Za-z][A-Za-z0-9]*(?:\[(?:\d+|\*)\]|\.[A-Za-z][A-Za-z0-9]*)*$/.test(path) }

/** 경로 패턴의 `[*]`는 모든 순번에 맞는다. 패턴이 경로와 같거나 상위 경로이면 맞는 것으로 본다. */
export function pathCovers(pattern: string, path: string) {
  if (!pattern.includes('[*]')) return path.startsWith(pattern) && (path.length === pattern.length || path[pattern.length] === '.' || path[pattern.length] === '[')
  const expression = pattern.split('[*]').map(part => part.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('\\[\\d+\\]')
  return new RegExp(`^${expression}(?:$|[.\\[])`).test(path)
}
export function noteFor(notes: ExtractionNote[], path: string) { return notes.find(note => pathCovers(note.path, path)) ?? null }

/**
 * PDF에서 강조할 문구. 네 자리 이상 금액 칸(money)은 원·천원·만원 표기(쉼표 있음·없음) 중 인용문에 낱말로 있는 것을 쓴다.
 * 인용문에 없으면(전환보증금 칸이 인용에 빠진 경우) PDF가 어느 단위로 적었는지 알 수 없어 원·천원·만원 표기를 함께 찾는다.
 * 금액은 배열로 돌려줘 PDF에서도 낱말 단위로 찾게 한다(8,100이 18,100 안에서 맞지 않게).
 * 그 밖의 값은 인용문에 그대로 있으면 그 값만, 없으면 인용문에서 고른 검색어를 강조한다.
 */
export function evidenceQuery(quote: string, value?: unknown, money = false, context: readonly string[] = []): string | string[] {
  const text = typeof value === 'string' || typeof value === 'number' ? String(value).trim() : ''
  // 행 문맥(주택형·면적)이 있으면 같은 줄의 그 값만 찾으므로, 세 자리 이하 숫자도 다른 숫자로 바꾸지 않고 낱말 단위로 찾는다.
  if (context.length && /^\d{1,3}$/.test(text)) return [text]
  if (money && /^\d{4,}$/.test(text)) {
    const amount = Number(text), forms = (unit: number) => amount % unit === 0 ? [(amount / unit).toLocaleString('en-US'), String(amount / unit)] : []
    // 세 자리 이하로 줄어든 숫자(150)는 세대수 등으로 쪽 곳곳에 있어 '만'이 붙은 표기로만 찾는다.
    const numbers = [1, 1000, 10000].flatMap(forms).filter(form => form.replace(/\D/g, '').length >= 4)
    // 표 칸에는 (+)·(-)·원이 붙기도 해서 떼고 낱말 단위로 비교한다. 8,100이 8,100,000 안에서 맞지 않게 한다.
    const words = quote.split(/\s+/).map(word => word.replace(/^[(+\-)]+|[원)]+$/g, ''))
    const found = [...numbers, ...forms(10000).map(form => `${form}만`)].find(form => words.includes(form))
    // PDF 글자에서 '150만원'의 '만' 뒤는 낱말 경계가 아니어서 '만원' 표기도 함께 찾는다.
    if (found) return found.endsWith('만') ? [`${found}원`, found] : [found]
    const alternatives = [...new Set([1, 1000, 10000].flatMap(unit => forms(unit).slice(0, 1)))].filter(form => form.replace(/\D/g, '').length >= 4)
    return forms(10000).length ? [...alternatives, `${forms(10000)[0]}만원`] : alternatives
  }
  // 세 자리 이하 숫자(세대수 등)는 쪽 곳곳에 있어 값만 강조하면 엉뚱한 곳이 강조된다.
  return text && !/^\d+$/.test(text) && quote.includes(text) ? text : searchText(quote)
}

/**
 * 주택형 칸의 근거를 찾을 때 같은 줄에 있어야 하는 표기. 공고문 주택형 표기와 전용면적(051.9800A · 51.98)이다.
 * 공급대상별 칸(모집·예비·임대조건)과 주택형 밖의 칸은 문맥 없이 찾는다.
 */
export function evidenceContext(extraction: Pick<Extraction, 'sheet'>, path: string): string[] {
  const match = /^housingTypes\[(\d+)\](?:\.[A-Za-z]+)?$/.exec(path)
  const type = match ? extraction.sheet.housingTypes[Number(match[1])] : undefined
  if (!type) return []
  return [...new Set([...type.name?.split('·') ?? [], ...type.houseTypes.flatMap(house => house.name?.split('·') ?? []),
    type.exclusiveArea !== null ? String(type.exclusiveArea) : null].filter((item): item is string => Boolean(item?.trim())))]
}

/**
 * 세 자리 이하 수(모집수)의 자리를 정해 줄 같은 줄의 금액. 짧은 수는 쪽 곳곳에 있어 인용문의 금액과 나란히 적힌 것만 그 칸의 수로 본다.
 * 인용문에 그 수가 없으면 빈 배열이다.
 */
export function amountsBeside(quote: string, value: unknown): string[] {
  if (value === null || !/^\d{1,3}$/.test(String(value)) || !quote.split(/\s+/).includes(String(value))) return []
  return [...new Set(quote.match(/\d{1,3}(?:,\d{3})+/g))]
}

/** 같은 경로 → 가까운 상위 경로 → 첫 하위 경로 순으로 근거를 찾는다. */
export function evidenceFor(evidence: Evidence[], path: string): Evidence | null {
  const exact = evidence.find(item => item.path === path)
  if (exact) return exact
  const ancestors = evidence.filter(item => pathCovers(item.path, path)).sort((left, right) => right.path.length - left.path.length)
  if (ancestors[0]) return ancestors[0]
  return evidence.find(item => pathCovers(path, item.path)) ?? null
}

/** 근거 문구에서 PDF 검색에 쓸 값을 고른다. 병합 셀 때문에 문구 전체는 원문과 다를 수 있어 숫자 토큰을 우선한다. */
export function searchText(quote: string) {
  const numbers = quote.match(/\d[\d,.:]*\d/g)?.filter(token => token.replace(/\D/g, '').length >= 3) ?? []
  if (numbers.length > 0) return numbers.reduce((longest, token) => token.length > longest.length ? token : longest)
  return quote.replace(/\s+/g, ' ').trim().slice(0, 24)
}

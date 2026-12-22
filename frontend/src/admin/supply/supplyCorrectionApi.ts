import { requestManagementApi } from '../management/api'
import { isRecord } from '../management/managementContract'
import { parseSupplySheet, toSheetInput, type SupplySheet, type SupplySheetInput } from './supplySheet'

/**
 * 공고 단지. 주택형의 complexName이 이 name이며, PDF 단지를 주소로 대응할 때 쓴다.
 * linkMethod는 연결 방법(AUTO 주소 규칙·ADMIN 관리자·MIGRATED 기존 연결 이관), 연결이 없으면 null이다. rowCount는 이 공고 단지의 주택형 수다.
 */
export type ComplexLinkMethod = 'AUTO' | 'ADMIN' | 'MIGRATED'
export type AnnouncementComplex = { id: number; name: string; roadAddress: string | null; housingComplexId: number | null; housingComplexName: string | null; linkMethod: ComplexLinkMethod | null; rowCount: number
  /** 이은 단지 전부. 두 곳부터면 housingComplexId는 null이다. 이전 서버 응답에는 없다. */
  housingComplexes?: LinkedComplex[] }
export type LinkedComplex = { id: number; name: string }
/** 공고가 이름 하나로 함께 부르는 단지들. 한 곳이거나 잇지 않았으면 없다. */
export function severalComplexes(complex: Pick<AnnouncementComplex, 'housingComplexes'>) {
  return complex.housingComplexes && complex.housingComplexes.length > 1 ? inNameOrder(complex.housingComplexes) : undefined
}
/** 공고의 '1~8, 10~12단지'와 견줘 빠진 단지를 찾을 수 있게 숫자까지 이름 순서로 둔다. */
export function inNameOrder(complexes: LinkedComplex[]) {
  return [...complexes].sort((one, other) => one.name.localeCompare(other.name, 'ko', { numeric: true }))
}
/** 줄여 부르면 구성 단지만 바뀐 변경이 같은 글로 보이므로, 바뀐 값을 견줄 때는 이름을 모두 적는다. */
export function severalNames(complexes: LinkedComplex[]) { return complexes.map(complex => complex.name).join(', ') }
/** 여러 단지를 한 줄로 부르는 말. 이름을 다 늘어놓으면 줄이 길어져 첫 단지와 나머지 수로 줄인다. */
export function severalLabel(complexes: LinkedComplex[]) { return `${complexes[0].name} 외 ${complexes.length - 1}곳` }
/**
 * 공급 보정 작업실. supplyConfirmed가 false면 공고문으로 확인한 공고 공급표가 아직 없어 sheet가 비어 있고, 사용자 화면에는 공급정보가 보이지 않는다.
 * 이 필드가 없는 이전 응답은 확정한 공고로 읽는다.
 */
export type SupplyWorkspace = { snapshotToken: string; version: number; sheet: SupplySheet; announcementComplexes: AnnouncementComplex[]
  applicationTypeNames: string[]; warnings: string[]; supplyConfirmed: boolean }
/** 공급정보 편집표와 PDF 보정이 함께 보내는 요청. 공급표에서 빠진 개체는 서버가 지운다. */
export type SupplyCorrectionInput = { operationId: string; snapshotToken: string; reason: string; sourceUrl: string; sourcePage: string | null; sheet: SupplySheetInput }
/** after는 서버가 저장할 공급표다. 새 개체의 `new:*` 키는 그대로 남는다. */
/** replacedHousingTypes는 warnings 가운데 저장하면 휴지통으로 옮길 숫자 형명 주택형 안내, severalComplexLinks는 단지 여러 곳에 잇는 안내다(공급표 비교 기록에는 없다). */
export type SupplyPreview = { confirmationToken: string; before: SupplySheet; after: SupplySheet; warnings: string[]; replacedHousingTypes?: string[]; severalComplexLinks?: string[] }
export type SupplyApplied = { changeId: number; alreadyApplied: boolean; workspace: SupplyWorkspace }
const count = (value: unknown): value is number => typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
const nullableId = (value: unknown) => value === null || count(value) && value > 0
const nullableText = (value: unknown) => value === null || typeof value === 'string'
const texts = (value: unknown): value is string[] => Array.isArray(value) && value.every(item => typeof item === 'string')
function invalid(): never { throw new Error('공급정보 보정 응답이 올바르지 않습니다.') }
function complex(value: unknown): AnnouncementComplex {
  if (!isRecord(value) || !count(value.id) || value.id <= 0 || typeof value.name !== 'string' || !nullableText(value.roadAddress)
    || !nullableId(value.housingComplexId) || !nullableText(value.housingComplexName)
    || ![null, 'AUTO', 'ADMIN', 'MIGRATED'].includes(value.linkMethod as string | null) || !count(value.rowCount)
    || !(value.housingComplexes === undefined || Array.isArray(value.housingComplexes)
      && value.housingComplexes.every(item => isRecord(item) && count(item.id) && typeof item.name === 'string'))) invalid()
  return value as AnnouncementComplex
}
export function parseSupplyWorkspace(value: unknown): SupplyWorkspace {
  if (!isRecord(value) || typeof value.snapshotToken !== 'string' || !count(value.version) || !Array.isArray(value.announcementComplexes)
    || !texts(value.applicationTypeNames) || !texts(value.warnings)
    || !(value.supplyConfirmed === undefined || typeof value.supplyConfirmed === 'boolean')) invalid()
  return { snapshotToken: value.snapshotToken, version: value.version, sheet: parseSupplySheet(value.sheet),
    announcementComplexes: value.announcementComplexes.map(complex), applicationTypeNames: value.applicationTypeNames,
    warnings: value.warnings, supplyConfirmed: value.supplyConfirmed ?? true }
}
const path = (id: string) => `/api/admin/announcements/${encodeURIComponent(id)}/supply-corrections`
export async function loadSupplyWorkspace(id: string, signal?: AbortSignal): Promise<SupplyWorkspace> {
  return parseSupplyWorkspace(await requestManagementApi(path(id), 'GET', undefined, signal))
}
/** 단지 찾기 후보. renamable이면 관리자가 고치거나 등록하지 않은 단지라 적용할 때 공고의 단지명으로 이름이 바뀔 수 있다. */
export type ComplexCandidate = { housingComplexId: number; name: string; roadAddress: string | null; supplyType: string | null; totalHouseholdCount: number | null; renamable: boolean }
/** PDF 단지와 주소로 짝지은 이 공고의 기관(LH·GH) 준비 단지. name은 기관 원천이 알려 준 단지명이다. */
export type PairedAgencyComplex = { id: number; name: string; roadAddress: string | null; housingComplexId: number | null; housingComplexName: string | null }
/** LINKED는 단지가 정해졌고, CHOOSE는 후보 가운데 관리자가 고르고, CONFLICT는 두 주소가 다른 단지를 가리키며, NEW는 등록된 단지가 없다. */
export type ComplexOutcome = 'LINKED' | 'CHOOSE' | 'CONFLICT' | 'NEW'
/**
 * 공급표 단지명 하나의 단지 찾기 결과(자동 공개와 같은 규칙). name은 저장할 공고 단지 이름(공급표 단지명, 비면 짝지은 개요 이름)이고,
 * address·totalHouseholdCount는 짝지은 공고문 개요 값이다. housingComplexId는 LINKED일 때만 있다. reason은 LINKED가 아닐 때의 사유다.
 */
export type ComplexResolution = { sheetName: string; name: string | null; address: string | null; totalHouseholdCount: number | null; agencyComplex: PairedAgencyComplex | null
  outcome: ComplexOutcome; housingComplexId: number | null; housingComplexName: string | null; candidates: ComplexCandidate[]; reason: string | null }
/** complexes는 요청한 공급표 단지명 순서(중복 없음)이고, missingFromSheet은 주소가 있는데 공급표에 없는 공고문 개요 단지 이름이다. */
export type ComplexResolutions = { complexes: ComplexResolution[]; missingFromSheet: string[] }
export type ComplexResolutionInput = { rentalType?: string; overviews: { name: string; address: string | null; totalHouseholdCount: number | null }[]; sheetComplexNames: string[] }
const outcomes: unknown[] = ['LINKED', 'CHOOSE', 'CONFLICT', 'NEW']
const nullableCount = (value: unknown) => value === null || count(value)
function candidate(value: unknown): ComplexCandidate {
  if (!isRecord(value) || !count(value.housingComplexId) || value.housingComplexId <= 0 || typeof value.name !== 'string' || !nullableText(value.roadAddress)
    || !nullableText(value.supplyType) || !nullableCount(value.totalHouseholdCount) || typeof value.renamable !== 'boolean') invalid()
  return { housingComplexId: value.housingComplexId, name: value.name, roadAddress: value.roadAddress as string | null, supplyType: value.supplyType as string | null,
    totalHouseholdCount: value.totalHouseholdCount as number | null, renamable: value.renamable }
}
function agencyComplex(value: unknown): PairedAgencyComplex | null {
  if (value === null) return null
  if (!isRecord(value) || !count(value.id) || typeof value.name !== 'string' || !nullableText(value.roadAddress) || !nullableId(value.housingComplexId)
    || !nullableText(value.housingComplexName)) invalid()
  return { id: value.id, name: value.name, roadAddress: value.roadAddress as string | null, housingComplexId: value.housingComplexId as number | null,
    housingComplexName: value.housingComplexName as string | null }
}
function resolution(value: unknown): ComplexResolution {
  if (!isRecord(value) || typeof value.sheetName !== 'string' || !nullableText(value.name) || !nullableText(value.address) || !nullableCount(value.totalHouseholdCount)
    || !outcomes.includes(value.outcome) || !nullableId(value.housingComplexId) || !nullableText(value.housingComplexName) || !Array.isArray(value.candidates)
    || !nullableText(value.reason) || value.outcome === 'LINKED' && value.housingComplexId === null) invalid()
  return { sheetName: value.sheetName, name: value.name as string | null, address: value.address as string | null, totalHouseholdCount: value.totalHouseholdCount as number | null,
    agencyComplex: agencyComplex(value.agencyComplex ?? null), outcome: value.outcome as ComplexOutcome, housingComplexId: value.housingComplexId as number | null,
    housingComplexName: value.housingComplexName as string | null, candidates: value.candidates.map(candidate), reason: value.reason as string | null }
}
export function parseComplexResolutions(value: unknown): ComplexResolutions {
  if (!isRecord(value) || !Array.isArray(value.complexes) || !texts(value.missingFromSheet)) invalid()
  return { complexes: value.complexes.map(resolution), missingFromSheet: value.missingFromSheet }
}
/**
 * 공고문 PDF 단지마다 어느 단지인지 찾는다. 서버가 자동 공개와 같은 규칙(공고문 주소)으로 정하므로 화면은 결과를 그대로 쓴다.
 * rentalType은 관리자가 이 화면에서 고른 공급유형이고, 없으면 서버가 저장된 공고 값을 쓴다.
 */
export async function resolveComplexes(id: string, input: ComplexResolutionInput, signal?: AbortSignal): Promise<ComplexResolutions> {
  return parseComplexResolutions(await requestManagementApi(`${path(id)}/complex-resolutions`, 'POST', input, signal))
}
/** 공고 단지 하나를 관리자가 정한 단지에 연결한다. 여러 곳을 함께 부르는 이름이면 housingComplexIds로 두 곳부터 보낸다. 화면이 본 뒤 공급정보가 바뀌었으면 409(ADMIN_DATA_STALE)다. */
export async function linkAnnouncementComplex(id: string, announcementComplexId: number, input: { snapshotToken: string } & ({ housingComplexId: number } | { housingComplexIds: number[] })): Promise<SupplyWorkspace> {
  return parseSupplyWorkspace(await requestManagementApi(`${path(id)}/announcement-complexes/${announcementComplexId}/link`, 'POST', input))
}
export async function previewSupply(id: string, input: SupplyCorrectionInput): Promise<SupplyPreview> {
  return parseSupplyPreview(await requestManagementApi(`${path(id)}/preview`, 'POST', input))
}
export function parseSupplyPreview(value: unknown): SupplyPreview {
  if (!isRecord(value) || typeof value.confirmationToken !== 'string' || !texts(value.warnings)
    || value.replacedHousingTypes !== undefined && !texts(value.replacedHousingTypes)
    || value.severalComplexLinks !== undefined && !texts(value.severalComplexLinks)) invalid()
  return { confirmationToken: value.confirmationToken, before: parseSupplySheet(value.before), after: parseSupplySheet(value.after), warnings: value.warnings,
    replacedHousingTypes: value.replacedHousingTypes ?? [], severalComplexLinks: value.severalComplexLinks ?? [] }
}
export async function applySupply(id: string, correction: SupplyCorrectionInput, confirmationToken: string): Promise<SupplyApplied> {
  const value = await requestManagementApi(path(id), 'POST', { correction, confirmationToken })
  if (!isRecord(value) || !count(value.changeId) || typeof value.alreadyApplied !== 'boolean') invalid()
  return { changeId: value.changeId, alreadyApplied: value.alreadyApplied, workspace: parseSupplyWorkspace(value.workspace) }
}

const newType = (value: unknown) => value == null || isRecord(value) && typeof value.name === 'string'
  && typeof value.exclusiveArea === 'number' && (value.supplyArea === null || typeof value.supplyArea === 'number')
/**
 * 보관해 둔 적용 요청을 복원한다. 공급표 입력만 받고, 이전 화면이 남긴 공급행(rows) 요청은 지금 서버가 받지 않으므로 거절한다.
 * 공급표 검사는 응답 검사를 그대로 쓰되 입력에 없는 보호 표시·묶음 키를 채워 넣고 다시 뺀다.
 */
export function parseCorrectionInput(value: unknown): SupplyCorrectionInput {
  if (!isRecord(value) || !['operationId', 'snapshotToken', 'reason', 'sourceUrl'].every(key => typeof value[key] === 'string')
    || !nullableText(value.sourcePage) || !isRecord(value.sheet)) invalid()
  const sheet = value.sheet
  if (![sheet.housingTypes, sheet.targets, sheet.cells, sheet.quotas, sheet.leaseTerms].every(Array.isArray)) invalid()
  // 입력의 id는 생략할 수 있다(서버가 자연 키로 맞춘다).
  const withId = (items: unknown[]) => items.map(item => isRecord(item) ? { ...item, id: item.id ?? null } : item)
  const housingTypes = withId(sheet.housingTypes as unknown[]).map(item => {
    if (!isRecord(item) || !newType(item.newHousingType)) invalid()
    return { ...item, housingComplexName: null, adminModified: false }
  })
  const filled = (items: unknown[]) => items.map((item, index) => isRecord(item) ? { ...item, key: `input:${index}`, id: null, adminModified: false } : item)
  const parsed = parseSupplySheet({ housingTypes, targets: withId(sheet.targets as unknown[]), cells: withId(sheet.cells as unknown[]), quotas: filled(sheet.quotas as unknown[]), leaseTerms: filled(sheet.leaseTerms as unknown[]) })
  return { operationId: value.operationId as string, snapshotToken: value.snapshotToken as string, reason: value.reason as string,
    sourceUrl: value.sourceUrl as string, sourcePage: value.sourcePage as string | null, sheet: toSheetInput(parsed) }
}

import { supplyChecks } from './extraction'
import { sameArea } from './areas'
import { linkedHousingType, metadataFields, receptionFields, removedType, savedValue, scheduleFields, sheetValue, typeFields, type Review } from './review'

function area(review: Review, index: number, field: string) {
  const cell = review.rows[index].cells.find(item => item.field === field)!
  const value = cell.reviewed ? sheetValue(cell) : cell.extracted.value
  return typeof value === 'number' ? value : null
}

/**
 * 원문 대조 경고가 가리키는 주택형. 경고는 '단지 주택형 항목: 내용'이나 'housingTypes[0].name: 내용'으로 시작하므로 앞부분에서만 찾는다.
 * 내용까지 보면 '26'이 '2026-05'에도 걸려 다른 칸으로 옮긴다. 하나로 정할 수 없으면 이동을 두지 않는다.
 */
function warnedType(types: { index: number; name: string | null; complexName: string | null }[], message: string) {
  const head = message.includes(':') ? message.slice(0, message.indexOf(':')) : ''
  const path = /^housingTypes\[(\d+)\]/.exec(head)
  if (path) return types.find(type => type.index === Number(path[1]))
  // 주택형 표기 뒤에는 공급대상 이름이 띄어 오거나 위치가 괄호로 붙는다.
  const named = types.filter(type => type.name && [' ', '('].some(end => ` ${head} `.includes(` ${type.name}${end}`)))
  const placed = named.filter(type => type.complexName && head.includes(type.complexName))
  const matches = placed.length ? placed : named
  return matches.length === 1 ? matches[0] : undefined
}

/** 추출 결과의 자리(announcement.applicationEndDate)로 시작하는 경고의 자리 이름과 옮길 곳. 다른 경고는 null이다. */
function warnedPlace(review: Review, message: string): { label: string; target: string | null; content: string } | null {
  const match = /^(announcement|schedules|receptionPlaces|complexes|housingTypes|targets|cells|quotas|leaseTerms|supplyRows)(?:\[(\d+)\])?(?:\.(\w+))?(?:\[\d+\](?:\.\w+)?)?: (.+)$/s.exec(message)
  if (!match) return null
  const [, kind, at, field, content] = match, index = Number(at), { extraction } = review
  const named = (place: string, fields: readonly (readonly [string, string, ...unknown[]])[] = [], target: string | null = null) =>
    ({ label: [place, fields.find(([name]) => name === field)?.[1]].filter(Boolean).join(' '), target, content })
  if (kind === 'announcement') {
    const cell = review.metadata.find(item => item.field === field)
    // 지금 값과 같은 칸은 접혀 있어 옮길 곳이 없다.
    return named(cell ? '' : '공고 기본정보', metadataFields, cell && !['same', 'notApplicable'].includes(cell.state) ? `cell:${cell.path}` : null)
  }
  if (kind === 'schedules') return named(`일정 ${extraction.schedules[index]?.name ?? ''}`.trim(), scheduleFields, review.schedules[index] ? `schedule:${index}` : null)
  if (kind === 'receptionPlaces') {
    const place = review.reception.findIndex(entry => entry.extracted === index)
    return named(String(extraction.receptionPlaces[index]?.name ?? '') || '접수처', receptionFields, place < 0 ? null : `reception:${place}`)
  }
  if (kind === 'complexes') return named(`단지 ${extraction.complexes[index]?.name ?? ''}`.trim(), [['totalHouseholdCount', '전체 세대수'], ['address', '주소']])
  if (kind === 'housingTypes') {
    const type = extraction.sheet.housingTypes[index]
    return named([type?.complexName, type?.name].filter(Boolean).join(' ') || '주택형', typeFields, type && !removedType(review, index) ? `cell:housingTypes[${index}].name` : null)
  }
  return named({ targets: '공급대상', cells: '대상별 모집수', quotas: '모집수', leaseTerms: '임대조건' }[kind] ?? '공급정보')
}

/** 추출 과정만 알리는 문장. 관리자가 확인할 것이 없어 보이지 않는다. */
const processNotes = [/^공급 표인지 판단이 불확실한 표를 .*전달했습니다\.$/, /^공급표·임대조건표 쪽을 찾지 못해 전체 \d+쪽을 보냈습니다\.$/]
/** 추출이 적은 경고에서 관리자가 할 일만 남긴다. */
const plainWarning = (message: string) => message.replace(/모델이 적은 문구와 원문 p\.(\d+) 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고 목록으로 남깁니다/, '공고문 $1쪽에서 확인하세요. 자동 판정에는 쓰지 않습니다')
/** 주택형마다 같은 입주 연월 경고는 한 줄로 묶는다. */
const earlyMoveIn = /^(.*) 입주 예정 연월: 공고일보다 이른 연월\((.+)\)$/

/** 편집 가능한 면적과 삭제한 주택형은 검산에도 반영한다. 원문 대조 결과는 직접 확인할 때까지 남긴다. */
export function reviewChecks(review: Review, warnings: string[], includeSupply = true, waitlistOnly = false) {
  const types = review.extraction.sheet.housingTypes.flatMap((type, index) => removedType(review, index) ? [] :
    [{ ...type, index, exclusiveArea: area(review, index, 'exclusiveArea'), givenSupplyArea: area(review, index, 'supplyArea') }])
  const checks = includeSupply ? supplyChecks(types, review.extraction.complexes, waitlistOnly).map(({ type, field, message }) => {
    const index = types.find(item => item === type)!.index
    const target = `cell:housingTypes[${index}].${field}`
    return { key: target + message, target, message }
  }) : []
  const shown = [...new Set(warnings)].filter(message => !processNotes.some(note => note.test(message))), moveIns = shown.filter(message => earlyMoveIn.test(message))
  const source = shown.filter(message => message === moveIns[0] || !moveIns.includes(message)).map(message => {
    // 삭제한 주택형까지 놓고 찾아야 다른 단지의 같은 이름 칸으로 옮기지 않는다.
    const type = warnedType(review.extraction.sheet.housingTypes.map((item, index) => ({ ...item, index })), message)
    const target = message.startsWith('신청자격') ? 'eligibility' : type && !removedType(review, type.index) ? `cell:housingTypes[${type.index}].name` : null
    const place = warnedPlace(review, message)
    if (place) return { key: message, target: place.target, message: `${place.label}: ${place.content}` }
    if (message !== moveIns[0]) return { key: message, target, message: plainWarning(message) }
    // 확인 한 번으로 모두 넘기므로 주택형과 연월을 하나도 빼지 않는다.
    const months = new Map<string, string[]>()
    for (const item of moveIns) { const [, name, month] = earlyMoveIn.exec(item)!; months.set(month, [...months.get(month) ?? [], name]) }
    return { key: moveIns.join('\n'), target, message: `입주 예정 연월이 공고일보다 이릅니다: ${[...months].map(([month, names]) => `${month}(${names.join(', ')})`).join(' / ')}` }
  })
  return [...checks, ...source].filter(item => !review.acknowledgedChecks?.includes(item.key))
}

export type AreaConflict = { name: string; area: number; linkedName: string; linkedArea: number; gap: number }
/** 연결할 주택타입과 전용면적이 다른 주택형. 많이 다른 것부터 보인다. 서버가 같은 면적으로 보는 소수 둘째 자리 반올림 차이는 묻지 않는다. */
export function areaConflicts(review: Review): AreaConflict[] {
  return review.rows.flatMap((_, index) => {
    if (removedType(review, index)) return []
    const type = linkedHousingType(review, index)
    const value = savedValue(review.rows[index].cells.find(cell => cell.field === 'exclusiveArea')!)
    const source = review.extraction.sheet.housingTypes[index]
    return type && typeof value === 'number' && !sameArea(value, type.exclusiveArea)
      ? [{ name: [source.complexName, savedValue(review.rows[index].cells.find(cell => cell.field === 'name')!)].filter(Boolean).join(' '), area: value, linkedName: type.name, linkedArea: type.exclusiveArea, gap: Number(Math.abs(value - type.exclusiveArea).toFixed(4)) }] : []
  }).toSorted((left, right) => right.gap - left.gap)
}

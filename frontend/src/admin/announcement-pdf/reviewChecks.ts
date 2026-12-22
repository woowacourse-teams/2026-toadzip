import { supplyChecks } from './extraction'
import { sameArea } from './areas'
import { linkedHousingType, removedType, savedValue, sheetValue, type Review } from './review'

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

/** 편집 가능한 면적과 삭제한 주택형은 검산에도 반영한다. 원문 대조 결과는 직접 확인할 때까지 남긴다. */
export function reviewChecks(review: Review, warnings: string[], includeSupply = true) {
  const types = review.extraction.sheet.housingTypes.flatMap((type, index) => removedType(review, index) ? [] :
    [{ ...type, index, exclusiveArea: area(review, index, 'exclusiveArea'), givenSupplyArea: area(review, index, 'supplyArea') }])
  const checks = includeSupply ? supplyChecks(types, review.extraction.complexes).map(({ type, field, message }) => {
    const index = types.find(item => item === type)!.index
    const target = `cell:housingTypes[${index}].${field}`
    return { key: target + message, target, message }
  }) : []
  const source = [...new Set(warnings)].map(message => {
    // 삭제한 주택형까지 놓고 찾아야 다른 단지의 같은 이름 칸으로 옮기지 않는다.
    const type = warnedType(review.extraction.sheet.housingTypes.map((item, index) => ({ ...item, index })), message)
    const target = message.startsWith('신청자격') ? 'eligibility' : type && !removedType(review, type.index) ? `cell:housingTypes[${type.index}].name` : null
    return { key: message, target, message }
  })
  return [...checks, ...source].filter(item => !review.acknowledgedChecks?.includes(item.key))
}

/** 연결할 주택타입과 전용면적이 다른 주택형. 서버가 같은 면적으로 보는 소수 둘째 자리 반올림 차이는 묻지 않는다. */
export function areaConflicts(review: Review) {
  return review.rows.flatMap((_, index) => {
    if (removedType(review, index)) return []
    const type = linkedHousingType(review, index)
    const value = savedValue(review.rows[index].cells.find(cell => cell.field === 'exclusiveArea')!)
    const source = review.extraction.sheet.housingTypes[index]
    return type && typeof value === 'number' && !sameArea(value, type.exclusiveArea)
      ? [`${source.complexName ?? ''} ${source.name ?? '주택형'} 전용 ${value}㎡ → 단지 ${type.name} 전용 ${type.exclusiveArea}㎡`] : []
  })
}

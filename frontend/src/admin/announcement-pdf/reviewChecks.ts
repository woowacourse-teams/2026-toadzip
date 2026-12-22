import { supplyChecks } from './extraction'
import { linkedHousingType, removedType, savedValue, sheetValue, type Review } from './review'

function area(review: Review, index: number, field: string) {
  const cell = review.rows[index].cells.find(item => item.field === field)!
  const value = cell.reviewed ? sheetValue(cell) : cell.extracted.value
  return typeof value === 'number' ? value : null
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
    const matches = types.filter(type => type.name && message.includes(type.name))
    const target = message.startsWith('신청자격') ? 'eligibility' : matches.length === 1 ? `cell:housingTypes[${matches[0].index}].name` : null
    return { key: message, target, message }
  })
  return [...checks, ...source].filter(item => !review.acknowledgedChecks?.includes(item.key))
}

export function areaConflicts(review: Review) {
  return review.rows.flatMap((_, index) => {
    if (removedType(review, index)) return []
    const type = linkedHousingType(review, index)
    const value = savedValue(review.rows[index].cells.find(cell => cell.field === 'exclusiveArea')!)
    const source = review.extraction.sheet.housingTypes[index]
    return type && typeof value === 'number' && value !== type.exclusiveArea
      ? [`${source.complexName ?? ''} ${source.name ?? '주택형'} 전용 ${value}㎡ → 단지 ${type.name} 전용 ${type.exclusiveArea}㎡`] : []
  })
}

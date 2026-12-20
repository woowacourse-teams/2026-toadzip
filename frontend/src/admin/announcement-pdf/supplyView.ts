import { cellMatches, labelOf, savedValue, shownTarget, type Cell, type Review, type ReviewFilter, type TargetReview } from './review'

export function fieldName(cell: Cell) {
  return cell.field === 'name' ? '주택형명' : cell.label.replace(' (㎡)', '')
}

export function typeSummary(review: Review, index: number) {
  const source = review.extraction.sheet.housingTypes[index]
  const value = (field: string) => {
    const cell = review.rows[index].cells.find(item => item.field === field)
    return cell?.reviewed ? savedValue(cell) : null
  }
  return { name: String(value('name') ?? source.name ?? '주택형 미확인'), area: value('exclusiveArea') ?? source.exclusiveArea }
}

function targetMatches(review: Pick<Review, 'extraction' | 'labels'>, target: TargetReview, filter: ReviewFilter) {
  return filter === 'all' || [...target.cells, ...labelOf(review, target.cell)?.cells ?? []].some(cell => cellMatches(cell, filter))
}
/** 주택형이 필터(변경·추가 등)에 맞는 칸을 하나라도 가졌는지. 주택형 값과 대상 칸, 대상 이름·신청 조건을 모두 본다. 확인 필요 필터는 pendingItems로 거른다. */
export function rowMatches(review: Review, index: number, filter: ReviewFilter) {
  const row = review.rows[index]
  if (filter === 'all') return true
  return row.cells.some(cell => cellMatches(cell, filter)) || row.targets.some(target => shownTarget(review, target) && targetMatches(review, target, filter))
}

/** 공고문 주택형 하나가 함께 모집하는 단지 주택타입(84 = 84A·84B). 주택타입이 주택형 표기와 같은 하나뿐이면 묶은 것이 없어 빈 목록이다. */
export function houseTypesOf(review: Review, index: number) {
  const source = review.extraction.sheet.housingTypes[index]
  const types = (source?.houseTypes ?? []).filter(house => house.name)
  if (types.length === 1 && types[0].name === source?.name) return []
  return types.map(house => ({ name: house.name!, area: house.exclusiveArea }))
}

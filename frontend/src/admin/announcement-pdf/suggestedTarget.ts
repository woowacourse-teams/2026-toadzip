import { groupOfName, type TargetGroup } from '../supply/targetGroups'
import { canonicalTarget } from './matching'
import { chooseCellValue, editCell, labelOf, pendingCell, type Review } from './review'

const targetWords = /일반|청년|대학생|신혼|한부모|고령자|수급자|가군|나군|산업단지|주거약자/
const incomeOnly = ['소득 없음', '소득 있음']
type Suggestion = { name: string; group: TargetGroup | null; /** 이름과 함께 그대로 쓸 신청 조건 */ condition: string }

/**
 * 이름을 읽지 못한 공급대상에 권할 이름. 추출이 대상 이름을 신청 조건 칸에 적은 공고가 있어 조건이 짧은 대상 이름이면 그 이름을 권하고,
 * 소득·자산 기준 같은 진짜 조건이면 조건을 둔 '일반'을 권한다. '소득有'처럼 누구인지 알 수 없는 표기에는 권하지 않는다.
 */
export function suggestTarget(condition: string): Suggestion | null {
  const written = condition.trim(), name = canonicalTarget(written)
  if (incomeOnly.includes(name)) return null
  if (name && name.length <= 20 && targetWords.test(name)) return { name, group: groupOfName(name.replace(/\(.*\)$/, '')), condition: '' }
  return { name: '일반', group: 'GENERAL', condition: written }
}
/** 이름 있는 대상이 이미 둘 이상인 주택형에서는 조건도 없는 나머지가 '일반'인지, 잘못 읽어 생긴 줄인지 알 수 없어 권하지 않는다. */
export function suggestedTargetFor(review: Review, cell: number): Suggestion | null {
  const condition = labelOf(review, cell)?.cells.find(item => item.field === 'applicationCondition')?.extracted.value
  const suggestion = suggestTarget(typeof condition === 'string' ? condition : '')
  const cells = review.extraction.sheet.cells
  const named = cells.filter((item, at) => item.housingType === cells[cell]?.housingType && at !== cell && labelOf(review, at)?.cells.some(value => value.field === 'label' && value.value))
  return suggestion?.name === '일반' && !suggestion.condition && named.length >= 2 ? null : suggestion
}
/** 권한 이름·분류를 넣고, 화면에 함께 보인 신청 조건까지 정한다. */
export function applySuggestedTarget(review: Review, cell: number, { name, group, condition }: Suggestion): Review {
  const entry = labelOf(review, cell)
  return { ...review, labels: review.labels.map(item => item !== entry ? item : { ...item,
    cells: item.cells.map(value => value.field === 'label' ? editCell(value, name)
      : value.field !== 'applicationCondition' || value.locked || !pendingCell(value) ? value : condition ? chooseCellValue(value, 'extracted') : editCell(value, '')),
    ...item.groups.length || !group ? {} : { groups: [group], groupsEdited: true } }) }
}

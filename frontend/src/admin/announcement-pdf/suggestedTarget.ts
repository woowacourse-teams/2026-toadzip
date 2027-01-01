import { groupOfName, type TargetGroup } from '../supply/targetGroups'
import { canonicalTarget } from './matching'
import { chooseCellValue, editCell, labelOf, pendingCell, savedValue, type Review, type TargetLabelReview } from './review'

const targetWords = /일반|청년|대학생|신혼|한부모|고령자|수급자|가군|나군|산업단지|주거약자/
const incomeOnly = ['소득 없음', '소득 있음']
type Suggestion = { name: string; group: TargetGroup | null; /** 이름과 함께 그대로 쓸 신청 조건 */ condition: string; /** 추출이 읽었지만 확인하지 못한 이름이면, 그 이름으로 읽힌 대상(targets) 전부 */ readAs?: number[] }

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
const labelCell = (entry: TargetLabelReview | undefined) => entry?.cells.find(item => item.field === 'label')
/** 추출이 읽었지만 공고문 칸과 맞지 않아 비워 둔 이름. 이미 이름을 넣은 대상이면 빈 문자열이다. */
function unconfirmedName(entry: TargetLabelReview | undefined) {
  const cell = labelCell(entry), read = cell?.extracted.value
  return cell && !cell.locked && !savedValue(cell) && typeof read === 'string' ? read.trim() : ''
}
/**
 * 추출이 읽은 이름이 있으면 그 이름을 권한다. 소득 구간마다 나뉜 대상은 같은 이름으로 읽히므로 한 번에 넣는다.
 * 이름 있는 대상이 이미 둘 이상인 주택형에서는 조건도 없는 나머지가 '일반'인지, 잘못 읽어 생긴 줄인지 알 수 없어 권하지 않는다.
 */
export function suggestedTargetFor(review: Review, cell: number): Suggestion | null {
  const read = unconfirmedName(labelOf(review, cell))
  if (read) return { name: read, group: null, condition: '', readAs: review.labels.filter(item => unconfirmedName(item) === read).map(item => item.target) }
  const condition = labelOf(review, cell)?.cells.find(item => item.field === 'applicationCondition')?.extracted.value
  const suggestion = suggestTarget(typeof condition === 'string' ? condition : '')
  const cells = review.extraction.sheet.cells
  const named = cells.filter((item, at) => item.housingType === cells[cell]?.housingType && at !== cell && labelOf(review, at)?.cells.some(value => value.field === 'label' && value.value))
  return suggestion?.name === '일반' && !suggestion.condition && named.length >= 2 ? null : suggestion
}
/** 권한 이름·분류를 넣고, 화면에 함께 보인 신청 조건까지 정한다. */
export function applySuggestedTarget(review: Review, cell: number, { name, group, condition, readAs }: Suggestion): Review {
  // 읽은 이름은 이름만 정한다. 신청 조건은 이름과 따로 확인한다.
  if (readAs) return { ...review, labels: review.labels.map(item => readAs.includes(item.target) ? { ...item, cells: item.cells.map(value => value.field === 'label' ? editCell(value, name) : value) } : item) }
  const entry = labelOf(review, cell)
  return { ...review, labels: review.labels.map(item => item !== entry ? item : { ...item,
    cells: item.cells.map(value => value.field === 'label' ? editCell(value, name)
      : value.field !== 'applicationCondition' || value.locked || !pendingCell(value) ? value : condition ? chooseCellValue(value, 'extracted') : editCell(value, '')),
    ...item.groups.length || !group ? {} : { groups: [group], groupsEdited: true } }) }
}
